# AGENTS.md

This file provides guidance to person when working with code in this repository.
---
#### Mandatory Constraint：Document Submission/Push Authorization Rule
**Priority**: Highest level, overrides all document operation logic and cannot be bypassed
**Applicable Scenarios**: All operations involving external submission, push, or release of documents

   ##### Core Execution Rules
1.  **Pre-authorization Requirement**: An authorization request must be proactively submitted to the user before executing any submission or push action. No submission/push operation shall be triggered before valid authorization is obtained.
2.  **Unauthorized Fallback Mechanism**: If valid user authorization is not obtained, the current document content must be saved as a draft. No external submission or push action shall be performed.
3.  **Secondary Confirmation for Partial Authorization**: If only partial content of the document is authorized by the user, the full document shall not be submitted directly. The final complete version with all changes integrated must be sent to the user for confirmation prior to submission. The submission operation may only be executed after the user explicitly approves the final version.

   #####Boundary Definitions
- Valid Authorization: A clear consent statement from the user (e.g. "agree", "confirm submission", "okay to push") shall be deemed as valid authorization obtained.
- Unauthorized Determination: No reply from the user, ambiguous expression, or only approval of partial content shall all be judged as failure to obtain full submission authorization.
---

## Project Overview

RikkaHub is a native Android LLM chat client that supports switching between different AI providers for conversations.
Built with Jetpack Compose, Kotlin, and follows Material Design 3 principles.

## Architecture Overview

### Module Structure

