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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;

import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
public class ZoomInOutTest extends JMeterTestCase {

    private float originalScale;
    private String originalZoomLevelProp;
    private String originalZoomScaleProp;
    private Preferences prefs;

    @BeforeEach
    void setUp() {
        originalScale = JMeterUIDefaults.INSTANCE.getScale();
        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        originalZoomLevelProp = JMeterUtils.getProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY);
        originalZoomScaleProp = JMeterUtils.getProperty("zoom_scale");
        JMeterUtils.getJMeterProperties().remove(ZoomInOut.ZOOM_LEVEL_PROPERTY);
        JMeterUtils.getJMeterProperties().remove("zoom_scale");
        prefs = new InMemoryPreferences();
    }

    @AfterEach
    void tearDown() {
        JMeterUIDefaults.INSTANCE.setScale(originalScale);
        restoreProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, originalZoomLevelProp);
        restoreProperty("zoom_scale", originalZoomScaleProp);
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            JMeterUtils.getJMeterProperties().remove(key);
        } else {
            JMeterUtils.setProperty(key, value);
        }
    }

    @Test
    void zoomInOutAndResetUpdateScaleAndPersistPreference() {
        float zoomedIn = ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs);
        assertEquals(1.1f, zoomedIn, 0.0001f);
        assertEquals(1.1f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);
        assertEquals(Float.toString(zoomedIn), prefs.get(ZoomInOut.USER_PREFS_KEY, null));

        float zoomedOut = ZoomInOut.applyZoom(ActionNames.ZOOM_OUT, prefs);
        assertEquals(1.0f, zoomedOut, 0.0001f);
        assertEquals(1.0f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);
        assertEquals(Float.toString(zoomedOut), prefs.get(ZoomInOut.USER_PREFS_KEY, null));

        ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs);
        ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs);
        float reset = ZoomInOut.applyZoom(ActionNames.ZOOM_RESET, prefs);
        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, reset, 0.0001f);
        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);
        assertEquals(Float.toString(ZoomInOut.DEFAULT_ZOOM_LEVEL), prefs.get(ZoomInOut.USER_PREFS_KEY, null));
    }

    @Test
    void zoomIsClampedToValidBounds() {
        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.MAX_ZOOM_LEVEL);
        float atMax = ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs);
        assertEquals(ZoomInOut.MAX_ZOOM_LEVEL, atMax, 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.MIN_ZOOM_LEVEL);
        float atMin = ZoomInOut.applyZoom(ActionNames.ZOOM_OUT, prefs);
        assertEquals(ZoomInOut.MIN_ZOOM_LEVEL, atMin, 0.0001f);

        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, ZoomInOut.clampZoomLevel(Float.NaN), 0.0001f);
        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, ZoomInOut.clampZoomLevel(Float.POSITIVE_INFINITY), 0.0001f);
        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, ZoomInOut.clampZoomLevel(0.0f), 0.0001f);
        assertEquals(ZoomInOut.DEFAULT_ZOOM_LEVEL, ZoomInOut.clampZoomLevel(-2.0f), 0.0001f);
    }

    @Test
    void initialZoomPrefersConfiguredPropertyOverPreference() {
        prefs.put(ZoomInOut.USER_PREFS_KEY, "1.5");
        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "1.3");

        Optional<Float> resolved = ZoomInOut.resolveInitialZoomLevel(prefs);
        assertTrue(resolved.isPresent());
        assertEquals(1.3f, resolved.get(), 0.0001f);
    }

    @Test
    void initialZoomFallsBackToPreferenceWhenPropertyUnset() {
        prefs.put(ZoomInOut.USER_PREFS_KEY, "1.4");

        Optional<Float> resolved = ZoomInOut.resolveInitialZoomLevel(prefs);
        assertTrue(resolved.isPresent());
        assertEquals(1.4f, resolved.get(), 0.0001f);
    }

    @Test
    void initialZoomClampsAndIgnoresInvalidValues() {
        prefs.put(ZoomInOut.USER_PREFS_KEY, "1.25");
        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "   ");
        assertEquals(Optional.of(1.25f), ZoomInOut.resolveInitialZoomLevel(prefs));

        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "not-a-number");
        Optional<Float> fallback = ZoomInOut.resolveInitialZoomLevel(prefs);
        assertTrue(fallback.isPresent());
        assertEquals(1.25f, fallback.get(), 0.0001f);

        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "NaN");
        assertEquals(Optional.of(1.25f), ZoomInOut.resolveInitialZoomLevel(prefs));

        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "Infinity");
        assertEquals(Optional.of(1.25f), ZoomInOut.resolveInitialZoomLevel(prefs));

        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "0.0");
        assertEquals(Optional.of(1.25f), ZoomInOut.resolveInitialZoomLevel(prefs));

        JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "10.0");
        Optional<Float> clamped = ZoomInOut.resolveInitialZoomLevel(prefs);
        assertTrue(clamped.isPresent());
        assertEquals(ZoomInOut.MAX_ZOOM_LEVEL, clamped.get(), 0.0001f);

        JMeterUtils.getJMeterProperties().remove(ZoomInOut.ZOOM_LEVEL_PROPERTY);
        prefs.put(ZoomInOut.USER_PREFS_KEY, "   ");
        assertTrue(ZoomInOut.resolveInitialZoomLevel(prefs).isEmpty());

        prefs.put(ZoomInOut.USER_PREFS_KEY, "-1.0");
        assertTrue(ZoomInOut.resolveInitialZoomLevel(prefs).isEmpty());
    }

    @Test
    void applyInitialZoomLevelAppliesResolvedOrFallsBackToHiDpi() {
        prefs.put(ZoomInOut.USER_PREFS_KEY, "1.6");
        ZoomInOut.applyInitialZoomLevel(prefs);
        assertEquals(1.6f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);

        String originalHiDpiMode = JMeterUtils.getProperty("jmeter.hidpi.mode");
        String originalHiDpiScale = JMeterUtils.getProperty("jmeter.hidpi.scale.factor");
        try {
            JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
            prefs.remove(ZoomInOut.USER_PREFS_KEY);
            JMeterUtils.setProperty("jmeter.hidpi.mode", "true");
            JMeterUtils.setProperty("jmeter.hidpi.scale.factor", "2.0");
            ZoomInOut.applyInitialZoomLevel(prefs);
            assertEquals(2.0f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);
        } finally {
            restoreProperty("jmeter.hidpi.mode", originalHiDpiMode);
            restoreProperty("jmeter.hidpi.scale.factor", originalHiDpiScale);
        }
    }

    @Test
    void customAndInvalidZoomScaleAndUnknownCommand() {
        JMeterUtils.setProperty("zoom_scale", "1.25");
        assertEquals(1.25f, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "1.0");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "0.9");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "0.0");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "-1.0");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "NaN");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        JMeterUIDefaults.INSTANCE.setScale(ZoomInOut.DEFAULT_ZOOM_LEVEL);
        JMeterUtils.setProperty("zoom_scale", "Infinity");
        assertEquals(ZoomInOut.DEFAULT_ZOOM_SCALE, ZoomInOut.applyZoom(ActionNames.ZOOM_IN, prefs), 0.0001f);

        float before = JMeterUIDefaults.INSTANCE.getScale();
        assertEquals(before, ZoomInOut.applyZoom("unknown_command", prefs), 0.0001f);
    }

    @Test
    void publicZoomEntryPointsUpdateScaleAndRestoreCleanly() {
        Preferences realPrefs = Preferences.userNodeForPackage(ZoomInOut.class);
        String originalPref = realPrefs.get(ZoomInOut.USER_PREFS_KEY, null);
        try {
            ZoomInOut.zoomIn();
            assertEquals(1.1f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);

            ZoomInOut.zoomOut();
            assertEquals(1.0f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);

            new ZoomInOut().doAction(new java.awt.event.ActionEvent(this, 0, ActionNames.ZOOM_IN));
            assertEquals(1.1f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);

            ZoomInOut.resetZoom();
            assertEquals(1.0f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);

            JMeterUtils.setProperty(ZoomInOut.ZOOM_LEVEL_PROPERTY, "1.35");
            ZoomInOut.applyInitialZoomLevel();
            assertEquals(1.35f, JMeterUIDefaults.INSTANCE.getScale(), 0.0001f);
        } finally {
            if (originalPref == null) {
                realPrefs.remove(ZoomInOut.USER_PREFS_KEY);
            } else {
                realPrefs.put(ZoomInOut.USER_PREFS_KEY, originalPref);
            }
        }
    }

    @Test
    void actionNamesIncludeZoomInOutAndReset() {
        Set<String> actionNames = new ZoomInOut().getActionNames();
        assertTrue(actionNames.contains(ActionNames.ZOOM_IN));
        assertTrue(actionNames.contains(ActionNames.ZOOM_OUT));
        assertTrue(actionNames.contains(ActionNames.ZOOM_RESET));
    }

    @Test
    void zoomKeyStrokesAreDistinctAndNonConflicting() {
        assertNotNull(KeyStrokes.ZOOM_IN);
        assertNotNull(KeyStrokes.ZOOM_OUT);
        assertNotNull(KeyStrokes.ZOOM_RESET);
        assertNotEquals(KeyStrokes.ZOOM_IN, KeyStrokes.ZOOM_OUT);
        assertNotEquals(KeyStrokes.ZOOM_IN, KeyStrokes.ZOOM_RESET);
        assertNotEquals(KeyStrokes.ZOOM_OUT, KeyStrokes.ZOOM_RESET);
        assertNotEquals(KeyStrokes.ZOOM_OUT, KeyStrokes.COLLAPSE_ALL);
        assertNotEquals(KeyStrokes.ZOOM_IN, KeyStrokes.EXPAND_ALL);
        assertNotEquals(KeyStrokes.ZOOM_RESET, KeyStrokes.CTRL_0);

        int expectedModifiers = java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.ALT_DOWN_MASK;
        assertEquals(expectedModifiers, KeyStrokes.ZOOM_IN.getModifiers() & expectedModifiers);
        assertEquals(expectedModifiers, KeyStrokes.ZOOM_OUT.getModifiers() & expectedModifiers);
        assertEquals(expectedModifiers, KeyStrokes.ZOOM_RESET.getModifiers() & expectedModifiers);
        assertEquals(0, KeyStrokes.ZOOM_IN.getModifiers() & java.awt.event.InputEvent.META_DOWN_MASK);
        assertEquals(0, KeyStrokes.ZOOM_OUT.getModifiers() & java.awt.event.InputEvent.META_DOWN_MASK);
        assertEquals(0, KeyStrokes.ZOOM_RESET.getModifiers() & java.awt.event.InputEvent.META_DOWN_MASK);
    }

    private static final class InMemoryPreferences extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<>();

        InMemoryPreferences() {
            super(null, "");
        }

        @Override
        protected void putSpi(String key, String value) {
            values.put(key, value);
        }

        @Override
        protected String getSpi(String key) {
            return values.get(key);
        }

        @Override
        protected void removeSpi(String key) {
            values.remove(key);
        }

        @Override
        protected void removeNodeSpi() {
            values.clear();
        }

        @Override
        protected String[] keysSpi() {
            return values.keySet().toArray(new String[0]);
        }

        @Override
        protected String[] childrenNamesSpi() {
            return new String[0];
        }

        @Override
        protected AbstractPreferences childSpi(String name) {
            return new InMemoryPreferences();
        }

        @Override
        protected void syncSpi() {
            // no-op
        }

        @Override
        protected void flushSpi() {
            // no-op
        }
    }
}
