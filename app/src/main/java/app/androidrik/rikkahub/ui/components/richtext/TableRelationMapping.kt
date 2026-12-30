package app.androidrik.rikkahub.ui.components.richtext

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.plainText

internal const val RELATION_MAX_NODES = 100
internal const val RELATION_MAX_EDGES = 200
internal const val RELATION_MAX_DEPTH = 12
private const val MAX_RELATION_WEIGHT = 1e150
private val relationNumberRegex = Regex("""[+-]?(?:(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?""")

internal enum class TableRelationKind { Sankey, Treemap, Network }

internal enum class TreemapMappingMode { FLAT, LEVELS }

internal enum class RelationMapStatus { Ready, InvalidRows, OverBudget, Cycle, Incompatible }

internal enum class RelationRowStatus { Valid, ZeroWeight, Invalid }

internal data class TableRelationConfig(
    val kind: TableRelationKind,
    val sourceCol: Int? = null,
    val targetCol: Int? = null,
    val weightCol: Int? = null,
    val unitCol: Int? = null,
    val treemapMode: TreemapMappingMode = TreemapMappingMode.FLAT,
    val idCol: Int? = null,
    val parentIdCol: Int? = null,
    val labelCol: Int? = null,
    val levelCols: List<Int> = emptyList(),
    val edgeLabelCol: Int? = null,
    val groupCol: Int? = null,
    val directed: Boolean = false,
    val layout: String = "auto",
    val edgeLabelUnit: String = "",
)

internal data class RelationSpecLabels(
    val title: String = "Relation Diagram",
    val overviewLabel: String = "Overview",
    val adjacencyLabel: String = "Adjacency list",
)

internal data class RelationRowReport(
    val rowNumber: Int,
    val cells: List<String>,
    val status: RelationRowStatus,
    val reasonCode: String,
    val reasonDetail: String = "",
)

internal data class TableRelationResult(
    val config: TableRelationConfig,
    val status: RelationMapStatus,
    val headers: List<String>,
    val rows: List<RelationRowReport>,
    val spec: JsonObject?,
    val unit: String = "",
    val nodeCount: Int = 0,
    val edgeCount: Int = 0,
    val messageCode: String = "",
    val totalMismatchCount: Int = 0,
) {
    val invalidCount: Int get() = rows.count { it.status == RelationRowStatus.Invalid }
    val zeroCount: Int get() = rows.count { it.status == RelationRowStatus.ZeroWeight }
    val rawRows: List<List<String>> get() = rows.map { it.cells }

    fun statusMatrix(statusHeader: String, statusText: (RelationRowReport) -> String): Pair<List<String>, List<List<String>>> {
        val matrixHeaders = listOf("#") + headers + listOf(statusHeader)
        val matrixRows = rows.map { r -> listOf(r.rowNumber.toString()) + r.cells + listOf(statusText(r)) }
        return matrixHeaders to matrixRows
    }

    fun specWithTable(matrixHeaders: List<String>, matrixRows: List<List<String>>): JsonObject? {
        val base = spec ?: return null
        return buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            putJsonObject("table") {
                putJsonArray("headers") { matrixHeaders.forEach { add(it) } }
                putJsonArray("rows") {
                    matrixRows.forEach { row ->
                        add(buildJsonArray { row.forEach { add(it) } })
                    }
                }
            }
        }
    }
}

private class MutableRowNote(val cells: List<String>, val protectedFlags: List<Boolean>, var reason: String? = null, var detail: String = "")

private fun parseRelationWeight(raw: String): Triple<Double?, String?, Boolean> {
    val text = raw.trim().replace('−', '-')
    val hasPercent = text.endsWith('%') || text.endsWith('％')
    val digits = (if (hasPercent) text.dropLast(1).trimEnd() else text)
    if (!relationNumberRegex.matches(digits)) return Triple(null, "invalid_weight", hasPercent)
    val normalized = digits.replace(",", "")
    val value = normalized.toDoubleOrNull() ?: return Triple(null, "invalid_weight", hasPercent)
    if (!value.isFinite() || value > MAX_RELATION_WEIGHT) return Triple(null, "invalid_weight", hasPercent)
    if (value == 0.0 && normalized.substringBefore('e').substringBefore('E').any { it in '1'..'9' }) {
        return Triple(null, "invalid_weight", hasPercent)
    }
    if (value < 0.0) return Triple(null, "negative_weight", hasPercent)
    return Triple(value, null, hasPercent)
}

