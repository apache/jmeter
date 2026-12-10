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
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText

class RewriteChangesTest {
    @TempDir
    lateinit var project: Path

    @Test
    fun appliesAddedMovedDeletedAndEditedFiles() {
        val oldPath = Path.of("old.kt")
        val newPath = Path.of("subdir/new.kt")
        val deletedPath = Path.of("deleted.kt")
        val addedPath = Path.of("added.kts")
        val editedPath = Path.of("edited.kt")

        val moved = "val π = 3.14\r\n"
        project.resolve(oldPath).writeText(moved)
        project.resolve(deletedPath).writeText("val x = 1\n")
        project.resolve(editedPath).writeText("val y=1\n")
        val archive = project.resolve("plan.zip").toFile()
        RewriteChanges.write(
            archive,
            mapOf(
                oldPath to moved.toByteArray(),
                deletedPath to "val x = 1\n".toByteArray(),
                editedPath to "val y=1\n".toByteArray(),
            ),
            mapOf(
                newPath to moved.toByteArray(),
                addedPath to "println(1)\n".toByteArray(),
                editedPath to "val y = 1\n".toByteArray(),
            ),
        )

        RewriteChanges.apply(project, archive)
        RewriteChanges.apply(project, archive)

        assertFalse(Files.exists(project.resolve(oldPath)), oldPath.toString())
        assertFalse(Files.exists(project.resolve(deletedPath)), deletedPath.toString())
        assertArrayEquals(moved.toByteArray(), project.resolve(newPath).readBytes(), newPath.toString())
        assertEquals("println(1)\n", project.resolve(addedPath).readText(), addedPath.toString())
        assertEquals("val y = 1\n", project.resolve(editedPath).readText(), editedPath.toString())
        val stagingDirectories = Files.walk(project).use { paths ->
            paths.filter { it.fileName.toString().startsWith(".openrewrite-") }.toList()
        }
        assertEquals(emptyList<Path>(), stagingDirectories, "apply staging directories")
    }

    @Test
    fun rejectsStalePlanBeforeWritingAnySource() {
        val unchanged = Path.of("a.kts")
        val concurrentlyEdited = Path.of("z.kts")
        project.resolve(unchanged).writeText("val a=1\n")
        project.resolve(concurrentlyEdited).writeText("val z=2\n")
        val archive = project.resolve("plan.zip").toFile()
        RewriteChanges.write(
            archive,
            mapOf(unchanged to "val a=1\n".toByteArray(), concurrentlyEdited to "val z=1\n".toByteArray()),
            mapOf(unchanged to "val a = 1\n".toByteArray(), concurrentlyEdited to "val z = 1\n".toByteArray()),
        )

        assertThrows(GradleException::class.java) { RewriteChanges.apply(project, archive) }
        assertEquals("val a=1\n", project.resolve(unchanged).readText(), unchanged.toString())
        assertEquals("val z=2\n", project.resolve(concurrentlyEdited).readText(), concurrentlyEdited.toString())
    }

    @Test
    fun rejectsChangesOutsideTheProject() {
        val outside = Path.of("../outside.kts")
        val archive = project.resolve("plan.zip").toFile()
        RewriteChanges.write(archive, emptyMap(), mapOf(outside to "println(1)\n".toByteArray()))

        assertThrows(GradleException::class.java) { RewriteChanges.apply(project, archive) }
    }

    @Test
    fun rejectsAbsolutePathsWhenWritingThePlan() {
        val absolute = project.resolve("example.kts")

        assertThrows(GradleException::class.java) {
            RewriteChanges.write(
                project.resolve("plan.zip").toFile(),
                emptyMap(),
                mapOf(absolute to "println(1)\n".toByteArray()),
            )
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun rejectsGeneratedFilesThroughASymbolicLink() {
        val root = Files.createDirectory(project.resolve("root"))
        val outside = Files.createDirectory(project.resolve("outside"))
        Files.createSymbolicLink(root.resolve("link"), outside)
        val archive = project.resolve("plan.zip").toFile()
        RewriteChanges.write(
            archive,
            emptyMap(),
            mapOf(Path.of("link/generated.kts") to "println(1)\n".toByteArray()),
        )

        assertThrows(GradleException::class.java) { RewriteChanges.apply(root, archive) }
        assertFalse(Files.exists(outside.resolve("generated.kts")), outside.toString())
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun preservesExecutablePermissionsWhenReplacingAFile() {
        val script = Path.of("example.kts")
        val target = project.resolve(script)
        val source = "println( 1 )\n"
        val permissions = PosixFilePermissions.fromString("rwxr-xr-x")
        target.writeText(source)
        Files.setPosixFilePermissions(target, permissions)
        val archive = project.resolve("plan.zip").toFile()
        RewriteChanges.write(
            archive,
            mapOf(script to source.toByteArray()),
            mapOf(script to "println(1)\n".toByteArray()),
        )

        RewriteChanges.apply(project, archive)

        assertEquals(permissions, Files.getPosixFilePermissions(target), script.toString())
    }
}
