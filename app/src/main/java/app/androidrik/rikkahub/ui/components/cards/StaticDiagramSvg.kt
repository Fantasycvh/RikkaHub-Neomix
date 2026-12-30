package app.androidrik.rikkahub.ui.components.cards

import android.util.Xml
import org.xmlpull.v1.XmlPullParser

private const val SVG_NS = "http://www.w3.org/2000/svg"
private val diagramElements = setOf(
    "svg", "g", "defs", "marker", "path", "rect", "circle", "ellipse", "line", "polyline",
    "polygon", "text", "tspan", "title", "desc", "clipPath", "mask",
)
private val diagramAttributes = setOf(
    "id", "viewBox", "x", "y", "width", "height", "x1", "x2", "y1", "y2", "cx", "cy", "r", "rx", "ry",
    "d", "points", "transform", "dx", "dy", "refX", "refY", "markerWidth", "markerHeight", "orient",
    "markerUnits", "offset", "preserveAspectRatio", "marker-end", "marker-start", "clip-path", "mask",
    "fill", "fill-opacity", "fill-rule", "stroke", "stroke-opacity", "stroke-width", "stroke-dasharray",
    "stroke-linecap", "stroke-linejoin", "opacity", "font-size", "font-family", "font-weight",
    "text-anchor", "dominant-baseline",
)
private val localReference = Regex("""url\(#[\w-]+\)""")

/** A card can replace its own export function. Accept only the static subset emitted by ui-shared.js. */
internal fun isStaticDiagramSvg(text: String): Boolean = runCatching {
    val parser = Xml.newPullParser()
    parser.setInput(text.reader())
    var root = false
    while (true) {
        when (parser.nextToken()) {
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.DOCDECL, XmlPullParser.PROCESSING_INSTRUCTION -> return false
            XmlPullParser.START_TAG -> {
                if (parser.namespace != SVG_NS || parser.name !in diagramElements) return false
                if (parser.depth == 1) {
                    if (root || parser.name != "svg") return false
                    root = true
                }
                for (i in 0 until parser.attributeCount) {
                    if (!parser.getAttributeNamespace(i).isNullOrEmpty() ||
                        parser.getAttributeName(i) !in diagramAttributes) return false
                    val value = parser.getAttributeValue(i)
                    if ('\\' in value || "/*" in value) return false
                    if (value.contains("url", ignoreCase = true) && !localReference.matches(value)) return false
                }
            }
        }
    }
    root
}.getOrDefault(false)
