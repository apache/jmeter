/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package org.apache.jmeter.buildtools.batchtest

import org.eclipse.jgit.diff.DiffAlgorithm
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator
import org.eclipse.jgit.util.io.AutoCRLFInputStream
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.kotlin.dsl.listProperty
import org.gradle.kotlin.dsl.property
import org.gradle.process.ExecOperations
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor
import java.io.File
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject

interface BatchTestWorkParameters : WorkParameters {
    val workingDir: DirectoryProperty
    val classpath: ConfigurableFileCollection
    val mainClass: Property<String>
    val javaExecutable: RegularFileProperty
    val jvmArgs: ListProperty<String>
    val environment: MapProperty<String, String>
    val args: ListProperty<String>
    val dynamicPortProperties: ListProperty<String>
    val jmx: RegularFileProperty
    val inputDirectory: DirectoryProperty
    val csvFile: RegularFileProperty
    val xmlFile: RegularFileProperty
    val logFile: RegularFileProperty
    val jtlFile: RegularFileProperty
    val errFile: RegularFileProperty
    val ignoreErrorLogs: Property<Boolean>

    val serverEnabled: Property<Boolean>
    val serverHost: Property<String>
    val serverLogFile: RegularFileProperty
    val serverStartupTimeout: Property<Duration>
    val serverMaxHeapSize: Property<String>
    val serverJvmArgs: ListProperty<String>
    val serverSystemProperties: MapProperty<String, String>
    val serverArgs: ListProperty<String>
}

