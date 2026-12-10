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

package org.apache.jmeter.buildtools.openrewrite

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.submit
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkerExecutor
import javax.inject.Inject
import kotlin.io.path.invariantSeparatorsPathString

@DisableCachingByDefault(because = "Subclasses define the output and caching policy")
abstract class OpenRewriteBaseTask @Inject constructor(
    objects: ObjectFactory,
    private val executor: WorkerExecutor,
) : DefaultTask() {
    @get:Input
    abstract val activeRecipes: SetProperty<String>

    @get:Input
    abstract val disabledRecipes: SetProperty<String>

    @get:Input
    abstract val activeStyles: SetProperty<String>

    @get:Classpath
    abstract val rewriteClasspath: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val configFile: RegularFileProperty

    @get:Internal
    abstract val projectRootDir: DirectoryProperty

    @get:Input
    abstract val logCompilationWarningsAndErrors: Property<Boolean>

    @get:Input
    abstract val processKotlin: Property<Boolean>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val kotlinScripts: ConfigurableFileCollection

    @get:Input
    val parserRuntime: String
        get() = "${System.getProperty("java.runtime.version")} (${System.getProperty("java.vm.vendor")})"

    @get:Nested
    val sourceSets: NamedDomainObjectContainer<SourceSetConfig> =
        objects.domainObjectContainer(SourceSetConfig::class.java)

    @get:Input
    val sourcePaths: List<String>
        get() {
            val root = projectRootDir.get().asFile.toPath()
            val sources = sourceSets.flatMap { sourceSet -> sourceSet.srcDirSets.flatMap { it.files.files } }
            return (sources + kotlinScripts.files)
                .map { root.relativize(it.toPath()).invariantSeparatorsPathString }
                .sorted()
        }

    protected fun runRewrite(report: RegularFileProperty, changes: RegularFileProperty? = null) {
        val snapshots = sourceSets.map { it.toSnapshot() }
        val rewriteCp = rewriteClasspath.files
        val queue = executor.processIsolation {
            classpath.from(rewriteClasspath)
        }
        queue.submit(OpenRewriteWork::class) {
            this.projectRoot.set(projectRootDir)
            this.reportFile.set(report)
            changes?.let { this.changesFile.set(it) }
            this.configFile.set(this@OpenRewriteBaseTask.configFile)
            this.activeRecipes.set(this@OpenRewriteBaseTask.activeRecipes)
            this.disabledRecipes.set(this@OpenRewriteBaseTask.disabledRecipes)
            this.activeStyles.set(this@OpenRewriteBaseTask.activeStyles)
            this.sourceSets.set(snapshots)
            this.rewriteClasspath.set(rewriteCp)
            this.logCompilationWarningsAndErrors.set(this@OpenRewriteBaseTask.logCompilationWarningsAndErrors)
            this.processKotlin.set(this@OpenRewriteBaseTask.processKotlin)
            this.kotlinScripts.set(this@OpenRewriteBaseTask.kotlinScripts.files)
        }
        queue.await()
    }
}

@CacheableTask
abstract class OpenRewritePlanTask @Inject constructor(
    objects: ObjectFactory,
    executor: WorkerExecutor,
) : OpenRewriteBaseTask(objects, executor) {
    @get:OutputFile
    abstract val patchFile: RegularFileProperty

    @get:OutputFile
    abstract val changesFile: RegularFileProperty

    @TaskAction
    fun generatePatch() {
        runRewrite(patchFile, changesFile)
    }
}

@DisableCachingByDefault(because = "Updates source files")
abstract class OpenRewriteRunTask : DefaultTask() {
    @get:Internal
    abstract val projectRootDir: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changesFile: RegularFileProperty

    @TaskAction
    fun applyChanges() {
        RewriteChanges.apply(projectRootDir.get().asFile.toPath(), changesFile.get().asFile)
    }
}

@DisableCachingByDefault(because = "Checks a generated patch")
abstract class OpenRewriteDryRunTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val patchFile: RegularFileProperty

    @get:Input
    abstract val failOnDryRunResults: Property<Boolean>

    @get:Input
    abstract val applyTaskPath: Property<String>

    @TaskAction
    fun report() {
        val patch = patchFile.get().asFile
        if (patch.length() == 0L) {
            return
        }
        if (failOnDryRunResults.get()) {
            throw GradleException("OpenRewrite found changes in $patch. Run ./gradlew ${applyTaskPath.get()} to apply them.")
        }
        logger.lifecycle("OpenRewrite found changes in {}", patch)
    }
}

@DisableCachingByDefault(because = "Reports individual recipe outcomes in the build log")
abstract class OpenRewriteDiagnoseTask @Inject constructor(
    objects: ObjectFactory,
    executor: WorkerExecutor,
) : OpenRewriteBaseTask(objects, executor) {
    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun diagnose() {
        runRewrite(reportFile)
        logger.lifecycle("OpenRewrite diagnose report: {}", reportFile.get().asFile)
    }
}
