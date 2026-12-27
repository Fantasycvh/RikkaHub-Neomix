package app.androidrik.rikkahub.ui.pages.setting.components

import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.files.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.message.ChatBubbleSurface
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BubbleLayersEditor(title: String, initial: ChatBubble, onSave: (ChatBubble) -> Unit, onDismiss: () -> Unit, staticGlass: Boolean = false) {
    var draft by remember { mutableStateOf(initial.copy(stack = initial.effectiveStack())) }
    var newKind by remember { mutableStateOf(BubbleLayerKind.TEXTURE) }
    var selectingLayer by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    val context = LocalContext.current
    val store = remember(context) { BubbleTextureStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    fun alterStack(transform: (BubbleStack) -> BubbleStack) {
        draft = draft.copy(stack = transform(requireNotNull(draft.stack)))
    }
    fun change(id: String, transform: (BubbleLayer) -> BubbleLayer) {
        alterStack { stack ->
            stack.copy(layers = stack.layers.map { if (it.id == id) transform(it) else it })
        }
    }
    fun move(id: String, delta: Int) {
        alterStack { current ->
            val index = current.layers.indexOfFirst { it.id == id }
            if (index < 0 || index + delta !in current.layers.indices) current else {
                val list = current.layers.toMutableList()
                java.util.Collections.swap(list, index, index + delta)
                current.copy(layers = list)
            }
        }
    }
    fun runOperation(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { toaster.show(context.getString(R.string.setting_bubble_op_failed, failure.message.orEmpty())) }
            finally { busy = false }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = selectingLayer
        selectingLayer = null
        if (uri != null && id != null) runOperation {
            val asset = withContext(Dispatchers.IO) { store.importImage(uri) }
            change(id) { it.copy(texture = it.texture.copy(assetId = asset)) }
        }
    }
    val materialPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runOperation {
            val imported = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { store.importMaterial(readLimited(it, AppearanceArchive.MAX_TOTAL + 1024 * 1024)) }
                    ?: error("material package: cannot read")
            }
            draft = imported.copy(stack = imported.effectiveStack())
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val data = pendingExport
        pendingExport = null
        if (uri != null && data != null) runOperation {
            withContext(Dispatchers.IO) {
                context.contentResolver.openTruncatingOutputStream(uri)?.use { it.write(data) } ?: error("material package: cannot write")
            }
            toaster.show(context.getString(R.string.setting_bubble_pkg_saved))
        }
    }
    val stack = requireNotNull(draft.stack)
    val valid = stack.layers.all { layer -> !layer.enabled || when (layer.kind) {
        BubbleLayerKind.SOLID -> isAppearanceHex(layer.colorHex)
        BubbleLayerKind.GRADIENT -> layer.gradient.colors.all { isAppearanceHex(it, false) }
        BubbleLayerKind.PATTERN -> isAppearanceHex(layer.pattern.colorHex)
        BubbleLayerKind.NOISE -> true
        BubbleLayerKind.TEXTURE -> layer.texture.assetId != null
        BubbleLayerKind.SHADER -> layer.shader.colors.size == 3 && layer.shader.colors.all { isAppearanceHex(it, false) }
    } }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            ChatBubbleSurface(draft.normalized(), MaterialTheme.colorScheme.primaryContainer) {
                Text(stringResource(R.string.setting_bubble_preview_text), Modifier.padding(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy, onClick = { materialPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(stringResource(R.string.setting_bubble_import_pkg)) }
                TextButton(enabled = !busy && valid, onClick = {
                    runOperation {
                        val bytes = withContext(Dispatchers.IO) { store.exportMaterial(draft) }
                        pendingExport = bytes
                        exportPicker.launch("bubble-material.neomix.zip")
                    }
                }) { Text(stringResource(R.string.setting_bubble_export_pkg)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.setting_bubble_show_bg))
                Switch(checked = draft.visible, onCheckedChange = { draft = draft.copy(visible = it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.setting_bubble_glass_bg))
                Switch(checked = stack.glass, onCheckedChange = { value -> alterStack { it.copy(glass = value) } })
            }
            if (stack.glass) Text(stringResource(if (staticGlass) R.string.setting_bubble_glass_static_hint else R.string.setting_bubble_glass_live_hint))
            Text(stringResource(R.string.setting_bubble_layers_header, stack.layers.size, BubbleStack.MAX_LAYERS))
            stack.layers.forEachIndexed { index, layer -> key(layer.id) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${index + 1}. ${layer.kind.layerLabel()}", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Switch(checked = layer.enabled, onCheckedChange = { enabled -> change(layer.id) { it.copy(enabled = enabled) } })
                            TextButton(enabled = index > 0, onClick = { move(layer.id, -1) }) { Text(stringResource(R.string.group_sheet_move_up)) }
                            TextButton(enabled = index < stack.layers.lastIndex, onClick = { move(layer.id, 1) }) { Text(stringResource(R.string.setting_bubble_move_down)) }
                            TextButton(onClick = { alterStack { current -> current.copy(layers = current.layers.filterNot { it.id == layer.id }) } }) { Text(stringResource(R.string.delete)) }
                        }
                        Select(options = BubbleBlend.entries, selectedOption = layer.blend,
                            onOptionSelected = { blend -> change(layer.id) { it.copy(blend = blend) } },
                            optionToString = {
                                stringResource(
                                    when (it) {
                                        BubbleBlend.NORMAL -> R.string.setting_bubble_blend_normal
                                        BubbleBlend.MULTIPLY -> R.string.setting_bubble_blend_multiply
                                        BubbleBlend.SCREEN -> R.string.setting_bubble_blend_screen
                                        BubbleBlend.OVERLAY -> R.string.setting_bubble_blend_overlay
                                    }
                                )
                            })
                        Text(stringResource(R.string.setting_bubble_layer_opacity, (layer.opacity * 100).toInt()))
                        Slider(layer.opacity, onValueChange = { value -> change(layer.id) { it.copy(opacity = value) } })
                        BubbleLayerControls(layer, busy, store, selectTexture = {
                            selectingLayer = layer.id; imagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                        }, update = { transform -> change(layer.id, transform) })
                    }
                }
            } }
            Select(options = BubbleLayerKind.entries, selectedOption = newKind,
                onOptionSelected = { newKind = it }, optionToString = { it.layerLabel() })
            TextButton(enabled = stack.layers.size < BubbleStack.MAX_LAYERS, onClick = {
                alterStack { current -> if (current.layers.size >= BubbleStack.MAX_LAYERS) current else
                    current.copy(layers = current.layers + BubbleLayer(kind = newKind,
                        opacity = if (newKind == BubbleLayerKind.TEXTURE) 0.35f else 1f)) }
            }) { Text(stringResource(R.string.setting_bubble_add_layer)) }
            Text(stringResource(R.string.setting_bubble_overall_opacity, (draft.opacity * 100).toInt()))
            Slider(draft.opacity, onValueChange = { draft = draft.copy(opacity = it) })
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                Button(enabled = valid && !busy, onClick = { onSave(draft.normalized()) }) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
}

