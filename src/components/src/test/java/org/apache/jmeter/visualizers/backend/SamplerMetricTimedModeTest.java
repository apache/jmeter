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

package org.apache.jmeter.visualizers.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;

import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class SamplerMetricTimedModeTest {

    private static final int DEFAULT_ELAPSED_TIME = 1_000;
    // Shared by parents and sub results, so elapsed times don't depend on how fast the test runs
    private static final long TIMESTAMP = System.currentTimeMillis();

    @BeforeEach
    @SuppressWarnings("deprecation")
    public void initMode() throws Exception {
        SamplerMetric.setDefaultWindowMode(WindowMode.TIMED);
    }

    @Test
    public void checkResetOkAndAllStats() throws Exception {

        SamplerMetric metric = new SamplerMetric();

        metric.add(createSampleResult(true));
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getOkMaxTime(), "Before reset  ok.max");
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getAllMaxTime(), "Before reset all.max");
        assertEquals(1, metric.getHits(), "Before reset hits");
        assertEquals(1000, metric.getSentBytes(), "Before reset sent bytes");
        assertEquals(2000, metric.getReceivedBytes(), "Before reset received bytes");

        metric.resetForTimeInterval();

        assertEquals(Double.NaN, metric.getOkMaxTime(), "After reset in TIMED mode ok.max");
        assertEquals(Double.NaN, metric.getAllMaxTime(), "After reset in TIMED mode all.max");
        assertEquals(0, metric.getHits(), "After reset hits");
        assertEquals(0, metric.getSentBytes(), "After reset sent bytes");
        assertEquals(0, metric.getReceivedBytes(), "After reset received bytes");
    }

    @Test
    public void checkResetKoAndAllStats() throws Exception {

        SamplerMetric metric = new SamplerMetric();
        metric.add(createSampleResult(false));
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getKoMaxTime(), "Before reset  ko.max");
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getAllMaxTime(), "Before reset all.max");
        assertEquals(1, metric.getFailures(), "Before reset failure");
        assertEquals(1000, metric.getSentBytes(), "Before reset sent bytes");
        assertEquals(2000, metric.getReceivedBytes(), "Before reset received bytes");

        metric.resetForTimeInterval();

        assertEquals(Double.NaN, metric.getKoMaxTime(), "After reset in TIMED mode  ko.max");
        assertEquals(Double.NaN, metric.getAllMaxTime(), "After reset in TIMED mode all.max");
        assertEquals(0, metric.getFailures(), "After reset failure");
        assertEquals(0, metric.getSentBytes(), "After reset sent bytes");
        assertEquals(0, metric.getReceivedBytes(), "After reset received bytes");
    }

    private static SampleResult createSampleResult(boolean success) {
        SampleResult result = new SampleResult(TIMESTAMP, DEFAULT_ELAPSED_TIME);
        result.setSuccessful(success);
        result.setSampleCount(1);
        result.setErrorCount(success ? 0 : 1);
        result.setSentBytes(1000);
        result.setBytes(2000L);
        return result;
    }

    private static SampleResult createSampleResultWithSubresults(boolean success) {
        SampleResult result = new SampleResult(TIMESTAMP, DEFAULT_ELAPSED_TIME);
        result.setSampleCount(1);
        result.setErrorCount(success ? 0 : 1);
        result.setSuccessful(success);
        result.addSubResult(createSampleResult(success));
        result.addSubResult(createSampleResult(success));
        result.setEndTime(Arrays.stream(result.getSubResults()).mapToLong(SampleResult::getEndTime).max().orElse(0));
        result.setBytes(Arrays.stream(result.getSubResults()).mapToLong(SampleResult::getBytesAsLong).sum());
        result.setSentBytes(Arrays.stream(result.getSubResults()).mapToLong(SampleResult::getSentBytes).sum());
        result.setSampleType(SampleResult.SampleType.TRANSACTION);
        result.setResponseMessage("Custom transaction response");
        return result;
    }

    @Test
    public void checkAddCumulatedOk() throws Exception {
        SamplerMetric metric = new SamplerMetric();
        SampleResult sample = createSampleResultWithSubresults(true);
        assertEquals(
          SampleResult.SampleType.TRANSACTION,
          sample.getSampleType()
        );
        metric.addCumulated(sample);
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getOkMaxTime(), "Before reset  ok.max");
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getAllMaxTime(), "Before reset all.max");
        assertEquals(2, metric.getHits(), "Before reset hits");
        assertEquals(2000, metric.getSentBytes(), "Before reset sent bytes");
        assertEquals(4000, metric.getReceivedBytes(), "Before reset received bytes");

        metric.resetForTimeInterval();

        assertEquals(Double.NaN, metric.getOkMaxTime(), "After reset in TIMED mode ok.max");
        assertEquals(Double.NaN, metric.getAllMaxTime(), "After reset in TIMED mode all.max");
        assertEquals(0, metric.getHits(), "After reset hits");
        assertEquals(0, metric.getSentBytes(), "After reset sent bytes");
        assertEquals(0, metric.getReceivedBytes(), "After reset received bytes");
    }

    @Test
    public void checkAddCumulatedKo() throws Exception {
        SamplerMetric metric = new SamplerMetric();
        SampleResult sample = createSampleResultWithSubresults(false);
        assertEquals(
          SampleResult.SampleType.TRANSACTION,
          sample.getSampleType()
        );
        metric.addCumulated(sample);
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getKoMaxTime(), "Before reset  ko.max");
        assertEquals(DEFAULT_ELAPSED_TIME, metric.getAllMaxTime(), "Before reset all.max");
        assertEquals(1, metric.getFailures(), "Before reset failures");
        assertEquals(2000, metric.getSentBytes(), "Before reset sent bytes");
        assertEquals(4000, metric.getReceivedBytes(), "Before reset received bytes");

        metric.resetForTimeInterval();

        assertEquals(Double.NaN, metric.getKoMaxTime(), "After reset in TIMED mode ko.max");
        assertEquals(Double.NaN, metric.getAllMaxTime(), "After reset in TIMED mode all.max");
        assertEquals(0, metric.getFailures(), "After reset failures");
        assertEquals(0, metric.getSentBytes(), "After reset sent bytes");
        assertEquals(0, metric.getReceivedBytes(), "After reset received bytes");
    }

    @Test
    public void checkAddCumulatedTransactionWithoutSubresults() {
      SamplerMetric metric = new SamplerMetric();

      SampleResult sample = createSampleResult(true);
      sample.setSampleType(SampleResult.SampleType.TRANSACTION);
      sample.setResponseMessage("Custom transaction response");

      metric.addCumulated(sample);

      assertEquals(0, metric.getHits());
      assertEquals(0, metric.getSentBytes());
      assertEquals(0, metric.getReceivedBytes());
    }

}