private fun relationRoleError(config: TableRelationConfig, columnCount: Int): String? {
    fun ok(idx: Int?): Boolean = idx != null && idx in 0 until columnCount
    fun distinct(indices: List<Int?>): Boolean {
        val nonNull = indices.filterNotNull()
        return nonNull.distinct().size == nonNull.size
    }
    return when (config.kind) {
        TableRelationKind.Sankey -> when {
            config.sourceCol == null || config.targetCol == null || config.weightCol == null -> "incomplete_roles"
            !ok(config.sourceCol) || !ok(config.targetCol) || !ok(config.weightCol) -> "role_conflict"
            config.unitCol != null && !ok(config.unitCol) -> "role_conflict"
            !distinct(listOf(config.sourceCol, config.targetCol, config.weightCol, config.unitCol)) -> "role_conflict"
            else -> null
        }
        TableRelationKind.Treemap -> if (config.treemapMode == TreemapMappingMode.FLAT) {
            when {
                config.idCol == null || config.parentIdCol == null || config.weightCol == null -> "incomplete_roles"
                !ok(config.idCol) || !ok(config.parentIdCol) || !ok(config.weightCol) -> "role_conflict"
                config.labelCol != null && !ok(config.labelCol) -> "role_conflict"
                !distinct(listOf(config.idCol, config.parentIdCol, config.weightCol, config.labelCol)) -> "role_conflict"
                else -> null
            }
        } else {
            when {
                config.levelCols.isEmpty() || config.levelCols.size > RELATION_MAX_DEPTH || config.weightCol == null -> "incomplete_roles"
                config.levelCols.any { it !in 0 until columnCount } || config.weightCol !in 0 until columnCount -> "role_conflict"
                config.levelCols.distinct().size != config.levelCols.size || config.weightCol in config.levelCols -> "role_conflict"
                else -> null
            }
        }
        TableRelationKind.Network -> when {
            config.sourceCol == null || config.targetCol == null -> "incomplete_roles"
            !ok(config.sourceCol) || !ok(config.targetCol) -> "role_conflict"
            config.edgeLabelCol != null && !ok(config.edgeLabelCol) -> "role_conflict"
            config.groupCol != null && !ok(config.groupCol) -> "role_conflict"
            !distinct(listOf(config.sourceCol, config.targetCol, config.edgeLabelCol, config.groupCol)) -> "role_conflict"
            else -> null
        }
    }
}

internal fun tableRelationRoleError(config: TableRelationConfig, table: Table): String? {
    val columnCount = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    return relationRoleError(config, columnCount)
}

internal fun mapTableToRelation(
    table: Table,
    config: TableRelationConfig,
    labels: RelationSpecLabels = RelationSpecLabels(),
): TableRelationResult {
    val columnCount = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    val headers = (0 until columnCount).map { i ->
        val cell = table.header.getOrNull(i)
        if (cell != null && readableChartContent(cell.content)) cell.content.plainText().trim().ifEmpty { "Column ${i + 1}" }
        else "Column ${i + 1}"
    }
    val notes = table.rows.mapIndexed { rowIdx, row ->
        val cells = ArrayList<String>(columnCount)
        val protectedFlags = ArrayList<Boolean>(columnCount)
        for (c in 0 until columnCount) {
            val cell = row.getOrNull(c)
            val readable = cell != null && readableChartContent(cell.content)
            cells += if (readable) cell.content.plainText().trim() else ""
            protectedFlags += !readable
        }
        MutableRowNote(cells, protectedFlags)
    }
    val roleErr = relationRoleError(config, columnCount)
    if (columnCount == 0 || notes.isEmpty()) {
        return TableRelationResult(config, RelationMapStatus.Incompatible, headers, emptyList(), null, messageCode = "empty_table")
    }
    if (roleErr != null) {
        return TableRelationResult(
            config, RelationMapStatus.Incompatible, headers,
            notes.mapIndexed { i, n -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Invalid, roleErr) },
            null, messageCode = roleErr,
        )
    }
    val weightHeaderUnit = headerUnit(headers.getOrElse(config.weightCol ?: -1) { "" })
    val headerUnitSymbol = when (weightHeaderUnit) {
        is ColumnUnit.Known -> weightHeaderUnit.symbol
        is ColumnUnit.Percent -> "%"
        ColumnUnit.Unknown -> ""
    }

    val result = when (config.kind) {
        TableRelationKind.Sankey -> mapSankeyRows(notes, config, headerUnitSymbol, labels)
        TableRelationKind.Treemap -> mapTreemapRows(notes, config, headerUnitSymbol, labels)
        TableRelationKind.Network -> mapNetworkRows(notes, config, labels)
    }
    return result.copy(
        headers = headers,
        rows = result.rows.mapIndexed { i, r -> r.copy(cells = notes[i].cells) },
    )
}

