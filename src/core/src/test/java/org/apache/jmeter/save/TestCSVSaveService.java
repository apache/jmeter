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

package org.apache.jmeter.save;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.samplers.SampleSaveConfiguration;
import org.apache.jmeter.visualizers.Visualizer;
import org.apache.jorphan.util.JMeterError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class TestCSVSaveService extends JMeterTestCase {

    private static void checkSplitString(String input, char delim, String[] expected) throws Exception {
        String[] out = CSVSaveService.csvSplitString(input, delim);
        checkStrings(expected, out);
    }

    private static void checkStrings(String[] expected, String[] out) {
        assertEquals(expected.length, out.length, "Incorrect number of strings returned");
        for(int i = 0; i < out.length; i++){
           assertEquals(expected[i], out[i], "Incorrect entry returned");
        }
    }

    // This is what JOrphanUtils.split() does
    @Test
    public void testSplitEmpty() throws Exception {
        checkSplitString("",         ',', new String[]{});
    }

    // These tests should agree with those for JOrphanUtils.split() as far as possible

    @Test
    public void testSplitUnquoted() throws Exception {
        checkSplitString("a",         ',', new String[]{"a"});
        checkSplitString("a,bc,d,e", ',', new String[]{"a","bc","d","e"});
        checkSplitString(",bc,d,e",  ',', new String[]{"","bc","d","e"});
        checkSplitString("a,,d,e",   ',', new String[]{"a","","d","e"});
        checkSplitString("a,bc, ,e", ',', new String[]{"a","bc"," ","e"});
        checkSplitString("a,bc,d, ", ',', new String[]{"a","bc","d"," "});
        checkSplitString("a,bc,d,",  ',', new String[]{"a","bc","d",""});
        checkSplitString("a,bc,,",   ',', new String[]{"a","bc","",""});
        checkSplitString("a,,,",     ',', new String[]{"a","","",""});
        checkSplitString("a,bc,d,\n",',', new String[]{"a","bc","d",""});

        // \u00e7 = LATIN SMALL LETTER C WITH CEDILLA
        // \u00e9 = LATIN SMALL LETTER E WITH ACUTE
        checkSplitString("a,b\u00e7,d,\u00e9", ',', new String[]{"a","b\u00e7","d","\u00e9"});
    }

    @Test
    public void testSplitQuoted() throws Exception {
        checkSplitString("a,bc,d,e",     ',', new String[]{"a","bc","d","e"});
        checkSplitString(",bc,d,e",      ',', new String[]{"","bc","d","e"});
        checkSplitString("\"\",bc,d,e",  ',', new String[]{"","bc","d","e"});
        checkSplitString("a,,d,e",       ',', new String[]{"a","","d","e"});
        checkSplitString("a,\"\",d,e",   ',', new String[]{"a","","d","e"});
        checkSplitString("a,bc, ,e",     ',', new String[]{"a","bc"," ","e"});
        checkSplitString("a,bc,\" \",e", ',', new String[]{"a","bc"," ","e"});
        checkSplitString("a,bc,d, ",     ',', new String[]{"a","bc","d"," "});
        checkSplitString("a,bc,d,\" \"", ',', new String[]{"a","bc","d"," "});
        checkSplitString("a,bc,d,",      ',', new String[]{"a","bc","d",""});
        checkSplitString("a,bc,d,\"\"",  ',', new String[]{"a","bc","d",""});
        checkSplitString("a,bc,d,\"\"\n",',', new String[]{"a","bc","d",""});

        // \u00e7 = LATIN SMALL LETTER C WITH CEDILLA
        // \u00e9 = LATIN SMALL LETTER E WITH ACUTE
        checkSplitString("\"a\",\"b\u00e7\",\"d\",\"\u00e9\"", ',', new String[]{"a","b\u00e7","d","\u00e9"});
    }

    @Test
    public void testSplitBadQuote() throws Exception {
        assertThrows(IOException.class, () -> checkSplitString("a\"b", ',', new String[] {}));
    }

    @Test
    public void testSplitMultiLine() throws Exception  {
        String line="a,,\"c\nd\",e\n,,f,g,\n\n";
        String[] out;
        BufferedReader br = new BufferedReader(new StringReader(line));
        out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{"a","","c\nd","e"}, out);
        out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{"","","f","g",""}, out);
        out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{""}, out); // Blank line
        assertEquals(-1, br.read(), "Expected to be at EOF");
        // Empty strings at EOF
        out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{}, out);
        out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{}, out);
    }

    @Test
    public void testBlankLine() throws Exception  {
        BufferedReader br = new BufferedReader(new StringReader("\n"));
        String[] out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{""}, out);
        assertEquals(-1, br.read(), "Expected to be at EOF");
    }

    @Test
    public void testBlankLineQuoted() throws Exception  {
        BufferedReader br = new BufferedReader(new StringReader("\"\"\n"));
        String[] out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{""}, out);
        assertEquals(-1, br.read(), "Expected to be at EOF");
    }

    @Test
    public void testEmptyFile() throws Exception  {
        BufferedReader br = new BufferedReader(new StringReader(""));
        String[] out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{}, out);
        assertEquals(-1, br.read(), "Expected to be at EOF");
    }

    @Test
    public void testShortFile() throws Exception  {
        BufferedReader br = new BufferedReader(new StringReader("a"));
        String[] out = CSVSaveService.csvReadFile(br, ',');
        checkStrings(new String[]{"a"}, out);
        assertEquals(-1, br.read(), "Expected to be at EOF");
    }

    @Test
    // header text should not change unexpectedly
    // if this test fails, check whether the default was intentionally changed or not
    public void testHeader() {
        final String HDR = "timeStamp,elapsed,label,responseCode,responseMessage,threadName,dataType,success,"
                + "failureMessage,bytes,sentBytes,grpThreads,allThreads,URL,Latency,IdleTime,Connect";
        assertEquals(HDR, CSVSaveService.printableFieldNamesToString(), "Header text has changed");
    }

    @Test
    // sample format should not change unexpectedly
    // if this test fails, check whether the default was intentionally changed or not
    public void testSample() throws MalformedURLException {
        final String RESULT = "1,2,3,4,5,6,7,true,,8,9,10,11,https://jmeter.apache.org,12,13,14";
        SampleResult result = new SampleResult();
        result.setSaveConfig(new SampleSaveConfiguration());
        result.setStampAndTime(1, 2);
        result.setSampleLabel("3");
        result.setResponseCode("4");
        result.setResponseMessage("5");
        result.setThreadName("6");
        result.setDataType("7");
        result.setSuccessful(true);
        result.setBytes(8L);
        result.setURL(new URL("https://jmeter.apache.org"));
        result.setSentBytes(9);
        result.setGroupThreads(10);
        result.setAllThreads(11);
        result.setLatency(12);
        result.setIdleTime(13);
        result.setConnectTime(14);

        assertEquals(RESULT, CSVSaveService.resultToDelimitedString(new SampleEvent(result,"")), "Result text has changed");
    }

    private static List<SampleResult> readResults(Path dir, ResultCollector collector, String... lines)
            throws IOException {
        Path file = dir.resolve("results.csv");
        Files.write(file, List.of(lines), StandardCharsets.UTF_8);
        List<SampleResult> results = new ArrayList<>();
        Visualizer visualizer = new Visualizer() {
            @Override
            public void add(SampleResult sample) {
                results.add(sample);
            }

            @Override
            public boolean isStats() {
                return false;
            }
        };
        CSVSaveService.processSamples(file.toString(), visualizer, collector);
        return results;
    }

    @Test
    public void testReadBackDefaultFields(@TempDir Path dir) throws IOException {
        // The reader skips the failure message and URL columns, so they are not checked.
        List<SampleResult> results = readResults(dir, new ResultCollector(),
                CSVSaveService.printableFieldNamesToString(),
                "1000,2,lbl,404,Not Found,tn 1-1,text,false,boom,8,9,10,11,https://jmeter.apache.org,12,13,14");
        assertEquals(1, results.size());
        SampleResult r = results.get(0);
        assertEquals(1000, r.getTimeStamp());
        assertEquals(2, r.getTime());
        assertEquals("lbl", r.getSampleLabel());
        assertEquals("404", r.getResponseCode());
        assertEquals("Not Found", r.getResponseMessage());
        assertEquals("tn 1-1", r.getThreadName());
        assertEquals("text", r.getDataType());
        assertFalse(r.isSuccessful());
        assertEquals(8, r.getBytesAsLong());
        assertEquals(9, r.getSentBytes());
        assertEquals(10, r.getGroupThreads());
        assertEquals(11, r.getAllThreads());
        assertEquals(12, r.getLatency());
        assertEquals(13, r.getIdleTime());
        assertEquals(14, r.getConnectTime());
    }

    @Test
    public void testReadBackOnlyErrorsWhenAsked(@TempDir Path dir) throws IOException {
        ResultCollector collector = new ResultCollector();
        collector.setErrorLogging(true);
        List<SampleResult> results = readResults(dir, collector,
                CSVSaveService.printableFieldNamesToString(),
                "1000,2,ok,200,OK,t,text,true,,8,9,1,1,,12,13,14",
                "1001,3,bad,500,Err,t,text,false,,8,9,1,1,,12,13,14");
        assertEquals(1, results.size());
        assertEquals("bad", results.get(0).getSampleLabel());
    }

    @Test
    public void testReadBackBadNumberOrMissingColumnFails(@TempDir Path dir) {
        String header = CSVSaveService.printableFieldNamesToString();
        assertThrows(JMeterError.class, () -> readResults(dir, new ResultCollector(), header,
                "1000,notANumber,lbl,200,OK,t,text,true,,8,9,1,1,,12,13,14"));
        assertThrows(JMeterError.class, () -> readResults(dir, new ResultCollector(), header,
                "1000,2,lbl"));
    }
}
