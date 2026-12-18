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

package org.apache.jmeter.gui.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.beans.IndexedPropertyDescriptor;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import javax.swing.Action;
import javax.swing.KeyStroke;

import org.apache.jmeter.testbeans.TestBean;
import org.apache.jmeter.testbeans.gui.TestBeanGUI;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.util.JSR223BeanInfoSupport;
import org.apache.jmeter.util.JSR223TestElement;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.CompletionProvider;
import org.fife.ui.autocomplete.FunctionCompletion;
import org.fife.ui.autocomplete.VariableCompletion;
import org.junit.jupiter.api.Test;

class JSR223CompletionTest {

    public static class SampleResultElement extends JSR223TestElement implements TestBean {
    }

    public static class SampleResultElementBeanInfo extends JSR223BeanInfoSupport {
        public SampleResultElementBeanInfo() {
            super(SampleResultElement.class, JSR223Completion.Binding.SAMPLE_RESULT);
        }
    }

    public static class SampleEventElement extends JSR223TestElement implements TestBean {
    }

    public static class SampleEventElementBeanInfo extends JSR223BeanInfoSupport {
        public SampleEventElementBeanInfo() {
            super(SampleEventElement.class, JSR223Completion.Binding.SAMPLE_EVENT);
        }
    }

    public static class IndexedElement extends JSR223TestElement implements TestBean {
        public String[] getOptions() {
            return new String[0];
        }

        public void setOptions(String[] options) {
        }

        public String getOptions(int index) {
            return "";
        }

        public void setOptions(int index, String option) {
        }
    }

    @Test
    void argsQualifierReturnsOnlyItsLengthCompletion() {
        assertEquals(List.of("args.length"), completionNames("args."));
    }

    @Test
    void completesUnmatchedArgsNeighborWithNoCandidates() {
        assertEquals(List.of(), completionNames("args.lenz"));
    }

    @Test
    void completesSampleResultMethodsAfterQualifier() {
        assertEquals(List.of(
                "SampleResult.getResponseCode",
                "SampleResult.getResponseDataAsString",
                "SampleResult.getSampleLabel",
                "SampleResult.getTime",
                "SampleResult.isSuccessful",
                "SampleResult.setResponseCode",
                "SampleResult.setResponseData",
                "SampleResult.setResponseMessage",
                "SampleResult.setSampleLabel",
                "SampleResult.setSuccessful"),
                completionNames("SampleResult.", JSR223Completion.Binding.SAMPLE_RESULT));
    }

    @Test
    void completesSampleResultResponseCodePrefix() {
        assertEquals(List.of("SampleResult.getResponseCode"),
                completionNames("SampleResult.getResponseC", JSR223Completion.Binding.SAMPLE_RESULT));
    }

    @Test
    void completesAssertionFailureMessagePrefix() {
        assertEquals(List.of("AssertionResult.getFailureMessage"),
                completionNames("AssertionResult.getFailureM",
                        JSR223Completion.Binding.SAMPLE_RESULT, JSR223Completion.Binding.ASSERTION_RESULT));
    }

    @Test
    void completesSampleEventThreadGroupPrefix() {
        assertEquals(List.of("sampleEvent.getThreadGroup"),
                completionNames("sampleEvent.getThreadG",
                        JSR223Completion.Binding.SAMPLE_EVENT, JSR223Completion.Binding.LISTENER_SAMPLE_RESULT));
    }

    @Test
    void completesListenerSampleResultResponseCodePrefix() {
        assertEquals(List.of("sampleResult.getResponseCode"),
                completionNames("sampleResult.getResponseC",
                        JSR223Completion.Binding.SAMPLE_EVENT, JSR223Completion.Binding.LISTENER_SAMPLE_RESULT));
    }

    @Test
    void offersAllRuntimeBindingsToCommonScripts() {
        assertEquals(List.of(
                "FileName", "Label", "OUT", "Parameters", "args", "ctx", "log", "prev", "props", "sampler", "vars"),
                variableNames());
    }

