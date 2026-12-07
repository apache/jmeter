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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class RetryAfterParserTest {

    @Test
    void parsesDelaySeconds() {
        assertEquals(1_234L, RetryAfterParser.parseTimeMillis("1", 234L).orElseThrow());
    }

    @Test
    void parsesHttpDate() {
        assertEquals(Instant.parse("2015-10-21T07:28:00Z").toEpochMilli(),
                RetryAfterParser.parseTimeMillis("Wed, 21 Oct 2015 07:28:00 GMT", 0).orElseThrow());
    }

    @Test
    void returnsEmptyForInvalidValues() {
        assertFalse(RetryAfterParser.parseTimeMillis("-1", 0).isPresent());
        assertFalse(RetryAfterParser.parseTimeMillis("not a date", 0).isPresent());
    }

    @Test
    void saturatesLargeDelaySeconds() {
        assertEquals(Long.MAX_VALUE,
                RetryAfterParser.parseTimeMillis("999999999999999999999", 0).orElseThrow());
    }

    @Test
    void findsHeaderWithoutCaseSensitivity() {
        assertEquals("2", RetryAfterParser.getHeaderValue("HTTP/1.1 429 Too Many Requests\r\nretry-after: 2\r\n"));
    }

    @Test
    void returnsEmptyWhenHeaderIsAbsent() {
        assertNull(RetryAfterParser.getHeaderValue("HTTP/1.1 429 Too Many Requests\r\n"));
    }
}
