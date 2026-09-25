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

package org.apache.jmeter.curl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.AbstractMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.jmeter.protocol.http.control.Cookie;
import org.apache.jmeter.protocol.http.curl.ArgumentHolder;
import org.apache.jmeter.protocol.http.curl.BasicCurlParser;
import org.apache.jmeter.protocol.http.curl.FileArgumentHolder;
import org.apache.jmeter.protocol.http.curl.StringArgumentHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BasicCurlParserTest {

    private File tempFile;

    @BeforeEach
    public void setUpTempFolder(@TempDir Path tempDir) {
        tempFile = tempDir.resolve("test.txt").toFile();
    }

    @Test
    public void testBug65270SingleEqualsWithDataUrlEncodeOptions() {
        String cmdLine = String.join(" \\\n",
        Arrays.asList("curl --location --request POST 'https://example.invalid/access/token'",
        "--header 'HTTP_X_FORWARDED_FOR: 127.0.0.1'",
        "--header 'Accept-Language: it-IT'",
        "--header 'Content-Type: application/x-www-form-urlencoded'",
        "--data-urlencode '='"));
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://example.invalid/access/token", request.getUrl());
        assertEquals(3, request.getHeaders().size());
        assertEquals("", request.getPostData());
    }

    @Test
    public void testBug65270DuplicateDataUrlEncodeOptions() {
        String cmdLine = String.join(" \\\n",
                Arrays.asList("curl --location --request POST 'http://example.invalid/access/token'",
                        "--header 'HTTP_X_FORWARDED_FOR: 127.0.0'", "--header 'Accept-Language: it-IT'",
                        "--header 'Content-Type: application/x-www-form-urlencoded'",
                        "--data-urlencode 'client_id=someID'", "--data-urlencode 'client_secret=someSecret'",
                        "--data-urlencode 'grant_type=password'", "--data-urlencode 'username=test'",
                        "--data-urlencode 'password=Password1234'"));
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("http://example.invalid/access/token", request.getUrl());
        assertEquals(3, request.getHeaders().size());
        assertEquals(
                "client_id=someID&client_secret=someSecret&grant_type=password&username=test&password=Password1234",
                request.getPostData());
    }

    @Test
    public void testFFParsing() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -H 'User-Agent: Mozilla/5.0 (Macintosh; Intel Mac OS X 10.11; rv:63.0) Gecko/20100101 Firefox/63.0' "
                + "-H 'Accept: text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8' "
                + "-H 'Accept-Language: en-US,en;q=0.5' --compressed -H 'DNT: 1' "
                + "-H 'Connection: keep-alive' -H 'Upgrade-Insecure-Requests: 1'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("http://jmeter.apache.org/", request.getUrl());
        assertEquals(5, request.getHeaders().size());
        assertTrue(request.isCompressed());
        assertEquals("GET", request.getMethod());
        String resParser = "Request [compressed=true, url=http://jmeter.apache.org/, method=GET, headers=["
                + "User-Agent=Mozilla/5.0 (Macintosh; Intel Mac OS X 10.11; rv:63.0) Gecko/20100101 Firefox/63.0"
                + ", Accept=text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                + ", Accept-Language=en-US,en;q=0.5, DNT=1, Upgrade-Insecure-Requests=1]]";
        assertEquals(resParser, request.toString(),
                "The method 'toString' should get all parameters correctly");
    }

    @Test
    public void testChromeParsing() {
        String cmdLine = "curl 'https://jmeter.apache.org/' -H 'Proxy-Connection: keep-alive' "
                + "-H 'Proxy-Authorization: Basic XXXXXXXXX/' -H 'Upgrade-Insecure-Requests: 1' "
                + "-H 'User-Agent: Mozilla/5.0 (Linux; Android 6.0; Nexus 5 Build/MRA58N) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/70.0.3538.102 Mobile Safari/537.36' "
                + "-H 'Accept: text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8' "
                + "-H 'Accept-Encoding: gzip, deflate' -H 'Accept-Language: en-US,en;q=0.9,fr;q=0.8' --compressed";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://jmeter.apache.org/", request.getUrl());
        assertEquals(7, request.getHeaders().size());
        assertTrue(request.isCompressed());
    }

    @Test
    public void testDoubleQuote() {
        String cmdLine = "curl \"http://jmeter.apache.org/\"";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("http://jmeter.apache.org/", request.getUrl());
    }

    @Test
    public void testBackslashAtLineEnding() {
        String cmdLine = "curl \\\n-d 'hey' http://jmeter.apache.org/";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("http://jmeter.apache.org/", request.getUrl());
        assertEquals("hey", request.getPostData());
    }

    @Test
    public void testSetRequestMethodOnData() {
        String cmdLine = "curl -X PUT -d 'hey' http://jmeter.apache.org/";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("http://jmeter.apache.org/", request.getUrl());
        assertEquals("hey", request.getPostData());
        assertEquals("PUT", request.getMethod());
    }

    @Test
    public void testChromeParsingNotCompressed() {
        String cmdLine = "curl 'https://jmeter.apache.org/' -H 'Proxy-Connection: keep-alive' "
                + "-H 'Proxy-Authorization: Basic XXXXXXXXX/' -H 'Upgrade-Insecure-Requests: 1' "
                + "-H 'User-Agent: Mozilla/5.0 (Linux; Android 6.0; Nexus 5 Build/MRA58N) AppleWebKit/537.36 (KHTML, like Gecko)"
                + " Chrome/70.0.3538.102 Mobile Safari/537.36' "
                + "-H 'Accept: text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8' "
                + "-H 'Accept-Encoding: gzip, deflate' " + "-H 'Accept-Language: en-US,en;q=0.9,fr;q=0.8'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://jmeter.apache.org/", request.getUrl());
        assertEquals(7, request.getHeaders().size());
        assertFalse(request.isCompressed());
        assertEquals("GET", request.getMethod());
    }

    @Test
    public void testChromeParsingNoHeaders() {
        String cmdLine = "curl 'https://jmeter.apache.org/'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://jmeter.apache.org/", request.getUrl());
        assertTrue(request.getHeaders().isEmpty());
        assertFalse(request.isCompressed());
        assertEquals("GET", request.getMethod());
    }

    @Test
    public void testNullCommand() {
        String cmdLine = "";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("Request [compressed=false, url=null, method=GET, headers=[]]", request.toString(),
                "The method 'translateCommandline' should return 'null' when command is empty, ");
    }

    @Test
    public void testUnbalancedQuotes() {
        String cmdLine = "curl \"https://jmeter.apache.org/'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        assertThrows(
                IllegalArgumentException.class,
                () -> basicCurlParser.parse(cmdLine),
                "The method 'translateCommandline shouldn't run when the quotes are not balanced,");
    }

    @Test
    public void testPost() {
        String cmdLine = "curl 'https://jmeter.apache.org/test' -X 'POST' "
                + "-H 'User-Agent: Mozilla/5.0 (Macintosh; Intel Mac OS X 10.11; rv:63.0) Gecko/20100101 Firefox/63.0' -H 'Accept: */*' "
                + "-H 'Accept-Language: en-US,en;q=0.5' --compressed -H 'Referer: https://www.example.com/' "
                + "-H 'content-type: application/json;charset=UTF-8' -H 'Origin: https://www.example.com' "
                + "-H 'DNT: 1' -H 'Connection: keep-alive' -H 'TE: Trailers' "
                + "--data '{\"abc\":\"123\",\"no\":\"matter on sunshine\"}'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://jmeter.apache.org/test", request.getUrl());
        assertEquals(8, request.getHeaders().size());
        assertTrue(request.isCompressed());
        assertEquals("POST", request.getMethod());
        assertEquals("{\"abc\":\"123\",\"no\":\"matter on sunshine\"}", request.getPostData(),
                "The method 'getPostData' should return the data correctly");
    }

    @Test
    public void testMethodPut() {
        String cmdLine = "curl -X 'PUT' 'https://jmeter.apache.org/test' "
                + "-H 'User-Agent: Mozilla/5.0 (Macintosh; Intel Mac OS X 10.11; rv:63.0) Gecko/20100101 Firefox/63.0' -H 'Accept: */*' "
                + "-H 'Accept-Language: en-US,en;q=0.5' --compressed -H 'Referer: https://www.example.com/' "
                + "-H 'content-type: application/json;charset=UTF-8' -H 'Origin: https://www.example.com' "
                + "-H 'DNT: 1' -H 'Connection: keep-alive' -H 'TE: Trailers'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("PUT", request.getMethod());
    }

    @Test
    public void testError() {
        String cmdLine = "curl 'https://jmeter.apache.org/' --error -H 'Proxy-Connection: keep-alive' "
                + "-H 'Proxy-Authorization: Basic XXXXXXXXX/' "
                + "-H 'User-Agent: Mozilla/5.0 (Linux; Android 6.0; Nexus 5 Build/MRA58N) AppleWebKit/537.36 (KHTML, like Gecko)"
                + " Chrome/70.0.3538.102 Mobile Safari/537.36' "
                + "-H 'Accept: text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8' "
                + "-H 'Accept-Encoding: gzip, deflate' " + "-H 'Accept-Language: en-US,en;q=0.9,fr;q=0.8'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        assertThrows(
                IllegalArgumentException.class,
                () -> basicCurlParser.parse(cmdLine));
    }

    @Test
    public void testUserAgent() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -H 'User-Agent: Mozilla/5.0 (Macintosh;"
                + " Intel Mac OS X 10.11; rv:63.0) Gecko/20100101 Firefox/63.0' "
                + "-H 'Accept: text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8' "
                + "-H 'Accept-Language: en-US,en;q=0.5' --compressed -H 'DNT: 1' "
                + "-H 'Connection: keep-alive' -H 'Upgrade-Insecure-Requests: 1' -A 'Mozilla/5.0'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals(5, request.getHeaders().size(),
                "With method 'parser', the quantity of Headers should be 5'");
        assertTrue(request.getHeaders().contains(new AbstractMap.SimpleEntry<>("User-Agent", "Mozilla/5.0")),
                "With method 'parser', Headers need to add 'user-agent' with value 'Mozilla/5.0' ");
    }

    @Test
    public void testConnectMax() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -H 'Connection: keep-alive' "
                + "-H 'Upgrade-Insecure-Requests: 1' --connect-timeout '2'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("2000.0", String.valueOf(request.getConnectTimeout()),
                "With method 'parser' request should contain 'connect-timeout=2'");
    }

    @Test
    public void testAuthorization() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -u 'arun:12345'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("arun", request.getAuthorization().getUser());
        assertEquals("12345", request.getAuthorization().getPass());
    }

    @Test
    public void testAuthorizationMechanismIsDigest() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -u 'arun:12345' --digest";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("DIGEST", request.getAuthorization().getMechanism().toString());
    }

    @Test
    public void testAuthMechanismIsBasic() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -u 'arun:12345' --basic";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("BASIC", request.getAuthorization().getMechanism().toString());
    }

    @Test
    public void testDefaultAuthMechanism() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -u 'arun:12345'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("BASIC", request.getAuthorization().getMechanism().toString());
    }

    @Test
    public void testCacert() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --cacert 'test.pem' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("cacert", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning' ");
    }

    @Test
    public void testCapath() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --capath 'test.pem' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("capath", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning'");
    }

    @Test
    public void testCert() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -E 'test.pem' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("cert", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning' ");
    }

    @Test
    public void testCiphers() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --ciphers 'test.pem' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("ciphers", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning' ");
    }

    @Test
    public void testCertStatus() {
        String cmdLine = "curl 'http://jmeter.apache.org/'  --cert-status ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("cert-status", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning' ");
    }

    @Test
    public void testCertType() {
        String cmdLine = "curl 'http://jmeter.apache.org/'  --cert-type 'test'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("cert-type", request.getCaCert(),
                "With method 'parser',the cacert need to show a warning' ");
    }

    @Test
    public void testData() {
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data 'name=test' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=test", request.getPostData());
    }

    @Test
    public void testDuplicatedKeyInData() {
        String cmdLine = "curl 'https://example.invalid' "
                + "-H 'cache-control: no-cache' --data 'name=one' --data 'name=two' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=one&name=two", request.getPostData());
    }

    @Test
    public void testDataReadFromFile() throws IOException {
        Files.writeString(tempFile.toPath(), "name=test" + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        String pathname = tempFile.getAbsolutePath();
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data '@" + pathname + "' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=test", request.getPostData(),
                "With method 'parser',the parameters need to reserve '\n' and '\r' ");
    }

    @Test
    public void testDataReadFromNonexistentFile() {
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data '@test.txt' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        assertThrows(
                IllegalArgumentException.class,
                () -> basicCurlParser.parse(cmdLine),
                "The method 'translateCommandline shouldn't run when the path of file is incorrect");
    }

    @Test
    public void testDataUrlEncodeOneParameterWithoutName() {
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data-urlencode 'é' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("%C3%A9", request.getPostData(),
                "With method 'parser',the parameters need to be encoded' ");
    }

    @Test
    public void testDataUrlEncodeOneParameterWithName() {
        String cmdLine = "curl -s 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data-urlencode 'value=é' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("value=%C3%A9", request.getPostData(),
                "With method 'parser',the parameters need to be encoded' ");
    }

    @Test
    public void testDataUrlEncodeMoreThanOneParameters() {
        String cmdLine = "curl -v 'https://postman-echo.com/post' -H 'Content-Type: application/x-www-form-urlencoded'"
                + " -H 'cache-control: no-cache' --data-urlencode 'foo1=!!!&foo2=???'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("foo1=%21%21%21%26foo2%3D%3F%3F%3F", request.getPostData(),
                "With method 'parser',the parameters need to be encoded' ");
    }

    @Test
    public void testDataUrlEncodeFromFile() throws IOException {
        Files.writeString(tempFile.toPath(), "test", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        String pathname = tempFile.getAbsolutePath();
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data-urlencode 'name@" + pathname + "' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=test", request.getPostData(),
                "With method 'parser',the parameters in the file need to be encoded' ");
    }

    @Test
    public void testDataUrlEncodeWith2AtSymbol() throws IOException {
        Files.writeString(tempFile.toPath(), "test@", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        String pathname = tempFile.getAbsolutePath();
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data-urlencode 'name@" + pathname + "' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=test%40", request.getPostData(),
                "With method 'parser',the parameters in the file need to be encoded'");
    }

    @Test
    public void testDataBinaryReadFromFile() throws IOException {
        Files.writeString(tempFile.toPath(), "name=test" + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        String pathname = tempFile.getAbsolutePath();
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --data-binary '@" + pathname + "' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("name=test" + System.lineSeparator(), request.getPostData(),
                "With method 'parser',the parameters need to reserve '\n' and '\r'");
    }

    @Test
    public void testForm() {
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' -F 'test=name' -F 'test1=name1' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("test1", StringArgumentHolder.of("name1"))),
                "With method 'parser', we should post form data");
    }

    @Test
    public void testFormWithEmptyValue() {
        String cmdLine = "curl 'https://example.invalid' -F 'test=\"\"' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("test", StringArgumentHolder.of(""))),
                "With method 'parser', we should post form data: " + request.getFormData());
    }

    @Test
    public void testFormWithEmptyHeader() {
        String cmdLine = "curl 'https://example.invalid' -H 'X-Something;' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String, String>> res = request.getHeaders();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("X-Something", "")),
                "With method 'parser', we should post form data: " + request.getFormData());
    }

    @Test
    public void testFormWithQuotedValue() {
        String cmdLine = "curl 'https://www.exaple.invalid/' "
                + "--form 'test=\"something quoted\"'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("test", StringArgumentHolder.of("something quoted"))),
                "With method 'form', we should post form data");
    }

    @Test
    public void testFormWithQuotedValueWithQuotes() {
        String cmdLine = "curl 'https://www.exaple.invalid/' "
                + "--form 'test=\"something \\\"quoted\\\"\"'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("test", StringArgumentHolder.of("something \"quoted\""))),
                "With method 'form', we should post form data");
    }

    @Test
    public void testFormWithQuotedFilename() {
        // The quotes will be removed later by the consumer, which is ParseCurlCommandAction
        String cmdLine = "curl 'https://www.exaple.invalid/' "
                + "--form 'image=@\"/some/file.jpg\"'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("image", FileArgumentHolder.of("/some/file.jpg"))),
                "With method 'form', we should post form data: " + request.getFormData());
    }

    @Test
    public void testFormWithQuotedNotFilename() {
        // The quotes will be removed later by the consumer, which is ParseCurlCommandAction
        String cmdLine = "curl 'https://www.exaple.invalid/' "
                + "--form 'image=\"@/some/file.jpg\"'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,ArgumentHolder>> res = request.getFormData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("image", StringArgumentHolder.of("@/some/file.jpg"))),
                "With method 'form', we should post form data");
    }

    @Test
    public void testFormString() {
        String cmdLine = "curl 'https://www.w3schools.com/html/tryit.asp?filename=tryhtml_form_submit/action_page.php' "
                + "-H 'cache-control: no-cache' --form-string 'image=@C:\\Test\\test.jpg' ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Map.Entry<String,String>> res = request.getFormStringData();
        assertTrue(res.contains(new AbstractMap.SimpleEntry<>("image", "@C:\\Test\\test.jpg")),
                "With method 'parser', we should post form data: " + request.getFormStringData());
    }

    @Test
    public void testGet() {
        String cmdLine = "curl -X POST  \"https://api.imgur.com/3/upload\" "
                + " -H 'Authorization: Client-ID fb52f2bfa714a36' --data   " + "'name=aaa%&lname=bbb' -G";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("https://api.imgur.com/3/upload?name=aaa%&lname=bbb", request.getUrl(),
                "With method 'parser', it should put the post data in the url");
        assertEquals("GET", request.getMethod(),
                "With method 'parser',the method should be 'GET'");
    }

    @Test
    public void testDnsServer() {
        String cmdLine = "curl -X POST  \"https://api.imgur.com/3/upload\" "
                + " -H 'Authorization: Client-ID fb52f2bfa714a36' --dns-servers '0.0.0.0,1.1.1.1'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertTrue(request.getDnsServers().contains("0.0.0.0"),
                "With method 'parser', the Dns Server 0.0.0.0 should exist");
    }

    @Test
    public void testNotKeepAlive() {
        String cmdLine = "curl -X POST  \"https://api.imgur.com/3/upload\" "
                + " -H 'Authorization: Client-ID fb52f2bfa714a36' --dns-servers '0.0.0.0,1.1.1.1' --no-keepalive ";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertFalse(request.isKeepAlive(), "With method 'parser', keepalive should be disabled");
    }

    @Test
    public void testProxy() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -x 'https://aa:bb@example.com:8042'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("example.com", request.getProxyServer().get("servername"),
                "With method 'parser',the host of proxy should be 'examole.com'");
        assertEquals("8042", request.getProxyServer().get("port"),
                "With method 'parser',the port of proxy should be 8042");
        assertEquals("https", request.getProxyServer().get("scheme"),
                "With method 'parser',the scheme of proxy should be https");
        assertEquals("aa", request.getProxyServer().get("username"),
                "With method 'parser',the username of proxy should be aa");
        assertEquals("bb", request.getProxyServer().get("password"),
                "With method 'parser',the password of proxy should be aa");
    }

    @Test
    public void testProxyDefaultPort() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -x 'https://example.com'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("1080", request.getProxyServer().get("port"),
                "With method 'parser',the default port of proxy should be 1080");
    }

    @Test
    public void testProxyUser() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --proxy '201.36.208.19:3128' -U 'aa:bb'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("aa", request.getProxyServer().get("username"));
        assertEquals("bb", request.getProxyServer().get("password"));
    }

    @Test
    public void testProxyUriIncorrectFormat() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -x 'https://xxxx.xxx?xxx=xxx|xxxx|'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        assertThrows(
                IllegalArgumentException.class,
                () -> basicCurlParser.parse(cmdLine),
                "The method 'translateCommandline shouldn't run when the uri of proxy is not in the correct format");
    }

    @Test
    public void testMaxTime() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -m '2'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("2000.0", String.valueOf(request.getMaxTime()));
    }

    @Test
    public void testReferer() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --referer 'www.baidu.com'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertTrue(request.getHeaders().contains(new AbstractMap.SimpleEntry<>("Referer", "www.baidu.com")));
    }

    @Test
    public void testStringtoCookie() {
        String cookieStr = "name=Tom;password=123456";
        String url = "api.imgur.com/3/upload";
        assertThrows(
                IllegalArgumentException.class,
                () -> BasicCurlParser.stringToCookie(cookieStr, url));
    }

    @Test
    public void testCookie() {
        String cmdLine = "curl -X POST  \"https://api.imgur.com/3/upload\" -b 'name=Tom;password=123456'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        Cookie c1 = new Cookie();
        c1.setDomain("api.imgur.com");
        c1.setName("name");
        c1.setValue("Tom");
        c1.setPath("/3/upload");
        Cookie c2 = new Cookie();
        c2.setDomain("api.imgur.com");
        c2.setName("password");
        c2.setValue("123456");
        c2.setPath("/3/upload");
        assertTrue(request.getCookies("https://api.imgur.com/3/upload").contains(c1),
                "With method 'parser', the cookie should be set in CookieManager");
        assertTrue(request.getCookies("https://api.imgur.com/3/upload").contains(c2),
                "With method 'parser', the cookie should be set in CookieManager");
        assertEquals(2, request.getCookies("https://api.imgur.com/3/upload").size(),
                "With method 'parser', the cookie should be set in CookieManager");
    }

    @Test
    public void testCookieFromFile() throws IOException {
        String pathname = tempFile.getAbsolutePath();
        String cmdLine = "curl -X POST  \"https://api.imgur.com/3/upload\" -b '" + pathname + "'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals(pathname, request.getFilepathCookie(),
                "With method 'parser', the file of cookie should be uploaded in CookieManager");
    }

    @Test
    public void testCookieInHeader() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -H 'cookie: PHPSESSID=testphpsessid;a=b' --compressed";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<Cookie> cookies = request.getCookieInHeaders("http://jmeter.apache.org/");
        Cookie c1 = new Cookie();
        c1.setDomain("jmeter.apache.org");
        c1.setName("a");
        c1.setValue("b");
        c1.setPath("/");
        assertEquals(c1, cookies.get(0), "Just static cookie in header can be added in CookieManager");
        assertEquals(1, cookies.size(), "Just static cookie in header can be added in CookieManager");
    }

    @Test
    public void testIgnoreOptions() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --include --keepalive-time '20'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        List<String> listOptions = request.getOptionsIgnored();
        assertTrue(listOptions.contains("include"), "The list of ignored options should contain 'include'");
        assertTrue(listOptions.contains("keepalive-time"), "The list of ignored options should contain 'keepalive-time'");
    }

    @Test
    public void testHead() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --head";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("HEAD", request.getMethod());
    }

    @Test
    public void testInterface() {
        String cmdLine = "curl 'http://jmeter.apache.org/'   --interface 'etho'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("etho", request.getInterfaceName());
    }

    @Test
    public void testResolver() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --resolve 'moonagic.com:443:127.0.0.2'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("moonagic.com:443:127.0.0.2", request.getDnsResolver());
    }

    @Test
    public void testLimitRate() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --limit-rate '1g'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals(1024000000, request.getLimitRate());
        cmdLine = "curl 'http://jmeter.apache.org/' --limit-rate '171k'";
        request = basicCurlParser.parse(cmdLine);
        assertEquals(175104, request.getLimitRate());
        cmdLine = "curl 'http://jmeter.apache.org/' --limit-rate '54M'";
        request = basicCurlParser.parse(cmdLine);
        assertEquals(55296000, request.getLimitRate());
    }

    @Test
    public void testNoproxy() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --noproxy 'localhost'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertEquals("localhost", request.getNoproxy());
    }

    @Test
    public void testConfigureInProperties() {
        String cmdLine = "curl 'http://jmeter.apache.org/' --max-redirs 'b'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertTrue(request.getOptionsInProperties().contains("--max-redirs is in 'httpsampler.max_redirects(1062 line)'"),
                "Option max-redirs should show warning");
    }

    @Test
    public void testNoSupport() {
        String cmdLine = "curl 'http://jmeter.apache.org/' -x 'https://aa:bb@example.com:8042' --proxy-ntlm";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(cmdLine);
        assertTrue(request.getOptionsNoSupport().contains("proxy-ntlm"),
                "Option proxy-ntlm should show warning");
    }

    @Test
    public void testVariableInHost() {
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse("curl --location 'http://${domain_envVar}'");
        assertEquals("http://${domain_envVar}", request.getUrl());
    }

    @Test
    public void testCookieWithVariableInHost() {
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse("curl 'https://${host}/3/upload' -b 'name=Tom'");
        List<Cookie> cookies = request.getCookies(request.getUrl());
        assertEquals(1, cookies.size());
        assertEquals("${host}", cookies.get(0).getDomain());
        assertEquals("/3/upload", cookies.get(0).getPath());
    }

    @Test
    public void testSplitUrlWithVariableInHost() throws MalformedURLException {
        assertEquals(new BasicCurlParser.UrlParts("https", "${host}.example.com", 8443, "/a/${b}", "c=${d}"),
                BasicCurlParser.splitUrl("https://user:pass@${host}.example.com:8443/a/${b}?c=${d}#e"));
        assertEquals(new BasicCurlParser.UrlParts("http", "${__P(host,localhost)}", -1, "", null),
                BasicCurlParser.splitUrl("HTTP://${__P(host,localhost)}"));
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("http://${host}:${port}/"));
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("${host}/path"));
    }

    @Test
    public void testSplitUrlWithDelimiterInVariableInHost() throws MalformedURLException {
        assertEquals(new BasicCurlParser.UrlParts("http", "${__groovy(a:b)}", -1, "/path", null),
                BasicCurlParser.splitUrl("http://${__groovy(a:b)}/path"));
        assertEquals(new BasicCurlParser.UrlParts("https", "${__P(host,a/b)}.example.com", 8443, "/c", "d=e"),
                BasicCurlParser.splitUrl("https://${__P(host,a/b)}.example.com:8443/c?d=e"));
        assertEquals(new BasicCurlParser.UrlParts("http", "${__V(host${n}:x)}", -1, "", null),
                BasicCurlParser.splitUrl("http://${__V(host${n}:x)}"));
        assertEquals(new BasicCurlParser.UrlParts("http", "${host}", 80, "/a:b", null),
                BasicCurlParser.splitUrl("http://${host}:80/a:b"));
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("http://${__groovy(a:b)}:${port}/"));
    }

    @Test
    public void testSplitUrlWithPortOutOfRange() throws MalformedURLException {
        assertEquals(65535, BasicCurlParser.splitUrl("http://example.com:65535/").port());
        assertEquals(65535, BasicCurlParser.splitUrl("http://${host}:65535/").port());
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("http://example.com:65536/"));
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("http://${host}:65536/"));
        assertThrows(MalformedURLException.class, () -> BasicCurlParser.splitUrl("http://${host}:123456/"));
    }

    @Test
    public void testDelimiterInVariableInHost() {
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse("curl 'http://${__groovy(a:b)}/path' -b 'name=Tom'");
        assertEquals("http://${__groovy(a:b)}/path", request.getUrl());
        List<Cookie> cookies = request.getCookies(request.getUrl());
        assertEquals("${__groovy(a:b)}", cookies.get(0).getDomain());
        assertEquals("/path", cookies.get(0).getPath());
    }

    @Test
    public void testIsValidCookie() {
        assertTrue(BasicCurlParser.isValidCookie("a=b;c=d"), "The string should be cookies");
        assertFalse(BasicCurlParser.isValidCookie("test.txt"), "A filename is not a valid cookie");
    }

    /**
     * A single quote inside a value can be written using the POSIX idiom
     * {@code 'tes'\''t'}: close the single-quoted region, escape the single
     * quote with a backslash outside quotes, then reopen single-quoting.
     */
    @Test
    public void testEscapedSingleQuoteInData() {
        // Shell representation: --data 'tes'\''t'
        // In Java string: 'tes'\'t'  (close quote, backslash+quote outside, reopen quote)
        String curl = " curl -X POST \"localhost.com\" --data 'tes'\\''t'";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(curl);
        assertEquals("tes't", request.getPostData(),
                "POSIX single-quote idiom 'tes'\\''t' should produce tes't");
    }

    /**
     * Escaped double-quote inside a double-quoted --data value must not cause
     * "unbalanced quotes" and must be included literally in the post data.
     * Reproduces https://github.com/apache/jmeter/issues/6374
     */
    @Test
    public void testEscapedDoubleQuoteInData() {
        // Shell representation: --data "tes\"t"
        String curl = " curl -X POST \"localhost.com\" --data \"tes\\\"t\"";
        BasicCurlParser basicCurlParser = new BasicCurlParser();
        BasicCurlParser.Request request = basicCurlParser.parse(curl);
        assertEquals("tes\"t", request.getPostData(),
                "Escaped double-quote inside double-quoted data should be preserved");
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> translateCommandlineCases() {
        return java.util.stream.Stream.of(
            // Plain unquoted tokens split on spaces
            // bash: printf "%s\n" curl -X POST http://example.com
            //   → curl / -X / POST / http://example.com
            org.junit.jupiter.params.provider.Arguments.of(
                "plain unquoted tokens",
                "curl -X POST http://example.com",
                new String[]{"curl", "-X", "POST", "http://example.com"}),

            // Single-quoted token: quotes stripped, content verbatim
            // bash: printf "%s\n" curl 'hello world'  → curl / hello world
            org.junit.jupiter.params.provider.Arguments.of(
                "single-quoted token with space",
                "curl 'hello world'",
                new String[]{"curl", "hello world"}),

            // Double-quoted token: quotes stripped, content verbatim
            // bash: printf "%s\n" curl "hello world"  → curl / hello world
            org.junit.jupiter.params.provider.Arguments.of(
                "double-quoted token with space",
                "curl \"hello world\"",
                new String[]{"curl", "hello world"}),

            // POSIX idiom for single quote inside single-quoted string: 'tes'\''t'
            // bash: printf "%s\n" 'tes'\''t'  → tes't
            org.junit.jupiter.params.provider.Arguments.of(
                "single quote via POSIX idiom 'tes'\\''t'",
                "'tes'\\''t'",
                new String[]{"tes't"}),

            // Escaped double-quote inside double-quoted string
            // bash: printf "%s\n" "tes\"t"  → tes"t
            org.junit.jupiter.params.provider.Arguments.of(
                "escaped double-quote inside double quotes",
                "\"tes\\\"t\"",
                new String[]{"tes\"t"}),

            // Multiple POSIX single-quote idioms in one token
            // bash: printf "%s\n" 'it'\''s a test'\''s value'  → it's a test's value
            org.junit.jupiter.params.provider.Arguments.of(
                "multiple single quotes via POSIX idiom",
                "'it'\\''s a test'\\''s value'",
                new String[]{"it's a test's value"}),

            // Backslash + LF line continuation outside quotes
            // bash: printf "%s\n" curl \<LF>-d 'hey'  → curl / -d / hey
            org.junit.jupiter.params.provider.Arguments.of(
                "backslash-LF line continuation",
                "curl \\\n-d 'hey'",
                new String[]{"curl", "-d", "hey"}),

            // Backslash + CRLF outside quotes: only \<LF> is a line continuation.
            // \<CR> escapes the CR (appending it to the current token); the following
            // <LF> is not a token separator in this tokenizer, so it is also appended.
            // Result: the second token is "\r\n-d" (CR + LF + "-d" run together).
            org.junit.jupiter.params.provider.Arguments.of(
                "backslash-CRLF: only LF continuation is supported; CR and LF are appended",
                "curl \\\r\n-d 'hey'",
                new String[]{"curl", "\r\n-d", "hey"}),

            // Backslash inside single quotes is literal; 'C:\dir\' is a complete
            // single-quoted string containing C:\dir\
            // bash: set -- curl -d 'C:\dir\'; echo $#  → 3 tokens: curl / -d / C:\dir\
            org.junit.jupiter.params.provider.Arguments.of(
                "backslash before closing single quote is literal inside single quotes",
                "curl -d 'C:\\dir\\'",
                new String[]{"curl", "-d", "C:\\dir\\"}),

            // Inside double quotes, \\ → single backslash; closing " is unescaped
            // bash: printf "%s\n" curl -d "C:\\dir\\" http://x  → curl / -d / C:\dir\ / http://x
            org.junit.jupiter.params.provider.Arguments.of(
                "escaped backslashes inside double quotes",
                "curl -d \"C:\\\\dir\\\\\" http://x",
                new String[]{"curl", "-d", "C:\\dir\\", "http://x"}),

            // Inside double quotes, \\ → single backslash
            // bash: printf "%s\n" "a\\b"  → a\b
            org.junit.jupiter.params.provider.Arguments.of(
                "double-quoted escaped backslash yields single backslash",
                "\"a\\\\b\"",
                new String[]{"a\\b"})
        );
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.MethodSource("translateCommandlineCases")
    public void testTranslateCommandline(String name, String input, String[] expected) {
        String[] result = BasicCurlParser.translateCommandline(input);
        assertEquals(expected.length, result.length, "token count for: " + input);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], result[i], "token[" + i + "] for: " + input);
        }
    }

    /** Empty input returns an empty array. */
    @Test
    public void testTranslateCommandlineEmptyInput() {
        assertEquals(0, BasicCurlParser.translateCommandline("").length);
    }

    /** Unbalanced double quotes throw IllegalArgumentException. */
    @Test
    public void testTranslateCommandlineUnbalancedDoubleQuotesThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> BasicCurlParser.translateCommandline("curl \"unclosed"),
                "Unbalanced double quotes must throw");
    }

    /** Unbalanced single quotes throw IllegalArgumentException. */
    @Test
    public void testTranslateCommandlineUnbalancedSingleQuotesThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> BasicCurlParser.translateCommandline("curl 'unclosed"),
                "Unbalanced single quotes must throw");
    }

}
