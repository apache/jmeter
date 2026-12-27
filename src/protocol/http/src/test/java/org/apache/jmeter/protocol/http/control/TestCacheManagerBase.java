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

package org.apache.jmeter.protocol.http.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.net.URL;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.apache.jmeter.protocol.http.control.CacheManager.CacheEntry;
import org.apache.jmeter.protocol.http.sampler.HTTPSampleResult;
import org.apache.jmeter.protocol.http.util.HTTPConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import com.github.benmanes.caffeine.cache.Cache;

@Execution(ExecutionMode.CONCURRENT)
public abstract class TestCacheManagerBase {
    protected static final String LOCAL_HOST = "http://localhost/";
    protected static final String EXPECTED_ETAG = "0xCAFEBABEDEADBEEF";
    protected static final ZoneId GMT = ZoneId.of("GMT");
    private static final DateTimeFormatter HTTP_DATE_FORMAT = DateTimeFormatter
            .ofPattern("EEE, dd MMM yyyy HH:mm:ss z")
            .withLocale(Locale.US)
            .withZone(GMT);

    protected static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceMillis(long millis) {
            current = current.plusMillis(millis);
        }

        @Override
        public ZoneId getZone() {
            return GMT;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    protected MutableClock clock;
    protected CacheManager cacheManager;
    protected String currentTimeInGMT;
    protected String vary = null;
    protected URL url;
    protected HTTPSampleResult sampleResultOK;

    protected String makeDate(Instant d) {
        return HTTP_DATE_FORMAT.format(d);
    }

    public void setUp() throws Exception {
        this.clock = new MutableClock(Instant.parse("2025-01-01T00:00:00Z"));
        this.cacheManager = new CacheManager(this.clock);
        this.currentTimeInGMT = makeDate(this.clock.instant());
        this.url = new URL(LOCAL_HOST);

        this.sampleResultOK = getSampleResultWithSpecifiedResponseCode("200");
    }

    public void tearDown() throws Exception {
        this.url = null;
        this.cacheManager = null;
        this.clock = null;
        this.currentTimeInGMT = null;
        this.sampleResultOK = null;
    }

    protected abstract void setExpires(String expires);

    protected abstract void setCacheControl(String cacheControl);

    protected abstract void cacheResult(HTTPSampleResult result) throws Exception;

    protected abstract void cacheResult(HTTPSampleResult sampleResultOK, boolean hasCachingHeaders) throws Exception;

    protected abstract void setLastModified(String lastModified);

    protected abstract void checkRequestHeader(String requestHeader, String expectedValue);

    protected abstract void addRequestHeader(String requestHeader, String value);

    protected abstract void setRequestHeaders();

    @Test
    public void testExpiresBug59962() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start + 2000)));
        cacheResultWithGivenCode("304");
        assertValidEntry();
        this.clock.advanceMillis(1999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testExpires() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start + 2000)));
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(1999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testNoExpires() throws Exception {
        this.cacheManager.setUseExpires(false);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        setExpires(makeDate(Instant.ofEpochMilli(this.clock.millis() + 2000)));
        cacheResult(sampleResultOK);
        assertInvalidEntry();
    }

    @Test
    public void testCacheControl() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start)));
        setCacheControl("public, max-age=1");
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testCacheVarySomething() throws Exception {
        String varyHeader = "Something";
        testCacheVary(varyHeader, new Header[] { new Header(varyHeader, "value") },
                new Header[] {
                        new Header(varyHeader, "something completely different") });
    }

    @Test
    public void testCacheVaryAcceptEncoding() throws Exception {
        String varyHeader = "Accept-Encoding";
        testCacheVary(varyHeader,
                new Header[] { new Header(varyHeader, "value") }, new Header[] {
                        new Header(varyHeader, "something completely different") });
    }

    @Test
    public void testCacheMultiValueVaryHeaders() throws Exception {
        String varyHeader = "Accept-Encoding";
        testCacheVary(varyHeader,
                new Header[] { new Header(varyHeader, "value"),
                        new Header(varyHeader, "another value") },
                new Header[] { new Header(varyHeader,
                        "something completely different") });
    }

    @Test
    public void testCacheMultipleVaryHeaders() throws Exception {
        String varyHeaderOne = "Accept-Encoding";
        String varyHeaderTwo = "Something";
        testCacheVary(varyHeaderOne + "," + varyHeaderTwo,
                new Header[] { new Header(varyHeaderOne, "first value"),
                        new Header(varyHeaderTwo, "another value") },
                new Header[] { new Header(varyHeaderOne,
                        "first") });
    }

    @Test
    public void testCacheMultipleMultiVaryHeaders() throws Exception {
        String varyHeaderOne = "Accept-Encoding";
        String varyHeaderTwo = "Something";
        testCacheVary(varyHeaderOne + "," + varyHeaderTwo,
                new Header[] { new Header(varyHeaderOne, "first value"),
                        new Header(varyHeaderOne, "second value"),
                        new Header(varyHeaderTwo, "another value") },
                new Header[] { new Header(varyHeaderOne, "first value"),
                        new Header(varyHeaderOne, "another value") });
    }

    private static String asString(Header[] headers) {
        StringBuilder result = new StringBuilder();
        for (Header header: headers) {
            result.append(header.getName()).append(": ").append(header.getValue()).append("\n");
        }
        return result.toString();
    }

    @SuppressWarnings("deprecation")
    private void testCacheVary(String vary, Header[] origHeaders, Header[] differentHeaders) throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNull(getThreadCacheEntry(LOCAL_HOST), "Should not find entry");
        assertFalse(this.cacheManager.inCache(url, origHeaders), "Should not find valid entry");
        setExpires(makeDate(Instant.ofEpochMilli(this.clock.millis())));
        setCacheControl("public, max-age=5");
        sampleResultOK.setRequestHeaders(asString(origHeaders));
        this.vary = vary;
        cacheResult(sampleResultOK);
        assertNotNull(getThreadCacheEntry(LOCAL_HOST).getVaryHeader(), "Should find entry with vary header");
        assertFalse(this.cacheManager.inCache(url), "Should not find valid entry without headers");
        assertTrue(this.cacheManager.inCache(url, origHeaders), "Should find valid entry with headers");
        assertFalse(this.cacheManager.inCache(url, differentHeaders), "Should not find valid entry with different header");
        this.vary = null;
    }

    @Test
    public void testCacheHEAD() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        setExpires(makeDate(Instant.ofEpochMilli(this.clock.millis())));
        setCacheControl("public, max-age=5");
        HTTPSampleResult sampleResultHEAD = getSampleResultWithSpecifiedResponseCode("200");
        sampleResultHEAD.setHTTPMethod("HEAD");
        cacheResult(sampleResultHEAD);
        assertNoSuchEntry();
    }

    @Test
    public void testPrivateCache() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start)));
        setCacheControl("private, max-age=1");
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testNoCacheControlNoMaxAgeNoExpire() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        // No Cache-Control
        // Expires is not set, however RFC recommends to use
        // response_is_fresh = (freshness_lifetime > current_age)
        // We set "currentAge == X seconds", thus response will considered to
        // be fresh for the next 10% of X seconds == 0.1*X seconds
        long start = this.clock.millis();
        long age = 30 * 1000; // 30 seconds
        setLastModified(makeDate(Instant.ofEpochMilli(start - age)));
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(age / 10 - 1);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testPrivateCacheNoMaxAgeNoExpire() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        setCacheControl("private");
        // Expires is not set, however RFC recommends to use
        // response_is_fresh = (freshness_lifetime > current_age)
        // We set "currentAge == X seconds", thus response will considered to
        // be fresh for the next 10% of X seconds == 0.1*X seconds
        long start = this.clock.millis();
        long age = 30 * 1000; // 30 seconds
        setLastModified(makeDate(Instant.ofEpochMilli(start - age)));
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(age / 10 - 1);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testPrivateCacheExpireNoMaxAge() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start + 2000)));
        setCacheControl("private");
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(1999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testNoCache() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        setCacheControl("no-cache");
        cacheResult(sampleResultOK);
        assertInvalidEntry();
    }

    @Test
    public void testNoStore() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        setCacheControl("no-store");
        cacheResult(sampleResultOK);
        assertNoSuchEntry();
    }

    @Test
    public void testNoCachingHeadersBug64915() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        cacheResult(sampleResultOK, false);
        assertNoSuchEntry();
    }


    @Test
    public void testCacheHttpClientBug51932() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        assertNoSuchEntry();
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start)));
        setCacheControl("public, max-age=1, no-transform");
        cacheResult(sampleResultOK);
        assertValidEntry();
        this.clock.advanceMillis(999);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    public void testMissingLastModifiedAndDateFallsBackToOneYear() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        setExpires(null);
        setCacheControl("public");
        setLastModified(null);
        cacheResult(sampleResultOK);
        assertValidEntry();
        long oneYearMs = 365L * 24 * 60 * 60 * 1000;
        this.clock.advanceMillis(oneYearMs - 1);
        assertValidEntry();
        this.clock.advanceMillis(1);
        assertInvalidEntry();
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testDeserializedCacheManagerUsesSystemClock() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(out)) {
            oos.writeObject(this.cacheManager);
        }
        CacheManager deserialized;
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            deserialized = (CacheManager) ois.readObject();
        }
        deserialized.clear();
        deserialized.setUseExpires(true);
        deserialized.testIterationStart(null);
        setExpires(makeDate(Instant.now().plusSeconds(60)));
        this.cacheManager = deserialized;
        cacheResult(sampleResultOK);
        assertTrue(deserialized.inCache(url), "deserialized CacheManager should fall back to system clock");
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testCacheManagerProxySharesCacheAndClock() throws Exception {
        this.cacheManager.setUseExpires(true);
        this.cacheManager.testIterationStart(null);
        long start = this.clock.millis();
        setExpires(makeDate(Instant.ofEpochMilli(start + 1000)));
        cacheResult(sampleResultOK);

        CacheManager proxy = this.cacheManager.createCacheManagerProxy();
        assertNotNull(proxy, "proxy CacheManager");
        assertTrue(proxy.inCache(url), "proxy should see cached entry before expiry");
        this.clock.advanceMillis(1000);
        assertFalse(proxy.inCache(url), "proxy should share the parent clock for expiry checks");
    }

    @SuppressWarnings("deprecation")
    private void assertInvalidEntry() throws Exception {
        CacheEntry cachedEntry = getThreadCacheEntry(LOCAL_HOST);
        assertNotNull(cachedEntry, "Should find entry");
        assertFalse(this.cacheManager.inCache(url),
                () -> "Should not find valid entry. Found: " + cachedEntry + " at " + this.clock.millis());
    }

    @SuppressWarnings("deprecation")
    private void assertValidEntry() throws Exception {
        assertNotNull(getThreadCacheEntry(LOCAL_HOST), "Should find entry");
        assertTrue(this.cacheManager.inCache(url), "Should find valid entry");
    }

    @SuppressWarnings("deprecation")
    private void assertNoSuchEntry() throws Exception {
        assertNull(getThreadCacheEntry(LOCAL_HOST), "Should not find entry");
        assertFalse(this.cacheManager.inCache(url), "Should not find valid entry");
    }

    @Test
    public void testGetClearEachIteration() throws Exception {
        assertFalse(this.cacheManager.getClearEachIteration(), "Should default not to clear after each iteration.");
        this.cacheManager.setClearEachIteration(true);
        assertTrue(this.cacheManager.getClearEachIteration(), "Should be settable to clear after each iteration.");
        this.cacheManager.setClearEachIteration(false);
        assertFalse(this.cacheManager.getClearEachIteration(), "Should be settable not to clear after each iteration.");
    }

    private void cacheResultWithGivenCode(String responseCode) throws Exception {
        HTTPSampleResult sampleResult = getSampleResultWithSpecifiedResponseCode(responseCode);
        cacheResult(sampleResult);
    }

    @Test
    public void testSaveDetailsWithEmptySampleResultGivesNoCacheEntry() throws Exception {
        cacheResultWithGivenCode("");
        assertTrue(getThreadCache().asMap().isEmpty(), "Saving details with empty SampleResult should not make cache entry.");
    }

    @Test
    public void testSaveDetailsHttpMethodWithSampleResultWithResponseCode200GivesCacheEntry() throws Exception {
        cacheResultWithGivenCode("200");
        CacheManager.CacheEntry cacheEntry = getThreadCacheEntry(LOCAL_HOST);
        assertNotNull(cacheEntry, "Saving SampleResult with HttpMethod & 200 response should make cache entry.");
        assertEquals(EXPECTED_ETAG, cacheEntry.getEtag());
        assertEquals(this.currentTimeInGMT, cacheEntry.getLastModified());
    }

    @Test
    public void testSaveDetailsHttpMethodWithSampleResultWithResponseCode404GivesNoCacheEntry() throws Exception {
        cacheResultWithGivenCode("404");
        assertNull(getThreadCacheEntry(LOCAL_HOST), "Saving SampleResult with HttpMethod & 404 response should not make cache entry.");
    }

    @Test
    public void testSetHeadersHttpMethodWithSampleResultWithResponseCode200GivesCacheEntry() throws Exception {
        addRequestHeader(HTTPConstants.IF_MODIFIED_SINCE, this.currentTimeInGMT);
        addRequestHeader(HTTPConstants.ETAG, EXPECTED_ETAG);
        cacheResultWithGivenCode("200");
        setRequestHeaders();
        checkRequestHeader(HTTPConstants.IF_NONE_MATCH, EXPECTED_ETAG);
        checkRequestHeader(HTTPConstants.IF_MODIFIED_SINCE, this.currentTimeInGMT);
    }

    @Test
    public void testSetHeadersHttpMethodWithSampleResultWithResponseCode404GivesNoCacheEntry() throws Exception {
        cacheResultWithGivenCode("404");
        setRequestHeaders();
        assertNull(getThreadCacheEntry(LOCAL_HOST), "Saving SampleResult with HttpMethod & 404 response should not make cache entry.");
    }

    @Test
    public void testClearCache() throws Exception {
        assertTrue(getThreadCache().asMap().isEmpty(), "ThreadCache should be empty initially.");
        cacheResultWithGivenCode("200");
        assertFalse(
                getThreadCache().asMap().isEmpty(),
                "ThreadCache should be populated after saving details for HttpMethod with SampleResult with response code 200.");
        this.cacheManager.clear();
        assertTrue(getThreadCache().asMap().isEmpty(), "ThreadCache should be emptied by call to clear.");
    }

    protected HTTPSampleResult getSampleResultWithSpecifiedResponseCode(String code) {
        HTTPSampleResult sampleResult = new HTTPSampleResult();
        sampleResult.setResponseCode(code);
        sampleResult.setHTTPMethod("GET");
        sampleResult.setURL(url);
        return sampleResult;
    }

    private Cache<String, CacheManager.CacheEntry> getThreadCache() throws Exception {
        Field threadLocalfield = CacheManager.class.getDeclaredField("threadCache");
        threadLocalfield.setAccessible(true);
        @SuppressWarnings("unchecked")
        ThreadLocal<Cache<String, CacheManager.CacheEntry>> threadLocal = (ThreadLocal<Cache<String, CacheManager.CacheEntry>>) threadLocalfield
                .get(this.cacheManager);
        return threadLocal.get();
    }

    protected CacheManager.CacheEntry getThreadCacheEntry(String url) throws Exception {
        return getThreadCache().getIfPresent(url);
    }


}
