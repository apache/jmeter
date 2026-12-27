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

package org.apache.jmeter.visualizers.backend.influxdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.sun.net.httpserver.HttpServer;

public class HttpMetricsSenderTest {
    private static final String API_URL = "/api/v2/write";

    private record RecordedRequest(String method, String path, String authorization, String body) {
    }

    private static HttpServer server;
    private static String endpointUrl;
    private static final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
    private static final AtomicReference<CountDownLatch> requestLatch = new AtomicReference<>();

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(API_URL, exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new RecordedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    body));
            exchange.getResponseHeaders().set("Connection", "close");
            exchange.sendResponseHeaders(HttpURLConnection.HTTP_NO_CONTENT, -1);
            exchange.close();
            CountDownLatch latch = requestLatch.get();
            if (latch != null) {
                latch.countDown();
            }
        });
        server.start();
        endpointUrl = "http://127.0.0.1:" + server.getAddress().getPort() + API_URL;
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void clearRequests() {
        requests.clear();
    }

    static Collection<Arguments> emptyTokens() {
        return Arrays.asList(arguments((String) null), arguments(""), arguments(" "));
    }

    @ParameterizedTest(name = "[{index}] token=\"{0}\"")
    @MethodSource("emptyTokens")
    public void emptyTokenIsNotSentAsAuthorizedHeader(String token) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        requestLatch.set(latch);

        setupSenderAndSendMetric(endpointUrl, token);

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for InfluxDB metric request");
        RecordedRequest request = assertSingleValidMetricRequest();
        assertNull(request.authorization(), "Authorization header should be absent for empty token");
    }

    @Test
    public void checkTokenPresentInHeader() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        requestLatch.set(latch);

        setupSenderAndSendMetric(endpointUrl, "my-token");

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for InfluxDB metric request");
        RecordedRequest request = assertSingleValidMetricRequest();
        assertEquals("Token my-token", request.authorization(), "Authorization header");
    }

    @Test
    void destroyReturnsNormallyWhenNoMetricWasSent() throws Exception {
        HttpMetricsSender metricsSender = new HttpMetricsSender();
        metricsSender.setup(endpointUrl, "");

        metricsSender.destroy();

        assertEquals(List.of(), requests, "requests sent to InfluxDB");
    }

    private static void setupSenderAndSendMetric(String influxdbUrl, String influxDBToken) throws Exception {
        HttpMetricsSender metricsSender = new HttpMetricsSender();
        metricsSender.setup(influxdbUrl, influxDBToken);
        try {
            metricsSender.addMetric("measurement", ",location=west", "size=10");
            metricsSender.writeAndSendMetrics();
        } finally {
            metricsSender.destroy();
        }
    }

    private static RecordedRequest assertSingleValidMetricRequest() {
        assertEquals(1, requests.size(), () -> "Expected 1 request, got " + requests);
        RecordedRequest request = requests.get(0);
        assertEquals("POST", request.method(), "HTTP method");
        assertEquals(API_URL, request.path(), "request path");
        assertTrue(request.body().matches("measurement,location=west size=10 \\d{19}\\s*"),
                () -> "Unexpected metric body: " + request.body());
        return request;
    }
}
