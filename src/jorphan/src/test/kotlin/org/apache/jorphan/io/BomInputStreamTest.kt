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

package org.apache.jorphan.io

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.MalformedInputException

class BomInputStreamTest {
    data class BomCase(
        val name: String,
        val bom: ByteArray,
        val payloadCharset: Charset,
        val requestedCharset: Charset?,
        val content: String,
    )

    companion object {
        private val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        private val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        private val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        private val utf32BeBom = byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte())
        private val utf32LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00)
        private val utf32Be = Charset.forName("UTF-32BE")
        private val utf32Le = Charset.forName("UTF-32LE")
        private val utf32 = Charset.forName("UTF-32")

        @JvmStatic
        fun bomCases() = listOf(
            BomCase("UTF-8 BOM, auto charset", utf8Bom, Charsets.UTF_8, null, "user,pass"),
            BomCase("UTF-8 BOM, explicit UTF-8", utf8Bom, Charsets.UTF_8, Charsets.UTF_8, "äöü"),
            BomCase("No BOM, explicit UTF-8", byteArrayOf(), Charsets.UTF_8, Charsets.UTF_8, "äöü,丈"),
            BomCase("No BOM, explicit ISO-8859-1", byteArrayOf(), Charsets.ISO_8859_1, Charsets.ISO_8859_1, "äöü"),
            BomCase("UTF-16BE BOM, auto charset", utf16BeBom, Charsets.UTF_16BE, null, "user,pass"),
            BomCase("UTF-16BE BOM, explicit UTF-16BE", utf16BeBom, Charsets.UTF_16BE, Charsets.UTF_16BE, "äöü"),
            BomCase("UTF-16BE BOM, explicit UTF-16", utf16BeBom, Charsets.UTF_16BE, Charsets.UTF_16, "äöü"),
            BomCase("UTF-16LE BOM, auto charset", utf16LeBom, Charsets.UTF_16LE, null, "user,pass"),
            BomCase("UTF-16LE BOM, explicit UTF-16LE", utf16LeBom, Charsets.UTF_16LE, Charsets.UTF_16LE, "äöü"),
            BomCase("UTF-16LE BOM + NUL, explicit UTF-16LE", utf16LeBom, Charsets.UTF_16LE, Charsets.UTF_16LE, "\u0000äöü"),
            BomCase("UTF-16LE BOM + NUL, explicit UTF-16", utf16LeBom, Charsets.UTF_16LE, Charsets.UTF_16, "\u0000äöü"),
            BomCase(
                "UTF-16LE BOM, explicit x-UTF-16LE-BOM",
                utf16LeBom,
                Charsets.UTF_16LE,
                Charset.forName("x-UTF-16LE-BOM"),
                "äöü",
            ),
            BomCase("UTF-16LE BOM, explicit UTF-16", utf16LeBom, Charsets.UTF_16LE, Charsets.UTF_16, "äöü"),
            BomCase("UTF-32BE BOM, auto charset", utf32BeBom, utf32Be, null, "äöü"),
            BomCase("UTF-32BE BOM, explicit UTF-32", utf32BeBom, utf32Be, utf32, "äöü"),
            BomCase(
                "UTF-32BE BOM, explicit X-UTF-32BE-BOM",
                utf32BeBom,
                utf32Be,
                Charset.forName("X-UTF-32BE-BOM"),
                "äöü",
            ),
            BomCase("UTF-32LE BOM, explicit UTF-32LE", utf32LeBom, utf32Le, utf32Le, "äöü"),
            BomCase("UTF-32LE BOM, explicit UTF-32", utf32LeBom, utf32Le, utf32, "äöü"),
            BomCase(
                "UTF-32LE BOM, explicit X-UTF-32LE-BOM",
                utf32LeBom,
                utf32Le,
                Charset.forName("X-UTF-32LE-BOM"),
                "äöü",
            ),
            BomCase("No BOM, null charset defaults to UTF-8", byteArrayOf(), Charsets.UTF_8, null, "äöü,丈"),
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bomCases")
    fun `reader handles BOM and explicit charset`(case: BomCase) {
        val bytes = case.bom + case.content.toByteArray(case.payloadCharset)
        val actual = reader(ByteArrayInputStream(bytes), case.requestedCharset).use { it.readText() }
        assertEquals(case.content, actual)
    }

    @Test
    fun `reader preserves non-BOM bytes matching another BOM header when charset is explicit`() {
        val text = "ÿþhello"
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        val actual = reader(ByteArrayInputStream(bytes), Charsets.ISO_8859_1).use { it.readText() }
        assertEquals(text, actual)
    }

    @Test
    fun `reader wraps non-markable stream and handles short or BOM-only inputs`() {
        val bytes = utf8Bom + "abc".toByteArray(Charsets.UTF_8)
        val nonMarkable = object : FilterInputStream(ByteArrayInputStream(bytes)) {
            override fun markSupported(): Boolean = false
        }
        assertEquals("abc", reader(nonMarkable, Charsets.UTF_8).use { it.readText() })
        assertEquals("", reader(ByteArrayInputStream(utf8Bom), Charsets.UTF_8).use { it.readText() })
        val oneByte = byteArrayOf('a'.code.toByte())
        assertEquals("a", reader(ByteArrayInputStream(oneByte), Charsets.UTF_8).use { it.readText() })
        assertEquals("", reader(ByteArrayInputStream(byteArrayOf()), Charsets.UTF_8).use { it.readText() })
    }

    @Test
    fun `reader honors CodingErrorAction for invalid byte sequences`() {
        val invalidUtf8 = byteArrayOf(0xE4.toByte(), 0xF6.toByte(), 0xFC.toByte())
        assertEquals("\uFFFD\uFFFD\uFFFD", reader(ByteArrayInputStream(invalidUtf8), Charsets.UTF_8).use { it.readText() })
        assertThrows<MalformedInputException> {
            reader(ByteArrayInputStream(invalidUtf8), Charsets.UTF_8, CodingErrorAction.REPORT).use { it.readText() }
        }
        assertThrows<MalformedInputException> {
            reader(ByteArrayInputStream(utf8Bom + invalidUtf8), Charsets.UTF_8, CodingErrorAction.REPORT).use { it.readText() }
        }
    }
}
