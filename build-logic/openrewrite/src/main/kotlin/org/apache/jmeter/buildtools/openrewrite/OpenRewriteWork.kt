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

import org.gradle.api.GradleException
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CompileClasspath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.openrewrite.Cursor
import org.openrewrite.ExecutionContext
import org.openrewrite.InMemoryExecutionContext
import org.openrewrite.Parser
import org.openrewrite.Recipe
import org.openrewrite.Result
import org.openrewrite.ScanningRecipe
import org.openrewrite.SourceFile
import org.openrewrite.Tree
import org.openrewrite.config.Environment
import org.openrewrite.config.OptionDescriptor
import org.openrewrite.config.RecipeDescriptor
import org.openrewrite.config.YamlResourceLoader
import org.openrewrite.gradle.GradleParser
import org.openrewrite.internal.InMemoryLargeSourceSet
import org.openrewrite.java.JavaParser
import org.openrewrite.java.internal.JavaTypeCache
import org.openrewrite.java.marker.JavaVersion
import org.openrewrite.kotlin.KotlinParser
import org.openrewrite.kotlin.format.AutoFormat
import org.openrewrite.tree.ParseError
import org.slf4j.LoggerFactory
import java.io.File
import java.io.Serializable
import java.net.URL
import java.nio.file.Path
import java.util.Properties
import java.util.zip.ZipFile

abstract class SourceSetConfig(
    private val name: String,
) : Named, Serializable {
    @Internal
    override fun getName(): String = name

    @get:Input
    abstract val javaRelease: Property<Int>

    @get:Nested
    abstract val srcDirSets: NamedDomainObjectContainer<SourceDirectorySetConfig>

    @get:CompileClasspath
    abstract val compileClasspath: ConfigurableFileCollection
}

abstract class SourceDirectorySetConfig(
    private val name: String,
) : Named, Serializable {
    @Internal
    override fun getName(): String = name

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val files: ConfigurableFileCollection
}

fun SourceSetConfig.toSnapshot() =
    SourceSetSnapshot(
        name = name,
        javaRelease = javaRelease.get(),
        srcDirSets = srcDirSets.associateBy({ it.name }) { it.files.files },
        compileClasspath = compileClasspath.files.filterTo(mutableSetOf()) { it.exists() },
    )

data class SourceSetSnapshot(
    val name: String,
    val javaRelease: Int,
    val srcDirSets: Map<String, Set<File>>,
    val compileClasspath: Set<File>,
) : Serializable

interface OpenRewriteParameters : WorkParameters {
    val projectRoot: DirectoryProperty
    val reportFile: RegularFileProperty
    val changesFile: RegularFileProperty

    val configFile: RegularFileProperty
    val activeRecipes: SetProperty<String>

    /** Fully qualified recipe names to prune from the active recipe tree before running. */
    val disabledRecipes: SetProperty<String>

    val activeStyles: SetProperty<String>
    val sourceSets: SetProperty<SourceSetSnapshot>
    val rewriteClasspath: SetProperty<File>
    val logCompilationWarningsAndErrors: Property<Boolean>
    val processKotlin: Property<Boolean>
    val kotlinScripts: SetProperty<File>
}

abstract class OpenRewriteWork : WorkAction<OpenRewriteParameters> {
    companion object {
        val logger = LoggerFactory.getLogger(OpenRewriteWork::class.java) as org.gradle.api.logging.Logger
    }

