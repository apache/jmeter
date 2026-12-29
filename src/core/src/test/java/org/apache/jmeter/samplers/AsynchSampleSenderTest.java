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

package org.apache.jmeter.samplers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;
import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.jmeter.junit.JMeterTestCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class AsynchSampleSenderTest extends JMeterTestCase {

    private static final String TEST_ENDED = "testEnded";

    private static final int QUEUE_SIZE = 100; // default of asynch.batch.queue.size

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void queuedSamplesAreSentBeforeTestEnded() throws Exception {
        RecordingListener listener = new RecordingListener() {
            @Override
            public void processBatch(List<SampleEvent> samples) throws RemoteException {
                sleep(100); // a slow connection, so samples are still queued when the test ends
                super.processBatch(samples);
            }
        };
        AsynchSampleSender sender = new AsynchSampleSender(listener);
        sender.readResolve();
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            sender.sampleOccurred(event("sample " + i));
            expected.add("sample " + i);
        }
        expected.add(TEST_ENDED);

        sender.testEnded("host");

        assertEquals(expected, listener.received());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testEndedReturnsWhenConnectionIsLostAndQueueIsFull() throws Exception {
        CountDownLatch queueIsFull = new CountDownLatch(1);
        CountDownLatch sending = new CountDownLatch(1);
        RecordingListener listener = new RecordingListener() {
            @Override
            public void processBatch(List<SampleEvent> samples) throws RemoteException {
                sending.countDown();
                await(queueIsFull);
                throw new RemoteException("connection lost", new ConnectException());
            }
        };
        AsynchSampleSender sender = new AsynchSampleSender(listener);
        sender.readResolve();
        sender.sampleOccurred(event("sample"));
        await(sending); // the worker does not take more samples from now on
        for (int i = 0; i < QUEUE_SIZE; i++) {
            sender.sampleOccurred(event("sample"));
        }
        queueIsFull.countDown();

        sender.testEnded("host");

        assertEquals(List.of(TEST_ENDED), listener.received());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testEndedWaitsWhileQueueIsFull() throws Exception {
        CountDownLatch sending = new CountDownLatch(1);
        RecordingListener listener = new RecordingListener() {
            @Override
            public void processBatch(List<SampleEvent> samples) throws RemoteException {
                sending.countDown();
                sleep(500);
                super.processBatch(samples);
            }
        };
        AsynchSampleSender sender = new AsynchSampleSender(listener);
        sender.readResolve();
        sender.sampleOccurred(event("sample"));
        await(sending); // the worker does not take more samples for 500 ms
        for (int i = 0; i < QUEUE_SIZE; i++) {
            sender.sampleOccurred(event("sample"));
        }

        sender.testEnded("host");

        List<String> expected = new ArrayList<>(Collections.nCopies(QUEUE_SIZE + 1, "sample"));
        expected.add(TEST_ENDED);
        assertEquals(expected, listener.received());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testEndedIsReportedWhenInterrupted() throws Exception {
        RecordingListener listener = new RecordingListener();
        AsynchSampleSender sender = new AsynchSampleSender(listener);
        sender.readResolve();

        Thread.currentThread().interrupt();
        sender.testEnded("host");

        assertTrue(Thread.interrupted(), "the thread should still be interrupted");
        assertEquals(List.of(TEST_ENDED), listener.received());
    }

    private static SampleEvent event(String label) {
        SampleResult result = new SampleResult();
        result.setSampleLabel(label);
        return new SampleEvent(result, "tg-one");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Records the labels of the samples and the end of the test in the order of arrival. */
    private static class RecordingListener implements RemoteSampleListener {
        private final List<String> received = new ArrayList<>();

        synchronized List<String> received() {
            return List.copyOf(received);
        }

        @Override
        public void processBatch(List<SampleEvent> samples) throws RemoteException {
            synchronized (this) {
                samples.forEach(e -> received.add(e.getResult().getSampleLabel()));
            }
        }

        @Override
        public synchronized void testEnded(String host) {
            received.add(TEST_ENDED);
        }

        @Override
        public void testStarted() {
        }

        @Override
        public void testStarted(String host) {
        }

        @Override
        public void testEnded() {
        }

        @Override
        public void sampleOccurred(SampleEvent e) {
        }

        @Override
        public void sampleStarted(SampleEvent e) {
        }

        @Override
        public void sampleStopped(SampleEvent e) {
        }
    }
}
