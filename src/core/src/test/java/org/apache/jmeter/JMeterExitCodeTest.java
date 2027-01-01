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

package org.apache.jmeter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Runs JMeter in a separate JVM, because {@link JMeter#start(String[])} ends the JVM it runs in.
 */
class JMeterExitCodeTest extends JMeterTestCase {

    private static final int TIMEOUT_SECONDS = 60;

    @TempDir
    Path workDir;

    @ParameterizedTest
    @CsvSource({
            "--logfle results.jtl, Error: Unknown option --logfle",
            "-R localhost, Error: -r and -R and -X are only valid in non-GUI mode",
            "-n -g results.jtl, Error: Incompatible options -",
            "-n, Incorrect Usage:Non-GUI runs require a test plan",
            "-n -t plan.jmx -e, Incorrect Usage:Option -e requires -l option",
            "-n -t plan.jmx -H localhost, Incorrect Usage:",
    })
    void wrongCommandLineExitsWithOne(String arguments, String expectedOutput) throws Exception {
        assertRun(1, expectedOutput, arguments);
    }

    @Test
    void versionExitsWithZero() throws Exception {
        assertRun(0, "The Apache Software Foundation", "--version");
    }

    private void assertRun(int expectedExitCode, String expectedOutput, String arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                "-Djava.awt.headless=true",
                "-Djmeter.home=" + Path.of(JMeterUtils.getJMeterHome()).toAbsolutePath(),
                NewDriver.class.getName()));
        command.addAll(List.of(arguments.split(" ")));
        Path output = workDir.resolve("output.txt");
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        Process process = builder.start();
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
            throw new AssertionError("JMeter did not end, output: " + read(output));
        }
        String text = read(output);
        assertEquals(expectedExitCode, process.exitValue(), () -> "exit code, output: " + text);
        assertTrue(text.contains(expectedOutput), () -> "expected <" + expectedOutput + "> in output: " + text);
    }

    /**
     * The other JVM writes in the charset of its console, so read bytes that may not be valid UTF-8.
     */
    private static String read(Path output) throws IOException {
        return Files.readString(output, StandardCharsets.ISO_8859_1);
    }
}
