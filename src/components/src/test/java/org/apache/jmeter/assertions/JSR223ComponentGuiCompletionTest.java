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

package org.apache.jmeter.assertions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;

import org.apache.jmeter.test.gui.JSR223GuiCompletionTestSupport;
import org.apache.jmeter.visualizers.JSR223Listener;
import org.junit.jupiter.api.Test;

class JSR223ComponentGuiCompletionTest {

    @Test
    void completesAssertionBindingThroughTheDisplayedTestBeanEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Assertion assertion = new JSR223Assertion();
        String script = "AssertionResult.setFailureMe";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Assertion.class, assertion, script, script.length(), "AssertionResult.setFailureMessage");

        assertTrue(result.completionActionInstalled());
        assertTrue(result.completionAccepted());
        assertEquals("AssertionResult.setFailureMessage(message)", result.text());
    }

    @Test
    void completesListenerBindingThroughTheDisplayedTestBeanEditor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JSR223Listener listener = new JSR223Listener();
        String script = "sampleEvent.getThreadG";

        JSR223GuiCompletionTestSupport.Result result = JSR223GuiCompletionTestSupport.invoke(
                JSR223Listener.class, listener, script, script.length(), "sampleEvent.getThreadGroup");

        assertTrue(result.completionActionInstalled());
        assertTrue(result.completionAccepted());
        assertEquals("sampleEvent.getThreadGroup()", result.text());
    }
}
