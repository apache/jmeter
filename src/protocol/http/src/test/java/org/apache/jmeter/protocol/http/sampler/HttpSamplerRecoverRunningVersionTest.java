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

package org.apache.jmeter.protocol.http.sampler;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.apache.jmeter.protocol.http.control.Cookie;
import org.apache.jmeter.protocol.http.control.CookieManager;
import org.junit.jupiter.api.Test;

/**
 * Regression test for the temporary-property leak described in
 * <a href="https://github.com/apache/jmeter/issues/6457">#6457</a>.
 *
 * <p>When {@code addTestElement} runs while the sampler is in running mode, the
 * {@link org.apache.jmeter.testelement.property.TestElementProperty} that wraps the
 * {@link CookieManager} is registered as <em>temporary</em> and is expected to be dropped
 * by {@code recoverRunningVersion()} after the sample.</p>
 *
 * <p>However, {@code AbstractTestElement.hashCode()} returns {@code propMap.hashCode()},
 * and {@code TestElementProperty.hashCode()} delegates to the wrapped element. When a sample
 * stores a cookie, the {@link CookieManager}'s properties change, so its hash changes, the
 * {@code LinkedHashSet}-backed {@code temporaryProperties} can no longer find it, and the
 * property is never removed. The stale manager then survives into the next iteration, where
 * {@code addTestElement} warns that the existing {@code CookieManager} is superseded.</p>
 *
 * <p>These tests assert on the sampler state after {@code recoverRunningVersion()} rather
 * than on log output, which is both simpler and independent of the global log4j context.</p>
 */
class HttpSamplerRecoverRunningVersionTest {

    /**
     * A manager that does not change during the sample is still removed by
     * {@code recoverRunningVersion()} (this already passes on the unpatched code and guards
     * the baseline behaviour).
     */
    @Test
    void cookieManagerIsRemovedWhenItDoesNotChangeDuringSample() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        CookieManager cookieManager = new CookieManager();
        sampler.setRunningVersion(true);
        cookieManager.setRunningVersion(true);

        sampler.addTestElement(cookieManager);
        assertSame(cookieManager, sampler.getCookieManager(),
                "manager should be attached right after addTestElement");

        sampler.recoverRunningVersion();

        assertNull(sampler.getCookieManager(),
                "temporary CookieManager must be removed by recoverRunningVersion()");
    }

    /**
     * The regression: a manager whose properties change during the sample (as the
     * CookieManager does when it stores a cookie) must still be removed by
     * {@code recoverRunningVersion()}. This fails on the unpatched code because the mutated
     * element's hash no longer matches the entry stored in {@code temporaryProperties}.
     */
    @Test
    void cookieManagerIsRemovedWhenItChangesDuringSample() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        CookieManager cookieManager = new CookieManager();
        sampler.setRunningVersion(true);
        cookieManager.setRunningVersion(true);

        sampler.addTestElement(cookieManager);
        assertSame(cookieManager, sampler.getCookieManager(),
                "manager should be attached right after addTestElement");

        // Simulate what a sample does: storing a cookie mutates the CookieManager's properties
        cookieManager.add(new Cookie("a", "b", "example.com", "/", false, Long.MAX_VALUE));

        sampler.recoverRunningVersion();

        assertNull(sampler.getCookieManager(),
                "temporary CookieManager must be removed by recoverRunningVersion() even when"
                        + " it changed during the sample (see #6457)");
    }
}
