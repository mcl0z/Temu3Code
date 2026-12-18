package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.EnvironmentRoute
import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.PeerLinkCreateRequest
import com.tajchert.trefoil.core.model.PeerLinkStatus
import com.tajchert.trefoil.core.model.RouteKind
import com.tajchert.trefoil.core.model.RouteSource
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.normalizePeerOrigin
import com.tajchert.trefoil.core.model.peerLinkCandidateUrls
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerLinksWireTest {

    private fun jsonObj(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun capabilitiesRespectSettingsAndManagedPolicy() {
        val enabled = jsonObj("""{"environment":{"capabilities":{"peerLinks":true,"peerLinkPairingCodes":true}}}""")
        assertTrue(peerLinksSupported(enabled))
        assertTrue(peerLinkPairingCodesSupported(enabled))

        val settingsOff = jsonObj("""{"environment":{"capabilities":{"peerLinks":true}},"settings":{"linkedEnvironmentsEnabled":false}}""")
        assertFalse(peerLinksSupported(settingsOff))

        val policyOff = jsonObj("""{"environment":{"capabilities":{"peerLinks":true}},"managedPolicy":{"limits":{"linkedEnvironments":false}}}""")
        assertFalse(peerLinksSupported(policyOff))

        val legacy = jsonObj("""{"environment":{"capabilities":{"peerLinks":false}}}""")
        assertFalse(peerLinksSupported(legacy))
        assertFalse(peerLinkPairingCodesSupported(legacy))
    }

    @Test
    fun parsesPeerLinkListAndStatuses() {
        val reply = jsonObj(
            """
            {
              "links": [
                {
                  "environmentId": "env-mac",
                  "label": "Mac Studio",
                  "urls": ["https://mac.tail.ts.net", "http://100.88.1.2:3773"],
                  "access": "full-access",
                  "linkedAt": "2026-12-18T10:00:00Z",
                  "expiresAt": "2027-01-18T10:00:00Z",
                  "lastReachedAt": "2026-12-18T11:00:00Z",
                  "lastError": null,
                  "status": "reachable"
                },
                {
                  "environmentId": "env-win",
                  "label": "Windows Rig",
                  "urls": ["http://100.99.2.3:3773"],
                  "access": "approval-required",
                  "linkedAt": "2026-12-10T10:00:00Z",
                  "expiresAt": "2026-12-12T10:00:00Z",
                  "lastReachedAt": null,
                  "lastError": "Token revoked",
                  "status": "expired"
                }
              ]
            }
            """.trimIndent(),
        )
        val links = parsePeerLinkList(reply)
        assertEquals(2, links.size)
        assertEquals("env-mac", links[0].environmentId)
        assertEquals("Mac Studio", links[0].label)
        assertEquals(PeerLinkAccess.FullAccess, links[0].access)
        assertEquals(PeerLinkStatus.Reachable, links[0].status)
        assertEquals(listOf("https://mac.tail.ts.net", "http://100.88.1.2:3773"), links[0].urls)

        assertEquals("env-win", links[1].environmentId)
        assertEquals(PeerLinkAccess.ApprovalRequired, links[1].access)
        assertEquals(PeerLinkStatus.Expired, links[1].status)
        assertEquals("Token revoked", links[1].lastError)
    }

    @Test
    fun createPayloadDeduplicatesAlternateUrlsAndRedactsToString() {
        val req = PeerLinkCreateRequest(
            url = "https://peer.ts.net",
            alternateUrls = listOf("https://peer.ts.net", "http://100.64.1.9:3773", "http://100.64.1.9:3773"),
            pairingCode = "SUPER-SECRET-CODE-999",
            access = PeerLinkAccess.FullAccess,
            expectedEnvironmentId = "env-b",
            expectedLabel = "Workstation",
        )
        assertFalse(req.toString().contains("SUPER-SECRET-CODE-999"))
        assertTrue(req.toString().contains("<redacted>"))

        val payload = peerLinkCreatePayload(req)
        assertEquals("https://peer.ts.net", payload["url"]!!.jsonPrimitive.content)
        assertEquals(listOf("http://100.64.1.9:3773"), payload["alternateUrls"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("SUPER-SECRET-CODE-999", payload["pairingCode"]!!.jsonPrimitive.content)
        assertEquals("full-access", payload["access"]!!.jsonPrimitive.content)
        assertEquals("env-b", payload["expectedEnvironmentId"]!!.jsonPrimitive.content)
        assertEquals("Workstation", payload["expectedLabel"]!!.jsonPrimitive.content)
    }

    @Test
    fun pairingCredentialMintValidatesPurposeAndAccess() {
        val payload = peerPairingCredentialPayload(PeerLinkAccess.FullAccess)
        assertEquals("peer-link", payload["purpose"]!!.jsonPrimitive.content)
        assertEquals("full-access", payload["access"]!!.jsonPrimitive.content)

        val valid = jsonObj("""{"id":"p1","credential":"FULL-ABCD1234EFGH","purpose":"peer-link","access":"full-access"}""")
        assertEquals("FULL-ABCD1234EFGH", parsePeerPairingCodeResult(valid, PeerLinkAccess.FullAccess))

        val wrongAccess = jsonObj("""{"id":"p1","credential":"READ-ABCD1234EFGH","purpose":"peer-link","access":"read-only"}""")
        assertNull(parsePeerPairingCodeResult(wrongAccess, PeerLinkAccess.FullAccess))

        val missingPurpose = jsonObj("""{"id":"p1","credential":"FULL-ABCD1234EFGH","access":"full-access"}""")
        assertNull(parsePeerPairingCodeResult(missingPurpose, PeerLinkAccess.FullAccess))
    }

    @Test
    fun candidateUrlsFilterLoopbackAndPrioritizeHttpsAndTailscale() {
        val env = SavedEnvironment(
            id = "env-b",
            name = "GPU Box",
            baseUrl = "http://192.168.1.50:3773/some/path?token=leak",
            accessToken = "tok",
            routes = listOf(
                EnvironmentRoute(RouteKind.Lan, "http://127.0.0.1:3773", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Tailnet, "http://100.100.20.5:3773", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Public, "https://gpu.example.com:443/app", RouteSource.Paired),
                EnvironmentRoute(RouteKind.Ssh, "http://127.0.0.1:54321", RouteSource.Paired),
            ),
        )
        val urls = peerLinkCandidateUrls(env, directEndpoints = listOf("https://gpu.tail123.ts.net"))
        assertEquals(
            listOf(
                "https://gpu.tail123.ts.net",
                "https://gpu.example.com",
                "http://100.100.20.5:3773",
                "http://192.168.1.50:3773",
            ),
            urls,
        )
        assertNull(normalizePeerOrigin("ftp://example.com"))
    }

    @Test
    fun parsesRemoveResultAndRefusalError() {
        val remove = parsePeerLinkRemoveResult(jsonObj("""{"removed":true,"endedThere":false}"""))
        assertTrue(remove.removed)
        assertEquals(false, remove.endedThere)

        val refused = peerLinkRefusal(
            jsonObj("""{"_tag":"PeerLinkError","reason":"pairing_rejected","message":"Code expired","answeredAs":"OtherBox"}"""),
            "Fallback",
        )
        assertEquals("Code expired", refused.message)
        assertEquals("pairing_rejected", refused.reason)
        assertEquals("OtherBox", refused.answeredAs)

        val unknown = peerLinkRefusal(jsonObj("""{"_tag":"InternalSecret","message":"raw secret"}"""), "Safe fallback")
        assertEquals("Safe fallback", unknown.message)
    }
}
