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

import org.apache.jmeter.protocol.jms.Utils;
import org.apache.jorphan.util.StringUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;

/**
 * Receiver of pseudo-synchronous reply messages.
 *
 */
public final class Receiver implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(Receiver.class);

    private volatile boolean active = true;

    private final Thread receiverThread;

    private final Session session;

    private final MessageConsumer consumer;

    private final Connection conn;

    private final boolean useResMsgIdAsCorrelId;


    /**
     * Constructor
     * @param factory
     * @param receiveQueue Receive Queue
     * @param principal Username
     * @param credentials Password
     * @param useResMsgIdAsCorrelId
     * @param jmsSelector JMS Selector
     * @throws JMSException
     */
    private Receiver(ConnectionFactory factory, Destination receiveQueue, String principal,
            String credentials, boolean useResMsgIdAsCorrelId, String jmsSelector) throws JMSException {
        if (null != principal && null != credentials) {
            log.info("creating receiver WITH authorisation credentials. UseResMsgId={}", useResMsgIdAsCorrelId);
            conn = factory.createConnection(principal, credentials);
        }else{
            log.info("creating receiver without authorisation credentials. UseResMsgId={}", useResMsgIdAsCorrelId);
            conn = factory.createConnection();
        }
        session = conn.createSession(false, Session.AUTO_ACKNOWLEDGE);
        log.debug("Receiver - ctor. Creating consumer with JMS Selector:{}", jmsSelector);
        if (StringUtilities.isEmpty(jmsSelector)) {
            consumer = session.createConsumer(receiveQueue);
        } else {
            consumer = session.createConsumer(receiveQueue, jmsSelector);
        }
        this.useResMsgIdAsCorrelId = useResMsgIdAsCorrelId;
        this.receiverThread = new Thread(this, Thread.currentThread().getName() + "-JMS-Receiver");
        log.debug("Receiver - ctor. Starting connection now");
        conn.start();
        log.info("Receiver - ctor. Connection to messaging system established");
    }

    /**
     * Create a receiver to process responses.
     *
     * @param factory
     *            connection factory to use
     * @param receiveQueue
     *            name of the receiving queue
     * @param principal
     *            user name to use for connecting to the queue
     * @param credentials
     *            credentials to use for connecting to the queue
     * @param useResMsgIdAsCorrelId
     *            <code>true</code> if should use JMSMessageId,
     *            <code>false</code> if should use JMSCorrelationId
     * @param jmsSelector
     *            JMS selector
     * @return the Receiver which will process the responses
     * @throws JMSException
     *             when creating the receiver fails
     */
    public static Receiver createReceiver(ConnectionFactory factory, Destination receiveQueue,
            String principal, String credentials, boolean useResMsgIdAsCorrelId, String jmsSelector)
            throws JMSException {
        Receiver receiver = new Receiver(factory, receiveQueue, principal, credentials, useResMsgIdAsCorrelId, jmsSelector);
        receiver.receiverThread.start();
        return receiver;
    }

    @Override
    public void run() {
        Message reply;

        try {
            while (active) {
                reply = null;
                try {
                    reply = consumer.receive(5000);
                    if (reply != null) {
                        String messageKey;
                        final MessageAdmin admin = MessageAdmin.getAdmin();
                        if (useResMsgIdAsCorrelId){
                            messageKey = reply.getJMSMessageID();
                            synchronized (admin) {// synchronize with FixedQueueExecutor
                                admin.putReply(messageKey, reply);
                            }
                        } else {
                            messageKey = reply.getJMSCorrelationID();
                            if (messageKey == null) {// JMSMessageID cannot be null
                                log.warn("Received message with correlation id null. Discarding message ...");
                            } else {
                                synchronized (admin) {
                                    admin.putReply(messageKey, reply);
                                }
                            }
                        }
                    }

                } catch (JMSException e1) {
                    if (active) {
                        log.error("Error handling receive", e1);
                    } else {
                        log.debug("Receiver deactivated while receiving", e1);
                    }
                }
            }
        } finally {
            // Some JMS clients fail close() on an interrupted thread. The lock makes this wait for the interrupt
            // of a deactivate() that is still running, and a later deactivate() finds the receiver inactive.
            synchronized (this) {
                active = false;
                Thread.interrupted();
            }
            Utils.close(consumer, log);
            Utils.close(session, log);
            Utils.close(conn, log);
        }
    }

    /**
     * Stops receiving messages and makes the receiver thread close the consumer, the session, and the connection.
     * Returns without waiting for the close. Repeated calls have no effect.
     */
    public synchronized void deactivate() {
        if (!active) {
            return;
        }
        active = false;
        receiverThread.interrupt();
    }

}
