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

package org.apache.jmeter.functions

import org.apache.jmeter.engine.util.CompoundVariable
import org.apache.jmeter.junit.JMeterTestCase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class CharFunctionTest : JMeterTestCase() {
    @ParameterizedTest
    @CsvSource(
        "0, 0000",
        "165, 00A5",
        "0xFFFF, FFFF",
        "0x10000, D800 DC00",
        "0x1F600, D83D DE00",
        "0x10FFFF, DBFF DFFF",
        "0x0D 0x1F600 012, 000D D83D DE00 000A",
        // The surrogate pair can still be passed as two values
        "0xD83D 0xDE00, D83D DE00",
        // Values that are not a code point are skipped, like the ones that are not a number
        "65 0x110000 66, 0041 0042",
        "65 -1 66, 0041 0042",
        "65 x 66, 0041 0042",
    )
    fun execute(input: String, expected: String) {
        val function = CharFunction()
        function.setParameters(input.split(" ").map { CompoundVariable(it) })

        val result = function.execute()

        assertEquals(expected, result.map { "%04X".format(it.code) }.joinToString(" "), input)
    }
}
