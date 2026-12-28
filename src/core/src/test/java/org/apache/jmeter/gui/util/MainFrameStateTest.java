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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ComponentEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class MainFrameStateTest {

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
        }

        @Override
        protected void flushSpi() {
        }
    }

    private Preferences prefs;

    @BeforeEach
    public void setUp() {
        prefs = new InMemoryPreferences();
    }

    @Test
    public void testFullyOnOneScreen() {
        Rectangle saved = new Rectangle(100, 100, 800, 600);
        List<Rectangle> screens = List.of(new Rectangle(0, 0, 1920, 1080));

        assertSame(saved, MainFrameState.fitToScreens(saved, screens));
    }

    @Test
    public void testEntirelyOffAllScreens() {
        Rectangle saved = new Rectangle(2000, 100, 800, 600);
        List<Rectangle> screens = List.of(new Rectangle(0, 0, 1920, 1080));

        assertNull(MainFrameState.fitToScreens(saved, screens));
    }

    @Test
    public void testHalfAreaThreshold() {
        List<Rectangle> screens = List.of(new Rectangle(0, 0, 1920, 1080));
        Rectangle sixtyPercentVisible = new Rectangle(1320, 0, 1000, 500);
        Rectangle fortyPercentVisible = new Rectangle(1520, 0, 1000, 500);

        assertSame(sixtyPercentVisible, MainFrameState.fitToScreens(sixtyPercentVisible, screens));
        assertNull(MainFrameState.fitToScreens(fortyPercentVisible, screens));
    }

    @Test
    public void testSpanningScreens() {
        Rectangle saved = new Rectangle(1000, 100, 2000, 500);
        List<Rectangle> screens = List.of(
                new Rectangle(0, 0, 1920, 1080),
                new Rectangle(1920, 0, 1920, 1080)
        );

        assertSame(saved, MainFrameState.fitToScreens(saved, screens));
    }

    @Test
    public void testNullAndInvalidBounds() {
        List<Rectangle> screens = List.of(new Rectangle(0, 0, 1920, 1080));

        assertNull(MainFrameState.fitToScreens(null, screens));
        assertNull(MainFrameState.fitToScreens(new Rectangle(0, 0, 0, 100), screens));
        assertNull(MainFrameState.fitToScreens(new Rectangle(0, 0, 100, 0), screens));
    }

    @Test
    public void testPreferencesRoundTrip() {
        assertNull(MainFrameState.readBounds(prefs));
        assertFalse(MainFrameState.readMaximized(prefs));

        Rectangle bounds = new Rectangle(50, 50, 1000, 700);
        MainFrameState.write(prefs, bounds, true);

        assertEquals(bounds, MainFrameState.readBounds(prefs));
        assertTrue(MainFrameState.readMaximized(prefs));
    }

    @Test
    public void testIconifiedFrameKeepsNormalBounds() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            class TestFrame extends JFrame {
                private int state = Frame.NORMAL;

                @Override
                public int getExtendedState() {
                    return state;
                }
            }
            TestFrame frame = new TestFrame();
            try {
                Rectangle bounds = new Rectangle(50, 50, 1000, 700);
                frame.setBounds(bounds);
                MainFrameState.track(frame);

                frame.state = Frame.ICONIFIED;
                frame.setLocation(-32000, -32000);
                frame.dispatchEvent(new ComponentEvent(frame, ComponentEvent.COMPONENT_MOVED));

                MainFrameState.write(prefs, frame);
                assertEquals(bounds, MainFrameState.readBounds(prefs));
                assertFalse(MainFrameState.readMaximized(prefs));
            } finally {
                frame.dispose();
            }
        });
    }
}
