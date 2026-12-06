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

package org.apache.jmeter.testbeans.gui;

import java.awt.Component;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyDescriptor;
import java.beans.PropertyEditorSupport;
import java.util.Locale;

import javax.swing.SwingUtilities;

import org.apache.jmeter.gui.util.JSR223Completion;
import org.apache.jmeter.gui.util.JSyntaxTextArea;
import org.apache.jmeter.gui.util.JTextScrollPane;
import org.fife.ui.autocomplete.AutoCompletion;

public class TextAreaEditor extends PropertyEditorSupport implements FocusListener, PropertyChangeListener, HierarchyListener {

    private final JSyntaxTextArea textUI;

    private final JTextScrollPane scroller;

    private boolean completionEnabled;

    private JSR223Completion.Binding[] completionBindings = new JSR223Completion.Binding[0];

    private AutoCompletion completion;

    /** {@inheritDoc} */
    @Override
    public void focusGained(FocusEvent e) {
    }

    /** {@inheritDoc} */
    @Override
    public void focusLost(FocusEvent e) {
        firePropertyChange();
    }

    private final void init() {// called from ctor, so must not be overridable
        textUI.discardAllEdits();
        textUI.addFocusListener(this);
        if (completionEnabled) {
            textUI.addHierarchyListener(this);
        }
    }

    /**
     *
     */
    public TextAreaEditor() {
        super();
        textUI = JSyntaxTextArea.getInstance(20, 20);
        scroller = JTextScrollPane.getInstance(textUI, true);
        init();
    }

    /**
     * @param source the source used for event firing
     */
    // TODO is this ever used?
    public TextAreaEditor(Object source) {
        super(source);
        textUI = JSyntaxTextArea.getInstance(20, 20);
        scroller = JTextScrollPane.getInstance(textUI, true);
        init();
        setValue(source);
    }

    /**
     * Construct a {@link TextAreaEditor} using the properties of a given
     * {@link PropertyDescriptor}
     *
     * @param descriptor
     *            to be used for the editor. Must not be <code>null</code>
     */
    public TextAreaEditor(PropertyDescriptor descriptor) {
        this(descriptor, false);
    }

    protected TextAreaEditor(PropertyDescriptor descriptor, boolean enableCodeCompletion) {
        textUI = JSyntaxTextArea.getInstance(10, 60);
        if (enableCodeCompletion) {
            completionEnabled = true;
            Object bindings = descriptor.getValue(JSR223Completion.BINDINGS_PROPERTY);
            completionBindings = bindings instanceof JSR223Completion.Binding[] bindingArray
                    ? bindingArray.clone() : new JSR223Completion.Binding[0];
            if (textUI.isDisplayable()) {
                completion = JSR223Completion.install(textUI, completionBindings);
            }
        }
        textUI.setLanguage((String) descriptor.getValue(GenericTestBeanCustomizer.TEXT_LANGUAGE));
        scroller = JTextScrollPane.getInstance(textUI, true);
        init();
    }

    /** {@inheritDoc} */
    @Override
    public String getAsText() {
        return textUI.getText();
    }

    /** {@inheritDoc} */
    @Override
    public Component getCustomEditor() {
        return scroller;
    }

    /** {@inheritDoc} */
    @Override
    public void setAsText(String text) throws IllegalArgumentException {
        textUI.setInitialText(text);
        textUI.setCaretPosition(0);
    }

    /** {@inheritDoc} */
    @Override
    public void setValue(Object value) {
        if (value != null) {
            textUI.setInitialText(value.toString());
            textUI.setCaretPosition(0);
        } else {
            textUI.setInitialText("");
        }
    }

    /** {@inheritDoc} */
    @Override
    public Object getValue() {
        return textUI.getText();
    }

    /** {@inheritDoc} */
    @Override
    public boolean supportsCustomEditor() {
        return true;
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        Object source = evt.getSource();
        if (source instanceof ComboStringEditor cse) {
            String lang = cse.getAsText().toLowerCase(Locale.ROOT);
            textUI.setLanguage(lang);
        }
    }

    @Override
    public void hierarchyChanged(HierarchyEvent event) {
        if ((event.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0 || !completionEnabled) {
            return;
        }
        if (textUI.isDisplayable()) {
            if (completion == null) {
                completion = JSR223Completion.install(textUI, completionBindings);
            }
        } else if (completion != null) {
            AutoCompletion currentCompletion = completion;
            SwingUtilities.invokeLater(() -> {
                if (completion == currentCompletion && !textUI.isDisplayable()) {
                    currentCompletion.uninstall();
                    completion = null;
                }
            });
        }
    }
}
