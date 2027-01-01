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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.parallel.Isolated
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.absolutePathString
import kotlin.io.path.copyToRecursively

@Isolated("modifies shared properties")
class ReportGeneratorTest : JMeterTestCase() {
    @TempDir
    lateinit var testDirectory: File

    @TempDir
    lateinit var reportTempDirectory: File

    @BeforeEach
    fun useTempDirectoryForReportFiles() {
        JMeterUtils.setProperty("jmeter.reportgenerator.temp_dir", File(reportTempDirectory, "temp").absolutePath)
        // A test that overrides the templates must not affect the tests that run after it
        JMeterUtils.getJMeterProperties().remove("jmeter.reportgenerator.exporter.html.property.template_dir")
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
        JMeterUtils.setProperty("jmeter.reportgenerator.exporter.html.property.template_dir", roTemplate.absolutePathString())

        val mapper = ObjectMapper()
        val expected = ReportGenerator::class.java.getResource("/org/apache/jmeter/gui/report/HTMLReportExpect.json")
        val expectedRoot = mapper.readTree(expected)

        JMeterUtils.setProperty("jmeter.reportgenerator.outputdir", testDirectory.absolutePath)
        val reportGenerator = ReportGenerator(
            combine("testfiles", "HTMLReportTestFile.csv"), null
        )
        reportGenerator.generate()
        val statistics = File(testDirectory, "statistics.json")
        val actualRoot = mapper.readTree(statistics)

        assertEquals(expectedRoot, actualRoot, "test report json file")
    }

    @Test
    fun `check that report generation succeeds and statistics json are generated`() {
        val mapper = ObjectMapper()
        val expected = ReportGenerator::class.java.getResource("/org/apache/jmeter/gui/report/HTMLReportExpect.json")
        val expectedRoot = mapper.readTree(expected)

        JMeterUtils.setProperty("jmeter.reportgenerator.outputdir", testDirectory.absolutePath)
        val reportGenerator = ReportGenerator(
            combine("testfiles", "HTMLReportTestFile.csv"), null
        )
        reportGenerator.generate()
        val statistics = File(testDirectory, "statistics.json")
        val actualRoot = mapper.readTree(statistics)

        assertEquals(expectedRoot, actualRoot, "test report json file")
    }

    @ParameterizedTest
    @ValueSource(strings = ["result.csv", "run[1.csv"])
    fun `check that only the given results file is reported`(fileName: String) {
        val source = File(combine("testfiles", "HTMLReportTestFile.csv"))
        val results = source.copyTo(File(reportTempDirectory, fileName))
        source.copyTo(File(reportTempDirectory, fileName.removeSuffix(".csv") + "-1.csv"))

        JMeterUtils.setProperty("jmeter.reportgenerator.outputdir", testDirectory.absolutePath)
        ReportGenerator(results.absolutePath, null).generate()

        val mapper = ObjectMapper()
        val expected = ReportGenerator::class.java.getResource("/org/apache/jmeter/gui/report/HTMLReportExpect.json")
        val actual = mapper.readTree(File(testDirectory, "statistics.json"))
        assertEquals(mapper.readTree(expected), actual, "test report json file")
    }

    @Test
    fun `check that report generation leaves other files in the temporary directory`() {
        val tempDirectory = File(reportTempDirectory, "temp").apply { mkdir() }
        val otherRun = File(tempDirectory, "latencyVsRequest").apply { mkdir() }

        JMeterUtils.setProperty("jmeter.reportgenerator.outputdir", testDirectory.absolutePath)
        ReportGenerator(combine("testfiles", "HTMLReportTestFile.csv"), null).generate()

        assertEquals(listOf(otherRun), tempDirectory.listFiles()?.toList(), "temporary directory contents")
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
