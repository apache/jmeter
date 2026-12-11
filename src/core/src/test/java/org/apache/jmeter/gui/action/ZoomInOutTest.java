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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ZoomInOutTest {
    @Test
    void resetRestoresDefaultScaleAfterZoomIn() {
        float zoomed = ZoomInOut.computeScale(ActionNames.ZOOM_IN,
                ZoomInOut.computeScale(ActionNames.ZOOM_IN, 1.0f));
        assertTrue(zoomed > 1.0f, () -> "zoom in should increase the scale, got " + zoomed);
        assertEquals(1.0f, ZoomInOut.computeScale(ActionNames.ZOOM_RESET, zoomed));
    }

    @Test
    void resetRestoresDefaultScaleAfterZoomOut() {
        float zoomed = ZoomInOut.computeScale(ActionNames.ZOOM_OUT, 1.0f);
        assertTrue(zoomed < 1.0f, () -> "zoom out should decrease the scale, got " + zoomed);
        assertEquals(1.0f, ZoomInOut.computeScale(ActionNames.ZOOM_RESET, zoomed));
    }

    @Test
    void resetIsRegisteredAsAction() {
        assertTrue(new ZoomInOut().getActionNames().contains(ActionNames.ZOOM_RESET));
    }
}
