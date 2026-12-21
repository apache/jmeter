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

package org.apache.jmeter.protocol.jdbc.sampler

import org.apache.jmeter.engine.StandardJMeterEngine
import org.apache.jmeter.junit.JMeterTestCase
import org.apache.jmeter.protocol.jdbc.config.DataSourceElement
import org.apache.jmeter.samplers.SampleResult
import org.apache.jmeter.save.SaveService
import org.apache.jmeter.test.samplers.CollectSamplesListener
import org.apache.jorphan.collections.HashTree
import org.apache.jorphan.test.JMeterSerialTest
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.SQLFeatureNotSupportedException
import java.time.Duration
import java.util.Properties

class JDBCRowLimitsPlanTest : JMeterTestCase(), JMeterSerialTest {
    @Test
    fun `saved row limits apply independently to each execution of pooled statements`() {
        val results = runPlan(loadPlan())

        assertEquals(
            listOf(
                "Statement limit smaller" to "N\n1\n2",
                "Client limit only" to "N\n1\n2\n3\n4\n5",
                "Client limit smaller" to "N\n1\n2\n3",
                "Callable with statement limit" to "N\n1\n2",
                "Callable without statement limit" to "N\n1\n2\n3\n4\n5",
            ),
            results.map { result ->
                result.sampleLabel to result.responseDataAsString.substringBefore("\n\n").trim()
            },
        )
    }

    @Test
    fun `a failed row limit reset discards the pooled connection`() {
        val tree = loadPlan()
        val dataSource = tree.getTree(tree.array.single()).array.filterIsInstance<DataSourceElement>().single()
        dataSource.setProperty("driver", ResetFailingDriver::class.java.name)

        val results = runPlan(tree).associateBy { it.sampleLabel }
        val capped = results.getValue("Statement limit smaller")
        val uncapped = results.getValue("Client limit only")
        assertAll(
            { assertFalse(capped.isSuccessful, capped.responseMessage) },
            { assertEquals("Could not restore the statement row limit", capped.responseDataAsString) },
            { assertTrue(uncapped.isSuccessful, uncapped.responseMessage) },
            { assertEquals("N\n1\n2\n3\n4\n5", uncapped.responseDataAsString.trim()) },
        )
    }

    private fun loadPlan() = SaveService.loadTree(File(getResourceFilePath("jdbc-row-limits.jmx")))

    private fun runPlan(tree: HashTree): List<SampleResult> {
        val listener = CollectSamplesListener()
        tree.getTree(tree.array.single()).add(listener)
        StandardJMeterEngine().apply {
            configure(tree)
            runTest()
            try {
                awaitTermination(Duration.ofSeconds(10))
            } finally {
                if (isActive) {
                    stopTest(true)
                }
            }
        }
        return listener.events.map { it.result }
    }

    class ResetFailingDriver : Driver by DriverManager.getDriver("jdbc:hsqldb:mem:jmeterRowLimits") {
        private var failReset = true

        override fun connect(url: String, info: Properties): Connection =
            jdbcProxy<Connection>(DriverManager.getConnection(url, info)) { method, _, forward ->
                val result = forward()
                if (method.name == "prepareStatement") {
                    jdbcProxy(result as PreparedStatement) { statementMethod, args, forwardStatement ->
                        if (statementMethod.name == "setMaxRows" && args[0] == 0 && failReset) {
                            failReset = false
                            throw SQLFeatureNotSupportedException("Could not restore the statement row limit", "0A000")
                        }
                        forwardStatement()
                    }
                } else {
                    result
                }
            }

        private inline fun <reified T> jdbcProxy(
            delegate: T,
            crossinline invoke: (Method, Array<out Any?>, () -> Any?) -> Any?,
        ): T = T::class.java.cast(
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
                val arguments = args ?: emptyArray()
                invoke(method, arguments) {
                    try {
                        method.invoke(delegate, *arguments)
                    } catch (e: InvocationTargetException) {
                        throw e.targetException
                    }
                }
            },
        )
    }
}
