package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.data.datastore.Settings
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduledTaskModelTest {
    private val taskModel = Model(modelId = "task-model")
    private val assistantModel = Model(modelId = "assistant-model")
    private val settings = Settings.dummy().copy(providers = listOf(
        ProviderSetting.OpenAI(models = listOf(taskModel, assistantModel)),
    ))

    @Test fun `existing task binding overrides assistant model`() {
        assertEquals(taskModel.id, settings.resolveScheduledTaskModelId(taskModel.id.toString(), assistantModel.id))
    }

    @Test fun `cleared malformed and missing bindings follow assistant`() {
        listOf(null, "", "invalid", Model().id.toString(), Uuid.random().toString()).forEach { binding ->
            assertEquals(assistantModel.id, settings.resolveScheduledTaskModelId(binding, assistantModel.id))
        }
        assertNull(settings.resolveScheduledTaskModelId(null, null))
    }

    @Test fun `deleted task model follows assistant while disabled model remains usable`() {
        val deleted = settings.copy(providers = listOf(ProviderSetting.OpenAI(models = listOf(assistantModel))))
        assertEquals(assistantModel.id, deleted.resolveScheduledTaskModelId(taskModel.id.toString(), assistantModel.id))
        val disabled = settings.copy(providers = listOf(ProviderSetting.OpenAI(models = listOf(taskModel.copy(enabled = false)))))
        assertEquals(taskModel.id, disabled.resolveScheduledTaskModelId(taskModel.id.toString(), assistantModel.id))
    }
}
