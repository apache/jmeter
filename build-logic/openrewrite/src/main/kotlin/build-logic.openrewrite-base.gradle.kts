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

import org.apache.jmeter.buildtools.openrewrite.OpenRewriteBaseTask
import org.apache.jmeter.buildtools.openrewrite.OpenRewriteDiagnoseTask
import org.apache.jmeter.buildtools.openrewrite.OpenRewriteDryRunTask
import org.apache.jmeter.buildtools.openrewrite.OpenRewriteExtension
import org.apache.jmeter.buildtools.openrewrite.OpenRewritePlanTask
import org.apache.jmeter.buildtools.openrewrite.OpenRewriteRunTask
import org.apache.jmeter.buildtools.openrewrite.OpenRewriteWorkerLimit
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.Usage
import org.gradle.api.attributes.java.TargetJvmEnvironment
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.compile.JavaCompile

val openrewrite by configurations.creating {
    description = "OpenRewrite recipe dependencies"
    isCanBeConsumed = false
    isCanBeResolved = false
}

val openrewriteClasspath by configurations.creating {
    description = "Resolvable OpenRewrite recipe classpath"
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(openrewrite)
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category::class.java, Category.LIBRARY))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_RUNTIME))
        attribute(
            Bundling.BUNDLING_ATTRIBUTE,
            objects.named(Bundling::class.java, Bundling.EXTERNAL)
        )
        attribute(
            TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
            objects.named(TargetJvmEnvironment::class.java, TargetJvmEnvironment.STANDARD_JVM)
        )
    }
}

val openrewriteExtension = extensions.create<OpenRewriteExtension>(OpenRewriteExtension.NAME)

// Reuse warm compiler JVMs instead of starting a Java and Kotlin compiler for every available worker.
val workerLimit = gradle.sharedServices.registerIfAbsent("openrewriteWorkerLimit", OpenRewriteWorkerLimit::class.java) {
    maxParallelUsages.set(providers.gradleProperty("openrewriteMaxWorkers").map { it.toInt() }.orElse(3))
}

fun configureCommon(task: OpenRewriteBaseTask) {
    task.usesService(workerLimit)
    task.activeRecipes.set(openrewriteExtension.activeRecipes)
    task.disabledRecipes.set(openrewriteExtension.disabledRecipes)
    // Additively disable more recipes from the command line, e.g.
    // -PopenrewriteDisable=org.openrewrite.java.ShortenFullyQualifiedTypeReferences,org.openrewrite.staticanalysis.TypecastParenPad
    task.disabledRecipes.addAll(
        providers.gradleProperty("openrewriteDisable")
            .map { prop -> prop.split(",").map { it.trim() }.filter { it.isNotEmpty() } }
            .orElse(emptyList())
    )
    task.activeStyles.set(openrewriteExtension.activeStyles)
    task.rewriteClasspath.from(openrewriteClasspath)
    task.configFile.set(openrewriteExtension.configFile)
    task.projectRootDir.set(layout.projectDirectory)
    task.logCompilationWarningsAndErrors.convention(false)
    // Allow flipping Kotlin processing from the command line, e.g. -PopenrewriteKotlin=true
    task.processKotlin.set(
        providers.gradleProperty("openrewriteKotlin")
            .map { it.toBoolean() }
            .orElse(openrewriteExtension.processKotlin)
    )
}

val rewritePlan by tasks.registering(OpenRewritePlanTask::class) {
    description = "Computes the changes the active OpenRewrite recipes would make"
    configureCommon(this)
    patchFile.set(layout.buildDirectory.file("reports/openrewrite/rewrite.patch"))
    changesFile.set(layout.buildDirectory.file("openrewrite/changes.zip"))
}

tasks.register<OpenRewriteRunTask>("rewriteRun") {
    group = "openrewrite"
    description = "Applies the active OpenRewrite recipes in place"
    projectRootDir.set(layout.projectDirectory)
    changesFile.set(rewritePlan.flatMap { it.changesFile })
}

tasks.register<OpenRewriteDryRunTask>("rewriteDryRun") {
    group = "openrewrite"
    description = "Reports the changes the active OpenRewrite recipes would make"
    patchFile.set(rewritePlan.flatMap { it.patchFile })
    failOnDryRunResults.set(openrewriteExtension.failOnDryRunResults)
    applyTaskPath.set("${project.path.removeSuffix(":")}:rewriteRun")
}

tasks.register<OpenRewriteDiagnoseTask>("rewriteDiagnose") {
    group = "openrewrite"
    description = "Runs each active leaf recipe on its own and reports failures and no-ops"
    configureCommon(this)
    reportFile.set(layout.buildDirectory.file("reports/openrewrite/diagnose.txt"))
}

plugins.withId("java") {
    the<JavaPluginExtension>().sourceSets.all {
        val sourceSet: SourceSet = this
        val javaRelease = tasks.named<JavaCompile>(sourceSet.compileJavaTaskName)
            .flatMap { compile ->
                compile.options.release.orElse(JavaVersion.toVersion(compile.targetCompatibility).majorVersion.toInt())
            }
        tasks.withType<OpenRewriteBaseTask>().configureEach {
            sourceSets.maybeCreate(sourceSet.name).apply {
                this.javaRelease.set(javaRelease)
                // Include the compiled classes (Java AND Kotlin output) so the Java parser can
                // resolve types declared in Kotlin sources of the same module.
                compileClasspath.from(sourceSet.compileClasspath)
                compileClasspath.from(sourceSet.output.classesDirs)
                srcDirSets.maybeCreate("java").files.from(sourceSet.java)
            }
        }
    }
}

plugins.withId("org.jetbrains.kotlin.jvm") {
    the<JavaPluginExtension>().sourceSets.all {
        val sourceSet: SourceSet = this
        val kotlin = (sourceSet as ExtensionAware).extensions.getByName("kotlin") as SourceDirectorySet
        tasks.withType<OpenRewriteBaseTask>().configureEach {
            sourceSets.maybeCreate(sourceSet.name)
                .srcDirSets.maybeCreate("kotlin").files.from(kotlin)
        }
    }
}
