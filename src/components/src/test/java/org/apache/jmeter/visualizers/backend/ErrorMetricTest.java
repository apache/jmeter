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

package org.apache.jmeter.visualizers.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ErrorMetricTest {

    @ParameterizedTest
    @CsvSource({
            // the response code is kept when the request itself failed
            "500, Server Error, expected to contain login, 500, Server Error",
            "Non HTTP response code: java.net.ConnectException, Connection refused, expected to contain login, "
                    + "Non HTTP response code: java.net.ConnectException, Connection refused",
            "500, Server Error, , 500, Server Error",
            // the assertion message is used when the response code is successful or empty
            "200, OK, expected to contain login, Assertion failed, expected to contain login",
            "'', '', expected to contain login, Assertion failed, expected to contain login",
            "200, OK, , 200, OK",
    })
    void reportsAssertionOnlyWhenResponseCodeIsSuccessfulOrEmpty(
            String code, String message, String assertionMessage, String expectedCode, String expectedMessage) {
        SampleResult result = new SampleResult();
        result.setSuccessful(false);
        result.setResponseCode(code);
        result.setResponseMessage(message);
        if (assertionMessage != null) {
            AssertionResult assertion = new AssertionResult("Response Assertion");
            assertion.setResultForFailure(assertionMessage);
            result.addAssertionResult(assertion);
        }

        ErrorMetric metric = new ErrorMetric(result);

        assertEquals(expectedCode, metric.getResponseCode());
        assertEquals(expectedMessage, metric.getResponseMessage());
    }
}
