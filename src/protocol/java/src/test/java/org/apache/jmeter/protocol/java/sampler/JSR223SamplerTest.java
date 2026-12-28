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

package org.apache.jmeter.protocol.java.sampler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Reader;
import java.util.List;

import javax.script.AbstractScriptEngine;
import javax.script.Bindings;
import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineFactory;
import javax.script.SimpleBindings;

import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.util.JSR223TestElement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class JSR223SamplerTest {
    private static final String FAKE_ENGINE = "test-jsr223-sampler-fake";

    @BeforeAll
    static void registerFakeEngine() {
        JSR223TestElement.getInstance().registerEngineName(FAKE_ENGINE, new FakeScriptEngineFactory());
    }

    @Test
    void sampleWithEndTimeSet() {
        JSR223Sampler sampler = new JSR223Sampler();
        sampler.setName("jsr223Test");
        sampler.setScript("setEndTime:42");
        sampler.setScriptLanguage(FAKE_ENGINE);
        SampleResult sampleResult = sampler.sample(null);
        assertEquals(42, sampleResult.getEndTime());
        assertEquals("OK", sampleResult.getResponseDataAsString());
    }

    @Test
    void sampleWithoutEndTimeSet() {
        JSR223Sampler sampler = new JSR223Sampler();
        sampler.setName("jsr223Test");
        sampler.setScript("noEndTime");
        sampler.setScriptLanguage(FAKE_ENGINE);
        SampleResult sampleResult = sampler.sample(null);
        long after = System.currentTimeMillis();
        assertTrue(
                sampleResult.getStartTime() > 0 && sampleResult.getEndTime() >= sampleResult.getStartTime(),
                () -> "endTime " + sampleResult.getEndTime() + " should be >= startTime " + sampleResult.getStartTime());
        assertEquals(after, sampleResult.getEndTime(), 1000,
                () -> "endTime " + sampleResult.getEndTime() + " should be close to current time " + after);
        assertEquals("OK", sampleResult.getResponseDataAsString());
    }

    private static final class FakeScriptEngineFactory implements ScriptEngineFactory {
        @Override
        public String getEngineName() {
            return FAKE_ENGINE;
        }

        @Override
        public String getEngineVersion() {
            return "1.0";
        }

        @Override
        public List<String> getExtensions() {
            return List.of();
        }

        @Override
        public List<String> getMimeTypes() {
            return List.of();
        }

        @Override
        public List<String> getNames() {
            return List.of(FAKE_ENGINE);
        }

        @Override
        public String getLanguageName() {
            return FAKE_ENGINE;
        }

        @Override
        public String getLanguageVersion() {
            return "1.0";
        }

        @Override
        public Object getParameter(String key) {
            return null;
        }

        @Override
        public String getMethodCallSyntax(String obj, String m, String... args) {
            return "";
        }

        @Override
        public String getOutputStatement(String toDisplay) {
            return "";
        }

        @Override
        public String getProgram(String... statements) {
            return "";
        }

        @Override
        public ScriptEngine getScriptEngine() {
            return new AbstractScriptEngine() {
                @Override
                public Object eval(String script, ScriptContext context) {
                    if (script.startsWith("setEndTime:")) {
                        SampleResult sr = (SampleResult) context.getAttribute("SampleResult");
                        sr.setEndTime(Long.parseLong(script.substring("setEndTime:".length())));
                    }
                    return "OK";
                }

                @Override
                public Object eval(Reader reader, ScriptContext context) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Bindings createBindings() {
                    return new SimpleBindings();
                }

                @Override
                public ScriptEngineFactory getFactory() {
                    return FakeScriptEngineFactory.this;
                }
            };
        }
    }
}
