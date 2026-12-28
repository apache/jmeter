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

package org.apache.jmeter.rmi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.rmi.Remote;
import java.rmi.server.UnicastRemoteObject;

import org.apache.jmeter.junit.JMeterTestUtils;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;

class SSLRMISocketFactoryTest {

    private static final String ALIAS = "rmi";
    private static final String PASSWORD = "changeit";

    private static SSLRMIServerSocketFactory serverFactory(String keyStore) {
        SSLRMIServerSocketFactory factory = new SSLRMIServerSocketFactory(InetAddress.getLoopbackAddress());
        factory.setAlias(ALIAS);
        factory.setNeedClientAuth(true);
        factory.setKeystore(keyStore, "JKS", PASSWORD);
        factory.setTruststore(keyStore, "JKS", PASSWORD);
        return factory;
    }

    private static SSLRMIClientSocketFactory clientFactory(String keyStore) {
        SSLRMIClientSocketFactory factory = new SSLRMIClientSocketFactory();
        factory.setAlias(ALIAS);
        factory.setKeystore(keyStore, "JKS", PASSWORD);
        factory.setTruststore(keyStore, "JKS", PASSWORD);
        return factory;
    }

    @Test
    void factoriesWithSameConfigurationAreEqual() {
        assertEquals(serverFactory("a.jks"), serverFactory("a.jks"));
        assertEquals(serverFactory("a.jks").hashCode(), serverFactory("a.jks").hashCode());
        assertNotEquals(serverFactory("a.jks"), serverFactory("b.jks"));

        assertEquals(clientFactory("a.jks"), clientFactory("a.jks"));
        assertEquals(clientFactory("a.jks").hashCode(), clientFactory("a.jks").hashCode());
        assertNotEquals(clientFactory("a.jks"), clientFactory("b.jks"));
    }

    /**
     * The controller exports several remote listeners on the same fixed port
     * when {@code client.rmi.localport} is set, each with its own socket factory
     * instances. See https://github.com/apache/jmeter/issues/6929
     */
    @Test
    void exportSeveralObjectsOnSameFixedPort() throws Exception {
        JMeterTestUtils.setupJMeterHome();
        String keyStore = JMeterUtils.getJMeterBinDir() + "/rmi_keystore.jks";
        int port;
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        Remote first = new Remote() {};
        Remote second = new Remote() {};
        try {
            UnicastRemoteObject.exportObject(first, port, clientFactory(keyStore), serverFactory(keyStore));
            UnicastRemoteObject.exportObject(second, port, clientFactory(keyStore), serverFactory(keyStore));
        } finally {
            unexport(first);
            unexport(second);
        }
    }

    private static void unexport(Remote remote) {
        try {
            UnicastRemoteObject.unexportObject(remote, true);
        } catch (java.rmi.NoSuchObjectException e) {
            // not exported
        }
    }
}
