package app.androidrik.rikkahub.ui.pages.mediacreation

import app.androidrik.mediagen.model.MediaGenerationStatus
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationManager
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.modelCapabilities
import app.androidrik.rikkahub.data.model.MediaCreationParams
import app.androidrik.rikkahub.data.model.buildMediaGenerationRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaCreationVideoPresetTest {
    @Test
    fun apiMartH3PresetsProduceRequestsAcceptedByTheModelContract() = runBlocking {
        val provider = MediaGenerationProviderSetting.ApiMart()
        val model = provider.models.single { it.kind == MediaKind.VIDEO }
        val capabilities = requireNotNull(provider.modelCapabilities(model))
        val presets = provider.presets(model.kind, model)
        // APIMart MiniMax-H3 supports exactly these resolution values (including casing).
        val accepted = setOf("768P", "2K")
        val sent = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
            assertEquals("MiniMax-H3", body["model"]!!.jsonPrimitive.content)
            val resolution = body["resolution"]!!.jsonPrimitive.content
            sent += resolution
            val valid = resolution in accepted
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (valid) 200 else 400).message("H3 contract")
                .body((if (valid) """{"data":[{"task_id":"t1","status":"submitted"}]}"""
                    else """{"error":{"message":"resolution must be 768P or 2K"}}""")
                    .toResponseBody("application/json".toMediaType())).build()
        }.build()
        val manager = MediaGenerationManager(client)
        for (resolution in presets.resolutions) {
            val request = buildMediaGenerationRequest(
                "cat", MediaCreationParams(resolution = resolution), emptyList(), emptyList(), capabilities,
            )
            assertEquals(MediaGenerationStatus.QUEUED, manager.create(provider, model, request).getOrThrow().status)
        }
        assertEquals(accepted, sent.toSet())
    }

    @Test
    fun apiMartOtherVideoModelsKeepTheirGenericPresets() {
        val provider = MediaGenerationProviderSetting.ApiMart()
        val model = provider.models.single { it.kind == MediaKind.VIDEO }.copy(modelId = "custom-video")
        assertEquals(listOf("480p", "720p", "1080p"), provider.presets(model.kind, model).resolutions)
    }
}
