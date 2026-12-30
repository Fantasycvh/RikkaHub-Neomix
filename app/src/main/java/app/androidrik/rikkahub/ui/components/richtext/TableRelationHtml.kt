package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.utils.escapeHtml
import kotlinx.serialization.json.JsonObject

internal fun safeJsonForScriptElement(json: String): String =
    json.replace("<", "\\u003c")
        .replace(">", "\\u003e")
        .replace("&", "\\u0026")
        .replace(Char(0x2028).toString(), "\\u2028")
        .replace(Char(0x2029).toString(), "\\u2029")

internal fun buildRelationStaticTableHtml(headers: List<String>, rows: List<List<String>>): String = buildString {
    append("<div style=\"overflow:auto;max-height:420px;border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:8px;\">")
    append("<table style=\"border-collapse:collapse;width:100%;font-size:12px;line-height:1.4;color:var(--md-on-surface,#1f2328);\"><thead><tr>")
    headers.forEach { h ->
        append("<th scope=\"col\" style=\"position:sticky;top:0;background:var(--md-surface-container,#f1f5f9);border-bottom:1px solid var(--md-outline-variant,#cbd5e1);padding:5px 8px;text-align:left;white-space:nowrap;\">")
        append(h.escapeHtml())
        append("</th>")
    }
    append("</tr></thead><tbody>")
    rows.forEach { row ->
        append("<tr>")
        row.forEach { cell ->
            append("<td style=\"border-bottom:1px solid var(--md-outline-variant,#e2e8f0);padding:4px 8px;text-align:left;\">")
            append(cell.escapeHtml())
            append("</td>")
        }
        append("</tr>")
    }
    append("</tbody></table></div>")
}

internal fun buildRelationStaticHtml(
    title: String,
    notice: String,
    headers: List<String>,
    rows: List<List<String>>,
): String = buildString {
    append("<div class=\"re-relation-static\" style=\"font-family:var(--rikka-font-family,system-ui,sans-serif);color:var(--md-on-surface,#1f2328);background:var(--md-surface-container-low,#fff);border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:12px;padding:12px;\">")
    append("<div style=\"font-weight:700;font-size:15px;margin-bottom:6px;\">").append(title.escapeHtml()).append("</div>")
    append("<div class=\"re-relation-notice\" style=\"font-size:13px;margin-bottom:8px;color:var(--md-on-surface,#1f2328);\">").append(notice.escapeHtml()).append("</div>")
    append(buildRelationStaticTableHtml(headers, rows))
    append("</div>")
}

/**
 * Renders an interactive RikkaEdu card with a static table already in normal document flow.
 * When JavaScript is disabled (or init fails before replacing children), the static table stays readable.
 */
internal fun buildRelationInteractiveHtml(
    kind: TableRelationKind,
    spec: JsonObject,
    fallbackHeaders: List<String>,
    fallbackRows: List<List<String>>,
    containerId: String = "table-relation-root",
    jsonId: String = "table-relation-spec",
): String {
    val method = when (kind) {
        TableRelationKind.Sankey -> "sankey"
        TableRelationKind.Treemap -> "treemap"
        TableRelationKind.Network -> "graph"
    }
    fun safeDomId(raw: String, fallback: String): String =
        raw.takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } } ?: fallback

    val cid = safeDomId(containerId, "table-relation-root")
    val jid = safeDomId(jsonId, "table-relation-spec")
    val specJson = safeJsonForScriptElement(spec.toString())
    return buildString {
        append("<div id=\"").append(cid).append("\" style=\"width:100%;\">")
        append(buildRelationStaticTableHtml(fallbackHeaders, fallbackRows))
        append("</div>")
        append("<script src=\"").append(CARD_ASSET_BASE_URL).append("rikka-edu.min.js\"></script>")
        append("<script type=\"application/json\" id=\"").append(jid).append("\">").append(specJson).append("</script>")
        append("<script>(function(){try{if(!window.RikkaEdu)return;var s=JSON.parse(document.getElementById('")
            .append(jid).append("').textContent);RikkaEdu.").append(method)
            .append("(document.getElementById('").append(cid).append("'),s);}catch(e){}})();</script>")
    }
}
