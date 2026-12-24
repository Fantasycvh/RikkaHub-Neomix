package app.androidrik.rikkahub.tikz

/**
 * 统一 TikZ / LaTeX 文档归一化与按需装配器（纯 Kotlin，JVM 可测）。
 *
 * 职责：
 * 1. 双源归一：完整 `\documentclass` 文档与裸片段（含前置 `\usepackage` / `\usetikzlibrary` 等）
 *    统一合并进标准 Tectonic preamble，避免「Can be used only in preamble」、中文丢失与 A4 白边；
 * 2. 分层加载：常用轻包/TikZ 库常驻，`xcolor[dvipsnames,svgnames,x11names]` 置于 `tikz` 之前；
 *    20+ 重型学科包按源码特征或用户显式 `\usepackage` 按需加载并合并选项，避免宏冲突与编译变慢；
 * 3. 兼容修复：嵌套 `[...]` 的 `#hex` 颜色替换（跳过 `%` 注释与 `\#`）、平衡括号 PGF Math 弧度归一、
 *    裸 `axis`/`semilogxaxis`/`groupplot`/`feynman` 外包 `tikzpicture`、非环境根命令外包 `preview`；
 * 4. 多字重与动态字号中文：`\selectfont` 钩子按 `(\f@series, \f@shape, \f@size)` 缓存并切换
 *    `droidsans.ttf`（Noto Sans SC Regular）/ `notosanssc-bold.otf`（真粗体）及 `:slant=0.2` 斜体；
 * 5. 严格幂等：首行携带 [WRAPPED_MARKER]，防止隔离进程或调用链二次包装。
 */
internal object TikzDocumentNormalizer {

    internal const val WRAPPED_MARKER = "% NEOMIX_WRAPPED_TEX_V7"

    /** 常驻核心 TikZ 库（高频无冲突，已内置 bundle）。 */
    private val CORE_TIKZ_LIBS = listOf(
        "positioning",
        "arrows.meta",
        "calc",
        "shapes.geometric",
        "shapes.arrows",
        "shapes.multipart",
        "shapes.misc",
        "fit",
        "backgrounds",
        "decorations.pathreplacing",
        "decorations.markings",
        "decorations.pathmorphing",
        "patterns",
        "shadows",
        "angles",
        "quotes",
        "intersections",
        "matrix",
        "chains",
        "automata",
        "scopes",
        "bending",
    )

    /** 由统一模板常驻加载的基础包（用户 preamble 中若重复出现则跳过，避免 Option clash）。 */
    private val CORE_PACKAGES = setOf(
        "xcolor",
        "color",
        "tikz",
        "pgf",
        "amsmath",
        "amssymb",
        "amsfonts",
        "mathtools",
        "bm",
        "cancel",
        "calc",
        "graphicx",
        "graphics",
    )

    /** 过滤/替换的文档外壳与字体栈宏包（memBundle 无 fontconfig，preview 由模板统一托管）。 */
    private val STRIPPED_PACKAGES = setOf(
        "preview",
        "standalone",
        "geometry",
        "inputenc",
        "fontenc",
        "ctex",
        "xeCJK",
        "fontspec",
        "CJK",
        "CJKutf8",
        "luacode",
        "luatextra",
        "shellesc",
        "fontaxes",
        "newtxtext",
    )

    /** 统一注册 \PreviewEnvironment 的块级图表环境。 */
    private val PREVIEW_ENVIRONMENTS = listOf(
        "tikzpicture",
        "tikzcd",
        "circuitikz",
        "forest",
        "tikztimingtable",
        "tcolorbox",
        "karnaugh-map",
        "blochsphere",
        "bchart",
        "sequencediagram",
        "pgfpicture",
    )

    /** 需要外包 `\begin{tikzpicture}...\end{tikzpicture}` 的裸轴/费曼环境。 */
    private val AXIS_LIKE_ENVS = setOf(
        "axis",
        "semilogxaxis",
        "semilogyaxis",
        "loglogaxis",
        "polaraxis",
        "groupplot",
        "smithchart",
        "ternaryaxis",
        "feynman",
    )

    /** 必须处于数学模式中的根图表环境。 */
    private val MATH_ROOT_ENVS = setOf(
        "CD",
        "NiceMatrix",
        "pNiceMatrix",
        "bNiceMatrix",
        "BNiceMatrix",
        "vNiceMatrix",
        "VNiceMatrix",
    )

    /** 按需加载的领域宏包白名单（用于从用户 \usepackage 拦截去重并合并选项）。 */
    private val MANAGED_OPTIONAL_PACKAGES = setOf(
        "tikz-cd",
        "pgfplots",
        "pgfplotstable",
        "circuitikz",
        "tikz-timing",
        "karnaugh-map",
        "chemfig",
        "mhchem",
        "forest",
        "tcolorbox",
        "pgf-pie",
        "smartdiagram",
        "bchart",
        "pgf-umlsd",
        "tkz-euclide",
        "tkz-base",
        "tikz-3dplot",
        "nicematrix",
        "quantikz",
        "quantikz2",
        "blochsphere",
        "tikz-feynman",
        "siunitx",
        "physics",
        "braket",
        "ulem",
        "soul",
        "amscd",
        "xy",
        "booktabs",
        "array",
        "multirow",
        "tabularx",
    )

    /** 按需 TikZ 扩展库（关键字 -> 库名）。 */
    private val ON_DEMAND_TIKZ_LIBS: List<Pair<String, Regex>> = listOf(
        "3d" to Regex("""\bcanvas\s+is\b|\bz\s*=\s*\("""),
        "perspective" to Regex("""\b3d\s+view\b|\bperspective\b"""),
        "circuits.ee.IEC" to Regex("""\bcircuit\s+ee\s+IEC\b|\bresistor\b|\binductor\b"""),
        "circuits.logic.US" to Regex("""\bcircuit\s+logic\s+US\b|\band\s+gate\b|\bor\s+gate\b|\bnot\s+gate\b"""),
        "circuits.logic.IEC" to Regex("""\bcircuit\s+logic\s+IEC\b"""),
        "mindmap" to Regex("""\bmindmap\b"""),
        "trees" to Regex("""\bgrow\s*=|\blevel\s+\d+"""),
        "calendar" to Regex("""\\calendar\b"""),
        "er" to Regex("""\bentity\b|\battribute\b|\brelationship\b"""),
        "petri" to Regex("""\bplace\b.*\btransition\b|\bpetri\b""", RegexOption.DOT_MATCHES_ALL),
        "spy" to Regex("""\bspy\s+using\s+outlines\b|\\spy\b"""),
        "fadings" to Regex("""\bfading\b|\btikzfading\b"""),
        "shadings" to Regex("""\bball\s+color\b|\btop\s+color\b|\bbottom\s+color\b|\binner\s+color\b|\bouter\s+color\b"""),
        "datavisualization" to Regex("""\\datavisualization\b"""),
        "plotmarks" to Regex("""\bmark\s*="""),
        "patterns.meta" to Regex("""\bLines\b|\bDots\b|\bHatch\b"""),
        "math" to Regex("""\\tikzmath\b"""),
        "through" to Regex("""\bcircle\s+through\b"""),
        "shapes.callouts" to Regex("""\bcallout\b"""),
        "shapes.symbols" to Regex("""\bstarburst\b|\bcloud\b|\bsignal\b|\btape\b"""),
        "decorations.text" to Regex("""\btext\s+along\s+path\b|\btext\s+effects\b"""),
        "decorations.shapes" to Regex("""\bshape\s+backgrounds\b"""),
        "decorations.fractals" to Regex("""\bKoch\b|\bCantor\b|\bHilbert\b"""),
        "topaths" to Regex("""\bbend\s+(?:left|right)\b"""),
    )

