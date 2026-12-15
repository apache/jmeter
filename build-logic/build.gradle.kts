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

import com.diffplug.gradle.spotless.SpotlessExtension
import com.diffplug.gradle.spotless.SpotlessTask
import com.github.autostyle.gradle.AutostyleApplyTask

plugins {
    `embedded-kotlin` apply false
    id("com.github.autostyle") version "4.0.1"
    id("com.diffplug.spotless") version "8.12.0" apply false
}

allprojects {
    group = "org.apache.jmeter"
    version = "1.0.0"

    apply(plugin = "com.github.autostyle")
    apply(plugin = "com.diffplug.spotless")
    configure<SpotlessExtension> {
        kotlinGradle {
            target("*.gradle.kts", "src/**/*.gradle.kts")
            ktlint("1.8.0")
        }
    }
    tasks.named("autostyleApply") { dependsOn("spotlessApply") }
    tasks.named("autostyleCheck") { dependsOn("spotlessCheck") }
    // Read the source after AutoStyle has applied license and whitespace fixes.
    tasks.withType<SpotlessTask>().configureEach {
        mustRunAfter(tasks.withType<AutostyleApplyTask>())
    }
    autostyle {
        kotlinGradle {
            licenseHeader(
                """
                Licensed to the Apache Software Foundation (ASF) under one or more
                contributor license agreements.  See the NOTICE file distributed with
                this work for additional information regarding copyright ownership.
                The ASF licenses this file to you under the Apache License, Version 2.0
                (the "License"); you may not use this file except in compliance with
                the License.  You may obtain a copy of the License at

                http://www.apache.org/licenses/LICENSE-2.0

                Unless required by applicable law or agreed to in writing, software
                distributed under the License is distributed on an "AS IS" BASIS,
                WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
                See the License for the specific language governing permissions and
                limitations under the License.
                """.trimIndent()
            ) {
                addBlankLineAfter.set(true)
            }
            trimTrailingWhitespace()
        }
    }
}
