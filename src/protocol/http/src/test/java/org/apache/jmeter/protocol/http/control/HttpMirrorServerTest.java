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

package org.apache.jmeter.protocol.http.control;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.BindException;
import java.net.ServerSocket;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class HttpMirrorServerTest {
    @Test
    void awaitStartupReturnsFalseWhenTheServerDoesNotStartInTime() throws Exception {
        HttpMirrorServer notStarted = new HttpMirrorServer(0);

        assertFalse(notStarted.awaitStartup(1, TimeUnit.MILLISECONDS), "awaitStartup(1 ms)");
    }

    @Test
    void awaitStartupReportsAnInvalidQueueSize() throws Exception {
        HttpMirrorServer server = new HttpMirrorServer(0, 1, 0);

        assertStartupFailsWith(IllegalArgumentException.class, server);
    }

    @Test
    void awaitStartupReportsAPortInUse() throws Exception {
        try (ServerSocket other = new ServerSocket(0)) {
            HttpMirrorServer server = new HttpMirrorServer(other.getLocalPort());

            assertStartupFailsWith(BindException.class, server);
        }
    }

    private static void assertStartupFailsWith(Class<? extends Exception> expected, HttpMirrorServer server)
            throws InterruptedException {
        server.start();
        try {
            assertTrue(server.awaitStartup(5, TimeUnit.SECONDS), "awaitStartup(5 s)");
            assertInstanceOf(expected, server.getException(), "getException()");
        } finally {
            server.stopServer();
        }
    }
}