    @Test
    void offersElementSpecificBindingsToEachScriptElement() {
        assertAll("element-specific runtime bindings",
                () -> assertEquals(List.of("SampleResult"),
                        extraBindingNames(JSR223Completion.Binding.SAMPLE_RESULT), "sampler"),
                () -> assertEquals(List.of("AssertionResult", "SampleResult"),
                        extraBindingNames(JSR223Completion.Binding.SAMPLE_RESULT,
                                JSR223Completion.Binding.ASSERTION_RESULT), "assertion"),
                () -> assertEquals(List.of("sampleEvent", "sampleResult"),
                        extraBindingNames(JSR223Completion.Binding.SAMPLE_EVENT,
                                JSR223Completion.Binding.LISTENER_SAMPLE_RESULT), "listener"));
    }

    @Test
    void varsRemoveCompletionReturnsObject() {
        assertEquals(List.of("vars.remove"), completionNames("vars.rem"));
        FunctionCompletion remove = completionObjects("vars.rem", "vars.rem".length())
                .stream()
                .filter(FunctionCompletion.class::isInstance)
                .map(FunctionCompletion.class::cast)
                .filter(completion -> "vars.remove".equals(completion.getInputText()))
                .findFirst()
                .orElseThrow();

        assertAll("vars.remove completion metadata",
                () -> assertEquals("Object", remove.getType()),
                () -> assertTrue(remove.getSummary().contains("Remove variable and return its value")),
                () -> assertEquals(1, remove.getParamCount()));
    }

    @Test
    void documentsVariableAndMethodCompletions() {
        List<Completion> completions = completionObjects("", 0);
        VariableCompletion vars = completions.stream()
                .filter(VariableCompletion.class::isInstance)
                .map(VariableCompletion.class::cast)
                .filter(completion -> "vars".equals(completion.getInputText()))
                .findFirst()
                .orElseThrow();
        FunctionCompletion put = completions.stream()
                .filter(FunctionCompletion.class::isInstance)
                .map(FunctionCompletion.class::cast)
                .filter(completion -> "vars.put".equals(completion.getInputText()))
                .findFirst()
                .orElseThrow();

        assertAll("variable completion description",
                () -> assertTrue(vars.getSummary().contains("Thread-local JMeter variables")));
        assertAll("method completion description and arguments",
                () -> assertTrue(put.getSummary().contains("Set variable value")),
                () -> assertEquals("name", put.getParam(0).getName()),
                () -> assertEquals("value", put.getParam(1).getName()));
    }

    @Test
    void elementBindingMetadataIsIsolated() {
        JSR223BeanInfoSupport first = new SampleResultElementBeanInfo();
        JSR223BeanInfoSupport second = new SampleEventElementBeanInfo();
        PropertyDescriptor[] firstDescriptors = first.getPropertyDescriptors();

        assertAll("isolated element script bindings",
                () -> assertSame(firstDescriptors, first.getPropertyDescriptors()),
                () -> assertArrayEquals(
                        new JSR223Completion.Binding[] {JSR223Completion.Binding.SAMPLE_RESULT},
                        scriptBindings(first), "SampleResultElementBeanInfo"),
                () -> assertArrayEquals(
                        new JSR223Completion.Binding[] {JSR223Completion.Binding.SAMPLE_EVENT},
                        scriptBindings(second), "SampleEventElementBeanInfo"));
    }

    @Test
    void completesPartialTopLevelBindingPrefix() {
        assertEquals(List.of("Label"), completionNames("Labe"));
    }

    @Test
    void completesAllPreviousResultMethodsAfterQualifier() {
        assertEquals(List.of(
                "prev.getResponseCode",
                "prev.getResponseDataAsString",
                "prev.getSampleLabel",
                "prev.getTime",
                "prev.isSuccessful",
                "prev.setResponseCode",
                "prev.setResponseData",
                "prev.setResponseMessage",
                "prev.setSampleLabel",
                "prev.setSuccessful"),
                completionNames("prev."));
    }

    @Test
    void completesPreviousResultResponseCodeInsideExpression() {
        assertEquals(List.of("prev.getResponseCode"), completionNames("def result = prev.getResponseC"));
    }

    @Test
    void completesSafeNavigationThreadContextPrefix() {
        assertEquals(List.of("ctx?.getThreadGroup", "ctx?.getThreadNum"), completionNames("ctx?.getTh"));
        Completion threadNum = completionObjects("ctx?.getTh", "ctx?.getTh".length()).stream()
                .filter(completion -> "ctx?.getThreadNum".equals(completion.getInputText()))
                .findFirst().orElseThrow();
        assertTrue(threadNum.getReplacementText().startsWith("ctx?.getThreadNum"));
    }