private fun mapSankeyRows(
    notes: List<MutableRowNote>,
    config: TableRelationConfig,
    headerUnitSymbol: String,
    labels: RelationSpecLabels,
): TableRelationResult {
    val sourceCol = config.sourceCol!!
    val targetCol = config.targetCol!!
    val weightCol = config.weightCol!!
    val unitCol = config.unitCol
    val weights = DoubleArray(notes.size)
    val rowUnits = arrayOfNulls<String>(notes.size)

    notes.forEachIndexed { i, n ->
        if (listOfNotNull(sourceCol, targetCol, weightCol, unitCol).any { n.protectedFlags[it] }) {
            n.reason = "protected_cell"
            return@forEachIndexed
        }
        val from = n.cells[sourceCol]
        val to = n.cells[targetCol]
        if (from.isEmpty()) { n.reason = "empty_source"; return@forEachIndexed }
        if (to.isEmpty()) { n.reason = "empty_target"; return@forEachIndexed }
        val (w, wErr, hasPct) = parseRelationWeight(n.cells[weightCol])
        if (wErr != null || w == null) { n.reason = wErr ?: "invalid_weight"; return@forEachIndexed }
        val unit = if (unitCol != null) {
            val raw = n.cells[unitCol].trim()
            when (val known = headerUnit("($raw)")) {
                is ColumnUnit.Known -> known.symbol
                ColumnUnit.Percent -> "%"
                ColumnUnit.Unknown -> raw
            }
        } else if (hasPct) "%" else headerUnitSymbol
        if (unitCol != null && unit.isEmpty()) { n.reason = "missing_unit"; return@forEachIndexed }
        if ((hasPct && unit != "%") || (headerUnitSymbol.isNotEmpty() && headerUnitSymbol != unit)) {
            n.reason = "mixed_unit"
            n.detail = listOfNotNull(headerUnitSymbol.takeIf { it.isNotEmpty() }, unit, "%".takeIf { hasPct }).distinct().joinToString(", ")
            return@forEachIndexed
        }
        weights[i] = w
        rowUnits[i] = unit
    }

    val activeUnits = notes.indices.filter { notes[it].reason == null }.map { rowUnits[it].orEmpty() }.toSet()
    if (activeUnits.size > 1) {
        val detail = activeUnits.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { activeUnits.first() }
        notes.forEach { n -> if (n.reason == null) { n.reason = "mixed_unit"; n.detail = detail } }
    }

    val validEndpointIds = LinkedHashSet<String>()
    notes.forEach { n ->
        val f = n.cells[sourceCol]
        val t = n.cells[targetCol]
        if (f.isNotEmpty() && t.isNotEmpty() && !n.protectedFlags[sourceCol] && !n.protectedFlags[targetCol]) {
            validEndpointIds.add(f)
            validEndpointIds.add(t)
        }
    }
    val reports = notes.mapIndexed { i, n ->
        when {
            n.reason != null -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Invalid, n.reason!!, n.detail)
            weights[i] == 0.0 -> RelationRowReport(i + 1, n.cells, RelationRowStatus.ZeroWeight, "zero_weight")
            else -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Valid, "ok")
        }
    }
    val unit = rowUnits.filterNotNull().firstOrNull { it.isNotEmpty() } ?: ""

    if (validEndpointIds.size > RELATION_MAX_NODES || notes.size > RELATION_MAX_EDGES) {
        return TableRelationResult(
            config, RelationMapStatus.OverBudget, emptyList(), reports, null,
            unit = unit, nodeCount = validEndpointIds.size, edgeCount = notes.size, messageCode = "over_budget",
        )
    }
    if (notes.any { it.reason != null }) {
        return TableRelationResult(
            config, RelationMapStatus.InvalidRows, emptyList(), reports, null,
            unit = unit, nodeCount = validEndpointIds.size, edgeCount = notes.size, messageCode = "invalid_rows",
        )
    }

    val edgesJson = buildJsonArray {
        notes.forEachIndexed { idx, n ->
            add(buildJsonObject {
                put("from", n.cells[sourceCol])
                put("to", n.cells[targetCol])
                put("weight", weights[idx])
                if (unit.isNotEmpty()) put("unit", rowUnits[idx] ?: unit)
                put("sourceRow", idx + 1)
            })
        }
    }
    val spec = buildJsonObject {
        put("title", labels.title)
        if (unit.isNotEmpty()) put("unit", unit)
        putJsonArray("nodes") {
            validEndpointIds.forEach { id -> add(buildJsonObject { put("id", id); put("label", id) }) }
        }
        put("edges", edgesJson)
    }

    // Within the 100-node / 200-edge budget, check each edge for a return path.
    // Topological leftovers alone would also flag rows downstream of the cycle.
    val adjacency = notes.groupBy({ it.cells[sourceCol] }, { it.cells[targetCol] })
    fun onCycle(from: String, to: String): Boolean {
        val pending = ArrayDeque<String>()
        val seen = mutableSetOf<String>()
        pending.addLast(to)
        while (pending.isNotEmpty()) {
            val id = pending.removeLast()
            if (id == from) return true
            if (seen.add(id)) pending.addAll(adjacency[id].orEmpty())
        }
        return false
    }
    val annotated = reports.map { row ->
        if (!onCycle(row.cells[sourceCol], row.cells[targetCol])) row
        else row.copy(status = RelationRowStatus.Invalid, reasonCode = "cycle")
    }
    if (annotated.any { it.reasonCode == "cycle" }) {
        val cycleCode = if (notes.any { it.cells[sourceCol] == it.cells[targetCol] }) "self_loop" else "cycle"
        return TableRelationResult(
            config, RelationMapStatus.Cycle, emptyList(), annotated, spec,
            unit = unit, nodeCount = validEndpointIds.size, edgeCount = notes.size, messageCode = cycleCode,
        )
    }

    return TableRelationResult(
        config, RelationMapStatus.Ready, emptyList(), reports, spec,
        unit = unit, nodeCount = validEndpointIds.size, edgeCount = notes.size,
    )
}

