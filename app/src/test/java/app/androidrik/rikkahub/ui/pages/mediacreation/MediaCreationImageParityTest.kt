package app.androidrik.rikkahub.ui.pages.mediacreation

import app.androidrik.ai.ui.ImageGenSize
import app.androidrik.mediagen.model.MediaGenerationInput
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.capabilities
import app.androidrik.rikkahub.data.model.MediaCreationAsset
import app.androidrik.rikkahub.data.model.MediaCreationParams
import app.androidrik.rikkahub.data.model.buildMediaGenerationRequest
import app.androidrik.rikkahub.data.model.supportedBy
import org.junit.Assert.assertEquals
import org.junit.Test

/** Stage 0 §7.1: both provider families exposed by the legacy image page. */
class MediaCreationImageParityTest {
    private val providers = listOf(MediaGenerationProviderSetting.OpenAI(), MediaGenerationProviderSetting.Google())

    @Test
    fun legacySizesAndCountsAreAvailableWithoutTyping() {
        providers.forEach { provider ->
            val presets = provider.presets(MediaKind.IMAGE)
            assertEquals((1..4).toList(), presets.counts)
            // AUTO uses the existing Default chip; all explicit legacy sizes have their own chip.
            assertEquals(ImageGenSize.entries.filterNot { it == ImageGenSize.AUTO }.map { it.value }, presets.resolutions)
        }
    }

    @Test
    fun imageRequestsKeepCountSizeAndEveryReferenceInPickerOrder() {
        providers.forEach { provider ->
            val capabilities = requireNotNull(provider.capabilities(MediaKind.IMAGE))
            assertEquals(16, MAX_PICKED_IMAGES)
            val paths = (1..MAX_PICKED_IMAGES).map { "reference-$it.png" }
            val assets = paths.map { MediaCreationAsset(it) }.supportedBy(capabilities)
            val urls = assets.map { "/files/${it.path}" }
            val expected = paths.map { MediaGenerationInput.Image("/files/$it") }
            for (count in 1..4) {
                for (size in listOf(null, "1792x1024", "1024x1792", "2048x1024")) {
                    val request = buildMediaGenerationRequest(
                        "edit these images", MediaCreationParams(count = count, resolution = size), assets, urls, capabilities,
                    )
                    assertEquals(count, request.count)
                    assertEquals(size, request.resolution)
                    assertEquals(expected, request.inputs)
                }
            }
        }
    }
}
