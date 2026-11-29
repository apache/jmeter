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

package org.apache.jmeter.timers;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterThread;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.Test;

/**
 * Checks that a {@link SyncTimer} stops waiting in time when not enough threads arrive.
 *
 * <p>The timer holds each thread until a whole group has arrived, then releases them together.
 * These tests set a group size of 2 but send only 1 thread, so the group never fills.
 *
 * <p>The wait must then end at the earlier of two limits:
 * <ul>
 *   <li>the thread's scheduled end time, as set by a Thread Group duration;</li>
 *   <li>the timer's own timeout, if one is set.</li>
 * </ul>
 *
 * <p>Each test sets one limit to 200ms and the other to 20s or leaves it unset.
 * A correct timer stops after about 200ms.
 * The test fails if the wait takes 5s or more, which allows for a slow CI machine.
 * A timer that ignored the 200ms limit would wait 20s or forever, so it would fail.
 */
public class SyncTimerTest {

    private static final long LONG_LIMIT_MS = 20_000L;
    private static final long MAX_DURATION_MS = 5_000L;

    @Test
    public void testTimerWithScheduledEndpoint() {
        long schedulerDuration = 200L;
        setupScheduledThread(schedulerDuration);
        SyncTimer timer = new SyncTimer();
        timer.setGroupSize(2);
        timer.testStarted();
        long duration = timeDelay(timer);
        assertTrue(duration < MAX_DURATION_MS,
            "Calculating delay takes less then " + MAX_DURATION_MS
                + " ms (took: " + duration + " ms)");
    }

    @Test
    public void testTimerWithLongerScheduledEndpointThanTimeoutForTimer() {
        long schedulerDuration = LONG_LIMIT_MS;
        long timerTimeout = 200L;
        setupScheduledThread(schedulerDuration);
        SyncTimer timer = new SyncTimer();
        timer.setGroupSize(2);
        timer.testStarted();
        timer.setTimeoutInMs(timerTimeout);
        long duration = timeDelay(timer);
        assertTrue(duration < MAX_DURATION_MS,
            "Calculating delay takes less then " + MAX_DURATION_MS
                + " ms (took: " + duration + " ms)");
    }

    @Test
    public void testTimerWithShorterScheduledEndpointThanTimeoutForTimer() {
        long schedulerDuration = 200L;
        long timerTimeout = LONG_LIMIT_MS;
        setupScheduledThread(schedulerDuration);
        SyncTimer timer = new SyncTimer();
        timer.setGroupSize(2);
        timer.testStarted();
        timer.setTimeoutInMs(timerTimeout);
        long duration = timeDelay(timer);
        assertTrue(
            duration < MAX_DURATION_MS,
            "Calculating delay takes less then " + MAX_DURATION_MS
                + " ms (took: " + duration + " ms)");
    }

    @Test
    public void testTimerWithInvalidTimeout() {
        long schedulerDuration = 200L;
        long timerTimeout = -1L;
        setupScheduledThread(schedulerDuration);
        SyncTimer timer = new SyncTimer();
        timer.setGroupSize(2);
        timer.testStarted();
        timer.setTimeoutInMs(timerTimeout);
        assertThrows(
            IllegalArgumentException.class,
            timer::delay);
    }

    private static long timeDelay(SyncTimer timer) {
        long start = System.currentTimeMillis();
        timer.delay();
        long duration = System.currentTimeMillis() - start;
        return duration;
    }

    private static void setupScheduledThread(long schedulerDuration) {
        ListedHashTree hashTree = new ListedHashTree();
        hashTree.add(new LoopController());
        JMeterThread thread = new JMeterThread(hashTree, null, null);
        JMeterContextService.getContext().setThread(thread);
        thread.setEndTime(System.currentTimeMillis() + schedulerDuration);
    }

}
