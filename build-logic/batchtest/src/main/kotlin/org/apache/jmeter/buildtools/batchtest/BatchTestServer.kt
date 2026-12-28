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

import org.gradle.api.GradleException
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.property
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import java.time.Duration
import javax.inject.Inject

abstract class BatchTestServer @Inject constructor(objects: ObjectFactory) : BatchTest(objects) {
    @Internal
    val serverLogFile = objects.fileProperty()
        .convention(outputDirectory.file("${name}Server.log"))

    @OutputFile
    val jacocoExecFile = objects.fileProperty()
        .convention(project.layout.buildDirectory.file("jacoco/$name.exec"))

    @Input
    val startupTimeout = objects.property<Duration>()
        .convention(Duration.ofSeconds(15))

    override fun configureWorkParameters(params: BatchTestWorkParameters) {
        super.configureWorkParameters(params)

        val serverHost = getServerHost()
        val jacoco = extensions.findByType<JacocoTaskExtension>()
        val serverJacocoArg = jacoco?.takeIf { it.isEnabled }?.let {
            val dst = it.destinationFile ?: throw GradleException("destinationFile is not configured for task $this")
            val serverExec = jacocoExecFile.get().asFile
            it.setDestinationFile(serverExec)
            if (serverExec.exists()) {
                // We want to capture new coverage, not a merged result from previous runs
                serverExec.delete()
            }
            val jvmarg = it.asJvmArg
            it.setDestinationFile(dst)
            jvmarg
        }

        val serverJvmArgs = mutableListOf("-Xss256k", "-XX:MaxMetaspaceSize=128m")
        if (serverJacocoArg != null) {
            serverJvmArgs.add(serverJacocoArg)
        }

        params.serverEnabled.set(true)
        params.serverHost.set(serverHost)
        params.serverLogFile.set(serverLogFile)
        params.serverStartupTimeout.set(startupTimeout)
        params.serverMaxHeapSize.set(maxHeapSize)
        params.serverJvmArgs.set(serverJvmArgs)
        params.serverSystemProperties.set(
            mapOf(
                "java.rmi.server.hostname" to serverHost,
                "java.awt.headless" to "true",
                "user.language" to userLanguage.get(),
                "user.region" to userRegion.get(),
                "user.country" to userCountry.get(),
            )
        )
        params.serverArgs.set(
            listOf(
                "-p${jmeterProperties.get().asFile.name}",
                "-q", batchProperties.get().asFile.absolutePath,
                "-i", log4jXml.get().asFile.absolutePath,
                "-j", serverLogFile.get().asFile.absolutePath,
                "-s", "-Jserver.exitaftertest=true",
            )
        )
    }
}
