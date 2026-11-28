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
import org.apache.jmeter.sampler.DebugSampler;
import org.apache.jmeter.test.samplers.CollectSamplesListener;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterThread;
import org.apache.jmeter.threads.JMeterVariables;
import org.apache.jmeter.threads.ListenerNotifier;
import org.apache.jmeter.threads.TestCompiler;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jorphan.util.JMeterStopThreadException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;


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

    /** Stops the thread before the sampler: overruns the schedule, or throws as Precise Throughput Timer does. */
    private static class StoppingTimer extends AbstractTestElement implements Timer {
        private static final long serialVersionUID = 1L;
        private final boolean throwing;

        StoppingTimer(boolean throwing) {
            this.throwing = throwing;
        }

        @Override
        public long delay() {
            if (throwing) {
                throw new JMeterStopThreadException();
            }
            return 60_000;
        }
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void transactionWithoutExecutedSamplersIsNotReported(boolean parent, boolean throwing) {
        assertEquals(List.of(), run(parent, tx -> addSkippedSampler(tx, throwing)));
        assertEquals(List.of(),
                run(parent, tx -> addSkippedSampler(addTransaction(tx, "inner", parent), throwing)));
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void transactionWithSomeExecutedSamplersIsReported(boolean parent, boolean throwing) {
        List<String> labels = run(parent, tx -> {
            tx.add(sampler("executed"));
            addSkippedSampler(tx, throwing);
        });

        assertEquals(parent ? List.of("transaction") : List.of("executed", "transaction"), labels);
    }

    /** Runs one transaction on a scheduled thread and returns the labels its listener received. */
    private static List<String> run(boolean parent, Consumer<HashTree> children) {
        LoopController loop = new LoopController();
        loop.setLoops(1);
        loop.setContinueForever(false);
        ListedHashTree tree = new ListedHashTree();
        HashTree transaction = addTransaction(tree.add(loop), "transaction", parent);
        CollectSamplesListener listener = new CollectSamplesListener();
        transaction.add(listener);
        children.accept(transaction);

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

    private static void addSkippedSampler(HashTree parentTree, boolean throwing) {
        parentTree.add(sampler("skipped")).add(new StoppingTimer(throwing));
    }
}