private fun mapTreemapRows(
    notes: List<MutableRowNote>,
    config: TableRelationConfig,
    headerUnitSymbol: String,
    labels: RelationSpecLabels,
): TableRelationResult {
    if (config.treemapMode == TreemapMappingMode.FLAT) {
        return mapTreemapFlat(notes, config, headerUnitSymbol, labels)
    }
    return mapTreemapLevels(notes, config, headerUnitSymbol, labels)
}

private fun mapTreemapFlat(
    notes: List<MutableRowNote>,
    config: TableRelationConfig,
    headerUnitSymbol: String,
    labels: RelationSpecLabels,
): TableRelationResult {
    val idCol = config.idCol!!
    val parentCol = config.parentIdCol!!
    val weightCol = config.weightCol!!
    val labelCol = config.labelCol
    val idsPerRow = ArrayList<String>(notes.size)
    val parentsPerRow = ArrayList<String?>(notes.size)
    val idCounts = HashMap<String, Int>()

    notes.forEachIndexed { i, n ->
        if (listOfNotNull(idCol, parentCol, weightCol, labelCol).any { n.protectedFlags[it] }) {
            n.reason = "protected_cell"
            idsPerRow += ""
            parentsPerRow += null
            return@forEachIndexed
        }
        val id = n.cells[idCol]
        val parent = n.cells[parentCol].ifEmpty { null }
        idsPerRow += id
        parentsPerRow += parent
        if (id.isEmpty()) n.reason = "empty_id"
        else idCounts[id] = (idCounts[id] ?: 0) + 1
    }
    idsPerRow.forEachIndexed { i, id ->
        if (id.isNotEmpty() && (idCounts[id] ?: 0) > 1 && notes[i].reason == null) notes[i].reason = "duplicate_id"
    }

    val allIds = idCounts.keys.toSet()
    val childCounts = HashMap<String, Int>()
    parentsPerRow.forEach { p -> if (p != null) childCounts[p] = (childCounts.getOrDefault(p, 0) + 1) }
    val weights = arrayOfNulls<Double>(notes.size)
    val rowUnits = arrayOfNulls<String>(notes.size)

    notes.forEachIndexed { i, n ->
        if (n.reason != null) return@forEachIndexed
        val id = idsPerRow[i]
        val parent = parentsPerRow[i]
        if (parent != null && parent !in allIds) {
            n.reason = "orphan"
            n.detail = parent
            return@forEachIndexed
        }
        val isNonLeaf = (childCounts[id] ?: 0) > 0
        val rawW = n.cells[weightCol]
        if (isNonLeaf && rawW.isEmpty()) {
            weights[i] = null
            rowUnits[i] = headerUnitSymbol
            return@forEachIndexed
        }
        val (w, wErr, hasPct) = parseRelationWeight(rawW)
        if (wErr != null || w == null) { n.reason = wErr ?: "invalid_weight"; return@forEachIndexed }
        val unit = if (hasPct) "%" else headerUnitSymbol
        if (hasPct && headerUnitSymbol.isNotEmpty() && headerUnitSymbol != "%") {
            n.reason = "mixed_unit"
            n.detail = "$headerUnitSymbol, %"
            return@forEachIndexed
        }
        weights[i] = w
        rowUnits[i] = unit
    }

    val activeUnits = notes.indices.filter { notes[it].reason == null && weights[it] != null }.map { rowUnits[it].orEmpty() }.toSet()
    if (activeUnits.size > 1) {
        val detail = activeUnits.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { activeUnits.first() }
        notes.forEachIndexed { i, n -> if (n.reason == null && weights[i] != null) { n.reason = "mixed_unit"; n.detail = detail } }
    }

    // Parent-chain cycle detection (first row per unique id) and depth check.
    val firstRowById = LinkedHashMap<String, Int>()
    idsPerRow.forEachIndexed { i, id -> if (id.isNotEmpty() && id !in firstRowById) firstRowById[id] = i }
    val parentById = HashMap<String, String?>()
    firstRowById.forEach { (id, r) -> parentById[id] = parentsPerRow[r] }
    val cycleIds = mutableSetOf<String>()
    val depthMemo = HashMap<String, Int>()
    for (startId in firstRowById.keys) {
        if (depthMemo.containsKey(startId)) continue
        val path = ArrayList<String>()
        val localIndex = HashMap<String, Int>()
        var cur: String? = startId
        while (cur != null && !depthMemo.containsKey(cur)) {
            val seenAt = localIndex.put(cur, path.size)
            if (seenAt != null) {
                cycleIds.addAll(path.subList(seenAt, path.size))
                break
            }
            path += cur
            cur = parentById[cur]
        }
        path.asReversed().forEach { id ->
            val p = parentById[id]
            val base = if (p != null && depthMemo.containsKey(p)) depthMemo[p]!! else -1
            depthMemo[id] = base + 1
        }
    }
    cycleIds.forEach { cid ->
        val r = firstRowById[cid] ?: return@forEach
        if (notes[r].reason == null) notes[r].reason = "cycle"
    }
    firstRowById.forEach { (id, r) ->
        val d = depthMemo[id] ?: 0
        if (d > RELATION_MAX_DEPTH && notes[r].reason == null) notes[r].reason = "depth"
    }

    checkLeafTotal(notes) { i ->
        if ((childCounts[idsPerRow[i]] ?: 0) == 0) weights[i] ?: 0.0 else 0.0
    }
    val reports = notes.mapIndexed { i, n ->
        when {
            n.reason != null -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Invalid, n.reason!!, n.detail)
            (childCounts[idsPerRow[i]] ?: 0) == 0 && weights[i] == 0.0 ->
                RelationRowReport(i + 1, n.cells, RelationRowStatus.ZeroWeight, "zero_weight")
            else -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Valid, "ok")
        }
    }
    val unit = rowUnits.filterNotNull().firstOrNull { it.isNotEmpty() } ?: ""

    if (allIds.size > RELATION_MAX_NODES) {
        return TableRelationResult(
            config, RelationMapStatus.OverBudget, emptyList(), reports, null,
            unit = unit, nodeCount = allIds.size, edgeCount = allIds.size, messageCode = "over_budget",
        )
    }
    if (notes.any { it.reason != null }) {
        return TableRelationResult(
            config, RelationMapStatus.InvalidRows, emptyList(), reports, null,
            unit = unit, nodeCount = allIds.size, edgeCount = allIds.size, messageCode = "invalid_rows",
        )
    }

    // Computed totals for cross-check of declared parent totals (never double-summed).
    val childrenById = HashMap<String, MutableList<Int>>()
    notes.indices.forEach { i ->
        val p = parentsPerRow[i]
        if (p != null) childrenById.getOrPut(p) { mutableListOf() }.add(i)
    }
    val computedMemo = HashMap<String, Double>()
    fun computeTotal(id: String): Double {
        computedMemo[id]?.let { return it }
        val kids = childrenById[id].orEmpty()
        val v = if (kids.isEmpty()) {
            val r = firstRowById[id] ?: return 0.0
            weights[r] ?: 0.0
        } else kids.sumOf { computeTotal(idsPerRow[it]) }
        computedMemo[id] = v
        return v
    }
    allIds.forEach { computeTotal(it) }
    var mismatchCount = 0
    val nodesJson = buildJsonArray {
        notes.forEachIndexed { i, _ ->
            val id = idsPerRow[i]
            val parent = parentsPerRow[i]
            val label = labelCol?.let { notes[i].cells[it].ifEmpty { id } } ?: id
            val isNonLeaf = (childCounts[id] ?: 0) > 0
            if (isNonLeaf && weights[i] != null) {
                val decl = weights[i]!!
                val comp = computedMemo[id] ?: 0.0
                if (kotlin.math.abs(decl - comp) > 1e-9 * maxOf(decl, comp)) mismatchCount++
            }
            add(buildJsonObject {
                put("id", id)
                if (parent != null) put("parentId", parent) else put("parentId", JsonNull)
                put("label", label)
                if (weights[i] != null) put("weight", weights[i]!!)
                put("sourceRow", i + 1)
            })
        }
    }
    val spec = buildJsonObject {
        put("title", labels.title)
        put("overviewLabel", labels.overviewLabel)
        if (unit.isNotEmpty()) put("unit", unit)
        put("nodes", nodesJson)
    }
    return TableRelationResult(
        config, RelationMapStatus.Ready, emptyList(), reports, spec,
        unit = unit, nodeCount = allIds.size, edgeCount = allIds.size, totalMismatchCount = mismatchCount,
    )
}

