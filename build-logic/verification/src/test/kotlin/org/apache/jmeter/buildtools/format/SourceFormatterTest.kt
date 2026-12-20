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

package org.apache.jmeter.buildtools.format

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.io.File

class SourceFormatterTest {
    private val formatter = SourceFormatter("License", emptySet())

    @Test
    fun `shell license follows the shebang and preserves the BOM and CRLF`() {
        val file = File("run.sh")
        val input = "\uFEFF#!/bin/sh\r\necho ok  ".toByteArray()
        val output = formatter.format(file, input)

        assertEquals("\uFEFF#!/bin/sh\r\n#\r\n# License\r\n#\r\n\r\necho ok\r\n", output.decodeToString())
        assertSame(output, formatter.format(file, output))
    }

    @Test
    fun `properties keep Latin-1 bytes when adding a license`() {
        val input = "label=café".toByteArray(Charsets.ISO_8859_1)
        val output = formatter.format(File("labels.properties"), input)

        assertArrayEquals("#\n# License\n#\n\nlabel=café\n".toByteArray(Charsets.ISO_8859_1), output)
    }

    @Test
    fun `Markdown keeps hard line breaks`() {
        val output = formatter.format(File("README.md"), "first  \nsecond".toByteArray())

        assertEquals("first  \nsecond\n", output.decodeToString())
    }

    @Test
    fun `Java sorts imports into groups and expands indentation`() {
        val input = "package test;\n\nimport org.example.B;\nimport java.util.List;\n\nclass A {\n\tint i;\n}"
        val output = formatter.format(File("A.java"), input.toByteArray())

        assertEquals(
            "/*\n * License\n */\n\npackage test;\n\n" +
                "import java.util.List;\n\nimport org.example.B;\n\nclass A {\n    int i;\n}\n",
            output.decodeToString()
        )
    }

    @Test
    fun `Groovy sorts imports without adding semicolons`() {
        val input = "import java.util.Map\nimport java.util.List\n\nprintln 1"
        val output = formatter.format(File("script.groovy"), input.toByteArray())

        assertEquals(
            "/*\n * License\n */\n\nimport java.util.List\nimport java.util.Map\n\nprintln 1\n",
            output.decodeToString()
        )
    }

    @Test
    fun `batch license uses rem after echo off`() {
        val output = formatter.format(File("run.cmd"), "@echo off\necho ok".toByteArray())

        assertEquals("@echo off\nrem\nrem License\nrem\n\necho ok\n", output.decodeToString())
    }

    @Test
    fun `adding a license preserves leading documentation and configuration comments`() {
        for ((name, source) in listOf(
            "Example.java" to "/** API documentation */\npublic class Example {}\n",
            "settings.yaml" to "# Keep this setting\nkey: value\n",
            "config.xml" to "<!-- Application -->\n<app/>\n"
        )) {
            val file = File(name)
            val output = formatter.format(file, source.toByteArray())
            assertEquals(source, output.decodeToString().substringAfter("\n\n"))
            assertSame(output, formatter.format(file, output))
        }
    }

    @Test
    fun `XML declaration does not consume the start of the document`() {
        val file = File("config.xml")
        val output = formatter.format(file, "<?xml version=\"1.0\"?><app/>".toByteArray())
        assertEquals("<app/>\n", output.decodeToString().substringAfter("\n\n"))
        assertSame(output, formatter.format(file, output))
    }
}
