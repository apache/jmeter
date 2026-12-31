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

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo
import com.github.tomakehurst.wiremock.junit5.WireMockTest
import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.protocol.http.config.gui.GraphQLUrlConfigGui
import org.apache.jmeter.protocol.http.control.Header
import org.apache.jmeter.protocol.http.control.HeaderManager
import org.apache.jmeter.protocol.http.gui.HeaderPanel
import org.apache.jmeter.test.assertions.executePlanAndCollectEvents
import org.apache.jmeter.testelement.TestElement
import org.apache.jmeter.treebuilder.oneRequest
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.time.Duration.Companion.seconds

@WireMockTest
class GraphQLContentTypeTest : JMeterTestCase() {

    @ParameterizedTest
    @CsvSource(
        "Java,,application/json; charset=utf-8",
        "HttpClient4,,application/json; charset=utf-8",
        "HttpClient5,,application/json; charset=utf-8",
        "Java,application/graphql+json,application/graphql+json",
        "HttpClient4,application/graphql+json,application/graphql+json",
        "HttpClient5,application/graphql+json,application/graphql+json",
    )
    fun `GraphQL POST sends JSON content type unless one is configured`(
        httpImplementation: String,
        configuredContentType: String?,
        expectedContentType: String,
        server: WireMockRuntimeInfo
    ) {
        server.wireMock.register(
            post("/graphql").willReturn(aResponse().withStatus(200))
        )
        val body = """{"query":"{ hello }"}"""

        executePlanAndCollectEvents(10.seconds) {
            oneRequest {
                HTTPSamplerProxy::class {
                    method = "POST"
                    implementation = httpImplementation
                    domain = "localhost"
                    port = server.httpPort
                    path = "/graphql"
                    postBodyRaw = true
                    addNonEncodedArgument("", body, "")
                    setProperty(GraphQLUrlConfigGui.QUERY, "{ hello }")
                    if (configuredContentType != null) {
                        HeaderManager::class {
                            // the sampler applies config elements based on their GUI class
                            setProperty(TestElement.GUI_CLASS, HeaderPanel::class.java.name)
                            add(Header("content-type", configuredContentType))
                        }
                    }
                }
            }
        }

        server.wireMock.verifyThat(
            1,
            postRequestedFor(urlEqualTo("/graphql"))
                .withHeader("Content-Type", equalTo(expectedContentType))
                .withRequestBody(equalTo(body))
        )
    }
}
