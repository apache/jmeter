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

import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.engine.PreCompiler;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.TurnElementsOn;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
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
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jorphan.test.JMeterSerialTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestPlanExpressionTest extends JMeterTestCase implements JMeterSerialTest {

    @Test
    void getFunctionalModeReturnsFalseWithoutTestPlan() {
        TestPlan prevTestPlan = JMeterContextService.getContext().getTestPlan();
        JMeterContextService.getContext().setTestPlan(null);
        try {
            assertFalse(TestPlan.getFunctionalMode());
        } finally {
            JMeterContextService.getContext().setTestPlan(prevTestPlan);
        }
    }

    @Test
    void getFunctionalModeReadsFromJMeterContext() {
        TestPlan prevTestPlan = JMeterContextService.getContext().getTestPlan();
        TestPlan plan = new TestPlan();
        try {
            JMeterContextService.getContext().setTestPlan(plan);
            assertFalse(TestPlan.getFunctionalMode());

            plan.setFunctionalMode(true);
            assertTrue(TestPlan.getFunctionalMode());

            plan.setFunctionalMode(false);
            assertFalse(TestPlan.getFunctionalMode());

            JMeterContextService.getContext().setTestPlan(null);
            plan.setFunctionalMode(true);
            JMeterContextService.initClientSideTestPlan(plan);
            assertTrue(TestPlan.getFunctionalMode());
        } finally {
            JMeterContextService.getContext().setTestPlan(prevTestPlan);
            JMeterContextService.endTest();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void functionalModeExpressionWithTestPlanVariable(boolean expected, @TempDir Path tempDir) throws Exception {
        TestPlan plan = new TestPlan("Test Plan");
        plan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(), "${func_mode_var}");
        plan.addParameter("func_mode_var", Boolean.toString(expected));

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
        HashTree tgTree = planTree.add(threadGroup);
        tgTree.add(sampler);

        StandardJMeterEngine engine = new StandardJMeterEngine();
        engine.configure(tree);
        engine.runTest();
        engine.awaitTermination(Duration.ofSeconds(10));

        assertEquals(1, listener.functionalModeValues.size());
        assertEquals(expected, listener.functionalModeValues.get(0));
        assertEquals(expected, listener.saveResponseDataValues.get(0));
        assertEquals(expected, listener.saveSamplerDataValues.get(0));

        String xml = Files.readString(jtlFile, StandardCharsets.UTF_8);
        assertEquals(expected, xml.contains("<responseData"),
                "XML should include <responseData> only when functional mode evaluates to true, was:\n" + xml);
    }

    @Test
    void functionalModeExpressionWithUserDefinedVariablesElement() throws Exception {
        TestPlan plan = new TestPlan("Test Plan");
        plan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(), "${udv_func_mode}");

        Arguments udv = new Arguments();
        udv.setName("UDV");
        udv.addArgument("udv_func_mode", "true");

        FunctionalModeCapturingListener listener = new FunctionalModeCapturingListener(new SampleSaveConfiguration());

        ThreadGroup threadGroup = createThreadGroup("TG", 1, 1);
        PayloadSampler sampler = new PayloadSampler();
        sampler.setName("Payload");

        ListedHashTree tree = new ListedHashTree();
        HashTree planTree = tree.add(plan);
        planTree.add(udv);
        planTree.add(listener);
        HashTree tgTree = planTree.add(threadGroup);
        tgTree.add(sampler);

        StandardJMeterEngine engine = new StandardJMeterEngine();
        engine.configure(tree);
        engine.runTest();
        engine.awaitTermination(Duration.ofSeconds(10));

        assertEquals(List.of(Boolean.TRUE), listener.functionalModeValues);
    }

    @Test
    void serializeThreadGroupsExpressionWithVariable() throws Exception {
        TestPlan plan = new TestPlan("Test Plan");
        plan.setProperty(TestPlanSchema.INSTANCE.getSerializeThreadgroups().getName(), "${serialize_var}");
        plan.addParameter("serialize_var", "true");

        RecordingListener listener = new RecordingListener();

        ThreadGroup tg1 = createThreadGroup("TG1", 1, 1);
        DelaySampler sampler1 = new DelaySampler("tg1", 100L);

        ThreadGroup tg2 = createThreadGroup("TG2", 1, 1);
        DelaySampler sampler2 = new DelaySampler("tg2", 0L);

        ListedHashTree tree = new ListedHashTree();
        HashTree planTree = tree.add(plan);
        planTree.add(listener);
        planTree.add(tg1).add(sampler1);
        planTree.add(tg2).add(sampler2);

        StandardJMeterEngine engine = new StandardJMeterEngine();
        engine.configure(tree);
        engine.runTest();
        engine.awaitTermination(Duration.ofSeconds(10));

        assertEquals(List.of("tg1", "tg2"), listener.labels);
        assertTrue(listener.results.get(0).getEndTime() <= listener.results.get(1).getStartTime(),
                "TG1 should finish before TG2 starts when serialize_threadgroups evaluates to true");
    }

    @Test
    void tearDownOnShutdownExpressionWithVariable() throws Exception {
        TestPlan plan = new TestPlan("Test Plan");
        plan.setProperty(TestPlanSchema.INSTANCE.getTearDownOnShutdown().getName(), "${teardown_var}");
        plan.addParameter("teardown_var", "true");

        RecordingListener listener = new RecordingListener();

        ThreadGroup mainGroup = createThreadGroup("Main", 1, -1);
        StopEngineSampler stopSampler = new StopEngineSampler();
        stopSampler.setName("main-stop");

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
        planTree.add(mainGroup).add(stopSampler);
        planTree.add(tearDownGroup).add(tearDownSampler);

        StandardJMeterEngine engine = new StandardJMeterEngine();
        engine.configure(tree);
        engine.runTest();
        engine.awaitTermination(Duration.ofSeconds(10));

        assertTrue(listener.labels.contains("teardown"),
                "PostThreadGroup should execute when tearDown_on_shutdown expression evaluates to true; recorded="
                        + listener.labels);
    }

    @Test
    void treeModelAddSubTreePreservesExpressions() throws Exception {
        TestPlan sourcePlan = new TestPlan("Loaded Plan");
        sourcePlan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(), "${__P(func_mode)}");
        sourcePlan.setProperty(TestPlanSchema.INSTANCE.getSerializeThreadgroups().getName(), "${__P(serialize)}");
        sourcePlan.setProperty(TestPlanSchema.INSTANCE.getTearDownOnShutdown().getName(), "${__P(teardown)}");

        ListedHashTree loadedTree = new ListedHashTree();
        loadedTree.add(sourcePlan);

        @SuppressWarnings("deprecation")
        JMeterTreeModel treeModel = new JMeterTreeModel(new Object());
        JMeterTreeNode root = (JMeterTreeNode) treeModel.getRoot();
        treeModel.addSubTree(loadedTree, root);

        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);
        TestPlan mergedPlan = (TestPlan) planNode.getUserObject();

        assertEquals("${__P(func_mode)}",
                assertInstanceOf(StringProperty.class,
                        mergedPlan.getPropertyOrNull(TestPlanSchema.INSTANCE.getFunctionalMode())).getStringValue());
        assertEquals("${__P(serialize)}",
                assertInstanceOf(StringProperty.class,
                        mergedPlan.getPropertyOrNull(TestPlanSchema.INSTANCE.getSerializeThreadgroups())).getStringValue());
        assertEquals("${__P(teardown)}",
                assertInstanceOf(StringProperty.class,
                        mergedPlan.getPropertyOrNull(TestPlanSchema.INSTANCE.getTearDownOnShutdown())).getStringValue());
    }

    @Test
    void clientSidePreCompilerPreservesOriginalTestPlanAndEvaluatesClone() {
        TestPlan plan = new TestPlan("Distributed Plan");
        plan.setProperty(TestPlanSchema.INSTANCE.getFunctionalMode().getName(), "${func_mode_var}");
        plan.addParameter("func_mode_var", "true");

        ListedHashTree tree = new ListedHashTree();
        tree.add(plan);

        TestPlan prevTestPlan = JMeterContextService.getContext().getTestPlan();
        JMeterVariables prevVars = JMeterContextService.getContext().getVariables();
        JMeterContextService.getContext().setTestPlan(null);
        JMeterContextService.getContext().setVariables(null);
        try {
            PreCompiler compiler = new PreCompiler(true);
            tree.traverse(compiler);

            assertInstanceOf(StringProperty.class,
                    plan.getPropertyOrNull(TestPlanSchema.INSTANCE.getFunctionalMode()),
                    "Original TestPlan sent over RMI must retain StringProperty");

            JMeterContextService.initClientSideVariables(compiler.getClientSideVariables());
            JMeterContextService.initClientSideTestPlan(compiler.getClientSideTestPlan());

            assertTrue(TestPlan.getFunctionalMode(),
                    "Client-side fallback TestPlan should evaluate functional mode expression");

            // Simulate a second remote host in multi-host distributed mode sharing the same testTree
            tree.traverse(new TurnElementsOn());
            PreCompiler secondCompiler = new PreCompiler(true);
            tree.traverse(secondCompiler);
            secondCompiler.getClientSideTestPlan().recoverRunningVersion();
            JMeterContextService.initClientSideVariables(secondCompiler.getClientSideVariables());
            JMeterContextService.initClientSideTestPlan(secondCompiler.getClientSideTestPlan());

            assertInstanceOf(StringProperty.class,
                    plan.getPropertyOrNull(TestPlanSchema.INSTANCE.getFunctionalMode()),
                    "Original TestPlan sent over RMI must still retain StringProperty on subsequent hosts");
            assertTrue(TestPlan.getFunctionalMode(),
                    "Second remote host client-side TestPlan should preserve and evaluate functional mode expression");
        } finally {
            JMeterContextService.endTest();
            JMeterContextService.getContext().setTestPlan(prevTestPlan);
            JMeterContextService.getContext().setVariables(prevVars);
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
        private final List<Boolean> functionalModeValues = new CopyOnWriteArrayList<>();
        private final List<Boolean> saveResponseDataValues = new CopyOnWriteArrayList<>();
        private final List<Boolean> saveSamplerDataValues = new CopyOnWriteArrayList<>();

        private FunctionalModeCapturingListener(SampleSaveConfiguration saveConfig) {
            this.saveConfig = saveConfig;
        }

        @Override
        public void sampleOccurred(SampleEvent e) {
            functionalModeValues.add(TestPlan.getFunctionalMode());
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
