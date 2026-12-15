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

package org.apache.jmeter.engine;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jmeter.JMeter;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.testbeans.TestBean;
import org.apache.jmeter.testbeans.TestBeanHelper;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.TestStateListener;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.ListenerNotifier;
import org.apache.jmeter.threads.PostThreadGroup;
import org.apache.jmeter.threads.SetupThreadGroup;
import org.apache.jmeter.threads.TestCompiler;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jorphan.collections.SearchByClass;
import org.apache.jorphan.util.JMeterStopTestException;
import org.apiguardian.api.API;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs JMeter tests, either directly for local GUI and non-GUI invocations,
 * or started by {@link RemoteJMeterEngineImpl} when running in server mode.
 */
public class StandardJMeterEngine implements JMeterEngine, Runnable {

    private static final Logger log = LoggerFactory.getLogger(StandardJMeterEngine.class);

    // Should we exit at end of the test? (only applies to server, because host is non-null)
    private static final boolean EXIT_AFTER_TEST =
        JMeterUtils.getPropDefault("server.exitaftertest", false);  // $NON-NLS-1$

    // Allow engine and threads to be stopped from outside a thread
    // e.g. from beanshell server
    // Assumes that there is only one instance of the engine
    // at any one time so it is not guaranteed to work ...
    private static volatile StandardJMeterEngine engine;

    /**
     * Allow functions etc to register for testStopped notification.
     * Only used by the function parser so far.
     * The list is merged with the testListeners and then cleared.
     */
    private static final List<TestStateListener> testList = new ArrayList<>();

    /** Whether to call System.exit(0) in exit after stopping RMI */
    private static final boolean REMOTE_SYSTEM_EXIT = JMeterUtils.getPropDefault("jmeterengine.remote.system.exit", false);

    /** Whether to call System.exit(1) if threads won't stop */
    private static final boolean SYSTEM_EXIT_ON_STOP_FAIL = JMeterUtils.getPropDefault("jmeterengine.stopfail.system.exit", true);

    /** Whether to call System.exit(0) unconditionally at end of non-GUI test */
    private static final boolean SYSTEM_EXIT_FORCED = JMeterUtils.getPropDefault("jmeterengine.force.system.exit", false);

    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger(0);

    /**
     * Executor service to execute management tasks like "start test", "stop test".
     * The use of {@link ExecutorService} allows propagating the exception from the threads.
     * Thread keepalive time is set to 1 second, so threads are released early,
     * so the application can shut down faster.
     */
    private static final ExecutorService EXECUTOR_SERVICE =
            new ThreadPoolExecutor(0, Integer.MAX_VALUE,
                    1L, TimeUnit.SECONDS,
                    new java.util.concurrent.SynchronousQueue<>(),
                    (runnable) -> new Thread(runnable, "StandardJMeterEngine-" + THREAD_COUNTER.incrementAndGet()));

    private volatile Future<?> runningTest;

    /** Flag to show whether test is running. Set to false to stop creating more threads. */
    private volatile boolean running = false;

    /** Flag to show whether engine is active. Set to false at end of test. */
    private volatile boolean active = false;

    /** Thread Groups run sequentially */
    private volatile boolean serialized = false;

    /** tearDown Thread Groups run after shutdown of main threads */
    private volatile boolean tearDownOnShutdown = false;

    private volatile TestPlan testPlan;

    private HashTree test;

    private final String host;

    // The list of current thread groups; may be setUp, main, or tearDown.
    private final List<AbstractThreadGroup> groups = new CopyOnWriteArrayList<>();

    public StandardJMeterEngine() {
        this(null);
    }

    public StandardJMeterEngine(String host) {
        this.host = host;
        // Hack to allow external control
        initSingletonEngine(this);
    }

    /**
     * @return the {@link TestPlan} configured for this engine, or {@code null} if not configured yet
     * @since 6.0
     */
    @API(status = API.Status.EXPERIMENTAL, since = "6.0.0")
    public TestPlan getTestPlan() {
        return testPlan;
    }

    /**
     * Set the shared engine
     * @param standardJMeterEngine
     */
    private static void initSingletonEngine(StandardJMeterEngine standardJMeterEngine) {
        StandardJMeterEngine.engine = standardJMeterEngine;
    }

