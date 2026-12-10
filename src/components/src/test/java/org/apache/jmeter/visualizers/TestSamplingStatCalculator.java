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

package org.apache.jmeter.visualizers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class TestSamplingStatCalculator {

    private SamplingStatCalculator ssc;
    @BeforeEach
    public void setUp(){
        ssc = new SamplingStatCalculator("JUnit");
    }

    @Test
    public void testGetCurrentSample() {
        assertNotNull(ssc.getCurrentSample()); // probably needed to avoid NPEs with GUIs
    }

    @Test
    public void testGetAvgPageBytes() {
        SampleResult res = new SampleResult();
        assertEquals(0, ssc.getAvgPageBytes(), 0);
        res.setResponseData("abcdef", "UTF-8");
        ssc.addSample(res);
        res.setResponseData("abcde", "UTF-8");
        ssc.addSample(res);
        res.setResponseData("abcd", "UTF-8");
        ssc.addSample(res);
        assertEquals(5, ssc.getAvgPageBytes(), 0);
    }

    @Test
    public void testMedian() {
        SampleResult res1 = new SampleResult(1000L, 10L);
        Sample s1 = ssc.addSample(res1);
        assertEquals(10L, s1.getMedian());
        assertEquals(10L, s1.getDistributionLine());

        SampleResult res2 = new SampleResult(1020L, 30L);
        Sample s2 = ssc.addSample(res2);

        SampleResult res3 = new SampleResult(1060L, 20L);
        Sample s3 = ssc.addSample(res3);

        assertEquals(20L, s3.getMedian());
        assertEquals(20L, s3.getDistributionLine());
        assertEquals(20L, ssc.getCurrentSample().getMedian());
        assertEquals(20L, ssc.getMedian().longValue());
    }

    @Test
    public void testSampleSerialization() throws Exception {
        SampleResult res = new SampleResult(1000L, 42L);
        Sample original = ssc.addSample(res);
        // Serialize the sample and check the median survives the round-trip
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(baos)) {
            oos.writeObject(original);
        }
        Sample deserialized;
        try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(
                new java.io.ByteArrayInputStream(baos.toByteArray()))) {
            deserialized = (Sample) ois.readObject();
        }
        assertEquals(42L, deserialized.getMedian());
        assertEquals(42L, deserialized.getDistributionLine());
    }

    private Sample add(long elapsed) {
        return ssc.addSample(new SampleResult(1000L, elapsed));
    }

    @Test
    public void testMedianAndPercentPointEmptyCalculator() {
        assertEquals(0L, ssc.getMedian().longValue());
        assertEquals(0L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(0L, ssc.getCurrentSample().getMedian());
        assertEquals(0L, ssc.getCurrentSample().getDistributionLine());
    }

    @Test
    public void testMedianAndPercentPointSingleSample() {
        Sample s = add(7L);
        assertEquals(7L, ssc.getMedian().longValue());
        assertEquals(7L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(7L, s.getMedian());
        assertEquals(7L, s.getDistributionLine());
        assertEquals(7L, s.getAverage());
        assertEquals(0L, s.getDeviation());
    }

    @Test
    public void testMedianAndPercentPointAfterSamplesAdded() {
        add(30L);
        add(10L);
        Sample s = add(20L);
        assertEquals(20L, ssc.getMedian().longValue());
        assertEquals(20L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(20L, s.getMedian());
        assertEquals(20L, s.getDistributionLine());
    }

    @Test
    public void testSampleKeepsHistoricalMedian() {
        add(10L);
        add(20L);
        Sample first = add(30L);
        assertEquals(20L, first.getMedian());
        assertEquals(20L, ssc.getMedian().longValue());

        add(40L);
        Sample second = add(50L);
        assertEquals(30L, ssc.getMedian().longValue());
        assertEquals(30L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(30L, second.getMedian());
        assertEquals(30L, second.getDistributionLine());
        // a Sample keeps the median from when it was added, even after more samples arrive
        assertEquals(20L, first.getMedian());
        assertEquals(20L, first.getDistributionLine());

        add(60L);
        add(70L);
        assertEquals(40L, ssc.getMedian().longValue());
        assertEquals(40L, ssc.getCurrentSample().getMedian());
    }

    @Test
    public void testCachedSamplesKeepHistoricalMedian() {
        // Graph Results stores every Sample and reads the median on repaint,
        // so a stored Sample must keep the median from when it was added
        CachingStatCalculator calc = new CachingStatCalculator("JUnit");
        calc.addSample(new SampleResult(1000L, 10L));
        calc.addSample(new SampleResult(1020L, 20L));
        Sample third = calc.addSample(new SampleResult(1040L, 30L));
        assertEquals(20L, third.getMedian());
        calc.addSample(new SampleResult(1060L, 40L));
        calc.addSample(new SampleResult(1080L, 50L));
        assertEquals(30L, calc.getMedian().longValue());
        assertEquals(30L, calc.getCurrentSample().getMedian());
        assertEquals(20L, calc.getSample(2).getMedian());
        assertEquals(20L, calc.getSample(2).getDistributionLine());
    }

    @Test
    public void testUpdateStatisticsDoesNotBuildSample() {
        ssc.updateStatistics(new SampleResult(1000L, 10L));
        ssc.updateStatistics(new SampleResult(1020L, 30L));
        ssc.updateStatistics(new SampleResult(1060L, 20L));
        assertEquals(3L, ssc.getCount());
        assertEquals(20L, ssc.getMedian().longValue());
        assertEquals(20L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(20L, ssc.getMeanAsNumber().longValue());
        // no Sample was built: the current sample is still the initial empty one
        assertEquals(0L, ssc.getCurrentSample().getCount());
        assertEquals(0L, ssc.getCurrentSample().getMedian());
    }

    @Test
    public void testUpdateStatisticsKeepsRateAndErrorPercentage() {
        SampleResult ok = new SampleResult(1000L, 10L);
        ok.setSuccessful(true);
        ssc.updateStatistics(ok);
        SampleResult err = new SampleResult(1020L, 30L);
        err.setSuccessful(false);
        ssc.updateStatistics(err);
        assertEquals(2L, ssc.getCount());
        assertEquals(1L, ssc.getErrorCount());
        assertEquals(0.5, ssc.getErrorPercentage(), 0.0);
        // SampleResult(stamp, elapsed) treats stamp as the end time:
        // samples end at 1000 and 1020, both start at 990
        assertEquals(30L, ssc.getElapsed());
        assertEquals(2000.0 / 30.0, ssc.getRate(), 1e-9);
    }

    @Test
    public void testMeanAndStandardDeviationUnaffected() {
        long[] values = {12L, 5L, 40L, 7L, 19L, 3L};
        org.apache.jorphan.math.StatCalculatorLong reference = new org.apache.jorphan.math.StatCalculatorLong();
        Sample last = null;
        for (long v : values) {
            last = add(v);
            reference.addValue(v);
            assertEquals(reference.getMean(), ssc.getMean(), 1e-9);
            assertEquals(reference.getStandardDeviation(), ssc.getStandardDeviation(), 1e-9);
            assertEquals((long) reference.getMean(), last.getAverage());
            assertEquals((long) reference.getStandardDeviation(), last.getDeviation());
        }
        // reading the median must not alter mean or deviation
        double mean = ssc.getMean();
        double sd = ssc.getStandardDeviation();
        last.getMedian();
        ssc.getMedian();
        ssc.getPercentPoint(0.5);
        assertEquals(mean, ssc.getMean(), 0.0);
        assertEquals(sd, ssc.getStandardDeviation(), 0.0);
        assertEquals(reference.getMedian().longValue(), last.getMedian());
    }

    @Test
    public void testConcurrentWritersAndReaders() throws Exception {
        final int writerCount = 20;
        final int readerCount = 4;
        final int loopsPerWriter = 100;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch writersFinished = new CountDownLatch(writerCount);
        AtomicBoolean writersDone = new AtomicBoolean(false);
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();
        List<Thread> threads = new ArrayList<>(writerCount + readerCount);

        for (int w = 0; w < writerCount; w++) {
            Thread writer = new Thread(() -> {
                try {
                    startLatch.await();
                    for (int i = 1; i <= loopsPerWriter; i++) {
                        Sample s = add(i * 10L);
                        if (i % 10 == 0) {
                            s.getMedian();
                        }
                    }
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    writersFinished.countDown();
                }
            }, "writer-" + w);
            threads.add(writer);
            writer.start();
        }

        for (int r = 0; r < readerCount; r++) {
            Thread reader = new Thread(() -> {
                try {
                    startLatch.await();
                    while (!writersDone.get()) {
                        ssc.getMedian();
                        ssc.getPercentPoint(0.5);
                        ssc.getPercentPoint(0.90);
                        ssc.getPercentPoint(0.95);
                        ssc.getPercentPoint(0.99);
                        Sample current = ssc.getCurrentSample();
                        current.getMedian();
                        current.getDistributionLine();
                    }
                } catch (Throwable t) {
                    errors.add(t);
                }
            }, "reader-" + r);
            threads.add(reader);
            reader.start();
        }

        startLatch.countDown();
        assertTrue(writersFinished.await(30, TimeUnit.SECONDS), "Writers did not finish in time");
        writersDone.set(true);
        for (Thread t : threads) {
            t.join(5000);
        }

        assertTrue(errors.isEmpty(), () -> "Unexpected concurrency errors: " + errors);
        assertEquals((long) writerCount * loopsPerWriter, ssc.getCount());
        assertEquals(500L, ssc.getMedian().longValue());
        assertEquals(500L, ssc.getPercentPoint(0.5).longValue());
        assertEquals(900L, ssc.getPercentPoint(0.90).longValue());
        assertEquals(950L, ssc.getPercentPoint(0.95).longValue());
        assertEquals(990L, ssc.getPercentPoint(0.99).longValue());
        assertEquals(500L, ssc.getCurrentSample().getMedian());
        assertEquals(500L, ssc.getCurrentSample().getDistributionLine());
    }
}