    /** 按需 PGFPlots 子库（关键字 -> 子库名）。 */
    private val ON_DEMAND_PGFPLOTS_LIBS: List<Pair<String, Regex>> = listOf(
        "groupplots" to Regex("""\\begin\{groupplot\}|\\nextgroupplot\b"""),
        "fillbetween" to Regex("""\bfill\s+between\b|\bname\s+path\b"""),
        "polar" to Regex("""\\begin\{polaraxis\}"""),
        "statistics" to Regex("""\bboxplot\b|\bhist\b"""),
        "colormaps" to Regex("""\bcolormap\b"""),
        "smithchart" to Regex("""\\begin\{smithchart\}"""),
        "ternary" to Regex("""\\begin\{ternaryaxis\}"""),
        "units" to Regex("""\buse\s+units\b|\bx\s+unit\b|\by\s+unit\b"""),
        "dateplot" to Regex("""\bdate\s+coordinates\s+in\b"""),
        "colorbrewer" to Regex("""\bcolorbrewer\b|\bcycle\s+list/Set|\bcycle\s+list/Dark|\bcycle\s+list/Paired"""),
    )

    private val DOCUMENTCLASS_REGEX = Regex("""\\documentclass\b(?:\s*\[([^\]]*)\])?\s*\{([^}]*)\}""")
    private val BORDER_REGEX = Regex("""\bborder\s*=\s*(?:\{([^}]+)\}|([^,\]]+))""")
    private val SINGLE_DIM_REGEX = Regex("""^\s*-?\d+(?:\.\d+)?\s*(?:pt|bp|mm|cm|in|em|ex|pc|dd|cc|sp)\s*$""")
    private val BEGIN_DOC_REGEX = Regex("""\\begin\{document\}""")
    private val END_DOC_REGEX = Regex("""\\end\{document\}""")
    private val STRIPPED_PREAMBLE_CMDS = setOf(
        "pagestyle",
        "thispagestyle",
        "geometry",
        "setCJKmainfont",
        "setCJKsansfont",
        "setCJKmonofont",
        "setCJKfamilyfont",
        "newCJKfontfamily",
        "setmainfont",
        "setsansfont",
        "setmonofont",
        "xeCJKsetup",
        "defaultfontfeatures",
        "newfontfamily",
        "ctexset",
        "punctstyle",
        "PreviewEnvironment",
        "PreviewBorder",
        "setlength",
    )

    /** 裸片段中可提升到 preamble 的前置指令名。 */
    private val HOISTABLE_COMMANDS = setOf(
        "usepackage",
        "RequirePackage",
        "usetikzlibrary",
        "usepgfplotslibrary",
        "tcbuselibrary",
        "tikzset",
        "pgfplotsset",
        "definecolor",
        "colorlet",
        "newcommand",
        "renewcommand",
        "providecommand",
        "DeclareMathOperator",
        "tcbset",
        "forestset",
        "ctikzset",
        "setchemfig",
        "tdplotsetmaincoords",
        "tdplotsetrotatedcoords",
        "pgfdeclarelayer",
        "pgfsetlayers",
        "pagestyle",
        "thispagestyle",
        "geometry",
        "setCJKmainfont",
        "setCJKsansfont",
        "setCJKmonofont",
        "setmainfont",
        "setsansfont",
        "setmonofont",
        "xeCJKsetup",
        "defaultfontfeatures",
        "newfontfamily",
        "ctexset",
    )

    private val PGF_TRIG_FUNCS = setOf("sin", "cos", "tan", "sinh", "cosh", "tanh")

    // Consume escaped percent/backslash pairs and real comments before scanning trig functions.
    private val TRIG_HEAD_REGEX = Regex("""(?i)\\[\\%]|%[^\r\n]*|(?<!\\)\b(sin|cos|tan|sinh|cosh|tanh)\s*\(""")

    private val HEX_IN_OPT_REGEX = Regex("""#([0-9a-fA-F]{3,8})(?![0-9a-fA-F])""")

