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

package org.apache.jmeter.protocol.http.sampler

import com.sun.net.httpserver.HttpServer
import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.test.assertions.executePlanAndCollectEvents
import org.apache.jmeter.treebuilder.oneRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.time.Duration.Companion.seconds

class HttpRetryAfterTest : JMeterTestCase() {

    @ParameterizedTest
    @ValueSource(strings = ["Java", "HttpClient4", "HttpClient5"])
    fun `429 delays this thread before its next sampler`(httpImplementation: String) {
        val requestCount = AtomicInteger()
        val requestTimes = AtomicLongArray(2)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val index = requestCount.getAndIncrement()
            if (index < requestTimes.length()) {
                requestTimes.set(index, System.nanoTime())
            }
            exchange.responseHeaders.add("Connection", "close")
            if (index == 0) {
                exchange.responseHeaders.add("Retry-After", "1")
                exchange.sendResponseHeaders(429, -1)
            } else {
                exchange.sendResponseHeaders(200, -1)
            }
            exchange.close()
        }
        server.start()

        try {
            executePlanAndCollectEvents(10.seconds) {
                oneRequest {
                    HTTPSamplerProxy::class {
                        name = "First request"
                        domain = "127.0.0.1"
                        port = server.address.port
                        path = "/first"
                        implementation = httpImplementation
                        honorRetryAfter = true
                    }
                    HTTPSamplerProxy::class {
                        name = "Second request"
                        domain = "127.0.0.1"
                        port = server.address.port
                        path = "/second"
                        implementation = httpImplementation
                    }
                }
            }
        } finally {
            server.stop(0)
        }

        assertEquals(2, requestCount.get(), "The 429 request must not be retried automatically")
        val elapsedMillis = (requestTimes.get(1) - requestTimes.get(0)) / 1_000_000
        assertTrue(elapsedMillis >= 900, "Expected at least 900ms between requests, got ${elapsedMillis}ms")
    }
}
