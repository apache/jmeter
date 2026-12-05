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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.beans.PropertyEditor;
import java.beans.PropertyEditorSupport;
import java.util.HashMap;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.apache.jmeter.gui.util.JSyntaxTextArea;
import org.apache.jmeter.testbeans.TestBean;
import org.apache.jmeter.util.JSR223BeanInfoSupport;
import org.apache.jmeter.util.JSR223TestElement;
import org.junit.jupiter.api.Test;

class JSR223ScriptEditorTest {

    public static class ScriptElement extends JSR223TestElement implements TestBean {
    }

    public static class ScriptElementBeanInfo extends JSR223BeanInfoSupport {
        public ScriptElementBeanInfo() {
            super(ScriptElement.class);
        }

        void setScriptEditorClass(Class<? extends PropertyEditor> editorClass) {
            property("script").setPropertyEditorClass(editorClass);
        }

        Class<?> getScriptEditorClass() {
            return property("script").getPropertyEditorClass();
        }

        void setScriptGuiType(Object guiType) {
            property("script").setValue(GenericTestBeanCustomizer.GUITYPE, guiType);
        }
    }

    public static class CustomEditor extends PropertyEditorSupport {
        @Override
        public boolean supportsCustomEditor() {
            return true;
        }

        @Override
        public Component getCustomEditor() {
            return new MarkerPanel();
        }
    }

    private static class MarkerPanel extends JPanel {
        private static final long serialVersionUID = 1L;
    }

    @Test
    void usesCompletionEditorByDefaultForJsr223Script() {
        ScriptElementBeanInfo beanInfo = new ScriptElementBeanInfo();
        assertEquals(JSR223TextAreaEditor.class, beanInfo.getScriptEditorClass());

        GenericTestBeanCustomizer customizer = new GenericTestBeanCustomizer(beanInfo);
        customizer.setObject(new HashMap<>());

        assertTrue(contains(customizer, JSyntaxTextArea.class));
        assertFalse(contains(customizer, MarkerPanel.class));
    }

    @Test
    void usesPluginPropertyEditorInPlaceOfDefaultCompletionEditor() {
        ScriptElementBeanInfo beanInfo = new ScriptElementBeanInfo();
        beanInfo.setScriptEditorClass(CustomEditor.class);
        GenericTestBeanCustomizer customizer = new GenericTestBeanCustomizer(beanInfo);
        customizer.setObject(new HashMap<>());

        assertTrue(contains(customizer, MarkerPanel.class));
    }

    @Test
    void preservesPluginGuiTypePriorityOverPropertyEditorClass() {
        ScriptElementBeanInfo beanInfo = new ScriptElementBeanInfo();
        beanInfo.setScriptEditorClass(CustomEditor.class);
        beanInfo.setScriptGuiType(TypeEditor.TextAreaEditor);
        GenericTestBeanCustomizer customizer = new GenericTestBeanCustomizer(beanInfo);
        customizer.setObject(new HashMap<>());

        assertTrue(contains(customizer, JSyntaxTextArea.class));
        assertFalse(contains(customizer, MarkerPanel.class));
    }

    @Test
    void uninstallCompletionWhenDisplayedEditorIsDiscarded() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        long listenerCount = autoCompletionListenerCount();

        for (int i = 0; i < 3; i++) {
            JFrame frame = new JFrame("JSR223 editor lifecycle test");
            ScriptElementBeanInfo beanInfo = new ScriptElementBeanInfo();
            GenericTestBeanCustomizer customizer = new GenericTestBeanCustomizer(beanInfo);
            customizer.setObject(new HashMap<>());
            frame.setContentPane(customizer);
            frame.pack();
            frame.setVisible(true);
            SwingUtilities.invokeAndWait(() -> {
            });

            assertEquals(listenerCount + 1, autoCompletionListenerCount());

            frame.dispose();
            SwingUtilities.invokeAndWait(() -> {
            });
            assertEquals(listenerCount, autoCompletionListenerCount());
        }
    }

    private static long autoCompletionListenerCount() {
        return java.util.Arrays.stream(UIManager.getPropertyChangeListeners())
                .filter(listener -> listener.getClass().getName()
                        .startsWith("org.fife.ui.autocomplete.AutoCompletion$"))
                .count();
    }

    private static boolean contains(Container container, Class<? extends Component> type) {
        for (Component component : container.getComponents()) {
            if (type.isInstance(component)
                    || component instanceof Container child && contains(child, type)) {
                return true;
            }
        }
        return false;
    }
}
