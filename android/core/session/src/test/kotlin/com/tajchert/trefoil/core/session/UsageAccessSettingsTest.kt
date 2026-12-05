package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.UsageAccessAnswer
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class UsageAccessSettingsTest {
    private fun obj(value: String) = Json.parseToJsonElement(value).jsonObject

    @Test fun settingsWithoutTheMapReadAsEmptyAndMissingSettingsAsNotLoaded() {
        assertNull(providerInstanceSettings(null))
        assertEquals(emptyMap<String, JsonObject>(), providerInstanceSettings(obj("{}")))
        assertEquals(emptyMap<String, JsonObject>(), providerInstanceSettings(obj("""{"providerInstances":[]}""")))
        val instances = providerInstanceSettings(obj("""{"providerInstances":{"a":{"driver":"codex"},"b":1,"c":null}}"""))!!
        assertEquals(setOf("a"), instances.keys)
    }

    @Test fun answersAreOnlyAllowedOrDenied() {
        val instances = providerInstanceSettings(obj("""{"providerInstances":{
            "a":{"driver":"x","usageAccess":"allowed"},"b":{"driver":"x","usageAccess":"denied"},
            "c":{"driver":"x","usageAccess":"maybe"},"d":{"driver":"x","usageAccess":true},"e":{"driver":"x"}}}"""))!!
        assertEquals(mapOf("a" to "allowed", "b" to "denied"), usageAccessAnswers(instances))
    }

    @Test fun answerKeepsTheSavedInstanceAndReplacesOldAccess() {
        val saved = obj("""{"driver":"opencode","displayName":"Work","enabled":true,"config":{"binaryPath":"/opt/oc"},"usageAccess":"denied"}""")
        val updated = withUsageAccess(saved, UsageAccessAnswer("work", "opencode", allowed = true))
        assertEquals("allowed", updated["usageAccess"]!!.jsonPrimitive.content)
        assertEquals(saved["config"], updated["config"])
        assertEquals("Work", updated["displayName"]!!.jsonPrimitive.content)
        assertEquals(saved.keys, updated.keys)
        assertEquals("denied", withUsageAccess(saved, UsageAccessAnswer("work", "opencode", allowed = false))["usageAccess"]!!.jsonPrimitive.content)
    }

    @Test fun defaultInstanceWithoutEntryBecomesDriverPlusAccess() {
        val updated = withUsageAccess(null, UsageAccessAnswer("codex", "codex", allowed = false))
        assertEquals(obj("""{"driver":"codex","usageAccess":"denied"}"""), updated)
    }

    @Test fun payloadUpsertsTheWholeInstanceWithEmptyPatch() {
        val instance = obj("""{"driver":"codex","usageAccess":"allowed"}""")
        val payload = usageAccessPayload("codex", instance)
        assertEquals(obj("{}"), payload["patch"])
        val mutation = payload["providerInstanceMutation"]!!.jsonObject
        assertEquals("upsert", mutation["operation"]!!.jsonPrimitive.content)
        assertEquals("codex", mutation["instanceId"]!!.jsonPrimitive.content)
        assertEquals(instance, mutation["instance"])
    }
}
