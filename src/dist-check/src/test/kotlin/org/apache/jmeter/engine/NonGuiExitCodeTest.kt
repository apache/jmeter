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

package org.apache.jmeter.engine

import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.util.JMeterUtils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

class NonGuiExitCodeTest : JMeterTestCase() {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `compilation error exits with failure`() {
        runPlan("\${__time(}", 1)
    }

    @Test
    fun `valid plan exits successfully`() {
        runPlan("Debug Sampler", 0)
    }

    private fun runPlan(samplerName: String, expectedExitCode: Int) {
        val plan = File(tempDir, "plan.jmx")
        plan.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <jmeterTestPlan version="1.2" properties="5.0">
              <hashTree>
                <TestPlan guiclass="TestPlanGui" testclass="TestPlan" testname="Test Plan"/>
                <hashTree>
                  <ThreadGroup guiclass="ThreadGroupGui" testclass="ThreadGroup" testname="Thread Group">
                    <stringProp name="ThreadGroup.num_threads">1</stringProp>
                    <stringProp name="ThreadGroup.ramp_time">0</stringProp>
                    <boolProp name="ThreadGroup.scheduler">false</boolProp>
                    <elementProp name="ThreadGroup.main_controller" elementType="LoopController" guiclass="LoopControlPanel" testclass="LoopController" testname="Loop Controller" enabled="true">
                      <boolProp name="LoopController.continue_forever">false</boolProp>
                      <stringProp name="LoopController.loops">1</stringProp>
                    </elementProp>
                  </ThreadGroup>
                  <hashTree>
                    <DebugSampler guiclass="TestBeanGUI" testclass="DebugSampler" testname="$samplerName"/>
                    <hashTree/>
                  </hashTree>
                </hashTree>
              </hashTree>
            </jmeterTestPlan>
            """.trimIndent()
        )
        val bin = File(JMeterUtils.getJMeterBinDir()).absoluteFile
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val log = File(tempDir, "jmeter.log")
        val results = File(tempDir, "results.jtl")
        val output = File(tempDir, "output.txt")
        val process = ProcessBuilder(
            java, "-Djava.awt.headless=true", "-jar", File(bin, "ApacheJMeter.jar").absolutePath,
            "-n", "-t", plan.absolutePath, "-l", results.absolutePath, "-j", log.absolutePath
        ).directory(bin).redirectErrorStream(true).redirectOutput(output).start()

        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS)) { "JMeter did not exit: ${output.readText()}" }
            if (expectedExitCode != 0) {
                assertTrue(log.readText().contains("Error occurred compiling the tree")) { log.readText() }
            } else {
                assertEquals(1, results.readLines().count { it.contains(samplerName) }) { results.readText() }
            }
            assertEquals(expectedExitCode, process.exitValue()) { output.readText() + "\n" + log.readText() }
        } finally {
            process.destroyForcibly()
        }
    }
}