    /** 包装任意 TikZ / LaTeX 片段或完整 `\documentclass` 文档为可编译的统一 Tectonic 文档。 */
    fun wrapDocument(code: String, format: String = "pdf"): String {
        val original = code.trim()
        if (original.startsWith(WRAPPED_MARKER)) {
            return original
        }

        // 1. 拆分 preamble 与 body（完整文档或裸片段前置指令提升）
        val split = splitPreambleAndBody(original)

        // 2. 归一化正文（弧度、嵌套 #hex、standalone[tikz]/裸 axis/feynman 外包 tikzpicture）
        // preamble 与 body 共用同一 #hex 映射与定义列表，防止两边各自从 neomixhex0 起名发生碰撞；
        // preamble 中 \tikzset{...} / \pgfplotsset{...} 常用花括号传选项，故 allowInBraces = true
        val sharedHexSeen = LinkedHashMap<String, String>()
        val hexColorDefs = mutableListOf<String>()
        val hexNormalizedPreamble = normalizeHexColors(split.rawPreamble, sharedHexSeen, hexColorDefs, allowAnywhere = true)
        val normalizedBody = wrapStandaloneTikzOrBareAxis(
            split.docClass,
            split.docOptions,
            stripBeamerFrameIfNeeded(
                split.docClass,
                normalizeLeakedSpacingEscapes(normalizePgfMath(split.body)),
            ),
        )
        val bodyWithColors = normalizeHexColors(normalizedBody, sharedHexSeen, hexColorDefs, allowAnywhere = false)
        val hexNormalizedBody = bodyWithColors.withoutTexComments()

        // 3. 解析并合并用户 preamble（过滤冲突/无用包，合并库与选项）
        val parsed = parseUserPreamble(hexNormalizedPreamble)

        // 4. 基于 body + 用户请求计算按需宏包与库
        val allText = hexNormalizedPreamble.withoutTexComments() + "\n" + hexNormalizedBody
        val tikzLibs = linkedSetOf<String>().apply {
            addAll(CORE_TIKZ_LIBS)
            addAll(parsed.tikzLibs)
            ON_DEMAND_TIKZ_LIBS.forEach { (lib, pattern) ->
                if (pattern.containsMatchIn(allText)) add(lib)
            }
            // quantikz2 以 TikZ 库形态加载（若用户或正文引用了 quantikz）
            if ("quantikz2" in parsed.optionalPackages) add("quantikz2")
        }

        val pgfplotsLibs = linkedSetOf<String>().apply {
            addAll(parsed.pgfplotsLibs)
            ON_DEMAND_PGFPLOTS_LIBS.forEach { (lib, pattern) ->
                if (pattern.containsMatchIn(allText)) add(lib)
            }
        }

        val packages = LinkedHashMap<String, MutableList<String>>()
        fun requestPackage(name: String, defaultOptions: List<String> = emptyList()) {
            val opts = packages.getOrPut(name) { mutableListOf() }
            val userOpts = parsed.optionalPackages[name].orEmpty()
            for (opt in userOpts) {
                if (opt !in opts) opts.add(opt)
            }
            for (opt in defaultOptions) {
                val key = opt.substringBefore('=').trim()
                val hasSameKey = opts.any { it.substringBefore('=').trim() == key }
                if (!hasSameKey && opt !in opts) opts.add(opt)
            }
        }

        // 先纳入用户显式请求的受管包（physics 必须早于 siunitx 以便 siunitx v3 原生识别并跳过 \qty）
        val orderedUserPackages = parsed.optionalPackages.keys.sortedBy { if (it == "physics") 0 else if (it == "siunitx") 2 else 1 }
        for (pkg in orderedUserPackages) {
            if (pkg == "quantikz2") continue
            when (pkg) {
                "ulem" -> requestPackage("ulem", listOf("normalem"))
                "tikz-feynman" -> requestPackage("tikz-feynman", listOf("compat=1.1.0"))
                "xy" -> requestPackage("xy", if (parsed.optionalPackages[pkg].isNullOrEmpty()) listOf("all") else emptyList())
                else -> requestPackage(pkg)
            }
        }

        // 按内容特征自动补充领域包与子库
        if (hexNormalizedBody.contains("\\begin{tikzcd}")) {
            requestPackage("tikz-cd")
        }
        val needsPgfplots = pgfplotsLibs.isNotEmpty() || allText.contains("\\pgfplotsset") ||
            Regex("""\\begin\{(?:axis|semilogxaxis|semilogyaxis|loglogaxis|polaraxis|groupplot|smithchart|ternaryaxis)\}|\\addplot\b""").containsMatchIn(hexNormalizedBody)
        if (needsPgfplots) {
            requestPackage("pgfplots")
        }
        if (hexNormalizedBody.contains("\\pgfplotstable")) {
            requestPackage("pgfplotstable")
        }
        if (hexNormalizedBody.contains("\\begin{circuitikz}") || allText.contains("\\ctikzset")) {
            requestPackage("circuitikz")
        }
        if (hexNormalizedBody.contains("\\begin{tikztimingtable}") || hexNormalizedBody.contains("\\texttiming")) {
            requestPackage("tikz-timing")
        }
        if (hexNormalizedBody.contains("\\begin{karnaugh-map}")) {
            requestPackage("karnaugh-map")
        }
        if (Regex("""\\(?:chemfig|schemestart|setchemfig)\b""").containsMatchIn(allText)) {
            requestPackage("chemfig")
        }
        if (Regex("""\\ce\s*\{|\\pu\s*\{""").containsMatchIn(allText)) {
            requestPackage("mhchem")
        }
        if (hexNormalizedBody.contains("\\begin{forest}") || allText.contains("\\forestset")) {
            requestPackage("forest")
        }
        val tcbLibs = linkedSetOf<String>().apply { addAll(parsed.tcbLibs) }
        val needsTcolorbox = hexNormalizedBody.contains("\\begin{tcolorbox}") ||
            allText.contains("\\tcbset") ||
            tcbLibs.isNotEmpty()
        if (needsTcolorbox) {
            requestPackage("tcolorbox")
            if (Regex("""\b(?:enhanced|colbacktitle|attach boxed title|drop shadow|fuzzy shadow|bicolor|tile|skin\s*=)\b""").containsMatchIn(allText)) {
                tcbLibs.add("skins")
            }
            if (Regex("""\bbreakable\b""").containsMatchIn(allText)) {
                tcbLibs.add("breakable")
            }
            if (Regex("""\\newtcbtheorem\b""").containsMatchIn(allText)) {
                tcbLibs.add("theorems")
            }
        }
        if (hexNormalizedBody.contains("\\pie")) {
            requestPackage("pgf-pie")
        }
        if (hexNormalizedBody.contains("\\smartdiagram")) {
            requestPackage("smartdiagram")
        }
        if (hexNormalizedBody.contains("\\begin{bchart}")) {
            requestPackage("bchart")
        }
        if (hexNormalizedBody.contains("\\begin{sequencediagram}")) {
            requestPackage("pgf-umlsd")
        }
        if (Regex("""\\tkz[A-Z]\w*""").containsMatchIn(allText)) {
            requestPackage("tkz-euclide")
        }
        if (Regex("""\\tdplot\w*""").containsMatchIn(allText)) {
            requestPackage("tikz-3dplot")
        }
        if (Regex("""\\begin\{(?:[pbBvV]?NiceMatrix|NiceArray|NiceTabular)\}""").containsMatchIn(hexNormalizedBody)) {
            requestPackage("nicematrix")
        }
        if (hexNormalizedBody.contains("\\begin{quantikz}")) {
            requestPackage("quantikz")
        }
        if (hexNormalizedBody.contains("\\begin{blochsphere}")) {
            requestPackage("blochsphere")
        }
        if (hexNormalizedBody.contains("\\begin{feynman}") || hexNormalizedBody.contains("\\feynmandiagram")) {
            requestPackage("tikz-feynman", listOf("compat=1.1.0"))
        }
        // physics 必须在 siunitx 之前加载：siunitx v3 检测到 physics 已加载时会安全省略 \qty（仅告警不报错）
        val needsPhysics = Regex("""\\(?:dv|pdv|grad|curl|laplacian|comm|acomm|mel|vb|va|vu|ketbra)\b""").containsMatchIn(allText)
        if (needsPhysics) {
            requestPackage("physics")
        }
        val needsSiunitx = Regex("""\\(?:SI|si|num|unit)\s*[\[{]|\\qty\s*(?:\[[^\]]*\])?\s*\{[^}]*\}\s*\{""").containsMatchIn(allText)
        if (needsSiunitx) {
            requestPackage("siunitx")
        }
        if (Regex("""\\(?:bra|ket|braket|ketbra|Bra|Ket|Braket)\s*\{""").containsMatchIn(allText) &&
            !packages.containsKey("physics") && !packages.containsKey("quantikz")
        ) {
            requestPackage("braket")
        }
        if (hexNormalizedBody.contains("\\sout") || hexNormalizedBody.contains("\\uline") || hexNormalizedBody.contains("\\uwave")) {
            requestPackage("ulem", listOf("normalem"))
        }
        if (hexNormalizedBody.contains("\\st{") || hexNormalizedBody.contains("\\hl{") || hexNormalizedBody.contains("\\ul{")) {
            requestPackage("soul")
        }
        if (hexNormalizedBody.contains("\\begin{CD}")) {
            requestPackage("amscd")
        }
        if (hexNormalizedBody.contains("\\xymatrix")) {
            requestPackage("xy", listOf("all"))
        }
        if (Regex("""\\(?:toprule|midrule|bottomrule|cmidrule)\b""").containsMatchIn(hexNormalizedBody)) {
            requestPackage("booktabs")
        }
        if (hexNormalizedBody.contains("\\multirow")) {
            requestPackage("multirow")
        }
        if (hexNormalizedBody.contains("\\begin{tabularx}")) {
            requestPackage("tabularx")
        }

        // 5. 若 body 没有已注册的顶层 PreviewEnvironment，外包 \begin{preview}...\end{preview}
        val finalBody = wrapPreviewAndMathIfNeeded(bodyWithColors)

        return buildString {
            append(WRAPPED_MARKER).append('\n')
            append("\\documentclass{article}\n")
            if (format == "xdv") {
                append("\\def\\pgfsysdriver{pgfsys-dvisvgm.def}\n")
            }
            // xcolor 必须在 tikz 之前以 dvipsnames/svgnames/x11names 加载，避免 Option clash
            append("\\usepackage[dvipsnames,svgnames,x11names]{xcolor}\n")
            append("\\usepackage{tikz}\n")
            append("\\usetikzlibrary{").append(tikzLibs.joinToString(",")).append("}\n")
            append("\\usepackage{amsmath}\n")
            append("\\usepackage{amssymb}\n")
            append("\\usepackage{mathtools}\n")
            append("\\usepackage{bm}\n")
            append("\\usepackage{cancel}\n")
            append("\\usepackage{calc}\n")

            // 按需领域宏包（确保 physics 永远早于 siunitx，即便用户显式先写了 siunitx）
            val orderedPackages = packages.entries.sortedBy { (pkg, _) ->
                when (pkg) {
                    "physics" -> 0
                    "siunitx" -> 2
                    else -> 1
                }
            }
            for ((pkg, opts) in orderedPackages) {
                if (opts.isEmpty()) {
                    append("\\usepackage{").append(pkg).append("}\n")
                } else {
                    append("\\usepackage[").append(opts.joinToString(",")).append("]{").append(pkg).append("}\n")
                }
            }
            if (packages.containsKey("pgfplots")) {
                append("\\pgfplotsset{compat=1.18}\n")
                if (pgfplotsLibs.isNotEmpty()) {
                    append("\\usepgfplotslibrary{").append(pgfplotsLibs.joinToString(",")).append("}\n")
                }
            }
            if (packages.containsKey("tcolorbox") && tcbLibs.isNotEmpty()) {
                append("\\tcbuselibrary{").append(tcbLibs.joinToString(",")).append("}\n")
            }

            // 删除线兜底（若 ulem/soul 提供则 \providecommand 不冲突）
            if (hexNormalizedBody.contains("\\sout") || hexNormalizedBody.contains("\\st{")) {
                append("\\providecommand{\\sout}[1]{\\rlap{\\rule[0.45ex]{\\widthof{#1}}{0.8pt}}#1}\n")
                append("\\providecommand{\\st}[1]{\\sout{#1}}\n")
            }

            // preview 紧致裁剪（纯 TeX，不依赖外部 pdfcrop）
            append("\\usepackage[active,tightpage]{preview}\n")
            if (split.previewBorder != null) {
                append("\\setlength\\PreviewBorder{").append(split.previewBorder).append("}\n")
            }
            PREVIEW_ENVIRONMENTS.forEach { env ->
                append("\\PreviewEnvironment{").append(env).append("}\n")
            }

            hexColorDefs.forEach { append(it).append('\n') }
            // Set the default before user styles so every node/.style and /.append style survive.
            append("\\tikzset{every node/.style={font=\\normalfont}}\n")

            if (parsed.extraPreamble.isNotBlank()) {
                append(parsed.extraPreamble.trim()).append('\n')
            }

            append("\\pagestyle{empty}\n")
            // 多字重 + 动态字号中文字体钩子（不压平 \bfdefault/\itdefault/\sldefault）
            append(CJK_FONT_HOOK).append('\n')
            append("\\begin{document}\n")
            append(finalBody)
            append("\n\\end{document}")
        }
    }

