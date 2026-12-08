package com.vyra.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Android merges the texts of all modules by name, and one silently replaces the other. The same
 * name may be used twice only for the same text.
 */
class StringNamesTest {
    private val project = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private fun clashes(folder: String): Map<String, Set<String>> {
        val files = listOf("app", "core", "feature").flatMap { root ->
            File(project, root).walkTopDown().onEnter { it.name != "build" }
                .filter { it.path.endsWith("src/main/res/$folder/strings.xml") }
        }
        assertTrue("No texts found in $folder", files.isNotEmpty())
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return files.flatMap { file ->
            val nodes = parser.parse(file).documentElement.childNodes
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
                .map { it.getAttribute("name") to it.textContent.trim() }
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }.filterValues { it.size > 1 }
    }

    @Test fun `no two modules use one name for different texts`() {
        assertEquals(emptyMap<String, Set<String>>(), clashes("values"))
        assertEquals(emptyMap<String, Set<String>>(), clashes("values-sw"))
    }
}
