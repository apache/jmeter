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

package org.apache.jmeter.protocol.http.sampler;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.auth.AuthSchemeFactory;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.StandardAuthScheme;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.io.ConnectionEndpoint;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.apache.hc.client5.http.io.LeaseRequest;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.config.Lookup;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.http2.HttpVersionPolicy;
import org.apache.hc.core5.http2.config.H2Config;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.apache.jmeter.protocol.http.control.AuthManager;
import org.apache.jmeter.protocol.http.control.CacheManager;
import org.apache.jmeter.protocol.http.control.CookieManager;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.parser.LagartoBasedHtmlParser;
import org.apache.jmeter.protocol.http.util.HTTPConstants;
import org.apache.jmeter.protocol.http.util.HTTPFileArg;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.JMeterContext;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

@Execution(ExecutionMode.CONCURRENT)
class TestHTTPHC5Features {

    private static WireMockServer sharedServer;
    private static WireMockServer sharedHttp11HttpsServer;

    @BeforeAll
    static void startServers() {
        HTTPSamplerBase.registerParser("text/html", LagartoBasedHtmlParser.class.getName());
        sharedServer = new WireMockServer(WireMockConfiguration.wireMockConfig()
                .dynamicPort()
                .dynamicHttpsPort()
                .http2TlsDisabled(false)
                .gzipDisabled(true));
        sharedServer.start();
        sharedHttp11HttpsServer = new WireMockServer(WireMockConfiguration.wireMockConfig()
                .dynamicHttpsPort()
                .http2TlsDisabled(true));
        sharedHttp11HttpsServer.start();
    }

    @AfterAll
    static void stopServers() {
        if (sharedServer != null) {
            sharedServer.stop();
        }
        if (sharedHttp11HttpsServer != null) {
            sharedHttp11HttpsServer.stop();
        }
    }

    @AfterEach
    void closeClientsOfThisThread() {
        // the clients are cached per thread and keep their connections and I/O reactor threads alive
        HTTPHC5Impl.closeClientsOfCurrentThread();
    }

