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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.StandardProtocolFamily;
import java.nio.channels.ServerSocketChannel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.CONCURRENT)
class HttpMirrorServerExtensionTest {
    @Test
    void startReportsBindExceptionWhenAnotherServerListensOnAllAddresses() throws Exception {
        try (ServerSocket other = new ServerSocket(0)) {
            Exception e = assertStartFails(other.getLocalPort());

            assertInstanceOf(BindException.class, e.getCause(), () -> "cause of " + e);
        }
    }

    @Test
    void startFailsWhenAnotherServerListensOnAllIPv4Addresses() throws Exception {
        try (ServerSocketChannel other = ServerSocketChannel.open(StandardProtocolFamily.INET)) {
            other.bind(new InetSocketAddress("0.0.0.0", 0));

            assertStartFails(other.socket().getLocalPort());
        }
    }

    @Test
    void startFailsWhenAnotherServerListensOnLoopback() throws Exception {
        try (ServerSocketChannel other = ServerSocketChannel.open(StandardProtocolFamily.INET)) {
            other.bind(new InetSocketAddress("127.0.0.1", 0));

            assertStartFails(other.socket().getLocalPort());
        }
    }

    @Test
    void startFailsWhenLoopbackPortIsBoundButNotListening() throws Exception {
        try (Socket other = new Socket()) {
            other.bind(new InetSocketAddress("127.0.0.1", 0));

            assertStartFails(other.getLocalPort());
        }
    }

    private static Exception assertStartFails(int port) {
        HttpMirrorServerExtension extension = new HttpMirrorServerExtension(port);

        Exception e = assertThrows(Exception.class, extension::startHttpMirror);

        assertTrue(e.getMessage().contains(Integer.toString(port)), () -> "names port " + port + ": " + e);
        return e;
    }
}
