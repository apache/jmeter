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

package org.apache.jorphan.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.beans.Transient;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class TestClassFinder {

    private static String[] fixtureSearchPaths;
    private static String[] skippedJarSearchPaths;

    @BeforeAll
    static void createFixtureJars(@TempDir Path dir) throws IOException {
        Path normalDir = Files.createDirectory(dir.resolve("normal"));
        Path normalJar = normalDir.resolve("fixtures.jar");
        writeJar(normalJar, null,
                ClassFinderFixtureException.class,
                ClassFinderFixtureAbstractException.class,
                ClassFinderFixtureCoreException.class,
                ClassFinderFixtureOuter.class,
                ClassFinderFixtureOuter.InnerException.class,
                ClassFinderFixtureOuter.InnerAnnotated.class,
                ClassFinderFixtureAnnotated.class);

        Path skippedDir = Files.createDirectory(dir.resolve("with-skipped"));
        Files.copy(normalJar, skippedDir.resolve("fixtures.jar"));
        Manifest skipManifest = new Manifest();
        skipManifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        skipManifest.getMainAttributes().putValue("JMeter-Skip-Class-Scanning", "true");
        writeJar(skippedDir.resolve("skipped.jar"), skipManifest, ClassFinderFixtureSkippedException.class);

        fixtureSearchPaths = new String[] { normalDir.toRealPath().toString() };
        skippedJarSearchPaths = new String[] { skippedDir.toRealPath().toString() };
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

    @Test
    public void testFindClassesThatExtendExcludesInnerAndAbstract() throws IOException {
        @SuppressWarnings("deprecation")
        List<String> found = ClassFinder.findClassesThatExtend(
                fixtureSearchPaths,
                new Class<?>[] { Exception.class });
        assertEquals(
                List.of(ClassFinderFixtureCoreException.class.getName(), ClassFinderFixtureException.class.getName()),
                found);
    }

    @Test
    public void testSkipJarsWithManifestAttribute() throws IOException {
        @SuppressWarnings("deprecation")
        List<String> withoutSkip = ClassFinder.findClassesThatExtend(
                skippedJarSearchPaths,
                new Class<?>[] { Exception.class });
        assertEquals(
                List.of(
                        ClassFinderFixtureCoreException.class.getName(),
                        ClassFinderFixtureException.class.getName(),
                        ClassFinderFixtureSkippedException.class.getName()),
                withoutSkip);

        try (ClassFinder.Closeable ignored = ClassFinder.skipJarsWithJmeterSkipClassScanningAttribute()) {
            @SuppressWarnings("deprecation")
            List<String> withSkip = ClassFinder.findClassesThatExtend(
                    skippedJarSearchPaths,
                    new Class<?>[] { Exception.class });
            assertEquals(
                    List.of(ClassFinderFixtureCoreException.class.getName(), ClassFinderFixtureException.class.getName()),
                    withSkip);
        }
    }

    @Test
    public void testFindClassesThatExtendWithInnerClassesTrue() throws Exception {
        @SuppressWarnings("deprecation")
        List<String> found = ClassFinder.findClassesThatExtend(
                fixtureSearchPaths,
                new Class<?>[] { Exception.class },
                true);
        assertTrue(found.contains(ClassFinderFixtureOuter.InnerException.class.getName()),
                () -> "expected inner exception class, got " + found);
        assertTrue(found.contains(ClassFinderFixtureException.class.getName()),
                () -> "expected top-level exception class, got " + found);
    }

    @Test
    public void testFindClassesThatExtendWithInnerClassesFalse() throws Exception {
        @SuppressWarnings("deprecation")
        List<String> found = ClassFinder.findClassesThatExtend(
                fixtureSearchPaths,
                new Class<?>[] { Exception.class },
                false);
        assertTrue(found.stream().noneMatch(s -> s.contains("$")),
                () -> "inner classes should be excluded, got " + found);
        assertTrue(found.contains(ClassFinderFixtureException.class.getName()),
                () -> "expected ClassFinderFixtureException, got " + found);
    }

    @Test
    public void testFindClassesThatExtendWithContainsAndNotContains() throws Exception {
        @SuppressWarnings("deprecation")
        List<String> found = ClassFinder.findClassesThatExtend(
                fixtureSearchPaths,
                new Class<?>[] { Exception.class },
                false,
                "Fixture",
                "Core");
        assertEquals(List.of(ClassFinderFixtureException.class.getName()), found);
    }

    @Test
    public void testFindClassesThatExtendAnnotationsFlag() throws Exception {
        @SuppressWarnings("deprecation")
        List<String> annotatedClasses = ClassFinder.findClassesThatExtend(
                fixtureSearchPaths,
                new Class<?>[] { Transient.class },
                false,
                null,
                null,
                true);
        assertEquals(List.of(ClassFinderFixtureAnnotated.class.getName()), annotatedClasses);
    }

    @Test
    public void testFindAnnotatedClasses() throws Exception {
        @SuppressWarnings({"deprecation", "unchecked"})
        List<String> annotatedClasses = ClassFinder.findAnnotatedClasses(
                fixtureSearchPaths,
                new Class[] { Transient.class });
        assertEquals(List.of(ClassFinderFixtureAnnotated.class.getName()), annotatedClasses);
    }

    @Test
    public void testFindAnnotatedInnerClasses() throws Exception {
        @SuppressWarnings({"deprecation", "unchecked"})
        List<String> annotatedClasses = ClassFinder.findAnnotatedClasses(
                fixtureSearchPaths,
                new Class[] { Deprecated.class },
                true);
        assertEquals(List.of(ClassFinderFixtureOuter.InnerAnnotated.class.getName()), annotatedClasses);
    }

    @Test
    public void testFindClasses() throws IOException {
        @SuppressWarnings("deprecation")
        List<String> classes = ClassFinder.findClasses(fixtureSearchPaths, className -> true);
        assertTrue(classes.contains(ClassFinderFixtureException.class.getName()),
                () -> "expected ClassFinderFixtureException in " + classes);
    }

    @Test
    public void testFindClassesNone() throws IOException {
        @SuppressWarnings("deprecation")
        List<String> classes = ClassFinder.findClasses(fixtureSearchPaths, className -> false);
        assertEquals(List.of(), classes);
    }

}
