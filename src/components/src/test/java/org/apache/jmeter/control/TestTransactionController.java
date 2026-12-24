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

package org.apache.jmeter.control;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.function.Consumer;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.sampler.DebugSampler;
import org.apache.jmeter.sampler.TestAction;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.test.samplers.CollectSamplesListener;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.threads.JMeterContext;
import org.apache.jmeter.threads.JMeterContext.TestLogicalAction;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterThread;
import org.apache.jmeter.threads.JMeterVariables;
import org.apache.jmeter.threads.ListenerNotifier;
import org.apache.jmeter.threads.TestCompiler;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jorphan.util.JMeterStopTestException;
import org.apache.jorphan.util.JMeterStopTestNowException;
import org.apache.jorphan.util.JMeterStopThreadException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;


public class TestTransactionController extends JMeterTestCase {

    @Test
    public void testIssue57958() throws Exception {
        JMeterContextService.getContext().setVariables(new JMeterVariables());

        CollectSamplesListener listener = new CollectSamplesListener();

        TransactionController transactionController = new TransactionController();
        transactionController.setGenerateParentSample(true);

        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setTestFieldResponseCode();
        assertion.setToEqualsType();
        assertion.addTestString("201");

        DebugSampler debugSampler = new DebugSampler();
        debugSampler.addTestElement(assertion);

        LoopController loop = new LoopController();
        loop.setLoops(1);
        loop.setContinueForever(false);

        ListedHashTree hashTree = new ListedHashTree();
        hashTree.add(loop);
        hashTree.add(loop, transactionController);
        hashTree.add(transactionController, debugSampler);
        hashTree.add(transactionController, listener);
        hashTree.add(debugSampler, assertion);

        TestCompiler compiler = new TestCompiler(hashTree);
        hashTree.traverse(compiler);

        ThreadGroup threadGroup = new ThreadGroup();
        threadGroup.setNumThreads(1);

        ListenerNotifier notifier = new ListenerNotifier();

        JMeterThread thread = new JMeterThread(hashTree, threadGroup, notifier);
        thread.setThreadGroup(threadGroup);
        thread.setOnErrorStopThread(true);
        thread.run();

        assertEquals(1, listener.getEvents().size(),
                "Must one transaction samples with parent debug sample");
        assertEquals("Number of samples in transaction : 1, number of failing samples : 1",
                listener.getEvents().get(0).getResult().getResponseMessage());
    }

    private static class ThrowingTimer extends AbstractTestElement implements Timer {
        private static final long serialVersionUID = 1L;
        private final RuntimeException stop;

        ThrowingTimer(RuntimeException stop) {
            this.stop = stop;
        }

        @Override
        public long delay() {
            throw stop;
        }
    }

    private static class StoppingPreProcessor extends AbstractTestElement implements PreProcessor {
        private static final long serialVersionUID = 1L;

        @Override
        public void process() {
            throw new JMeterStopThreadException();
        }
    }

    /** Lets the given number of calls through, then returns a delay that overruns the schedule. */
    private static class OverrunTimer extends AbstractTestElement implements Timer {
        private static final long serialVersionUID = 1L;
        private int callsWithoutDelay;

        OverrunTimer(int callsWithoutDelay) {
            this.callsWithoutDelay = callsWithoutDelay;
        }

        @Override
        public long delay() {
            return callsWithoutDelay-- > 0 ? 0 : 60_000;
        }
    }

    /** Asks for a loop action and produces no sample, while its thread is told to stop. */
    private static class StoppingLoopAction extends AbstractSampler {
        private static final long serialVersionUID = 1L;
        private final TestLogicalAction loopAction;

        StoppingLoopAction(TestLogicalAction loopAction) {
            this.loopAction = loopAction;
        }

