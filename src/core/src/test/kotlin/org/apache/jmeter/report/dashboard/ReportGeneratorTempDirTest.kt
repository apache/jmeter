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

import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.report.config.ReportGeneratorConfiguration
import org.apache.jmeter.report.processor.SampleContext
import org.apache.jmeter.util.JMeterUtils
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.parallel.Isolated
import java.io.File

private const val OTHER_RUN_EXPORTER = "jmeter.reportgenerator.exporter.otherRun.classname"
private const val OTHER_RUN_FILE = "other-run/samples"

/** Puts a file of a second report generation into the temporary directory while the first one is running. */
class OtherRunExporter : AbstractDataExporter() {
    override fun export(context: SampleContext, file: File, configuration: ReportGeneratorConfiguration) {
        File(configuration.tempDirectory, OTHER_RUN_FILE).apply {
            parentFile.mkdirs()
            writeText("in use")
        }
    }
}

@Isolated("modifies shared properties")
class ReportGeneratorTempDirTest : JMeterTestCase() {
    @TempDir
    lateinit var directory: File

    private val changedProperties = listOf(
        "jmeter.reportgenerator.temp_dir",
        "jmeter.reportgenerator.outputdir",
        "jmeter.reportgenerator.apdex_satisfied_threshold",
        "jmeter.reportgenerator.apdex_tolerated_threshold",
        OTHER_RUN_EXPORTER,
    )
    private val previousValues = mutableMapOf<String, String?>()

    @BeforeEach
    fun setProperties() {
        changedProperties.forEach { previousValues[it] = JMeterUtils.getProperty(it) }
        JMeterUtils.setProperty("jmeter.reportgenerator.temp_dir", File(directory, "temp").absolutePath)
        JMeterUtils.setProperty("jmeter.reportgenerator.outputdir", File(directory, "report").absolutePath)
        // The report configuration needs these, and other tests may replace the properties that define them
        JMeterUtils.setProperty("jmeter.reportgenerator.apdex_satisfied_threshold", "500")
        JMeterUtils.setProperty("jmeter.reportgenerator.apdex_tolerated_threshold", "1500")
    }

    @AfterEach
    fun restoreProperties() {
        previousValues.forEach { (name, value) ->
            if (value == null) {
                JMeterUtils.getJMeterProperties().remove(name)
            } else {
                JMeterUtils.setProperty(name, value)
            }
        }
    }

    private fun generateReport() {
        val results = File(JMeterUtils.getJMeterBinDir(), "testfiles/HTMLReportTestFile.csv")
        ReportGenerator(results.absolutePath, null).generate()
    }

    @Test
    fun `temporary directory created for the report is removed`() {
        generateReport()

        assertFalse(File(directory, "temp").exists(), "temporary directory exists after report generation")
    }

    @Test
    fun `temporary directory that existed before the report is kept`() {
        val temp = File(directory, "temp").apply { mkdir() }

        generateReport()

        assertEquals(emptyList<File>(), temp.listFiles()?.toList(), "contents of the temporary directory")
    }

    @Test
    fun `files of another report generation are kept in the temporary directory`() {
        JMeterUtils.setProperty(OTHER_RUN_EXPORTER, OtherRunExporter::class.java.name)

        generateReport()

        val remaining = File(directory, "temp").walk().filter { it.isFile }.toList()
        assertEquals(listOf(File(directory, "temp/$OTHER_RUN_FILE")), remaining, "files in the temporary directory")
    }

    @Test
    fun `temporary directory that cannot be used is reported with its property`() {
        val temp = File(directory, "temp").apply { writeText("not a directory") }

        val exception = assertThrows<GenerationException> { generateReport() }

        assertEquals(
            "Cannot create temporary directory in \"${temp.absolutePath}\", " +
                "check property \"jmeter.reportgenerator.temp_dir\"",
            exception.message,
            "exception message"
        )
    }
}