abstract class BatchTestWorkAction @Inject constructor(
    private val execOperations: ExecOperations
) : WorkAction<BatchTestWorkParameters> {

    private fun allocateFreePort(retries: Int = 10): Int {
        repeat(retries - 1) {
            try {
                ServerSocket(0).use { return it.localPort }
            } catch (_: Exception) {
                Thread.sleep(25)
            }
        }
        ServerSocket(0).use { return it.localPort }
    }

    private fun waitForPort(host: String, port: Int, timeout: Duration) {
        val start = System.nanoTime()
        while (System.nanoTime() - start < timeout.toNanos()) {
            try {
                Socket(host, port).close()
                return
            } catch (_: ConnectException) {
                Thread.sleep(25)
            }
        }
        throw GradleException("Unable to connect to $host:$port with timeout of $timeout")
    }

    private fun deleteWorkfiles() {
        listOf(
            parameters.csvFile.get().asFile,
            parameters.xmlFile.get().asFile,
            parameters.logFile.get().asFile,
            parameters.jtlFile.get().asFile,
            parameters.errFile.get().asFile,
        ).forEach { it.delete() }
        if (parameters.serverEnabled.get()) {
            parameters.serverLogFile.get().asFile.delete()
        }
    }

    private fun File.readAsCrLf() =
        inputStream().use { AutoCRLFInputStream(it, false).readBytes() }

    private fun compareFiles(summary: MutableList<String>, actualFile: File): Boolean {
        val actual = actualFile.readAsCrLf()
        val fileName = actualFile.name
        val expectedFile = parameters.inputDirectory.file(fileName).get().asFile
        val expected = expectedFile.readAsCrLf()
        if (expected.contentEquals(actual)) {
            return true
        }

        summary.add("unexpected output $fileName")
        println("ERROR: unexpected output for $fileName:")
        println("  - expected ${expectedFile.length()} bytes, $expectedFile")
        println("  + actual ${actualFile.length()} bytes, $actualFile")

        val e = RawText(expected)
        val a = RawText(actual)
        val diffAlgorithm = DiffAlgorithm.getAlgorithm(DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
        val edits = diffAlgorithm.diff(RawTextComparator.DEFAULT, e, a)
        DiffFormatter(System.out).format(edits, e, a)
        return false
    }

    private fun catLogFile(
        log: File,
        summary: MutableList<String>,
        ignoreErrors: Boolean = false
    ) {
        if (log.length() == 0L) {
            println("No errors present in the logfile $log (the file is empty)")
            return
        }
        if (ignoreErrors) {
            println("WARNING: the task was configured to ignore errors in the output log")
        } else {
            summary.add("errors in ${log.name}")
        }
        println("Logfile contents (errors during the test, see $log):")
        log.inputStream().use { it.copyTo(System.out) }
    }

    override fun execute() {
        deleteWorkfiles()

        val clientArgs = parameters.args.get().toMutableList()
        for (propName in parameters.dynamicPortProperties.get()) {
            clientArgs.add("-J$propName=${allocateFreePort()}")
        }

        val serverExecutor = if (parameters.serverEnabled.get()) {
            Executors.newSingleThreadExecutor { r ->
                Thread(r, "batch-test-server").apply { isDaemon = true }
            }
        } else {
            null
        }

        try {
            val serverFuture = if (serverExecutor != null) {
                val serverPort = allocateFreePort()
                val serverHost = parameters.serverHost.get()
                clientArgs.add("-R$serverHost:$serverPort")
                val future = serverExecutor.submit {
                    execOperations.javaexec {
                        executable = parameters.javaExecutable.get().asFile.path
                        workingDir = parameters.workingDir.get().asFile
                        mainClass.set(parameters.mainClass.get())
                        classpath(parameters.classpath)
                        standardOutput = System.out.writer().withPrefix("[server] ")
                        errorOutput = System.err.writer().withPrefix("[server] ")
                        maxHeapSize = parameters.serverMaxHeapSize.get()
                        jvmArgs(parameters.serverJvmArgs.get())
                        systemProperties(parameters.serverSystemProperties.get())
                        systemProperty("server_port", serverPort)
                        args(parameters.serverArgs.get())
                    }
                        .rethrowFailure()
                        .assertNormalExitValue()
                }
                waitForPort(serverHost, serverPort, parameters.serverStartupTimeout.get())
                future
            } else {
                null
            }

            execOperations.javaexec {
                executable = parameters.javaExecutable.get().asFile.path
                workingDir = parameters.workingDir.get().asFile
                mainClass.set(parameters.mainClass.get())
                classpath(parameters.classpath)
                jvmArgs(parameters.jvmArgs.get())
                environment = parameters.environment.get()
                args(clientArgs)
            }
                .rethrowFailure()
                .assertNormalExitValue()

            if (serverFuture != null) {
                try {
                    serverFuture.get(2, TimeUnit.SECONDS)
                } catch (_: TimeoutException) {
                    serverFuture.cancel(true)
                }
            }
        } finally {
            serverExecutor?.shutdownNow()
        }

        val summary = mutableListOf<String>()
        compareFiles(summary, parameters.csvFile.get().asFile)
        compareFiles(summary, parameters.xmlFile.get().asFile)
        catLogFile(parameters.logFile.get().asFile, summary, parameters.ignoreErrorLogs.get())
        if (parameters.serverEnabled.get()) {
            catLogFile(parameters.serverLogFile.get().asFile, summary)
        }

        if (summary.isNotEmpty()) {
            throw GradleException("Failures detected while testing ${parameters.jmx.get()}: $summary")
        }
        deleteWorkfiles()
    }
}

abstract class BatchTest @Inject constructor(objects: ObjectFactory) : JavaExec() {
    companion object {
        const val BATCH_TESTS_GROUP_NAME = "Batch test"
    }

    @get:Inject
    abstract val workerExecutor: WorkerExecutor

    @Input
    val ignoreErrorLogs = objects.property<Boolean>().convention(false)

    @Input
    val testName = objects.property<String>()

    @Input
    val dynamicPortProperties = objects.listProperty<String>().convention(emptyList())

    @InputDirectory
    @IgnoreEmptyDirectories
    val inputDirectory = objects.directoryProperty().convention(
        project.rootProject.layout.projectDirectory.dir("bin/testfiles")
    )

    @InputFile
    val batchProperties = objects.fileProperty().convention(
        project.rootProject.layout.projectDirectory.file("bin/testfiles/jmeter-batch.properties")
    )

    @InputFile
    val log4jXml = objects.fileProperty().convention(
        project.rootProject.layout.projectDirectory.file("bin/testfiles/log4j2-batch.xml")
    )

    @Input
    val userLanguage = objects.property<String>().convention("en")

    @Input
    val userRegion = objects.property<String>().convention("en")

    @Input
    val userCountry = objects.property<String>().convention("US")

    @InputFile
    val jmx = objects.fileProperty()
        .convention(inputDirectory.file(testName.map { "$it.jmx" }))

    @Internal
    val outputDirectory = objects.directoryProperty()
        .convention(project.rootProject.layout.projectDirectory.dir("bin"))

    @Internal
    val logFile = objects.fileProperty()
        .convention(outputDirectory.file("$name.log"))

    @Internal
    val jtlFile = objects.fileProperty()
        .convention(outputDirectory.file("$name.jtl"))

    @Internal
    val csvFile = objects.fileProperty()
        .convention(outputDirectory.file(testName.map { "$it.csv" }))

    @Internal
    val xmlFile = objects.fileProperty()
        .convention(outputDirectory.file(testName.map { "$it.xml" }))

    @Internal
    val errFile = objects.fileProperty()
        .convention(outputDirectory.file(testName.map { "$it.err" }))

    // Re-run the task when jar contents is changed
    @get:InputFiles
    val jars
        get() = project.rootProject.layout.projectDirectory.dir("lib").asFileTree

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val jmeterJar
        get() = project.rootProject.layout.projectDirectory.dir("bin").file("ApacheJMeter.jar")

    @Internal
    val serverWorkingDir = objects.directoryProperty()
        .convention(project.rootProject.layout.projectDirectory.dir("bin"))

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    val jmeterProperties = objects.fileProperty()
        .convention(serverWorkingDir.file("jmeter.properties"))

    init {
        group = BATCH_TESTS_GROUP_NAME
        description = "Runs jmx file via process fork and verifies outputs"
        workingDir = serverWorkingDir.get().asFile
        mainClass.set("org.apache.jmeter.NewDriver")
        classpath(jmeterJar)

        // This does not depend on the task configuration, so the properties are initialized early
        // It enables to override the properties later (e.g. in the build script)
        maxHeapSize = "128m"
        jvmArgs("-Xss256k", "-XX:MaxMetaspaceSize=128m")
        systemProperty("java.rmi.server.hostname", getServerHost())
        systemProperty("java.awt.headless", "true")
    }

    @Internal
    protected fun getServerHost(): String {
        // If JVM has IPv4 enabled, 127.0.0.1 will work; otherwise fall back to ::1
        return try {
            // Will throw if IPv4 is completely disabled in the JVM/OS
            InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            "127.0.0.1"
        } catch (_: Exception) {
            "::1"
        }
    }

    fun jmeterArgument(name: String, value: String) {
        args("-J$name=$value")
    }

    protected open fun configureWorkParameters(params: BatchTestWorkParameters) {
        systemProperty("user.language", userLanguage.get())
        systemProperty("user.region", userRegion.get())
        systemProperty("user.country", userCountry.get())

        val allArgs = (args ?: emptyList()).toMutableList()
        allArgs.add("-p${jmeterProperties.get().asFile.name}")
        allArgs.addAll(listOf("-q", batchProperties.get().asFile.absolutePath))
        allArgs.add("-n")
        allArgs.addAll(listOf("-t", jmx.get().asFile.absolutePath))
        allArgs.addAll(listOf("-i", log4jXml.get().asFile.absolutePath))
        allArgs.addAll(listOf("-j", logFile.get().asFile.absolutePath))
        allArgs.addAll(listOf("-l", jtlFile.get().asFile.absolutePath))
        // Check properties can be passed to local/remote tests
        allArgs.add("-Jmodule=Module")
        allArgs.add("-Gmodule=Module")
        // Check property can be used for filenames in local/remote tests (no need to defined as -G)
        allArgs.add("-JCSVFILE=${csvFile.get().asFile.absolutePath}")

        params.workingDir.set(workingDir)
        params.classpath.from(classpath)
        params.mainClass.set(mainClass)
        params.javaExecutable.set(javaLauncher.map { it.executablePath })
        params.jvmArgs.set(allJvmArgs)
        params.environment.set(environment.mapValues { (_, v) -> v.toString() })
        params.args.set(allArgs)
        params.dynamicPortProperties.set(dynamicPortProperties)
        params.jmx.set(jmx)
        params.inputDirectory.set(inputDirectory)
        params.csvFile.set(csvFile)
        params.xmlFile.set(xmlFile)
        params.logFile.set(logFile)
        params.jtlFile.set(jtlFile)
        params.errFile.set(errFile)
        params.ignoreErrorLogs.set(ignoreErrorLogs)
        params.serverEnabled.set(false)
    }

    override fun exec() {
        // Submit without awaiting so Gradle can execute independent batch tests concurrently
        // within :src:dist-check up to --max-workers.
        workerExecutor.noIsolation().submit(BatchTestWorkAction::class.java) {
            configureWorkParameters(this)
        }
    }
}