    override fun execute() {
        val env = createEnvironment()
        val activated = env.activateRecipes(parameters.activeRecipes.get())
        val disabled = parameters.disabledRecipes.get()
        val styles = env.activateStyles(parameters.activeStyles.get())
        val errors = mutableListOf<Throwable>()
        val ctx = InMemoryExecutionContext { errors.add(it) }
        val sourceFiles = parse(ctx).map { source ->
            source.withMarkers<SourceFile>(styles.fold(source.markers) { markers, style -> markers.add(style) })
        }.toList()
        requireParsed(sourceFiles, errors)

        if (!parameters.changesFile.isPresent) {
            diagnose(activated, sourceFiles, disabled)
            return
        }

        val recipe = activated.withoutRecipes(disabled)
        val changes = recipe.runForChanges(sourceFiles, ctx, errors) + formatScripts(ctx, errors)
        val results = changes.sortedBy { (it.before ?: it.after)!!.sourcePath.toString() }
        writePatch(results)
        RewriteChanges.write(
            parameters.changesFile.get().asFile,
            results.mapNotNull { it.before?.let { before -> before.sourcePath to before.sourceBytes() } }.toMap(),
            results.mapNotNull { it.after?.let { after -> after.sourcePath to after.sourceBytes() } }.toMap(),
        )
    }

    private fun SourceFile.sourceBytes(): ByteArray {
        val bytes = printAllAsBytes()
        if (isCharsetBomMarked && charset == Charsets.UTF_8) {
            return byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + bytes
        }
        return bytes
    }

    private fun requireParsed(sourceFiles: List<SourceFile>, errors: List<Throwable>) {
        val failed = sourceFiles.filterIsInstance<ParseError>()
        if (failed.isNotEmpty() || errors.isNotEmpty()) {
            val files = failed.joinToString { it.sourcePath.toString() }
            val message = if (files.isEmpty()) "OpenRewrite could not parse the sources"
                else "OpenRewrite could not parse: $files"
            throw GradleException(message, errors.firstOrNull() ?: failed.first().toException())
        }
    }

    private fun formatScripts(ctx: ExecutionContext, errors: List<Throwable>): List<Result> {
        val scripts = parameters.kotlinScripts.get().map { it.toPath() }.sorted()
        if (scripts.isEmpty()) {
            return emptyList()
        }
        val root = parameters.projectRoot.get().asFile.toPath()
        val (gradleScripts, kotlinScripts) = scripts.partition { it.toString().endsWith(".gradle.kts") }
        val sources = buildList {
            if (gradleScripts.isNotEmpty()) {
                addAll(GradleParser.builder().build().parse(gradleScripts, root, ctx).toList())
            }
            if (kotlinScripts.isNotEmpty()) {
                val parser = KotlinParser.builder().isKotlinScript(true).build()
                addAll(parser.parse(kotlinScripts, root, ctx).toList())
            }
        }
        requireParsed(sources, errors)
        return AutoFormat().runForChanges(sources, ctx, errors)
    }

    private fun Recipe.runForChanges(
        sources: List<SourceFile>,
        ctx: ExecutionContext,
        errors: List<Throwable>,
    ): List<Result> {
        val results = run(InMemoryLargeSourceSet(sources), ctx).changeset.allResults
        if (errors.isNotEmpty()) {
            throw GradleException("OpenRewrite failed while running $name", errors.first())
        }
        return results
    }

    /** Runs each leaf recipe individually so a single failure does not hide the others. */
    private fun diagnose(recipe: Recipe, sourceFiles: List<SourceFile>, disabled: Set<String>) {
        fun leaves(r: Recipe): List<Recipe> =
            if (r.recipeList.isEmpty()) listOf(r) else r.recipeList.flatMap { leaves(it) }

        val leaves = leaves(recipe).distinctBy { it.name }
        val report = StringBuilder()
        var failed = 0
        var changed = 0
        var clean = 0
        for (leaf in leaves) {
            val tag = if (leaf.name in disabled) " [disabled]" else ""
            val errors = mutableListOf<Throwable>()
            val ctx: ExecutionContext = InMemoryExecutionContext { errors.add(it) }
            val line = try {
                val results = leaf.run(InMemoryLargeSourceSet(sourceFiles), ctx).changeset.allResults
                when {
                    errors.isNotEmpty() -> {
                        failed++
                        "FAILED    ${leaf.name}$tag -> ${errors.first().firstMessageLine()}"
                    }
                    results.isNotEmpty() -> {
                        changed++
                        "changes:${results.size.toString().padStart(3)} ${leaf.name}$tag"
                    }
                    else -> {
                        clean++
                        "ok        ${leaf.name}$tag"
                    }
                }
            } catch (t: Throwable) {
                failed++
                "FAILED    ${leaf.name}$tag -> ${t.firstMessageLine()}"
            }
            report.appendLine(line)
            logger.lifecycle(line)
        }
        val summary = "OpenRewrite diagnose: ${leaves.size} recipes -> " +
            "$failed failed, $changed would change, $clean no-op"
        report.appendLine().appendLine(summary)
        logger.lifecycle(summary)
        val out = parameters.reportFile.get().asFile
        out.parentFile.mkdirs()
        out.writeText(report.toString())
    }

