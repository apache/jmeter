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

package org.apache.jmeter.test.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.apache.jmeter.gui.util.JSyntaxTextArea;
import org.apache.jmeter.testbeans.TestBean;
import org.apache.jmeter.testbeans.gui.TestBeanGUI;
import org.apache.jmeter.testelement.TestElement;
import org.fife.ui.autocomplete.Completion;

/**
 * Runs script completion through a displayed TestBeanGUI and its installed keyboard actions.
 */
public final class JSR223GuiCompletionTestSupport {

    private static final KeyStroke COMPLETION_KEY =
            KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK);

    private JSR223GuiCompletionTestSupport() {
    }

    public static Result invoke(Class<? extends TestBean> beanClass, TestElement element, String script,
            int caretPosition, String completionToAccept) throws Exception {
        return invoke(beanClass, element, script, caretPosition, completionToAccept, false);
    }

    public static Result typeOpeningParenthesis(Class<? extends TestBean> beanClass, TestElement element,
            String script, int caretPosition) throws Exception {
        return invoke(beanClass, element, script, caretPosition, null, true);
    }

    private static Result invoke(Class<? extends TestBean> beanClass, TestElement element, String script,
            int caretPosition, String completionToAccept, boolean typeOpeningParenthesis) throws Exception {
        AtomicReference<JFrame> frame = new AtomicReference<>();
        AtomicReference<JSyntaxTextArea> editor = new AtomicReference<>();
        AtomicReference<Boolean> triggerInstalled = new AtomicReference<>(false);
        AtomicReference<Boolean> popupVisible = new AtomicReference<>(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame window = new JFrame("JSR223 completion test");
                frame.set(window);
                TestBeanGUI gui = new TestBeanGUI(beanClass);
                gui.configure(element);
                window.setContentPane(gui);
                window.pack();
                window.setVisible(true);
                window.toFront();

                JSyntaxTextArea textArea = findTextArea(gui);
                if (textArea == null) {
                    throw new AssertionError("TestBeanGUI did not create a JSyntaxTextArea");
                }
                editor.set(textArea);
                textArea.setText(script);
                textArea.setCaretPosition(caretPosition);
                textArea.requestFocusInWindow();

                Action action = actionFor(textArea, COMPLETION_KEY);
                triggerInstalled.set(action != null);
                if (action != null) {
                    action.actionPerformed(new ActionEvent(textArea, ActionEvent.ACTION_PERFORMED, "completion"));
                }
                popupVisible.set(isCompletionPopupVisible(window));
                if (typeOpeningParenthesis) {
                    Action parenthesisAction = actionFor(textArea, KeyStroke.getKeyStroke('('));
                    if (parenthesisAction == null) {
                        throw new AssertionError("Completion editor did not install its parenthesis action");
                    }
                    parenthesisAction.actionPerformed(new ActionEvent(textArea, ActionEvent.ACTION_PERFORMED, "("));
                } else if (completionToAccept != null) {
                    acceptCompletion(window, completionToAccept);
                }
            });

            AtomicReference<String> result = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> result.set(editor.get().getText()));
            return new Result(result.get(), triggerInstalled.get(), completionToAccept != null, popupVisible.get());
        } finally {
            JFrame window = frame.get();
            if (window != null) {
                SwingUtilities.invokeAndWait(window::dispose);
            }
        }
    }

    private static Action actionFor(JSyntaxTextArea textArea, KeyStroke keyStroke) {
        Object actionKey = textArea.getInputMap().get(keyStroke);
        return actionKey == null ? null : textArea.getActionMap().get(actionKey);
    }

    private static void acceptCompletion(JFrame frame, String completionToAccept) {
        Window popup = findCompletionPopup(frame);
        if (popup == null) {
            throw new AssertionError("Completion popup is not visible");
        }
        JList<?> list = findCompletionList((Container) popup);
        if (list == null) {
            throw new AssertionError("Completion popup did not expose its choices");
        }
        int index = -1;
        for (int i = 0; i < list.getModel().getSize(); i++) {
            Object value = list.getModel().getElementAt(i);
            if (value instanceof Completion completion && completionToAccept.equals(completion.getInputText())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw new AssertionError("Completion popup did not contain " + completionToAccept);
        }
        list.setSelectedIndex(index);
        java.awt.Rectangle bounds = list.getCellBounds(index, index);
        int x = bounds.x + bounds.width / 2;
        int y = bounds.y + bounds.height / 2;
        long now = System.currentTimeMillis();
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_CLICKED, now, 0, x, y, 2, false,
                MouseEvent.BUTTON1));
    }

    private static Window findCompletionPopup(JFrame frame) {
        for (Window window : frame.getOwnedWindows()) {
            if (window.isVisible()
                    && "org.fife.ui.autocomplete.AutoCompletePopupWindow".equals(window.getClass().getName())) {
                return window;
            }
        }
        return null;
    }

    private static boolean isCompletionPopupVisible(JFrame frame) {
        for (Window window : frame.getOwnedWindows()) {
            if (window.isVisible()
                    && "org.fife.ui.autocomplete.AutoCompletePopupWindow".equals(window.getClass().getName())) {
                return true;
            }
        }
        return false;
    }

    private static JList<?> findCompletionList(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JList<?> list) {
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

    public record Result(String text, boolean completionActionInstalled, boolean completionAccepted,
            boolean popupVisible) {
    }
}
