package app.androidrik.rikkahub.data.ai

import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.MarkdownVisualGuidanceMode
import app.androidrik.rikkahub.data.db.entity.MemoryFileEntity
import app.androidrik.rikkahub.data.ai.tools.PLAN_MODE_SYSTEM_NOTE
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.ai.provider.ModelAbility

import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.withoutUiNotices
import app.androidrik.ai.ui.expandNotices
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isEmptyRefusal
import app.androidrik.rikkahub.data.ai.prompts.partitionCheckpointMessages
import app.androidrik.ai.ui.limitContext
import app.androidrik.rikkahub.data.ai.tools.local.CHART_ROUTING_HINT
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.AssistantVisualGuidanceMode
import app.androidrik.rikkahub.data.model.CardSlot
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.cardPartsDivergeFromSystemPrompt
import app.androidrik.rikkahub.data.model.effectiveCardSlotOrder
import app.androidrik.rikkahub.data.model.hasCardParts
import app.androidrik.rikkahub.data.model.isHtmlCardRenderingEnabled
import app.androidrik.rikkahub.data.model.renderCardSlotBlock

/**
 * 发送给 provider 的消息组装——**真实请求与「拼装预览」的唯一共同来源**。
 *
 * 背景（`docs/research/peer-apps-benchmark.md` §6.7 ③）：原先这段组装内联在
 * [GenerationHandler.generateInternal] 里，任何「预览」只能另写一份，而两份实现必然漂移
 * ——预览会显示一个与真实请求不同的东西，比没有预览更糟（社区讨论里 Tavo 的
 * 「实际拼装后提示词」正是这个价值点）。
 *
 * 因此这里把组装抽成纯函数：真实路径与预览**调用同一个函数**，结构上不可能不一致。
 *
 * 分工：
 * - [buildSystemPromptText]：system 消息的正文（systemPrompt + 记忆 + 工具 schema + 渲染提示）
 * - [buildSendWindowMessages]：压缩窗口 + 上下文截断后的对话消息
 * - [buildInternalMessages]：把两者合成最终列表（真实请求用的就是这个）
 */

/**
 * system 内部的一个**带来源标记的块**。
 *
 * `buildSystemPromptText` = 各块 content 以单个 `\n` 连接；块结构本身不改变发送内容，
 * 它存在的意义是**归因**——拼装预览（`PromptInspector`）据此把 system 大段细分为
 * 「人设/记忆/工具 schema/渲染提示/角色卡槽位」等来源段（#1542 复核 Tier B / Tier 4）。
 */
internal data class SystemBlock(
    val source: SystemBlockSource,
    /** 卡槽块的槽位（source == [SystemBlockSource.CARD_SLOT] 时非空），供预览显示具体槽名。 */
    val cardSlot: CardSlot? = null,
    val content: String,
    /**
     * 本块与**下一块**之间的分隔符（最后一块不使用）。
     *
     * 默认单换行（历史行为：`appendLine()` 分隔）；卡槽块之间是**双换行**
     * （`buildCardSystemPrompt` 的历史连接符——槽间是空行分隔）。逐字节契约的一部分。
     */
    val separatorAfter: String = "\n",
)

internal enum class SystemBlockSource {
    /** 助手人设（systemPrompt，或会话级覆盖） */
    PERSONA,

    /** 单个卡槽（仅在 PERSONA 未漂移的角色卡助手里拆出，见 [buildSystemBlocks]） */
    CARD_SLOT,

    MEMORY,

    /**
     * L1 锚点（进 system）。**无锚点时不产生该块** —— 见 [buildMemoryAnchorPrompt]。
     */
    ANCHOR,

    /** 单个工具的 systemPrompt */
    TOOL,

    DIAGRAM_HINT,

    MATH_HINT,

    /**
     * 交互式可视化卡片引导（#2475，包 3）。**与 [DIAGRAM_HINT] 互斥**：
     * 两者同时注入等于给模型两套互相竞争的绘图规范（参见 [resolveVisualCardGuidance]）。
     */
    VISUAL_CARD_HINT,
    MARKDOWN_VISUAL_HINT,
}

/**
 * 解析「模型可视化引导」是否生效（纯函数，包 3 / #2475）。
 *
 * 三条短路规则都有实际后果，改动前请确认：
 * 1. `pureRequest`（纯净请求）永不注入 —— 该模式承诺「不给模型任何附加指令」。
 * 2. 卡片渲染本身被禁用时强制不注入 —— 否则会教模型输出前端根本不渲染的卡片源码，
 *    用户只看到一坨原始 HTML。这里的「禁用」判定与 UI 侧共用
 *    [isHtmlCardRenderingEnabled] 同一规则（全局总开关优先于助手档位）。
 * 3. 助手三档覆写全局开关（`FOLLOW_GLOBAL` / `ENABLED` / `DISABLED`）。
 */
