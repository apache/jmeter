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

package org.apache.jmeter.buildtools.format

import org.apache.jmeter.buildtools.openrewrite.RewriteChanges
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SkipWhenEmpty
import org.gradle.api.tasks.TaskAction
import org.gradle.work.ChangeType
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.Incremental
import org.gradle.work.InputChanges
import java.nio.file.Files
import java.nio.file.Paths

@CacheableTask
abstract class FormatPlan : DefaultTask() {
    @get:Incremental
    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val licenseHeader: Property<String>

    @get:Classpath
    abstract val ktlintClasspath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val changes: DirectoryProperty

    @TaskAction
    fun format(inputs: InputChanges) {
        val formatter = SourceFormatter(licenseHeader.get(), ktlintClasspath.files)
        for (change in inputs.getFileChanges(sources)) {
            val path = Paths.get(change.normalizedPath)
            val archive = changes.get().file("$path.zip").asFile
            if (change.changeType != ChangeType.REMOVED) {
                val before = change.file.readBytes()
                val after = try {
                    formatter.format(change.file, before)
                } catch (e: Exception) {
                    throw GradleException("Could not format $path", e)
                }
                if (!before.contentEquals(after)) {
                    RewriteChanges.write(archive, mapOf(path to before), mapOf(path to after))
                    continue
                }
            }
            Files.deleteIfExists(archive.toPath())
        }
    }
}

@DisableCachingByDefault(because = "Reports or applies the planned changes")
abstract class FormatTask : DefaultTask() {
    @get:InputDirectory
    @get:SkipWhenEmpty
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val changes: DirectoryProperty

    @get:Internal
    abstract val root: DirectoryProperty

    @get:Input
    abstract val applyChanges: Property<Boolean>

    @TaskAction
    fun runFormat() {
        val dir = changes.get().asFile
        val archives = changes.asFileTree.files.sorted()
        if (!applyChanges.get()) {
            val paths = archives.joinToString("\n") { it.relativeTo(dir).path.removeSuffix(".zip") }
            throw GradleException("Run ./gradlew formatApply to format these files\n$paths")
        }
        for (archive in archives) {
            RewriteChanges.apply(root.get().asFile.toPath(), archive)
        }
    }
}
