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

package org.apache.jmeter.testelement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.engine.PreCompiler;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.reporters.AbstractListenerElement;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.samplers.SampleSaveConfiguration;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterVariables;
import org.apache.jmeter.threads.PostThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jorphan.test.JMeterSerialTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestPlanFunctionExpressionTest extends JMeterTestCase implements JMeterSerialTest {

    private static final String FUNC_MODE_PROP = "test.6058.func_mode";
    private static final String SERIALIZE_PROP = "test.6058.serialize";
    private static final String TEARDOWN_PROP = "test.6058.teardown";

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void functionalModePropertyFunctionEvaluates(boolean expected, @TempDir Path tempDir) throws Exception {
        String prev = JMeterUtils.getProperty(FUNC_MODE_PROP);
        JMeterUtils.setProperty(FUNC_MODE_PROP, Boolean.toString(expected));
        try {
            TestPlan plan = new TestPlan("Test Plan");
            plan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(),
                    "${__P(" + FUNC_MODE_PROP + ")}");

            SampleSaveConfiguration saveConfig = new SampleSaveConfiguration();
            saveConfig.setAsXml(true);
            saveConfig.setResponseData(false);
            saveConfig.setSamplerData(false);

            Path jtlFile = tempDir.resolve("results.xml");
            ResultCollector collector = new ResultCollector();
            collector.setFilename(jtlFile.toString());
            collector.setSaveConfig(saveConfig);

            FunctionalModeCapturingListener listener = new FunctionalModeCapturingListener(saveConfig);

            ThreadGroup threadGroup = createThreadGroup("TG", 1, 1);
            PayloadSampler sampler = new PayloadSampler();
            sampler.setName("Payload");

            ListedHashTree tree = new ListedHashTree();
            HashTree planTree = tree.add(plan);
            planTree.add(collector);
            planTree.add(listener);
            planTree.add(threadGroup).add(sampler);

            StandardJMeterEngine engine = new StandardJMeterEngine();
            engine.configure(tree);
            engine.runTest();
            engine.awaitTermination(Duration.ofSeconds(10));

            assertEquals(1, listener.saveResponseDataValues.size());
            assertEquals(expected, listener.saveResponseDataValues.get(0));
            assertEquals(expected, listener.saveSamplerDataValues.get(0));

            String xml = Files.readString(jtlFile, StandardCharsets.UTF_8);
            assertEquals(expected, xml.contains("<responseData"),
                    "XML should include <responseData> only when __P evaluates to true, was:\n" + xml);
        } finally {
            restoreProperty(FUNC_MODE_PROP, prev);
        }
    }

    @Test
    void serializeAndTearDownPropertyFunctionsEvaluate() throws Exception {
        String prevSerialize = JMeterUtils.getProperty(SERIALIZE_PROP);
        String prevTearDown = JMeterUtils.getProperty(TEARDOWN_PROP);
        JMeterUtils.setProperty(SERIALIZE_PROP, "true");
        JMeterUtils.setProperty(TEARDOWN_PROP, "true");
        try {
            TestPlan plan = new TestPlan("Test Plan");
            plan.setProperty(TestPlanSchema.INSTANCE.getSerializeThreadgroups().getName(),
                    "${__P(" + SERIALIZE_PROP + ")}");
            plan.setProperty(TestPlanSchema.INSTANCE.getTearDownOnShutdown().getName(),
                    "${__P(" + TEARDOWN_PROP + ")}");

            RecordingListener listener = new RecordingListener();

            ThreadGroup tg1 = createThreadGroup("TG1", 1, 1);
            DelaySampler sampler1 = new DelaySampler("tg1", 100L);

            ThreadGroup tg2 = createThreadGroup("TG2", 1, -1);
            StopEngineSampler stopSampler = new StopEngineSampler("tg2");

            PostThreadGroup tearDownGroup = new PostThreadGroup();
            tearDownGroup.setName("TearDown");
            tearDownGroup.setNumThreads(1);
            LoopController tdLoop = new LoopController();
            tdLoop.setLoops(1);
            tdLoop.setContinueForever(false);
            tearDownGroup.setSamplerController(tdLoop);
            PayloadSampler tearDownSampler = new PayloadSampler();
            tearDownSampler.setName("teardown");

            ListedHashTree tree = new ListedHashTree();
            HashTree planTree = tree.add(plan);
            planTree.add(listener);
            planTree.add(tg1).add(sampler1);
            planTree.add(tg2).add(stopSampler);
            planTree.add(tearDownGroup).add(tearDownSampler);

            StandardJMeterEngine engine = new StandardJMeterEngine();
            engine.configure(tree);
            engine.runTest();
            engine.awaitTermination(Duration.ofSeconds(10));

            assertEquals("tg1", listener.labels.get(0));
            assertTrue(listener.results.get(0).getEndTime() <= listener.results.get(1).getStartTime(),
                    "TG1 should finish before TG2 starts when serialize_threadgroups __P evaluates to true");
            assertTrue(listener.labels.contains("teardown"),
                    "PostThreadGroup should execute when tearDown_on_shutdown __P evaluates to true; recorded="
                            + listener.labels);
        } finally {
            restoreProperty(SERIALIZE_PROP, prevSerialize);
            restoreProperty(TEARDOWN_PROP, prevTearDown);
        }
    }

    @Test
    void clientSidePreCompilerEvaluatesPropertyFunction() {
        String prev = JMeterUtils.getProperty(FUNC_MODE_PROP);
        TestPlan prevTestPlan = JMeterContextService.getContext().getTestPlan();
        JMeterVariables prevVars = JMeterContextService.getContext().getVariables();
        JMeterContextService.getContext().setTestPlan(null);
        JMeterContextService.getContext().setVariables(null);
        try {
            TestPlan plan = new TestPlan("Distributed Plan");
            plan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(),
                    "${__P(" + FUNC_MODE_PROP + ")}");

            ListedHashTree tree = new ListedHashTree();
            tree.add(plan);

            PreCompiler compiler = new PreCompiler(true);
            tree.traverse(compiler);

            assertInstanceOf(StringProperty.class,
                    plan.getPropertyOrNull(TestPlanSchema.INSTANCE.getFunctionalMode()),
                    "Original TestPlan sent over RMI must retain StringProperty");

            JMeterContextService.initClientSideVariables(compiler.getClientSideVariables());
            JMeterContextService.initClientSideTestPlan(compiler.getClientSideTestPlan());

            JMeterUtils.setProperty(FUNC_MODE_PROP, "true");
            assertTrue(TestPlan.getFunctionalMode());

            JMeterUtils.setProperty(FUNC_MODE_PROP, "false");
            assertFalse(TestPlan.getFunctionalMode());
        } finally {
            JMeterContextService.endTest();
            JMeterContextService.getContext().setTestPlan(prevTestPlan);
            JMeterContextService.getContext().setVariables(prevVars);
            restoreProperty(FUNC_MODE_PROP, prev);
        }
    }

    private static void restoreProperty(String name, String prevValue) {
        if (prevValue == null) {
            JMeterUtils.getJMeterProperties().remove(name);
        } else {
            JMeterUtils.setProperty(name, prevValue);
        }
    }

    private static ThreadGroup createThreadGroup(String name, int numThreads, int loops) {
        ThreadGroup tg = new ThreadGroup();
        tg.setName(name);
        tg.setNumThreads(numThreads);
        LoopController loopController = new LoopController();
        loopController.setLoops(loops);
        loopController.setContinueForever(loops < 0);
        tg.setSamplerController(loopController);
        return tg;
    }

    public static class PayloadSampler extends AbstractSampler {
        private static final long serialVersionUID = 1L;

        public PayloadSampler() {
            super();
        }

        @Override
        public SampleResult sample(Entry e) {
            SampleResult res = new SampleResult();
            res.setSampleLabel(getName());
            res.sampleStart();
            res.setSamplerData("req-data");
            res.setResponseData("secret-body", StandardCharsets.UTF_8.name());
            res.setDataType(SampleResult.TEXT);
            res.setSuccessful(true);
            res.setResponseCodeOK();
            res.sampleEnd();
            return res;
        }
    }

    public static class DelaySampler extends AbstractSampler {
        private static final long serialVersionUID = 1L;
        private static final String DELAY_MS = "DelaySampler.delayMs";

        public DelaySampler() {
            super();
        }

        public DelaySampler(String name, long delayMs) {
            setName(name);
            setProperty(DELAY_MS, Long.toString(delayMs));
        }

        @Override
        public SampleResult sample(Entry e) {
            SampleResult res = new SampleResult();
            res.setSampleLabel(getName());
            res.sampleStart();
            long delay = getPropertyAsLong(DELAY_MS, 0L);
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            res.setSuccessful(true);
            res.sampleEnd();
            return res;
        }
    }

    public static class StopEngineSampler extends AbstractSampler {
        private static final long serialVersionUID = 1L;
        private final AtomicBoolean stopTriggered = new AtomicBoolean(false);

        public StopEngineSampler() {
            super();
        }

        public StopEngineSampler(String name) {
            setName(name);
        }

        @Override
        public SampleResult sample(Entry e) {
            SampleResult res = new SampleResult();
            res.setSampleLabel(getName());
            res.sampleStart();
            if (stopTriggered.compareAndSet(false, true)) {
                StandardJMeterEngine.stopEngine();
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            res.setSuccessful(true);
            res.sampleEnd();
            return res;
        }
    }

    private static final class FunctionalModeCapturingListener extends AbstractListenerElement
            implements SampleListener, NoThreadClone {
        private static final long serialVersionUID = 1L;
        private final SampleSaveConfiguration saveConfig;
        private final List<Boolean> saveResponseDataValues = new CopyOnWriteArrayList<>();
        private final List<Boolean> saveSamplerDataValues = new CopyOnWriteArrayList<>();

        private FunctionalModeCapturingListener(SampleSaveConfiguration saveConfig) {
            this.saveConfig = saveConfig;
        }

        @Override
        public void sampleOccurred(SampleEvent e) {
            saveResponseDataValues.add(saveConfig.saveResponseData(e.getResult()));
            saveSamplerDataValues.add(saveConfig.saveSamplerData(e.getResult()));
        }

        @Override
        public void sampleStarted(SampleEvent e) {
        }

        @Override
        public void sampleStopped(SampleEvent e) {
        }
    }

    private static final class RecordingListener extends AbstractListenerElement
            implements SampleListener, NoThreadClone {
        private static final long serialVersionUID = 1L;
        private final List<String> labels = new CopyOnWriteArrayList<>();
        private final List<SampleResult> results = new CopyOnWriteArrayList<>();

        @Override
        public void sampleOccurred(SampleEvent e) {
            labels.add(e.getResult().getSampleLabel());
            results.add(e.getResult());
        }

        @Override
        public void sampleStarted(SampleEvent e) {
        }

        @Override
        public void sampleStopped(SampleEvent e) {
        }
    }
}