    /**
     * 多字重 + 动态字号中文字体切换钩子（免重编 native 引擎）：
     * - Regular: `[droidsans.ttf]`（Noto Sans SC Regular v2.004）
     * - Bold: `[notosanssc-bold.otf]`（Noto Sans SC Bold v2.004）
     * - Italic / BoldItalic: 对应字重叠加 XeTeX 原生 `:slant=0.2`
     * - 字号跟随 `\f@size pt`，按 `(weight/shape, \f@size)` 缓存在 `\global\font`。
     */
    private val CJK_FONT_HOOK = """
        \font\zhfont="[droidsans.ttf]"
        \makeatletter
        \newcommand{\neomix@loadzh}[3]{%
          \ifcsname neomix@zh@#1@#3\endcsname\else
            \expandafter\global\expandafter\font\csname neomix@zh@#1@#3\endcsname=#2 at #3pt\relax
          \fi
          \csname neomix@zh@#1@#3\endcsname
        }
        \def\neomix@b{b}\def\neomix@bx{bx}\def\neomix@sb{sb}\def\neomix@eb{eb}\def\neomix@ub{ub}
        \def\neomix@it{it}\def\neomix@sl{sl}
        \newcommand{\neomix@selectzhfont}{%
          \def\neomix@isbold{0}%
          \ifx\f@series\neomix@b\def\neomix@isbold{1}\fi
          \ifx\f@series\neomix@bx\def\neomix@isbold{1}\fi
          \ifx\f@series\neomix@sb\def\neomix@isbold{1}\fi
          \ifx\f@series\neomix@eb\def\neomix@isbold{1}\fi
          \ifx\f@series\neomix@ub\def\neomix@isbold{1}\fi
          \def\neomix@isitalic{0}%
          \ifx\f@shape\neomix@it\def\neomix@isitalic{1}\fi
          \ifx\f@shape\neomix@sl\def\neomix@isitalic{1}\fi
          \ifnum\neomix@isbold=1
            \ifnum\neomix@isitalic=1
              \neomix@loadzh{bi}{"[notosanssc-bold.otf]:slant=0.2"}{\f@size}%
            \else
              \neomix@loadzh{b}{"[notosanssc-bold.otf]"}{\f@size}%
            \fi
          \else
            \ifnum\neomix@isitalic=1
              \neomix@loadzh{i}{"[droidsans.ttf]:slant=0.2"}{\f@size}%
            \else
              \neomix@loadzh{m}{"[droidsans.ttf]"}{\f@size}%
            \fi
          \fi
        }
        \let\zholdselectfont\selectfont
        \renewcommand{\selectfont}{\zholdselectfont\neomix@selectzhfont}
        \makeatother
    """.trimIndent()