internal fun resolveVisualCardGuidance(
    displaySetting: DisplaySetting,
    assistant: Assistant,
): Boolean {
    if (assistant.pureRequest) return false
    val groups = displaySetting.visualGuidanceGroups
    if (!groups.htmlSvgCards && !groups.interactiveEdu) return false
    if (!isHtmlCardRenderingEnabled(displaySetting, assistant)) return false
    return when (assistant.visualCardGuidanceMode) {
        AssistantVisualGuidanceMode.FOLLOW_GLOBAL -> displaySetting.enableVisualCardGuidance
        AssistantVisualGuidanceMode.ENABLED -> true
        AssistantVisualGuidanceMode.DISABLED -> false
    }
}

/**
 * 交互桥是否对本次请求可见（包 4 §6.3 第 2 条）。
 *
 * 与 [resolveVisualCardGuidance] 同源：纯净请求、卡片渲染关闭时一律 false；此外还要求
 * 用户显式开启 [DisplaySetting.enableHtmlCardInteraction]，否则模型会尝试调用
 * `window.RikkaCard`——而卡片页根本没有注入该对象。
 */
internal fun resolveCardInteractionGuidance(
    displaySetting: DisplaySetting,
    assistant: Assistant,
): Boolean {
    if (assistant.pureRequest) return false
    if (!isHtmlCardRenderingEnabled(displaySetting, assistant)) return false
    return displaySetting.enableHtmlCardInteraction
}

/** Both the optional system guidance and a standalone legacy redraw request need these rules. */
internal const val VISUAL_LIBRARY_HINT = """Use inline CSS/JS and only bundled assets. No CDN, remote images or network requests. For html-card use absolute URLs under https://cards.rikkahub.invalid/assets/ in script src or stylesheet href:
https://cards.rikkahub.invalid/assets/chart.umd.min.js (Chart), katex.min.css + katex.min.js (katex.render, optional katex-auto-render.min.js and mhchem.min.js for \ce), rikka-plot.min.js (RikkaPlot.plot(el,{xDomain,yDomain,series:[{type:'fn',fn:Math.sin,shadeTo:'xAxis',shadeDomain:[0,Math.PI],shadeOpacity:.2,dashed:true}],annotations:[{x:0,y:0,text:'O'}]})). Other series: parametric (xFn,yFn), polar (rFn), points (data), vector/segment (from,to).
Geometry: rikka-geo.min.js, const b=RikkaGeo.board(el,{viewBox:[-4,-3,4,3]}); b.circle([0,0],2); b.segment([0,0],[2,0]); b.label([2,0],'A',{anchor:'ne'}). Coordinates are y-up.
Diagrams: rikka-diag.min.js provides RikkaDiag.circuit(el,{components,wires}), RikkaDiag.cd(el,{cells,arrows}), and RikkaDiag.quantum(el,{qubits,ops}).
Molecules/reactions: load smiles-drawer.min.js then rikka-chem.min.js; RikkaChem.draw(el,'c1ccccc1') takes SMILES or reaction SMILES.
For math labels use a position:relative wrapper with a display:block;width:100% SVG and absolute HTML labels (pointer-events:none) at matching percentages. Render with katex.render(tex,span,{throwOnError:false})."""

