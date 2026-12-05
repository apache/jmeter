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

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;

import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.DefaultCompletionProvider;
import org.fife.ui.autocomplete.DescWindowVisibility;
import org.fife.ui.autocomplete.FunctionCompletion;
import org.fife.ui.autocomplete.ParameterizedCompletion;
import org.fife.ui.autocomplete.VariableCompletion;

/**
 * Installs Ctrl+Space completion for the bindings exposed to JSR223 scripts.
 */
public final class JSR223Completion {

    // TestBean property for the extra bindings specific to a JSR223 element.
    public static final String BINDINGS_PROPERTY = "jsr223.bindings";

    // A binding provided by a specific JSR223 element, beyond the common bindings.
    public enum Binding {
        SAMPLE_RESULT("SampleResult", "SampleResult", "Sample result the script can inspect or update"),
        ASSERTION_RESULT("AssertionResult", "AssertionResult", "Result of this assertion"),
        SAMPLE_EVENT("sampleEvent", "SampleEvent", "Event for the sample"),
        LISTENER_SAMPLE_RESULT("sampleResult", "SampleResult", "Result for the sample event");

        private final String bindingName;
        private final String bindingType;
        private final String summary;

        Binding(String bindingName, String bindingType, String summary) {
            this.bindingName = bindingName;
            this.bindingType = bindingType;
            this.summary = summary;
        }
    }

    private JSR223Completion() {
    }

    public static AutoCompletion install(JSyntaxTextArea area) {
        return install(area, new Binding[0]);
    }

