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
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal object RewriteChanges {
    fun write(archive: File, before: Map<Path, ByteArray>, after: Map<Path, ByteArray>) {
        archive.parentFile.mkdirs()
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            for ((kind, files) in listOf("before" to before, "after" to after)) {
                for ((path, bytes) in files.toSortedMap()) {
                    if (path.isAbsolute) {
                        throw GradleException("OpenRewrite reported an absolute source path: $path")
                    }
                    val name = path.joinToString("/")
                    zip.putNextEntry(ZipEntry("$kind/$name").apply { time = 0L })
                    zip.write(bytes)
                }
            }
        }
    }

    fun apply(root: Path, archive: File) {
        val before = linkedMapOf<Path, ByteArray>()
        val after = linkedMapOf<Path, ByteArray>()
        ZipFile(archive).use { zip ->
            for (entry in zip.entries()) {
                val files = when (entry.name.substringBefore('/')) {
                    "before" -> before
                    "after" -> after
                    else -> throw GradleException("Invalid OpenRewrite change entry ${entry.name}")
                }
                val path = resolve(root, entry.name.substringAfter('/'))
                files[path] = zip.getInputStream(entry).use { it.readBytes() }
            }
        }
        val changed = (before.keys + after.keys).mapNotNull { path ->
            val current = if (Files.exists(path, NOFOLLOW_LINKS)) Files.readAllBytes(path) else null
            if (current.contentEquals(after[path])) {
                return@mapNotNull null
            }
            if (!current.contentEquals(before[path])) {
                throw GradleException(
                    "Cannot apply OpenRewrite changes to ${root.relativize(path)} because the file changed. Rerun rewriteRun."
                )
            }
            path
        }
        for (path in changed) {
            after[path]?.let { bytes -> replace(path, bytes) }
        }
        for (path in changed) {
            if (path !in after) {
                Files.delete(path)
            }
        }
    }

    private fun replace(path: Path, bytes: ByteArray) {
        Files.createDirectories(path.parent)
        val staging = Files.createTempDirectory(path.parent, ".openrewrite-")
        val replacement = staging.resolve(path.fileName)
        try {
            if (Files.exists(path, NOFOLLOW_LINKS)) {
                Files.copy(path, replacement, COPY_ATTRIBUTES)
            }
            Files.write(replacement, bytes)
            try {
                Files.move(replacement, path, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(replacement, path, REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(replacement)
            Files.delete(staging)
        }
    }

    private fun resolve(root: Path, name: String): Path {
        val relative = root.fileSystem.getPath(name)
        val target = root.resolve(relative).normalize()
        if (relative.isAbsolute || target == root || !target.startsWith(root)) {
            throw GradleException("OpenRewrite change path is outside the project: $name")
        }
        if (generateSequence(target) { it.parent }.takeWhile { it != root }.any { Files.isSymbolicLink(it) }) {
            throw GradleException("OpenRewrite change path contains a symbolic link: $name")
        }
        return target
    }
}
