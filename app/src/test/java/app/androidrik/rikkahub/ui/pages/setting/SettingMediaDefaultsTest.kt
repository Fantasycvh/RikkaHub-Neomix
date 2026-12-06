package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.media.defaultImageModel
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.w3c.dom.Element

class SettingMediaDefaultsTest {
    private val image = MediaGenerationModel("image", MediaKind.IMAGE)
    private val video = MediaGenerationModel("video", MediaKind.VIDEO)
    private val legacy = Model(modelId = "legacy", type = ModelType.IMAGE)
    private val hidden = Model(modelId = "hidden", type = ModelType.IMAGE, enabled = false)
    private val settings = Settings(
        mediaGenerationProviders = listOf(MediaGenerationProviderSetting.OpenAI(models = listOf(video, image))),
        providers = listOf(ProviderSetting.OpenAI(models = listOf(legacy, hidden))),
    )

    @Test
    fun `choices include visible native and legacy images and match the chat default`() {
        assertEquals(listOf(image.id, legacy.id), settings.chatImageModelChoices().map { it.model.id })
        assertEquals(image.id, settings.defaultImageModel()?.model?.id)
        val selected = settings.selectChatImageModel(legacy.id)
        assertEquals(settings.copy(imageGenerationModelId = legacy.id), selected)
        assertEquals(legacy.id, selected.defaultImageModel()?.model?.id)
    }

    @Test
    fun `video hidden and deleted options cannot overwrite the latest settings`() {
        assertSame(settings, settings.selectChatImageModel(video.id))
        assertSame(settings, settings.selectChatImageModel(hidden.id))
        val empty = settings.copy(providers = emptyList(), mediaGenerationProviders = emptyList())
        assertEquals(emptyList<Any>(), empty.chatImageModelChoices())
        assertNull(empty.defaultImageModel())
        assertSame(empty, empty.selectChatImageModel(image.id))
    }

    @Test
    fun `existing launcher shortcut id opens media creation`() {
        val main = listOf(File("src/main"), File("app/src/main")).first { File(it, "AndroidManifest.xml").isFile }
        val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        val shortcuts = parser.parse(File(main, "res/xml/shortcuts.xml")).getElementsByTagName("shortcut")
        val entry = (0 until shortcuts.length).map { shortcuts.item(it) as Element }.single { it.android("shortcutId") == "image_gen" }
        val intent = entry.getElementsByTagName("intent").item(0) as Element
        assertEquals("app.androidrik.rikkahub.action.MEDIA_CREATION", intent.android("action"))
        assertEquals("@string/shortcut_target_package", intent.android("targetPackage"))
        assertEquals("app.androidrik.rikkahub.RouteActivity", intent.android("targetClass"))
    }

    private fun Element.android(name: String) = getAttributeNS("http://schemas.android.com/apk/res/android", name)
}
