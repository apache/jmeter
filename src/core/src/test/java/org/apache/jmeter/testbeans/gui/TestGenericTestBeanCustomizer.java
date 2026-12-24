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
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.testbeans.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.apache.jmeter.testelement.property.IntegerProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.LongProperty;
import org.junit.jupiter.api.Test;

public class TestGenericTestBeanCustomizer {

    private enum Mode {
        FIRST, LAST
    }

    private static JMeterProperty normalize(JMeterProperty property) {
        return GenericTestBeanCustomizer.normalizeEnumProperty(
                TestGenericTestBeanCustomizer.class, Mode.class, property);
    }

    @Test
    public void normalizesLastEnumIndex() {
        assertEquals("LAST", normalize(new IntegerProperty("mode", 1)).getStringValue());
        assertEquals("LAST", normalize(new LongProperty("mode", 1L)).getStringValue());
    }

    @Test
    public void rejectsOutOfRangeEnumIndex() {
        assertNull(normalize(new IntegerProperty("mode", Mode.values().length)));
        assertNull(normalize(new LongProperty("mode", Mode.values().length)));
    }
}
