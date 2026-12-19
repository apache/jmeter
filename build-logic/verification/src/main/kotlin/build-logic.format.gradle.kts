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

import org.apache.jmeter.buildtools.format.FormatPlan
import org.apache.jmeter.buildtools.format.FormatTask

plugins {
    id("com.github.vlsi.ide")
}

val ktlint by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    ktlint("com.pinterest:ktlint:0.40.0")
}

val formatPlan by tasks.registering(FormatPlan::class) {
    licenseHeader.set(rootProject.ide.licenseHeader)
    ktlintClasspath.from(ktlint)
    changes.set(layout.buildDirectory.dir("format/changes"))
    sources.from(
        fileTree(projectDir) {
            include("*.kts", "**/*.md")
            include("**/*.sh", "**/*.bsh", "**/*.cmd", "**/*.bat")
            include("**/*.properties", "**/*.yml", "**/*.yaml", "**/*.xsd", "**/*.xsl", "**/*.xml")
            exclude("**/out/**", "**/.gradle/**", "**/build/**", "**/node_modules/**", "**/.kotlin/**")
            if (project == rootProject) {
                include("build-logic/**/*.gradle.kts", "build-logic-commons/**/*.gradle.kts")
                exclude("src/**", "gradlew*", "bin/*.xml")
                exclude(rootDir.resolve(".ratignore").readLines().filterNot { it.endsWith(".md") })
            } else {
                include("src/**/*.java", "src/**/*.groovy", "src/**/*.kt")
                exclude("bin/**", "src/main/version/**")
            }
        }
    )
}

val formatCheck by tasks.registering(FormatTask::class) {
    group = "verification"
    description = "Checks source files, scripts and configuration without compiling the project"
    changes.set(formatPlan.flatMap { it.changes })
    root.set(layout.projectDirectory)
    applyChanges.set(false)
}

val formatApply by tasks.registering(FormatTask::class) {
    group = "formatting"
    description = "Applies file formatting without running semantic cleanup"
    changes.set(formatPlan.flatMap { it.changes })
    root.set(layout.projectDirectory)
    applyChanges.set(true)
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(formatCheck)
}

tasks.register("autostyleCheck") { dependsOn(formatCheck) }
tasks.register("autostyleApply") { dependsOn(formatApply) }
