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

package org.apache.jmeter.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.ServiceLoader;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jorphan.reflect.CollectServiceLoadExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated("modifies search_paths JMeter property")
class TestLoadServicesAndScanJars extends JMeterTestCase {

    @Test
    void scansJarsAndHonorsSkipManifestAttribute(@TempDir Path dir) throws IOException {
        writeJar(dir.resolve("plugins.jar"), null, LoadServicesJarScanned.class, LoadServicesFailingJar.class);
        Manifest skipManifest = new Manifest();
        skipManifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        skipManifest.getMainAttributes().putValue("JMeter-Skip-Class-Scanning", "true");
        writeJar(dir.resolve("skipped.jar"), skipManifest, LoadServicesSkippedJar.class);

        String previousSearchPaths = JMeterUtils.getJMeterProperties().getProperty("search_paths");
        try {
            JMeterUtils.setProperty("search_paths", dir.toRealPath().toString());
            CollectServiceLoadExceptionHandler<LoadServicesDemoInterface> failures = new CollectServiceLoadExceptionHandler<>();
            Collection<LoadServicesDemoInterface> loaded = JMeterUtils.loadServicesAndScanJars(
                    LoadServicesDemoInterface.class,
                    ServiceLoader.load(LoadServicesDemoInterface.class),
                    getClass().getClassLoader(),
                    failures);

            List<String> ids = loaded.stream().map(LoadServicesDemoInterface::id).toList();
            assertEquals(List.of("jar-scanned"), ids, "loaded services from non-skipped jar");
            assertEquals(1, failures.toCollection().size(), () -> "expected 1 failure, got " + failures.toCollection());
            assertTrue(
                    failures.toCollection().iterator().next().getClassName().endsWith("LoadServicesFailingJar"),
                    () -> "unexpected failure entry: " + failures.toCollection());
        } finally {
            if (previousSearchPaths == null) {
                JMeterUtils.getJMeterProperties().remove("search_paths");
            } else {
                JMeterUtils.setProperty("search_paths", previousSearchPaths);
            }
        }
    }

    private static void writeJar(Path jarPath, Manifest manifest, Class<?>... classes) throws IOException {
        try (JarOutputStream jos = manifest != null
                ? new JarOutputStream(Files.newOutputStream(jarPath), manifest)
                : new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (Class<?> cls : classes) {
                String entryName = cls.getName().replace('.', '/') + ".class";
                jos.putNextEntry(new JarEntry(entryName));
                try (InputStream in = cls.getClassLoader().getResourceAsStream(entryName)) {
                    if (in == null) {
                        throw new IOException("Class resource not found: " + entryName);
                    }
                    in.transferTo(jos);
                }
                jos.closeEntry();
            }
        }
    }
}
