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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Limits how many times per second a message is logged, so logging a frequent event does not slow the test down.
 * <p>The instances can be shared between threads. The limit is approximate when several threads log
 * at the moment a second ends: the aim is to keep the logging overhead low rather than to count the messages.</p>
 */
final class LogRateLimiter {
    enum Decision {
        /** The message should be logged. */
        LOG,
        /** The limit has just been exceeded: the message should be replaced with a notice that messages are skipped. */
        LIMIT_REACHED,
        /** The message should be skipped. */
        SKIP
    }

    private static final long SECOND_NANOS = TimeUnit.SECONDS.toNanos(1);

    private final long maxPerSecond;
    private final LongSupplier nanoTime;
    private final AtomicLong secondStart;
    private final AtomicLong messagesInSecond = new AtomicLong();

    /**
     * Creates a limiter.
     * @param maxPerSecond maximum number of messages to log per second, zero or a negative value means no limit
     */
    LogRateLimiter(long maxPerSecond) {
        this(maxPerSecond, System::nanoTime);
    }

    /**
     * Creates a limiter with a custom clock, which is useful for tests.
     * @param maxPerSecond maximum number of messages to log per second, zero or a negative value means no limit
     * @param nanoTime source of the current time in nanoseconds, like {@link System#nanoTime()}
     */
    LogRateLimiter(long maxPerSecond, LongSupplier nanoTime) {
        this.maxPerSecond = maxPerSecond;
        this.nanoTime = nanoTime;
        this.secondStart = new AtomicLong(nanoTime.getAsLong());
    }

    /**
     * Decides what to do with the next message.
     * @return whether the message should be logged, replaced with a notice, or skipped
     */
    Decision next() {
        if (maxPerSecond <= 0) {
            return Decision.LOG;
        }
        long now = nanoTime.getAsLong();
        long start = secondStart.get();
        if (now - start >= SECOND_NANOS && secondStart.compareAndSet(start, now)) {
            messagesInSecond.set(0);
        }
        long messages = messagesInSecond.incrementAndGet();
        if (messages <= maxPerSecond) {
            return Decision.LOG;
        }
        return messages == maxPerSecond + 1 ? Decision.LIMIT_REACHED : Decision.SKIP;
    }
}