    public static AutoCompletion install(JSyntaxTextArea area, Binding... bindings) {
        AutoCompletion completion = new AutoCompletion(createProvider(bindings));
        completion.setTriggerKey(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK));
        completion.setAutoActivationEnabled(false);
        completion.setAutoCompleteSingleChoices(false);
        completion.setDescWindowVisibility(DescWindowVisibility.ALWAYS);
        completion.setParameterAssistanceEnabled(true);
        KeyStroke parameterStart = KeyStroke.getKeyStroke('(');
        Object originalParameterKey = area.getInputMap().get(parameterStart);
        Action originalParameterAction = area.getActionMap().get(originalParameterKey);
        completion.install(area);
        installVariableParenthesisFallback(area, parameterStart, originalParameterAction);
        return completion;
    }

    private static void installVariableParenthesisFallback(JSyntaxTextArea area, KeyStroke parameterStart,
            Action originalParameterAction) {
        Object actionKey = area.getInputMap().get(parameterStart);
        Action parameterAction = area.getActionMap().get(actionKey);
        if (parameterAction == null) {
            return;
        }
        area.getActionMap().put(actionKey, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                Completion selected = selectedCompletion(area);
                parameterAction.actionPerformed(event);
                if (selected != null && !(selected instanceof ParameterizedCompletion)) {
                    if (originalParameterAction != null) {
                        originalParameterAction.actionPerformed(new ActionEvent(area, ActionEvent.ACTION_PERFORMED, "("));
                    } else {
                        area.replaceSelection("(");
                    }
                }
            }
        });
    }

    private static Completion selectedCompletion(JSyntaxTextArea area) {
        Window owner = SwingUtilities.getWindowAncestor(area);
        if (owner == null) {
            return null;
        }
        for (Window popup : owner.getOwnedWindows()) {
            if (popup.isVisible()) {
                JList<?> list = findCompletionList(popup);
                if (list != null && list.getSelectedValue() instanceof Completion completion) {
                    return completion;
                }
            }
        }
        return null;
    }

    private static JList<?> findCompletionList(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JList<?> list
                    && list.getModel().getSize() > 0
                    && list.getModel().getElementAt(0) instanceof Completion) {
                return list;
            }
            if (component instanceof Container child) {
                JList<?> list = findCompletionList(child);
                if (list != null) {
                    return list;
                }
            }
        }
        return null;
    }

    private static DefaultCompletionProvider createProvider(Binding... bindings) {
        DefaultCompletionProvider provider = new JSR223CompletionProvider();
        provider.setParameterizedCompletionParams('(', ", ", ')');

        variable(provider, "vars", "JMeterVariables", "Thread-local JMeter variables");
        variable(provider, "props", "java.util.Properties", "JMeter properties shared by all threads");
        variable(provider, "ctx", "JMeterContext", "Current thread context");
        variable(provider, "log", "org.slf4j.Logger", "Logger for jmeter.log");
        variable(provider, "sampler", "Sampler", "The current sampler");
        variable(provider, "prev", "SampleResult", "Previous sample result");
        variable(provider, "Label", "String", "Element name");
        variable(provider, "FileName", "String", "Script file name");
        variable(provider, "Parameters", "String", "Parameters field as one string");
        variable(provider, "args", "String[]", "Parameters split on spaces");
        variable(provider, "args.length", "int", "Number of script arguments");
        variable(provider, "OUT", "java.io.PrintStream", "System.out");

        method(provider, "vars.get", "String", "Get variable value", "String name");
        method(provider, "vars.put", "void", "Set variable value", "String name", "String value");
        method(provider, "vars.getObject", "Object", "Get object variable", "String name");
        method(provider, "vars.putObject", "void", "Set object variable", "String name", "Object value");
        method(provider, "vars.remove", "Object", "Remove variable and return its value", "String name");
        method(provider, "vars.getIteration", "int", "Current iteration number");

        method(provider, "props.get", "Object", "Get a value stored directly in the JMeter properties", "Object key");
        method(provider, "props.getProperty", "String", "Get a string property, checking defaults when needed", "String name");
        method(provider, "props.put", "Object", "Set property", "Object key", "Object value");
        method(provider, "props.setProperty", "Object", "Set property", "String name", "String value");

        for (String level : new String[]{"debug", "info", "warn", "error"}) {
            method(provider, "log." + level, "void", "Log at " + level.toUpperCase(Locale.ROOT) + " level", "String msg");
        }

        method(provider, "ctx.getThreadNum", "int", "Thread number within its group");
        method(provider, "ctx.getPreviousResult", "SampleResult", "Previous sample result");
        method(provider, "ctx.getCurrentSampler", "Sampler", "Current sampler");
        method(provider, "ctx.getVariables", "JMeterVariables", "Thread variables");
        method(provider, "ctx.getThreadGroup", "AbstractThreadGroup", "Owning thread group");

        addSampleResultMethods(provider, "prev");
        for (Binding binding : bindings) {
            variable(provider, binding.bindingName, binding.bindingType, binding.summary);
            switch (binding) {
                case SAMPLE_RESULT, LISTENER_SAMPLE_RESULT -> addSampleResultMethods(provider, binding.bindingName);
                case ASSERTION_RESULT -> addAssertionResultMethods(provider, binding.bindingName);
                case SAMPLE_EVENT -> addSampleEventMethods(provider, binding.bindingName);
            }
        }
        return provider;
    }

    private static final class JSR223CompletionProvider extends DefaultCompletionProvider {
        @Override
        public String getAlreadyEnteredText(JTextComponent component) {
            try {
                int caret = component.getCaretPosition();
                String text = component.getDocument().getText(0, caret);
                int start = selectorStart(text, caret);
                return text.substring(start);
            } catch (BadLocationException e) {
                throw new IllegalStateException("Unable to read text before completion caret", e);
            }
        }

        @Override
        protected List<Completion> getCompletionsImpl(JTextComponent component) {
            String enteredText = getAlreadyEnteredText(component);
            String prefix = normalizeSelector(enteredText);
            boolean safeNavigation = enteredText.contains("?");
            List<Completion> matches = new ArrayList<>();
            String suffix = textAfterCaret(component);
            if (!suffix.isEmpty() && (Character.isJavaIdentifierPart(suffix.charAt(0)) || suffix.charAt(0) == '$')) {
                return matches;
            }
            boolean existingCall = suffix.stripLeading().startsWith("(");
            for (Completion completion : completions) {
                String inputText = completion.getInputText();
                if (inputText.regionMatches(true, 0, prefix, 0, prefix.length())
                        && !(existingCall && completion instanceof FunctionCompletion
                                && inputText.equalsIgnoreCase(prefix))) {
                    matches.add(safeNavigation ? new SafeNavigationCompletion(completion) : completion);
                }
            }
            return matches;
        }

        private static int selectorStart(String text, int caret) {
            int start = caret;
            while (start > 0) {
                char ch = text.charAt(start - 1);
                if (Character.isJavaIdentifierPart(ch) || ch == '$' || ch == '.' || ch == '?') {
                    start--;
                } else if (Character.isWhitespace(ch)) {
                    int beforeWhitespace = start - 1;
                    int afterWhitespace = start;
                    while (beforeWhitespace >= 0 && Character.isWhitespace(text.charAt(beforeWhitespace))) {
                        beforeWhitespace--;
                    }
                    while (afterWhitespace < caret && Character.isWhitespace(text.charAt(afterWhitespace))) {
                        afterWhitespace++;
                    }
                    if ((beforeWhitespace >= 0 && (text.charAt(beforeWhitespace) == '.'
                            || text.charAt(beforeWhitespace) == '?'))
                            || (afterWhitespace < caret && (text.charAt(afterWhitespace) == '.'
                                    || text.charAt(afterWhitespace) == '?'))) {
                        start--;
                    } else {
                        break;
                    }
                } else {
                    break;
                }
            }
            return start;
        }

        private static String normalizeSelector(String selector) {
            return selector.replaceAll("\\s*\\?\\s*\\.\\s*|\\s*\\.\\s*", ".");
        }

        private static String textAfterCaret(JTextComponent component) {
            try {
                return component.getDocument().getText(component.getCaretPosition(),
                        component.getDocument().getLength() - component.getCaretPosition());
            } catch (BadLocationException e) {
                throw new IllegalStateException("Unable to read text after completion caret", e);
            }
        }
    }

    private static void addAssertionResultMethods(DefaultCompletionProvider provider, String result) {
        method(provider, result + ".getName", "String", "Assertion name");
        method(provider, result + ".isFailure", "boolean", "Whether the assertion failed");
        method(provider, result + ".isError", "boolean", "Whether an error occurred");
        method(provider, result + ".getFailureMessage", "String", "Failure or error message");
        method(provider, result + ".setError", "void", "Set the error flag", "boolean error");
        method(provider, result + ".setFailure", "void", "Set the failure flag", "boolean failure");
        method(provider, result + ".setFailureMessage", "void", "Set the failure message", "String message");
        method(provider, result + ".setResultForFailure", "AssertionResult", "Set a failure result", "String message");
        method(provider, result + ".setResultForNull", "AssertionResult", "Set a null-result failure");
    }

    private static void addSampleEventMethods(DefaultCompletionProvider provider, String event) {
        method(provider, event + ".getResult", "SampleResult", "Sample result for this event");
        method(provider, event + ".getThreadGroup", "String", "Thread group name");
        method(provider, event + ".getHostname", "String", "Host name");
        method(provider, event + ".isTransactionSampleEvent", "boolean", "Whether this is a transaction event");
        method(provider, event + ".getVarValue", "String", "Sample variable value", "int index");
    }

    private static void addSampleResultMethods(DefaultCompletionProvider provider, String result) {
        method(provider, result + ".getResponseDataAsString", "String", "Response body as text");
        method(provider, result + ".setResponseData", "void", "Set response body", "String data", "String encoding");
        method(provider, result + ".getResponseCode", "String", "Response code");
        method(provider, result + ".setResponseCode", "void", "Set response code", "String code");
        method(provider, result + ".setResponseMessage", "void", "Set response message", "String msg");
        method(provider, result + ".isSuccessful", "boolean", "Success flag");
        method(provider, result + ".setSuccessful", "void", "Set success flag", "boolean ok");
        method(provider, result + ".getTime", "long", "Elapsed time in ms");
        method(provider, result + ".getSampleLabel", "String", "Label for this sample");
        method(provider, result + ".setSampleLabel", "void", "Set the label for this sample", "String label");
    }

    private static void variable(DefaultCompletionProvider provider, String name, String type, String summary) {
        VariableCompletion completion = new VariableCompletion(provider, name, type);
        completion.setShortDescription(summary);
        completion.setSummary(summary);
        provider.addCompletion(completion);
    }

    private static void method(DefaultCompletionProvider provider, String name, String returnType, String summary,
            String... params) {
        FunctionCompletion completion = new FunctionCompletion(provider, name, returnType);
        List<ParameterizedCompletion.Parameter> parameters = new ArrayList<>();
        for (String parameter : params) {
            int space = parameter.lastIndexOf(' ');
            parameters.add(new ParameterizedCompletion.Parameter(
                    parameter.substring(0, space), parameter.substring(space + 1)));
        }
        completion.setParams(parameters);
        completion.setShortDescription(summary);
        completion.setSummary(summary);
        provider.addCompletion(completion);
    }

    private static final class SafeNavigationCompletion implements Completion {
        private final Completion delegate;
        private final String inputText;

        private SafeNavigationCompletion(Completion delegate) {
            this.delegate = delegate;
            inputText = delegate.getInputText().replaceFirst("\\.", "?.");
        }

        @Override
        public int compareTo(Completion other) {
            return inputText.compareToIgnoreCase(other.getInputText());
        }

        @Override
        public String getAlreadyEntered(JTextComponent component) {
            return delegate.getAlreadyEntered(component);
        }

        @Override
        public Icon getIcon() {
            return delegate.getIcon();
        }

        @Override
        public String getInputText() {
            return inputText;
        }

        @Override
        public org.fife.ui.autocomplete.CompletionProvider getProvider() {
            return delegate.getProvider();
        }

        @Override
        public int getRelevance() {
            return delegate.getRelevance();
        }

        @Override
        public String getReplacementText() {
            String replacementText = delegate.getReplacementText();
            return inputText + replacementText.substring(delegate.getInputText().length());
        }

        @Override
        public String getSummary() {
            return delegate.getSummary();
        }

        @Override
        public String getToolTipText() {
            return delegate.getToolTipText();
        }
    }
}