/** Expanded only for a user-initiated redraw. The original source is formatted separately. */
internal const val TIKZ_REDRAW_GUIDE = """$VISUAL_LIBRARY_HINT
Load scripts in order before drawing into a div. Use width:100%, content height, and var(--md-on-surface).
RikkaGeo points are [x,y] or {x,y}. viewBox=[xmin,ymin,xmax,ymax]. Board methods: point(P), line(A,B), ray(A,B), segment(A,B), arrow(A,B), vector(O,displacement), polygon(points,{fillOpacity:.2}), circle(C,r), circle3(A,B,C), rightAngle(A,O,B), angleArc(O,A,B,{r,label}), tickMarks(segment,count), label(P,text,{dx,dy,tex:true}). Load KaTeX for tex labels.
RikkaGeo.midpoint(A,B), foot(P,[A,B]), parallelLine(P,[A,B]), perpendicularLine(P,[A,B]), bisector(O,A,B), intersectLL(line,line) (point or null), intersectLC(line,circle), intersectCC(circle,circle), tangentPoints(P,circle) (arrays). Circle={c:[x,y],r}. Example: const c=b.circle([0,0],1); for(const p of RikkaGeo.tangentPoints([2,0],c)) b.segment([2,0],p);
RikkaDiag.circuit(el,{components:[{id,type,at:[x,y],rotate:0|90|180|270,mirror:false|true|'y',label,value,style:'iec'|'ansi'}],wires:[['R1.p2',[3,2],'Q1.b']],dots,terminals:[{at,label}]}) uses y-up grid coords; mirror runs before rotate, explicit waypoints preferred, T-junctions auto-dot, crossings auto-hop. Pins: resistor/potentiometer/capacitor/inductor/switch/switch_nc/voltmeter/ammeter/lamp (p1,p2; pot wiper), cap_pol/vdc/battery/idc/vdep/idep (pos,neg), vac (p1,p2), diode/led/zener (a,k), bridge (ac1,ac2,pos,neg), gnd/vcc (p1), npn/pnp (b,c,e), nmos/pmos (g,d,s), opamp (in_p,in_n,out), opamp_pwr (also vp,vn).
RikkaDiag.cd(el,{cells:[{c,r,tex}],arrows:[{from:[c,r],to:[c,r],label,tex:true,pos:.5,bend:.25,dashed,hook:'tail'|'head',shape:'two'|'equal'}]}). Load KaTeX for tex.
RikkaDiag.quantum(el,{qubits:3,ops:[{gate:'H',target:0,t:0},{gate:'CNOT',ctrl:0,target:1,t:1},{gate:'R2',ctrl:1,target:0,t:2},{type:'swap',targets:[0,2],t:3},{type:'measure',target:0,t:4}]}).
Use RikkaChem.draw(el,smiles) for known structures. Separate molecules with dots and reaction sides with > (reactants>agents>products or reactants>>products). Preserve stereochemistry. Use mhchem for formula text."""

internal const val VISUAL_INTERACTIVE_KIT_HINT =
    "Interactive learning & project kit: https://cards.rikkahub.invalid/assets/rikka-edu.min.js exposes RikkaEdu for parameter labs (lab(el,{title,params:[{id,label,type:'range'|'toggle'|'select',min,max,step,value}],render(stage,vals,ctx)})), code/algorithm steppers (stepper(el,{code,steps})), flashcards(el,{cards:[{front,back,hint}]}), quiz(el,{questions:[{prompt,options,answer,explanation}]}), gantt(el,{tasks}), board(el,{columns}), mindmap(el,{root}), graph(el,{direction,nodes,edges}), compare(el,{before,after}), annotate(el,{svg,hotspots:[{x,y,label,detail}]}) and gallery(el,{items}). Paint frame 0 synchronously; prefer plain Markdown, tables, Mermaid or chart_display whenever static presentation suffices."

/**
 * 交互式可视化卡片引导正文（#2475，包 3）。
 *
 * **必须与客户端真实渲染能力严格同步**（`CardDocumentBuilder` 的沙箱 CSP、
 * `CardLocalAssets.ALLOWED_ASSET_PATHS` 的随包库清单）——教出跑不起来的代码
 * 比不引导更糟：模型会写 `height:100vh`、外链 CDN 脚本，卡片里将是一片空白。
 * 随包库路径/全局变量由 `CardLocalAssets` 与 `assets/cards/` 决定，改任一侧都要同步这里。
 */
internal const val VISUAL_CARD_HINT = """When a figure explains better than prose (function plots, geometry or circuit diagrams, data charts, flowcharts, interactive teaching widgets), embed a self-contained visual card in your reply instead of describing it in words.
Fence selection: prefer ```html-card (always rendered, independent of the plain HTML preview setting) or ```html; you may start the block with <!-- title: short title --> for a heading. Use ```svg with an explicit viewBox for static vector geometry, and ```mermaid for flowcharts/sequence/state diagrams. While this guidance is active, do NOT emit tikzpicture, circuitikz, pgfplots or other TikZ sources — reproduce that content with HTML5 SVG/Canvas and the bundled libraries below.
$VISUAL_LIBRARY_HINT
$VISUAL_INTERACTIVE_KIT_HINT
Layout: never lock the height with height:100vh or min-height:100vh; use width:100%; max-width:100% and let the card grow with its content. Colors must follow light/dark automatically via the CSS variables --md-on-surface, --md-surface-container, --md-primary and --md-outline-variant."""

/**
 * 交互桥附加段（包 4，约 60 tokens）：仅当卡片交互桥开启时拼接在 [VISUAL_CARD_HINT] 之后。
 *
 * 必须与 `CardBridge` 的白名单严格一致——`compose` / `requestSend` / `expand` 只有
 * 真实点击才生效，`requestSend` 还会弹出用户确认框；写错方法名只会让模型反复撞错。
 */
internal const val VISUAL_CARD_INTERACTION_HINT = """Interactive bridge: the card page exposes window.RikkaCard with getState(), setState(obj), toast(msg), expand(), compose(text, replace) and requestSend(text). State changes must be driven by real user input events (a tap on the card is required for expand/compose/requestSend, and requestSend always asks the user to confirm before anything is sent). Never try to send messages or rewrite the conversation on your own, and never poll in a loop."""

