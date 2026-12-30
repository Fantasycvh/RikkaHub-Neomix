package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardThemeColors
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableRelationMappingTest {
    private fun cell(text: String) = TableCell(listOf(MarkdownInline.Text(text)))

    private fun makeTable(headers: List<String>, rows: List<List<String>>): Table = Table(
        header = headers.map { cell(it) },
        rows = rows.map { r -> (0 until headers.size).map { c -> cell(r.getOrNull(c).orEmpty()) } },
    )

    @Test
    fun `flow units agree with headers and cycles mark only participating rows`() {
        val cfg = TableRelationConfig(TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2)
        val headers = listOf("Source", "Target", "Weight (kg)", "Unit")
        val conflict = makeTable(headers, listOf(listOf("A", "B", "5%", "s")))
        assertEquals("mixed_unit", mapTableToRelation(conflict, cfg, labels).rows.single().reasonCode)
        val seconds = makeTable(headers, listOf(listOf("A", "B", "5", "s")))
        assertEquals("mixed_unit", mapTableToRelation(seconds, cfg.copy(unitCol = 3), labels).rows.single().reasonCode)
        val table = makeTable(headers, listOf(
            listOf("A", "B", "2"), listOf("B", "A", "3"), listOf("B", "C", "4"), listOf("D", "D", "1"),
        ))
        val cycle = mapTableToRelation(table, cfg, labels)
        assertEquals(listOf("cycle", "cycle", "ok", "cycle"), cycle.rows.map { it.reasonCode })
        val network = TableRelationConfig(TableRelationKind.Network, sourceCol = 0, targetCol = 1,
            edgeLabelCol = 2, edgeLabelUnit = cycle.unit, directed = true)
        val edge = mapTableToRelation(table, network, labels).spec!!["edges"]!!.jsonArray.first().jsonObject
        assertEquals("2 kg", edge["label"]!!.jsonPrimitive.content)
    }

    @Test
    fun `levels respect depth and total budgets without repeating all source rows per row`() {
        val levels = (0 until RELATION_MAX_DEPTH).toList()
        val cfg = TableRelationConfig(TableRelationKind.Treemap, treemapMode = TreemapMappingMode.LEVELS,
            levelCols = levels, weightCol = levels.size)
        val headers = levels.map { "Level $it" } + "Weight"
        val table = makeTable(headers, List(200) { levels.map { "Group $it" } + "1" })
        val mapped = mapTableToRelation(table, cfg, labels)
        assertEquals(RelationMapStatus.Ready, mapped.status)
        assertTrue(mapped.rows.all { it.reasonDetail.length < 100 })
        assertEquals(200, mapped.spec!!["nodes"]!!.jsonArray.last().jsonObject["sourceRows"]!!.jsonArray.size)
        val tooLarge = makeTable(listOf("Name", "Weight", "Parent"), listOf(listOf("a", "1e150"), listOf("b", "1e150")))
        for (mode in TreemapMappingMode.entries) {
            val config = cfg.copy(treemapMode = mode, levelCols = listOf(0), weightCol = 1, idCol = 0, parentIdCol = 2)
            val result = mapTableToRelation(tooLarge, config, labels)
            assertEquals(RelationMapStatus.InvalidRows, result.status)
            assertEquals("invalid_weight", result.rows.last().reasonCode)
        }
    }

    private val sankeySample = makeTable(
        listOf("Source", "Target", "Flow (kg)"),
        listOf(listOf("A", "B", "6"), listOf("A", "C", "4"), listOf("B", "D", "5")),
    )

    private val labels = RelationSpecLabels("Title", "Overview", "Adjacency")

    @Test
    fun `explicit column roles are required and conflicts rejected`() {
        val unassigned = TableRelationConfig(kind = TableRelationKind.Sankey)
        assertEquals("incomplete_roles", tableRelationRoleError(unassigned, sankeySample))
        val early = mapTableToRelation(sankeySample, unassigned, labels)
        assertEquals(RelationMapStatus.Incompatible, early.status)
        assertNull(early.spec)

        val conflict = TableRelationConfig(
            kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 0, weightCol = 2,
        )
        assertEquals("role_conflict", tableRelationRoleError(conflict, sankeySample))
        assertEquals(RelationMapStatus.Incompatible, mapTableToRelation(sankeySample, conflict, labels).status)

        val outOfRange = TableRelationConfig(
            kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 9,
        )
        assertEquals("role_conflict", tableRelationRoleError(outOfRange, sankeySample))
    }

    @Test
    fun `sankey sample maps nodes edges unit and stable source rows`() {
        val cfg = TableRelationConfig(
            kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2,
        )
        val res = mapTableToRelation(sankeySample, cfg, labels)
        assertEquals(RelationMapStatus.Ready, res.status)
        assertEquals(4, res.nodeCount)
        assertEquals(3, res.edgeCount)
        assertEquals("kg", res.unit)
        assertEquals(0, res.invalidCount)
        val spec = res.spec!!
        assertEquals("kg", spec["unit"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("A", "B", "C", "D"),
            spec["nodes"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content },
        )
        val edges = spec["edges"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf(1, 2, 3), edges.map { it["sourceRow"]!!.jsonPrimitive.content.toInt() })
        assertEquals(listOf(6.0, 4.0, 5.0), edges.map { it["weight"]!!.jsonPrimitive.double })

        val (mh, mr) = res.statusMatrix("Status") { it.reasonCode }
        assertEquals(listOf("#", "Source", "Target", "Flow (kg)", "Status"), mh)
        assertEquals(3, mr.size)
        assertEquals("1", mr[0].first())
    }

    @Test
    fun `sankey keeps zero weight and parallel rows and rejects invalid or mixed units`() {
        val table = makeTable(
            listOf("S", "T", "W", "U"),
            listOf(
                listOf("A", "B", "6", "kg"),
                listOf("A", "B", "4", "kg"),
                listOf("B", "D", "0", "kg"),
            ),
        )
        val cfg = TableRelationConfig(
            kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2, unitCol = 3,
        )
        val ok = mapTableToRelation(table, cfg, labels)
        assertEquals(RelationMapStatus.Ready, ok.status)
        assertEquals(1, ok.zeroCount)
        assertEquals(3, ok.spec!!["edges"]!!.jsonArray.size)

        val mixed = makeTable(
            listOf("S", "T", "W", "U"),
            listOf(listOf("A", "B", "1", "kg"), listOf("B", "C", "2", "s")),
        )
        val mixedRes = mapTableToRelation(mixed, cfg, labels)
        assertEquals(RelationMapStatus.InvalidRows, mixedRes.status)
        assertNull(mixedRes.spec)
        assertEquals(2, mixedRes.invalidCount)
        assertTrue(mixedRes.rows.all { it.reasonCode == "mixed_unit" })

        val badRows = makeTable(
            listOf("S", "T", "W", "U"),
            listOf(
                listOf("A", "B", "-1", "kg"),
                listOf("A", "B", "NaN", "kg"),
                listOf("", "B", "3", "kg"),
                listOf("A", "C", "2%", "kg"),
                listOf("A", "D", "2", ""),
            ),
        )
        val badRes = mapTableToRelation(badRows, cfg, labels)
        assertEquals(RelationMapStatus.InvalidRows, badRes.status)
        assertNull(badRes.spec)
        assertEquals(
            listOf("negative_weight", "invalid_weight", "empty_source", "mixed_unit", "missing_unit"),
            badRes.rows.map { it.reasonCode },
        )
    }

    @Test
    fun `sankey budgets and cycles never draw a partial graph`() {
        val cfg = TableRelationConfig(kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2)
        val chain = makeTable(
            listOf("S", "T", "W"),
            (0 until 201).map { listOf("u$it", "u${it + 1}", "1") },
        )
        val budget = mapTableToRelation(chain, cfg, labels)
        assertEquals(RelationMapStatus.OverBudget, budget.status)
        assertNull(budget.spec)
        assertEquals(201, budget.rows.size)
        val (mh, mr) = budget.statusMatrix("Status") { it.reasonCode }
        assertEquals(201, mr.size)
        assertEquals(5, mh.size)

        val cyc = makeTable(listOf("S", "T", "W"), listOf(listOf("A", "B", "1"), listOf("B", "A", "1")))
        val cycRes = mapTableToRelation(cyc, cfg, labels)
        assertEquals(RelationMapStatus.Cycle, cycRes.status)
        assertEquals("cycle", cycRes.messageCode)
        assertNotNull(cycRes.spec)

        val self = makeTable(listOf("S", "T", "W"), listOf(listOf("A", "A", "1")))
        val selfRes = mapTableToRelation(self, cfg, labels)
        assertEquals(RelationMapStatus.Cycle, selfRes.status)
        assertEquals("self_loop", selfRes.messageCode)
    }

    @Test
    fun `protected inline content in mapped cells blocks conversion`() {
        val spoilerTable = Table(
            header = listOf(cell("S"), cell("T"), cell("W")),
            rows = listOf(
                listOf(cell("A"), cell("B"), TableCell(listOf(MarkdownInline.Spoiler(listOf(MarkdownInline.Text("5")))))),
            ),
        )
        val cfg = TableRelationConfig(kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2)
        val res = mapTableToRelation(spoilerTable, cfg, labels)
        assertEquals(RelationMapStatus.InvalidRows, res.status)
        assertEquals("protected_cell", res.rows.single().reasonCode)
    }

    @Test
    fun `treemap flat sums leaves checks declared totals and flags tree errors`() {
        val baseRows = listOf(
            listOf("root", "", "Root", ""),
            listOf("a", "root", "A", "5"),
            listOf("a1", "a", "A1", "2"),
            listOf("a2", "a", "A2", "3"),
            listOf("b", "root", "B", "5"),
        )
        val cfg = TableRelationConfig(
            kind = TableRelationKind.Treemap,
            idCol = 0, parentIdCol = 1, labelCol = 2, weightCol = 3,
        )
        val ok = mapTableToRelation(makeTable(listOf("ID", "P", "L", "W"), baseRows), cfg, labels)
        assertEquals(RelationMapStatus.Ready, ok.status)
        assertEquals(0, ok.totalMismatchCount)
        assertEquals(5, ok.nodeCount)

        val mismatched = baseRows.map { r -> if (r[0] == "a") r.toMutableList().apply { this[3] = "99" }.toList() else r }
        val mm = mapTableToRelation(makeTable(listOf("ID", "P", "L", "W"), mismatched), cfg, labels)
        assertEquals(RelationMapStatus.Ready, mm.status)
        assertEquals(1, mm.totalMismatchCount)
        val nodeA = mm.spec!!["nodes"]!!.jsonArray.map { it.jsonObject }.single { it["id"]!!.jsonPrimitive.content == "a" }
        assertEquals(99.0, nodeA["weight"]!!.jsonPrimitive.double, 1e-9)

        val orphan = mapTableToRelation(
            makeTable(listOf("ID", "P", "L", "W"), listOf(listOf("x", "ghost", "X", "1"))), cfg, labels,
        )
        assertEquals(RelationMapStatus.InvalidRows, orphan.status)
        assertEquals("orphan", orphan.rows.single().reasonCode)
        assertEquals("ghost", orphan.rows.single().reasonDetail)

        val dup = mapTableToRelation(
            makeTable(
                listOf("ID", "P", "L", "W"),
                listOf(listOf("x", "", "X", "1"), listOf("x", "", "X2", "2")),
            ),
            cfg, labels,
        )
        assertEquals(RelationMapStatus.InvalidRows, dup.status)
        assertTrue(dup.rows.all { it.reasonCode == "duplicate_id" })

        val deepRows = (0..13).map { i ->
            listOf("d$i", if (i == 0) "" else "d${i - 1}", "L$i", if (i == 13) "1" else "")
        }
        val deep = mapTableToRelation(makeTable(listOf("ID", "P", "L", "W"), deepRows), cfg, labels)
        assertEquals(RelationMapStatus.InvalidRows, deep.status)
        assertTrue(deep.rows.any { it.reasonCode == "depth" })

        val over = mapTableToRelation(
            makeTable(listOf("ID", "P", "L", "W"), (0 until 101).map { listOf("k$it", "", "K$it", "1") }),
            cfg, labels,
        )
        assertEquals(RelationMapStatus.OverBudget, over.status)
        assertNull(over.spec)
    }

    @Test
    fun `treemap levels merge same path rows and separate same label in different branches`() {
        val table = makeTable(
            listOf("L1", "L2", "W"),
            listOf(
                listOf("甲", "同名", "2"),
                listOf("乙", "同名", "7"),
                listOf("甲", "同名", "3"),
            ),
        )
        val cfg = TableRelationConfig(
            kind = TableRelationKind.Treemap,
            treemapMode = TreemapMappingMode.LEVELS,
            levelCols = listOf(0, 1),
            weightCol = 2,
        )
        val res = mapTableToRelation(table, cfg, labels)
        assertEquals(RelationMapStatus.Ready, res.status)
        val nodes = res.spec!!["nodes"]!!.jsonArray.map { it.jsonObject }
        assertEquals(4, nodes.size)
        val sameLabelNodes = nodes.filter { it["label"]!!.jsonPrimitive.content == "同名" }
        assertEquals(2, sameLabelNodes.size)
        assertEquals(2, sameLabelNodes.map { it["id"]!!.jsonPrimitive.content }.toSet().size)
        val weights = sameLabelNodes.map { it["weight"]!!.jsonPrimitive.double }.sorted()
        assertEquals(listOf(5.0, 7.0), weights)
        assertTrue(res.rows[0].reasonDetail.startsWith("merged_rows:"))
        assertEquals(RelationRowStatus.Valid, res.rows[0].status)

        val roleErr = tableRelationRoleError(cfg.copy(levelCols = listOf(0), weightCol = 0), table)
        assertEquals("role_conflict", roleErr)
    }

    @Test
    fun `network preserves undirected default cycles parallel edges self loops and labels`() {
        val table = makeTable(
            listOf("S", "T", "Rel", "Grp"),
            listOf(
                listOf("A", "B", "关系1", "g1"),
                listOf("A", "B", "关系2", "g1"),
                listOf("A", "A", "自检", "g1"),
            ),
        )
        val cfg = TableRelationConfig(
            kind = TableRelationKind.Network, sourceCol = 0, targetCol = 1, edgeLabelCol = 2, groupCol = 3,
        )
        val res = mapTableToRelation(table, cfg, labels)
        assertEquals(RelationMapStatus.Ready, res.status)
        val spec = res.spec!!
        assertEquals(false, spec["directed"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("Adjacency", spec["adjacencyLabel"]!!.jsonPrimitive.content)
        val edges = spec["edges"]!!.jsonArray.map { it.jsonObject }
        assertEquals(3, edges.size)
        assertEquals("关系1", edges[0]["label"]!!.jsonPrimitive.content)
        assertEquals("关系2", edges[1]["label"]!!.jsonPrimitive.content)
        assertEquals("self_loop", res.rows[2].reasonCode)
        assertEquals(RelationRowStatus.Valid, res.rows[2].status)
    }

    @Test
    fun `C1 injection is escaped in JSON and HTML and static fallback has no script`() {
        val evil = "</script><script>alert(1)</script>"
        val table = makeTable(listOf("S", "T", "W"), listOf(listOf(evil, "B", "6")))
        val cfg = TableRelationConfig(kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2)
        val res = mapTableToRelation(table, cfg, labels)
        assertEquals(RelationMapStatus.Ready, res.status)
        val html = buildRelationInteractiveHtml(TableRelationKind.Sankey, res.spec!!, res.headers, res.rawRows)
        val jsonBlock = Regex("""<script type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)!!.groupValues[1]
        assertFalse(jsonBlock.lowercase().contains("</script"))
        assertTrue(jsonBlock.contains("\\u003c"))
        assertTrue(html.contains("&lt;/script&gt;"))
        assertTrue(CARD_ASSET_BASE_URL in html)
        assertTrue(html.contains("<table"))

        val staticHtml = buildRelationStaticHtml("T", "notice", res.headers, res.rawRows)
        assertFalse(staticHtml.lowercase().contains("<script"))
        assertTrue(staticHtml.contains("&lt;/script&gt;"))

        val theme = CardThemeColors(dark = false, colors = mapOf("--md-background" to "#FFFFFF", "--md-surface" to "#FFFFFF"))
        val doc = CardDocumentBuilder.buildDocument(html, theme, allowExternalResources = false)
        val offline = inlineCardLocalAssets(doc) { path ->
            if (path == "rikka-edu.min.js") "window.RikkaEdu={sankey:function(){}};".toByteArray() else null
        }
        assertFalse(offline.contains("<script src="))
        assertTrue(offline.contains("window.RikkaEdu={sankey:function(){}};"))
        assertTrue(offline.contains("<table"))
    }

    @Test
    fun `raw csv never contains status column`() {
        val csv = buildMarkdownTableCsv(sankeySample)
        assertFalse(csv.contains("Row status"))
        assertTrue(csv.startsWith("Source,Target,Flow (kg)"))
        assertEquals(4, csv.trim().lines().size)
    }
}
