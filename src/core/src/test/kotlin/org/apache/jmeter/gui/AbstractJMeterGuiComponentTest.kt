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

package org.apache.jmeter.gui

import org.apache.jmeter.testelement.TestElement
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.BorderLayout
import java.awt.Container
import java.awt.image.BufferedImage
import javax.swing.JPopupMenu
import javax.swing.JScrollPane

class AbstractJMeterGuiComponentTest {
    private open class TestGui : AbstractJMeterGuiComponent() {
        override fun getLabelResource(): String = "dummy_element_for_tests"

        override fun createTestElement(): TestElement = TODO()

        override fun modifyTestElement(element: TestElement?) = TODO()

        override fun createPopupMenu(): JPopupMenu = TODO()

        override fun getMenuCategories(): MutableCollection<String> = TODO()
    }

    @Test
    fun isEnabled() {
        val element = TestGui()

        assertTrue(element.isEnabled, "element.isEnabled after creation of the element")

        element.clearGui()
        assertTrue(element.isEnabled, "element.isEnabled after element.clearGui()")
    }

    /**
     * See https://github.com/apache/jmeter/issues/6244: after the window was maximized and restored,
     * the editor stayed as wide as the maximized window, with a horizontal scroll bar.
     */
    @Test
    fun `title panel gets narrower again after it was shown wider`() {
        val element = object : TestGui() {
            init {
                layout = BorderLayout()
                add(makeTitlePanel(), BorderLayout.NORTH)
            }
        }
        val scrollPane = JScrollPane(element)

        // validate() does nothing for components which are not displayed, so lay them out directly,
        // after dropping the sizes the layouts have cached, as resizing a window does
        fun Container.layOutTree() {
            invalidate()
            doLayout()
            components.filterIsInstance<Container>().forEach { it.layOutTree() }
        }

        // A line-wrapping text area learns its width when it is painted
        fun showAt(width: Int) {
            scrollPane.setSize(width, 600)
            scrollPane.layOutTree()
            val image = BufferedImage(width, 600, BufferedImage.TYPE_INT_RGB)
            val graphics = image.createGraphics()
            try {
                scrollPane.paint(graphics)
            } finally {
                graphics.dispose()
            }
        }

        showAt(800)
        showAt(2500)
        showAt(800)

        assertTrue(
            element.preferredSize.width <= scrollPane.viewport.width,
            "preferred width of the editor (${element.preferredSize.width}) should fit into " +
                "the visible width (${scrollPane.viewport.width}) after the window got narrower again"
        )
    }
}
