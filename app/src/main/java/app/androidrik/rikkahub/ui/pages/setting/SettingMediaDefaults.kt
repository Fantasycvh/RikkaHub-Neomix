package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.media.defaultImageModel
import app.androidrik.rikkahub.data.media.mediaModelCatalog
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.pages.mediacreation.MediaModelPicker
import kotlin.uuid.Uuid

internal fun Settings.chatImageModelChoices() = mediaModelCatalog().filter { it.visible && it.model.kind == MediaKind.IMAGE }

internal fun Settings.selectChatImageModel(id: Uuid): Settings =
    if (chatImageModelChoices().any { it.model.id == id }) copy(imageGenerationModelId = id) else this

@Composable
internal fun DefaultChatImageModelSetting(settings: Settings, onUpdate: ((Settings) -> Settings) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val selected = remember(settings) { settings.defaultImageModel() }
    CardGroup(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_media_default_chat_image_model)) },
            supportingContent = { Text(selected?.name ?: stringResource(R.string.media_creation_page_no_models)) },
            onClick = { choosing = true },
        )
    }
    if (choosing) {
        MediaModelPicker(
            models = remember(settings) { settings.chatImageModelChoices() },
            selectedModelId = selected?.model?.id,
            onSelect = { option ->
                choosing = false
                onUpdate { current -> current.selectChatImageModel(option.model.id) }
            },
            // The provider list is already directly beneath this setting.
            onManage = { choosing = false },
            onDismiss = { choosing = false },
        )
    }
}
