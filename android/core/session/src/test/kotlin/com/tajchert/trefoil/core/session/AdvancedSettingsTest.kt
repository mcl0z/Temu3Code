package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AdvancedSettingsTest {
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun setting(f: HostField, value: String) = HostSetting("env", 1L, f, null,
        JsonObject(mapOf(f.readKey to Json.parseToJsonElement(value))))

    @Test fun hostOnlyFieldsAreReadableButNeverSentAsPatches() {
        val state = ClientState(connection = ConnectionStatus.Connected, shellLive = true, canWriteSettings = true, canManageProviders = true)
        val blocked = HostField.entries.filter { it.input == SettingInput.ReadOnly }
        assertEquals(8, blocked.size)
        for (field in blocked) {
            val value = setting(field, "\"test\"")
            assertEquals("test", value.initial())
            assertFalse(field.writable(state))
            assertFalse(state.mayPatchSettings(setOf(field.wire)))
            assertTrue(runCatching { value.prepare("new") }.isFailure)
        }
        assertFalse(state.mayPatchSettings(setOf("telemetryTier")))
    }

    @Test fun fieldsUseMillisecondsNullableIconsAndLists() {
        for (field in listOf(HostField.GitInterval, HostField.HealthInterval)) {
            val value = setting(field, "1500")
            assertEquals("1.5", value.initial())
            assertEquals(JsonPrimitive(2500L), value.prepare("2.5").value)
            assertTrue(runCatching { value.prepare("-1") }.isFailure)
        }
        assertEquals(JsonNull, setting(HostField.Icon, "\"cloud\"").prepare("").value)
        for (f in listOf(HostField.HiddenTags, HostField.Dismissed, HostField.Skills))
            assertEquals("""["A","B"]""", setting(f,"[]").prepare(" A\n B\n A ").value.toString())
        for (f in HostField.entries.filter { it.input == SettingInput.Toggle })
            assertEquals(JsonPrimitive(true), setting(f, "false").prepare("true").value)
    }

    @Test fun validateSpeechSnoozeAndPrices() {
        assertTrue(runCatching { setting(HostField.Name, "\"\"").prepare("A".repeat(65)) }.isFailure)
        assertTrue(runCatching { setting(HostField.Unload, "\"never\"").prepare("1") }.isFailure)
        assertTrue(runCatching { setting(HostField.Acceleration, "\"auto\"").prepare("gpu:") }.isFailure)
        assertTrue(runCatching { setting(HostField.Dictionary, "[]").prepare("""[{"term":"A","aliases":["a"]}]""") }.isFailure)
        assertTrue(runCatching { setting(HostField.Snooze,"[]").prepare("""[{"kind":"at","day":"today","time":"24:00"}]""") }.isFailure)
        val prices = setting(HostField.Prices, "{}")
        assertTrue(runCatching { prices.prepare("""{"inputCostPerMillionTokens":-1,"outputCostPerMillionTokens":2}""", "test") }.isFailure)
        assertEquals(JsonNull, setting(HostField.PostProcess,"null").prepare("null").value)
        assertEquals(JsonPrimitive("local"), setting(HostField.Speech,"\"\"").prepare("local").value)
        assertEquals(JsonPrimitive("target"), setting(HostField.Aliases,"{}").prepare("target","origin").value)
    }

    @Test fun entryWritesPreserveHiddenTokensAndRejectChangedLists() {
        val live = json("""{"easDeviceHosts":[{"id":"other","kind":"eas","label":"Other"},{"id":"x","kind":"eas","label":"Old","accessToken":"hidden"}]}""")
        val data = HostSetting("env",1,HostField.Eas,null,live)
        assertFalse(data.initial("x").contains("hidden"))
        val edit = data.prepare("""{"label":"New"}""","x")
        val result = edit.patch(live)
        val rows = result.getValue("easDeviceHosts").jsonArray
        assertEquals(live.getValue("easDeviceHosts").jsonArray.first(),rows.first())
        assertEquals("hidden",rows.last().jsonObject.getValue("accessToken").jsonPrimitive.content)
        assertTrue(edit.confirmed(HostSetting("env",1,HostField.Eas,null,result)))
        assertTrue(runCatching { edit.patch(json("""{"easDeviceHosts":[]}""")) }.isFailure)
        assertTrue(runCatching { setting(HostField.Ssh,"[]").prepare("""{"label":"X","target":"-broken"}""","x") }.isFailure)
        assertTrue(runCatching { setting(HostField.Simlock,"[]").prepare("""{"label":"X","gatewayUrl":"file:///test"}""","x") }.isFailure)
    }

    @Test fun scopesAndOperationResponses() {
        val providers = ClientState(canManageProviders = true)
        val secrets = setting(HostField.Secrets,"""{"vault":{"config":"private"}}""")
        assertEquals("",secrets.initial("vault"))
        val deletion = secrets.prepare("","vault",true)
        assertFalse(deletion.allowed(providers))
        assertTrue(deletion.allowed(providers.copy(canWriteSettings = true)))
        assertTrue(HostField.Limits.writable(providers))
        assertFalse(HostField.SourceControl.writable(providers))
        val eager = setting(HostField.Eager,"[]").prepare("true","sample")
        assertEquals(json("""{"setMcpServerEager":{"name":"sample","eager":true}}"""),eager.patch(json("""{"eagerMcpServers":[]}""")))
        assertTrue(eager.confirmed(setting(HostField.Eager,"""["sample"]""")))
        assertFalse(eager.confirmed(setting(HostField.Eager,"[]")))
        val auth = setting(HostField.Revoke,"""[{"projectId":"p","instanceId":"i","server":"t3-code","tool":"X"}]""")
        assertTrue(auth.prepare("",auth.ids.single()).confirmed(setting(HostField.Revoke,"[]")))
        val migration = setting(HostField.Migrate,"null").prepare("""{"favorites":[]}""")
        assertTrue(migration.confirmed(setting(HostField.Migrate,"[]")))
        assertFalse(setting(HostField.Migrate,"[]").available)
    }

    @Test fun decimalPricesCompareNumericallyAndStaleConfirmationFails() {
        val edit = setting(HostField.Prices, "{}").prepare(
            """{"inputCostPerMillionTokens":1.00,"outputCostPerMillionTokens":2.5}""","model")
        assertTrue(edit.confirmed(setting(HostField.Prices,
            """{"model":{"inputCostPerMillionTokens":1,"outputCostPerMillionTokens":2.5}}""")))
        assertFalse(edit.confirmed(setting(HostField.Prices,
            """{"model":{"inputCostPerMillionTokens":1,"outputCostPerMillionTokens":3}}""")))
    }

    @Test fun preservedProjectCommandsRequireTheirOwnScopes() {
        val live = json("""{"projectSettingsOverrides":{"p":{"defaultProjectScripts":[],"mcpServers":{"custom":{"transport":{"type":"stdio"}}}}}}""")
        val edit = HostSetting("env",1,HostField.Cleanup,"p",live).prepare("""{"mode":"off"}""")
        val state = ClientState(canWriteSettings = true, projects = listOf(com.tajchert.trefoil.core.model.Project("p","Example")))
        val patch = edit.patch(live)
        assertFalse(edit.allowedPatch(state.copy(canManageProviders = true),patch))
        assertFalse(edit.allowedPatch(state.copy(canWriteThreads = true),patch))
        assertTrue(edit.allowedPatch(state.copy(canManageProviders = true, canWriteThreads = true),patch))
    }

    @Test fun projectOverrideRetainsOtherSettingsAndUsesAtomicMcpCommands() {
        val live = json("""{"projectSettingsOverrides":{"p":{"future":1,"mcpServers":{"test":{"enabled":true}},"providerInstances":{"private":{}}}}}""")
        fun field(f: HostField) = HostSetting("env",1,f,"p",live)
        val off = field(HostField.Cleanup).prepare("""{"mode":"off"}""")
        assertEquals(json("""{"projectSettingsOverrides":{"p":{"future":1,"mcpServers":{"test":{"enabled":true}},"worktreeCleanup":{"mode":"off"}}}}"""),off.patch(live))
        assertEquals(json("""{"removeProjectMcpServer":{"projectId":"p","name":"test"}}"""),
            field(HostField.RemoveServer).prepare("","test",true).patch(live))
        assertEquals(json("""{"setProjectMcpServer":{"projectId":"p","name":"test","server":{"enabled":false}}}"""),
            field(HostField.ProjectServer).prepare("""{"enabled":false}""","test").patch(live))
    }
}