/**
 * 组装 system 消息的**块列表**（[buildSystemPromptText] 的真相源，拼装预览的归因来源）。
 *
 * ⚠️ 逐字节契约：`buildSystemBlocks(...).joinToString("\n") { it.content }` 必须与
 * 历史输出完全一致（`PromptAssemblyTest` 锁着）。分隔符是**单个 `\n`**——各块 content
 * 原样拼接，包括空内容的工具块（历史上会留下孤立换行，保持不变）。
 *
 * 角色卡的特别处理（#1542 复核 Tier B）：**未漂移**的角色卡助手
 * （`hasCardParts` 且 `systemPrompt == buildCardSystemPrompt(...)`）的 system 由
 * **卡槽逐槽渲染**成带来源的块——槽位开关/排序**即时生效**（无需点「重新生成提示词」），
 * 且预览能按槽归因。输出与原 systemPrompt **逐字节相同**（「未漂移」的定义即是如此），
 * 故这是零行为变更的身份升级。
 * - 漂移（用户手改过 systemPrompt）：手改内容**优先**，整段作为单个 PERSONA 块，
 *   漂移提示照旧引导「重建将替换为字段内容」。
 * - 会话级自定义提示词：优先于一切（历史行为），同样走单个 PERSONA 块。
 */
internal fun buildSystemBlocks(
    assistant: Assistant,
    settings: Settings,
    model: Model,
    messages: List<UIMessage>,
    memories: List<AssistantMemory>,
    tools: List<Tool>,
    conversationSystemPrompt: String?,
    /**
     * 会话级「不使用记忆」（隐身对话）：为真时**整个记忆块都不出现**。
     *
     * 为什么不是「传空列表」：那样仍会渲染出记忆块的外壳（标题 + 纪律 + 空数组 + 清单标题），
     * 等于告诉模型「这里有记忆系统，只是空的」——与「这次对话不碰记忆库」的语义不符。
     */
    memoryDisabled: Boolean = false,
    /**
     * **冻结的锚点 id 集合**（`null` = 未冻结）：非 null 时只渲染这些锚点。
     *
     * 冻结的是**集合**，文本仍按 [memories] 实时渲染 —— 于是「删掉一条锚点」立刻消失、
     * 「改写一条锚点」立刻生效，而新固化的锚点不会挤进本会话（要生效走记忆页手动刷新）。
     * 空集 = 冻结那一刻没有锚点 ⇒ 不产生该块（不变式：无锚点 ⇒ 无块）。
     * 见 `docs/design/design-memory-injection-tiering.md` §5。
     */
    frozenAnchorIds: Set<String>? = null,
    /** Reuse the exact selection/counting snapshot used for the request tail and preview. */
    memoryPlan: MemoryInjectionPlan? = null,
): List<SystemBlock> {
    val blocks = mutableListOf<SystemBlock>()

    // 人设区：会话级覆盖 > 漂移的原文 > 未漂移角色卡的逐槽渲染
    val usesConversationOverride =
        assistant.allowConversationSystemPrompt && !conversationSystemPrompt.isNullOrBlank()
    val personaIsCardSlots = !usesConversationOverride &&
        assistant.hasCardParts &&
        !assistant.cardPartsDivergeFromSystemPrompt()
    when {
        usesConversationOverride -> blocks += SystemBlock(
            SystemBlockSource.PERSONA,
            content = conversationSystemPrompt!!,
        )

        personaIsCardSlots -> {
            assistant.effectiveCardSlotOrder
                .filter { it !in assistant.disabledCardSlots }
                .forEach { slot ->
                    renderCardSlotBlock(slot, assistant.name, assistant)?.let { content ->
                        blocks += SystemBlock(SystemBlockSource.CARD_SLOT, cardSlot = slot, content = content)
                    }
                }
            // 槽间分隔是双换行（buildCardSystemPrompt 的历史连接符）；最后一个卡槽块与
            // 后续块（记忆/渲染提示）之间仍是单换行（历史：system 整体 + appendLine）
            for (i in 0 until blocks.lastIndex) {
                val b = blocks[i]
                if (b.source == SystemBlockSource.CARD_SLOT &&
                    blocks[i + 1].source == SystemBlockSource.CARD_SLOT
                ) {
                    blocks[i] = b.copy(separatorAfter = "\n\n")
                }
            }
        }

        assistant.systemPrompt.isNotBlank() -> blocks += SystemBlock(
            SystemBlockSource.PERSONA,
            content = assistant.systemPrompt,
        )
    }

    if (assistant.pureRequest) return blocks

    // 记忆（会话级「不使用记忆」时整块不发）
    if (assistant.enableMemory && !memoryDisabled) {
        val plan = memoryPlan ?: if (assistant.memoryMode == MemoryMode.FILES) {
            buildFileMemoryPlan(emptyList(), settings.memoryInjectBudgetTokens, tools.any { it.name == FILE_MEMORY_TOOL })
        } else {
            buildMemoryInjectionPlan(
                memories, settings.memoryInjectBudgetTokens,
                query = memoryQueryOf(messages), frozenAnchorIds = frozenAnchorIds,
            )
        }
        // The component strings already contain their newlines; do not add unbudgeted separators.
        if (plan.anchorText.isNotBlank()) {
            blocks += SystemBlock(SystemBlockSource.ANCHOR, content = plan.anchorText, separatorAfter = "")
        }
        if (plan.disciplineText.isNotBlank()) {
            blocks += SystemBlock(SystemBlockSource.MEMORY, content = plan.disciplineText, separatorAfter = "")
        }
    }
    // 工具prompt（同一 MCP 服务器的多个工具共享同一段 server instructions，去重避免重复注入；
    // 空白 prompt 保持逐工具占位的既有逐字节契约，不参与去重）
    val emittedToolPrompts = HashSet<String>()
    tools.forEach { tool ->
        val prompt = tool.systemPrompt(model, messages)
        if (prompt.isBlank() || emittedToolPrompts.add(prompt)) {
            blocks += SystemBlock(SystemBlockSource.TOOL, content = prompt)
        }
    }
    // 传统 TikZ 引导（DIAGRAM_HINT）在 T1（包 5）随原生 TeX 引擎一并退场：引擎已物理移除，
    // 继续要求模型输出 $$...\begin{tikzpicture}...$$ 只会得到源码卡片。绘图职责由
    // VISUAL_CARD_HINT（包 3）+ 方案 C 本地可视化库承担；`enableDiagramRendering` 仅作为
    // 旧备份/旧 JSON 的兼容字段保留（见 DisplaySetting）。
    val display = settings.displaySetting
    val groups = display.visualGuidanceGroups
    val visualCardGuidance = resolveVisualCardGuidance(display, assistant)
    // 数学公式提示（启用 LaTeX 渲染时）：引导模型用 \(...\) / $...$ 输出公式并触发 BetterText/KaTeX 公式渲染。
    // 注意：定界符内不能有空格（$ x^2 $ 不会被识别为公式）；括号形式 \(x^2\) 更稳妥。
    // 中文必须用 \text{...} 包住或放在公式外：\ 后直接跟中文会被当成 control symbol
    //（\质能方程），BetterText 的 KaTeX 移植按“不支持的命令”标红并继续渲染剩余部分。
    if (settings.displaySetting.enableLatexRendering) {
        blocks += SystemBlock(
            SystemBlockSource.MATH_HINT,
            content = """For math formulas, wrap them in \( ... \) (preferred) or $...$ with NO whitespace immediately after the opening delimiter and before the closing delimiter, e.g. \(x^2 + y^2 = r^2\) or $\frac{a}{b}$ or $\sqrt{x}$. They render as inline math symbols. If a formula contains Chinese text, put the Chinese inside \text{...} (e.g. \(\text{质能方程}: E = mc^2\)), or keep it outside the formula (质能方程：\(E = mc^2\)). NEVER write a backslash directly before a Chinese character: \质能方程 is invalid LaTeX and renders as red error text.""",
        )
    }
    // 交互式可视化卡片引导（#2475，包 3）：位置固定在 MATH_HINT 之后（顺序即前缀缓存的稳定性来源）。
    if (visualCardGuidance) {
        val interactionGuidance = resolveCardInteractionGuidance(settings.displaySetting, assistant)
        val content = buildString {
            append(when {
                !groups.htmlSvgCards -> "For interactive exercises use a self-contained ```html-card. " +
                    VISUAL_LIBRARY_HINT.substringBefore('\n') + "\n" + VISUAL_INTERACTIVE_KIT_HINT + "\nLayout:" +
                    VISUAL_CARD_HINT.substringAfter("\nLayout:")
                !groups.interactiveEdu -> VISUAL_CARD_HINT.replace("$VISUAL_INTERACTIVE_KIT_HINT\n", "")
                    .replace(", interactive teaching widgets", "")
                else -> VISUAL_CARD_HINT
            }.let { if (groups.dataMetrics) it else it.replace(" or chart_display", "") })
            if (interactionGuidance) append("\n$VISUAL_CARD_INTERACTION_HINT")
            if (groups.dataMetrics && display.chartBackend.prefersWeb() &&
                ModelAbility.TOOL in model.abilities && tools.any { it.name == "chart_display" }
            ) append("\n$CHART_ROUTING_HINT")
        }
        blocks += SystemBlock(SystemBlockSource.VISUAL_CARD_HINT, content = content)
    }
    val rich = display.markdownVisualGuidanceMode == MarkdownVisualGuidanceMode.RICH
    if (display.markdownVisualGuidanceMode != MarkdownVisualGuidanceMode.OFF) {
        val callouts = groups.callouts && display.calloutStyle != CalloutStyle.PLAIN
        val content = buildList {
            if (callouts) {
                add("For key advice or risks only, optionally use one or two Markdown callouts per reply. " +
                    "Put > [!TIP], > [!NOTE] or > [!WARNING] on its own line and prefix body lines with >. Skip casual chat.")
                if (rich) {
                    add("Other types: IMPORTANT, CAUTION, SUCCESS, ERROR, QUESTION, EXAMPLE, QUOTE, SUMMARY, BUG.")
                    val detail = if (groups.structured) " or ::: details Title" else ""
                    add("For optional detail use > [!EXAMPLE]- Title$detail to start folded; keep warnings visible.")
                }
            }
            if (rich && groups.structured) {
                if (!callouts) add("Use ::: details Title for optional explanations.")
                add("When structure clarifies multi-step guides, variants, timelines, pros/cons, or folder layouts, optionally use " +
                    "::: steps, ::: tabs (with ::: tab), ::: timeline, ::: compare (with ### headings), or ```tree fences.")
            }
            if (rich && groups.dataMetrics) {
                add("For compact data blocks, wrap a Markdown table inside ::: metrics (label, value, optional change with [good]/[bad], optional 4th-column comma numbers or target), " +
                    "::: progress (item, % or num/den, optional note), ::: rating (name, score, positive maximum, optional note, up to 20 rows, no inferred scales), " +
                    "::: ranking (name, value, optional note; keeps order), or ::: sparkline (label, value, comma numbers, optional change).")
            }
        }.joinToString(" ")
        if (content.isNotEmpty()) blocks += SystemBlock(SystemBlockSource.MARKDOWN_VISUAL_HINT, content = content)
    }
    return blocks
}

