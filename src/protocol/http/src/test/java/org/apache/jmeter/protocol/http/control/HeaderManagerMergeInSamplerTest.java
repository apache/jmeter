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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.ArrayList;
import java.util.List;

import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.property.NullProperty;
import org.junit.jupiter.api.Test;

/**
 * Samplers which do not implement ConfigMergabilityIndicator, like the JUnit Request,
 * get the Header Managers in scope merged into them.
 */
class HeaderManagerMergeInSamplerTest {

    private static class PlainSampler extends AbstractSampler {
        private static final long serialVersionUID = 1L;

        @Override
        public SampleResult sample(Entry e) {
            return null;
        }
    }

    @Test
    void headerManagersKeepTheirHeaders() {
        HeaderManager local = headerManager("Local");
        HeaderManager parent = headerManager("Parent");
        HeaderManager root = headerManager("Root");
        PlainSampler sampler = new PlainSampler();

        for (int iteration = 0; iteration < 3; iteration++) {
            sampler.setRunningVersion(true);
            sampler.addTestElement(local);
            sampler.addTestElement(parent);
            sampler.addTestElement(root);
            sampler.recoverRunningVersion();

            assertInstanceOf(NullProperty.class, sampler.getProperty(HeaderManager.HEADERS),
                    "merged headers should be gone from the sampler, iteration " + iteration);
            assertEquals(List.of("Local"), headerNames(local), "local, iteration " + iteration);
            assertEquals(List.of("Parent"), headerNames(parent), "parent, iteration " + iteration);
            assertEquals(List.of("Root"), headerNames(root), "root, iteration " + iteration);
        }
    }

    private static HeaderManager headerManager(String headerName) {
        HeaderManager manager = new HeaderManager();
        manager.add(new Header(headerName, "value"));
        manager.setRunningVersion(true);
        return manager;
    }

    private static List<String> headerNames(HeaderManager manager) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < manager.size(); i++) {
            names.add(manager.get(i).getName());
        }
        return names;
    }
}
