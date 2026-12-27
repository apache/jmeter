/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.protocol.jms.sampler;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;

@ResourceLock("Receiver.logger")
class ReceiverTest {

    private static final class ErrorCapturingAppender extends AbstractAppender implements AutoCloseable {
        private final Logger logger;
        private final List<String> errorMessages = new CopyOnWriteArrayList<>();

        ErrorCapturingAppender(String name) {
            super(name, null, null, false, Property.EMPTY_ARRAY);
            start();
            this.logger = (Logger) LogManager.getLogger(Receiver.class);
            this.logger.addAppender(this);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                errorMessages.add(event.getMessage().getFormattedMessage());
            }
        }

        List<String> errorMessages() {
            return errorMessages;
        }

        @Override
        public void close() {
            logger.removeAppender(this);
            stop();
        }
    }

    /** JMS provider with a single consumer, whose {@code receive} and {@code close} run the given code. */
    private static final class FakeProvider {
        final AtomicBoolean consumerClosed = new AtomicBoolean();
        final AtomicBoolean sessionClosed = new AtomicBoolean();
        final CountDownLatch connectionClosed = new CountDownLatch(1);
        private final ConnectionFactory factory;

        FakeProvider(Callable<Message> receive, Callable<Void> consumerClose) {
            MessageConsumer consumer = proxy(MessageConsumer.class, (method, args) -> switch (method.getName()) {
                case "receive" -> receive.call();
                case "close" -> {
                    consumerClose.call();
                    consumerClosed.set(true);
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected MessageConsumer." + method.getName());
            });
            Session session = proxy(Session.class, (method, args) -> switch (method.getName()) {
                case "createConsumer" -> consumer;
                case "close" -> {
                    failIfInterrupted("session close");
                    sessionClosed.set(true);
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected Session." + method.getName());
            });
            Connection connection = proxy(Connection.class, (method, args) -> switch (method.getName()) {
                case "createSession" -> session;
                case "start" -> null;
                case "close" -> {
                    failIfInterrupted("connection close");
                    connectionClosed.countDown();
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected Connection." + method.getName());
            });
            factory = proxy(ConnectionFactory.class, (method, args) -> switch (method.getName()) {
                case "createConnection" -> connection;
                default -> throw new UnsupportedOperationException("Unexpected ConnectionFactory." + method.getName());
            });
        }

        Receiver createReceiver() throws JMSException {
            Destination queue = proxy(Destination.class, (method, args) -> null);
            return Receiver.createReceiver(factory, queue, null, null, true, null);
        }
    }

    private static Void failIfInterrupted(String operation) throws JMSException {
        if (Thread.currentThread().isInterrupted()) {
            throw new JMSException(operation + " was interrupted");
        }
        return null;
    }

    /** Blocks for up to 5 seconds, and fails like a JMS client whose thread was interrupted. */
    private static Message receiveUntilInterrupted() throws JMSException {
        try {
            Thread.sleep(5_000);
            return null;
        } catch (InterruptedException e) {
            throw new JMSException("interrupted");
        }
    }

    @Test
    void deactivateInterruptsBlockedReceiveAndClosesResources() throws Exception {
        CountDownLatch inReceive = new CountDownLatch(1);
        AtomicBoolean receiveInterrupted = new AtomicBoolean();
        FakeProvider provider = new FakeProvider(() -> {
            inReceive.countDown();
            try {
                return receiveUntilInterrupted();
            } catch (JMSException e) {
                receiveInterrupted.set(true);
                throw e;
            }
        }, () -> null);

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-deactivate-test")) {
            Receiver receiver = provider.createReceiver();
            assertTrue(inReceive.await(5, TimeUnit.SECONDS), "receiver should enter consumer.receive()");

            receiver.deactivate();

            assertTrue(provider.connectionClosed.await(2, TimeUnit.SECONDS),
                    "receiver should wake up and close connection promptly");
            assertTrue(receiveInterrupted.get(), "deactivate() should interrupt blocked receive()");
            assertTrue(provider.consumerClosed.get(), "consumer should be closed");
            assertTrue(provider.sessionClosed.get(), "session should be closed");
            assertEquals(List.of(), appender.errorMessages(), "deactivation should not log ERROR");
        }
    }

    static Stream<Arguments> receivesThatKeepTheInterrupt() {
        return Stream.of(
                arguments(named("throws JMSException", (Callable<Message>) () -> {
                    try {
                        return receiveUntilInterrupted();
                    } catch (JMSException e) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                })),
                arguments(named("throws an unchecked exception", (Callable<Message>) () -> {
                    try {
                        return receiveUntilInterrupted();
                    } catch (JMSException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                })),
                arguments(named("returns no message", (Callable<Message>) () -> {
                    while (!Thread.currentThread().isInterrupted()) {
                        Thread.onSpinWait();
                    }
                    return null;
                })));
    }

    @ParameterizedTest
    @MethodSource("receivesThatKeepTheInterrupt")
    void resourcesAreClosedOnUninterruptedThreadWhenReceiveKeepsTheInterrupt(Callable<Message> receive)
            throws Exception {
        CountDownLatch inReceive = new CountDownLatch(1);
        FakeProvider provider = new FakeProvider(() -> {
            inReceive.countDown();
            return receive.call();
        }, () -> failIfInterrupted("consumer close"));

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-kept-interrupt-test")) {
            Receiver receiver = provider.createReceiver();
            assertTrue(inReceive.await(5, TimeUnit.SECONDS), "receiver should enter consumer.receive()");

            receiver.deactivate();

            assertClosedWithoutErrors(provider, appender);
        }
    }

    /** The receiver can leave its loop at any point of {@code deactivate()}, so the test repeats the race. */
    @RepeatedTest(100)
    void deactivateDoesNotInterruptCloseWhenReceiveReturnsAtOnce() throws Exception {
        CountDownLatch inReceive = new CountDownLatch(1);
        FakeProvider provider = new FakeProvider(() -> {
            inReceive.countDown();
            return null;
        }, () -> {
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                throw new JMSException("consumer close was interrupted");
            }
            return null;
        });

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-close-race-test")) {
            Receiver receiver = provider.createReceiver();
            assertTrue(inReceive.await(5, TimeUnit.SECONDS), "receiver should enter consumer.receive()");

            receiver.deactivate();

            assertClosedWithoutErrors(provider, appender);
        }
    }

    @Test
    void deactivateDoesNotInterruptCloseThatFollowsAnUncheckedReceiveError() throws Exception {
        CountDownLatch inClose = new CountDownLatch(1);
        CountDownLatch deactivated = new CountDownLatch(1);
        FakeProvider provider = new FakeProvider(() -> {
            throw new IllegalStateException("receive failed");
        }, () -> waitInClose(inClose, deactivated));

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-unchecked-error-test")) {
            Receiver receiver = provider.createReceiver();
            assertTrue(inClose.await(5, TimeUnit.SECONDS), "receiver should close the consumer");

            receiver.deactivate();
            deactivated.countDown();

            assertClosedWithoutErrors(provider, appender);
        }
    }

    @Test
    void secondDeactivateDoesNotInterruptClose() throws Exception {
        CountDownLatch inClose = new CountDownLatch(1);
        CountDownLatch deactivatedTwice = new CountDownLatch(1);
        FakeProvider provider = new FakeProvider(ReceiverTest::receiveUntilInterrupted,
                () -> waitInClose(inClose, deactivatedTwice));

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-deactivate-twice-test")) {
            Receiver receiver = provider.createReceiver();
            receiver.deactivate();
            assertTrue(inClose.await(5, TimeUnit.SECONDS), "receiver should close the consumer");

            receiver.deactivate();
            deactivatedTwice.countDown();

            assertClosedWithoutErrors(provider, appender);
        }
    }

    private static Void waitInClose(CountDownLatch inClose, CountDownLatch deactivated) throws JMSException {
        inClose.countDown();
        try {
            assertTrue(deactivated.await(5, TimeUnit.SECONDS), "deactivate() should be called during close");
        } catch (InterruptedException e) {
            throw new JMSException("consumer close was interrupted");
        }
        return null;
    }

    private static void assertClosedWithoutErrors(FakeProvider provider, ErrorCapturingAppender appender)
            throws InterruptedException {
        assertTrue(provider.connectionClosed.await(5, TimeUnit.SECONDS), "connection should be closed");
        assertAll(
                () -> assertTrue(provider.consumerClosed.get(), "consumer should be closed"),
                () -> assertTrue(provider.sessionClosed.get(), "session should be closed"),
                () -> assertEquals(List.of(), appender.errorMessages(), "messages logged at ERROR"));
    }

    @Test
    void activeReceiverContinuesAfterTransientReceiveError() throws Exception {
        CountDownLatch secondReceiveReached = new CountDownLatch(1);
        AtomicBoolean firstCall = new AtomicBoolean(true);
        FakeProvider provider = new FakeProvider(() -> {
            if (firstCall.compareAndSet(true, false)) {
                throw new JMSException("transient error");
            }
            secondReceiveReached.countDown();
            return receiveUntilInterrupted();
        }, () -> null);

        try (ErrorCapturingAppender appender = new ErrorCapturingAppender("receiver-transient-error-test")) {
            Receiver receiver = provider.createReceiver();
            assertTrue(secondReceiveReached.await(5, TimeUnit.SECONDS),
                    "receiver should keep looping after a transient JMSException while active");

            receiver.deactivate();
            assertTrue(provider.connectionClosed.await(2, TimeUnit.SECONDS),
                    "receiver should close connection after deactivation");
            assertEquals(List.of("Error handling receive"), appender.errorMessages(),
                    "transient receive error while active should log ERROR");
        }
    }

    @FunctionalInterface
    private interface Handler {
        Object invoke(java.lang.reflect.Method method, Object[] args) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, Handler handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[] { iface },
                (proxy, method, args) -> handler.invoke(method, args));
    }
}
