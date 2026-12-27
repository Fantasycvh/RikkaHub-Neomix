package app.androidrik.rikkahub.data.datastore

import app.androidrik.ai.provider.ChatGPTLoginMode
import app.androidrik.ai.provider.ChatGPTRegistration
import app.androidrik.ai.provider.OAuthCredential
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.supportsQuota
import app.androidrik.rikkahub.data.ai.account.preserveCredential
import app.androidrik.rikkahub.data.sync.BackupScope
import app.androidrik.rikkahub.data.sync.encodeBackupSettings
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGPTRegistrationsTest {
    private val cred = OAuthCredential(accessToken = "tok", refreshToken = "rtok", expiresAt = 1)

    @Test
    fun `legacy codex credential without registration migrates to CODEX mode without losing token`() {
        val legacy = ProviderSetting.ChatGPT(credential = cred)
        val result = Settings(providers = listOf(legacy)).withChatGPTAccountNormalization()
        val chat = result.providers.single() as ProviderSetting.ChatGPT
        assertEquals(ChatGPTLoginMode.CODEX, chat.loginMode)
        assertEquals(cred, chat.credential)
        assertTrue(chat.supportsQuota)
    }

    @Test
    fun `fresh SIWC and explicit CODEX modes stay as configured`() {
        val siwc = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.SIWC)
        val codex = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.CODEX, credential = cred)
        val result = Settings(providers = listOf(siwc, codex)).withChatGPTAccountNormalization()
        assertEquals(ChatGPTLoginMode.SIWC, (result.providers[0] as ProviderSetting.ChatGPT).loginMode)
        assertEquals(ChatGPTLoginMode.CODEX, (result.providers[1] as ProviderSetting.ChatGPT).loginMode)
        assertFalse(siwc.supportsQuota)
    }

    @Test
    fun `registrations are remembered after provider removal and listed in recent order`() {
        val r1 = ChatGPTRegistration(clientId = "c1", subject = "u1", email = "a@x.com")
        val r2 = ChatGPTRegistration(clientId = "c2", subject = "u2", email = "b@x.com")
        val s = Settings(providers = listOf(ProviderSetting.ChatGPT(registration = r2)))
            .withChatGPTAccountNormalization()
            .withChatGPTRegistration(r1)
        // c2 排在最前（provider 自己的），接着是最近使用的 r1
        assertEquals(listOf("c1", "c2"), s.chatGPTAccountsFor(ProviderSetting.ChatGPT()).map { it.clientId })
        assertEquals(listOf("c2", "c1"), s.chatGPTAccountsFor(ProviderSetting.ChatGPT(registration = r2)).map { it.clientId })

        val afterRemove = s.copy(providers = emptyList())
        assertEquals(listOf("c1", "c2"), afterRemove.chatGPTAccountsFor(ProviderSetting.ChatGPT()).map { it.clientId })
    }

    @Test
    fun `preserveCredential clears credential on mode switch and keeps registration`() {
        val reg = ChatGPTRegistration(clientId = "c1", subject = "u1")
        val latest = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.CODEX, credential = cred, registration = reg)
        val draft = latest.copy(loginMode = ChatGPTLoginMode.SIWC, credential = null)
        val merged = draft.preserveCredential(latest) as ProviderSetting.ChatGPT
        assertEquals(ChatGPTLoginMode.SIWC, merged.loginMode)
        assertNull(merged.credential)
        assertEquals(reg, merged.registration)

        val sameMode = latest.copy(name = "New", credential = null)
        assertEquals(cred, (sameMode.preserveCredential(latest) as ProviderSetting.ChatGPT).credential)
    }

    @Test
    fun `backup strips SIWC credential but keeps Codex credential and SIWC registrations`() {
        val siwcReg = ChatGPTRegistration(clientId = "siwc_client", subject = "s1", email = "s@x.com")
        val siwc = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.SIWC, credential = cred, registration = siwcReg)
        val codex = ProviderSetting.ChatGPT(
            id = kotlin.uuid.Uuid.random(),
            loginMode = ChatGPTLoginMode.CODEX,
            credential = cred.copy(accessToken = "codex-tok"),
        )
        val settings = Settings(providers = listOf(siwc, codex), chatGPTRegistrations = listOf(siwcReg))

        val jsonText = encodeBackupSettings(JsonInstant, settings, BackupScope())
        assertFalse("SIWC access token must be stripped from backup", jsonText.contains("\"accessToken\":\"tok\""))
        assertTrue("Codex token stays in backup", jsonText.contains("\"accessToken\":\"codex-tok\""))
        assertTrue("SIWC registration is kept for one-click re-login", jsonText.contains("siwc_client"))
        val root = JsonInstant.parseToJsonElement(jsonText) as kotlinx.serialization.json.JsonObject
        assertTrue("chatGPTRegistrations" in root)
    }
}
