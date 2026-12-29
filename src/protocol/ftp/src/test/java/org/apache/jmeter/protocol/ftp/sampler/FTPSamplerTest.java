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

package org.apache.jmeter.protocol.ftp.sampler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FTPSamplerTest {

    @ParameterizedTest
    @ValueSource(strings = {"content", ""})
    void downloadSucceedsWhenServerCompletesTransfer(String content) throws Exception {
        SampleResult result = download(content, "226 Transfer complete");

        assertTrue(result.isSuccessful(), "successful");
        assertEquals("200", result.getResponseCode());
        assertEquals(content, result.getResponseDataAsString());
    }

    @ParameterizedTest
    @CsvSource({
            "partial, 426 Transfer aborted, 426",
            "partial, 451 Local error, 451",
            "'', 426 Transfer aborted, 426"
    })
    void downloadFailsWhenServerEndsTransferWithError(String content, String finalReply, String code)
            throws Exception {
        SampleResult result = download(content, finalReply);

        assertEquals(code, result.getResponseCode());
        assertEquals(finalReply, result.getResponseMessage().trim());
        assertFalse(result.isSuccessful(), "successful");
        assertEquals(content, result.getResponseDataAsString());
    }

    private static SampleResult download(String content, String finalReply) throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket control = new ServerSocket(0, 1, loopback);
             ServerSocket data = new ServerSocket(0, 1, loopback)) {
            CompletableFuture<Void> server = CompletableFuture.runAsync(
                    () -> serveDownload(control, data, content, finalReply));

            FTPSampler sampler = new FTPSampler();
            sampler.setProperty(FTPSampler.SERVER, "127.0.0.1");
            sampler.setProperty(FTPSampler.PORT, control.getLocalPort());
            sampler.setProperty(FTPSampler.REMOTE_FILENAME, "file.txt");
            sampler.setProperty(FTPSampler.BINARY_MODE, true);
            sampler.setProperty(FTPSampler.SAVE_RESPONSE, true);
            SampleResult result = sampler.sample(null);
            server.join();
            return result;
        }
    }

    /** Serves one FTP session, and ends the download with the given reply. */
    private static void serveDownload(ServerSocket control, ServerSocket data, String content, String finalReply) {
        try (Socket client = control.accept();
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
             OutputStream out = client.getOutputStream()) {
            reply(out, "220 Ready");
            String line;
            while ((line = in.readLine()) != null) {
                String command = line.split(" ", 2)[0].toUpperCase(Locale.ROOT);
                switch (command) {
                    case "USER" -> reply(out, "331 Password required");
                    case "PASS" -> reply(out, "230 Logged in");
                    case "TYPE" -> reply(out, "200 Type set");
                    case "PASV" -> reply(out, "227 Entering Passive Mode (127,0,0,1,"
                            + data.getLocalPort() / 256 + "," + data.getLocalPort() % 256 + ")");
                    case "RETR" -> {
                        try (Socket transfer = data.accept()) {
                            reply(out, "150 Opening data connection");
                            transfer.getOutputStream().write(content.getBytes(StandardCharsets.US_ASCII));
                            transfer.shutdownOutput();
                            // The final reply is sent only after the client closes the data connection
                            transfer.setSoTimeout(5_000);
                            transfer.getInputStream().read();
                        }
                        reply(out, finalReply);
                    }
                    case "QUIT" -> {
                        reply(out, "221 Bye");
                        return;
                    }
                    default -> reply(out, "502 Command not implemented");
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void reply(OutputStream out, String line) throws IOException {
        out.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