    private data class DocumentSplit(
        val docClass: String?,
        val docOptions: String,
        val previewBorder: String?,
        val rawPreamble: String,
        val body: String,
    )

    private fun splitPreambleAndBody(input: String): DocumentSplit {
        val docMatch = findUncommented(input, DOCUMENTCLASS_REGEX)
        if (docMatch != null) {
            val options = docMatch.groupValues[1]
            val docClass = docMatch.groupValues[2].trim()
            val border = if (options.contains("border")) {
                val bm = BORDER_REGEX.find(options)
                val rawDim = (bm?.groupValues?.get(1)?.ifBlank { null } ?: bm?.groupValues?.get(2))?.trim()
                rawDim?.takeIf { SINGLE_DIM_REGEX.matches(it) }
            } else {
                null
            }
            val afterClass = input.substring(docMatch.range.last + 1)
            val beginMatch = findUncommented(afterClass, BEGIN_DOC_REGEX)
            return if (beginMatch != null) {
                val rawPreamble = afterClass.substring(0, beginMatch.range.first)
                val afterBegin = afterClass.substring(beginMatch.range.last + 1)
                val endMatches = findAllUncommented(afterBegin, END_DOC_REGEX)
                val body = if (endMatches.isNotEmpty()) {
                    afterBegin.substring(0, endMatches.last().range.first)
                } else {
                    afterBegin
                }
                DocumentSplit(docClass, options, border, rawPreamble.trim(), body.trim())
            } else {
                DocumentSplit(docClass, options, border, afterClass.trim(), "")
            }
        }

        // 裸片段：提升开头连续的 preamble 指令
        val preambleSb = StringBuilder()
        var i = 0
        while (i < input.length) {
            // 跳过空白与注释行
            val wsStart = i
            while (i < input.length && input[i].isWhitespace()) i++
            if (i < input.length && input[i] == '%') {
                val nl = input.indexOf('\n', i)
                i = if (nl < 0) input.length else nl + 1
                continue
            }
            if (i >= input.length || input[i] != '\\') {
                i = wsStart
                break
            }
            val cmdEnd = readCommandNameEnd(input, i)
            val cmdName = input.substring(i + 1, cmdEnd)
            if (cmdName !in HOISTABLE_COMMANDS) {
                i = wsStart
                break
            }
            val stmtEnd = consumeCommandArguments(input, cmdName, cmdEnd)
            preambleSb.append(input, i, stmtEnd).append('\n')
            i = stmtEnd
        }
        val body = input.substring(i).trim()
        return DocumentSplit(null, "", null, preambleSb.toString().trim(), body)
    }

    private data class ParsedPreamble(
        val optionalPackages: Map<String, List<String>>,
        val tikzLibs: Set<String>,
        val pgfplotsLibs: Set<String>,
        val tcbLibs: Set<String>,
        val extraPreamble: String,
    )

