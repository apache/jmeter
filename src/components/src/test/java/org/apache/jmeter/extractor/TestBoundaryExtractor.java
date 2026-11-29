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

package org.apache.jmeter.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URL;

import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.JMeterContext;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterVariables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class TestBoundaryExtractor {

    private BoundaryExtractor extractor;

    private SampleResult result;

    private JMeterVariables vars;

    private JMeterContext jmctx;

    @BeforeEach
    public void setUp() {
        jmctx = JMeterContextService.getContext();
        extractor = new BoundaryExtractor();
        extractor.setThreadContext(jmctx);
        extractor.setRefName("regVal");
        result = new SampleResult();
        String data = "<company-xmlext-query-ret><row></row></company-xmlext-query-ret>";
        result.setResponseData(data, null);
        result.setResponseHeaders("Header1: Value1\nHeader2: Value2");
        result.setResponseCode("abcd");
        result.setResponseMessage("The quick brown fox");
        vars = new JMeterVariables();
        jmctx.setVariables(vars);
        jmctx.setPreviousResult(result);
    }

    private String extractFrom(String field, String left, String right) {
        extractor.setUseField(field);
        extractor.setLeftBoundary(left);
        extractor.setRightBoundary(right);
        extractor.setMatchNumber(1);
        extractor.setDefaultValue("NONE");
        extractor.process();
        return vars.get("regVal");
    }

    @Test
    public void testEachFieldIsReadFromTheRightPlace() throws Exception {
        result.setURL(new URL("http://example.com/path?id=42"));
        result.setRequestHeaders("ReqH: rv");
        assertEquals("Value1", extractFrom(RegexExtractor.USE_HDRS, "Header1: ", "\n"));
        assertEquals("rv", extractFrom(RegexExtractor.USE_REQUEST_HDRS, "ReqH: ", ""));
        assertEquals("bc", extractFrom(RegexExtractor.USE_CODE, "a", "d"));
        assertEquals("quick", extractFrom(RegexExtractor.USE_MESSAGE, "The ", " brown"));
        assertEquals("42", extractFrom(RegexExtractor.USE_URL, "id=", ""));
        assertEquals("xmlext", extractFrom(RegexExtractor.USE_BODY, "<company-", "-query"));
        // Body text is not searched when another field is chosen.
        assertEquals("NONE", extractFrom(RegexExtractor.USE_CODE, "<company-", "-query"));
    }

    @Test
    public void testUnescapedBodyIsUnescaped() {
        result.setResponseData("x=&lt;v&gt;", null);
        assertEquals("v", extractFrom(RegexExtractor.USE_BODY_UNESCAPED, "<", ">"));
        assertEquals("NONE", extractFrom(RegexExtractor.USE_BODY, "<", ">"));
    }

    @Test
    public void testRandomMatchWithNoMatchGivesDefault() {
        extractor.setLeftBoundary("[");
        extractor.setRightBoundary("]");
        extractor.setMatchNumber(0);
        extractor.setDefaultValue("NONE");
        extractor.process();
        assertEquals("NONE", vars.get("regVal"));
    }

    @Test
    public void testNoBoundariesOneVariable() {
        vars.put("content", "one");
        extractor.setMatchNumber(1);
        extractor.setRefName("varname");
        extractor.setScopeVariable("content");
        extractor.setThreadContext(jmctx);
        extractor.process();
        assertEquals("one", vars.get("varname"));
        assertNull(vars.get("varname_1"), "Indexed variable name should be null");
        assertNull(vars.get("varname_matchNr"), "MatchNumber is incorrect");
    }

    @Test
    public void testNoBoundaries() {
        vars.put("content", "one");
        extractor.setMatchNumber(-1);
        extractor.setRefName("varname");
        extractor.setScopeVariable("content");
        extractor.setThreadContext(jmctx);
        extractor.process();
        assertNull(vars.get("varname"), "Non indexed variable name should be null");
        assertEquals("one", vars.get("varname_1"), "First match is incorrect");
        assertEquals("1", vars.get("varname_matchNr"), "MatchNumber is incorrect");
    }

    @Test
    public void testOnlyLeftBoundary() {
        vars.put("content", "one");
        extractor.setLeftBoundary("o");
        extractor.setMatchNumber(-1);
        extractor.setRefName("varname");
        extractor.setScopeVariable("content");
        extractor.setThreadContext(jmctx);
        extractor.process();

        assertNull(vars.get("varname"), "Non indexed variable name should be null");
        assertEquals("ne", vars.get("varname_1"), "First match is incorrect");
        assertEquals("1", vars.get("varname_matchNr"), "MatchNumber is incorrect");
    }

    @Test
    public void testOnlyRightBoundary() {
        vars.put("content", "one");
        extractor.setRightBoundary("e");
        extractor.setMatchNumber(-1);
        extractor.setRefName("varname");
        extractor.setScopeVariable("content");
        extractor.setThreadContext(jmctx);
        extractor.process();
        assertNull(vars.get("varname"), "Non indexed variable name should be null");
        assertEquals("on", vars.get("varname_1"), "First match is incorrect");
        assertEquals("1", vars.get("varname_matchNr"), "MatchNumber is incorrect");
    }

    @ParameterizedTest
    @CsvSource(value = {"'',''", "o,''", "'',e"})
    public void testEmptyBoundaryMatchNumberTwoGivesDefaultInEveryScope(String left, String right) {
        // An empty boundary gives at most one match, so Match No. 2 must fall back to the default
        result.setResponseData("one", null);
        vars.put("content", "one");
        extractor.setLeftBoundary(left);
        extractor.setRightBoundary(right);
        extractor.setMatchNumber(2);
        extractor.setDefaultValue("NOT_FOUND");
        extractor.setRefName("varname");

        extractor.process();
        assertEquals("NOT_FOUND", vars.get("varname"), "sample scope");

        extractor.setScopeVariable("content");
        extractor.process();
        assertEquals("NOT_FOUND", vars.get("varname"), "variable scope");
    }
}
