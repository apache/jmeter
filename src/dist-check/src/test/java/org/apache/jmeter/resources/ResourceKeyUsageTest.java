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

package org.apache.jmeter.resources;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ResourceKeyUsageTest {
    /** Main source directories of all modules, separated by {@link File#pathSeparator}. */
    private static final String MAIN_SOURCE_DIRS_PROPERTY = "jmeter.test.mainSourceDirs";
    private static final String RESOURCE_NAME = "/org/apache/jmeter/resources/messages.properties";
    private static final Pattern GET_RES_STRING_PATTERN = Pattern.compile("getResString\\s*\\(\\s*\"([^\"]+)\"\\s*\\)");
    private static final Pattern COMMENT_LINE_PATTERN = Pattern.compile("(?m)^\\s*//.*$");

    private static PropertyResourceBundle messagePRB;

    @BeforeAll
    static void loadMessages() throws IOException {
        try (InputStream ras = ResourceKeyUsageTest.class.getResourceAsStream(RESOURCE_NAME)) {
            assertNotNull(ras, () -> "Resource bundle " + RESOURCE_NAME + " was not found");
            messagePRB = new PropertyResourceBundle(ras);
        }
    }

    static List<Path> mainSourceDirs() {
        String dirs = System.getProperty(MAIN_SOURCE_DIRS_PROPERTY);
        assertNotNull(dirs, () -> "System property " + MAIN_SOURCE_DIRS_PROPERTY
                + " is not set. src/dist-check/build.gradle.kts sets it, so run the test with"
                + " ./gradlew :src:dist-check:test --tests '*ResourceKeyUsageTest'");
        return Arrays.stream(dirs.split(File.pathSeparator))
                .map(Path::of)
                .toList();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("mainSourceDirs")
    void checkResourceReferences(Path srcDir) throws IOException {
        List<String> failures = new ArrayList<>();

        for (Path file : sourceFiles(srcDir)) {
            // The whole file is searched, because a call can span lines and a line can have several calls
            String source = COMMENT_LINE_PATTERN.matcher(Files.readString(file)).replaceAll("");
            Matcher m = GET_RES_STRING_PATTERN.matcher(source);
            while (m.find()) {
                String key = m.group(1);
                // Resource keys cannot contain spaces, and are forced to lower case
                String resKey = key.replace(' ', '_').toLowerCase(Locale.ENGLISH);
                if (!key.equals(resKey)) {
                    System.out.println(file + ": non-standard message key: '" + key + "'");
                }
                if (!messagePRB.containsKey(resKey)) {
                    failures.add(file + ": missing message key: '" + key + "'");
                }
            }
        }
        if (!failures.isEmpty()) {
            fail(String.join("\n", failures));
        }
    }

    private static List<Path> sourceFiles(Path srcDir) throws IOException {
        try (Stream<Path> files = Files.walk(srcDir)) {
            return files
                    .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".kt"))
                    .sorted()
                    .toList();
        }
    }
}
