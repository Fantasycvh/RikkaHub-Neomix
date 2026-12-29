package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.parseMarkdown
import me.rerere.bettertext.markdown.plainText
import org.junit.Assert.*
import org.junit.Test

class StructuredMarkdownExtractionTest {
    @Test
    fun `heading introduction precedes every section and mixed panels keep source order`() {
        for (name in listOf("steps", "timeline", "tabs", "compare")) {
            val source = "::: $name\nIntroduction\n\n### Alpha\nOne\n\n### Beta\nTwo\n:::"
            val children = (parseMarkdown(source).blocks.single() as MarkdownBlock.CustomContainer).children
            assertEquals(listOf(children.first()), sectionIntroduction(children))
            val html = org.jsoup.Jsoup.parse(generateMarkdownHtml(source)).text()
            assertTrue(html, html.indexOf("Introduction") in 0 until html.indexOf("Alpha"))
            assertEquals(html.indexOf("Introduction"), html.lastIndexOf("Introduction"))
        }
        for ((name, child) in listOf("tabs" to "tab", "compare" to "item")) {
            val source = "::: $name\nBefore\n\n::: $child Alpha\nInside\n:::\n\nAfter\n:::"
            val children = (parseMarkdown(source).blocks.single() as MarkdownBlock.CustomContainer).children
            assertTrue(children.any { it is MarkdownBlock.CustomContainer })
            assertTrue((if (name == "tabs") extractTabItems(children) else extractCompareItems(children)).isEmpty())
            val html = org.jsoup.Jsoup.parse(generateMarkdownHtml(source)).text()
            assertTrue(html, html.indexOf("Before") in 0 until html.indexOf("Inside"))
            assertTrue(html, html.indexOf("Inside") < html.indexOf("After"))
        }
    }

    @Test
    fun `extractStepItems handles list and heading layouts`() {
        val listSteps = parseMarkdown("::: steps\n1. One\n   detail\n2. Two\n:::").blocks.single() as MarkdownBlock.CustomContainer
        val items1 = extractStepItems(listSteps.children)
        assertEquals(2, items1.size)
        assertTrue(items1[0].title.isEmpty())

        val headingSteps = parseMarkdown(
            """
            ::: steps Deploy
            ### 1. Build
            Compile APK
            #### Subnote
            Keep key
            ### 2. Verify
            Install on device
            :::
            """.trimIndent(),
        ).blocks.single() as MarkdownBlock.CustomContainer
        val items2 = extractStepItems(headingSteps.children)
        assertEquals(2, items2.size)
        assertEquals("1. Build", items2[0].title.plainText())
        assertEquals(3, items2[0].body.size)
        assertEquals("2. Verify", items2[1].title.plainText())
    }

    @Test
    fun `extractTimelineItems splits leading time tags from headings and lists`() {
        val tl = parseMarkdown(
            """
            ::: timeline
            ### 2025-12 · Alpha
            Initial build
            ### [Beta] Public preview
            Added tabs
            :::
            """.trimIndent(),
        ).blocks.single() as MarkdownBlock.CustomContainer
        val items = extractTimelineItems(tl.children)
        assertEquals(2, items.size)
        assertEquals("2025-12", items[0].tag)
        assertEquals("Alpha", items[0].title.plainText())
        assertEquals("Beta", items[1].tag)
        assertEquals("Public preview", items[1].title.plainText())
    }

    @Test
    fun `extractTabItems and extractCompareItems support nested children and headings`() {
        val nestedTabs = parseMarkdown(
            """
            ::: tabs
            ::: tab Win
            winget
            :::
            ::: tab Linux
            curl
            :::
            :::
            """.trimIndent(),
        ).blocks.single() as MarkdownBlock.CustomContainer
        val tabs1 = extractTabItems(nestedTabs.children)
        assertEquals(listOf("Win", "Linux"), tabs1.map { it.title.plainText() })

        val headingTabs = parseMarkdown(
            """
            ::: tabs
            ### macOS
            brew
            #### Note
            ARM64
            ### Windows
            scoop
            :::
            """.trimIndent(),
        ).blocks.single() as MarkdownBlock.CustomContainer
        val tabs2 = extractTabItems(headingTabs.children)
        assertEquals(listOf("macOS", "Windows"), tabs2.map { it.title.plainText() })
        assertEquals(3, tabs2[0].body.size)

        val compare = parseMarkdown(
            """
            ::: compare
            ::: option Fast
            Low latency
            :::
            ::: col Cheap
            Lower cost
            :::
            :::
            """.trimIndent(),
        ).blocks.single() as MarkdownBlock.CustomContainer
        val cmp = extractCompareItems(compare.children)
        assertEquals(listOf("Fast", "Cheap"), cmp.map { it.title.plainText() })
    }

    @Test
    fun `parseFileTree handles unicode box drawing indented trees comments and rejects invalid code`() {
        val treeText = """
            RikkaHub/
            ├── app/              # Android app module
            │   ├── build.gradle.kts
            │   └── src/
            │       └── Main.kt   // entrypoint
            └── README.md
        """.trimIndent()
        val parsed = parseFileTree(treeText)
        assertNotNull(parsed)
        val root = parsed!!.single()
        assertEquals("RikkaHub", root.name)
        assertTrue(root.isDirectory)
        assertEquals(listOf("app", "README.md"), root.children.map { it.name })
        val appDir = root.children[0]
        assertEquals("Android app module", appDir.comment)
        assertEquals(listOf("build.gradle.kts", "src"), appDir.children.map { it.name })
        assertEquals("entrypoint", appDir.children[1].children[0].comment)

        val indented = parseFileTree("docs/\n  drafts/\n    plan.md\n  README.md")
        assertNotNull(indented)
        assertEquals(2, indented!!.single().children.size)

        assertNull(parseFileTree("fun main() {\n    println(1)\n}"))
        assertNull(parseFileTree("just plain text"))
        assertNull(parseFileTree(""))
    }
}
