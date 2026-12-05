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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;

import org.apache.jmeter.test.gui.JSR223GuiCompletionTestSupport;
import org.junit.jupiter.api.Test;

class JSR223SamplerGuiCompletionTest {

    @Test
    void completesSamplerBindingThroughTheDisplayedTestBeanEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "SampleResult.getResponseC";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Sampler.class, sampler, script, script.length(), "SampleResult.getResponseCode");

        assertTrue(result.completionActionInstalled());
        assertTrue(result.popupVisible());
        assertTrue(result.completionAccepted());
        assertEquals("SampleResult.getResponseCode()", result.text());
    }

    @Test
    void insertsMethodArgumentPlaceholdersInTheInstalledEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "vars.pu";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Sampler.class, sampler, script, script.length(), "vars.put");

        assertTrue(result.completionActionInstalled());
        assertTrue(result.completionAccepted());
        assertEquals("vars.put(name, value)", result.text());
    }

    @Test
    void completesThreadContextBindingThroughTheDisplayedTestBeanEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "ctx.getThreadN";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Sampler.class, sampler, script, script.length(), "ctx.getThreadNum");

        assertTrue(result.completionActionInstalled());
        assertTrue(result.completionAccepted());
        assertEquals("ctx.getThreadNum()", result.text());
    }

    @Test
    void typingParenthesisAfterSelectingVariablePreservesTheTypedCharacter() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "var";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.typeOpeningParenthesis(
                JSR223Sampler.class, sampler, script, script.length());

        assertTrue(result.completionActionInstalled());
        assertTrue(result.popupVisible());
        assertEquals("var(", result.text());
    }

    @Test
    void completionDoesNotDuplicateAnExistingCallSuffix() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "ctx.getThreadNum()";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Sampler.class, sampler, script, "ctx.getThreadNum".length(), null);

        assertTrue(result.completionActionInstalled());
        assertEquals(script, result.text());
    }

    @Test
    void doesNotCompleteJMeterBindingInsideAnotherIdentifier() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Sampler sampler = new JSR223Sampler();
        String script = "def my$ctx = [id: 42]\nmy$ctx.getThreadN";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Sampler.class, sampler, script, script.length(), null);

        assertTrue(result.completionActionInstalled());
        assertFalse(result.popupVisible());
        assertEquals(script, result.text());
    }

    @Test
    void bsfEditorDoesNotInstallCompletionForCommonBindingText() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        BSFSampler sampler = new BSFSampler();
        String script = "vars.pu";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                BSFSampler.class, sampler, script, script.length(), null);

        assertFalse(result.completionActionInstalled());
        assertEquals(script, result.text());
    }
}