    @Test
    void completesSafeNavigationWithWhitespaceAroundSelector() {
        assertEquals(List.of("ctx?.getThreadGroup", "ctx?.getThreadNum"), completionNames("ctx ?. getTh"));
    }

    @Test
    void completesNormalNavigationWithWhitespaceAroundSelector() {
        assertEquals(List.of("ctx.getThreadGroup", "ctx.getThreadNum"), completionNames("ctx . getTh"));
    }

    @Test
    void unknownBindingMemberReturnsNoCompletions() {
        assertEquals(List.of(), completionNames("vars.noSuchMember"));
    }

    @Test
    void assignmentExpressionReturnsOnlyTheMatchingVariableMethod() {
        assertEquals(List.of("vars.getIteration"), completionNames("x=vars.getI"));
    }

    @Test
    void completesSafeNavigationArgsLength() {
        assertEquals(List.of("args?.length"), completionNames("args?.length"));
    }

    @Test
    void completesSafeNavigationPreviousResultMethods() {
        assertEquals(List.of("prev?.getResponseCode", "prev?.getResponseDataAsString"),
                completionNames("prev?.getRes"));
    }

    @Test
    void returnsNoCandidatesForUnrelatedReceiver() {
        assertEquals(List.of(), completionNames("other.ctx."));
    }

    @Test
    void returnsNoCandidatesForIdentifierContainingBindingName() {
        assertEquals(List.of(), completionNames("my$ctx.get"));
    }

    @Test
    void returnsNoCandidatesWhenCaretIsInsideTokenSuffix() {
        assertEquals(List.of(), completionNames("args.length", 7));
    }

    @Test
    void returnsNoCandidatesWhenCaretPrecedesExistingCallSuffix() {
        String expression = "ctx.getThreadNum()";
        assertEquals(List.of(), completionNames(expression, "ctx.getThreadNum".length()));
    }

    @Test
    void returnsNoCandidatesWhenWhitespacePrecedesExistingCallSuffix() {
        assertEquals(List.of(), completionNames("ctx.getThreadNum ()", "ctx.getThreadNum".length()));
    }

    @Test
    void completionIsInstalledOnTheRealSyntaxEditorWithoutSingleChoiceInsertion() {
        JSyntaxTextArea textArea = JSyntaxTextArea.getInstance(5, 40);
        AutoCompletion completion = JSR223Completion.install(textArea);
        textArea.setText("vars.ge");
        textArea.setCaretPosition(textArea.getText().length());

        assertFalse(completion.getAutoCompleteSingleChoices());
        assertEquals(List.of("vars.get", "vars.getIteration", "vars.getObject"),
                completion.getCompletionProvider().getCompletions(textArea).stream()
                .map(Completion::getInputText).sorted().collect(Collectors.toList()));

        completion.uninstall();
    }

    @Test
    void ctrlSpaceDoesNotChangeExistingExpressionsWithTheCaretInsideThem() {
        JSyntaxTextArea textArea = JSyntaxTextArea.getInstance(5, 40);
        AutoCompletion completion = JSR223Completion.install(textArea);
        KeyStroke trigger = KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK);
        Object actionKey = textArea.getInputMap().get(trigger);
        Action action = textArea.getActionMap().get(actionKey);

