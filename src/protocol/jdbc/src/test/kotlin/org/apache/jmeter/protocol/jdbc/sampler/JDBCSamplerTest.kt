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

import org.apache.jmeter.config.ConfigTestElement
import org.apache.jmeter.config.gui.SimpleConfigGui
import org.apache.jmeter.protocol.jdbc.executeForTest
import org.apache.jmeter.samplers.SampleResult
import org.apache.jmeter.test.proxy
import org.apache.jmeter.testelement.TestElementSchema
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.sql.Connection
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Statement

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JDBCSamplerTest {

    lateinit var sut: JDBCSampler

    @BeforeEach
    fun setup() {
        sut = JDBCSampler()
    }

    @Test
    fun `applies matches SimpleConfigGui`() {
        val configElement = ConfigTestElement().apply {
            this[TestElementSchema.guiClass] = SimpleConfigGui::class.java.name
        }
        assertTrue(
            sut.applies(configElement),
            "JDBCSampler should apply to SimpleConfigGui"
        )
        configElement[TestElementSchema.guiClass] = "org.apache.jmeter.config.gui.SomethingElse"
        assertFalse(
            sut.applies(configElement),
            "JDBCSampler should not apply to gui.SomethingElse"
        )
    }

    /* AbstractJDBCTestElement tests */

    @Test
    fun `execute with SELECT query`() {
        val events = mutableListOf<String>()
        val meta = proxy<ResultSetMetaData> { method, _ ->
            when (method.name) {
                "getColumnCount" -> {
                    events.add("meta.columnCount")
                    0
                }
                else -> throw UnsupportedOperationException("Unexpected ResultSetMetaData.${method.name}")
            }
        }
        val rs = proxy<ResultSet> { method, _ ->
            when (method.name) {
                "getMetaData" -> {
                    events.add("rs.metaData")
                    meta
                }
                "next" -> {
                    events.add("rs.next")
                    false
                }
                "close" -> {
                    events.add("rs.close")
                    throw SQLException("close failed")
                }
                else -> throw UnsupportedOperationException("Unexpected ResultSet.${method.name}")
            }
        }
        val stmt = proxy<Statement> { method, args ->
            when (method.name) {
                "setQueryTimeout" -> {
                    events.add("stmt.queryTimeout=${args[0]}")
                    null
                }
                "setMaxRows" -> {
                    events.add("stmt.maxRows=${args[0]}")
                    null
                }
                "executeQuery" -> {
                    events.add("stmt.executeQuery(${args[0]})")
                    rs
                }
                "close" -> {
                    events.add("stmt.close")
                    null
                }
                else -> throw UnsupportedOperationException("Unexpected Statement.${method.name}")
            }
        }
        val conn = proxy<Connection> { method, _ ->
            when (method.name) {
                "createStatement" -> {
                    events.add("conn.createStatement")
                    stmt
                }
                else -> throw UnsupportedOperationException("Unexpected Connection.${method.name}")
            }
        }
        val sample = object : SampleResult() {
            override fun latencyEnd() {
                events.add("sample.latencyEnd")
                super.latencyEnd()
            }
        }

        sut.query = "SELECT"
        sut.maxRows = "10"
        val response = sut.executeForTest(conn, sample)

        assertEquals(
            listOf(
                "conn.createStatement",
                "stmt.queryTimeout=0",
                "stmt.maxRows=10",
                "stmt.executeQuery(SELECT)",
                "sample.latencyEnd",
                "rs.metaData",
                "meta.columnCount",
                "rs.next",
                "rs.close",
                "stmt.close",
            ),
            events,
            "JDBC call sequence"
        )
        assertArrayEquals(byteArrayOf(), response, "response")
    }

    @Test
    fun `Limit ResultSet does not configure JDBC max rows`() {
        var nextCalls = 0
        var maxRowsConfigured = false
        var queryTimeout: Int? = null
        var executedQuery: String? = null
        val meta = proxy<ResultSetMetaData> { method, _ ->
            when (method.name) {
                "getColumnCount" -> 0
                else -> throw UnsupportedOperationException("Unexpected ResultSetMetaData.${method.name}")
            }
        }
        val rs = proxy<ResultSet> { method, _ ->
            when (method.name) {
                "getMetaData" -> meta
                "next" -> {
                    nextCalls++
                    true
                }
                "close" -> null
                else -> throw UnsupportedOperationException("Unexpected ResultSet.${method.name}")
            }
        }
        val stmt = proxy<Statement> { method, args ->
            when (method.name) {
                "setQueryTimeout" -> {
                    queryTimeout = args[0] as Int
                    null
                }
                "setMaxRows" -> {
                    maxRowsConfigured = true
                    null
                }
                "executeQuery" -> {
                    executedQuery = args[0] as String
                    rs
                }
                "close" -> null
                else -> throw UnsupportedOperationException("Unexpected Statement.${method.name}")
            }
        }
        val conn = proxy<Connection> { method, _ ->
            when (method.name) {
                "createStatement" -> stmt
                else -> throw UnsupportedOperationException("Unexpected Connection.${method.name}")
            }
        }

        sut.query = "SELECT"
        sut.resultSetMaxRows = "1"
        sut.executeForTest(conn, SampleResult())

        assertEquals(0, queryTimeout, "queryTimeout")
        assertEquals("SELECT", executedQuery, "executedQuery")
        assertEquals(1, nextCalls, "rs.next() call count")
        assertFalse(maxRowsConfigured, "stmt.maxRows should not be configured when resultSetMaxRows is set")
    }

    @Test
    fun `Catches SQLException during Connection closing`() {
        var closed = false
        val failingConnection = proxy<Connection> { method, _ ->
            if (method.name == "close") {
                closed = true
                throw SQLException()
            }
            throw UnsupportedOperationException("Unexpected Connection.${method.name}")
        }
        JDBCSampler.close(failingConnection)
        assertTrue(closed, "Connection.close() should be called")
    }

    @Test
    fun `Catches SQLException during Statement closing`() {
        var closed = false
        val failingStatement = proxy<Statement> { method, _ ->
            if (method.name == "close") {
                closed = true
                throw SQLException()
            }
            throw UnsupportedOperationException("Unexpected Statement.${method.name}")
        }
        JDBCSampler.close(failingStatement)
        assertTrue(closed, "Statement.close() should be called")
    }

    @Test
    fun `Catches SQLException during ResultSet closing`() {
        var closed = false
        val failingResultSet = proxy<ResultSet> { method, _ ->
            if (method.name == "close") {
                closed = true
                throw SQLException()
            }
            throw UnsupportedOperationException("Unexpected ResultSet.${method.name}")
        }
        JDBCSampler.close(failingResultSet)
        assertTrue(closed, "ResultSet.close() should be called")
    }

    data class GetIntegerQueryTimeoutCase(val initialTimeout: String, val expectedTimeout: Int, val message: String? = null)

    @ParameterizedTest
    @MethodSource("getIntegerQueryTimeoutCases")
    fun `getIntegerQueryTimeout returns #expectedTimeout from #initialTimeout`(case: GetIntegerQueryTimeoutCase) {
        sut.queryTimeout = case.initialTimeout
        assertEquals(case.expectedTimeout, sut.getIntegerQueryTimeout(), case.message)
    }

    fun getIntegerQueryTimeoutCases() = listOf(
        GetIntegerQueryTimeoutCase("0", 0),
        GetIntegerQueryTimeoutCase("1", 1),
        GetIntegerQueryTimeoutCase("2147483647", Integer.MAX_VALUE),
        GetIntegerQueryTimeoutCase("-1", -1),
        GetIntegerQueryTimeoutCase("-2147483648", Integer.MIN_VALUE),
        GetIntegerQueryTimeoutCase("2147483648", 0, "max int + 1"),
        GetIntegerQueryTimeoutCase("-2147483649", 0, "min int - 1"),
        GetIntegerQueryTimeoutCase("nan", 0),
        GetIntegerQueryTimeoutCase("", 0),
    )
}
