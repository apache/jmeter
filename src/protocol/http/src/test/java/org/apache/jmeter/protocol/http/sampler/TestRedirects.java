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
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.RequestMethod;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;

@Execution(ExecutionMode.CONCURRENT)
class TestRedirects {

    private static WireMockServer server;

    @BeforeAll
    static void startServer() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();

        for (int statusCode : Arrays.asList(300, 301, 302, 303, 304, 305, 306, 307, 308)) {
            server.stubFor(any(urlPathEqualTo("/redirect/" + statusCode)).willReturn(
                    aResponse().withHeader("Location", server.url("/redirected")).withStatus(statusCode)));
        }

        List<String> httpMethods = Arrays.asList("HEAD", "GET", "POST", "PUT", "DELETE");
        for (String httpImpl : HTTPSamplerFactory.getImplementations()) {
            for (int statusCode : Arrays.asList(301, 302, 303, 307, 308)) {
                for (String method : httpMethods) {
                    String expectedMethod = expectedMethodForRedirect(statusCode, method);
                    String originPath = "/method/" + httpImpl + "/" + statusCode + "/" + method;
                    String targetPath = "/target/" + httpImpl + "/" + statusCode + "/" + method;
                    server.stubFor(any(urlPathEqualTo(originPath)).willReturn(
                            aResponse().withHeader("Location", server.url(targetPath))
                                    .withStatus(statusCode)));
                    server.stubFor(WireMock.request(expectedMethod, urlPathEqualTo(targetPath))
                            .atPriority(1)
                            .willReturn(aResponse().withStatus(200)));
                    server.stubFor(any(urlPathEqualTo(targetPath))
                            .atPriority(10)
                            .willReturn(aResponse().withStatus(405)));
                }
            }
            // POST /a -> 307 -> POST /b -> 301 -> GET /c
            String prefix = "/chain/" + httpImpl;
            server.stubFor(any(urlPathEqualTo(prefix + "/a")).willReturn(
                    aResponse().withHeader("Location", server.url(prefix + "/b")).withStatus(307)));
            server.stubFor(any(urlPathEqualTo(prefix + "/b")).willReturn(
                    aResponse().withHeader("Location", server.url(prefix + "/c")).withStatus(301)));
            server.stubFor(any(urlPathEqualTo(prefix + "/c")).willReturn(
                    aResponse().withStatus(200)));
        }
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop();
        }
    }

    @AfterEach
    void closeClients() {
        HTTPHC5Impl.closeClientsOfCurrentThread();
    }

    private static String expectedMethodForRedirect(int statusCode, String method) {
        return switch (statusCode) {
            case 307, 308 -> method;
            default -> "HEAD".equals(method) ? "HEAD" : "GET";
        };
    }

    public static List<Arguments> redirectionParams() {
        List<Arguments> res = new ArrayList<>();
        List<String> httpMethods = Arrays.asList("HEAD", "GET", "POST", "PUT", "DELETE");
        for (String httpImpl : HTTPSamplerFactory.getImplementations()) {
            for (int statusCode : Arrays.asList(301, 302, 303, 307, 308)) {
                for (String method : httpMethods) {
                    res.add(Arguments.of(httpImpl, statusCode, true, method));
                }
            }
            for (int statusCode : Arrays.asList(300, 304, 305, 306)) {
                for (String method : httpMethods) {
                    res.add(Arguments.of(httpImpl, statusCode, false, method));
                }
            }
        }
        return res;
    }

    @ParameterizedTest
    @MethodSource("redirectionParams")
    void testRedirect(String httpImpl, int redirectCode, boolean shouldRedirect, String method)
            throws MalformedURLException {
        HTTPSamplerBase http = HTTPSamplerFactory.newInstance(httpImpl);
        http.setAutoRedirects(false);
        HTTPSampleResult res = http.sample(new URL(server.url("/redirect/" + redirectCode)), method, false, 1);
        if (shouldRedirect) {
            Assertions.assertEquals(server.url("/redirected"), res.getRedirectLocation());
        } else {
            Assertions.assertNull(res.getRedirectLocation());
        }
        Assertions.assertEquals("" + redirectCode, res.getResponseCode());
    }

    public static List<Arguments> methodPreservationParams() {
        List<Arguments> res = new ArrayList<>();
        List<String> httpMethods = Arrays.asList("HEAD", "GET", "POST", "PUT", "DELETE");
        for (String httpImpl : HTTPSamplerFactory.getImplementations()) {
            for (int statusCode : Arrays.asList(301, 302, 303, 307, 308)) {
                for (String method : httpMethods) {
                    res.add(Arguments.of(httpImpl, statusCode, method,
                            expectedMethodForRedirect(statusCode, method)));
                }
            }
        }
        return res;
    }

    @ParameterizedTest
    @MethodSource("methodPreservationParams")
    void testMethodPreservationOnRedirect(String httpImpl, int redirectCode,
            String originalMethod, String expectedMethod) throws MalformedURLException {
        HTTPSamplerBase http = HTTPSamplerFactory.newInstance(httpImpl);
        http.setAutoRedirects(false);
        http.setFollowRedirects(true);

        String originPath = "/method/" + httpImpl + "/" + redirectCode + "/" + originalMethod;
        String targetPath = "/target/" + httpImpl + "/" + redirectCode + "/" + originalMethod;
        HTTPSampleResult res = http.sample(new URL(server.url(originPath)),
                originalMethod, false, 1);

        Assertions.assertEquals("200", res.getResponseCode(),
                String.format("[%s] %s %d: expected final 200", httpImpl, originalMethod, redirectCode));
        Assertions.assertEquals(expectedMethod, res.getHTTPMethod(),
                String.format("[%s] %s %d: expected method %s", httpImpl, originalMethod, redirectCode, expectedMethod));

        server.verify(1, new RequestPatternBuilder(
                RequestMethod.fromString(expectedMethod), urlPathEqualTo(targetPath)));
    }

    public static List<Arguments> redirectChainParams() {
        return Arrays.stream(HTTPSamplerFactory.getImplementations())
                .map(Arguments::of)
                .collect(Collectors.toList());
    }

    @ParameterizedTest
    @MethodSource("redirectChainParams")
    void testRedirectChain307Then301(String httpImpl) throws MalformedURLException {
        HTTPSamplerBase http = HTTPSamplerFactory.newInstance(httpImpl);
        http.setAutoRedirects(false);
        http.setFollowRedirects(true);

        String prefix = "/chain/" + httpImpl;
        HTTPSampleResult res = http.sample(new URL(server.url(prefix + "/a")), "POST", false, 1);

        Assertions.assertEquals("200", res.getResponseCode());
        Assertions.assertEquals("GET", res.getHTTPMethod());

        // /b should receive POST (307 preserves method), /c should receive GET (301 converts)
        server.verify(1, new RequestPatternBuilder(RequestMethod.POST, urlPathEqualTo(prefix + "/b")));
        server.verify(1, new RequestPatternBuilder(RequestMethod.GET, urlPathEqualTo(prefix + "/c")));
    }

}
