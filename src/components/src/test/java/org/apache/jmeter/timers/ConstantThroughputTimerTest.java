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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.TestJMeterContextService;
import org.apache.jmeter.util.BeanShellInterpreter;
import org.apache.jmeter.util.ScriptingTestElement;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated("testTimer3 asserts the number of threads in the JVM, and any test that runs a JMeterThread changes it")
class ConstantThroughputTimerTest {

    @Test
    void testTimer1() {
        AtomicLong clock = new AtomicLong(1_000_000L);
        ConstantThroughputTimer timer = new ConstantThroughputTimer() {
            private static final long serialVersionUID = 1L;

            @Override
            long currentTimeMillis() {
                return clock.get();
            }
        };
        @SuppressWarnings("deprecation")
        int calcMode = timer.getCalcMode();
        assertEquals(0, calcMode);// Assume this thread only
        assertEquals(ConstantThroughputTimer.Mode.ThisThreadOnly, timer.getMode());// Assume this thread only
        timer.setThroughput(60.0);// 1 per second
        long delay = timer.delay(); // Initialise
        assertEquals(0, delay);

        clock.addAndGet(500);
        assertEquals(500, timer.delay(), "Remaining delay after 500ms at 60/min");

        clock.addAndGet(1500);
        assertEquals(0, timer.delay(), "Behind schedule after 1500ms at 60/min");
    }
    @Test
    void testTimer2() throws Exception {
        ConstantThroughputTimer timer = new ConstantThroughputTimer();
        @SuppressWarnings("deprecation")
        int calcMode = timer.getCalcMode();
        assertEquals(0, calcMode);// Assume this thread only
        timer.setThroughput(60.0);// 1 per second
        assertEquals(1000, timer.calculateCurrentTarget(0)); // Should delay for 1 second
        timer.setThroughput(60000.0);// 1 per milli-second
        assertEquals(1, timer.calculateCurrentTarget(0)); // Should delay for 1 milli-second
        assertEquals(0, timer.delay(), "first delay() using system clock should run immediately");
    }

    @Test
    void testTimer3() throws Exception {
        ConstantThroughputTimer timer = new ConstantThroughputTimer();
        timer.setMode(ConstantThroughputTimer.Mode.AllActiveThreads); //$NON-NLS-1$ - all threads
        @SuppressWarnings("deprecation")
        int calcMode = timer.getCalcMode();
        assertEquals(1, calcMode);// All threads
        assertEquals(ConstantThroughputTimer.Mode.AllActiveThreads, timer.getMode());// All threads
        int added = 0;
        try {
            for (int i = 1; i <= 10; i++) {
                TestJMeterContextService.incrNumberOfThreads();
                added++;
            }
            assertEquals(10, JMeterContextService.getNumberOfThreads());
            timer.setThroughput(600.0);// 10 per second
            assertEquals(1000, timer.calculateCurrentTarget(0)); // Should delay for 1 second
            timer.setThroughput(600000.0);// 10 per milli-second
            assertEquals(1, timer.calculateCurrentTarget(0)); // Should delay for 1 milli-second
            for (int i = 1; i <= 990; i++) {
                TestJMeterContextService.incrNumberOfThreads();
                added++;
            }
            assertEquals(1000, JMeterContextService.getNumberOfThreads());
            timer.setThroughput(60000000.0);// 1000 per milli-second
            assertEquals(1, timer.calculateCurrentTarget(0)); // Should delay for 1 milli-second
        } finally {
            for (int i = 0; i < added; i++) {
                TestJMeterContextService.decrNumberOfThreads();
            }
        }
    }

    @Test
    void testTimerBSH() throws Exception {
        Assumptions.assumeTrue(BeanShellInterpreter.isInterpreterPresent(),
                "BeanShell jar should be on the classpath, otherwise the test makes no sense");
        BeanShellTimer timer = new BeanShellTimer();

        timer.setScript("\"60\"");
        assertEquals(60, timer.delay());

        timer.setScript("60");
        assertEquals(60, timer.delay());

        timer.setScript("5*3*4");
        assertEquals(60, timer.delay());
    }

    @Test
    void testTimerJSR223Timer() throws Exception {
        JSR223Timer timer = new JSR223Timer();
        timer.setScriptLanguage(ScriptingTestElement.DEFAULT_SCRIPT_LANGUAGE);
        timer.setCacheKey(UUID.randomUUID().toString());

        timer.setScript("\"60\"");
        assertEquals(60, timer.delay());

        timer.setScript("60");
        assertEquals(60, timer.delay());

        timer.setScript("5*3*4");
        assertEquals(60, timer.delay());
    }

    @Test
    void testUniformRandomTimer() throws Exception {
        UniformRandomTimer timer = new UniformRandomTimer();
        timer.setDelay("1000");
        timer.setRange(100d);
        long delay = timer.delay();
        assertBetween(1000, 1100, delay);
    }

    private static void assertBetween(long expectedLow, long expectedHigh, long actual) {
        if (actual < expectedLow || actual > expectedHigh) {
            fail(() -> "delay not in expected range: expected " + actual
                    + " to be within " + expectedLow + " and " + expectedHigh);
        }
    }
    @Test
    void testConstantTimer() throws Exception {
        ConstantTimer timer = new ConstantTimer();
        timer.setDelay("1000");
        assertEquals(1000, timer.delay());
    }

    @Test
    void testPoissonRandomTimerRangeHigherThan30() throws Exception {
        PoissonRandomTimer timer = new PoissonRandomTimer();
        timer.setDelay("300");
        timer.setRange(100d);
        long delay = timer.delay();
        assertBetween(356, 457, delay);
    }

    @Test
    void testPoissonRandomTimerRangeLowerThan30() throws Exception {
        PoissonRandomTimer timer = new PoissonRandomTimer();
        timer.setDelay("300");
        timer.setRange(30d);
        long delay = timer.delay();
        assertBetween(305, 362, delay);
    }
}
