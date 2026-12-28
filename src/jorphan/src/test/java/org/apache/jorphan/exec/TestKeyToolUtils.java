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

package org.apache.jorphan.exec;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.apache.jorphan.util.JOrphanUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.CONCURRENT)
public class TestKeyToolUtils {

    private static Path caKeystore;
    private static String password;
    private static final int validity = 1;

    @BeforeAll
    public static void setup(@TempDir Path keystoreDir) throws IOException {
        caKeystore = keystoreDir.resolve("dummy-keystore.jks");
        password = JOrphanUtils.generateRandomAlphanumericPassword(32);
        KeyToolUtils.generateProxyCA(caKeystore.toFile(), password, validity);
        assertTrue(Files.exists(keystoreDir.resolve("ApacheJMeterTemporaryRootCA.crt")), "exported root CA .crt");
        assertTrue(Files.exists(keystoreDir.resolve("ApacheJMeterTemporaryRootCA.usr")), "exported root CA .usr");
    }

    /**
     * Check the assumption that a missing executable will generate
     * either an IOException or status which is neither 0 nor 1
     */
    @Test
    public void testCheckKeytool() throws Exception {
        SystemCommand sc = new SystemCommand(null, null);
        List<String> arguments = new ArrayList<>();
        arguments.add("xyzqwas"); // should not exist
        Assertions.assertThrows(IOException.class, () -> {
            int status = sc.run(arguments);
            if (status == 0 || status == 1) {
                fail("Missing executable should produce exit code of 0 or 1. Actual code is " + status);
            }
        });
    }

    @Test
    public void testIPBasedCert(@TempDir Path dir) throws Exception {
        File keystore = copyCaKeystore(dir);
        KeyToolUtils.generateHostCert(keystore, password, "10.1.2.3", validity);
        X509Certificate cert = loadCert(keystore, "10.1.2.3");
        assertTrue(cert.getSubjectX500Principal().getName().contains("CN=ip10.1.2.3"),
                () -> "unexpected subject: " + cert.getSubjectX500Principal());
        Collection<List<?>> sans = cert.getSubjectAlternativeNames();
        assertNotNull(sans, "SAN extension must be present");
        assertTrue(sans.stream().anyMatch(e -> Integer.valueOf(7).equals(e.get(0)) && "10.1.2.3".equals(e.get(1))),
                () -> "expected IP SAN 10.1.2.3, got " + sans);
    }

    @Test
    public void testDNSNameBasedCert(@TempDir Path dir) throws Exception {
        File keystore = copyCaKeystore(dir);
        KeyToolUtils.generateHostCert(keystore, password, "www.example.invalid", validity);
        X509Certificate cert = loadCert(keystore, "www.example.invalid");
        assertTrue(cert.getSubjectX500Principal().getName().contains("CN=www.example.invalid"),
                () -> "unexpected subject: " + cert.getSubjectX500Principal());
        Collection<List<?>> sans = cert.getSubjectAlternativeNames();
        assertNotNull(sans, "SAN extension must be present");
        assertTrue(sans.stream().anyMatch(e -> Integer.valueOf(2).equals(e.get(0)) && "www.example.invalid".equals(e.get(1))),
                () -> "expected DNS SAN www.example.invalid, got " + sans);
    }

    private static File copyCaKeystore(Path dir) throws IOException {
        Path copy = dir.resolve("dummy-keystore.jks");
        Files.copy(caKeystore, copy);
        return copy.toFile();
    }

    private static X509Certificate loadCert(File keystoreFile, String alias) throws Exception {
        KeyStore ks = KeyStore.getInstance(keystoreFile, password.toCharArray());
        X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
        assertNotNull(cert, () -> "certificate for alias " + alias + " must exist");
        return cert;
    }

}