        @Override
        public SampleResult sample(Entry entry) {
            JMeterContext context = JMeterContextService.getContext();
            context.getThread().stop();
            context.setTestLogicalAction(loopAction);
            return null;
        }
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, throwing = {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void transactionWithoutExecutedSamplersIsNotReported(boolean parent, boolean throwing) {
        assertEquals(List.of(), run(parent, tx -> addSkippedSampler(tx, throwing)));
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, throwing = {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void stopInsideInnerTransactionReportsNeitherTransaction(boolean parent, boolean throwing) {
        assertEquals(List.of(),
                run(parent, tx -> addSkippedSampler(addTransaction(tx, "inner", parent), throwing)));
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, now = {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void stoppingTheTestBeforeAnySamplerReportsNothing(boolean parent, boolean now) {
        RuntimeException stop = now ? new JMeterStopTestNowException() : new JMeterStopTestException();

        assertEquals(List.of(),
                run(parent, tx -> tx.add(sampler("skipped")).add(new ThrowingTimer(stop))));
    }

    @ParameterizedTest(name = "[{index}] parent = {0}")
    @ValueSource(booleans = {true, false})
    void stoppingInPreProcessorBeforeAnySamplerReportsNothing(boolean parent) {
        assertEquals(List.of(),
                run(parent, tx -> tx.add(sampler("skipped")).add(new StoppingPreProcessor())));
    }

    @ParameterizedTest(name = "[{index}] parent = {0}")
    @ValueSource(booleans = {true, false})
    void emptyLastIterationIsNotReported(boolean parent) {
        List<String> labels = run(parent, 2,
                tx -> tx.add(sampler("executed")).add(new OverrunTimer(1)));

        assertEquals(parent ? List.of("transaction") : List.of("executed", "transaction"), labels);
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, throwing = {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void transactionWithSomeExecutedSamplersIsReported(boolean parent, boolean throwing) {
        List<String> labels = run(parent, tx -> {
            tx.add(sampler("executed"));
            addSkippedSampler(tx, throwing);
        });

        assertEquals(parent ? List.of("transaction") : List.of("executed", "transaction"), labels);
    }

    @ParameterizedTest(name = "[{index}] parent = {0}")
    @ValueSource(booleans = {true, false})
    void transactionWithoutExecutedSamplersOnARunningThreadIsReported(boolean parent) {
        IfController never = new IfController();
        never.setUseExpression(true);
        never.setCondition("false");

        // The sampler before the transaction gives non-parent mode the listeners to notify
        List<String> labels = runLoop(1, loop -> {
            loop.add(sampler("before"));
            addTransaction(loop, "transaction", parent).add(never).add(sampler("skipped"));
        });

        assertEquals(List.of("before", "transaction"), labels);
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, throwing = {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void emptyInnerTransactionIsNotReportedInsideExecutedOuter(boolean parent, boolean throwing) {
        List<String> labels = run(parent, tx -> {
            tx.add(sampler("executed"));
            addSkippedSampler(addTransaction(tx, "inner", parent), throwing);
        });

        assertEquals(parent ? List.of("transaction") : List.of("executed", "transaction"), labels);
    }

    @ParameterizedTest(name = "[{index}] parent = {0}")
    @ValueSource(booleans = {true, false})
    void stopByFlowControlActionReportsNothing(boolean parent) {
        TestAction stop = new TestAction();
        stop.setName("stop");
        stop.setAction(TestAction.STOP);
        stop.setTarget(TestAction.THREAD);

        assertEquals(List.of(), run(parent, tx -> tx.add(stop)));
    }

    @ParameterizedTest(name = "[{index}] parent = {0}, action = {1}")
    @CsvSource({
            "true,START_NEXT_ITERATION_OF_THREAD",
            "true,START_NEXT_ITERATION_OF_CURRENT_LOOP",
            "true,BREAK_CURRENT_LOOP",
            "false,START_NEXT_ITERATION_OF_THREAD",
            "false,START_NEXT_ITERATION_OF_CURRENT_LOOP",
            "false,BREAK_CURRENT_LOOP",
    })
    void loopActionOnAStoppingThreadReportsNothing(boolean parent, TestLogicalAction loopAction) {
        assertEquals(List.of(), run(parent, tx -> tx.add(new StoppingLoopAction(loopAction))));
    }

    /** Runs one transaction on a scheduled thread and returns the labels the listener received. */
    private static List<String> run(boolean parent, Consumer<HashTree> children) {
        return run(parent, 1, children);
    }

    private static List<String> run(boolean parent, int loops, Consumer<HashTree> children) {
        return runLoop(loops, loop -> children.accept(addTransaction(loop, "transaction", parent)));
    }

    private static List<String> runLoop(int loops, Consumer<HashTree> children) {
        LoopController loopController = new LoopController();
        loopController.setLoops(loops);
        loopController.setContinueForever(false);
        ListedHashTree tree = new ListedHashTree();
        HashTree loop = tree.add(loopController);
        CollectSamplesListener listener = new CollectSamplesListener();
        loop.add(listener);
        children.accept(loop);

        JMeterContextService.getContext().setVariables(new JMeterVariables());
        tree.traverse(new TestCompiler(tree));
        ThreadGroup threadGroup = new ThreadGroup();
        threadGroup.setNumThreads(1);
        JMeterThread thread = new JMeterThread(tree, threadGroup, new ListenerNotifier());
        thread.setThreadGroup(threadGroup);
        thread.setScheduled(true);
        thread.setEndTime(System.currentTimeMillis() + 10_000);
        thread.run();

        return listener.getEvents().stream().map(e -> e.getResult().getSampleLabel()).toList();
    }

    private static HashTree addTransaction(HashTree parentTree, String name, boolean generateParentSample) {
        TransactionController controller = new TransactionController();
        controller.setName(name);
        controller.setGenerateParentSample(generateParentSample);
        return parentTree.add(controller);
    }

    private static DebugSampler sampler(String name) {
        DebugSampler sampler = new DebugSampler();
        sampler.setName(name);
        return sampler;
    }

    /** Stops the thread before the sampler: overruns the schedule, or throws as Precise Throughput Timer does. */
    private static void addSkippedSampler(HashTree parentTree, boolean throwing) {
        Timer timer = throwing ? new ThrowingTimer(new JMeterStopThreadException()) : new OverrunTimer(0);
        parentTree.add(sampler("skipped")).add(timer);
    }
}
