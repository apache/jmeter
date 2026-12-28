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

package org.apache.jmeter.report.dashboard

import com.fasterxml.jackson.databind.ObjectMapper
import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.util.JMeterUtils
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.parallel.Isolated
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.absolutePathString
import kotlin.io.path.copyToRecursively

@Isolated("modifies shared properties")
class ReportGeneratorTest : JMeterTestCase() {
    companion object {
        private const val TEMP_DIR_PROP = "jmeter.reportgenerator.temp_dir"
        private const val OUTPUT_DIR_PROP = "jmeter.reportgenerator.outputdir"
        private const val TEMPLATE_DIR_PROP = "jmeter.reportgenerator.exporter.html.property.template_dir"
    }

    @TempDir
    lateinit var testDirectory: File

    @TempDir
    lateinit var reportTempDirectory: File

    private var savedProperties: Map<String, String?> = emptyMap()

    @BeforeEach
    fun useTempDirectoryForReportFiles() {
        val props = JMeterUtils.getJMeterProperties()
        savedProperties = listOf(TEMP_DIR_PROP, OUTPUT_DIR_PROP, TEMPLATE_DIR_PROP)
            .associateWith { props.getProperty(it) }
        JMeterUtils.setProperty(TEMP_DIR_PROP, File(reportTempDirectory, "temp").absolutePath)
    }

    @AfterEach
    fun restoreReportProperties() {
        val props = JMeterUtils.getJMeterProperties()
        for ((key, value) in savedProperties) {
            if (value == null) {
                props.remove(key)
            } else {
                props.setProperty(key, value)
            }
        }
    }

    /**
     * Combine the given path parts to one path with the correct path separator of the current platform.
     * The current JMeter bin directory will be prepended to the path.
     *
     * @param paths to be combined (should contain no path separators)
     * @return combined path as string
     */
    fun combine(vararg paths: String) =
        Path.of(JMeterUtils.getJMeterBinDir(), *paths).toString()

    @Test
    @OptIn(ExperimentalPathApi::class)
    fun `check that report generation succeeds from read-only templates`() {
        val roTemplate = Files.createTempDirectory(reportTempDirectory.toPath(), "report-template-ro")
        Path.of(combine("report-template")).copyToRecursively(
            roTemplate,
            followLinks = false,
            overwrite = true,
        )
        Files.walk(roTemplate).use { it.forEach { p -> p.toFile().setReadOnly() } }
        JMeterUtils.setProperty(TEMPLATE_DIR_PROP, roTemplate.absolutePathString())

        val mapper = ObjectMapper()
        val expected = ReportGenerator::class.java.getResource("/org/apache/jmeter/gui/report/HTMLReportExpect.json")
        val expectedRoot = mapper.readTree(expected)

        JMeterUtils.setProperty(OUTPUT_DIR_PROP, testDirectory.absolutePath)
        val reportGenerator = ReportGenerator(
            combine("testfiles", "HTMLReportTestFile.csv"), null
        )
        reportGenerator.generate()
        val statistics = File(testDirectory, "statistics.json")
        val actualRoot = mapper.readTree(statistics)

        assertEquals(expectedRoot, actualRoot, "test report json file")
    }

    @Test
    fun `check that report generation fails when format does not match and error is reported`() {
        assertThrows<GenerationException> {
            val reportGenerator = ReportGenerator(
                combine("testfiles", "HTMLReportFalseTestFile.csv"), null
            )
            reportGenerator.generate()
        }
        assertEquals("[]", testDirectory.list()?.contentDeepToString(), "testDirectory contents")
    }
}
