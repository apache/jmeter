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

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;

import org.apache.jmeter.protocol.http.util.HTTPConstants;

final class RetryAfterParser {

    private RetryAfterParser() {
    }

    static String getHeaderValue(String responseHeaders) {
        for (String line : responseHeaders.split("\\r?\\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && HTTPConstants.HEADER_RETRY_AFTER.equalsIgnoreCase(line.substring(0, colon).trim())) {
                return line.substring(colon + 1).trim();
            }
        }
        return null;
    }

    static OptionalLong parseTimeMillis(String value, long nowMillis) {
        String trimmed = value.trim();
        if (trimmed.matches("[0-9]+")) {
            try {
                long seconds = Long.parseLong(trimmed);
                long delayMillis = TimeUnit.SECONDS.toMillis(seconds);
                if (delayMillis > Long.MAX_VALUE - nowMillis) {
                    return OptionalLong.of(Long.MAX_VALUE);
                }
                return OptionalLong.of(nowMillis + delayMillis);
            } catch (NumberFormatException e) {
                return OptionalLong.of(Long.MAX_VALUE);
            }
        }
        try {
            return OptionalLong.of(ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli());
        } catch (DateTimeParseException | ArithmeticException e) {
            return OptionalLong.empty();
        }
    }
}