private inline fun checkLeafTotal(notes: List<MutableRowNote>, weightAt: (Int) -> Double) {
    var total = 0.0
    notes.forEachIndexed { index, note ->
        if (note.reason != null) return@forEachIndexed
        total += weightAt(index)
        if (total > MAX_RELATION_WEIGHT) note.reason = "invalid_weight"
    }
}

private fun mapTreemapLevels(
    notes: List<MutableRowNote>,
    config: TableRelationConfig,
    headerUnitSymbol: String,
    labels: RelationSpecLabels,
): TableRelationResult {
    val levelCols = config.levelCols
    val weightCol = config.weightCol!!
    val weights = DoubleArray(notes.size)
    val rowUnits = arrayOfNulls<String>(notes.size)
    val paths = ArrayList<List<String>>(notes.size)

    notes.forEachIndexed { i, n ->
        if ((levelCols + weightCol).any { n.protectedFlags[it] }) {
            n.reason = "protected_cell"
            paths.add(emptyList())
            return@forEachIndexed
        }
        val segments = levelCols.map { n.cells[it].trim() }
        if (segments.any { it.isEmpty() }) {
            n.reason = "empty_level"
            paths.add(emptyList())
            return@forEachIndexed
        }
        val (w, wErr, hasPct) = parseRelationWeight(n.cells[weightCol])
        if (wErr != null || w == null) { n.reason = wErr ?: "invalid_weight"; paths.add(emptyList()); return@forEachIndexed }
        val unit = if (hasPct) "%" else headerUnitSymbol
        if (hasPct && headerUnitSymbol.isNotEmpty() && headerUnitSymbol != "%") {
            n.reason = "mixed_unit"; n.detail = "$headerUnitSymbol, %"; paths.add(emptyList())
            return@forEachIndexed
        }
        weights[i] = w
        rowUnits[i] = unit
        paths.add(segments)
    }

    val activeUnits = notes.indices.filter { notes[it].reason == null }.map { rowUnits[it].orEmpty() }.toSet()
    if (activeUnits.size > 1) {
        val detail = activeUnits.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { activeUnits.first() }
        notes.forEach { n -> if (n.reason == null) { n.reason = "mixed_unit"; n.detail = detail } }
    }

    checkLeafTotal(notes) { weights[it] }

    val prefixParents = LinkedHashMap<List<String>, List<String>?>()
    val leafWeights = LinkedHashMap<List<String>, Double>()
    val leafRows = LinkedHashMap<List<String>, MutableList<Int>>()
    notes.forEachIndexed { i, n ->
        if (n.reason != null) return@forEachIndexed
        val segs = paths[i]
        for (len in 1..segs.size) {
            val prefix = segs.subList(0, len)
            if (!prefixParents.containsKey(prefix)) {
                prefixParents[prefix] = if (len == 1) null else segs.subList(0, len - 1)
            }
        }
        leafWeights[segs] = (leafWeights[segs] ?: 0.0) + weights[i]
        leafRows.getOrPut(segs) { mutableListOf() }.add(i + 1)
    }
    for (leaf in leafWeights.keys) {
        val rList = leafRows[leaf].orEmpty()
        if (rList.size > 1) {
            val msg = rList.joinToString(", ", limit = 12, truncated = "…")
            rList.forEach { rn -> notes[rn - 1].detail = "merged_rows:$msg" }
        }
    }

    val reports = notes.mapIndexed { i, n ->
        when {
            n.reason != null -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Invalid, n.reason!!, n.detail)
            weights[i] == 0.0 -> RelationRowReport(i + 1, n.cells, RelationRowStatus.ZeroWeight, "zero_weight", n.detail)
            else -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Valid, "ok", n.detail)
        }
    }
    val unit = rowUnits.filterNotNull().firstOrNull { it.isNotEmpty() } ?: ""
    if (prefixParents.size > RELATION_MAX_NODES) {
        return TableRelationResult(
            config, RelationMapStatus.OverBudget, emptyList(), reports, null,
            unit = unit, nodeCount = prefixParents.size, edgeCount = prefixParents.size, messageCode = "over_budget",
        )
    }
    if (notes.any { it.reason != null }) {
        return TableRelationResult(
            config, RelationMapStatus.InvalidRows, emptyList(), reports, null,
            unit = unit, nodeCount = prefixParents.size, edgeCount = prefixParents.size, messageCode = "invalid_rows",
        )
    }

    val nodeIds = HashMap<List<String>, String>()
    prefixParents.keys.forEachIndexed { idx, path -> nodeIds[path] = "p$idx" }
    val nodesJson = buildJsonArray {
        prefixParents.forEach { (path, parentPath) ->
            add(buildJsonObject {
                put("id", nodeIds[path]!!)
                val pid = parentPath?.let { nodeIds[it] }
                if (pid != null) put("parentId", pid) else put("parentId", JsonNull)
                put("label", path.last())
                val leafSum = leafWeights[path]
                if (leafSum != null) {
                    put("weight", leafSum)
                    val sources = leafRows.getValue(path)
                    put("sourceRow", sources.first())
                    putJsonArray("sourceRows") { sources.forEach { add(it) } }
                }
            })
        }
    }
    val spec = buildJsonObject {
        put("title", labels.title)
        put("overviewLabel", labels.overviewLabel)
        if (unit.isNotEmpty()) put("unit", unit)
        put("nodes", nodesJson)
    }
    return TableRelationResult(
        config, RelationMapStatus.Ready, emptyList(), reports, spec,
        unit = unit, nodeCount = prefixParents.size, edgeCount = notes.size,
    )
}