        assertNotNull(action);
        try {
            assertCtrlSpaceLeavesTextUnchanged(textArea, action, "ctx.getThreadNum()", "ctx.getThreadNum".length());
            assertCtrlSpaceLeavesTextUnchanged(textArea, action, "args.length", "args.le".length());
        } finally {
            completion.uninstall();
        }
    }

    private static void assertCtrlSpaceLeavesTextUnchanged(JSyntaxTextArea textArea, Action action,
            String text, int caret) {
        textArea.setText(text);
        textArea.setCaretPosition(caret);

        action.actionPerformed(new ActionEvent(textArea, ActionEvent.ACTION_PERFORMED, "completion"));

        assertEquals(text, textArea.getText());
    }

    @Test
    void preservesIndexedPropertyDescriptorInformation() throws Exception {
        JSR223BeanInfoSupport beanInfo = new JSR223BeanInfoSupport(IndexedElement.class) {};
        PropertyDescriptor options = Arrays.stream(beanInfo.getPropertyDescriptors())
                .filter(descriptor -> "options".equals(descriptor.getName()))
                .findFirst().orElseThrow();
        assertTrue(options instanceof IndexedPropertyDescriptor);
        assertEquals(String.class, ((IndexedPropertyDescriptor) options).getIndexedPropertyType());
        assertNotNull(((IndexedPropertyDescriptor) options).getIndexedReadMethod());
        assertSame(beanInfo.getPropertyDescriptors(), beanInfo.getPropertyDescriptors());
    }

    @Test
    void preservesOriginalBeanInfoConstructorForBinaryCompatibility() throws ReflectiveOperationException {
        Constructor<JSR223BeanInfoSupport> constructor =
                JSR223BeanInfoSupport.class.getDeclaredConstructor(Class.class);
        assertTrue(Modifier.isProtected(constructor.getModifiers()));

        SampleResultElementBeanInfo beanInfo = new SampleResultElementBeanInfo();
        assertNotNull(Arrays.stream(beanInfo.getPropertyDescriptors())
                .filter(descriptor -> "script".equals(descriptor.getName()))
                .findFirst().orElse(null));
    }

    @Test
    void refreshesScriptWhenConfiguringAnotherElementOfTheSameType() {
        TestBeanGUI gui = new TestBeanGUI(SampleResultElement.class);
        SampleResultElement first = new SampleResultElement();
        first.setProperty(new StringProperty("script", "first script"));
        gui.configure(first);
        assertEquals("first script", findTextArea(gui).getText());

        SampleResultElement second = new SampleResultElement();
        second.setProperty(new StringProperty("script", "second script"));
        gui.configure(second);

        assertEquals("second script", findTextArea(gui).getText());
    }

    private static JSyntaxTextArea findTextArea(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JSyntaxTextArea textArea) {
                return textArea;
            }
            if (component instanceof Container child) {
                JSyntaxTextArea textArea = findTextArea(child);
                if (textArea != null) {
                    return textArea;
                }
            }
        }
        return null;
    }

    private static List<String> completionNames(String text) {
        return completionNames(text, new JSR223Completion.Binding[0]);
    }

    private static List<String> completionNames(String text, int caret) {
        return completionObjects(text, caret).stream()
                .map(Completion::getInputText)
                .sorted()
                .collect(Collectors.toList());
    }

    private static List<String> completionNames(String text, JSR223Completion.Binding... bindings) {
        List<String> names = completionObjects(text, text.length(), bindings).stream()
                .map(Completion::getInputText).collect(Collectors.toCollection(ArrayList::new));
        Collections.sort(names);
        return names;
    }

    private static List<Completion> completionObjects(String text, int caret, JSR223Completion.Binding... bindings) {
        JSyntaxTextArea textArea = JSyntaxTextArea.getInstance(5, 40);
        AutoCompletion completion = JSR223Completion.install(textArea, bindings);
        try {
            textArea.setText(text);
            textArea.setCaretPosition(caret);
            CompletionProvider provider = completion.getCompletionProvider();
            return provider.getCompletions(textArea);
        } finally {
            completion.uninstall();
        }
    }

    private static List<String> variableNames(JSR223Completion.Binding... bindings) {
        return completionObjects("", 0, bindings).stream()
                .filter(VariableCompletion.class::isInstance)
                .filter(completion -> !(completion instanceof FunctionCompletion))
                .map(Completion::getInputText)
                .filter(name -> !"args.length".equals(name))
                .sorted()
                .collect(Collectors.toList());
    }

    private static List<String> extraBindingNames(JSR223Completion.Binding... bindings) {
        List<String> commonNames = variableNames();
        return variableNames(bindings).stream()
                .filter(name -> !commonNames.contains(name))
                .collect(Collectors.toList());
    }

    private static JSR223Completion.Binding[] scriptBindings(JSR223BeanInfoSupport beanInfo) {
        for (PropertyDescriptor descriptor : beanInfo.getPropertyDescriptors()) {
            if ("script".equals(descriptor.getName())) {
                return (JSR223Completion.Binding[]) descriptor.getValue(JSR223Completion.BINDINGS_PROPERTY);
            }
        }
        throw new AssertionError("Missing script property");
    }
}
