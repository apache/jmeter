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

import java.awt.Frame;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowStateListener;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.apiguardian.api.API;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@API(status = API.Status.INTERNAL, since = "6.0")
public final class MainFrameState {

    private static final Logger log = LoggerFactory.getLogger(MainFrameState.class);

    private static final String X_KEY = "main_frame.x"; //$NON-NLS-1$
    private static final String Y_KEY = "main_frame.y"; //$NON-NLS-1$
    private static final String WIDTH_KEY = "main_frame.width"; //$NON-NLS-1$
    private static final String HEIGHT_KEY = "main_frame.height"; //$NON-NLS-1$
    private static final String MAXIMIZED_KEY = "main_frame.maximized"; //$NON-NLS-1$
    private static final String NORMAL_BOUNDS_PROPERTY = "JMeter.mainFrame.normalBounds"; //$NON-NLS-1$

    private MainFrameState() {
    }

    static Rectangle fitToScreens(Rectangle saved, List<Rectangle> screens) {
        if (saved == null || saved.width <= 0 || saved.height <= 0) {
            return null;
        }
        long savedArea = (long) saved.width * saved.height;
        for (Rectangle screen : screens) {
            Rectangle intersection = saved.intersection(screen);
            long intersectionArea = (long) Math.max(0, intersection.width) * Math.max(0, intersection.height);
            if (intersectionArea * 2 >= savedArea) {
                return saved;
            }
        }
        return null;
    }

    static void write(Preferences prefs, Rectangle normalBounds, boolean maximized) {
        prefs.putInt(X_KEY, normalBounds.x);
        prefs.putInt(Y_KEY, normalBounds.y);
        prefs.putInt(WIDTH_KEY, normalBounds.width);
        prefs.putInt(HEIGHT_KEY, normalBounds.height);
        prefs.putBoolean(MAXIMIZED_KEY, maximized);
    }

    static Rectangle readBounds(Preferences prefs) {
        String x = prefs.get(X_KEY, null);
        String y = prefs.get(Y_KEY, null);
        String width = prefs.get(WIDTH_KEY, null);
        String height = prefs.get(HEIGHT_KEY, null);
        if (x == null || y == null || width == null || height == null) {
            return null;
        }
        try {
            return new Rectangle(
                    Integer.parseInt(x),
                    Integer.parseInt(y),
                    Integer.parseInt(width),
                    Integer.parseInt(height)
            );
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static boolean readMaximized(Preferences prefs) {
        return prefs.getBoolean(MAXIMIZED_KEY, false);
    }

    public static boolean restore(JFrame frame) {
        Rectangle saved;
        boolean maximized;
        try {
            Preferences prefs = Preferences.userNodeForPackage(MainFrameState.class);
            saved = readBounds(prefs);
            maximized = readMaximized(prefs);
        } catch (SecurityException | IllegalStateException e) {
            log.warn("Could not restore main window state from preferences", e);
            return false;
        }
        List<Rectangle> screens = new ArrayList<>();
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            screens.add(device.getDefaultConfiguration().getBounds());
        }
        Rectangle bounds = fitToScreens(saved, screens);
        if (bounds == null) {
            return false;
        }
        frame.setBounds(bounds);
        if (maximized) {
            Rectangle restoredBounds = new Rectangle(bounds);
            frame.addWindowStateListener(new WindowAdapter() {
                @Override
                public void windowStateChanged(WindowEvent event) {
                    if ((event.getOldState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH
                            && (event.getNewState() & Frame.MAXIMIZED_BOTH) == 0) {
                        frame.removeWindowStateListener(this);
                        SwingUtilities.invokeLater(() -> frame.setBounds(restoredBounds));
                    }
                }
            });
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowOpened(WindowEvent event) {
                    frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
                    frame.removeWindowListener(this);
                }
            });
        }
        return true;
    }

    public static void track(JFrame frame) {
        rememberNormalBounds(frame);
        frame.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                rememberNormalBounds(frame);
            }

            @Override
            public void componentMoved(ComponentEvent event) {
                rememberNormalBounds(frame);
            }
        });
    }

    public static void save(JFrame frame) {
        if (frame == null) {
            return;
        }
        try {
            Preferences prefs = Preferences.userNodeForPackage(MainFrameState.class);
            write(prefs, frame);
            prefs.flush();
        } catch (BackingStoreException | SecurityException | IllegalStateException e) {
            log.warn("Could not save main window state to preferences", e);
        }
    }

    static void write(Preferences prefs, JFrame frame) {
        int state = frame.getExtendedState();
        boolean maximized = (state & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        Rectangle bounds = frame.getBounds();
        if (state != Frame.NORMAL) {
            Object normalBounds = frame.getRootPane().getClientProperty(NORMAL_BOUNDS_PROPERTY);
            if (normalBounds instanceof Rectangle rectangle) {
                bounds = rectangle;
            }
        }
        write(prefs, bounds, maximized);
    }

    private static void rememberNormalBounds(JFrame frame) {
        if (frame.getExtendedState() == Frame.NORMAL) {
            frame.getRootPane().putClientProperty(NORMAL_BOUNDS_PROPERTY, frame.getBounds());
        }
    }
}
