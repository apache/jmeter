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

import java.awt.Color;
import java.awt.Font;
import java.awt.HeadlessException;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.io.IOException;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Function;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.apache.jmeter.gui.action.LookAndFeelCommand;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.gui.JFactory;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.apache.jorphan.gui.ui.TextComponentUI;
import org.apache.jorphan.util.StringWrap;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.RSyntaxUtilities;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.SyntaxScheme;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.fife.ui.rtextarea.FontUtil;
import org.fife.ui.rtextarea.Gutter;
import org.fife.ui.rtextarea.RUndoManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.weisj.darklaf.extensions.rsyntaxarea.DarklafRSyntaxTheme;

/**
 * Utility class to handle RSyntaxTextArea code
 * It's not currently possible to instantiate the RSyntaxTextArea class when running headless.
 * So we use getInstance methods to create the class and allow for headless testing.
 */
public class JSyntaxTextArea extends RSyntaxTextArea {

    private static final long serialVersionUID = 211L;
    private static final Logger log = LoggerFactory.getLogger(JSyntaxTextArea.class);

    /** Size of the platform default font, captured before the configured font is published to {@link UIManager}. */
    private static final int DEFAULT_FONT_SIZE = RSyntaxTextArea.getDefaultFont().getSize();

    /** Default theme loaded for {@link #cachedDefaultThemeFont}, so themes/default.xml is not re-parsed on every apply. */
    private static Theme cachedDefaultTheme;
    /** Configured font {@link #cachedDefaultTheme} was loaded with, or {@code null} for the platform default. */
    private static Font cachedDefaultThemeFont;

    private final Properties languageProperties = JMeterUtils.loadProperties("org/apache/jmeter/gui/util/textarea.properties"); //$NON-NLS-1$

    private final boolean disableUndo;
    /** Font before the zoom scale is applied, so that repeated theme updates do not compound the scale. */
    private Font unscaledFont;

    private static final boolean WRAP_STYLE_WORD = JMeterUtils.getPropDefault("jsyntaxtextarea.wrapstyleword", true);
    private static final boolean LINE_WRAP = JMeterUtils.getPropDefault("jsyntaxtextarea.linewrap", true);
    private static final boolean CODE_FOLDING = JMeterUtils.getPropDefault("jsyntaxtextarea.codefolding", true);
    private static final int MAX_UNDOS = JMeterUtils.getPropDefault("jsyntaxtextarea.maxundos", 50);

