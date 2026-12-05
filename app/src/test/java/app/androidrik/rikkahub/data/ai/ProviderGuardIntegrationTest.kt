package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderGuard
import app.androidrik.ai.provider.ProviderGuardBlockReason
import app.androidrik.ai.provider.ProviderGuardBlockedException
import app.androidrik.ai.provider.ProviderGuardConfig
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.dao.DayCount
import app.androidrik.rikkahub.data.db.dao.ModelUsageRow
import app.androidrik.rikkahub.data.db.dao.SourceUsage
import app.androidrik.rikkahub.data.db.dao.UsageBucket
import app.androidrik.rikkahub.data.db.dao.UsageOptionRow
import app.androidrik.rikkahub.data.db.dao.UsageRecordDAO
import app.androidrik.rikkahub.data.db.dao.UsageTotals
import app.androidrik.rikkahub.data.db.entity.UsageRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ProviderGuardIntegrationTest {

    private class FakeUsageDao : UsageRecordDAO {
        override suspend fun insert(record: UsageRecordEntity) = Unit
        override suspend fun getTotals(since: Long, until: Long?, providerKey: String?, modelKey: String?) = UsageTotals()
        override suspend fun getTotalsByBucket(format: String, since: Long, until: Long?, providerKey: String?, modelKey: String?) = emptyList<UsageBucket>()
        override suspend fun getRequestCountPerDay(source: String, since: Long) = emptyList<DayCount>()
        override suspend fun getTotalsByModel(since: Long, until: Long?, providerKey: String?, modelKey: String?) = emptyList<ModelUsageRow>()
        override suspend fun getTotalsBySource(since: Long, until: Long?, providerKey: String?, modelKey: String?) = emptyList<SourceUsage>()
        override suspend fun getDistinctProviders(since: Long, until: Long?) = emptyList<UsageOptionRow>()
        override suspend fun getDistinctModels(since: Long, until: Long?) = emptyList<UsageOptionRow>()
    }

    @Test
    fun `UsageRecorder enforces ProviderGuard before delegating and blocks retries or key switching`() = runBlocking {
        val delegateCalls = AtomicInteger(0)
        val fakeProvider = object : Provider<ProviderSetting.OpenAI> {
            override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()
            override suspend fun generateText(
                providerSetting: ProviderSetting.OpenAI,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ): TextGenerationResult {
                delegateCalls.incrementAndGet()
                return TextGenerationResult(id = "1", model = "m", message = UIMessage.assistant("ok"))
            }

            override suspend fun streamText(
                providerSetting: ProviderSetting.OpenAI,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ): Flow<StreamChunk> {
                delegateCalls.incrementAndGet()
                return flowOf(StreamChunk.Finish(finishReason = "stop"))
            }
        }

        val recorder = UsageRecorder(
            dao = FakeUsageDao(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            providerGuard = ProviderGuard(nowMillis = { 1_000L }),
        )
        val wrapped = recorder.wrap(fakeProvider, UsageTag(UsageSource.CHAT))
        val lockedSetting = ProviderSetting.OpenAI(
            name = "LockedProvider",
            guardOption = ProviderGuardConfig(
                enabled = true,
                lockedUntilEpochMs = 60_000L,
            ),
        )
        val params = TextGenerationParams(model = Model(modelId = "gpt-4o"))

        val err = runCatching {
            wrapped.streamText(lockedSetting, listOf(UIMessage.user("hi")), params)
        }.exceptionOrNull()

        assertTrue(err is ProviderGuardBlockedException)
        assertEquals(ProviderGuardBlockReason.SCHEDULED_LOCK, (err as ProviderGuardBlockedException).reason)
        assertEquals("delegate must never be invoked when guard blocks", 0, delegateCalls.get())
        assertFalse("ProviderGuard block must not trigger network retry", isRetryableGenerationError(err))
        assertFalse("ProviderGuard block must not trigger key rotation", isKeySwitchingError(err))
    }
}
