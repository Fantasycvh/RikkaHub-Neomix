package app.androidrik.rikkahub.tikz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TikzRenderSupportTest {

    @Test
    fun bitmapExportBoundsMemoryAndKeepsWholeDiagramInFrame() {
        assertEquals(TikzBitmapSize(360, 240, 3f), tikzBitmapSize(120f, 80f, 3f))
        for ((w, h) in listOf(20000f to 20000f, 1f to 20000f, 20000f to 1f, 2500f to 8123f)) {
            val size = tikzBitmapSize(w, h, 3f)
            assertTrue(size.width in 1..8192 && size.height in 1..8192)
            assertTrue(size.width * size.height <= 8_000_000)
            assertTrue(w * size.scale <= size.width + 0.001f)
            assertTrue(h * size.scale <= size.height + 0.001f)
        }
    }

    @Test
    fun darkColorMatrixMapsWhiteToDarkPaperAndBlackToSoftWhite() {
        val white = transformRgbForDarkMode(255, 255, 255)
        assertEquals(Triple(28, 28, 28), white)

        val black = transformRgbForDarkMode(0, 0, 0)
        assertEquals(Triple(236, 236, 236), black)
    }

    @Test
    fun darkColorMatrixPreservesHueForSaturatedAndPastelColors() {
        val steelBlue = transformRgbForDarkMode(74, 144, 217) // #4A90D9
        assertTrue("Expected blue-dominant output, got $steelBlue", steelBlue.third > steelBlue.second && steelBlue.second > steelBlue.first)
        assertTrue("Expected R near 77, got $steelBlue", abs(steelBlue.first - 77) <= 3)
        assertTrue("Expected G near 134, got $steelBlue", abs(steelBlue.second - 134) <= 3)
        assertTrue("Expected B near 194, got $steelBlue", abs(steelBlue.third - 194) <= 3)

        val pastelBlue = transformRgbForDarkMode(204, 204, 255) // blue!20
        assertTrue("Expected dark navy blue!20, got $pastelBlue", pastelBlue.third > pastelBlue.first)
        assertTrue("Expected neutral R==G, got $pastelBlue", abs(pastelBlue.first - pastelBlue.second) <= 2)
        assertTrue("Expected lifted dark tint (<120), got $pastelBlue", pastelBlue.third < 120)

        val red = transformRgbForDarkMode(220, 40, 40)
        assertTrue("Expected red-dominant output, got $red", red.first > red.second && red.first > red.third)

        val green = transformRgbForDarkMode(40, 190, 60)
        assertTrue("Expected green-dominant output, got $green", green.second > green.first && green.second > green.third)
    }

    @Test
    fun classifyTikzCompileErrorCoversKnownFailureModes() {
        val undef = classifyTikzCompileError("! Undefined control sequence.\nl.12 \\draw (0,0) \\foo")
        assertEquals(TikzErrorKind.UNDEFINED_CONTROL_SEQUENCE, undef.kind)
        assertEquals("\\foo", undef.token)
        assertNotNull(undef.rawDetail)

        val missing = classifyTikzCompileError("! LaTeX Error: File `foo.sty' not found.")
        assertEquals(TikzErrorKind.MISSING_FILE, missing.kind)
        assertEquals("foo.sty", missing.token)

        val timeout = classifyTikzCompileError("compile timed out after 30s")
        assertEquals(TikzErrorKind.TIMEOUT, timeout.kind)

        val ipc = classifyTikzCompileError("bindService failed for TexCompileService")
        assertEquals(TikzErrorKind.SERVICE_IPC, ipc.kind)

        val syntax = classifyTikzCompileError("! Illegal parameter number in definition of \\cmd.")
        assertEquals(TikzErrorKind.SYNTAX_OR_PARAMETER, syntax.kind)
        assertTrue(syntax.token!!.contains("Illegal parameter number"))

        val unknownNull = classifyTikzCompileError(null)
        assertEquals(TikzErrorKind.UNKNOWN, unknownNull.kind)
        assertNull(unknownNull.rawDetail)

        val unknownBlank = classifyTikzCompileError("   \n\t  ")
        assertEquals(TikzErrorKind.UNKNOWN, unknownBlank.kind)

        val longError = "error: " + "x".repeat(3000)
        val truncated = classifyTikzCompileError(longError)
        assertEquals(TikzErrorKind.GENERIC, truncated.kind)
        assertTrue(truncated.rawDetail!!.length <= 2001)
    }

    @Test
    fun classifyTikzCompileErrorExtractsContextMacroAndLightweightHints() {
        val multiLine = classifyTikzCompileError(
            "TeX error: Undefined control sequence.\nl.102 \\begin{tikzpicture}\\badcmd",
            sourceCode = "\\begin{tikzpicture}\\badcmd\\end{tikzpicture}",
        )
        assertEquals(TikzErrorKind.UNDEFINED_CONTROL_SEQUENCE, multiLine.kind)
        assertEquals("\\badcmd", multiLine.token)

        val singleLineForeach = classifyTikzCompileError(
            "TeX error: Undefined control sequence.",
            sourceCode = "\\foreach \\x/\\l in {0/0,\\ 2/0.6} {}",
        )
        assertEquals(TikzErrorKind.UNDEFINED_CONTROL_SEQUENCE, singleLineForeach.kind)
        assertNull(singleLineForeach.token)

        val singleLineNonAscii = classifyTikzCompileError(
            "TeX error: Undefined control sequence.",
            sourceCode = "\\node {a\\，b};",
        )
        assertEquals("\\，", singleLineNonAscii.token)

        val internalMacro = classifyTikzCompileError(
            "TeX error: Undefined control sequence.\n\\pgfmath@dimen@ #1->\\begingroup \\afterassignment \\pgfmath@dimen@@ #1=0.0pt\\relax \\pgfmath@",
            sourceCode = "\\foreach \\x/\\l in {0/0,\\ 2/0.6} {}",
        )
        assertNull(internalMacro.token)

        val escapedBreakBeforeCjk = findLikelyInvalidTikzToken("\\node {第一行\\\\，第二行};")
        assertNull(escapedBreakBeforeCjk)
    }

    @Test
    fun undefinedMacroPrefersPreparedSourceLineOverTraceOrRepairedSpacing() {
        val code = """\begin{tikzpicture}\foreach \x in {1,\ 2} {\draw (\x,0) -- (1,\missing);}\end{tikzpicture}"""
        val prepared = TectonicNative.wrapDocument(code).substringAfter("\\begin{document}")
        assertFalse(prepared.contains(",\\ "))
        val diagnostic = """
            TeX error: Undefined control sequence.
            \pgfmath@dimen@ #1->\begingroup \pgfmath@
            l.108 \draw (\x,0) -- (1,\missing);
                               \end{tikzpicture}
        """.trimIndent()
        val error = classifyTikzCompileError(diagnostic, prepared)
        assertEquals("\\missing", error.token)
        assertEquals(diagnostic, error.rawDetail)
        assertNull(classifyTikzCompileError("Undefined control sequence.", """\node {Interval (1,\,2)};""").token)
    }

    @Test
    fun clampZoomOffsetResetsAtUnitScaleAndBoundsPanWhenZoomed() {
        assertEquals(
            0f to 0f,
            clampZoomOffset(120f, -80f, 1000f, 800f, 600f, 400f, scale = 1f),
        )
        assertEquals(
            0f to 0f,
            clampZoomOffset(120f, -80f, 1000f, 800f, 600f, 400f, scale = 0.8f),
        )
        // At 2x zoom: scaled width=1200 > 1000 -> maxX=100; scaled height=800 == 800 -> maxY=0
        assertEquals(
            100f to 0f,
            clampZoomOffset(250f, 50f, 1000f, 800f, 600f, 400f, scale = 2f),
        )
        assertEquals(
            -100f to 0f,
            clampZoomOffset(-250f, -50f, 1000f, 800f, 600f, 400f, scale = 2f),
        )
        // At 3x zoom: scaled width=1800 -> maxX=400; scaled height=1200 -> maxY=200
        assertEquals(
            400f to -200f,
            clampZoomOffset(999f, -999f, 1000f, 800f, 600f, 400f, scale = 3f),
        )
    }

    @Test
    fun isValidSvgDimensionRejectsInvalidValues() {
        assertTrue(isValidSvgDimension(100f, 50f))
        assertTrue(isValidSvgDimension(MAX_SVG_DIMENSION, MAX_SVG_DIMENSION))
        assertFalse(isValidSvgDimension(Float.NaN, 50f))
        assertFalse(isValidSvgDimension(100f, Float.POSITIVE_INFINITY))
        assertFalse(isValidSvgDimension(0f, 50f))
        assertFalse(isValidSvgDimension(100f, -1f))
        assertFalse(isValidSvgDimension(MAX_SVG_DIMENSION + 1f, 50f))
        assertFalse(isValidSvgDimension(50f, MAX_SVG_DIMENSION + 1f))
    }
}