    private fun parseUserPreamble(raw: String): ParsedPreamble {
        if (raw.isBlank()) {
            return ParsedPreamble(emptyMap(), emptySet(), emptySet(), emptySet(), "")
        }
        val optionalPackages = LinkedHashMap<String, MutableList<String>>()
        val tikzLibs = linkedSetOf<String>()
        val pgfplotsLibs = linkedSetOf<String>()
        val tcbLibs = linkedSetOf<String>()
        val extraSb = StringBuilder()

        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%') {
                val nl = raw.indexOf('\n', i)
                i = if (nl < 0) raw.length else nl + 1
                continue
            }
            if (ch == '\\') {
                val cmdEnd = readCommandNameEnd(raw, i)
                val cmdName = raw.substring(i + 1, cmdEnd)
                when (cmdName) {
                    "%", "\\" -> {
                        extraSb.append(raw, i, cmdEnd)
                        i = cmdEnd
                        continue
                    }
                    "usepackage", "RequirePackage" -> {
                        val (opts, posAfterOpts) = readOptionalBracket(raw, cmdEnd)
                        val (pkgsRaw, posAfterPkgs) = readRequiredBrace(raw, posAfterOpts)
                        if (pkgsRaw != null) {
                            val optList = opts?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                            val keptUnknown = mutableListOf<String>()
                            for (pkg in pkgsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                                when (pkg) {
                                    in CORE_PACKAGES, in STRIPPED_PACKAGES -> Unit
                                    in MANAGED_OPTIONAL_PACKAGES -> {
                                        val bucket = optionalPackages.getOrPut(pkg) { mutableListOf() }
                                        optList.forEach { if (it !in bucket) bucket.add(it) }
                                    }
                                    else -> keptUnknown.add(pkg)
                                }
                            }
                            if (keptUnknown.isNotEmpty()) {
                                extraSb.append("\\usepackage")
                                if (optList.isNotEmpty()) extraSb.append('[').append(optList.joinToString(",")).append(']')
                                extraSb.append('{').append(keptUnknown.joinToString(",")).append("}\n")
                            }
                            i = posAfterPkgs
                            continue
                        }
                    }
                    "usetikzlibrary" -> {
                        val (libsRaw, endPos) = readRequiredBrace(raw, cmdEnd)
                        if (libsRaw != null) {
                            libsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { tikzLibs.add(it) }
                            i = endPos
                            continue
                        }
                    }
                    "usepgfplotslibrary" -> {
                        val (libsRaw, endPos) = readRequiredBrace(raw, cmdEnd)
                        if (libsRaw != null) {
                            libsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pgfplotsLibs.add(it) }
                            i = endPos
                            continue
                        }
                    }
                    "tcbuselibrary" -> {
                        val (libsRaw, endPos) = readRequiredBrace(raw, cmdEnd)
                        if (libsRaw != null) {
                            libsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { tcbLibs.add(it) }
                            i = endPos
                            continue
                        }
                    }
                    in STRIPPED_PREAMBLE_CMDS -> {
                        // \setlength 仅在修改 \PreviewBorder 时剥离，其余保留
                        if (cmdName == "setlength") {
                            val (target, _) = readRequiredBrace(raw, cmdEnd)
                            if (target?.trim() != "\\PreviewBorder") {
                                extraSb.append(ch)
                                i++
                                continue
                            }
                        }
                        i = consumeCommandArguments(raw, cmdName, cmdEnd)
                        continue
                    }
                }
            }
            extraSb.append(ch)
            i++
        }

        val cleanedExtra = extraSb.toString()
            .lines()
            .map { it.trimEnd() }
            .joinToString("\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        return ParsedPreamble(optionalPackages, tikzLibs, pgfplotsLibs, tcbLibs, cleanedExtra)
    }

    private fun stripBeamerFrameIfNeeded(docClass: String?, body: String): String {
        if (!docClass.equals("beamer", ignoreCase = true)) return body
        return body
            .replace(Regex("""\\begin\{frame\}(?:\s*\[[^\]]*\])?(?:\s*\{[^}]*\})?"""), "")
            .replace("\\end{frame}", "")
            .trim()
    }

    private fun wrapStandaloneTikzOrBareAxis(docClass: String?, docOptions: String, body: String): String {
        val active = body.withoutTexComments()
        if (active.contains("\\begin{tikzpicture}")) return body
        val hasBareAxis = AXIS_LIKE_ENVS.any { active.contains("\\begin{$it}") }
        val isStandaloneTikz = docClass.equals("standalone", ignoreCase = true) &&
            docOptions.split(',').any { it.trim().equals("tikz", ignoreCase = true) } &&
            PREVIEW_ENVIRONMENTS.none { active.contains("\\begin{$it}") } &&
            MATH_ROOT_ENVS.none { active.contains("\\begin{$it}") }
        return if (hasBareAxis || isStandaloneTikz) {
            "\\begin{tikzpicture}\n$body\n\\end{tikzpicture}"
        } else {
            body
        }
    }

    private fun wrapPreviewAndMathIfNeeded(body: String): String {
        val active = body.withoutTexComments().trim()
        if (active.contains("\\begin{preview}")) return body
        val hasPreviewEnv = PREVIEW_ENVIRONMENTS.any { active.contains("\\begin{$it}") }
        if (hasPreviewEnv) return body
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return body
        val needsMath = MATH_ROOT_ENVS.any { active.contains("\\begin{$it}") } || active.contains("\\xymatrix")
        val alreadyMath = (active.startsWith("$") && active.endsWith("$")) ||
            (active.startsWith("\\[") && active.endsWith("\\]"))
        val inner = if (needsMath && !alreadyMath) {
            val lastLine = trimmed.substringAfterLast('\n')
            // A trailing TeX comment must not consume the closing dollar.
            if (lastLine.withoutTexComments() == lastLine) "\$$trimmed\$" else "\$$trimmed\n\$"
        } else trimmed
        return "\\begin{preview}\n$inner\n\\end{preview}"
    }

    /**
     * 清理 LLM 在 `$$...$$` 外壳影响下泄漏进纯 TikZ 语法位置的数学间距转义
     *（`\ `、`\<tab>`、`\,`、`\;`、`\:`、`\!`）：
     * 1. `\foreach ... in { ... }` 顶层列表（跳过嵌套 `{...}`、`$...$`、`%` 注释与 `\\`）；
     * 2. 不含 `{`/`}`/`$`/`;` 的裸坐标元组 `( ... )` 内数值/表达式前。
     * 不做全局替换，确保节点正文与公式 `$a\ b$` 保持原样。
     */
    internal fun normalizeLeakedSpacingEscapes(tex: String): String {
        if ('\\' !in tex) return tex
        return cleanCoordinateSpacingEscapes(cleanForeachSpacingEscapes(tex))
    }

    private fun isSpacingEscapeChar(ch: Char): Boolean =
        ch == ' ' || ch == '\t' || ch == ',' || ch == ';' || ch == ':' || ch == '!'

    private fun isNumericOrMacroStart(text: String, index: Int): Boolean {
        var i = index
        while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= text.length) return false
        val ch = text[i]
        return ch in '0'..'9' || ch == '-' || ch == '+' || ch == '.' || ch == '(' || ch == '\\'
    }

    private fun isBeforeListDelimiter(text: String, index: Int): Boolean {
        var i = index
        while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= text.length) return true
        return text[i] == ',' || text[i] == '/'
    }

    private fun cleanForeachSpacingEscapes(tex: String): String {
        if (!tex.contains("\\foreach")) return tex
        val sb = StringBuilder(tex.length)
        var i = 0
        while (i < tex.length) {
            val ch = tex[i]
            if (ch == '%') {
                val nl = tex.indexOf('\n', i)
                val end = if (nl < 0) tex.length else nl + 1
                sb.append(tex, i, end)
                i = end
                continue
            }
            if (ch == '\\' && i + 1 < tex.length) {
                val cmdEnd = readCommandNameEnd(tex, i)
                val cmdName = tex.substring(i + 1, cmdEnd)
                if (cmdName == "foreach") {
                    val listStart = findForeachListOpenBrace(tex, cmdEnd)
                    if (listStart >= 0) {
                        val listEnd = findMatchingDelimiter(tex, listStart, '{', '}')
                        if (listEnd > listStart) {
                            sb.append(tex, i, listStart + 1)
                            sb.append(cleanForeachListBody(tex.substring(listStart + 1, listEnd)))
                            sb.append('}')
                            i = listEnd + 1
                            continue
                        }
                    }
                }
                if (tex[i + 1] == '\\') {
                    sb.append(tex, i, i + 2)
                    i += 2
                    continue
                }
                sb.append(tex, i, cmdEnd)
                i = cmdEnd
                continue
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    private fun findForeachListOpenBrace(text: String, start: Int): Int {
        var i = start
        var braceDepth = 0
        var bracketDepth = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '%' -> {
                    val nl = text.indexOf('\n', i)
                    i = if (nl < 0) return -1 else nl + 1
                }
                ch == '\\' && i + 1 < text.length -> {
                    i = readCommandNameEnd(text, i)
                }
                ch == '{' -> {
                    braceDepth++
                    i++
                }
                ch == '}' -> {
                    if (braceDepth == 0) return -1
                    braceDepth--
                    i++
                }
                ch == '[' -> {
                    bracketDepth++
                    i++
                }
                ch == ']' -> {
                    if (bracketDepth > 0) bracketDepth--
                    i++
                }
                ch == ';' -> if (braceDepth == 0 && bracketDepth == 0) return -1 else i++
                braceDepth == 0 && bracketDepth == 0 && text.startsWith("in", i) -> {
                    val beforeOk = i == 0 || (!text[i - 1].isLetterOrDigit() && text[i - 1] != '@' && text[i - 1] != '\\')
                    val afterIdx = i + 2
                    val afterOk = afterIdx >= text.length || (!text[afterIdx].isLetterOrDigit() && text[afterIdx] != '@')
                    if (beforeOk && afterOk) {
                        val next = skipWhitespaceAndComments(text, afterIdx)
                        return if (next < text.length && text[next] == '{') next else -1
                    }
                    i++
                }
                else -> i++
            }
        }
        return -1
    }

    private fun cleanForeachListBody(body: String): String {
        val sb = StringBuilder(body.length)
        var i = 0
        var lastSignificant = '{'
        while (i < body.length) {
            val ch = body[i]
            when {
                ch == '%' -> {
                    val nl = body.indexOf('\n', i)
                    val end = if (nl < 0) body.length else nl + 1
                    sb.append(body, i, end)
                    i = end
                }
                ch == '{' -> {
                    val close = findMatchingDelimiter(body, i, '{', '}')
                    if (close > i) {
                        sb.append(body, i, close + 1)
                        i = close + 1
                    } else {
                        sb.append(ch)
                        i++
                    }
                    lastSignificant = 'x'
                }
                ch == '$' -> {
                    val isDouble = i + 1 < body.length && body[i + 1] == '$'
                    val delim = if (isDouble) "$$" else "$"
                    var j = i + delim.length
                    var found = -1
                    while (j < body.length) {
                        if (body[j] == '\\' && j + 1 < body.length) {
                            j += 2
                            continue
                        }
                        if (body.startsWith(delim, j)) {
                            found = j
                            break
                        }
                        j++
                    }
                    if (found >= 0) {
                        sb.append(body, i, found + delim.length)
                        i = found + delim.length
                    } else {
                        sb.append(ch)
                        i++
                    }
                    lastSignificant = 'x'
                }
                ch == '\\' && i + 1 < body.length -> {
                    val next = body[i + 1]
                    if (next == '\\') {
                        sb.append("\\\\")
                        i += 2
                        lastSignificant = 'x'
                    } else if (isSpacingEscapeChar(next)) {
                        val atItemStart = lastSignificant == '{' || lastSignificant == ','
                        val afterSlashNum = lastSignificant == '/' && isNumericOrMacroStart(body, i + 2)
                        val beforeDelim = isBeforeListDelimiter(body, i + 2)
                        if (atItemStart || afterSlashNum || beforeDelim) {
                            if (lastSignificant == ',' && (sb.isEmpty() || !sb.last().isWhitespace())) {
                                val nextChar = body.getOrNull(i + 2)
                                if (nextChar != null && !nextChar.isWhitespace() && nextChar != ',' && nextChar != '/') {
                                    sb.append(' ')
                                }
                            }
                            i += 2
                        } else {
                            sb.append(ch).append(next)
                            i += 2
                            lastSignificant = 'x'
                        }
                    } else {
                        sb.append(ch).append(next)
                        i += 2
                        lastSignificant = 'x'
                    }
                }
                ch.isWhitespace() -> {
                    sb.append(ch)
                    i++
                }
                ch == ',' || ch == '/' -> {
                    sb.append(ch)
                    lastSignificant = ch
                    i++
                }
                else -> {
                    sb.append(ch)
                    lastSignificant = 'x'
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun cleanCoordinateSpacingEscapes(tex: String): String {
        val sb = StringBuilder(tex.length)
        var i = 0
        while (i < tex.length) {
            val ch = tex[i]
            when {
                ch == '%' -> {
                    val nl = tex.indexOf('\n', i)
                    val end = if (nl < 0) tex.length else nl + 1
                    sb.append(tex, i, end)
                    i = end
                }
                ch == '\\' && i + 1 < tex.length -> {
                    sb.append(tex, i, i + 2)
                    i += 2
                }
                ch == '$' -> {
                    val isDouble = i + 1 < tex.length && tex[i + 1] == '$'
                    val delim = if (isDouble) "$$" else "$"
                    var j = i + delim.length
                    var found = -1
                    while (j < tex.length) {
                        if (tex[j] == '\\' && j + 1 < tex.length) {
                            j += 2
                            continue
                        }
                        if (tex.startsWith(delim, j)) {
                            found = j
                            break
                        }
                        j++
                    }
                    if (found >= 0) {
                        sb.append(tex, i, found + delim.length)
                        i = found + delim.length
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                ch == '(' -> {
                    val close = findMatchingDelimiter(tex, i, '(', ')')
                    if (close > i) {
                        val inner = tex.substring(i + 1, close)
                        if (',' in inner && '\\' in inner && '{' !in inner && '}' !in inner && '$' !in inner && ';' !in inner) {
                            sb.append('(').append(cleanCoordinateInner(inner)).append(')')
                            i = close + 1
                            continue
                        }
                    }
                    sb.append(ch)
                    i++
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun cleanCoordinateInner(inner: String): String {
        val sb = StringBuilder(inner.length)
        var i = 0
        var lastSignificant = '('
        while (i < inner.length) {
            val ch = inner[i]
            when {
                ch == '%' -> {
                    val nl = inner.indexOf('\n', i)
                    val end = if (nl < 0) inner.length else nl + 1
                    sb.append(inner, i, end)
                    i = end
                }
                ch == '\\' && i + 1 < inner.length -> {
                    val next = inner[i + 1]
                    if (next == '\\') {
                        sb.append("\\\\")
                        i += 2
                        lastSignificant = 'x'
                    } else if (
                        isSpacingEscapeChar(next) &&
                        (lastSignificant == '(' || lastSignificant == ',') &&
                        isNumericOrMacroStart(inner, i + 2)
                    ) {
                        if (lastSignificant == ',' && (sb.isEmpty() || !sb.last().isWhitespace())) {
                            val nextChar = inner.getOrNull(i + 2)
                            if (nextChar != null && !nextChar.isWhitespace()) {
                                sb.append(' ')
                            }
                        }
                        i += 2
                    } else {
                        sb.append(ch).append(next)
                        i += 2
                        lastSignificant = 'x'
                    }
                }
                ch.isWhitespace() -> {
                    sb.append(ch)
                    i++
                }
                ch == ',' -> {
                    sb.append(ch)
                    lastSignificant = ','
                    i++
                }
                else -> {
                    sb.append(ch)
                    lastSignificant = 'x'
                    i++
                }
            }
        }
        return sb.toString()
    }

    /**
     * 运行时归一化 PGF Math 弧度写法：平衡括号匹配 `sin(...)` / `cos(...)` 等三角函数，
     * 支持单变量与复合表达式（如 `sin(2*x rad)` -> `sin(deg(2*x))`、`cos((x-1) r)` -> `cos(deg((x-1)))`），
     * 跳过 `%` 注释行与已兼容写法（`deg(...)` / `*pi/180`）。
     */
    fun normalizePgfMath(tex: String): String {
        if (!tex.contains("rad", ignoreCase = true) && !tex.contains("r)", ignoreCase = true) && !tex.contains("r ", ignoreCase = true)) {
            return tex
        }
        val sb = StringBuilder(tex.length + 16)
        var i = 0
        while (i < tex.length) {
            val match = TRIG_HEAD_REGEX.find(tex, i)
            if (match == null) {
                sb.append(tex, i, tex.length)
                break
            }
            if (match.groups[1] == null) {
                sb.append(tex, i, match.range.last + 1)
                i = match.range.last + 1
                continue
            }
            sb.append(tex, i, match.range.first)
            val fn = match.groupValues[1].lowercase()
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(tex, openParen, '(', ')')
            if (closeParen < 0 || fn !in PGF_TRIG_FUNCS) {
                sb.append(tex, match.range.first, match.range.last + 1)
                i = match.range.last + 1
                continue
            }
            val inner = tex.substring(openParen + 1, closeParen)
            val radMatch = Regex("""^([\s\S]*?\S)\s+(?i:rad|r)\s*$""").find(inner)
            if (radMatch != null) {
                val expr = radMatch.groupValues[1].trim()
                val normalizedInner = normalizePgfMath(expr)
                sb.append(fn).append("(deg(").append(normalizedInner).append("))")
            } else {
                sb.append(tex, match.range.first, openParen + 1)
                    .append(normalizePgfMath(inner))
                    .append(')')
            }
            i = closeParen + 1
        }
        return sb.toString()
    }

    /**
     * 将 `[...]` 选项上下文中的 `#RGB` / `#RRGGBB` / `#RRGGBBAA` 替换为 `neomixhexN` 颜色名。
     * 支持嵌套 `[...]` 深度计数、多段混色（如 `#4A90D9!30!white`），跳过 `%` 注释与转义 `\#`。
     */
    fun normalizeHexColors(tex: String): Pair<String, List<String>> {
        val seen = LinkedHashMap<String, String>()
        val defs = mutableListOf<String>()
        val replaced = normalizeHexColors(tex, seen, defs)
        return replaced to defs
    }

    private fun normalizeHexColors(
        tex: String,
        seen: MutableMap<String, String>,
        defs: MutableList<String>,
        allowAnywhere: Boolean = false,
    ): String {
        if ('#' !in tex) return tex
        val sb = StringBuilder(tex.length)
        var bracketDepth = 0
        var i = 0
        while (i < tex.length) {
            val ch = tex[i]
            when {
                ch == '%' -> {
                    val nl = tex.indexOf('\n', i)
                    val end = if (nl < 0) tex.length else nl + 1
                    sb.append(tex, i, end)
                    i = end
                }
                ch == '\\' && i + 1 < tex.length && tex[i + 1] in charArrayOf('#', '[', ']', '%', '\\') -> {
                    sb.append(ch).append(tex[i + 1])
                    i += 2
                }
                ch == '[' -> {
                    bracketDepth++
                    sb.append(ch)
                    i++
                }
                ch == ']' -> {
                    if (bracketDepth > 0) bracketDepth--
                    sb.append(ch)
                    i++
                }
                ch == '#' && (allowAnywhere || bracketDepth > 0) -> {
                    val m = HEX_IN_OPT_REGEX.find(tex, i)
                    if (m != null && m.range.first == i) {
                        val raw = m.groupValues[1].lowercase()
                        val rgb = when (raw.length) {
                            3 -> raw.map { "$it$it" }.joinToString("")
                            6, 8 -> raw.take(6)
                            else -> null
                        }
                        if (rgb != null) {
                            val name = seen.getOrPut(rgb) {
                                val n = defs.size
                                defs.add("\\definecolor{neomixhex$n}{HTML}{$rgb}")
                                "neomixhex$n"
                            }
                            sb.append(name)
                            i = m.range.last + 1
                        } else {
                            sb.append(ch)
                            i++
                        }
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun readCommandNameEnd(text: String, backslashIndex: Int): Int {
        var i = backslashIndex + 1
        while (i < text.length && (text[i].isLetter() || text[i] == '@')) i++
        if (i == backslashIndex + 1 && i < text.length) i++
        return i
    }

    private fun skipWhitespaceAndComments(text: String, start: Int): Int {
        var i = start
        while (i < text.length) {
            when {
                text[i].isWhitespace() -> i++
                text[i] == '%' -> {
                    val nl = text.indexOf('\n', i)
                    i = if (nl < 0) text.length else nl + 1
                }
                else -> break
            }
        }
        return i
    }

    private fun readOptionalBracket(text: String, start: Int): Pair<String?, Int> {
        val i = skipWhitespaceAndComments(text, start)
        if (i >= text.length || text[i] != '[') return null to start
        val close = findMatchingDelimiter(text, i, '[', ']')
        return if (close >= 0) {
            text.substring(i + 1, close) to (close + 1)
        } else {
            null to start
        }
    }

    private fun readRequiredBrace(text: String, start: Int): Pair<String?, Int> {
        val i = skipWhitespaceAndComments(text, start)
        if (i >= text.length || text[i] != '{') return null to start
        val close = findMatchingDelimiter(text, i, '{', '}')
        return if (close >= 0) {
            text.substring(i + 1, close) to (close + 1)
        } else {
            null to start
        }
    }

    private fun consumeCommandArguments(text: String, cmdName: String, start: Int): Int {
        var i = start
        if (cmdName == "newcommand" || cmdName == "renewcommand" || cmdName == "providecommand") {
            val s = skipWhitespaceAndComments(text, i)
            if (s < text.length && text[s] == '*') i = s + 1
            val afterName = skipWhitespaceAndComments(text, i)
            i = if (afterName < text.length && text[afterName] == '{') {
                readRequiredBrace(text, afterName).second
            } else if (afterName < text.length && text[afterName] == '\\') {
                readCommandNameEnd(text, afterName)
            } else {
                return start
            }
            // 可选 [n][default] 与必需 {body}
            i = readOptionalBracket(text, i).second
            i = readOptionalBracket(text, i).second
            i = readRequiredBrace(text, i).second
            return i
        }
        if (cmdName == "DeclareMathOperator") {
            val s = skipWhitespaceAndComments(text, i)
            if (s < text.length && text[s] == '*') i = s + 1
            i = readRequiredBrace(text, i).second
            i = readRequiredBrace(text, i).second
            return i
        }
        if (cmdName == "definecolor" || cmdName == "setlength" || cmdName == "tdplotsetmaincoords") {
            repeat(if (cmdName == "definecolor") 3 else 2) {
                i = readRequiredBrace(text, i).second
            }
            return i
        }
        if (cmdName == "tdplotsetrotatedcoords") {
            repeat(3) { i = readRequiredBrace(text, i).second }
            return i
        }
        if (cmdName == "colorlet") {
            i = readOptionalBracket(text, i).second
            i = readRequiredBrace(text, i).second
            i = readRequiredBrace(text, i).second
            return i
        }
        if (cmdName == "newfontfamily" || cmdName == "newCJKfontfamily" || cmdName == "setCJKfamilyfont") {
            val s = skipWhitespaceAndComments(text, i)
            if (s < text.length && text[s] == '\\') i = readCommandNameEnd(text, s)
            else i = readRequiredBrace(text, s).second
            i = readOptionalBracket(text, i).second
            i = readRequiredBrace(text, i).second
            return i
        }
        // 默认消费至多 1 个可选 [...] 和至多 1 个必需 {...}
        i = readOptionalBracket(text, i).second
        val (_, afterBrace) = readRequiredBrace(text, i)
        return afterBrace
    }

    private fun findMatchingDelimiter(text: String, openIndex: Int, open: Char, close: Char): Int {
        var depth = 0
        var i = openIndex
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (ch == '%') {
                val nl = text.indexOf('\n', i)
                i = if (nl < 0) text.length else nl + 1
                continue
            }
            when (ch) {
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findUncommented(text: String, regex: Regex): MatchResult? =
        findAllUncommented(text, regex).firstOrNull()

    private fun findAllUncommented(text: String, regex: Regex): List<MatchResult> {
        val commentRanges = mutableListOf<IntRange>()
        var i = 0
        while (i < text.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (text[i] == '%') {
                val nl = text.indexOf('\n', i)
                val end = if (nl < 0) text.length else nl
                commentRanges.add(i until end)
                i = end + 1
                continue
            }
            i++
        }
        return regex.findAll(text).filter { m -> commentRanges.none { m.range.first in it } }.toList()
    }
}