/**
 * 块 → system 文本：按各块的 [SystemBlock.separatorAfter] 拼接（逐字节契约见 [buildSystemBlocks]）。
 *
 * 提成独立函数：`buildSystemPromptText` 与测试/归因侧共用同一连接实现，
 * 避免测试里手写 join 分隔符与实现漂移（实测踩到：卡槽间是双换行，手写单换行必红）。
 */
internal fun joinSystemBlocks(blocks: List<SystemBlock>): String {
    if (blocks.isEmpty()) return ""
    return buildString {
        blocks.forEachIndexed { i, block ->
            append(block.content)
            if (i < blocks.lastIndex) append(block.separatorAfter)
        }
    }
}

/**
 * 组装 system 消息正文。
 *
 * 顺序即前缀缓存的稳定性来源：**任何一段内容变化都会作废整段前缀缓存**（system 在位置 0）。
 * 调用方改动此处顺序前请先读 `docs/research/peer-apps-benchmark.md` §6.7 ④。
 *
 * 实现为 [buildSystemBlocks] 经 [joinSystemBlocks] 的连接（逐字节契约见其 kdoc）。
 */
internal fun buildSystemPromptText(
    assistant: Assistant,
    settings: Settings,
    model: Model,
    messages: List<UIMessage>,
    memories: List<AssistantMemory>,
    tools: List<Tool>,
    conversationSystemPrompt: String?,
    memoryDisabled: Boolean = false,
    /** 冻结的锚点 id 集合：非 null 时只渲染这些锚点（见 [buildSystemBlocks] 同名参数）。 */
    frozenAnchorIds: Set<String>? = null,
    memoryPlan: MemoryInjectionPlan? = null,
): String = joinSystemBlocks(
    buildSystemBlocks(
        assistant = assistant,
        settings = settings,
        model = model,
        messages = messages,
        memories = memories,
        tools = tools,
        conversationSystemPrompt = conversationSystemPrompt,
        memoryDisabled = memoryDisabled,
        frozenAnchorIds = frozenAnchorIds,
        memoryPlan = memoryPlan,
    )
)

