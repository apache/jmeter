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

package org.apache.jmeter.gui.action;

import java.awt.event.ActionEvent;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.prefs.Preferences;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.auto.service.AutoService;

/**
 * Zoom IN/OUT/RESET with user preference persistence and property configuration.
 * @since 3.2
 */
@AutoService(Command.class)
public class ZoomInOut extends AbstractAction {
    private static final Logger log = LoggerFactory.getLogger(ZoomInOut.class);

    public static final String ZOOM_LEVEL_PROPERTY = "jmeter.gui.zoom.level"; // $NON-NLS-1$

    static final String USER_PREFS_KEY = "zoom.level"; // $NON-NLS-1$

    static final float DEFAULT_ZOOM_SCALE = 1.1f;
    static final float DEFAULT_ZOOM_LEVEL = 1.0f;
    static final float MIN_ZOOM_LEVEL = 0.25f;
    static final float MAX_ZOOM_LEVEL = 4.0f;

    private static final Preferences PREFS = Preferences.userNodeForPackage(ZoomInOut.class);

    private static final Set<String> commands = new HashSet<>();

    static {
        commands.add(ActionNames.ZOOM_IN);
        commands.add(ActionNames.ZOOM_OUT);
        commands.add(ActionNames.ZOOM_RESET);
    }

    /**
     * Applies the initial zoom level at GUI startup.
     * <p>Precedence:</p>
     * <ol>
     *     <li>{@value #ZOOM_LEVEL_PROPERTY} JMeter property, when explicitly set</li>
     *     <li>Last zoom level stored in user preferences</li>
     *     <li>Fallback to {@link JMeterUtils#applyHiDPIOnFonts()} (or {@code 1.0})</li>
     * </ol>
     */
    public static void applyInitialZoomLevel() {
        applyInitialZoomLevel(PREFS);
    }

    static void applyInitialZoomLevel(Preferences prefs) {
        Optional<Float> initialScale = resolveInitialZoomLevel(prefs);
        if (initialScale.isPresent()) {
            JMeterUIDefaults.INSTANCE.setScale(initialScale.get());
        } else {
            JMeterUtils.applyHiDPIOnFonts();
        }
    }

    static Optional<Float> resolveInitialZoomLevel(Preferences prefs) {
        String configured = JMeterUtils.getProperty(ZOOM_LEVEL_PROPERTY);
        if (configured != null) {
            Optional<Float> parsed = parseZoomLevel(configured, "property " + ZOOM_LEVEL_PROPERTY);
            if (parsed.isPresent()) {
                return parsed;
            }
        }
        String saved = prefs.get(USER_PREFS_KEY, null);
        if (saved != null) {
            return parseZoomLevel(saved, "user preference " + USER_PREFS_KEY);
        }
        return Optional.empty();
    }

    private static Optional<Float> parseZoomLevel(String raw, String source) {
        String trimmed = raw.trim();
        // mutant: equivalent RemoveConditionalMutator_EQUAL_ELSE -- empty string also returns empty via NumberFormatException
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        try {
            float value = Float.parseFloat(trimmed);
            if (!Float.isFinite(value) || value <= 0.0f) {
                log.warn("Ignoring invalid zoom level '{}' from {}", raw, source);
                return Optional.empty();
            }
            return Optional.of(clampZoomLevel(value));
        } catch (NumberFormatException e) {
            log.warn("Ignoring unparseable zoom level '{}' from {}", raw, source);
            return Optional.empty();
        }
    }

    static float clampZoomLevel(float scale) {
        if (!Float.isFinite(scale) || scale <= 0.0f) {
            return DEFAULT_ZOOM_LEVEL;
        }
        return Math.max(MIN_ZOOM_LEVEL, Math.min(MAX_ZOOM_LEVEL, scale));
    }

    private static float getZoomStep() {
        float step = JMeterUtils.getPropDefault("zoom_scale", DEFAULT_ZOOM_SCALE); // $NON-NLS-1$
        if (!Float.isFinite(step) || step <= 0.0f) {
            return DEFAULT_ZOOM_SCALE;
        }
        return step;
    }

    /**
     * Zoom in by one step, persist the new zoom level, and refresh the UI.
     */
    public static void zoomIn() {
        applyAndRefresh(ActionNames.ZOOM_IN, PREFS);
    }

    /**
     * Zoom out by one step, persist the new zoom level, and refresh the UI.
     */
    public static void zoomOut() {
        applyAndRefresh(ActionNames.ZOOM_OUT, PREFS);
    }

    /**
     * Reset zoom to the default level ({@code 1.0}), persist it, and refresh the UI.
     */
    public static void resetZoom() {
        applyAndRefresh(ActionNames.ZOOM_RESET, PREFS);
    }

    private static void applyAndRefresh(String actionCommand, Preferences prefs) {
        applyZoom(actionCommand, prefs);
        if (GuiPackage.getInstance() != null) {
            JMeterUtils.refreshUI();
        }
    }

    static float applyZoom(String actionCommand, Preferences prefs) {
        float scale = JMeterUIDefaults.INSTANCE.getScale();
        float step = getZoomStep();
        if (ActionNames.ZOOM_IN.equals(actionCommand)) {
            scale = clampZoomLevel(scale * step);
        } else if (ActionNames.ZOOM_OUT.equals(actionCommand)) {
            scale = clampZoomLevel(scale / step);
        } else if (ActionNames.ZOOM_RESET.equals(actionCommand)) {
            scale = DEFAULT_ZOOM_LEVEL;
        } else {
            return scale;
        }
        JMeterUIDefaults.INSTANCE.setScale(scale);
        prefs.put(USER_PREFS_KEY, Float.toString(scale));
        return scale;
    }

    /**
     * @see org.apache.jmeter.gui.action.Command#doAction(ActionEvent)
     */
    @Override
    public void doAction(ActionEvent e) {
        applyAndRefresh(e.getActionCommand(), PREFS);
    }

    /**
     * @see org.apache.jmeter.gui.action.Command#getActionNames()
     */
    @Override
    public Set<String> getActionNames() {
        return commands;
    }
}