    private fun Throwable.firstMessageLine(): String =
        (message ?: this::class.java.simpleName).lineSequence().first().take(200)

    private fun writePatch(results: List<Result>) {
        val patch = parameters.reportFile.get().asFile
        patch.parentFile.mkdirs()
        val diffs = results.mapNotNull { result ->
            result.diff().takeIf { it.isNotBlank() }?.also {
                val path = (result.after ?: result.before)?.sourcePath
                logger.lifecycle("These recipes would make changes to {}:", path)
                logRecipesThatMadeChanges(result)
            }
        }
        patch.writeText(if (diffs.isEmpty()) "" else diffs.joinToString("\n") + "\n")
    }

    private fun logRecipesThatMadeChanges(result: Result) {
        var prefix = "    "
        for (recipeDescriptor in result.recipeDescriptorsThatMadeChanges) {
            logRecipe(recipeDescriptor, prefix)
            prefix += "    "
        }
    }

    private fun logRecipe(rd: RecipeDescriptor, prefix: String) {
        val recipeString = StringBuilder(prefix + rd.name)
        val opts = rd.options
            .mapNotNull { option: OptionDescriptor -> option.value?.let { "${option.name}=$it" } }
            .joinToString(", ")
        if (opts.isNotEmpty()) {
            recipeString.append(": {").append(opts).append("}")
        }
        logger.lifecycle("{}", recipeString)
        for (child in rd.recipeList) {
            logRecipe(child, "$prefix    ")
        }
    }

    private fun createEnvironment(): Environment =
        Environment.builder()
            .apply {
                // Load declarative recipes from META-INF/rewrite/*.yml on the recipe classpath.
                // This avoids Environment.scanClassLoader (ClassGraph), which OOMs on large
                // classpaths (see https://github.com/openrewrite/rewrite/issues/3899); compiled
                // recipes referenced by the YAML are still instantiated by name at activation.
                parameters.rewriteClasspath.get().forEach { cpFile ->
                    if (cpFile.isFile && cpFile.path.endsWith(".jar", ignoreCase = true)) {
                        val baseUrl = cpFile.toURI().toURL()
                        ZipFile(cpFile).use { zip ->
                            zip.entries().asSequence().forEach { ze ->
                                if (ze.name.startsWith("META-INF/rewrite/") &&
                                    (ze.name.endsWith(".yml", true) || ze.name.endsWith(".yaml", true))
                                ) {
                                    zip.getInputStream(ze).use { stream ->
                                        val uri = URL("jar:$baseUrl!/${ze.name}").toURI()
                                        load(YamlResourceLoader(stream, uri, Properties(), javaClass.classLoader))
                                    }
                                }
                            }
                        }
                    }
                }
                val configFile = parameters.configFile.asFile.get()
                configFile.inputStream().use { stream ->
                    load(YamlResourceLoader(stream, configFile.toURI(), Properties(), javaClass.classLoader))
                }
            }
            .build()

