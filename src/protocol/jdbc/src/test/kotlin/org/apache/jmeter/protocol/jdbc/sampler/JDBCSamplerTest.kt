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

import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.apache.jmeter.config.ConfigTestElement
import org.apache.jmeter.config.gui.SimpleConfigGui
import org.apache.jmeter.protocol.jdbc.executeForTest
import org.apache.jmeter.samplers.SampleResult
import org.apache.jmeter.testelement.TestElementSchema
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.sql.CallableStatement
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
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
        val configElement = SimpleConfigGui().createTestElement() as ConfigTestElement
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

    @ParameterizedTest
    @ValueSource(ints = [0, 10, Int.MAX_VALUE])
    fun `select passes the statement row limit to JDBC`(limit: Int) {
        val meta = mockk<ResultSetMetaData> {
            every { columnCount } returns 0
        }
        val rs = mockk<ResultSet> {
            every { metaData } returns meta
            every { close() } throws SQLException()
            every { next() } returns false
        }
        val stmt = mockk<Statement> {
            every { executeQuery(any()) } returns rs
            justRun { queryTimeout = any() }
            justRun { maxRows = any() }
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { createStatement() } returns stmt
        }
        val sample = mockk<SampleResult> {
            justRun { latencyEnd() }
        }

        sut.query = "SELECT"
        sut.maxRows = limit.toString()
        val response = sut.executeForTest(conn, sample)

        verifyOrder {
            conn.createStatement()
            stmt.queryTimeout = 0
            stmt.maxRows = limit
            stmt.executeQuery(any())
            sample.latencyEnd()
            // getStringFromResultSet
            rs.metaData
            meta.columnCount
            rs.next()
            rs.close()
            stmt.close()
            // conn.close() // closed by JDBCSampler
        }
        assertArrayEquals(byteArrayOf(), response, "response")
    }

    @Test
    fun `Limit ResultSet does not configure JDBC max rows`() {
        val meta = mockk<ResultSetMetaData> {
            every { columnCount } returns 0
        }
        val rs = mockk<ResultSet> {
            every { metaData } returns meta
            every { next() } returnsMany listOf(true, true, false)
            justRun { close() }
        }
        val stmt = mockk<Statement> {
            every { executeQuery(any()) } returns rs
            justRun { queryTimeout = any() }
            every { maxRows = any() } throws SQLFeatureNotSupportedException()
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { createStatement() } returns stmt
        }
        val sample = mockk<SampleResult> {
            justRun { latencyEnd() }
        }

        sut.query = "SELECT"
        sut.resultSetMaxRows = "1"
        sut.executeForTest(conn, sample)

        verifyOrder {
            stmt.queryTimeout = 0
            stmt.executeQuery(any())
        }
        verify(exactly = 1) { rs.next() }
        verify(exactly = 0) { stmt.maxRows = any() }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 2])
    fun `failed prepared select restores the previous statement limit before returning the statement`(limit: Int) {
        val executionError = SQLException("Query failed")
        val stmt = mockk<PreparedStatement> {
            justRun { queryTimeout = any() }
            every { maxRows } returns 7
            justRun { maxRows = any() }
            every { executeQuery() } throws executionError
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { prepareStatement("SELECT") } returns stmt
        }

        sut.query = "SELECT"
        sut.queryType = "Prepared Select Statement"
        sut.maxRows = limit.toString()
        val error = assertThrows(SQLException::class.java) {
            sut.executeForTest(conn, SampleResult())
        }

        assertSame(executionError, error)
        verifyOrder {
            stmt.maxRows = limit
            stmt.executeQuery()
            stmt.maxRows = 7
            stmt.close()
        }
    }

    @Test
    fun `a blank prepared select row limit leaves the driver's row limit alone`() {
        val meta = mockk<ResultSetMetaData> {
            every { columnCount } returns 0
        }
        val resultSet = mockk<ResultSet> {
            every { metaData } returns meta
            every { next() } returns false
            justRun { close() }
        }
        val stmt = mockk<PreparedStatement> {
            justRun { queryTimeout = any() }
            every { maxRows } throws SQLFeatureNotSupportedException()
            every { maxRows = any() } throws SQLFeatureNotSupportedException()
            every { executeQuery() } returns resultSet
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { prepareStatement("SELECT") } returns stmt
        }
        val sample = mockk<SampleResult> {
            justRun { latencyEnd() }
        }

        sut.query = "SELECT"
        sut.queryType = "Prepared Select Statement"
        sut.executeForTest(conn, sample)

        verify(exactly = 1) { stmt.executeQuery() }
        verify(exactly = 0) { stmt.maxRows }
        verify(exactly = 0) { stmt.maxRows = any() }
    }

    @Test
    fun `prepared updates work when the driver rejects statement row limits`() {
        val stmt = mockk<PreparedStatement> {
            justRun { queryTimeout = any() }
            every { maxRows = any() } throws SQLFeatureNotSupportedException()
            every { executeUpdate() } returns 1
            every { updateCount } returnsMany listOf(1, -1)
            every { moreResults } returns false
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { prepareStatement("INSERT") } returns stmt
        }
        val sample = mockk<SampleResult> {
            justRun { latencyEnd() }
        }

        sut.query = "INSERT"
        sut.queryType = "Prepared Update Statement"
        sut.maxRows = "2"
        val response = sut.executeForTest(conn, sample)

        assertEquals("1 updates.\n", response.decodeToString())
        verify(exactly = 1) { stmt.executeUpdate() }
        verify(exactly = 0) { stmt.maxRows = any() }
    }

    @Test
    fun `a rejected callable row limit prevents execution`() {
        val unsupported = SQLFeatureNotSupportedException("Row limit unsupported")
        val resetFailure = SQLFeatureNotSupportedException("Row limit reset unsupported")
        val stmt = mockk<CallableStatement> {
            justRun { queryTimeout = any() }
            every { maxRows } returns 0
            every { maxRows = 2 } throws unsupported
            every { maxRows = 0 } throws resetFailure
            every { execute() } returns false
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { prepareCall("CALL") } returns stmt
        }
        val sample = mockk<SampleResult> {
            justRun { latencyEnd() }
        }

        sut.query = "CALL"
        sut.queryType = "Callable Statement"
        sut.maxRows = "2"
        val error = assertThrows(SQLFeatureNotSupportedException::class.java) {
            sut.executeForTest(conn, sample)
        }

        assertSame(unsupported, error)
        assertEquals(listOf(resetFailure), error.suppressed.toList())
        verify(exactly = 0) { stmt.execute() }
    }

    @ParameterizedTest
    @ValueSource(strings = ["1,000", "2147483648", "-1"])
    fun `an invalid statement limit fails before the query`(limit: String) {
        val stmt = mockk<Statement> {
            justRun { queryTimeout = any() }
            every { executeQuery("SELECT") } throws SQLException("Query executed")
            justRun { close() }
        }
        val conn = mockk<Connection> {
            every { createStatement() } returns stmt
        }

        sut.query = "SELECT"
        sut.maxRows = limit
        val error = assertThrows(SQLException::class.java) {
            sut.executeForTest(conn, SampleResult())
        }

        assertEquals(
            "Invalid Statement Max Rows value \"$limit\". Enter a whole number from 0 to 2147483647, or leave the field blank.",
            error.message,
        )
        verify(exactly = 0) { stmt.executeQuery(any()) }
    }

    @Test
    fun `Catches SQLException during Connection closing`() {
        val mockConnection = mockk<Connection> {
            every { close() } throws SQLException()
        }
        JDBCSampler.close(mockConnection)
    }

    @Test
    fun `Catches SQLException during Statement closing`() {
        val mockStatement = mockk<Statement> {
            every { close() } throws SQLException()
        }
        JDBCSampler.close(mockStatement)
    }

    @Test
    fun `Catches SQLException during ResultSet closing`() {
        val mockStatement = mockk<ResultSet> {
            every { close() } throws SQLException()
        }
        JDBCSampler.close(mockStatement)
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
