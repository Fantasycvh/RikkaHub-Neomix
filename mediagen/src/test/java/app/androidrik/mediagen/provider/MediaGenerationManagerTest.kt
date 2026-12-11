package app.androidrik.mediagen.provider

import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationStatus
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.providers.fakeClient
import app.androidrik.mediagen.provider.providers.jsonResponse
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaGenerationManagerTest {
    @Test
    fun providerWithoutReconciliationFailsByRequestIdWithoutHittingTheNetwork() = runBlocking {
        val manager = MediaGenerationManager(fakeClient { error("reconciliation must not hit the network") })
        val setting = MediaGenerationProviderSetting.Aliyun()
        val model = MediaGenerationModel(modelId = "wan3.0-video", kind = MediaKind.VIDEO)

        val error = manager.queryByRequestId(setting, model, "req-1").exceptionOrNull()
        assertTrue(error is UnsupportedOperationException)
        assertEquals("aliyun VIDEO generation does not support reconciliation by request id", error!!.message)
    }

    @Test
    fun supportsQueryFollowsTheAdapter() {
        val manager = MediaGenerationManager(fakeClient { error("supportsQuery must not hit the network") })
        val video = MediaGenerationModel(modelId = "Wan-AI/Wan2.2-T2V-A14B", kind = MediaKind.VIDEO)
        val image = MediaGenerationModel(modelId = "gpt-image-2", kind = MediaKind.IMAGE)

        // SiliconFlow 视频是任务型接口，可以按任务 ID 续查
        assertTrue(manager.supportsQuery(MediaGenerationProviderSetting.SiliconFlow(), video))
        // OpenAI 图像同步返回结果，没有任务可查
        assertFalse(manager.supportsQuery(MediaGenerationProviderSetting.OpenAI(), image))
        // 阿里视频是任务型接口，图像同步返回结果
        assertTrue(manager.supportsQuery(MediaGenerationProviderSetting.Aliyun(), video))
        assertFalse(manager.supportsQuery(MediaGenerationProviderSetting.Aliyun(), image))
        // APIMart 图像与视频都先提交成任务，都能按任务 ID 续查
        assertTrue(manager.supportsQuery(MediaGenerationProviderSetting.ApiMart(), video))
        assertTrue(manager.supportsQuery(MediaGenerationProviderSetting.ApiMart(), image))
    }

    @Test
    fun supportsReconciliationFollowsTheAdapter() {
        val manager = MediaGenerationManager(fakeClient { error("supportsReconciliation must not hit the network") })
        val video = MediaGenerationModel(modelId = "Wan-AI/Wan2.2-T2V-A14B", kind = MediaKind.VIDEO)
        val image = MediaGenerationModel(modelId = "gpt-image-2", kind = MediaKind.IMAGE)

        // SiliconFlow 视频提交时带对账键，中断后可按请求 ID 对账
        assertTrue(manager.supportsReconciliation(MediaGenerationProviderSetting.SiliconFlow(), video))
        // 同步接口与没有请求 ID 语义的供应商不参与对账
        assertFalse(manager.supportsReconciliation(MediaGenerationProviderSetting.OpenAI(), image))
        assertFalse(manager.supportsReconciliation(MediaGenerationProviderSetting.Aliyun(), video))
        assertFalse(manager.supportsReconciliation(MediaGenerationProviderSetting.Volcengine(), video))
        assertFalse(manager.supportsReconciliation(MediaGenerationProviderSetting.MiniMax(), video))
        assertFalse(manager.supportsReconciliation(MediaGenerationProviderSetting.ApiMart(), video))
    }

    @Test
    fun queryByRequestIdRoutesToTheAdapter() = runBlocking {
        val requests = mutableListOf<Request>()
        val manager = MediaGenerationManager(fakeClient(requests) {
            jsonResponse(it, """{"requestId":"req-42","status":"InProgress"}""")
        })

        val task = manager.queryByRequestId(
            MediaGenerationProviderSetting.SiliconFlow(),
            MediaGenerationModel(modelId = "Wan-AI/Wan2.2-T2V-A14B", kind = MediaKind.VIDEO),
            "req-42",
        ).getOrThrow()

        assertEquals("req-42", task.id)
        assertEquals(MediaGenerationStatus.RUNNING, task.status)
    }

    @Test
    fun supportsProviderMatchesRegisteredAdapter() {
        val manager = MediaGenerationManager(fakeClient { error("adapter lookup must not hit the network") })
        val settings = listOf(
            MediaGenerationProviderSetting.OpenAI(),
            MediaGenerationProviderSetting.Google(),
            MediaGenerationProviderSetting.OpenRouter(),
            MediaGenerationProviderSetting.SiliconFlow(),
            MediaGenerationProviderSetting.Aliyun(),
            MediaGenerationProviderSetting.Volcengine(),
            MediaGenerationProviderSetting.MiniMax(),
            MediaGenerationProviderSetting.ApiMart(),
        )

        // 菜单/目录看到的能力必须与 Manager 实际路由一致：guard 声明支持但没有 when 分支会被这里抓住
        settings.forEach { setting ->
            assertEquals(
                setting.providerTypeDisplayName,
                MediaGenerationManager.supportsProvider(setting),
                manager.provider(setting) != null,
            )
        }
        // 已移植但此前未上架的类型
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.Google()))
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.OpenRouter()))
        // 阶段 2 补齐的厂商
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.Aliyun()))
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.Volcengine()))
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.MiniMax()))
        assertTrue(MediaGenerationManager.supportsProvider(MediaGenerationProviderSetting.ApiMart()))
    }
}