    private fun parse(ctx: ExecutionContext): Sequence<SourceFile> {
        val root = parameters.projectRoot.get().asFile.toPath()
        var res = sequenceOf<SourceFile>()
        for (sourceSet in parameters.sourceSets.get()) {
            val javaTypeCache = JavaTypeCache()
            val classpath = sourceSet.compileClasspath.map { it.toPath() }

            val javaVersion = JavaVersion(
                Tree.randomId(),
                System.getProperty("java.runtime.version"),
                System.getProperty("java.vm.vendor"),
                sourceSet.javaRelease.toString(),
                sourceSet.javaRelease.toString()
            )

            fun collect(name: String, extension: String): List<Path> =
                sourceSet.srcDirSets[name].orEmpty()
                    .filter { it.path.endsWith(extension, ignoreCase = true) }
                    .map { it.toPath() }

            fun Parser.parseInto(files: List<Path>) {
                if (files.isEmpty()) {
                    return
                }
                logger.info("OpenRewrite parsing {} files under {}", files.size, root)
                res += parse(files, root, ctx).iterator().asSequence()
                    .map { it.withMarkers(it.markers.add(javaVersion)) }
            }

            val javaFiles = collect("java", ".java")
            if (javaFiles.isNotEmpty()) {
                JavaParser.fromJavaVersion()
                    .classpath(classpath)
                    .typeCache(javaTypeCache)
                    .logCompilationWarningsAndErrors(parameters.logCompilationWarningsAndErrors.get())
                    .build()
                    .parseInto(javaFiles)
            }

            val kotlinFiles = if (parameters.processKotlin.get()) collect("kotlin", ".kt") else emptyList()
            if (kotlinFiles.isNotEmpty()) {
                KotlinParser.builder()
                    .classpath(classpath)
                    .typeCache(javaTypeCache)
                    .logCompilationWarningsAndErrors(parameters.logCompilationWarningsAndErrors.get())
                    .build()
                    .parseInto(kotlinFiles)
            }
        }
        return res
    }
}

private fun Recipe.withoutRecipes(disabled: Set<String>): Recipe {
    val original = recipeList
    val filtered = original.filter { it.name !in disabled }.map { it.withoutRecipes(disabled) }
    if (filtered.size == original.size && filtered.zip(original).all { (left, right) -> left === right }) {
        return this
    }
    return when (this) {
        is ScanningRecipe<*> -> FilteringScanningRecipe(this, filtered)
        else -> FilteringRecipe(this, filtered)
    }
}

private class FilteringRecipe(
    private val delegate: Recipe,
    private val children: List<Recipe>,
) : Recipe() {
    override fun getName(): String = delegate.name
    override fun getDisplayName(): String = delegate.displayName
    override fun getDescription(): String = delegate.description ?: delegate.displayName
    override fun getVisitor() = delegate.visitor
    override fun causesAnotherCycle(): Boolean = delegate.causesAnotherCycle()
    override fun getRecipeList(): List<Recipe> = children
}

private class FilteringScanningRecipe<T : Any>(
    private val delegate: ScanningRecipe<T>,
    private val children: List<Recipe>,
) : ScanningRecipe<T>() {
    override fun getName(): String = delegate.name
    override fun getDisplayName(): String = delegate.displayName
    override fun getDescription(): String = delegate.description ?: delegate.displayName
    override fun getInitialValue(ctx: ExecutionContext): T = delegate.getInitialValue(ctx)
    override fun getAccumulator(cursor: Cursor, ctx: ExecutionContext): T = delegate.getAccumulator(cursor, ctx)
    override fun getScanner(acc: T) = delegate.getScanner(acc)
    override fun getVisitor(acc: T) = delegate.getVisitor(acc)
    override fun generate(acc: T, generatedInThisCycle: Collection<SourceFile>, ctx: ExecutionContext) =
        delegate.generate(acc, generatedInThisCycle, ctx)

    override fun causesAnotherCycle(): Boolean = delegate.causesAnotherCycle()
    override fun getRecipeList(): List<Recipe> = children
}