private fun mapNetworkRows(
    notes: List<MutableRowNote>,
    config: TableRelationConfig,
    labels: RelationSpecLabels,
): TableRelationResult {
    val sourceCol = config.sourceCol!!
    val targetCol = config.targetCol!!
    val edgeLabelCol = config.edgeLabelCol
    val groupCol = config.groupCol
    val nodeGroup = LinkedHashMap<String, String>()
    val nodeOrder = LinkedHashSet<String>()

    notes.forEachIndexed { i, n ->
        if (listOfNotNull(sourceCol, targetCol, edgeLabelCol, groupCol).any { n.protectedFlags[it] }) {
            n.reason = "protected_cell"
            return@forEachIndexed
        }
        val from = n.cells[sourceCol]
        val to = n.cells[targetCol]
        if (from.isEmpty()) { n.reason = "empty_source"; return@forEachIndexed }
        if (to.isEmpty()) { n.reason = "empty_target"; return@forEachIndexed }
        val group = groupCol?.let { n.cells[it].trim() }.orEmpty()
        for (ep in listOf(from, to)) {
            nodeOrder.add(ep)
            if (group.isNotEmpty() && !nodeGroup.containsKey(ep)) nodeGroup[ep] = group
        }
    }

    val reports = notes.mapIndexed { i, n ->
        when {
            n.reason != null -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Invalid, n.reason!!, n.detail)
            n.cells[sourceCol] == n.cells[targetCol] -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Valid, "self_loop")
            else -> RelationRowReport(i + 1, n.cells, RelationRowStatus.Valid, "ok")
        }
    }
    if (nodeOrder.size > RELATION_MAX_NODES || notes.size > RELATION_MAX_EDGES) {
        return TableRelationResult(
            config, RelationMapStatus.OverBudget, emptyList(), reports, null,
            nodeCount = nodeOrder.size, edgeCount = notes.size, messageCode = "over_budget",
        )
    }
    if (notes.any { it.reason != null }) {
        return TableRelationResult(
            config, RelationMapStatus.InvalidRows, emptyList(), reports, null,
            nodeCount = nodeOrder.size, edgeCount = notes.size, messageCode = "invalid_rows",
        )
    }

    val spec = buildJsonObject {
        put("title", labels.title)
        put("directed", config.directed)
        put("layout", config.layout)
        put("adjacencyLabel", labels.adjacencyLabel)
        putJsonArray("nodes") {
            nodeOrder.forEach { id ->
                add(buildJsonObject {
                    put("id", id)
                    put("label", id)
                    val g = nodeGroup[id]
                    if (!g.isNullOrEmpty()) put("group", g)
                })
            }
        }
        putJsonArray("edges") {
            notes.forEachIndexed { idx, n ->
                add(buildJsonObject {
                    put("from", n.cells[sourceCol])
                    put("to", n.cells[targetCol])
                    val lbl = edgeLabelCol?.let { n.cells[it] }.orEmpty()
                    if (lbl.isNotEmpty()) {
                        val suffix = config.edgeLabelUnit.takeUnless { lbl.endsWith('%') || lbl.endsWith('％') }
                        put("label", if (suffix.isNullOrEmpty()) lbl else "$lbl $suffix")
                    }
                    if (groupCol != null) {
                        val g = n.cells[groupCol].trim()
                        if (g.isNotEmpty()) put("group", g)
                    }
                    put("sourceRow", idx + 1)
                })
            }
        }
    }
    return TableRelationResult(
        config, RelationMapStatus.Ready, emptyList(), reports, spec,
        nodeCount = nodeOrder.size, edgeCount = notes.size,
    )
}

