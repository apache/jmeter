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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
public class TestJMeterUtils {

    @Test
    public void testGetResourceFileAsText() throws Exception{
        String sep = System.getProperty("line.separator");
        assertEquals("line one" + sep + "line two" + sep,
                JMeterUtils.getResourceFileAsText("resourcefile.txt"));
    }

    @Test
    public void testGetResourceFileAsTextWithMisingResource() throws Exception{
        assertEquals("", JMeterUtils.getResourceFileAsText("not_existant_resourcefile.txt"));
    }

    @Test
    public void testGesResStringDefaultWithNonExistantKey() throws Exception {
        assertEquals("[res_key=noValidKey]", JMeterUtils.getResString("noValidKey"));
    }

    @Test
    public void testGetArrayPropDefault(@TempDir Path tempDir) throws Exception {
        Properties previous = JMeterUtils.getJMeterProperties();
        Properties backup = new Properties();
        if (previous != null) {
            backup.putAll(previous);
        }
        try {
            Path props = Files.createFile(tempDir.resolve("testGetArrayPropDefault.properties"));
            JMeterUtils.loadJMeterProperties(props.toString());
            JMeterUtils.getJMeterProperties().setProperty("testGetArrayPropDefaultEmpty", "    ");
            JMeterUtils.getJMeterProperties().setProperty("testGetArrayPropDefault",
                    " Tolstoi  Dostoievski    Pouchkine       Gorki ");
            assertArrayEquals(new String[]{"Tolstoi", "Dostoievski", "Pouchkine", "Gorki"},
                    JMeterUtils.getArrayPropDefault("testGetArrayPropDefault", null));
            assertArrayEquals(new String[]{"Gilels", "Richter"},
                    JMeterUtils.getArrayPropDefault("testGetArrayPropDefaultMissing",
                            new String[]{"Gilels", "Richter"}));
            assertArrayEquals(null,
                    JMeterUtils.getArrayPropDefault("testGetArrayPropDefaultEmpty", null));
        } finally {
            if (previous != null) {
                JMeterUtils.getJMeterProperties().clear();
                JMeterUtils.getJMeterProperties().putAll(backup);
            }
        }
    }

    @Test
    void testCompilePatternOK() {
        Pattern pattern = JMeterUtils.compilePattern("some.*");
        assertTrue(pattern.matcher("something").matches());
    }

    @Test
    void testCompilePatternMultilineCaseIgnoreOK() {
        Pattern pattern = JMeterUtils.compilePattern("^some.*g$", Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
        assertTrue(pattern.matcher("abc\nsome good thing").find());
    }

    @Test
    void testCompilePatternNull() {
        assertThrows(NullPointerException.class, () -> JMeterUtils.compilePattern(null));
    }

    @Test
    void testCompilePatternInvalid() {
        assertThrows(PatternSyntaxException.class, () -> JMeterUtils.compilePattern("[missing closing bracket"));
    }
}
