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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;

import org.apache.jmeter.protocol.http.util.HTTPConstants;
import org.junit.jupiter.api.Test;

class TestHTTPJavaImpl {

    @Test
    void runtimeExceptionFromConnectionKeepsResultDetails() throws Exception {
        URL url = new URI("http://localhost:1/path").toURL();
        HTTPJavaImpl impl = new HTTPJavaImpl(new HTTPSamplerProxy(HTTPSamplerFactory.IMPL_JAVA)) {
            @Override
            protected HttpURLConnection setupConnection(URL u, String method, HTTPSampleResult res) {
                throw new NullPointerException("simulated failure inside HttpURLConnection");
            }
        };

        HTTPSampleResult res = impl.sample(url, HTTPConstants.GET, false, 0);

        assertFalse(res.isSuccessful(), "result should be marked as failed");
        assertEquals(url, res.getURL());
        assertEquals(HTTPConstants.GET, res.getHTTPMethod());
        assertTrue(res.getEndTime() >= res.getStartTime() && res.getStartTime() > 0,
                () -> "start and end times should be set, got start=" + res.getStartTime()
                        + " end=" + res.getEndTime());
        assertTrue(res.getResponseCode().endsWith(NullPointerException.class.getName()),
                () -> "response code should name the exception, got " + res.getResponseCode());
    }
}
