package app.androidrik.rikkahub.ui.theme

import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.UUID

enum class SkinApplyMode { PRESET, LANGUAGE_ONLY, KEEP_OVERRIDES }

/** Compute once for the preview, trial and direct write. Chat linking remains independent. */
fun DisplaySetting.skinTarget(
    preset: AppSkinPreset?,
    mode: SkinApplyMode = SkinApplyMode.PRESET,
    presets: List<AppSkinPreset> = AppSkinRegistry.shared.skins.value,
): SkinSelection {
    val current = SkinSelection.from(this)
    val base = presets.firstOrNull { it.id == appSkinId }?.skin ?: AppSkin()
    return when (mode) {
        SkinApplyMode.LANGUAGE_ONLY -> {
            val language = requireNotNull(preset).skin.designLanguage
            if (language == (appSkinOverrides.designLanguage ?: base.designLanguage)) return current
            current.copy(overrides = appSkinOverrides.copy(designLanguage = language.takeUnless { it == base.designLanguage }))
        }
        SkinApplyMode.KEEP_OVERRIDES -> current.copy(id = preset?.id)
        SkinApplyMode.PRESET -> {
            if (preset?.id == appSkinId) return current
            val kept = appSkinOverrides.keepPersonalization()
            val overrides = if (kept.motion == AppSkinMotion.TOKENS && kept.motionTokens == null) {
                kept.copy(motionTokens = base.motionTokens)
            } else kept
            SkinSelection(preset?.id, overrides)
        }
    }
}

data class SkinSelection(val id: String?, val overrides: AppSkinOverrides) {
    fun applyTo(display: DisplaySetting) = display.copy(appSkinId = id, appSkinOverrides = overrides)

    fun withEdits(
        before: AppSkin,
        after: AppSkin,
        skins: List<AppSkinPreset> = AppSkinRegistry.shared.skins.value,
    ): SkinSelection {
        val baseComponents = skins.firstOrNull { it.id == id }?.skin?.components ?: AppSkinComponentOverrides()
        return copy(overrides = overrides.withEdits(before, after, baseComponents))
    }

    companion object { fun from(display: DisplaySetting) = SkinSelection(display.appSkinId, display.appSkinOverrides) }
}
data class SkinTrial(val token: String, val before: SkinSelection, val target: SkinSelection, val skin: AppSkin, val name: String,
    val startedNanos: Long = System.nanoTime())
data class SkinUndo(val before: SkinSelection, val after: SkinSelection, val afterSkin: AppSkin)

private fun resolveTrialSelection(selection: SkinSelection): AppSkin {
    check(selection.id == null || AppSkinRegistry.shared.skins.value.any { it.id == selection.id }) { "皮肤方案已卸载或停用" }
    return resolveAppSkin(selection.applyTo(DisplaySetting())).skin
}

/** Process-local preview and one-step undo. Only the skin fields participate in compare-and-set writes. */
class SkinTrialController {
    private val trialState = MutableStateFlow<SkinTrial?>(null)
    val trial = trialState.asStateFlow()
    private val undoState = MutableStateFlow<SkinUndo?>(null)
    val undo = undoState.asStateFlow()
    private val working = MutableStateFlow(false)
    val busy = working.asStateFlow()
    private val mutex = Mutex()
    private var cancelAfterWrite: String? = null
    private val hosts = mutableSetOf<String>()
    @Synchronized fun attachHost(): AutoCloseable {
        val id = UUID.randomUUID().toString()
        hosts.add(id)
        return AutoCloseable { synchronized(this) {
            if (hosts.remove(id) && hosts.isEmpty()) cancel()
        } }
    }
    @Synchronized fun start(display: DisplaySetting, target: SkinSelection, skin: AppSkin, name: String) {
        if (working.value) return
        trialState.value = SkinTrial(UUID.randomUUID().toString(), SkinSelection.from(display), target, skin.normalized(), name)
    }
    @Synchronized fun cancel(token: String? = trialState.value?.token) {
        if (token != null && trialState.value?.token == token) {
            if (working.value) cancelAfterWrite = token else trialState.value = null
        }
    }
    @Synchronized private fun finishWrite() {
        working.value = false
        if (cancelAfterWrite != null && trialState.value?.token == cancelAfterWrite) trialState.value = null
        cancelAfterWrite = null
    }
    suspend fun apply(update: suspend ((DisplaySetting) -> DisplaySetting) -> Unit,
        resolve: (SkinSelection) -> AppSkin = ::resolveTrialSelection,
        token: String? = trialState.value?.token) = mutex.withLock { withContext(NonCancellable) {
        val session = synchronized(this) { working.value = true; trialState.value }
        try {
            check(session?.token == token) { "试穿已被替换，请确认当前方案" }
            if (session != null) commit(session.before, session.target, session.skin, update, resolve)
        } finally { finishWrite() }
    } }

    suspend fun applyDirect(
        display: DisplaySetting,
        target: SkinSelection,
        preview: AppSkin,
        update: suspend ((DisplaySetting) -> DisplaySetting) -> Unit,
        resolve: (SkinSelection) -> AppSkin = ::resolveTrialSelection,
    ) = mutex.withLock { withContext(NonCancellable) {
        synchronized(this) { working.value = true }
        try {
            commit(SkinSelection.from(display), target, preview, update, resolve)
        } finally { finishWrite() }
    } }

    private suspend fun commit(
        before: SkinSelection,
        target: SkinSelection,
        preview: AppSkin,
        update: suspend ((DisplaySetting) -> DisplaySetting) -> Unit,
        resolve: (SkinSelection) -> AppSkin,
    ) {
        if (before != target) {
            update { current ->
                check(SkinSelection.from(current) == before) { "皮肤设置已变化，请重新选择" }
                check(resolve(target) == preview) { "皮肤方案已更新或卸载，请重新选择" }
                target.applyTo(current)
            }
            undoState.value = SkinUndo(before, target, preview)
        }
        trialState.value = null
    }

    suspend fun undo(update: suspend ((DisplaySetting) -> DisplaySetting) -> Unit,
        resolve: (SkinSelection) -> AppSkin = ::resolveTrialSelection,
        expected: SkinUndo? = undoState.value) = mutex.withLock { withContext(NonCancellable) {
        synchronized(this) { working.value = true }
        try {
            check(undoState.value == expected) { "撤销记录已变化，请重试" }
            undoState.value?.let { action -> update { current ->
                check(SkinSelection.from(current) == action.after) { "皮肤设置已变化，不能覆盖后续编辑" }
                check(resolve(action.after) == action.afterSkin) { "方案内容已更新，请使用版本历史" }
                action.before.applyTo(current)
            }; undoState.value = null }
        } finally { finishWrite() }
    } }
    fun dismissUndo() { if (!working.value) undoState.value = null }
    companion object { val shared = SkinTrialController() }
}
