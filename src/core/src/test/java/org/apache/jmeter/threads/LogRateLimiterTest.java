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

package org.apache.jmeter.threads;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.jmeter.threads.LogRateLimiter.Decision;
import org.junit.jupiter.api.Test;

class LogRateLimiterTest {
    private final AtomicLong nanoTime = new AtomicLong(TimeUnit.HOURS.toNanos(1));

    private LogRateLimiter limiter(long maxPerSecond) {
        return new LogRateLimiter(maxPerSecond, nanoTime::get);
    }

    private void advanceTime(long millis) {
        nanoTime.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis));
    }

    @Test
    void logsMessagesUpToTheLimit() {
        LogRateLimiter limiter = limiter(3);
        for (int i = 1; i <= 3; i++) {
            assertEquals(Decision.LOG, limiter.next(), "message #" + i + " is within the limit of 3 per second");
        }
    }

    @Test
    void reportsTheLimitOnceAndSkipsTheRestOfTheSecond() {
        LogRateLimiter limiter = limiter(2);
        limiter.next();
        limiter.next();
        assertEquals(Decision.LIMIT_REACHED, limiter.next(), "message #3 is the first one over the limit of 2 per second");
        assertEquals(Decision.SKIP, limiter.next(), "message #4 is over the limit, and the limit has been reported already");
        advanceTime(999);
        assertEquals(Decision.SKIP, limiter.next(), "message #5 comes 999 ms after the first one, so the second is not over yet");
    }

    @Test
    void logsAgainWhenTheNextSecondStarts() {
        LogRateLimiter limiter = limiter(1);
        assertEquals(Decision.LOG, limiter.next(), "message #1 is within the limit of 1 per second");
        assertEquals(Decision.LIMIT_REACHED, limiter.next(), "message #2 is over the limit");
        advanceTime(1000);
        assertEquals(Decision.LOG, limiter.next(), "message #3 comes a second later, so it is within the limit");
        assertEquals(Decision.LIMIT_REACHED, limiter.next(), "message #4 is over the limit of the new second");
    }

    @Test
    void neverSkipsWhenTheLimitIsNotPositive() {
        for (long maxPerSecond : new long[]{0, -1}) {
            LogRateLimiter limiter = limiter(maxPerSecond);
            for (int i = 1; i <= 1000; i++) {
                assertEquals(Decision.LOG, limiter.next(), "message #" + i + " should be logged when the limit is " + maxPerSecond);
            }
        }
    }

    @Test
    void limitsMessagesOfConcurrentThreads() throws Exception {
        final int maxPerSecond = 100;
        final int threads = 8;
        final int messagesPerThread = 1000;
        // The time does not move, so all the messages belong to the same second
        LogRateLimiter limiter = limiter(maxPerSecond);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<int[]>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    int[] decisions = new int[Decision.values().length];
                    for (int j = 0; j < messagesPerThread; j++) {
                        decisions[limiter.next().ordinal()]++;
                    }
                    return decisions;
                });
            }
            int[] total = new int[Decision.values().length];
            for (Future<int[]> future : executor.invokeAll(tasks)) {
                int[] decisions = future.get();
                for (int i = 0; i < total.length; i++) {
                    total[i] += decisions[i];
                }
            }
            assertEquals(maxPerSecond, total[Decision.LOG.ordinal()], "number of logged messages");
            assertEquals(1, total[Decision.LIMIT_REACHED.ordinal()], "the limit should be reported once");
            assertEquals(threads * messagesPerThread - maxPerSecond - 1, total[Decision.SKIP.ordinal()],
                    "number of skipped messages");
        } finally {
            executor.shutdownNow();
        }
    }
}