/**
 * 对话消息部分（不含 system）：压缩窗口 + 上下文截断。
 *
 * 每步对 live [messages] 重算（而非传入冻结列表）——否则本回合内工具调用的结果
 * 进不了上下文，模型会重复调用同一工具。检查点固定在窗口最前
 * 且不参与 [limitContext] 截断（limitContext 保留尾部会截掉开头的检查点）。
 *
 * 注意：回写基线仍是**全量** messages（由调用方持有），这里产出的合成消息不会被持久化。
 * 见 `docs/design/design-auto-compaction.md` §4.2。
 */
internal fun buildSendWindowMessages(
    messages: List<UIMessage>,
    compressionWindow: Conversation.CompressionWindow?,
    contextMessageLimit: Int,
): List<UIMessage> {
    // Only native checkpoints are synthetic. Persisted upstream checkpoints stay in
    // order here: limitContext retains the last flagged original and limits its suffix.
    val (checkpointMessages, restMessages) =
        (compressionWindow?.applyTo(messages) ?: messages).partitionCheckpointMessages()
    return buildList {
        addAll(checkpointMessages)
        addAll(restMessages.limitContext(contextMessageLimit))
    }
}

/**
 * 完整内部消息列表：system（若非空）+ 对话窗口。
 *
 * **真实请求路径**（[GenerationHandler.generateInternal]）与**拼装预览**
 * （`PromptInspector`）都必须走这里，不要各自组装。
 */
