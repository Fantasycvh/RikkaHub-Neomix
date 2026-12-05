package app.androidrik.rikkahub.phoneuse

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.add
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneUseIntentPolicyTest {

    private val ownPkg = "app.androidrik.rikkahub"
    private val blocked = setOf("com.eg.android.AlipayGphone", "com.tencent.mm")

    @Test
    fun `parses allowlisted SET_ALARM with typed extras`() {
        val params = buildJsonObject {
            put("intent_action", "android.intent.action.SET_ALARM")
            put("extras", buildJsonObject {
                put("android.intent.extra.alarm.HOUR", 7)
                put("android.intent.extra.alarm.MINUTES", 30)
                put("android.intent.extra.alarm.SKIP_UI", true)
                put("android.intent.extra.alarm.MESSAGE", "Wake up")
                put("android.intent.extra.alarm.DAYS", buildJsonArray { add(2); add(3) })
            })
        }
        val req = PhoneUseIntentPolicy.validateAndParse(params, ownPkg, blocked)
        assertEquals("android.intent.action.SET_ALARM", req.action)
        assertNull(req.dataUri)
        assertNull(req.packageName)
        assertEquals(PhoneIntentExtraValue.IntValue(7), req.extras["android.intent.extra.alarm.HOUR"])
        assertEquals(PhoneIntentExtraValue.IntValue(30), req.extras["android.intent.extra.alarm.MINUTES"])
        assertEquals(PhoneIntentExtraValue.BoolValue(true), req.extras["android.intent.extra.alarm.SKIP_UI"])
        assertEquals(PhoneIntentExtraValue.StringValue("Wake up"), req.extras["android.intent.extra.alarm.MESSAGE"])
        assertEquals(
            PhoneIntentExtraValue.IntListValue(listOf(2, 3)),
            req.extras["android.intent.extra.alarm.DAYS"],
        )
    }

    @Test
    fun `SEND without data defaults mimeType to text plain`() {
        val params = buildJsonObject {
            put("intent_action", "android.intent.action.SEND")
            put("extras", buildJsonObject {
                put("android.intent.extra.TEXT", "hello")
            })
        }
        val req = PhoneUseIntentPolicy.validateAndParse(params, ownPkg, blocked)
        assertEquals("text/plain", req.mimeType)
    }

    @Test
    fun `rejects non-allowlisted and dangerous actions`() {
        val dangerous = listOf(
            "android.intent.action.DELETE",
            "android.intent.action.UNINSTALL_PACKAGE",
            "android.intent.action.INSTALL_PACKAGE",
            "android.intent.action.CALL",
            "android.intent.action.CALL_PRIVILEGED",
            "android.settings.ACCESSIBILITY_SETTINGS",
            "android.app.action.ADD_DEVICE_ADMIN",
            "com.example.CUSTOM_ACTION",
        )
        for (action in dangerous) {
            val err = runCatching {
                PhoneUseIntentPolicy.validateAndParse(
                    buildJsonObject { put("intent_action", action) },
                    ownPkg,
                    blocked,
                )
            }.exceptionOrNull()
            assertTrue("Expected $action to be rejected", err != null && err.message!!.contains("not allowed"))
        }
    }

    @Test
    fun `rejects dangerous URI schemes and embedded credentials`() {
        val badUris = listOf(
            "file:///data/data/app.androidrik.rikkahub/databases/rikka.db",
            "content://com.android.contacts/contacts",
            "intent://scan/#Intent;scheme=zxing;end",
            "android-app://com.eg.android.AlipayGphone",
            "javascript:alert(1)",
            "data:text/html,<h1>hi</h1>",
            "https://user:pass@example.com/secret",
            "https://example.com/with space",
        )
        for (uri in badUris) {
            val err = runCatching {
                PhoneUseIntentPolicy.validateAndParse(
                    buildJsonObject {
                        put("intent_action", "android.intent.action.VIEW")
                        put("intent_data", uri)
                    },
                    ownPkg,
                    blocked,
                )
            }.exceptionOrNull()
            assertTrue("Expected $uri to be rejected", err != null)
        }
    }

    @Test
    fun `accepts safe web, tel, mailto, geo, and app deep link URIs`() {
        val goodUris = listOf(
            "https://example.com/path?q=1",
            "tel:10086",
            "mailto:test@example.com",
            "geo:39.9,116.4?q=Beijing",
            "bilibili://video/BV1xx411c7mD",
        )
        for (uri in goodUris) {
            val req = PhoneUseIntentPolicy.validateAndParse(
                buildJsonObject {
                    put("intent_action", "android.intent.action.VIEW")
                    put("intent_data", uri)
                },
                ownPkg,
                blocked,
            )
            assertEquals(uri, req.dataUri)
        }
    }

    @Test
    fun `rejects own package and blocked packages explicitly`() {
        val selfErr = runCatching {
            PhoneUseIntentPolicy.validateAndParse(
                buildJsonObject {
                    put("intent_action", "android.intent.action.VIEW")
                    put("intent_package", ownPkg)
                },
                ownPkg,
                blocked,
            )
        }.exceptionOrNull()
        assertTrue(selfErr!!.message!!.contains("itself"))

        val blockedErr = runCatching {
            PhoneUseIntentPolicy.validateAndParse(
                buildJsonObject {
                    put("intent_action", "android.intent.action.VIEW")
                    put("intent_package", "com.eg.android.AlipayGphone")
                },
                ownPkg,
                blocked,
            )
        }.exceptionOrNull()
        assertTrue(blockedErr!!.message!!.contains("blocked"))
    }

    @Test
    fun `rejects dangerous nested intent and stream extra keys`() {
        for (key in listOf("android.intent.extra.INTENT", "android.intent.extra.STREAM", "android.intent.extra.INITIAL_INTENTS")) {
            val err = runCatching {
                PhoneUseIntentPolicy.validateAndParse(
                    buildJsonObject {
                        put("intent_action", "android.intent.action.SEND")
                        put("extras", buildJsonObject { put(key, "smuggled") })
                    },
                    ownPkg,
                    blocked,
                )
            }.exceptionOrNull()
            assertTrue("Expected extra $key to be blocked", err != null && err.message!!.contains("blocked"))
        }
    }

    @Test
    fun `post-resolution blocks deep link resolving to a blocked app or own app`() {
        val req = PhoneIntentRequest(
            action = "android.intent.action.VIEW",
            dataUri = "alipays://platformapi/startapp",
        )
        val verdict = PhoneUseIntentPolicy.validateResolvedTargets(
            request = req,
            defaultTarget = ResolvedIntentTarget("com.eg.android.AlipayGphone", ".Main", exported = true),
            candidateTargets = listOf(
                ResolvedIntentTarget("com.eg.android.AlipayGphone", ".Main", exported = true),
            ),
            ownPackageName = ownPkg,
            blockedPackages = blocked,
        )
        assertTrue(verdict is IntentTargetVerdict.Blocked)
        assertEquals("com.eg.android.AlipayGphone", (verdict as IntentTargetVerdict.Blocked).packageName)
        assertFalse(verdict.isSelf)
    }

    @Test
    fun `post-resolution ignores non-exported activities and returns NotFound`() {
        val req = PhoneIntentRequest(action = "android.intent.action.SET_ALARM")
        val verdict = PhoneUseIntentPolicy.validateResolvedTargets(
            request = req,
            defaultTarget = ResolvedIntentTarget("com.clock", ".InternalActivity", exported = false),
            candidateTargets = listOf(
                ResolvedIntentTarget("com.clock", ".InternalActivity", exported = false),
            ),
            ownPackageName = ownPkg,
            blockedPackages = blocked,
        )
        assertTrue(verdict is IntentTargetVerdict.NotFound)
    }

    @Test
    fun `post-resolution allows valid exported activity`() {
        val req = PhoneIntentRequest(action = "android.intent.action.SET_ALARM")
        val verdict = PhoneUseIntentPolicy.validateResolvedTargets(
            request = req,
            defaultTarget = ResolvedIntentTarget("com.google.android.deskclock", ".DeskClock", exported = true),
            candidateTargets = listOf(
                ResolvedIntentTarget("com.google.android.deskclock", ".DeskClock", exported = true),
            ),
            ownPackageName = ownPkg,
            blockedPackages = blocked,
        )
        assertEquals(
            IntentTargetVerdict.Allowed("com.google.android.deskclock/.DeskClock"),
            verdict,
        )
    }

    @Test
    fun `blocks package URI scheme and APP_PACKAGE extras targeting own or blocked apps, and coerces stringified alarm extras`() {
        val pkgSchemeErr = runCatching {
            PhoneUseIntentPolicy.validateAndParse(
                buildJsonObject {
                    put("intent_action", "android.intent.action.VIEW")
                    put("intent_data", "package:$ownPkg")
                },
                ownPkg,
                blocked,
            )
        }.exceptionOrNull()
        assertTrue(pkgSchemeErr != null && pkgSchemeErr.message!!.contains("blocked"))

        for (forbiddenPkg in listOf(ownPkg, "com.eg.android.AlipayGphone")) {
            val extraPkgErr = runCatching {
                PhoneUseIntentPolicy.validateAndParse(
                    buildJsonObject {
                        put("intent_action", "android.settings.APP_NOTIFICATION_SETTINGS")
                        put("extras", buildJsonObject {
                            put("android.provider.extra.APP_PACKAGE", forbiddenPkg)
                        })
                    },
                    ownPkg,
                    blocked,
                )
            }.exceptionOrNull()
            assertTrue("Expected $forbiddenPkg in APP_PACKAGE to be rejected", extraPkgErr != null)
        }

        // Stringified AlarmClock integers/booleans are coerced to proper types
        val coerced = PhoneUseIntentPolicy.validateAndParse(
            buildJsonObject {
                put("intent_action", "android.intent.action.SET_ALARM")
                put("extras", buildJsonObject {
                    put("android.intent.extra.alarm.HOUR", "7")
                    put("android.intent.extra.alarm.MINUTES", "30")
                    put("android.intent.extra.alarm.SKIP_UI", "true")
                })
            },
            ownPkg,
            blocked,
        )
        assertEquals(PhoneIntentExtraValue.IntValue(7), coerced.extras["android.intent.extra.alarm.HOUR"])
        assertEquals(PhoneIntentExtraValue.IntValue(30), coerced.extras["android.intent.extra.alarm.MINUTES"])
        assertEquals(PhoneIntentExtraValue.BoolValue(true), coerced.extras["android.intent.extra.alarm.SKIP_UI"])
    }

    @Test
    fun `post-resolution rejects forbidden defaults with resolver-like class names`() {
        val req = PhoneIntentRequest(action = "android.intent.action.SEND", mimeType = "text/plain")
        for (forbiddenPkg in listOf(ownPkg, "com.tencent.mm")) {
            val forbiddenDefault = ResolvedIntentTarget(
                packageName = forbiddenPkg,
                className = ".ShareResolverActivity",
                exported = true,
            )
            val verdict = PhoneUseIntentPolicy.validateResolvedTargets(
                request = req,
                defaultTarget = forbiddenDefault,
                candidateTargets = listOf(
                    forbiddenDefault,
                    ResolvedIntentTarget("com.coloros.note", ".ShareNote", exported = true),
                ),
                ownPackageName = ownPkg,
                blockedPackages = blocked,
            )
            assertTrue("Expected $forbiddenPkg default to be rejected", verdict is IntentTargetVerdict.Blocked)
            assertEquals(forbiddenPkg, (verdict as IntentTargetVerdict.Blocked).packageName)
        }
    }

    @Test
    fun `handles Android 13-15 com_android_intentresolver properly`() {
        val req = PhoneIntentRequest(action = "android.intent.action.SHOW_TIMERS")
        // Bare mainline resolver with 0 exported candidates -> NotFound (never false-positive Allowed)
        val emptyVerdict = PhoneUseIntentPolicy.validateResolvedTargets(
            request = req,
            defaultTarget = ResolvedIntentTarget("com.android.intentresolver", "com.android.intentresolver.ResolverActivity", exported = true),
            candidateTargets = emptyList(),
            ownPackageName = ownPkg,
            blockedPackages = blocked,
        )
        assertTrue(emptyVerdict is IntentTargetVerdict.NotFound)

        // Mainline resolver with 1 allowed + 1 blocked candidate -> reports the allowed candidate
        val sendReq = PhoneIntentRequest(action = "android.intent.action.SEND", mimeType = "text/plain")
        val singleAllowed = PhoneUseIntentPolicy.validateResolvedTargets(
            request = sendReq,
            defaultTarget = ResolvedIntentTarget("com.android.intentresolver", "com.android.intentresolver.ChooserActivity", exported = true),
            candidateTargets = listOf(
                ResolvedIntentTarget("com.tencent.mm", ".ShareUI", exported = true),
                ResolvedIntentTarget("com.coloros.note", ".ShareNote", exported = true),
            ),
            ownPackageName = ownPkg,
            blockedPackages = blocked,
        )
        assertEquals(IntentTargetVerdict.Allowed("com.coloros.note/.ShareNote"), singleAllowed)
    }
}
