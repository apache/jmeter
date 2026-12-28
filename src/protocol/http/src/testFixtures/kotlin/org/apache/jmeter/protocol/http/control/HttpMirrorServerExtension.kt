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

package org.apache.jmeter.protocol.http.control

import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import java.io.IOException
import java.net.BindException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val PROBE_TIMEOUT_MILLIS = 5000

/**
 * JUnit 5 extension to start and stop [HttpMirrorServer] for testing.
 * Typical usage:
 *
 * ```java
 * @RegisterExtension
 * HttpMirrorServerExtension httpMirrorServer = new HttpMirrorServerExtension(8181);
 * ```
 *
 * See https://junit.org/junit5/docs/current/user-guide/#extensions-registration-programmatic
 */
public class HttpMirrorServerExtension(
    val serverPort: Int
) : BeforeAllCallback, AfterAllCallback {
    private val NAMESPACE =
        ExtensionContext.Namespace.create(HttpMirrorServerExtension::class.java)

    /**
     * Utility method to handle starting the [HttpMirrorServer] for testing.
     *
     * @param port
     * port on which the mirror should be started
     * @return newly created http mirror server
     * @throws Exception
     * if something fails
     */
    @Throws(InterruptedException::class)
    fun startHttpMirror(): HttpMirrorServer {
        val server = HttpMirrorServer(serverPort)
        server.start()
        if (!server.awaitStartup(5, TimeUnit.SECONDS)) {
            server.stopServer()
            throw Exception("Mirror server did not start listening on port $serverPort within 5 seconds")
        }
        server.exception?.let { e ->
            throw Exception("Could not start mirror server on port: $serverPort", e)
        }
        try {
            checkLocalhostReachesServer()
        } catch (e: IOException) {
            server.stopServer()
            throw Exception(
                "Requests to localhost do not reach the mirror server on port $serverPort. " +
                    "Another process might hold the port on one of the addresses of localhost",
                e
            )
        }
        return server
    }

    /**
     * Fails unless the mirror server gets the requests that tests send to localhost.
     *
     * macOS lets the server listen on all addresses while another process holds the port
     * on 127.0.0.1 or on IPv4 only, and that process then gets the requests.
     */
    private fun checkLocalhostReachesServer() {
        val unreachable = mutableListOf<SocketException>()
        val addresses = InetAddress.getAllByName("localhost")
        for (address in addresses) {
            try {
                checkEchoes(address)
            } catch (e: ConnectException) {
                // localhost can resolve to ::1 on a machine with IPv6 disabled
                unreachable += e
            } catch (e: BindException) {
                // Linux reports it when only the loopback interface has IPv6 disabled
                unreachable += e
            }
        }
        if (unreachable.size == addresses.size) {
            throw unreachable.first()
        }
    }

    private fun checkEchoes(address: InetAddress) {
        val path = "/" + UUID.randomUUID()
        val response = Socket().use { socket ->
            socket.soTimeout = PROBE_TIMEOUT_MILLIS
            socket.connect(InetSocketAddress(address, serverPort), PROBE_TIMEOUT_MILLIS)
            socket.getOutputStream().write("GET $path HTTP/1.0\r\n\r\n".toByteArray())
            socket.getInputStream().readBytes().decodeToString()
        }
        if (path !in response) {
            throw IOException("$address, port $serverPort, did not echo the request for $path: $response")
        }
    }

    private fun getStore(context: ExtensionContext): ExtensionContext.Store {
        return context.getStore(NAMESPACE)
    }

    private fun getServer(context: ExtensionContext): HttpMirrorServer? {
        return getStore(context).get("server", HttpMirrorServer::class.java)
    }

    override fun beforeAll(context: ExtensionContext) {
        val server = startHttpMirror()
        getStore(context).put("server", server)
    }

    override fun afterAll(context: ExtensionContext) {
        getServer(context)?.let {
            it.stopServer()
            it.interrupt()
        }
    }
}