@Composable
private fun BubbleLayerControls(layer: BubbleLayer, busy: Boolean, store: BubbleTextureStore,
    selectTexture: () -> Unit, update: ((BubbleLayer) -> BubbleLayer) -> Unit) {
    when (layer.kind) {
        BubbleLayerKind.SOLID -> AppearanceColorField(stringResource(R.string.setting_bubble_solid_color), layer.colorHex) { value -> update { it.copy(colorHex = value) } }
        BubbleLayerKind.GRADIENT -> GradientEditor(layer.gradient) { value -> update { it.copy(gradient = value) } }
        BubbleLayerKind.PATTERN -> {
            Select(options = BubblePatternKind.entries, selectedOption = layer.pattern.kind,
                onOptionSelected = { value -> update { it.copy(pattern = it.pattern.copy(kind = value)) } },
                optionToString = {
                    stringResource(
                        when (it) {
                            BubblePatternKind.DOTS -> R.string.setting_bubble_pattern_dots
                            BubblePatternKind.GRID -> R.string.setting_bubble_pattern_grid
                            BubblePatternKind.STRIPES -> R.string.setting_bubble_pattern_stripes
                        }
                    )
                })
            AppearanceColorField(stringResource(R.string.setting_bubble_pattern_color), layer.pattern.colorHex) { value -> update { it.copy(pattern = it.pattern.copy(colorHex = value)) } }
            Text(stringResource(R.string.setting_bubble_pattern_spacing, layer.pattern.spacingDp.toInt()))
            Slider(layer.pattern.spacingDp, valueRange = 4f..64f, onValueChange = { value -> update { it.copy(pattern = it.pattern.copy(spacingDp = value)) } })
            Text(stringResource(R.string.setting_bubble_pattern_opacity, (layer.pattern.opacity * 100).toInt()))
            Slider(layer.pattern.opacity, onValueChange = { value -> update { it.copy(pattern = it.pattern.copy(opacity = value)) } })
        }
        BubbleLayerKind.NOISE -> {
            Text(stringResource(R.string.setting_bubble_noise_strength, (layer.noise.strength * 100).toInt()))
            Slider(layer.noise.strength, onValueChange = { value -> update { it.copy(noise = it.noise.copy(strength = value)) } })
        }
        BubbleLayerKind.SHADER -> BubbleShaderControls(layer.shader) { value -> update { it.copy(shader = value) } }
        BubbleLayerKind.TEXTURE -> {
            val exists = layer.texture.assetId?.let { store.file(it)?.isFile } == true
            Text(stringResource(if (exists) R.string.setting_bubble_texture_selected else R.string.setting_bubble_texture_pick_hint))
            TextButton(enabled = !busy, onClick = selectTexture) { Text(stringResource(if (exists) R.string.setting_bubble_texture_replace else R.string.setting_bubble_texture_import)) }
            Select(options = BubbleTextureMode.entries, selectedOption = layer.texture.mode,
                onOptionSelected = { value -> update { it.copy(texture = it.texture.copy(mode = value)) } },
                optionToString = {
                    stringResource(
                        when (it) {
                            BubbleTextureMode.TILE -> R.string.setting_bubble_texture_tile
                            BubbleTextureMode.MIRROR -> R.string.setting_bubble_texture_mirror
                            BubbleTextureMode.COVER -> R.string.setting_bubble_texture_cover
                        }
                    )
                })
            if (layer.texture.mode != BubbleTextureMode.COVER) {
                Text(stringResource(R.string.setting_bubble_texture_width, layer.texture.sizeDp.toInt()))
                Slider(layer.texture.sizeDp, valueRange = 8f..512f, onValueChange = { value -> update { it.copy(texture = it.texture.copy(sizeDp = value)) } })
            }
            Text(stringResource(R.string.setting_bubble_texture_offset_x, layer.texture.offsetXDp.toInt()))
            Slider(layer.texture.offsetXDp, valueRange = -2048f..2048f, onValueChange = { value -> update { it.copy(texture = it.texture.copy(offsetXDp = value)) } })
            Text(stringResource(R.string.setting_bubble_texture_offset_y, layer.texture.offsetYDp.toInt()))
            Slider(layer.texture.offsetYDp, valueRange = -2048f..2048f, onValueChange = { value -> update { it.copy(texture = it.texture.copy(offsetYDp = value)) } })
        }
    }
}

@Composable
private fun BubbleLayerKind.layerLabel(): String = stringResource(
    when (this) {
        BubbleLayerKind.SOLID -> R.string.setting_bubble_material_solid
        BubbleLayerKind.GRADIENT -> R.string.setting_bubble_material_gradient
        BubbleLayerKind.PATTERN -> R.string.setting_bubble_material_pattern
        BubbleLayerKind.NOISE -> R.string.setting_bubble_material_noise
        BubbleLayerKind.TEXTURE -> R.string.setting_bubble_kind_texture
        BubbleLayerKind.SHADER -> R.string.setting_bubble_kind_shader
    }
)