    public static void stopEngineNow() {
        if (engine != null) {// May be null if called from Unit test
            engine.stopTest(true);
        }
    }

    public static void stopEngine() {
        if (engine != null) { // May be null if called from Unit test
            engine.stopTest(false);
        }
    }

    public static synchronized void register(TestStateListener tl) {
        testList.add(tl);
    }

    public static boolean stopThread(String threadName) {
        return stopThread(threadName, false);
    }

    public static boolean stopThreadNow(String threadName) {
        return stopThread(threadName, true);
    }

    private static boolean stopThread(String threadName, boolean now) {
        if (engine == null) {
            return false;// e.g. not yet started
        }
        boolean wasStopped = false;
        // ConcurrentHashMap does not need synch. here
        for (AbstractThreadGroup threadGroup : engine.groups) {
            wasStopped = wasStopped || threadGroup.stopThread(threadName, now);
        }
        return wasStopped;
    }

    // End of code to allow engine to be controlled remotely

    @Override
    public void configure(HashTree testTree) {
        // Is testplan serialised?
        var testPlanSearcher = new SearchByClass<>(TestPlan.class);
        testTree.traverse(testPlanSearcher);
        var plan = testPlanSearcher.getSearchResults().toArray();
        if (plan.length == 0) {
            throw new IllegalStateException("Could not find the TestPlan class!");
        }
        var tp = (TestPlan) plan[0];
        this.testPlan = tp;
        serialized = tp.isSerialized();
        tearDownOnShutdown = tp.isTearDownOnShutdown();
        active = true;
        test = testTree;
    }

    @Override
    public void runTest() throws JMeterEngineException {
        if (host != null){
            Instant now = Instant.now();
            String nowAsString = formatLikeDate(now);
            System.out.println("Starting the test on host "  // NOSONAR Intentional
                    + host + " @ " + nowAsString + " (" + now.toEpochMilli() + ')');
        }
        try {
            runningTest = EXECUTOR_SERVICE.submit(this);
        } catch (Exception err) {
            stopTest();
            throw new JMeterEngineException(err);
        }
    }