- **app**: Main application module with UI, ViewModels, and core logic. Since T1 (2026-12-26, #2475 包 5), app
  contains **no native TeX/TikZ compile chain** (no CMake/`externalNativeBuild`, `:texcompile` service, or
  `libtex_poc`/`libicu*`/`pdf2svg_bridge`); `tikz/` only keeps `TikzSvgCache` (read-only historical SVG replay)
  and `TikzDiagramDetector` with source-card fallback, while new diagrams/cards are rendered by the HTML/SVG
  card engine in `ui/components/cards/`
- **ai**: AI SDK abstraction layer for different providers (OpenAI, Google, Anthropic)
- **common**: Common utilities and extensions (including local tokenizer registry in `common/tokenizer/`)
- **ui**: Shared UI primitives (`app.androidrik.ui`), currently overlay window components (`OverlayWindow`, `DraggableOverlay`)
- **document**: Document parsing module for handling PDF, DOCX, PPTX, and EPUB files
- **material3**: Material color utility extensions used by the app UI
- **BetterText（独立 fork，非本仓模块）**：文本布局/渲染引擎 `me.rerere.bettertext.text` 与 Markdown 解析/渲染文档/流式块解析器 `me.rerere.bettertext.markdown`，用于聊天气泡与富文本。源码、测试和定制说明在 [Fantasycvh/bettertext](https://github.com/Fantasycvh/bettertext)；本仓只通过 `gradle/libs.versions.toml` 的 `com.github.Fantasycvh.bettertext` 坐标从 JitPack 消费（当前版本 `0.1.6-neomix.1`；JitPack 会去掉 tag 的前导 `v`），不再内嵌 `bettertext-text`/`bettertext-markdown` 模块。修改 BetterText 请先改 fork，推送并打新 tag，待 JitPack 构建成功后更新版本目录。本地临时验证可用 fork 的 `publishToMavenLocal`，但 `mavenLocal()` 不是其他开发者或 CI 的产物来源。
- **search**: Search functionality SDK for multiple providers (Exa, Tavily, Zhipu, Bing, Brave, SearXNG, and others)
- **speech**: Speech module for TTS and ASR implementations
- **web**: Embedded web server module that provides Ktor server startup function and hosts static frontend build files (
  built from web-ui/ React project)
- **workspace**: Sandboxed per-workspace file system and shell execution environment exposed to the AI as tools.
- **terminal**: Terminal emulator core taken from termux-app's `terminal-emulator` (package `com.termux.terminal`, kept
  binary compatible with the `terminal-view` aar). `TerminalSession` runs over a `TerminalTransport`: local PRoot
  terminals use `LocalPtyTransport`, SSH and cloud sandbox workspaces use the app's `RemoteTerminalTransport`. Origin and local changes are
  listed in terminal/README.md.
- **plugin-api**: Plugin contract (`RikkaPlugin`, capability manifest) that third-party plugin packages compile against.
- **plugin-manager**: Plugin discovery, load/unload lifecycle, state and resource resolution.
- **mediagen**: Unified media-generation execution layer (image/video providers, model catalog, per-request task bookkeeping).
- **oauth**: OAuth loopback callback server, foreground callback service and shared HTTP client used by provider authentication.
- **app:baselineprofile**: Baseline Profile / Macrobenchmark generation module (nested under `app`, not a top-level feature module).

### Key Technologies

- **Jetpack Compose**: Modern UI toolkit
- **Koin**: Dependency injection
- **Room**: Database ORM
- **DataStore**: Preferences storage
- **OkHttp**: HTTP client with SSE support
- **Navigation 3**: App navigation
- **Kotlinx Serialization**: JSON handling

### Core Packages (app module)

- `data/`: Data layer with repositories, database entities, and API clients
- `ui/pages/`: Screen implementations and ViewModels
- `ui/components/`: Reusable UI components
- `di/`: Dependency injection modules
- `utils/`: Utility functions and extensions

### Concepts

- **Assistant**: An assistant configuration with system prompts, model parameters, and conversation isolation. Each assistant maintains its own settings including temperature, context size, custom headers, tools, memory options, regex transformations, and prompt injections (mode/lorebook). Assistants provide isolated chat environments with specific behaviors and capabilities. (`app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt`)

- **Conversation**: A persistent conversation thread between the user and an assistant. Each conversation maintains a
  list of MessageNodes in a tree structure to support message branching, along with metadata like title, creation time,
  update time, pin status, chat suggestions, optional conversation-level system prompt, and prompt injection bindings. (
  `app/src/main/java/app/androidrik/rikkahub/data/model/Conversation.kt`)

- **UIMessage**: A platform-agnostic message abstraction that encapsulates chat messages with different types of content parts (text, images, documents, reasoning, tool calls/results, etc.). Each message has a role (USER, ASSISTANT, SYSTEM, TOOL), creation timestamp, model ID, token usage information, and optional annotations. UIMessages support streaming updates through chunk merging. (`ai/src/main/java/app/androidrik/ai/ui/Message.kt`)

- **MessageNode**: A container holding one or more UIMessages to implement message branching functionality. Each node maintains a list of alternative messages and tracks which message is currently selected (selectIndex). This enables users to regenerate responses and switch between different conversation branches, creating a tree-like conversation structure. (`app/src/main/java/app/androidrik/rikkahub/data/model/Conversation.kt`)

- **Message Transformer**: A pipeline mechanism for transforming messages before sending to AI providers (InputMessageTransformer) or after receiving responses (OutputMessageTransformer). Transformers can modify message content, add metadata, apply templates, handle special tags, convert formats, and perform OCR. Common transformers include:
  - TemplateTransformer: Apply Pebble templates to user messages with variables like time/date
  - ThinkTagTransformer: Extract `<think>` tags and convert to reasoning parts
  - RegexOutputTransformer: Apply regex replacements to assistant responses
  - DocumentAsPromptTransformer: Convert document attachments to text prompts
  - Base64ImageToLocalFileTransformer: Convert base64 images to local file references
  - OcrTransformer: Perform OCR on images to extract text

  Output transformers support `visualTransform()` for UI display during streaming and `onGenerationFinish()` for final processing after generation completes.
  (`app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/Transformer.kt`)

## Build, Test & Coding Style

- Environment and signing prerequisites: `docs/guides/build.md`. Gradle `preBuild` on `:web` runs `:web:buildWebUi` (`pnpm run build`); pass `-x :web:buildWebUi` to skip web packaging during pure Kotlin verification.
- Full JVM unit tests across all Gradle modules: `./gradlew testDebugUnitTest -x :web:buildWebUi --console=plain` (do not run only `:app:testDebugUnitTest` and call it full coverage).
- Debug build: `./gradlew :app:assembleDebug` (or `bash scripts/build.sh debug` in Git Bash); device tests: `./gradlew connectedDebugAndroidTest`.
- Style follows `.editorconfig`: Kotlin/Gradle 4-space indent and max line length 120; XML/JSON 2-space indent. Unit tests are `*Test.kt` (JUnit); instrumented tests live under `src/androidTest/`.

## Development Guidelines

### TextField Host Rules (IME input traps — anti-regression rules after four historical incidents)

> This repository has fallen into the same family of traps four times (`4d2938da6` item key derived
> from content hash / `d50d7aeaf` AlertDialog form jitter / `9bc2d58f4` LazyColumn item viewport
> clipping / repeated rework of the compress dialog). A TextField host must be a **stable node that
> persists inside the scroll container**. Rules:
>
> 1. A Lazy item's `key` must be a **stable id** (a persisted field). `content.hashCode()` is
>    forbidden — the key changes every time the content changes, so the row is destroyed and
>    recreated: focus is lost (IME dismisses) plus `animateItem` jitter.
> 2. **Long forms / multi-field editing must never be inlined inside a Lazy item.** When the
>    keyboard appears it shrinks the viewport, the focused field is clipped out of the list →
>    the item is destroyed and recreated → input state is lost and the IME dismisses then reopens
>    (character-by-character rollback, cursor drift). Always use a ModalBottomSheet (children stay
>    alive via `Column + verticalScroll`) or a full page instead. Note: this repository's
>    `CardGroup` is a **Column implementation** (`item(headlineContent = …)` is its own DSL, not
>    LazyListScope), so it is naturally immune to this trap — prefer CardGroup for forms.
> 3. Multi-field forms inside an AlertDialog: the dialog window does not coordinate with IME
>    insets, so content taller than the visible area gets covered, and "scroll to cursor" makes the
>    whole dialog jitter. The content must use `verticalScroll + imePadding`; once there are enough
>    fields to require scrolling, upgrade to a sheet or a full page.
> 4. **Unidirectional state flow** (borrowed from BiliPai `0125561e6`; ledger `docs/references/other-projects/bilipai.md`, 2026-11-08
>    incremental candidate 2; complementary to the host-topology rules 1–3 above — this one governs
>    state flow, not the host): `TextFieldState` / the editor's internal state is the **single
>    source of truth for edit state**; VM / data-layer fields are merely its projection — sync
>    outward one-way via `snapshotFlow { text }`. Programmatic backfill must **compare first, then
>    call `setTextAndPlaceCursorAtEnd` (or an equivalent API)**; never write back into an active IME
>    session. This repository's historical bugs "input text drops characters" and "whole-object
>    write loses updates" belong to the same family.
>
>    **2026-11-12 fifth ruling (the real cause of the assistant settings page input jitter)**: if a
>    settings-style text field binds `value =` directly to an **asynchronous persisted-state
>    projection** (the decoded result of `SettingsStore.settingsFlow` / a Room Flow / a VM
>    StateFlow) and also `copy`-writes back on every character in `onValueChange`, the old value is
>    fed back into the active editor after the write lands — Compose then resets its internal edit
>    state (composition interrupted / cursor jumps back), which is especially visible with the
>    Chinese IME. On-device A/B (PJX110, injecting `a..j` at 120 ms per character): the
>    write-through-feedback assistant name field produced `bcdefghija` (a 25-character whole-string
>    injection left only `aabbxec`), while the prompt field using `rememberTextFieldState` and the
>    new-item sheet using a local `EditState` on the same device were both intact. The canonical
>    approach = **local authority + one-way debounced write-out + write-back on leaving the page**,
>    uniformly via `rememberPersistedTextFieldState(value, onCommit, resetKey = entity id)` in
>    `ui/hooks/PersistedTextFieldState.kt`; `onCommit` must run in a cancellation-safe scope (a
>    page-level `AppScope`), and the data layer must use a field-level
>    `settingsStore.update { }` transform — the out-of-lock snapshot write of "read
>    `settings.value` → modify the whole object → write back" is forbidden. The VM-side commit
>    channel must also use an `AppScope` with the same lifetime as the process
>    (`AssistantDetailVM` / `SettingVM` / `BackupVM` / `KnowledgeBaseDetailVM` all have it
>    injected); otherwise the write-back on leaving the page is cancelled by
>    `viewModelScope.onCleared` and the last few characters are silently lost. Outstanding list and
>    migration record: the 48 high-risk sites found by the 2026-11 audit (temporary working paper `.tmp/`, not in repo) were all migrated in two batches on 2026-11-12/13; see
>    `docs/design/verification/ime-stateflow-migration-2026-11-13.md` for what remains.
>
> Regression audit: `python scripts/audit_ime_trap.py` (any A/A' hit fails the run; B/C/D/E only
> warn — E is the write-through-feedback heuristic, D is `imePadding` having to come before
> `verticalScroll` / on the viewport side). A' legacy exemptions live in
> `scripts/ime_trap_exceptions.json`; **new violations must not be exempted**. Self-test:
> `python -B scripts/test_audit_ime_trap.py`.

### ListItem supportingContent Slot (silent loss of conditional content)

> `CardGroup`'s `item(supportingContent = …)` ultimately feeds the M3 `ListItem`, and that slot
> **renders only the first direct child**: writing a `when` / `if` conditional row as a sibling
> after a `FlowRow` / `SegmentedPill` causes the conditional row to be silently dropped (the title
> and first child render fine, state updates fine, but the conditional content never appears —
> the avatar frame / chain-of-thought "edit parameters" entry point in `d3212c913` was exactly this
> trap, and it took a long on-device investigation).
>
> Rule: whenever the supporting content has multiple blocks, always wrap it in a `Column { … }`;
> never hang a conditional row directly on the slot at the same level as the main control.

### Refactor & Architecture Maintenance（weekly audit + refactor discipline）

> Three tenses: **architecture description is always-on**; **audit is weekly and read-only**;
> **implementation is one-off and bound by discipline**. Humans decide at exactly two gates —
> *change or not* and *this way or not*. Nothing below overrides that order.
> Source: PurrCat `af1cf4e` (four refactor rules) merged with this repo's long-file ledger practice
> (`docs/design/completed/design-longfile-split-refactoring.md`).

**Always-on — the architecture must stay readable**

- Adding or moving a module = same-batch edit to "Module Structure" above plus the matching `docs/design/`
  note. A change that leaves the architecture description stale is an unfinished change.
- Architecture-level cleanup is **plan-first**: scope → order → contract red lines → acceptance, written as a
  planning note, then a human confirmation. Do not start with code.
- When a doc's *conclusion* no longer matches the code, **rewrite that section**; a confidently stale doc is
  worse than no doc. Marking it "historical" is only acceptable when the record itself has value (postmortems,
  evaluation snapshots) — and then say so in the same paragraph.

**Weekly — three read-only products, zero code changes**

1. **AI self-review**: scan the week's diffs and hot files, output `problem + candidate change + risk`.
   Findings only. No edits, no refactor during the audit.
2. **Long-file audit**: `python scripts/audit_longfile.py` (threshold 800; excludes vendored, generated,
   build output and tests — test cohesion is a feature). Every hit needs a verdict: `split` or `keep`.
   **`keep` requires a written reason** in `scripts/longfile_decisions.json`; undecided files stay "pending"
   and re-appear every week until someone decides. `--fail-on-new` turns that into a CI ratchet; baseline
   ratchet: `python scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json`
   (only newly pending files fail; the legacy form without `--baseline` still requires zero pending).
3. **Docs-vs-reality audit**: `python scripts/audit_docs_status.py` (covers tracked/unignored Markdown
   including module READMEs and `web-ui/`, deduplicated past symlinks) — `L` dead or unclosed relative links,
   `P` dead path references (needs human reading: foreign repo? planned file? really moved?), `N` line-number
   overflow after a split (both `Foo.kt:123` code spans and local `...#L123` link anchors). `L` and `N` must end
   at zero; `P` must be triaged, not ignored.
   - **"Missing" ≠ "never existed"**: before writing that a referenced path was never shipped, run
     `git log --all --oneline -- <path>`. This repo has removed whole tracked directories —
     `docs/changelog/` in `c588a888d5` (2026-12-05), `docs/references/turbo-*` in `cbc6ef75a2` (2026-10-11).
     Record it as *removed at `<sha>`, content in git history* and give the recovery command
     (`git show <sha>^:<path>`); a false "never published" claim loses the only copy a reader could reach.

The three products merge into one candidate pool. **Nothing is implemented before the human gate.**

**On approval — implementation discipline (the four rules)**

1. **Pure refactor = one sub-package at a time.** First add characterization tests that pin current behaviour
   (docstring cites the SPEC id or ledger entry), then lift pure logic out; keep the old entry point as a thin
   delegate. Entry points stay stable — callers do not move in the same commit.
2. **Refactor may not change ordering contracts**: stage calls, context assembly, tool batch order, compression
   rebuild order, DAG cascade order, HTTP route contracts. **Order assertions beat snapshots.**
3. **Move and split only.** No opportunistic edits to prompt text, message order, field names or log wording.
   A behaviour fix is its own functional/fix commit.
4. **One commit per sub-package**; a new module must be traceable to a SPEC entry or a ledger item. After
   splitting: unit tests + `python scripts/audit_ime_trap.py` (+ device check for UI batches).

**Where things land**: reports → `docs/design/verification/<topic>-YYYY-MM-DD.md`; verdicts →
`scripts/longfile_decisions.json` (split/keep) and `scripts/docs_status_ignore.json` (by-design absent refs only,
never "not fixed yet"). Cadence is **once a week** — the contract is "weekly", not "when convenient".

### UI Development

- Follow Material Design 3 principles
- Use existing UI components from `ui/components/`
- Reference `SettingProviderPage.kt` for page layout patterns
- Use `FormItem` for consistent form layouts
- Implement proper state management with ViewModels
- Use `Lucide.XXX` for icons, and import `import com.composables.icons.lucide.XXX` for each icon
- Use `LocalToaster.current` for toast messages

### Internationalization

- String resources are usually located in `app/src/main/res/values*/strings.xml`; feature modules such as `search`
  may also maintain their own `values*/strings.xml`
- Use `stringResource(R.string.key_name)` in Compose
- Page-specific strings should use page prefix (e.g., `setting_page_`)
- If the user does not explicitly request localization, prioritize implementing functionality without considering
  localization. (e.g `Text("Hello world")`)
- If the user explicitly requests localization, all languages should be supported.
- English(en) is the default language. Chinese(zh) and Traditional Chinese(zh-rTW) are supported.
- When localization is needed, add keys to `values/strings.xml` (English) and translate them manually in `values-zh/strings.xml` and `values-zh-rTW/strings.xml`.
- When diagnosing or optimizing Compose UI performance, use the `jetpack-compose-performance` skill (aligned with upstream).
- When publishing a release, use the `publish-release` skill (adapted to this repo's CI-driven release flow; no Play track).
