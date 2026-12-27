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

package org.apache.jmeter.testbeans.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class TestFieldStringEditor {

    private static void testSetGet(FieldStringEditor e, Object value) {
        e.setValue(value);
        assertEquals(value, e.getValue());
    }

    private static void testSetGetAsText(FieldStringEditor e, String text) {
        e.setAsText(text);
        assertEquals(text, e.getAsText());
    }

    @Test
    public void testSetGet() {
        FieldStringEditor e = new FieldStringEditor();

        testSetGet(e, "any string");
        testSetGet(e, "");
        testSetGet(e, "${var}");
    }

    @Test
    public void testSetGetAsText() {
        FieldStringEditor e = new FieldStringEditor();

        testSetGetAsText(e, "any string");
        testSetGetAsText(e, "");
        testSetGetAsText(e, "${var}");
    }
}
