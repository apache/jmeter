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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.awt.Font;
import java.awt.HeadlessException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Properties;

import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

// should not run in parallel due to using a System property that can impact
// other tests
@Isolated
public class JSyntaxTextAreaTest extends JMeterTestCase {

    @Test
    public void testSetLanguage() {
        try {
            @SuppressWarnings("deprecation") // test code
            JSyntaxTextArea textArea = new JSyntaxTextArea(30, 50, false);
            textArea.setLanguage(null);
            assertEquals(SyntaxConstants.SYNTAX_STYLE_NONE, textArea.getSyntaxEditingStyle());
        } catch (HeadlessException he) {
            // Does not work in headless mode, which depends on value of java.awt.headless property
            // and the OS (e.g. might work on MacOS and not on Linux due to missing X11).
            System.out.println("WARNING for JSyntaxTextAreaTest.testSetLanguage test: does not work in headless mode");
        }
    }

    @Test
    public void zoomScaleIsNotCompoundedWhenThemeIsReapplied() {
        JMeterUIDefaults defaults = JMeterUIDefaults.INSTANCE;
        float initialScale = defaults.getScale();
        try {
            @SuppressWarnings("deprecation") // test code
            JSyntaxTextArea textArea = new JSyntaxTextArea(30, 50, false);
            float baseSize = textArea.getFont().getSize2D();

            // Theme(RSyntaxTextArea) takes the base font from the text area, like the Darklaf theme does
            for (float scale : new float[]{2f, 2f, 0.5f, 0.5f, 0.5f}) {
                defaults.setScale(scale);
                JSyntaxTextArea.applyTheme(textArea, Theme::new);
                assertEquals(baseSize * scale, textArea.getFont().getSize2D(), 0.01f,
                        () -> "font size for scale " + scale + " should be relative to the unscaled size " + baseSize);
            }

            defaults.setScale(1f);
            JSyntaxTextArea.applyTheme(textArea, Theme::new);
            assertEquals(baseSize, textArea.getFont().getSize2D(), 0.01f, "font size after the scale is reset");
        } catch (HeadlessException he) {
            // Does not work in headless mode, see testSetLanguage
            System.out.println("WARNING for JSyntaxTextAreaTest.zoomScaleIsNotCompoundedWhenThemeIsReapplied test:"
                    + " does not work in headless mode");
        } finally {
            defaults.setScale(initialScale);
        }
    }

    @Test
    public void zoomScalesTokenFontsOfTextAreasSharingTheme() {
        JMeterUIDefaults defaults = JMeterUIDefaults.INSTANCE;
        float initialScale = defaults.getScale();
        try {
            @SuppressWarnings("deprecation") // test code
            JSyntaxTextArea first = new JSyntaxTextArea(30, 50, false);
            @SuppressWarnings("deprecation") // test code
            JSyntaxTextArea second = new JSyntaxTextArea(30, 50, false);
            float baseSize = first.getFont().getSize2D();
            // The same theme instance is applied to all the text areas, like the default theme
            Theme sharedTheme = new Theme(first);
            // Token fonts might differ in size from the font of the text area
            float commentSize = baseSize - 1;
            sharedTheme.scheme.getStyle(TokenTypes.COMMENT_EOL).font =
                    first.getFont().deriveFont(Font.ITALIC, commentSize);

            for (float scale : new float[]{2f, 0.5f, 0.5f, 1f}) {
                defaults.setScale(scale);
                for (JSyntaxTextArea textArea : new JSyntaxTextArea[]{first, second}) {
                    JSyntaxTextArea.applyTheme(textArea, unused -> sharedTheme);
                }
                for (JSyntaxTextArea textArea : new JSyntaxTextArea[]{first, second}) {
                    Font commentFont = textArea.getFontForTokenType(TokenTypes.COMMENT_EOL);
                    assertEquals(commentSize * scale, commentFont.getSize2D(), 0.01f,
                            () -> "comment font size for scale " + scale + ", unscaled size is " + commentSize);
                    assertEquals(baseSize * scale, textArea.getFont().getSize2D(), 0.01f,
                            () -> "font size for scale " + scale + ", unscaled size is " + baseSize);
                }
            }
        } catch (HeadlessException he) {
            // Does not work in headless mode, see testSetLanguage
            System.out.println("WARNING for JSyntaxTextAreaTest.zoomScalesTokenFontsOfTextAreasSharingTheme test:"
                    + " does not work in headless mode");
        } finally {
            defaults.setScale(initialScale);
        }
    }

    @Test
    public void testHeadlessGetText() {
        String key = "java.awt.headless";
        String initialValue = System.getProperty(key);
        try {
            System.setProperty(key, "true");
            // getInstance() returns anonymous class with some overridden methods
            // to avoid errors due to 'java.awt.headless=true'.
            // E.g. it should not throw a HeadlessException.
            JSyntaxTextArea textArea = JSyntaxTextArea.getInstance(10,20);

            String myText = "my text";
            textArea.setText(myText);
            assertEquals(myText, textArea.getText());
        } finally {
            if (initialValue != null) {
                System.setProperty(key, initialValue);
            }
            else {
                System.clearProperty(key);
            }
        }
    }

    @Test
    public void testSyntaxNames() throws IllegalArgumentException,
            IllegalAccessException {
        HashSet<String> values = new HashSet<>();
        for (Field field : SyntaxConstants.class.getFields()) {
            int modifiers = field.getModifiers();
            if (field.getType().equals(String.class)
                    && Modifier.isStatic(modifiers)
                    && Modifier.isPublic(modifiers)) {
                values.add((String) field.get(null));
            }
        }
        final Properties languageProperties = JMeterUtils
                .loadProperties("org/apache/jmeter/gui/util/textarea.properties"); //$NON-NLS-1$;
        for (Object s : languageProperties.values()) {
            if (!values.contains(s)) {
                fail("Invalid property value: " + s);
            }
        }
    }
}
