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

package org.apache.jmeter.report.processor

import org.apache.jmeter.report.core.Sample
import org.apache.jmeter.report.core.SampleMetadata
import org.apache.jmeter.report.utils.MetricUtils
import org.apache.jmeter.save.CSVSaveService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class Top5ErrorsBySamplerConsumerTest {
    private val metadata = SampleMetadata(
        ',',
        CSVSaveService.LABEL,
        CSVSaveService.SUCCESSFUL,
        CSVSaveService.RESPONSE_CODE,
        CSVSaveService.RESPONSE_MESSAGE,
        CSVSaveService.FAILURE_MESSAGE
    )

    val sut = Top5ErrorsBySamplerConsumer()

    private fun sample(
        label: String = "sample",
        success: Boolean = true,
        responseCode: String = "200",
        responseMessage: String = "",
        failureMessage: String = ""
    ) = Sample(0, metadata, label, success.toString(), responseCode, responseMessage, failureMessage)

    @Test
    fun `summary info data updated with non-controller passing sample`() {
        val summaryInfo = sut.SummaryInfo(false)
        sut.updateData(summaryInfo, sample(success = true))

        val data = summaryInfo.getData()
        assertEquals(1, data.total, "data.total")
    }

    @Test
    fun `summary info data updated with non-controller failing sample`() {
        val summaryInfo = sut.SummaryInfo(false)
        sut.updateData(summaryInfo, sample(success = false, responseCode = "200"))

        val data = summaryInfo.getData()
        assertEquals(1, data.total, "data.total")
        assertEquals(1, data.errors, "data.errors")
        assertEquals(MetricUtils.ASSERTION_FAILED, data.top5ErrorsMetrics[0][0], "data.top5ErrorsMetrics[0][0]")

        val overallData = sut.overallInfo.getData()
        assertEquals(1, overallData.total, "data.total")
        assertEquals(1, overallData.errors, "data.errors")
        assertEquals(
            MetricUtils.ASSERTION_FAILED,
            overallData.top5ErrorsMetrics[0][0],
            "overallData.top5ErrorsMetrics[0][0]"
        )
    }

    @Test
    fun `key from sample is name`() {
        assertEquals("name", sut.getKeyFromSample(sample(label = "name"))) {
            "getKeyFromSample(sample) should return the name of the sample"
        }
    }

    @Test
    fun `there are 3 + 2n expected results title columns`() {
        assertEquals(
            3 + 2 * Top5ErrorsBySamplerConsumer.MAX_NUMBER_OF_ERRORS_IN_TOP,
            sut.createResultTitles().size
        ) {
            ".createResultTitles().size should be 3 + 2 * ${Top5ErrorsBySamplerConsumer.MAX_NUMBER_OF_ERRORS_IN_TOP}"
        }
    }
}