    @API(status = API.Status.EXPERIMENTAL, since = "5.6")
    public void awaitTermination(Duration duration) throws ExecutionException, InterruptedException, TimeoutException {
        runningTest.get(duration.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static String formatLikeDate(Instant instant) {
        return DateTimeFormatter
                .ofLocalizedDateTime(FormatStyle.LONG)
                .withLocale(Locale.ROOT)
                .withZone(ZoneId.systemDefault())
                .format(instant);
    }

    private static void removeThreadGroups(List<?> elements) {
        Iterator<?> iter = elements.iterator();
        while (iter.hasNext()) { // Can't use for loop here because we remove elements
            Object item = iter.next();
            if (item instanceof AbstractThreadGroup || !(item instanceof TestElement)) {
                iter.remove();
            }
        }
    }

    private void notifyTestListenersOfStart(SearchByClass<? extends TestStateListener> testListeners) {
        for (TestStateListener tl : testListeners.getSearchResults()) {
            try {
                if (tl instanceof TestBean) {
                    TestBeanHelper.prepare((TestElement) tl);
                }
                if (host == null) {
                    tl.testStarted();
                } else {
                    tl.testStarted(host);
                }
            } catch (Throwable e) {
                // TODO: we should not be logging the exceptions multiple times, however, currently GUI does not
                //   monitor if the running test fails, so we log the exception for the users to see in the logs
                log.error("Unable to execute testStarted({}) for test element {}", host, tl, e);
                throw new IllegalStateException(
                        "Unable to execute testStarted(" + host + ") for test element " + tl, e);
            }
        }
    }

    private void notifyTestListenersOfEnd(SearchByClass<? extends TestStateListener> testListeners) {
        log.info("Notifying test listeners of end of test");
        for (TestStateListener tl : testListeners.getSearchResults()) {
            try {
                if (host == null) {
                    tl.testEnded();
                } else {
                    tl.testEnded(host);
                }
            } catch (Exception e) {
                log.warn("Error encountered during shutdown of "+tl.toString(),e);
            }
        }
        if (host != null) {
            log.info("Test has ended on host {} ", host);
            Instant now = Instant.now();
            String nowAsString = formatLikeDate(now);
            System.out.println("Finished the test on host "  // NOSONAR Intentional
                    + host + " @ " + nowAsString + " (" + now.toEpochMilli() + ')'
                    +(EXIT_AFTER_TEST ? " - exit requested." : ""));
            if (EXIT_AFTER_TEST){
                exit();
            }
        }
        active=false;
    }

    @Override
    public void reset() {
        if (running) {
            stopTest();
        }
    }

    /**
     * Stop Test Now
     */
    @Override
    public synchronized void stopTest() {
        stopTest(true);
    }

    @Override
    @SuppressWarnings("FutureReturnValueIgnored")
    public synchronized void stopTest(boolean now) {
        EXECUTOR_SERVICE.submit(new StopTest(now));
    }

    private class StopTest implements Runnable {
        private final boolean now;

        private StopTest(boolean b) {
            now = b;
        }

        /**
         * For each current thread group, invoke:
         * <ul>
         * <li>{@link AbstractThreadGroup#stop()} - set stop flag</li>
         * </ul>
         */
        private void stopAllThreadGroups() {
            // ConcurrentHashMap does not need synch. here
            for (AbstractThreadGroup threadGroup : groups) {
                threadGroup.stop();
            }
        }

        /**
         * For each thread group, invoke {@link AbstractThreadGroup#tellThreadsToStop()}
         */
        private void tellThreadGroupsToStop() {
            // ConcurrentHashMap does not need protecting
            for (AbstractThreadGroup threadGroup : groups) {
                threadGroup.tellThreadsToStop();
            }
        }

        /**
         * @return boolean true if all threads of all Thread Groups stopped
         */
        private boolean verifyThreadsStopped() {
            // ConcurrentHashMap does not need synch. here
            for (AbstractThreadGroup threadGroup : groups) {
                if(!threadGroup.verifyThreadsStopped()) {
                    return false;
                }
            }
            return true;
        }

        /**
         * @return total of active threads in all Thread Groups
         */
        private int countStillActiveThreads() {
            int reminingThreads= 0;
            for (AbstractThreadGroup threadGroup : groups) {
                reminingThreads += threadGroup.numberOfActiveThreads();
            }
            return reminingThreads;
        }

        /**
         * set the shared engine to null
         */
        private static void resetSingletonEngine() {
            StandardJMeterEngine.engine = null; // NOSONAR We cannot make the method static here
        }

        @Override
        public void run() {
            running = false;
            resetSingletonEngine();
            if (now) {
                tellThreadGroupsToStop();
                pause(10L * countStillActiveThreads());
                boolean stopped = verifyThreadsStopped();
                if (!stopped) {  // we totally failed to stop the test
                    if (JMeter.isNonGUI()) {
                        log.error(JMeterUtils.getResString("stopping_test_failed")); //$NON-NLS-1$
                        if (SYSTEM_EXIT_ON_STOP_FAIL) { // default is true
                            log.error("Exiting");
                            System.out.println("Fatal error, could not stop test, exiting"); // NOSONAR Intentional
                            System.exit(1); // NOSONAR Intentional
                        } else {
                            System.out.println("Fatal error, could not stop test"); // NOSONAR Intentional
                        }
                    } else {
                        JMeterUtils.reportErrorToUser(
                                JMeterUtils.getResString("stopping_test_failed"), //$NON-NLS-1$
                                JMeterUtils.getResString("stopping_test_title")); //$NON-NLS-1$
                    }
                } // else will be done by threadFinished()
            } else {
                stopAllThreadGroups();
            }
        }
    }

    @Override
    public void run() {
        log.info("Running the test!");
        running = true;

        // Ensure that the sample variables are correctly initialised for each run.
        SampleEvent.initSampleVariables();

        JMeterContextService.startTest();
        try {
            var compiler = new PreCompiler();
            test.traverse(compiler);
        } catch (RuntimeException e) {
            log.error("Error occurred compiling the tree:",e);
            JMeterUtils.reportErrorToUser("Error occurred compiling the tree: - see log file", e);
            return; // no point continuing
        }
        // Notification of test listeners needs to happen after function
        // replacement, but before setting RunningVersion to true.
        var testListeners = new SearchByClass<>(TestStateListener.class); // TL - S&E
        test.traverse(testListeners);

        // Merge in any additional test listeners
        // currently only used by the function parser
        testListeners.getSearchResults().addAll(testList);
        testList.clear(); // no longer needed

        test.traverse(new TurnElementsOn());
        try {
            if (testPlan != null) {
                JMeterContextService.getContext().setTestPlan(testPlan);
                serialized = testPlan.isSerialized();
                tearDownOnShutdown = testPlan.isTearDownOnShutdown();
            }
            notifyTestListenersOfStart(testListeners);

            var testLevelElements = new ArrayList<>(test.list(test.getArray()[0]));
            removeThreadGroups(testLevelElements);

            var setupSearcher = new SearchByClass<>(SetupThreadGroup.class);
            var searcher = new SearchByClass<>(AbstractThreadGroup.class);
            var postSearcher = new SearchByClass<>(PostThreadGroup.class);

            test.traverse(setupSearcher);
            test.traverse(searcher);
            test.traverse(postSearcher);

            TestCompiler.initialize();
            // for each thread group, generate threads
            // hand each thread the sampler controller
            // and the listeners, and the timer
            var setupIter = setupSearcher.getSearchResults().iterator();
            var iter = searcher.getSearchResults().iterator();
            var postIter = postSearcher.getSearchResults().iterator();

            var notifier = new ListenerNotifier();

            int groupCount = 0;
            JMeterContextService.clearTotalThreads();

            if (setupIter.hasNext()) {
                log.info("Starting setUp thread groups");
                while (running && setupIter.hasNext()) {//for each setup thread group
                    var group = setupIter.next();
                    groupCount++;
                    var groupName = group.getName();
                    log.info("Starting setUp ThreadGroup: {} : {} ", groupCount, groupName);
                    startThreadGroup(group, groupCount, setupSearcher, testLevelElements, notifier);
                    if (serialized && setupIter.hasNext()) {
                        log.info("Waiting for setup thread group: {} to finish before starting next setup group",
                                groupName);
                        group.waitThreadsStopped();
                    }
                }
                log.info("Waiting for all setup thread groups to exit");
                //wait for all Setup Threads To Exit
                waitThreadsStopped();
                log.info("All Setup Threads have ended");
                groupCount=0;
                JMeterContextService.clearTotalThreads();
            }

            groups.clear(); // The groups have all completed now

            // Here's where the test really starts. Run a Full GC now: it's no harm
            // at all (just delays test start by a tiny amount) and hitting one too
            // early in the test can impair results for short tests.
            JMeterUtils.helpGC();

            JMeterContextService.getContext().setSamplingStarted(true);
            boolean mainGroups = running; // still running at this point, i.e. setUp was not cancelled
            while (running && iter.hasNext()) {// for each thread group
                var group = iter.next();
                //ignore Setup and Post here.  We could have filtered the searcher. but then
                //future Thread Group objects wouldn't execute.
                if (group instanceof SetupThreadGroup ||
                        group instanceof PostThreadGroup) {
                    continue;
                }
                groupCount++;
                var groupName = group.getName();
                log.info("Starting ThreadGroup: {} : {}", groupCount, groupName);
                startThreadGroup(group, groupCount, searcher, testLevelElements, notifier);
                if (serialized && iter.hasNext()) {
                    log.info("Waiting for thread group: {} to finish before starting next group", groupName);
                    group.waitThreadsStopped();
                }
            } // end of thread groups
            if (groupCount == 0){ // No TGs found
                log.info("No enabled thread groups found");
            } else {
                if (running) {
                    log.info("All thread groups have been started");
                } else {
                    log.info("Test stopped - no more thread groups will be started");
                }
            }

            //wait for all Test Threads To Exit
            waitThreadsStopped();
            groups.clear(); // The groups have all completed now

            if (postIter.hasNext()){
                groupCount = 0;
                JMeterContextService.clearTotalThreads();
                log.info("Starting tearDown thread groups");
                if (mainGroups && !running) { // i.e. shutdown/stopped during main thread groups
                    running = tearDownOnShutdown; // re-enable for tearDown if necessary
                }
                while (running && postIter.hasNext()) {//for each setup thread group
                    var group = postIter.next();
                    groupCount++;
                    var groupName = group.getName();
                    log.info("Starting tearDown ThreadGroup: {} : {}", groupCount, groupName);
                    startThreadGroup(group, groupCount, postSearcher, testLevelElements, notifier);
                    if (serialized && postIter.hasNext()) {
                        log.info("Waiting for post thread group: {} to finish before starting next post group", groupName);
                        group.waitThreadsStopped();
                    }
                }
                waitThreadsStopped(); // wait for Post threads to stop
            }

            notifyTestListenersOfEnd(testListeners);
            JMeterContextService.endTest();
        } finally {
            JMeterContextService.getContext().setTestPlan(null);
        }
        if (JMeter.isNonGUI() && SYSTEM_EXIT_FORCED) {
            log.info("Forced JVM shutdown requested at end of test");
            System.exit(0); // NOSONAR Intentional
        }
    }

    private void startThreadGroup(AbstractThreadGroup group, int groupCount, SearchByClass<?> searcher, List<?> testLevelElements, ListenerNotifier notifier)
    {
        try {
            int numThreads = group.getNumThreads();
            JMeterContextService.addTotalThreads(numThreads);
            boolean onErrorStopTest = group.getOnErrorStopTest();
            boolean onErrorStopTestNow = group.getOnErrorStopTestNow();
            boolean onErrorStopThread = group.getOnErrorStopThread();
            boolean onErrorStartNextLoop = group.getOnErrorStartNextLoop();
            var groupName = group.getName();
            log.info("Starting {} threads for group {}.", numThreads, groupName);
            if (onErrorStopTest) {
                log.info("Test will stop on error");
            } else if (onErrorStopTestNow) {
                log.info("Test will stop abruptly on error");
            } else if (onErrorStopThread) {
                log.info("Thread will stop on error");
            } else if (onErrorStartNextLoop) {
                log.info("Thread will start next loop on error");
            } else {
                log.info("Thread will continue on error");
            }
            var threadGroupTree = (ListedHashTree) searcher.getSubTree(group);
            threadGroupTree.add(group, testLevelElements);

            groups.add(group);
            group.setStartTime(System.currentTimeMillis());
            group.start(groupCount, notifier, threadGroupTree, this);
        } catch (JMeterStopTestException ex) { // NOSONAR Reported by log
            JMeterUtils.reportErrorToUser("Error occurred starting thread group :" + group.getName()+ ", error message:"+ex.getMessage()
                +", \r\nsee log file for more details", ex);
        }
    }

    /**
     * Wait for Group Threads to stop
     */
    private void waitThreadsStopped() {
        // ConcurrentHashMap does not need synch. here
        for (AbstractThreadGroup threadGroup : groups) {
            threadGroup.waitThreadsStopped();
        }
    }

    /**
     * Clean shutdown ie, wait for end of current running samplers
     */
    public void askThreadsToStop() {
        if (engine != null) { // Will be null if StopTest thread has started
            engine.stopTest(false);
        }
    }

    /**
     * Remote exit
     * Called by RemoteJMeterEngineImpl.rexit()
     * and by notifyTestListenersOfEnd() iff exitAfterTest is true;
     * in turn that is called by the run() method and the StopTest class
     * also called
     */
    @Override
    @SuppressWarnings("FutureReturnValueIgnored")
    public void exit() {
        ClientJMeterEngine.tidyRMI(log); // This should be enough to allow server to exit.
        if (REMOTE_SYSTEM_EXIT) { // default is false
            log.warn("About to run System.exit(0) on {}", host);
            // Needs to be run in a separate thread to allow RMI call to return OK
            EXECUTOR_SERVICE.submit(() -> {
                pause(1000); // Allow RMI to complete
                log.info("Bye from {}", host);
                System.out.println("Bye from "+host); // NOSONAR Intentional
                System.exit(0); // NOSONAR Intentional
            });
        }
    }

    private static void pause(long ms){
        try {
            TimeUnit.MILLISECONDS.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void setProperties(Properties p) {
        log.info("Applying properties {}", p);
        JMeterUtils.getJMeterProperties().putAll(p);
    }

    @Override
    public boolean isActive() {
        return active;
    }
}
