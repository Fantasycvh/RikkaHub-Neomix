package app.androidrik.rikkahub.data.ai.account

import app.androidrik.ai.provider.ChatGPTRegistration
import app.androidrik.oauth.OAuthHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatGPTAuthTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val signer = TestJwtSigner()
    private val now = 1_700_000_000_000L

    private fun idToken(
        iss: String = "https://auth.openai.com",
        aud: String = "oaiapp_1",
        nonce: String = "nonce-1",
        exp: Long = now / 1000 + 600,
    ) = signer.sign(
        """{"iss":"$iss","aud":"$aud","nonce":"$nonce","exp":$exp,"sub":"user-sub","email":"a@example.com"}"""
    )

    private fun jwtRaw(payload: String, alg: String = "RS256") = signer.sign(payload, alg = alg)

    private fun verify(jwt: String, nonce: String = "nonce-1") = ChatGPTAuth.verifyIdToken(
        idToken = jwt, jwks = signer.jwks, clientId = "oaiapp_1", nonce = nonce, now = now,
    )

    @Test
    fun `initial authorization uses dynamic client and plan usage scope`() {
        val req = ChatGPTAuth.authorizationRequest(
            registration = null,
            hostId = "urn:uuid:host",
            pkce = OAuthHttpClient.Pkce(verifier = "v", challenge = "c"),
            state = "s",
            nonce = "n",
            redirectUri = "http://127.0.0.1:1455/auth/callback",
        )
        assertEquals("dynamic_agent_client", req.clientId)
        assertEquals("https://auth.openai.com/api/accounts/authorize", req.authorizationEndpoint)
        assertEquals(listOf("https://api.openai.com/v1"), req.resources)
        assertTrue(req.scope!!.contains("chatgpt.tokens.use.direct"))
        assertEquals("RikkaHub", req.additionalParameters["agent_name_hint"])
        assertFalse("prompt" in req.additionalParameters)
    }

    @Test
    fun `reauth of existing registration requests consent when plan was not granted`() {
        val req = ChatGPTAuth.authorizationRequest(
            registration = ChatGPTRegistration(clientId = "oaiapp_9", email = "a@b.c", planUsageGranted = false),
            hostId = "urn:uuid:host",
            pkce = OAuthHttpClient.Pkce(verifier = "v", challenge = "c"),
            state = "s",
            nonce = "n",
            redirectUri = "http://127.0.0.1:1455/auth/callback",
        )
        assertEquals("oaiapp_9", req.clientId)
        assertEquals("a@b.c", req.additionalParameters["login_hint"])
        assertEquals("consent", req.additionalParameters["prompt"])
        assertFalse("agent_name_hint" in req.additionalParameters)
    }

    @Test
    fun `id token verification passes for signed token with matching claims`() {
        val claims = verify(idToken())
        assertEquals("user-sub", claims.claimString("sub"))
    }

    @Test
    fun `id token verification rejects bad issuer audience nonce expiry and algorithm`() {
        assertThrowsIllegal { verify(idToken(iss = "https://evil.example")) }
        assertThrowsIllegal { verify(idToken(aud = "other_client")) }
        assertThrowsIllegal { verify(idToken(nonce = "wrong"), nonce = "expected") }
        assertThrowsIllegal { verify(idToken(exp = now / 1000 - 3600)) }
        assertThrowsIllegal { verify(jwtRaw("""{"iss":"https://auth.openai.com","aud":"oaiapp_1","nonce":"nonce-1","exp":1700001000}""", alg = "none")) }
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        var thrown = false
        try { block() } catch (_: IllegalArgumentException) { thrown = true }
        assertTrue(thrown)
    }

    @Test
    fun `plan usage grant reads scope or access token scope`() {
        assertTrue(
            ChatGPTAuth.isPlanUsageGranted(
                OAuthHttpClient.TokenResponse(accessToken = "a", scope = "openid chatgpt.tokens.use.direct")
            )
        )
        val noScopeJwt = signer.sign("""{"exp":1700001000,"scope":"openid profile"}""")
        assertFalse(
            ChatGPTAuth.isPlanUsageGranted(
                OAuthHttpClient.TokenResponse(accessToken = noScopeJwt, scope = null)
            )
        )
    }

    @Test
    fun `refresh keeps previous refresh token when omitted and refresh request is form encoded with resource`() {
        val reg = ChatGPTRegistration(clientId = "oaiapp_1", subject = "sub-1", email = "a@example.com")
        val refresh = ChatGPTAuth.refreshRequest("oaiapp_1", "rt-1")
        assertEquals(OAuthHttpClient.TokenEncoding.FORM, refresh.encoding)
        assertEquals("oaiapp_1", refresh.clientId)
        assertEquals(listOf("https://api.openai.com/v1"), refresh.resources)

        val cred = ChatGPTAuth.toCredential(
            token = OAuthHttpClient.TokenResponse(accessToken = "new-at", refreshToken = null, expiresIn = 3600),
            registration = reg,
            previousRefreshToken = "rt-1",
            now = 1000L,
        )
        assertEquals("rt-1", cred.refreshToken)
        assertEquals("sub-1", cred.accountId)
        assertEquals("a@example.com", cred.email)
        assertEquals(1000L + 3600_000L, cred.expiresAt)

        val revoke = ChatGPTAuth.revokeRequest("oaiapp_1", "rt-1")
        assertEquals("https://auth.openai.com/api/accounts/oauth/revoke", revoke.revocationEndpoint)
        assertEquals("refresh_token", revoke.tokenTypeHint)
    }

    @Test
    fun `host id is persisted and reused per device`() {
        val file = temp.newFile("host_id").apply { writeText("") }
        val first = ChatGPTAuth.loadHostId(file)
        assertTrue(first.startsWith("urn:uuid:"))
        assertEquals(first, ChatGPTAuth.loadHostId(file))
        assertEquals(first, ChatGPTAuth.loadHostId(temp.root.resolve("nested_host_id_file_missing").apply { writeText(first) }))
        assertNotEquals(first, ChatGPTAuth.loadHostId(temp.root.resolve("other_file").apply { writeText("garbage") }))
        assertNull(decodeJwtPayload("not-a-jwt"))
    }
}