    @Test
    void usesHttpClientVersionWhenSamplerVersionIsEmpty() {
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("", "HTTP/2"));
    }

    @Test
    void usesSamplerHttpVersionWhenSpecified() {
        assertEquals(HttpVersionPolicy.FORCE_HTTP_1, HTTPHC5Impl.getHttpVersionPolicy("HTTP/1.1", "HTTP/2"));
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("HTTP/2", "HTTP/1.1"));
    }

    @Test
    void matchesHttpVersionIgnoringCase() {
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("http/2", "HTTP/1.1"));
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("", "http/2"));
        assertEquals(HttpVersionPolicy.FORCE_HTTP_2, HTTPHC5Impl.getHttpVersionPolicy("http/2 strict", "HTTP/1.1"));
    }

    @Test
    void defaultsToHttp11ForUnsupportedHttpVersion() {
        assertEquals(HttpVersionPolicy.FORCE_HTTP_1, HTTPHC5Impl.getHttpVersionPolicy("HTTP/3", "HTTP/2"));
    }

    @Test
    void negotiatesHttp2OverTls() {
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("HTTP/2", "HTTP/1.1", "https"));
    }

    @Test
    void doesNotUsePriorKnowledgeForCleartextByDefault() {
        assertEquals(HttpVersionPolicy.NEGOTIATE, HTTPHC5Impl.getHttpVersionPolicy("HTTP/2", "HTTP/1.1", "http"));
    }

    @Test
    void requiresHttp2ForStrictHttp2RegardlessOfScheme() {
        assertEquals(HttpVersionPolicy.FORCE_HTTP_2,
                HTTPHC5Impl.getHttpVersionPolicy("HTTP/2 Strict", "HTTP/1.1"));
        assertEquals(HttpVersionPolicy.FORCE_HTTP_2,
                HTTPHC5Impl.getHttpVersionPolicy("HTTP/2 Strict", "HTTP/1.1", "https"));
        assertEquals(HttpVersionPolicy.FORCE_HTTP_2,
                HTTPHC5Impl.getHttpVersionPolicy("HTTP/2 Strict", "HTTP/1.1", "http"));
        assertEquals(HttpVersionPolicy.FORCE_HTTP_2,
                HTTPHC5Impl.getHttpVersionPolicy("", "HTTP/2 Strict", "https"));
    }

    @Test
    void multiplexesConcurrentRequestsOverASingleHttp2Connection() throws Exception {
        try (TcpRelay relay = new TcpRelay(sharedServer.httpsPort())) {
            sharedServer.stubFor(get(urlEqualTo("/multiplexed-warmup"))
                    .willReturn(aResponse().withStatus(200)));
            sharedServer.stubFor(get(urlEqualTo("/multiplexed"))
                    .willReturn(aResponse().withStatus(200).withFixedDelay(150)));
            URL warmUpUrl = new URL("https://localhost:" + relay.getPort() + "/multiplexed-warmup");
            URL url = new URL("https://localhost:" + relay.getPort() + "/multiplexed");
            // warm up, so the connection that gets shared by the concurrent samples is already established
            HTTPSamplerBase warmUpSampler = newSampler();
            warmUpSampler.setHttpVersion("HTTP/2");
            assertEquals("200", warmUpSampler.sample(warmUpUrl, HTTPConstants.GET, false, 1).getResponseCode());
            assertEquals(1, relay.getAcceptedConnections(), "the warm up should have opened one connection");

            int requests = 4;
            // the threads which download embedded resources adopt the JMeterContext of the JMeter
            // thread they work for, which is how they end up using its client
            JMeterContext jmeterThreadContext = JMeterContextService.getContext();
            Callable<HTTPSampleResult> sample = () -> {
                JMeterContextService.replaceContext(jmeterThreadContext);
                HTTPSamplerBase sampler = newSampler();
                sampler.setHttpVersion("HTTP/2");
                return sampler.sample(url, HTTPConstants.GET, false, 1);
            };
            ExecutorService executor = Executors.newFixedThreadPool(requests);
            try {
                List<Future<HTTPSampleResult>> results = new ArrayList<>();
                results.add(executor.submit(sample));
                // let the first sample lease the pooled connection before the others ask for one,
                // otherwise they race for it and the pool opens a second connection
                Thread.sleep(30);
                for (int i = 1; i < requests; i++) {
                    results.add(executor.submit(sample));
                }
                for (Future<HTTPSampleResult> result : results) {
                    HTTPSampleResult sampleResult = result.get(30, TimeUnit.SECONDS);
                    assertEquals("200", sampleResult.getResponseCode());
                    assertEquals("HTTP/2", sampleResult.getResponseHeaders().substring(0, "HTTP/2".length()));
                }
            } finally {
                executor.shutdownNow();
            }
            assertEquals(1, relay.getAcceptedConnections(),
                    "the concurrent samples should have been multiplexed over the established connection "
                            + "instead of opening a connection each");
        }
    }

    /**
     * A JMeter thread only has a few requests in flight at a time, its embedded resources included, which
     * a single I/O thread serves easily. HttpClient would otherwise start an I/O thread per processor for
     * every client, and the clients of a JMeter thread are kept per host, which adds up to tens of
     * thousands of threads in a large test. The threads are named after the JMeter thread they work for.
     */
    @Test
    @org.junit.jupiter.api.Timeout(60)
    void servesAllHostsOfAJMeterThreadWithASingleIoThread() throws Exception {
        String owner = "io-thread-test-" + UUID.randomUUID();
        ExecutorService jmeterThread = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, owner));
        try {
            sharedServer.stubFor(get(urlEqualTo("/io")).willReturn(aResponse().withStatus(200)));
            List<String> threadsWhileOpen = jmeterThread.submit(() -> {
                for (String host : List.of("localhost", "127.0.0.1")) {
                    HTTPSamplerBase sampler = newSampler();
                    sampler.setHttpVersion("HTTP/2");
                    HTTPSampleResult result = sampler.sample(
                            new URL("https://" + host + ":" + sharedServer.httpsPort() + "/io"),
                            HTTPConstants.GET, false, 1);
                    assertEquals("200", result.getResponseCode(), result::getResponseMessage);
                }
                List<String> threads = httpClientThreadsOf(owner);
                HTTPHC5Impl.closeClientsOfCurrentThread();
                return threads;
            }).get(30, TimeUnit.SECONDS);

            // the I/O thread, and the one HttpClient starts the I/O reactor from, which idles until it is closed
            assertEquals(2, threadsWhileOpen.size(),
                    () -> "expected one client with a single I/O thread for both hosts, got " + threadsWhileOpen);
            for (int attempt = 0; attempt < 500 && !httpClientThreadsOf(owner).isEmpty(); attempt++) {
                Thread.sleep(10);
            }
            assertEquals(List.of(), httpClientThreadsOf(owner), "the threads should end when the client is closed");
        } finally {
            jmeterThread.shutdownNow();
        }
    }

    private static List<String> httpClientThreadsOf(String owner) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .map(Thread::getName)
                .filter(name -> name.startsWith(owner + " httpclient5"))
                .sorted()
                .toList();
    }

    /**
     * The parallel downloads of embedded resources share the client of the thread, so its pool has to let each
     * of them have a connection. With the default of HttpClient, five per host, the downloads beyond that would
     * wait for a connection, which adds to their elapsed time.
     */
    @Test
    void opensAConnectionForEachParallelDownloadOverHttp11() throws Exception {
        try (TcpRelay relay = new TcpRelay(sharedServer.port())) {
            int downloads = 8;
            StringBuilder html = new StringBuilder("<html><body>");
            for (int i = 0; i < downloads; i++) {
                html.append("<img src='parallel-image").append(i).append(".png'>");
                // slow enough for all of the downloads to be in progress at the same time
                sharedServer.stubFor(get(urlEqualTo("/parallel-image" + i + ".png"))
                        .willReturn(aResponse().withStatus(200).withFixedDelay(250).withBody("image" + i)));
            }
            sharedServer.stubFor(get(urlEqualTo("/parallel-index.html")).willReturn(aResponse().withStatus(200)
                    .withHeader("Content-Type", "text/html").withBody(html.append("</body></html>").toString())));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/1.1");
            // as in the GUI, so connections are reused and only as many are opened as the pool allows at a time
            sampler.setUseKeepAlive(true);
            sampler.setImageParser(true);
            sampler.setConcurrentDwn(true);
            sampler.setConcurrentPool(Integer.toString(downloads));
            sampler.setRunningVersion(true);

            HTTPSampleResult result = sampler.sample(
                    new URL("http://localhost:" + relay.getPort() + "/parallel-index.html"), HTTPConstants.GET, false, 0);

            assertTrue(result.isSuccessful(), result::getResponseMessage);
            assertEquals(downloads + 1, result.getSubResults().length, "the page and its embedded resources");
            int connections = relay.getAcceptedConnections();
            assertTrue(connections >= downloads,
                    () -> "each of the " + downloads + " parallel downloads should have had a connection, but only "
                            + connections + " were opened");
        }
    }

    @Test
    void appliesHttp2ProtocolSettings() {
        H2Config config = HTTPHC5Impl.createHttp2Config();

        assertTrue(config.isCompressionEnabled(), "HPACK header compression");
        assertEquals(HTTPHC5Impl.DEFAULT_HTTP_2_INITIAL_WINDOW_SIZE, config.getInitialWindowSize(),
                "the 64 kB default of HTTP/2 throttles a download to that window per round trip");
        assertFalse(config.isPushEnabled(), "server push is dropped by JMeter, so it must not be announced");
        // the settings JMeter has no opinion on are left at the defaults of HttpClient
        assertEquals(H2Config.DEFAULT.getHeaderTableSize(), config.getHeaderTableSize());
        assertEquals(H2Config.DEFAULT.getMaxConcurrentStreams(), config.getMaxConcurrentStreams());
        assertEquals(H2Config.DEFAULT.getMaxFrameSize(), config.getMaxFrameSize());
    }

    @Test
    void overridesHttp2ProtocolSettingsWithJMeterProperties() {
        Properties properties = new Properties();
        properties.setProperty("httpclient5.h2.header_table_size", "4096");
        properties.setProperty("httpclient5.h2.header_compression", "false");
        properties.setProperty("httpclient5.h2.max_concurrent_streams", "42");
        properties.setProperty("httpclient5.h2.initial_window_size", "131072");
        properties.setProperty("httpclient5.h2.max_frame_size", "32768");
        properties.setProperty("httpclient5.h2.push_enabled", "true");

        H2Config config = HTTPHC5Impl.createHttp2Config(properties);

        assertEquals(4096, config.getHeaderTableSize());
        assertFalse(config.isCompressionEnabled());
        assertEquals(42, config.getMaxConcurrentStreams());
        assertEquals(131072, config.getInitialWindowSize());
        assertEquals(32768, config.getMaxFrameSize());
        assertTrue(config.isPushEnabled());
    }

    @Test
    void keepsHttp2ProtocolSettingsWhenAPropertyIsNotANumber() {
        Properties properties = new Properties();
        properties.setProperty("httpclient5.h2.initial_window_size", "not a number");

        assertEquals(HTTPHC5Impl.DEFAULT_HTTP_2_INITIAL_WINDOW_SIZE,
                HTTPHC5Impl.createHttp2Config(properties).getInitialWindowSize());
    }

    @Test
    void usesHttp2WhenSelected() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/http2")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/http2"), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("HTTP/2", result.getResponseHeaders().substring(0, "HTTP/2".length()));
    }

    @Test
    void uploadsMultipartFileOverHttp2WithoutBufferingItInMemory() throws Exception {
        Path upload = Files.createTempFile("jmeter-http2-upload-", ".bin");
        try {
            Files.write(upload, new byte[1_000_000]);
            sharedServer.stubFor(post(urlEqualTo("/upload-large")).willReturn(aResponse().withStatus(200)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            sampler.setMethod(HTTPConstants.POST);
            sampler.setDoMultipart(true);
            sampler.setHTTPFiles(new HTTPFileArg[] {
                    new HTTPFileArg(upload.toString(), "upload", "application/octet-stream") });

            HTTPSampleResult result = sampler.sample(
                    new URL("https://localhost:" + sharedServer.httpsPort() + "/upload-large"),
                    HTTPConstants.POST, false, 1);

            assertEquals("200", result.getResponseCode());
            assertEquals("HTTP/2", result.getResponseHeaders().substring(0, "HTTP/2".length()));
            assertTrue(result.getSentBytes() > 1_000_000,
                    () -> "the whole file should have been sent, but only " + result.getSentBytes() + " bytes were");
            // The request view must not hold the file contents, otherwise a large upload is in heap twice
            assertTrue(result.getQueryString().contains("<actual file content, not shown here>"),
                    () -> "file contents should be omitted from the request view: " + result.getQueryString());
            assertTrue(result.getQueryString().length() < 10_000,
                    () -> "request view should not contain the file, but is "
                            + result.getQueryString().length() + " characters long");
            sharedServer.verify(postRequestedFor(urlEqualTo("/upload-large")));
        } finally {
            Files.deleteIfExists(upload);
        }
    }

    @Test
    void resendsSpilledHttp2RequestBodyOnRedirect() throws Exception {
        Path upload = Files.createTempFile("jmeter-http2-upload-", ".bin");
        try {
            Files.write(upload, new byte[1_000_000]);
            sharedServer.stubFor(post(urlEqualTo("/redirect-spilled")).willReturn(
                    aResponse().withStatus(307).withHeader(HTTPConstants.HEADER_LOCATION, "/upload-spilled")));
            sharedServer.stubFor(post(urlEqualTo("/upload-spilled")).willReturn(aResponse().withStatus(200)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            sampler.setMethod(HTTPConstants.POST);
            sampler.setAutoRedirects(true);
            sampler.setDoMultipart(true);
            sampler.setHTTPFiles(new HTTPFileArg[] {
                    new HTTPFileArg(upload.toString(), "upload", "application/octet-stream") });

            HTTPSampleResult result = sampler.sample(
                    new URL("https://localhost:" + sharedServer.httpsPort() + "/redirect-spilled"),
                    HTTPConstants.POST, false, 1);

            assertEquals("200", result.getResponseCode(), result.getResponseMessage());
            sharedServer.verify(postRequestedFor(urlEqualTo("/upload-spilled")));
        } finally {
            Files.deleteIfExists(upload);
        }
    }

    @Test
    void readsHttp2ResponseWithoutContentTypeHeader() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/no-content-type"))
                .willReturn(aResponse().withStatus(200).withBody("no content type here")));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/no-content-type"),
                HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("no content type here", result.getResponseDataAsString());
    }

    @Test
    void readsHttp2ResponseThatIsLargerThanTheInMemoryBuffer() throws Exception {
        byte[] body = new byte[2_000_000];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) i;
        }
        sharedServer.stubFor(get(urlEqualTo("/large")).willReturn(aResponse().withStatus(200).withBody(body)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/large"), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertArrayEquals(body, result.getResponseData());
        assertEquals(body.length, result.getBodySizeAsLong());
    }

    /**
     * Only the MD5 digest of the body is stored, which must not make the sample report the size of the
     * digest instead of the bytes that were received, which is what Received KB/sec is computed from. A
     * compressed body is reported with its compressed size. HttpClient4 is the reference.
     */
    @ParameterizedTest
    @CsvSource({
            "HttpClient4, HTTP/1.1, identity",
            "HttpClient4, HTTP/1.1, gzip",
            "HttpClient5, HTTP/1.1, identity",
            "HttpClient5, HTTP/1.1, gzip",
            "HttpClient5, HTTP/2, identity",
            "HttpClient5, HTTP/2, gzip"})
    void reportsTheReceivedBodySizeWhenOnlyTheMd5IsStored(String implementation, String httpVersion,
            String contentEncoding) throws Exception {
        byte[] body = new byte[200_000];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 251);
        }
        byte[] sent = "gzip".equals(contentEncoding) ? gzip(body) : body;
        String path = "/md5/" + implementation + "/" + httpVersion.replace('/', '_') + "/" + contentEncoding;
        ResponseDefinitionBuilder response = aResponse().withStatus(200)
                .withHeader(HttpHeaders.CONTENT_LENGTH, Integer.toString(sent.length))
                .withBody(sent);
        if ("gzip".equals(contentEncoding)) {
            response.withHeader(HttpHeaders.CONTENT_ENCODING, contentEncoding);
        }
        sharedServer.stubFor(get(urlEqualTo(path)).willReturn(response));
        HTTPSamplerBase sampler = HTTPSamplerFactory.newInstance(implementation);
        sampler.setHttpVersion(httpVersion);
        sampler.setMD5(true);

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + path), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode(), result::getResponseMessage);
        assertEquals(32, result.getResponseData().length, "only the MD5 digest should be stored");
        assertEquals(sent.length, result.getBodySizeAsLong(), "the received body size should be reported");
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(compressed)) {
            out.write(data);
        }
        return compressed.toByteArray();
    }

    @Test
    void interruptsPendingHttp2Request() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            sharedServer.stubFor(get(urlEqualTo("/interrupted")).willReturn(aResponse().withFixedDelay(10_000)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);

            Future<?> sample = executor.submit(() -> implementation.sample(
                    new URL("https://localhost:" + sharedServer.httpsPort() + "/interrupted"),
                    HTTPConstants.GET, false, 1));

            boolean interrupted = false;
            for (int attempt = 0; attempt < 100 && !interrupted; attempt++) {
                interrupted = implementation.interrupt();
                if (!interrupted) {
                    Thread.sleep(10);
                }
            }

            assertTrue(interrupted, "the HTTP/2 response future should be cancellable");
            sample.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void recordsHttp2LatencyBeforeDribbledResponseBodyCompletes() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/http2dribbled"))
                .willReturn(aResponse().withStatus(200).withBody(new byte[10_000]).withChunkedDribbleDelay(5, 200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/http2dribbled"),
                HTTPConstants.GET, false, 1);

        assertTrue(result.getTime() - result.getLatency() >= 80,
                "HTTP/2 latency should exclude the dribbled response body");
    }

    /**
     * HttpClient applies the response timeout only to HTTP/1.1 connections, as it can set it as socket
     * timeout of the connection only, which all streams of an HTTP/2 connection share. A server that
     * accepts the stream and never answers must still fail the sample once the timeout expires, like it
     * does over HTTP/1.1, instead of blocking the thread until the test is stopped.
     */
    @Test
    @org.junit.jupiter.api.Timeout(60)
    void failsNegotiatedHttp2SampleWhenServerDoesNotRespondWithinResponseTimeout() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/silent")).willReturn(aResponse().withStatus(200).withFixedDelay(20_000)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");
        sampler.setResponseTimeout("300");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/silent"), HTTPConstants.GET, false, 1);

        assertResponseTimedOut(result, 300);
    }

    @Test
    @org.junit.jupiter.api.Timeout(60)
    void failsStrictHttp2SampleWhenServerDoesNotRespondWithinResponseTimeout() throws Exception {
        try (StallingHttp2Server server = new StallingHttp2Server(false)) {
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2 Strict");
            sampler.setResponseTimeout("300");

            HTTPSampleResult result = sampler.sample(
                    new URL("http://localhost:" + server.getPort() + "/silent"), HTTPConstants.GET, false, 1);

            assertResponseTimedOut(result, 300);
        }
    }

    @Test
    @org.junit.jupiter.api.Timeout(60)
    void failsHttp2SampleWhenResponseBodyStallsLongerThanResponseTimeout() throws Exception {
        try (StallingHttp2Server server = new StallingHttp2Server(true)) {
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2 Strict");
            sampler.setResponseTimeout("300");

            HTTPSampleResult result = sampler.sample(
                    new URL("http://localhost:" + server.getPort() + "/stalled"), HTTPConstants.GET, false, 1);

            assertResponseTimedOut(result, 300);
        }
    }

    /**
     * The response timeout limits each wait for the server, not the whole exchange, so a response that
     * keeps arriving in chunks must not fail even though it takes longer than the timeout in total.
     */
    @Test
    @org.junit.jupiter.api.Timeout(60)
    void doesNotFailHttp2SampleWhileResponseDataKeepsArrivingWithinResponseTimeout() throws Exception {
        // a chunk every 250 ms, so the exchange takes about 2.5 s, well beyond the timeout
        sharedServer.stubFor(get(urlEqualTo("/trickle"))
                .willReturn(aResponse().withStatus(200).withBody(new byte[10_000]).withChunkedDribbleDelay(10, 2_500)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");
        sampler.setResponseTimeout("1500");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/trickle"), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode(), result::getResponseMessage);
        assertEquals("HTTP/2", result.getResponseHeaders().substring(0, "HTTP/2".length()));
        assertEquals(10_000, result.getResponseData().length);
        assertTrue(result.getTime() > 1500,
                () -> "the exchange should have taken longer than the response timeout, but took "
                        + result.getTime() + " ms");
    }

    private static void assertResponseTimedOut(HTTPSampleResult result, int timeoutMillis) {
        assertFalse(result.isSuccessful(), "the sample should have failed with a response timeout");
        assertEquals("Non HTTP response code: java.net.SocketTimeoutException", result.getResponseCode(),
                result::getResponseMessage);
        assertTrue(result.getTime() >= timeoutMillis - 50 && result.getTime() < 10_000,
                () -> "the sample should have failed after the response timeout of " + timeoutMillis
                        + " ms, but took " + result.getTime() + " ms");
    }

    @Test
    void fallsBackToHttp11WhenServerDoesNotSupportHttp2() throws Exception {
        sharedHttp11HttpsServer.stubFor(get(urlEqualTo("/fallback")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedHttp11HttpsServer.httpsPort() + "/fallback"),
                HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("HTTP/1.1", result.getResponseHeaders().substring(0, "HTTP/1.1".length()));
    }

    private static String httpUrl(String path) {
        return "http://localhost:" + sharedServer.port() + path;
    }

    @Test
    void usesHttp2WithProxy() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/http2proxy")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");
        sampler.setProxyHost("localhost");
        sampler.setProxyPortInt(Integer.toString(sharedServer.port()));

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/http2proxy")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
    }

    @Test
    void usesHttp11WhenSelected() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/http11")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/http11")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("HTTP/1.1", result.getResponseHeaders().substring(0, "HTTP/1.1".length()));
    }

    @Test
    void usesJMeterSslContextForHttp11() throws Exception {
        sharedHttp11HttpsServer.stubFor(get(urlEqualTo("/https11")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedHttp11HttpsServer.httpsPort() + "/https11"),
                HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("HTTP/1.1", result.getResponseHeaders().substring(0, "HTTP/1.1".length()));
    }

    @Test
    void latencyDoesNotExceedElapsedTimeWhenResponseBodyIsDribbled() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/dribbled"))
                .willReturn(aResponse().withStatus(200).withBody(new byte[10_000]).withChunkedDribbleDelay(5, 150)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/dribbled")), HTTPConstants.GET, false, 1);

        assertTrue(result.getLatency() <= result.getTime(),
                "latency should not exceed elapsed time");
    }

    @Test
    void setsSentBytesCorrectlyForGetRequest() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/sentBytesGet")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/sentBytesGet")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals(wireSize(singleRequest(sharedServer, "/sentBytesGet")), result.getSentBytes(),
                "sentBytes should be the number of bytes the server received");
    }

    @Test
    void setsSentBytesCorrectlyForPostRequest() throws Exception {
        sharedServer.stubFor(post(urlEqualTo("/sentBytesPost")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");
        sampler.setPostBodyRaw(true);
        sampler.addNonEncodedArgument("", "hello world", "");

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/sentBytesPost")), HTTPConstants.POST, false, 1);

        assertEquals("200", result.getResponseCode());
        LoggedRequest request = singleRequest(sharedServer, "/sentBytesPost");
        assertArrayEquals("hello world".getBytes(StandardCharsets.UTF_8), request.getBody());
        assertEquals(wireSize(request), result.getSentBytes(),
                "sentBytes should cover the request line, the headers and the body");
    }

    /** Returns the only request the server received for the given path. */
    private static LoggedRequest singleRequest(WireMockServer server, String path) {
        List<LoggedRequest> requests = server.findAll(anyRequestedFor(urlEqualTo(path)));
        assertEquals(1, requests.size(), () -> "expected exactly one request for " + path + ", got " + requests);
        return requests.get(0);
    }

    /** Number of bytes the given request occupies on an HTTP/1.1 connection. */
    private static long wireSize(LoggedRequest request) {
        StringBuilder head = new StringBuilder()
                .append(request.getMethod().getName()).append(' ')
                .append(request.getUrl()).append(' ')
                .append(HTTPConstants.HTTP_1_1).append("\r\n");
        for (HttpHeader header : request.getHeaders().all()) {
            for (String value : header.values()) {
                head.append(header.key()).append(": ").append(value).append("\r\n");
            }
        }
        head.append("\r\n");
        return head.toString().getBytes(StandardCharsets.ISO_8859_1).length + request.getBody().length;
    }

    @Test
    void sendsConditionalRequestForCachedResource() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/cache"))
                .willReturn(aResponse().withHeader("ETag", "cache-tag").withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setCacheManager(new CacheManager());
        URL url = new URL(httpUrl("/cache"));

        assertEquals("200", sampler.sample(url, HTTPConstants.GET, false, 1).getResponseCode());
        assertEquals("200", sampler.sample(url, HTTPConstants.GET, false, 1).getResponseCode());

        sharedServer.verify(1, getRequestedFor(urlEqualTo("/cache"))
                .withHeader("If-None-Match", WireMock.equalTo("cache-tag")));
    }

    @Test
    void updatesSampleUrlAfterAutomaticRedirect() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/start")).willReturn(
                aResponse().withStatus(302).withHeader(HTTPConstants.HEADER_LOCATION, "/target/page")));
        sharedServer.stubFor(get(urlEqualTo("/target/page")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setAutoRedirects(true);

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/start")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals(httpUrl("/target/page"), result.getUrlAsString());
    }

    @Test
    void storesCookiesOfTheRedirectTargetAgainstTheRedirectUrl() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/login")).willReturn(
                aResponse().withStatus(302).withHeader(HTTPConstants.HEADER_LOCATION, "/session/page")));
        sharedServer.stubFor(get(urlEqualTo("/session/page")).willReturn(
                aResponse().withStatus(200).withHeader(HTTPConstants.HEADER_SET_COOKIE, "sid=42")));
        CookieManager cookieManager = new CookieManager();
        cookieManager.testStarted();
        HTTPSamplerBase sampler = newSampler();
        sampler.setCookieManager(cookieManager);
        sampler.setAutoRedirects(true);

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/login")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        // the default path of the cookie is derived from the URL it was received from
        assertEquals("sid=42", cookieManager.getCookieHeaderForURL(new URL(httpUrl("/session/page"))));
        assertNull(cookieManager.getCookieHeaderForURL(new URL(httpUrl("/elsewhere"))));
    }

    @Test
    void failsRedirectWithoutLocationHeader() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/noLocation")).willReturn(aResponse().withStatus(302)));
        HTTPSamplerBase sampler = newSampler();

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/noLocation")), HTTPConstants.GET, false, 1);

        assertFalse(result.isSuccessful());
        assertTrue(result.getResponseCode().contains(IllegalArgumentException.class.getName()),
                "Expected an IllegalArgumentException, but got " + result.getResponseCode());
    }

    @Test
    void sendsBasicCredentialsFromAuthorizationManager() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/auth"))
                .withHeader("Authorization", WireMock.equalTo("Basic dXNlcjpwYXNz"))
                .willReturn(aResponse().withStatus(200)));
        sharedServer.stubFor(get(urlEqualTo("/auth")).atPriority(10)
                .willReturn(aResponse().withHeader("WWW-Authenticate", "Basic realm=\"test\"").withStatus(401)));
        AuthManager authManager = new AuthManager();
        authManager.set(-1, httpUrl("/"), "user", "pass", "", "", AuthManager.Mechanism.BASIC);
        HTTPSamplerBase sampler = newSampler();
        sampler.setAuthManager(authManager);

        assertEquals("200", sampler.sample(new URL(httpUrl("/auth")), HTTPConstants.GET, false, 1).getResponseCode());
    }

    @Test
    @SuppressWarnings("deprecation") // The GSS based auth schemes of HttpClient 5 have no replacement yet
    void sendsNegotiateCredentialsForKerberosAuthorization() throws Exception {
        AuthManager authManager = new AuthManager();
        authManager.set(-1, "http://kerberos.example.invalid/", "user", "pass", "", "", AuthManager.Mechanism.KERBEROS);
        HTTPSamplerBase sampler = newSampler();
        sampler.setAuthManager(authManager);
        HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);
        URL url = new URL("http://kerberos.example.invalid/protected");
        HttpUriRequestBase request = new HttpUriRequestBase(HTTPConstants.GET, url.toURI());

        HttpClientContext context =
                implementation.createHttpClientContext(url, implementation.createHttpClientKey(url), request);

        Lookup<AuthSchemeFactory> authSchemes = context.getAuthSchemeRegistry();
        assertNotNull(authSchemes, "the Kerberos auth schemes have to be registered for the request");
        assertNotNull(authSchemes.lookup(StandardAuthScheme.SPNEGO), "Negotiate has to be supported");
        assertNotNull(authSchemes.lookup(StandardAuthScheme.KERBEROS), "Kerberos has to be supported");
        assertEquals(List.of(StandardAuthScheme.SPNEGO, StandardAuthScheme.KERBEROS),
                new ArrayList<>(request.getConfig().getTargetPreferredAuthSchemes()),
                "HttpClient 5 only prefers Bearer, Digest and Basic by default");
        assertNotNull(context.getCredentialsProvider().getCredentials(
                        new AuthScope(null, "kerberos.example.invalid", 80, null, StandardAuthScheme.SPNEGO), context),
                "the Negotiate scheme needs credentials to authenticate with");
        assertFalse(request.containsHeader(HttpHeaders.AUTHORIZATION),
                "the credentials of a Kerberos authorization are only used to log in to the KDC");
    }

    @Test
    void keepsDefaultAuthSchemesWithoutKerberosAuthorization() throws Exception {
        AuthManager authManager = new AuthManager();
        authManager.set(-1, "http://basic.example.invalid/", "user", "pass", "", "", AuthManager.Mechanism.BASIC);
        HTTPSamplerBase sampler = newSampler();
        sampler.setAuthManager(authManager);
        HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);
        URL url = new URL("http://basic.example.invalid/protected");
        HttpUriRequestBase request = new HttpUriRequestBase(HTTPConstants.GET, url.toURI());

        HttpClientContext context =
                implementation.createHttpClientContext(url, implementation.createHttpClientKey(url), request);

        assertNull(context.getAuthSchemeRegistry(), "the client should use its default auth schemes");
        assertNull(request.getConfig(), "the request configuration should be left alone");
    }

    @Test
    @SuppressWarnings("deprecation") // The GSS based auth schemes of HttpClient 5 have no replacement yet
    void negotiatesWithAProxyThatHasNoCredentialsConfigured() throws Exception {
        HTTPSamplerBase sampler = newSampler();
        sampler.setProxyHost("proxy.example.invalid");
        sampler.setProxyPortInt("8080");
        HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);
        URL url = new URL("http://target.example.invalid/resource");
        HttpUriRequestBase request = new HttpUriRequestBase(HTTPConstants.GET, url.toURI());

        HttpClientContext context =
                implementation.createHttpClientContext(url, implementation.createHttpClientKey(url), request);

        Lookup<AuthSchemeFactory> authSchemes = context.getAuthSchemeRegistry();
        assertNotNull(authSchemes, "the Kerberos auth schemes have to be registered for the request");
        assertNotNull(authSchemes.lookup(StandardAuthScheme.SPNEGO), "Negotiate has to be supported");
        assertEquals(List.of(StandardAuthScheme.SPNEGO, StandardAuthScheme.KERBEROS, StandardAuthScheme.BEARER,
                        StandardAuthScheme.NTLM, StandardAuthScheme.DIGEST, StandardAuthScheme.BASIC),
                new ArrayList<>(request.getConfig().getProxyPreferredAuthSchemes()),
                "a proxy challenging with Negotiate has to be answered with a Kerberos token");
        assertNull(request.getConfig().getTargetPreferredAuthSchemes(),
                "the target is not covered by a Kerberos authorization");
        assertNotNull(context.getCredentialsProvider().getCredentials(
                        new AuthScope(null, "proxy.example.invalid", 8080, null, StandardAuthScheme.SPNEGO), context),
                "the Negotiate scheme needs credentials to authenticate with");
    }

    @Test
    @SuppressWarnings("deprecation") // The GSS based auth schemes of HttpClient 5 have no replacement yet
    void negotiatesWithAProxyCoveredByAKerberosAuthorization() throws Exception {
        AuthManager authManager = new AuthManager();
        authManager.set(-1, "http://proxy.example.invalid:8080", "user", "pass", "", "",
                AuthManager.Mechanism.KERBEROS);
        HTTPSamplerBase sampler = newSampler();
        sampler.setAuthManager(authManager);
        sampler.setProxyHost("proxy.example.invalid");
        sampler.setProxyPortInt("8080");
        sampler.setProxyUser("user");
        sampler.setProxyPass("pass");
        HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);
        URL url = new URL("http://target.example.invalid/resource");
        HttpUriRequestBase request = new HttpUriRequestBase(HTTPConstants.GET, url.toURI());

        HttpClientContext context =
                implementation.createHttpClientContext(url, implementation.createHttpClientKey(url), request);

        assertNotNull(context.getAuthSchemeRegistry(), "the Kerberos auth schemes have to be registered");
        assertEquals(StandardAuthScheme.SPNEGO,
                new ArrayList<>(request.getConfig().getProxyPreferredAuthSchemes()).get(0),
                "a Kerberos authorization for the proxy has to be preferred over the password based schemes");
    }

    @Test
    void keepsDefaultAuthSchemesForAProxyWithCredentials() throws Exception {
        HTTPSamplerBase sampler = newSampler();
        sampler.setProxyHost("proxy.example.invalid");
        sampler.setProxyPortInt("8080");
        sampler.setProxyUser("user");
        sampler.setProxyPass("pass");
        HTTPHC5Impl implementation = new HTTPHC5Impl(sampler);
        URL url = new URL("http://target.example.invalid/resource");
        HttpUriRequestBase request = new HttpUriRequestBase(HTTPConstants.GET, url.toURI());

        HttpClientContext context =
                implementation.createHttpClientContext(url, implementation.createHttpClientKey(url), request);

        assertNull(context.getAuthSchemeRegistry(), "the client should use its default auth schemes");
        assertNull(request.getConfig(), "the request configuration should be left alone");
    }

    @Test
    void authenticatesWithConfiguredProxyCredentials() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/proxy"))
                .withHeader("Proxy-Authorization", WireMock.equalTo("Basic dXNlcjpwYXNz"))
                .willReturn(aResponse().withStatus(200)));
        sharedServer.stubFor(get(urlEqualTo("/proxy")).atPriority(10)
                .willReturn(aResponse().withHeader("Proxy-Authenticate", "Basic realm=\"proxy\"").withStatus(407)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setProxyHost("localhost");
        sampler.setProxyPortInt(Integer.toString(sharedServer.port()));
        sampler.setProxyUser("user");
        sampler.setProxyPass("pass");

        assertEquals("200", sampler.sample(new URL(httpUrl("/proxy")), HTTPConstants.GET, false, 1).getResponseCode());
    }

    @Test
    void setsConnectTimeForHttp11() throws Exception {
        SampleResult result = new SampleResult();
        result.sampleStart();
        HttpClientContext context = HttpClientContext.create();
        context.setAttribute(HTTPHC5Impl.CONTEXT_ATTRIBUTE_SAMPLER_RESULT, result);
        HttpClientConnectionManager connectionManager =
                new HTTPHC5Impl.ConnectTimeMeasuringConnectionManager(new SlowConnectingConnectionManager(50));

        connectionManager.connect(null, null, context);
        result.sampleEnd();

        assertTrue(result.getConnectTime() >= 50,
                "connectTime should cover the time spent connecting, but was " + result.getConnectTime());
        assertTrue(result.getConnectTime() <= result.getTime(),
                "connectTime should not exceed the elapsed time");
    }

    /** Connection manager that only supports {@code connect} and takes a well-known amount of time for it. */
    private static final class SlowConnectingConnectionManager implements HttpClientConnectionManager {

        private final long connectDurationMillis;

        SlowConnectingConnectionManager(long connectDurationMillis) {
            this.connectDurationMillis = connectDurationMillis;
        }

        @Override
        public LeaseRequest lease(String id, HttpRoute route, Timeout requestTimeout, Object state) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void release(ConnectionEndpoint endpoint, Object newState, TimeValue validDuration) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void connect(ConnectionEndpoint endpoint, TimeValue connectTimeout, HttpContext context) throws IOException {
            try {
                Thread.sleep(connectDurationMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }

        @Override
        public void upgrade(ConnectionEndpoint endpoint, HttpContext context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close(CloseMode closeMode) {
            // nothing to close
        }

        @Override
        public void close() {
            // nothing to close
        }
    }

    @Test
    void setsConnectTimeForHttp2() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/connectTime2")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/2");

        HTTPSampleResult result = sampler.sample(
                new URL("https://localhost:" + sharedServer.httpsPort() + "/connectTime2"),
                HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertTrue(result.getConnectTime() > 0,
                "connectTime should be greater than 0, but was " + result.getConnectTime());
        assertTrue(result.getConnectTime() <= result.getTime(),
                "connectTime should not exceed the elapsed time");
    }

    /**
     * A pooled HTTP/2 connection that the server dropped while the thread was idle must not be handed
     * out as it is. What triggers this is the idle gap between two samples, not the number of requests,
     * so the test waits out {@code httpclient5.validate_after_inactivity} between the two samples and
     * only then lets the connection die, while the client still believes it is usable.
     *
     * <p>Without the re-validation the second request is written to that connection and the sample
     * fails with {@code ConnectionClosedException}, which is what
     * {@link #doesNotRevalidatePooledHttp2ConnectionWithoutAnIdleGap()} pins down.
     */
    @Test
    @ResourceLock("HTTPHC5Impl.validateAfterInactivityMillis")
    void revalidatesPooledHttp2ConnectionAfterIdleGap() throws Exception {
        long validateAfterInactivity = 100;
        long configuredValidateAfterInactivity = HTTPHC5Impl.validateAfterInactivityMillis;
        HTTPHC5Impl.validateAfterInactivityMillis = validateAfterInactivity;
        try (TcpRelay relay = new TcpRelay(sharedServer.httpsPort())) {
            sharedServer.stubFor(get(urlEqualTo("/idle")).willReturn(aResponse().withStatus(200)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            sampler.setResponseTimeout("30000");
            URL url = new URL("https://localhost:" + relay.getPort() + "/idle");

            assertEquals("200", sampler.sample(url, HTTPConstants.GET, false, 1).getResponseCode());

            Thread.sleep(validateAfterInactivity * 2);
            relay.dropConnectionOnNextRequest();

            // the same sampler on the same thread, so the cached HTTP/2 client and its pool are reused
            HTTPSampleResult result = sampler.sample(url, HTTPConstants.GET, false, 1);

            assertEquals("200", result.getResponseCode(),
                    "the stale pooled connection should have been replaced, but the sample failed with "
                            + result.getResponseMessage());
            assertEquals(2, relay.getAcceptedConnections(),
                    "the stale connection should have been discarded and replaced by a new one");
        } finally {
            HTTPHC5Impl.validateAfterInactivityMillis = configuredValidateAfterInactivity;
        }
    }

    /**
     * Counterpart of {@link #revalidatesPooledHttp2ConnectionAfterIdleGap()} which documents the
     * behaviour the re-validation fixes: without an idle gap the connection is leased without being
     * checked, so the request itself runs into the connection the server has already given up on.
     */
    @Test
    @ResourceLock("HTTPHC5Impl.validateAfterInactivityMillis")
    void doesNotRevalidatePooledHttp2ConnectionWithoutAnIdleGap() throws Exception {
        try (TcpRelay relay = new TcpRelay(sharedServer.httpsPort())) {
            sharedServer.stubFor(get(urlEqualTo("/busy")).willReturn(aResponse().withStatus(200)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            sampler.setResponseTimeout("30000");
            URL url = new URL("https://localhost:" + relay.getPort() + "/busy");

            assertEquals("200", sampler.sample(url, HTTPConstants.GET, false, 1).getResponseCode());
            relay.dropConnectionOnNextRequest();

            HTTPSampleResult result = sampler.sample(url, HTTPConstants.GET, false, 1);

            assertFalse(result.isSuccessful(),
                    "a connection reused within the validation interval is not checked, so the request "
                            + "is expected to run into the dropped connection");
        }
    }

    @Test
    @ResourceLock("Log4j.PoolingAsyncClientConnectionManager")
    void returnsHttp2SampleOnlyOnceItsConnectionIsBackInThePool() throws Exception {
        try (TcpRelay relay = new TcpRelay(sharedServer.httpsPort());
                SlowConnectionRelease slowRelease = new SlowConnectionRelease()) {
            sharedServer.stubFor(get(urlEqualTo("/release")).willReturn(aResponse().withStatus(200)));
            HTTPSamplerBase sampler = newSampler();
            sampler.setHttpVersion("HTTP/2");
            URL url = new URL("https://localhost:" + relay.getPort() + "/release");

            assertEquals("200", sampler.sample(url, HTTPConstants.GET, false, 1).getResponseCode());
            HTTPSampleResult second = sampler.sample(url, HTTPConstants.GET, false, 1);

            assertEquals("200", second.getResponseCode());
            assertEquals(1, relay.getAcceptedConnections(),
                    "the second sample should have reused the connection of the first one");
            assertTrue(second.getTime() < SlowConnectionRelease.DELAY_MILLIS,
                    () -> "the wait for the release should not count in the elapsed time: " + second.getTime());
            assertTrue(slowRelease.delayedReleases() > 0, "the release of the connection should have been delayed");
        }
    }

    @Test
    void keepsTheInterruptFlagWhenInterruptedWhileWaitingForTheRelease() {
        HttpClientContext context = HttpClientContext.create();
        AsyncConnectionRelease.attach(context);
        Thread.currentThread().interrupt();

        AsyncConnectionRelease.await(context);

        assertTrue(Thread.interrupted(), "the interrupt should be left for the caller");
    }

    private static final class SlowConnectionRelease extends AbstractAppender implements AutoCloseable {

        private static final int DELAY_MILLIS = 200;

        private static final String LOGGER_NAME = PoolingAsyncClientConnectionManager.class.getName();

        private final AtomicInteger delayedReleases = new AtomicInteger();

        SlowConnectionRelease() {
            super("slow-connection-release", null, null, true, Property.EMPTY_ARRAY);
            start();
            Configurator.setLevel(LOGGER_NAME, Level.DEBUG);
            LoggerContext context = LoggerContext.getContext(false);
            context.getConfiguration().getLoggerConfig(LOGGER_NAME).addAppender(this, Level.DEBUG, null);
            context.updateLoggers();
        }

        @Override
        public void append(LogEvent event) {
            // Intercept HttpClient's internal "{} releasing endpoint" message to block the single I/O reactor
            // thread just before it returns the connection to the pool.
            if (event.getMessage().getFormattedMessage().endsWith("releasing endpoint")) {
                delayedReleases.incrementAndGet();
                try {
                    Thread.sleep(DELAY_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        int delayedReleases() {
            return delayedReleases.get();
        }

        @Override
        public void close() {
            LoggerContext context = LoggerContext.getContext(false);
            context.getConfiguration().getLoggerConfig(LOGGER_NAME).removeAppender(getName());
            Configurator.setLevel(LOGGER_NAME, (Level) null);
            context.updateLoggers();
            stop();
        }
    }

    @Test
    void sendsHostHeaderOfTheHeaderManagerWithoutItsDefaultPort() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/host-default-port")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");
        HeaderManager headerManager = new HeaderManager();
        headerManager.add(new Header(HTTPConstants.HEADER_HOST, "example.com:80"));
        sampler.setHeaderManager(headerManager);

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/host-default-port")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("example.com",
                singleRequest(sharedServer, "/host-default-port").getHeader(HTTPConstants.HEADER_HOST),
                "the default port should be stripped from the Host header, like HttpClient4 does");
    }

    @Test
    void keepsANonDefaultPortOfTheHostHeaderOfTheHeaderManager() throws Exception {
        sharedServer.stubFor(get(urlEqualTo("/host-non-default-port")).willReturn(aResponse().withStatus(200)));
        HTTPSamplerBase sampler = newSampler();
        sampler.setHttpVersion("HTTP/1.1");
        HeaderManager headerManager = new HeaderManager();
        headerManager.add(new Header(HTTPConstants.HEADER_HOST, "example.com:8080"));
        sampler.setHeaderManager(headerManager);

        HTTPSampleResult result = sampler.sample(
                new URL(httpUrl("/host-non-default-port")), HTTPConstants.GET, false, 1);

        assertEquals("200", result.getResponseCode());
        assertEquals("example.com:8080",
                singleRequest(sharedServer, "/host-non-default-port").getHeader(HTTPConstants.HEADER_HOST));
    }

    @Test
    void reportsSmallElapsedTimeWhenSetupRequestFails() throws Exception {
        HTTPSamplerBase sampler = newSampler();
        sampler.setContentEncoding("invalid-charset-name-12345");
        sampler.addNonEncodedArgument("key", "value", "=");
        sampler.setMethod(HTTPConstants.POST);

        HTTPSampleResult result = sampler.sample(new URL("http://localhost:12345/"), HTTPConstants.POST, false, 1);

        assertFalse(result.isSuccessful());
        assertTrue(result.getStartTime() > 0, "Start time should be set");
        assertTrue(result.getEndTime() >= result.getStartTime(), "End time should be >= start time");
        assertTrue(result.getTime() >= 0 && result.getTime() < 10000,
                "Elapsed time should be small, but was " + result.getTime());
    }

    private static HTTPSamplerBase newSampler() {
        return HTTPSamplerFactory.newInstance("HttpClient5");
    }
}
