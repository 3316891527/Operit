package com.ai.assistance.operit.core.extensions.toolpkg.ai

import com.ai.assistance.operit.core.tools.packTool.parser.parseProviderExtras
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolPkgAccountProtocolTest {
    private val a = AccountTarget("profile", "demo.pkg", "provider", "https://a.invalid", "a", "oauth")
    private val start = JSONObject().put("url", "https://login.invalid/authorize").put("state", "private")
        .put("expiresInSeconds", 20).put("intervalSeconds", 2)
    private val result = JSONObject().put("status", "authorized").put("accessToken", "example")
        .put("refreshToken", "refresh").put("accountLabel", "demo").put("expiresAtMillis", 2000L)
        .put("pluginData", JSONObject().put("tenant", 44)).put("unexpected", "discard")

    @Test fun onlyDeclaredMethodCanBeSelected() {
        val methods = parseProviderExtras(JSONObject("""{"authMethods":[{"id":"f","label":"Free","kind":"none"},
            {"id":"k","label":"Key","kind":"api_key"},{"id":"a","label":"Login","kind":"oauth"}]}"""))
        assertEquals("none", methods.method(null)?.kind)
        assertEquals("api_key", methods.method("k")?.kind)
        assertTrue(methods.method("a")!!.browserLogin)
        assertNull(methods.method("deleted"))
    }

    @Test fun grantsAreBoundToAllTargetFields() {
        val grant = a.authorized(result, 1000)
        for (stale in listOf(a.copy(profile = "other"), a.copy(owner = "other"), a.copy(endpoint = "https://b.invalid"),
            a.copy(provider = "other"), a.copy(methodId = "other"), a.copy(kind = "none"))) {
            assertThrows(IllegalStateException::class.java) { stale.auth(grant) }
        }
        assertFalse(grant.has("unexpected"))
        val auth = a.auth(grant)
        assertEquals(44, auth.getJSONObject("pluginData").getInt("tenant"))
        assertEquals(setOf("authMethodId", "pluginData", "accountLabel"), auth.keys().asSequence().toSet())
        assertEquals(setOf("authMethodId"), a.copy(kind = "none").auth(null).keys().asSequence().toSet())
    }

    @Test fun pendingAndExpiredGrantsAreNotSaved() {
        assertThrows(IllegalArgumentException::class.java) { a.authorized(result, 2000) }
        assertThrows(IllegalArgumentException::class.java) { a.authorized(result.put("status", "pending"), 0) }
        assertThrows(IllegalArgumentException::class.java) { a.authorized(result.put("status", "authorized").put("accessToken", ""), 0) }
    }

    @Test fun refreshRetainsOnlyFieldsNotRotated() {
        val old = a.authorized(result, 1000)
        val renewed = a.authorized(JSONObject().put("status", "authorized").put("accessToken", "new"), 3000, old)
        assertEquals("new", renewed.getString("accessToken"))
        assertEquals("refresh", renewed.getString("refreshToken"))
        assertFalse(renewed.has("expiresAtMillis"))
        assertFalse(renewed.has("unexpected"))
    }

    @Test fun browserOnlyAcceptsHttpsWithAHostAndNoCredentials() {
        for (url in listOf("file:///a", "javascript:1", "http://login.invalid", "https://a.invalid@b.invalid", "https:/path")) {
            assertThrows(IllegalArgumentException::class.java) { ProviderLogin(a, "id", start.put("url", url), 0) }
        }
    }

    @Test fun fullCallbackIsPreservedAndSessionsAreRevocable() {
        val login = ProviderLogin(a, "id", start, 10)
        val callback = "http://localhost:50501/oauth/callback?code=a%2Bb&state=x"
        val payload = login.completion(a, "id", 10, callback)
        assertEquals(callback, payload.getString("code"))
        assertEquals("private", payload.getString("state"))
        assertThrows(IllegalStateException::class.java) { login.completion(a, "id", 2009, callback) }
        assertTrue(login.completion(a, "id", 2010, null).isNull("code"))
        assertThrows(IllegalStateException::class.java) { login.checkSession(a, null, 3000) }
        assertThrows(IllegalStateException::class.java) { login.checkSession(a, "new", 3000) }
        assertThrows(IllegalStateException::class.java) { login.checkSession(a.copy(profile = "b"), "id", 3000) }
        assertThrows(IllegalStateException::class.java) { login.checkSession(a, "id", 20010) }
    }
}
