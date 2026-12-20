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

import com.github.autostyle.Provisioner
import com.github.autostyle.generic.DEFAULT_HEADER_STYLES
import com.github.autostyle.generic.DefaultCopyrightStyle
import com.github.autostyle.generic.EndWithNewlineStep
import com.github.autostyle.generic.ImprovedLicenseHeaderStep
import com.github.autostyle.generic.IndentStep
import com.github.autostyle.generic.TrimTrailingWhitespaceStep
import com.github.autostyle.java.ImportOrderStep
import com.github.autostyle.kotlin.KtLintStep
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

class SourceFormatter(licenseHeader: String, ktlintClasspath: Set<File>) {
    private val firstLicenseLine = licenseHeader.lineSequence().first()
    private val license = ImprovedLicenseHeaderStep(
        licenseHeader,
        true,
        DEFAULT_HEADER_STYLES + mapOf(
            "bat" to DefaultCopyrightStyle.REM,
            "cmd" to DefaultCopyrightStyle.REM,
            "yaml" to DefaultCopyrightStyle.SHELL
        )
    )
    private val newline = EndWithNewlineStep.create()
    private val common = listOf(TrimTrailingWhitespaceStep.create(), newline)
    private val importOrder = arrayOf("static ", "java.", "javax", "org", "net", "com", "")
    private val indent = IndentStep.Type.SPACE.create(4)
    private val provisioner = Provisioner { _, _ -> ktlintClasspath }
    private val steps = mapOf(
        "md" to listOf(newline),
        "java" to common + ImportOrderStep.forJava().createFrom(*importOrder) + indent,
        "groovy" to common + ImportOrderStep.forGroovy().createFrom(*importOrder) + indent,
        "kt" to common + KtLintStep.create("0.40.0", provisioner) + newline,
        "kts" to common + KtLintStep.createForScript("0.40.0", provisioner)
    )

    fun format(file: File, input: ByteArray): ByteArray {
        val (charset, text) = decode(file, input)
        val content = text.removePrefix("\uFEFF")
        val unix = content.replace("\r\n", "\n")
        val licensed = withLicense(file, unix)
        val formatted = steps.getOrDefault(file.extension, common).fold(licensed) { source, step ->
            step.format(source, file) ?: source
        }
        if (formatted == unix) return input
        val result = if ("\r\n" in content) formatted.replace("\n", "\r\n") else formatted
        val bom = if (text.startsWith('\uFEFF')) "\uFEFF" else ""
        return (bom + result).toByteArray(charset)
    }

    private fun withLicense(file: File, text: String): String {
        if (file.extension !in license.styles) return text
        // The library replaces the first comment block. Preserve documentation and script directives.
        val prefix = when {
            text.startsWith("#!") || text.startsWith("@echo ", ignoreCase = true) ||
                text.startsWith("echo ", ignoreCase = true) -> text.substringBefore('\n')
            text.startsWith("<?xml ") && "?>" in text -> text.substringBefore("?>") + "?>"
            else -> ""
        }
        val body = text.drop(prefix.length).trimStart('\n')
        if (body.lineSequence().take(2).any { firstLicenseLine in it }) {
            return license.format(text, file) ?: text
        }
        return license.format(prefix, file).orEmpty() + body
    }

    private fun decode(file: File, input: ByteArray): Pair<Charset, String> {
        val charset = when {
            input.size >= 2 && input[0] == 0xff.toByte() && input[1] == 0xfe.toByte() -> Charsets.UTF_16LE
            input.size >= 2 && input[0] == 0xfe.toByte() && input[1] == 0xff.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return try {
            charset to charset.newDecoder().decode(ByteBuffer.wrap(input)).toString()
        } catch (e: CharacterCodingException) {
            if (file.extension != "properties") throw e
            Charsets.ISO_8859_1 to input.toString(Charsets.ISO_8859_1)
        }
    }
}