internal data class AssembledRequest(val messages: List<UIMessage>, val memoryPlan: MemoryInjectionPlan)

internal fun buildInternalMessagesWithPlan(
    assistant: Assistant,
    settings: Settings,
    model: Model,
    messages: List<UIMessage>,
    memories: List<AssistantMemory>,
    tools: List<Tool>,
    conversationSystemPrompt: String?,
    compressionWindow: Conversation.CompressionWindow?,
    /** 空回复补救提示（一次性）：追加到系统提示尾部，不进入对话历史、拼装预览不受影响 */
    recoveryHint: String? = null,
    /**
     * 规则提醒块（一次性）：命中时追加到**对话尾部**的合成 USER 消息，不进入对话历史。
     * 与记忆块同款做法与同款理由（见下方注释）；null/空白 = **不产生任何消息**
     * （空块会让每轮白付一段 token，且破坏"L0 逐字节恒定"）。
     */
    ruleReminder: String? = null,
    /** 会话级「不使用记忆」（隐身对话）：为真时不注入记忆块，见 [buildSystemBlocks] */
    memoryDisabled: Boolean = false,
    /** 冻结的锚点 id 集合：来自 `Conversation.frozenAnchorIds`（null = 未冻结）。 */
    frozenAnchorIds: Set<String>? = null,
    /** 仅用于诊断：把组装内部各阶段耗时记进预览的计时表。 */
    timing: PromptInspectionTiming? = null,
    /** 预览专用：并行预算好的逐条记忆成本。 */
    precomputedMemoryEntryCosts: Map<String, Int>? = null,
    /**
     * 上下文净化 dry-run 观察者（P0，`design-context-purification.md` §4.5/§11）：
     * 非 null 时在发送窗口组装完成后跑一次 [ContextPurifier.purgeSendWindow] 并回调报告。
     * **不改发送内容**——P1 才把净化副本换成实发；null（无头 run / 预览）则完全不算。
     */
    purgeObserver: ((ContextPurifier.Result) -> Unit)? = null,
    memoryFiles: List<MemoryFileEntity> = emptyList(),
    frozenFileAnchorIds: Set<String>? = null,
    memoryToolBinding: String? = null,
    sharedMemory: SharedMemorySession? = null,
    permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
): AssembledRequest {
    val windowRaw = if (assistant.pureRequest) {
        messages.pureHistory(model, tools, compressionWindow, assistant.contextMessageLimit)
    } else {
        buildSendWindowMessages(messages, compressionWindow, assistant.contextMessageLimit)
    }
    // §4.5 落点：limitContext 之后、withoutUiNotices 之前；纯函数不抛、不改发送。
    purgeObserver?.let { observer ->
        val report = ContextPurifier.purgeSendWindow(windowRaw)
        if (report.windowCount > 0) observer(report)
    }
    val memoryBinding = memoryToolBinding ?: assistant.memoryContext(memoryDisabled)
    val cleanWindow = windowRaw.mapNotNull {
        // Keep the source marker in the transcript, but never replay a previous invitation as instructions.
        val oldInvitation = it.isNaturalInvitation && it.id != messages.lastOrNull()?.id
        if (it.isEmptyRefusal || oldInvitation) null
        else it.withoutUiNotices().withMemoryToolHistoryFor(memoryBinding, sharedMemory)
    }
    val windowMessages = assistant.groupChatContext?.project(cleanWindow) ?: cleanWindow
    timing?.mark("asm_window")
    // Capture query, time, tokenizer strategy, rendered texts and selection once for this request.
    val memoryPlan = if (assistant.pureRequest) {
        MemoryInjectionPlan(budgetTokens = settings.memoryInjectBudgetTokens)
    } else if (assistant.enableMemory && !memoryDisabled && assistant.memoryMode == MemoryMode.FILES) {
        buildFileMemoryPlan(
            memoryFiles,
            settings.memoryInjectBudgetTokens,
            ModelAbility.TOOL in model.abilities && tools.any { it.name == FILE_MEMORY_TOOL },
            frozenFileAnchorIds,
        )
    } else {
        buildMemoryInjectionPlan(
            memories = if (assistant.enableMemory && !memoryDisabled) memories else emptyList(),
            budgetTokens = settings.memoryInjectBudgetTokens,
            query = memoryQueryOf(windowMessages),
            frozenAnchorIds = frozenAnchorIds,
            timing = timing,
            precomputedEntryCosts = precomputedMemoryEntryCosts,
        )
    }
    if (memoryPlan.fullText.any { it.sharedReadOnly } || memoryPlan.indexed.any { it.sharedReadOnly }) {
        sharedMemory?.markUsed()
    }
    timing?.mark("asm_memoryPlan")
    val baseSystem = buildSystemPromptText(
        assistant = assistant,
        settings = settings,
        model = model,
        messages = messages,
        memories = memories,
        tools = tools,
        conversationSystemPrompt = conversationSystemPrompt,
        memoryDisabled = memoryDisabled,
        frozenAnchorIds = frozenAnchorIds,
        memoryPlan = memoryPlan,
    )
    timing?.mark("asm_systemBlocks")
    // PLAN 档只读引导追加在系统提示末尾（仅当 PLAN 档生效，GUARDED/FULL 逐字节不变）
    val systemWithPlan = if (permissionMode == SessionPermissionMode.PLAN) {
        val separator = if (baseSystem.isBlank()) "" else "\n\n"
        baseSystem + separator + PLAN_MODE_SYSTEM_NOTE
    } else {
        baseSystem
    }
    // 恢复提示追加在系统提示末尾：不写入对话历史（仅本次请求存在，随后消失）
    val system = if (recoveryHint.isNullOrBlank()) {
        systemWithPlan
    } else {
        val separator = if (systemWithPlan.isBlank()) "" else "\n\n"
        systemWithPlan + separator + "<recovery_note>\n" + recoveryHint + "\n</recovery_note>"
    }
    val assembledMessages = buildList {
        if (system.isNotBlank()) {
            add(UIMessage.system(prompt = system).copy(isSynthetic = true))
        }
        addAll(windowMessages)
        // L2+L3：记忆数据追加到**对话尾部**（合成 USER 消息，不落库）。
        // 照压缩检查点同款做法（`partitionCheckpointMessages` 判 `isSynthetic && role == USER`）。
        // **为什么在尾部**：本块每次记忆写入都会变；若留在 system，则整条 system 失配 ⇒
        // 前缀从位置 0 起全断（真机实测命中率 98% → 0%，设计稿 §2）。放尾部则不影响前缀。
        //
        // **为什么尾部就能用相关性**（设计稿 §3.2）：尾部怎么变都不动它前面的前缀，
        // 于是选取可以依赖本轮查询、每轮重算。查询取窗口里最后一条真实用户消息。
        if (memoryPlan.dataText.isNotBlank()) {
            add(UIMessage.user(prompt = memoryPlan.dataText).copy(isSynthetic = true))
        }
        // 规则提醒（探索/落地守卫）：与记忆块同一个尾部位置、同一种"每轮算、不落库、不再命中即消失"
        // 的合成消息。**必须判空白**——空块会让每轮白付一段 token。
        ruleReminder?.takeIf { !assistant.pureRequest && it.isNotBlank() }?.let {
            add(UIMessage.user(prompt = it).copy(isSynthetic = true))
        }
    }
    timing?.mark("asm_tail")
    return AssembledRequest(assembledMessages.expandNotices(), memoryPlan)
}

/** Compatibility entry point; the shared assembly owns selection and accounting. */
internal fun buildInternalMessages(
    assistant: Assistant,
    settings: Settings,
    model: Model,
    messages: List<UIMessage>,
    memories: List<AssistantMemory>,
    tools: List<Tool>,
    conversationSystemPrompt: String?,
    compressionWindow: Conversation.CompressionWindow?,
    recoveryHint: String? = null,
    ruleReminder: String? = null,
    memoryDisabled: Boolean = false,
    frozenAnchorIds: Set<String>? = null,
): List<UIMessage> = buildInternalMessagesWithPlan(
    assistant = assistant,
    settings = settings,
    model = model,
    messages = messages,
    memories = memories,
    tools = tools,
    conversationSystemPrompt = conversationSystemPrompt,
    compressionWindow = compressionWindow,
    recoveryHint = recoveryHint,
    ruleReminder = ruleReminder,
    memoryDisabled = memoryDisabled,
    frozenAnchorIds = frozenAnchorIds,
).messages