    private static final HierarchyListener GUTTER_THEME_PATCHER = e -> {
        if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0
                && e.getChanged() instanceof JSyntaxTextArea) {
            SwingUtilities.invokeLater(() -> applyTheme((JSyntaxTextArea) e.getChanged()));
        }
    };

    /**
     * Creates the default syntax highlighting text area. The following are set:
     * <ul>
     * <li>setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA)</li>
     * <li>setCodeFoldingEnabled(true)</li>
     * <li>setAntiAliasingEnabled(true)</li>
     * <li>setLineWrap(true)</li>
     * <li>setWrapStyleWord(true)</li>
     * </ul>
     *
     * @param rows
     *            The number of rows for the text area
     * @param cols
     *            The number of columns for the text area
     * @param disableUndo
     *            true to disable undo manager
     * @return {@link JSyntaxTextArea}
     */
    public static JSyntaxTextArea getInstance(int rows, int cols, boolean disableUndo) {
        try {
            JSyntaxTextArea jSyntaxTextArea = new JSyntaxTextArea(rows, cols, disableUndo);
            JFactory.withDynamic(jSyntaxTextArea, JSyntaxTextArea::applyTheme);
            // Gutter styling is only applied if the text area is contained in a scroll pane.
            jSyntaxTextArea.addHierarchyListener(GUTTER_THEME_PATCHER);
            return jSyntaxTextArea;
        } catch (HeadlessException e) {
            // Allow override for unit testing only
            if ("true".equals(System.getProperty("java.awt.headless"))) { // $NON-NLS-1$ $NON-NLS-2$
                return new JSyntaxTextArea(disableUndo) {
                    private String savedText = "";
                    private static final long serialVersionUID = 1L;
                    @Override
                    protected void init() {
                        try {
                            super.init();
                        } catch (HeadlessException|NullPointerException e) {
                            // ignored
                        }
                    }
                    // Override methods that would fail
                    @Override
                    public void setCodeFoldingEnabled(boolean b) {  }
                    @Override
                    public void setCaretPosition(int b) { }
                    @Override
                    public void discardAllEdits() { }
                    @Override
                    public void setText(String t) {
                        savedText = t;
                    }

                    @Override
                    public String getText() {
                        return savedText;
                    }

                    @Override
                    public boolean isCodeFoldingEnabled(){ return true; }
                };
            } else {
                throw e;
            }
        }
    }

    /**
     * Applies the theme and the current zoom scale to the text area.
     * @param jSyntaxTextArea text area to configure
     * @param themeFactory creates the theme, possibly based on the current state of the text area
     */
    static void applyTheme(JSyntaxTextArea jSyntaxTextArea,
            Function<? super JSyntaxTextArea, ? extends Theme> themeFactory) {
        // Themes like Darklaf's take the base font from the text area, so restore the unscaled font first.
        // Otherwise, the scale would be applied on top of the previously scaled font.
        if (jSyntaxTextArea.unscaledFont != null) {
            jSyntaxTextArea.setFont(jSyntaxTextArea.unscaledFont);
        }
        final Theme theme = themeFactory.apply(jSyntaxTextArea);
        if (theme == null) {
            return;
        }
        theme.apply(jSyntaxTextArea);
        // The theme might be shared between text areas, and setFont updates the fonts of the scheme in place,
        // so every text area needs its own copy of the scheme.
        SyntaxScheme themeScheme = jSyntaxTextArea.getSyntaxScheme();
        SyntaxScheme scheme = (SyntaxScheme) themeScheme.clone();
        jSyntaxTextArea.setSyntaxScheme(scheme);
        float scale = JMeterUIDefaults.INSTANCE.getScale();
        if (Math.abs(scale - 1.0f) > 0.01) {
            jSyntaxTextArea.setFont(scaleFont(jSyntaxTextArea.getFont(), scale));
            // setFont updates only the token fonts that have the same size as the font of the text area
            for (int i = 0; i < scheme.getStyleCount(); i++) {
                Style themeStyle = themeScheme.getStyle(i);
                if (themeStyle != null && themeStyle.font != null) {
                    scheme.getStyle(i).font = scaleFont(themeStyle.font, scale);
                }
            }
            // Recompute the line height
            jSyntaxTextArea.setSyntaxScheme(scheme);
            Gutter gutter = RSyntaxUtilities.getGutter(jSyntaxTextArea);
            if (gutter != null) {
                gutter.setLineNumberFont(scaleFont(gutter.getLineNumberFont(), scale));
            }
        }
    }

    private static Font scaleFont(Font font, float scale) {
        // RSyntaxTextArea rejects fonts that round to zero size
        return font.deriveFont(Math.max(1f, font.getSize2D() * scale));
    }

    /**
     * Font configured via the {@code jsyntaxtextarea.font.family} and {@code jsyntaxtextarea.font.size}
     * properties, or {@code null} when no family is configured (the size alone is ignored, as documented).
     * The properties are read on every call, so changes take effect when the theme is reapplied.
     * @return the configured font, or {@code null} to use the platform default font
     */
    private static Font configuredFont() {
        String family = JMeterUtils.getPropDefault("jsyntaxtextarea.font.family", null);
        if (family == null || family.isEmpty()) {
            return null;
        }
        int size = JMeterUtils.getPropDefault("jsyntaxtextarea.font.size", -1);
        if (size <= 0) {
            size = DEFAULT_FONT_SIZE;
        }
        return JMeterUIDefaults.createFont(family, Font.PLAIN, size);
    }

    /**
     * Default theme for the given configured font, loaded once and cached by font.
     * The theme takes its base font from the font published to {@link UIManager} before
     * loading, so a cached theme is only reused while the configured font is unchanged.
     * @param configuredFont font published to {@link UIManager}, or {@code null} for the platform default
     * @return the default theme loaded with that font as its base font
     */
    private static Theme defaultTheme(Font configuredFont) {
        if (cachedDefaultTheme == null || !Objects.equals(cachedDefaultThemeFont, configuredFont)) {
            cachedDefaultTheme = loadTheme(Theme.class, "themes/default.xml");
            cachedDefaultThemeFont = configuredFont;
        }
        return cachedDefaultTheme;
    }

    /**
     * Apply XML Theme to syntax text area
     * @param jSyntaxTextArea
     */
    private static void applyTheme(JSyntaxTextArea jSyntaxTextArea) {
        /*
         * RSyntaxTextArea themes take their base font from RTextArea.getDefaultFont(), which reads
         * this UIManager key, so publish the configured font there before creating the theme.
         * Otherwise the default theme replaces the font set in the constructor with the platform
         * default, and the Darklaf theme loads its bold and italic token fonts in the platform
         * default family. The font is published unscaled; the zoom scale is applied once below.
         * Publishing it is intentionally JVM-wide (plugins included) so all syntax editors use
         * the configured font. Publishing null restores the platform default.
         */
        Font configuredFont = configuredFont();
        UIManager.put(FontUtil.DEFAULT_FONT_KEY, configuredFont);
        jSyntaxTextArea.unscaledFont = configuredFont != null ? configuredFont : RSyntaxTextArea.getDefaultFont();
        final boolean isDarklafTheme = LookAndFeelCommand.isDarklafTheme();
        applyTheme(jSyntaxTextArea, isDarklafTheme ? DarklafRSyntaxTheme::new
                : textArea -> defaultTheme(configuredFont));
        if (!isDarklafTheme) {
            // Darklaf themes provide a custom background color for editors, so we don't overwrite it.
            Color color = UIManager.getColor("TextArea.background");
            if (color != null) {
                // Pretend syntax textarea theme was designed for the current LaF
                jSyntaxTextArea.setBackground(color);
            }
        }
    }

    /**
     * Creates the default syntax highlighting text area. The following are set:
     * <ul>
     * <li>setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA)</li>
     * <li>setCodeFoldingEnabled(true)</li>
     * <li>setAntiAliasingEnabled(true)</li>
     * <li>setLineWrap(true)</li>
     * <li>setWrapStyleWord(true)</li>
     * </ul>
     *
     * @param rows
     *            The number of rows for the text area
     * @param cols
     *            The number of columns for the text area
     * @return {@link JSyntaxTextArea}
     */
    public static JSyntaxTextArea getInstance(int rows, int cols) {
        return getInstance(rows, cols, false);
    }

    @Deprecated
    public JSyntaxTextArea() {
        // For use by test code only
        this(30, 50, false);
    }

    // for use by headless tests only
    private JSyntaxTextArea(boolean dummy) {
        disableUndo = dummy;
    }

    /**
     * Creates the default syntax highlighting text area. The following are set:
     * <ul>
     * <li>setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA)</li>
     * <li>setCodeFoldingEnabled(true)</li>
     * <li>setAntiAliasingEnabled(true)</li>
     * <li>setLineWrap(true)</li>
     * <li>setWrapStyleWord(true)</li>
     * </ul>
     *
     * @param rows
     *            The number of rows for the text area
     * @param cols
     *            The number of columns for the text area
     * @deprecated use {@link #getInstance(int, int)} instead
     */
    @Deprecated
    public JSyntaxTextArea(int rows, int cols) {
        this(rows, cols, false);
    }

    /**
     * Creates the default syntax highlighting text area. The following are set:
     * <ul>
     * <li>setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA)</li>
     * <li>setCodeFoldingEnabled(true)</li>
     * <li>setAntiAliasingEnabled(true)</li>
     * <li>setLineWrap(true)</li>
     * <li>setWrapStyleWord(true)</li>
     * </ul>
     *
     * @param rows
     *            The number of rows for the text area
     * @param cols
     *            The number of columns for the text area
     * @param disableUndo
     *            true to disable undo manager, defaults to false
     * @deprecated use {@link #getInstance(int, int, boolean)} instead
     */
    @Deprecated
    public JSyntaxTextArea(int rows, int cols, boolean disableUndo) {
        super(rows, cols);
        super.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA);
        super.setCodeFoldingEnabled(CODE_FOLDING);
        super.setAntiAliasingEnabled(true);
        super.setLineWrap(LINE_WRAP);
        super.setWrapStyleWord(WRAP_STYLE_WORD);
        this.disableUndo = disableUndo;
        Font configuredFont = configuredFont();
        if (configuredFont != null) {
            setFont(configuredFont);
            if (log.isDebugEnabled()) {
                log.debug("Font is set to: {}", getFont());
            }
        }
        unscaledFont = getFont();
        if(disableUndo) {
            TextComponentUI.uninstallUndo(this);
            // We need to do this to force recreation of undoManager which
            // will use the disableUndo otherwise it would always be false
            // See BUG 57440
            discardAllEdits();
        }
    }

    /**
     * Sets the language of the text area.
     *
     * @param language
     *            The language to be set
     */
    public void setLanguage(String language) {
        if(language == null) {
          // TODO: Log a message?
          // But how to find the name of the offending GUI element in the case of a TestBean?
          super.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        } else {
          final String style = languageProperties.getProperty(language);
          if (style == null) {
              super.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
          } else {
              super.setSyntaxEditingStyle(style);
          }
        }
    }

    /**
     * Override UndoManager to allow disabling if feature causes issues
     * See <a href="https://github.com/bobbylight/RSyntaxTextArea/issues/19">Issue 19 on RSyntaxTextArea</a>
     */
    @Override
    protected RUndoManager createUndoManager() {
        RUndoManager undoManager = super.createUndoManager();
        if(disableUndo) {
            undoManager.setLimit(1);
        } else {
            undoManager.setLimit(MAX_UNDOS);
        }
        return undoManager;
    }

    // Default limited to 110K
    private static final int MAX_LINE_SIZE =
            JMeterUtils.getPropDefault("view.results.tree.max_line_size", 110_000); // $NON-NLS-1$

    // Limit the soft wrap to 100K (hard limit divided by 1.1)
    private static final int SOFT_WRAP_LINE_SIZE =
            JMeterUtils.getPropDefault("view.results.tree.soft_wrap_line_size", (int) (MAX_LINE_SIZE / 1.1f)); // $NON-NLS-1$

    private static String wrapLongLines(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        if (SOFT_WRAP_LINE_SIZE > 0 && MAX_LINE_SIZE > 0) {
            StringWrap stringWrap = new StringWrap(SOFT_WRAP_LINE_SIZE, MAX_LINE_SIZE);
            return stringWrap.wrap(input, "\n");
        }
        return input;
    }

    @Override
    public void setText(String t) {
        super.setText(wrapLongLines(t));
    }

    /**
     * Sets initial text resetting undo history
     *
     * @param string
     *            The initial text to be set
     */
    public void setInitialText(String string) {
        try {
            setText(Objects.toString(string, ""));
        } catch (Exception e) {
            log.error("Dubious problem while setting text to {}", string, e);
        }
        discardAllEdits();
    }

    private static Theme loadTheme(Class<?> klass, String name) {
        try {
            return Theme.load(klass.getResourceAsStream(name));
        } catch (IOException e) {
            log.error("Error reading {} for JSyntaxTextArea", name, e);
            return null;
        }
    }
}
