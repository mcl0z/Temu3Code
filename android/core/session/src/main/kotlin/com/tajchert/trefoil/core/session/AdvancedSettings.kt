// T3 Code settings contracts (MIT, see licenses/T3-Code-MIT.txt), revision 42c1d0ab.
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import kotlinx.serialization.json.*
import java.text.Normalizer

enum class SettingInput { Toggle, Text, Seconds, Lines, Choice, Structured, Entry, Device, Project, ReadOnly }

/** Only ClientServerSettingsPatch fields can produce a write. Operation names differ from the read side. */
enum class HostField(val wire: String, val input: SettingInput, val readKey: String = wire) {
    Name("environmentName", SettingInput.Text),
    Icon("environmentIcon", SettingInput.Choice),
    Sharing("guestSharingEnabled", SettingInput.Toggle),
    Star("githubStarPromptDismissed", SettingInput.Toggle),
    Onboarding("deviceOnboardingCompleted", SettingInput.Toggle),
    GitInterval("automaticGitFetchInterval", SettingInput.Seconds),
    HealthInterval("providerHealthRefreshInterval", SettingInput.Seconds),
    ToolHistory("deleteOldToolCalls", SettingInput.Toggle),
    Cleanup("worktreeCleanup", SettingInput.Structured),
    HiddenTags("hiddenThreadTags", SettingInput.Lines),
    HideTagged("hideTaggedThreads", SettingInput.Toggle),
    Snooze("snoozePresets", SettingInput.Structured),
    Speech("speechModelId", SettingInput.Text),
    Acceleration("speechAcceleration", SettingInput.Text),
    Unload("speechModelUnloadTimeout", SettingInput.Choice),
    Dictionary("speechProjectCustomWords", SettingInput.Structured),
    PostProcess("speechPostProcessingModelSelection", SettingInput.Structured),
    Aliases("usageModelAliases", SettingInput.Entry),
    Prices("usagePriceOverrides", SettingInput.Entry),
    Limits("usageLimitSources", SettingInput.Entry),
    Secrets("secretProviders", SettingInput.Entry),
    SourceControl("sourceControlHosts", SettingInput.Entry),
    Ssh("deviceHosts", SettingInput.Device),
    Eas("easDeviceHosts", SettingInput.Device),
    Simlock("simlockDeviceHosts", SettingInput.Device),
    Skills("disabledSkills", SettingInput.Lines),
    Dismissed("dismissedMcpSignIns", SettingInput.Lines),
    Eager("setMcpServerEager", SettingInput.Entry, "eagerMcpServers"),
    ProjectServer("setProjectMcpServer", SettingInput.Project, "projectSettingsOverrides"),
    RemoveServer("removeProjectMcpServer", SettingInput.Project, "projectSettingsOverrides"),
    Revoke("revokeCodexMcpToolApprovals", SettingInput.Entry, "codexMcpToolApprovals"),
    Migrate("migrateModelPreferences", SettingInput.Structured, "favorites"),
    Remember("rememberCodexMcpToolApproval", SettingInput.ReadOnly, "codexMcpToolApprovals"),
    TierDate("telemetryTierUpdatedAt", SettingInput.ReadOnly),
    Theme("defaultTheme", SettingInput.ReadOnly),
    ThemeDate("defaultThemeSetAt", SettingInput.ReadOnly),
    Appearance("defaultAppearance", SettingInput.ReadOnly),
    AppearanceDate("defaultAppearanceSetAt", SettingInput.ReadOnly),
    Sidebar("defaultSidebarRowLayout", SettingInput.ReadOnly),
    SidebarDate("defaultSidebarRowLayoutSetAt", SettingInput.ReadOnly);

    val sensitive get() = this in setOf(Limits, Secrets, SourceControl, Eas, Simlock, ProjectServer)
    val choices get() = when (this) {
        Icon -> listOf("", "server", "cloud", "linux", "desktop", "laptop", "mac-mini", "mac-studio")
        Unload -> listOf("never", "immediately", "min_2", "min_5", "min_10", "min_15", "hour_1")
        else -> emptyList()
    }
    fun writable(state: ClientState, remove: Boolean = false): Boolean = when (this) {
        Limits -> state.canManageProviders
        Secrets -> state.canManageProviders && (!remove || state.canWriteSettings)
        ProjectServer, RemoveServer -> state.canManageProviders && state.canWriteSettings
        else -> input != SettingInput.ReadOnly && state.canWriteSettings
    }
}

interface AdvancedSettingsRunner {
    suspend fun readAdvanced(environmentId: String, field: HostField, project: String? = null): HostSetting
    suspend fun saveAdvanced(edit: HostEdit): HostSetting
}

private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.need(key: String) = requireNotNull(this[key].str()?.takeIf(String::isNotBlank))
private fun JsonObject.flagValue(key: String) = requireNotNull((this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull)
private fun JsonObject.intValue(key: String, range: IntRange) =
    requireNotNull((this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it in range })
private fun obj(key: String, value: JsonElement) = JsonObject(mapOf(key to value))
private fun JsonObject.entry(id: String) = this[id] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonElement.hasReference(): Boolean = when (this) {
    is JsonObject -> ("provider" in this && "reference" in this) || values.any { it.hasReference() }
    is JsonArray -> any { it.hasReference() }
    else -> false
}

class HostEdit internal constructor(
    internal val base: HostSetting, internal val name: String, internal val value: JsonElement, val removal: Boolean,
) {
    val entryName get() = name
    val field get() = base.field
    fun allowed(state: ClientState): Boolean = field.writable(state, removal) &&
        (!value.hasReference() || state.canManageProviders) &&
        (base.project == null || state.projects.any { it.id == base.project })

    // A full project replacement may carry scripts or a project-owned server which
    // were not visible in the small cleanup form. Check the final payload as well.
    internal fun allowedPatch(state: ClientState, patch: JsonObject): Boolean {
        if (!allowed(state) || (patch.hasReference() && !state.canManageProviders)) return false
        val overrides = patch["projectSettingsOverrides"] as? JsonObject ?: return true
        return overrides.values.all { value ->
            val entry = value as? JsonObject ?: return@all true
            val servers = entry["mcpServers"] as? JsonObject
            ("defaultProjectScripts" !in entry || state.canWriteThreads) &&
                (state.canManageProviders || servers?.values?.none { it is JsonObject && "transport" in it } != false)
        }
    }

    internal fun patch(live: JsonObject): JsonObject {
        val old = base.raw
        val current = base.extract(live)
        check(current != null && current == old) { "Setting changed" }
        val id = base.project
        if (field == HostField.Cleanup && id != null) {
            return projectDefaultsPatch(live, obj(id, obj(field.wire, value)))
        }
        val change = when (field.input) {
            SettingInput.Project -> buildJsonObject {
                put("projectId", requireNotNull(id)); put("name", name)
                if (field == HostField.ProjectServer) put("server", value)
            }
            SettingInput.Entry -> when (field) {
                HostField.Eager -> buildJsonObject { put("name", name); put("eager", value) }
                HostField.Revoke -> JsonArray(listOf(value))
                else -> obj(name, value)
            }
            SettingInput.Device -> {
                val rows = current.jsonArray
                val previous = rows.firstOrNull { it.jsonObject.need("id") == name }
                val replacement = if (removal) null else {
                    val token = when (field) {
                        HostField.Eas -> "accessToken"
                        HostField.Simlock -> "agentToken"
                        else -> null
                    }
                    val saved = token?.let { previous?.jsonObject?.get(it) }
                    if (token != null && saved != null && token !in value.jsonObject)
                        JsonObject(value.jsonObject + (token to saved)) else value
                }
                JsonArray(rows.mapNotNull { if (it == previous) replacement else it } +
                    listOfNotNull(replacement.takeIf { previous == null }))
            }
            SettingInput.ReadOnly -> error("Host-owned field")
            else -> value
        }
        return obj(field.wire, change)
    }

    internal fun confirmed(next: HostSetting): Boolean {
        val actual = next.raw ?: return false
        return when (field) {
            HostField.Revoke -> value !in actual.jsonArray
            HostField.Eager -> (JsonPrimitive(name) in actual.jsonArray) == value.jsonPrimitive.boolean
            HostField.RemoveServer -> name !in actual.jsonObject
            HostField.Migrate -> value.jsonObject.all { (key, v) -> actual.jsonObject[key] == v }
            HostField.Cleanup -> if (value == JsonNull) actual == JsonNull else includes(actual, value)
            else -> when (field.input) {
                SettingInput.Device, SettingInput.Entry, SettingInput.Project -> {
                    val entry = next.entries[name]
                    if (removal) entry == null else entry != null && includes(entry, value, field.sensitive)
                }
                else -> actual == value
            }
        }
    }
    private fun includes(actual: JsonElement, expected: JsonElement, secret: Boolean = false): Boolean =
        if (expected is JsonObject && actual is JsonObject) expected.all { (k, v) ->
            k in actual && (secret && k in setOf("managementKey","accessToken","agentToken","config","tokens","headers","env","oauth") ||
                includes(actual.getValue(k), v, secret))
        } else if (expected is JsonPrimitive && actual is JsonPrimitive &&
            !expected.isString && !actual.isString && expected.doubleOrNull != null && actual.doubleOrNull != null
        ) expected.double == actual.double else expected == actual
}

/** Only one field is retained. Protected entries expose IDs, never their stored values. */
class HostSetting internal constructor(
    internal val environment: String, internal val epoch: Long, val field: HostField,
    internal val project: String?, source: JsonObject,
) {
    internal fun extract(source: JsonObject): JsonElement? {
        if (project != null) {
            val overrides = source["projectSettingsOverrides"] as? JsonObject ?: return null
            val entry = overrides.entry(project)
            return if (field == HostField.Cleanup) entry[field.wire] ?: JsonNull else entry.entry("mcpServers")
        }
        if (field == HostField.Migrate) return JsonObject(source.filterKeys { it == "favorites" || it == "providerModelPreferences" })
        return source[field.readKey]
    }
    internal val raw = extract(source)?.also { item ->
        when (field.input) {
            SettingInput.Seconds -> require(item is JsonPrimitive && !item.isString && item.long >= 0)
            SettingInput.Toggle -> require(item is JsonPrimitive && !item.isString && item.booleanOrNull != null)
            SettingInput.Lines -> require(item is JsonArray && item.all { it.str() != null })
            SettingInput.Choice -> require(item.str() in field.choices || field == HostField.Icon && item == JsonNull)
            SettingInput.Text -> require(item.str() != null)
            else -> Unit
        }
    }
    val available get() = raw != null && (field != HostField.Migrate || raw.jsonObject.values.any { it == JsonNull })
    internal val entries: Map<String, JsonElement> = when {
        raw == null -> emptyMap()
        field.input == SettingInput.Device -> raw.jsonArray.associateBy { it.jsonObject.need("id") }
        field == HostField.Eager -> raw.jsonArray.associate { it.jsonPrimitive.content to JsonPrimitive(true) }
        field == HostField.Revoke -> raw.jsonArray.associateBy { row ->
            listOf("projectId","instanceId","server","tool").joinToString(" · ") { row.jsonObject.need(it) }
        }
        field.input in setOf(SettingInput.Entry, SettingInput.Project) -> raw.jsonObject
        else -> emptyMap()
    }
    val ids get() = entries.keys.sorted()
    fun initial(name: String = ""): String {
        if (raw == null || field == HostField.Migrate) return ""
        val v = if (field.input in setOf(SettingInput.Device, SettingInput.Entry, SettingInput.Project))
            entries[name] ?: return "" else raw
        if (field.sensitive) {
            if (field == HostField.Eas || field == HostField.Simlock)
                return JsonObject(v.jsonObject.filterKeys {
                    it in setOf("label","appId","maxSessionMinutes","idleMinutes","maxConcurrentSessions","gatewayUrl","maxLeases","maxLeaseMinutes")
                }).toString()
            return ""
        }
        return when (field.input) {
            SettingInput.Seconds -> v.jsonPrimitive.long.let { if (it % 1000 == 0L) (it / 1000).toString() else (it / 1000.0).toString() }
            SettingInput.Lines -> v.jsonArray.joinToString("\n") { it.jsonPrimitive.content }
            SettingInput.Device -> JsonObject(v.jsonObject - "id" - "kind").toString()
            else -> v.str() ?: if (v == JsonNull && field == HostField.Icon) "" else v.toString()
        }
    }

    fun prepare(text: String, name: String = "", remove: Boolean = false): HostEdit {
        require(available && field.input != SettingInput.ReadOnly && text.length <= 65536)
        if (field.input in setOf(SettingInput.Device, SettingInput.Entry, SettingInput.Project))
            require(name.isNotBlank() && name == name.trim() && name !in setOf("__proto__", "constructor", "prototype"))
        if (field == HostField.Eager) require(name.matches(Regex("[a-z][a-z0-9_-]{0,47}")))
        if (remove) require(name in entries && (field.input == SettingInput.Device ||
            field in setOf(HostField.Prices, HostField.Aliases, HostField.Limits, HostField.Secrets, HostField.RemoveServer)))
        val value = when {
            remove -> JsonNull
            field == HostField.RemoveServer -> error("Removal only")
            field == HostField.Revoke -> entries.getValue(name)
            field == HostField.Eager || field.input == SettingInput.Toggle -> JsonPrimitive(text.toBooleanStrict())
            field.input == SettingInput.Seconds -> {
                require(text.matches(Regex("[0-9]{1,10}([.][0-9]{1,3})?")))
                JsonPrimitive(text.toBigDecimal().movePointRight(3).longValueExact())
            }
            field.input == SettingInput.Lines -> JsonArray(text.lines().map(String::trim).filter(String::isNotBlank).distinct().map(::JsonPrimitive))
            field.input == SettingInput.Choice -> {
                require(text in field.choices)
                if (text.isEmpty()) JsonNull else JsonPrimitive(text)
            }
            field == HostField.Name -> JsonPrimitive(text.trim().also { require(it.length <= 64) })
            field == HostField.Speech -> JsonPrimitive(text.trim().also { require(it.length <= 160) })
            field == HostField.Acceleration -> JsonPrimitive(text.also {
                require(it == "auto" || it == "cpu" || (it.startsWith("gpu:") && it.length in 5..500))
            })
            field == HostField.Aliases -> JsonPrimitive(text.trim().also { require(it.isNotBlank()) })
            else -> validateStructured(field, name, Json.parseToJsonElement(text), raw)
        }
        return HostEdit(this, name, value, remove)
    }
}

private fun validateStructured(field: HostField, name: String, v: JsonElement, raw: JsonElement?): JsonElement {
    when (field) {
        HostField.Prices -> {
            val keys = listOf("inputCostPerMillionTokens","outputCostPerMillionTokens","cacheReadCostPerMillionTokens","cacheWriteCostPerMillionTokens")
            require(v.jsonObject.keys.containsAll(keys.take(2)))
            v.jsonObject.forEach { (k, n) -> require(k in keys && !n.jsonPrimitive.isString && n.jsonPrimitive.double.let { it.isFinite() && it >= 0 }) }
        }
        HostField.Dictionary -> {
            require(v.jsonArray.size <= 100)
            val seen = mutableSetOf<String>()
            v.jsonArray.forEach { word ->
                val aliases = word.jsonObject.getValue("aliases").jsonArray
                require(aliases.size <= 8)
                for (s in aliases.map { requireNotNull(it.str()) } + word.jsonObject.need("term"))
                    require(s.length in 1..50 && s.isNotBlank() && seen.add(Normalizer.normalize(s.trim(), Normalizer.Form.NFC).lowercase()))
            }
        }
        HostField.Snooze -> {
            require(v.jsonArray.size <= 8)
            v.jsonArray.forEach { item -> with(item.jsonObject) {
                when (need("kind")) {
                    "after" -> intValue("minutes", 1..43200)
                    "at" -> {
                        require(need("day") in "today tomorrow monday tuesday wednesday thursday friday saturday sunday".split(" "))
                        require(need("time").matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")))
                    }
                    else -> error("Invalid preset")
                }
            } }
        }
        HostField.Cleanup -> if (v != JsonNull) {
            val mode = v.jsonObject.need("mode")
            require(mode == "off" || mode == "custom")
            if (mode == "custom") v.jsonObject.getValue("rules").jsonObject.forEach { (k, n) ->
                when (k) {
                    "worktreeKeepWhen" -> require(n.str() in setOf("any-local-files","uncommitted-changes","tracked-changes"))
                    "worktreeAfterDays", "worktreeSettledAfterDays" -> if (n != JsonNull)
                        obj(k,n).intValue(k, (if (k == "worktreeAfterDays") 1 else 0)..3650)
                    "worktreeOnMerge","worktreeOnDelete","worktreeUnchanged" -> obj(k,n).flagValue(k)
                    else -> error("Unknown cleanup rule")
                }
            }
        }
        HostField.PostProcess -> if (v != JsonNull) { v.jsonObject.need("instanceId"); v.jsonObject.need("model") }
        HostField.Limits -> {
            require(v.jsonObject.need("kind") in setOf("cliproxy", "http"))
            require(ServerTools.validEndpoint(v.jsonObject.need("url")) != null)
            if (name in raw!!.jsonObject) require("managementKey" in v.jsonObject)
        }
        HostField.Secrets -> {
            val slug = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}")
            require(name.matches(slug) && v.jsonObject.need("kind").matches(slug))
            require(v.jsonObject.need("label").length <= 64)
        }
        HostField.SourceControl -> require(v.jsonObject.isNotEmpty())
        HostField.Ssh, HostField.Eas, HostField.Simlock -> {
            require(name != "local" && name.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_-]*")))
            val kind = when (field) {
                HostField.Ssh -> "ssh"
                HostField.Eas -> "eas"
                else -> "simlock"
            }
            v.jsonObject.need("label")
            if (field == HostField.Ssh) require(v.jsonObject.need("target").let { !it.startsWith("-") && it.none(Char::isWhitespace) })
            if ("port" in v.jsonObject) v.jsonObject.intValue("port",1..65535)
            if (field == HostField.Eas) {
                val idle = if ("idleMinutes" in v.jsonObject) v.jsonObject.intValue("idleMinutes",1..60) else 10
                val limit = if ("maxSessionMinutes" in v.jsonObject) v.jsonObject.intValue("maxSessionMinutes",1..115) else 30
                require(idle < limit)
                if ("maxConcurrentSessions" in v.jsonObject) v.jsonObject.intValue("maxConcurrentSessions",1..20)
            }
            if (field == HostField.Simlock) {
                val url = v.jsonObject.need("gatewayUrl")
                require(ServerTools.validEndpoint(url) != null && java.net.URI.create(url).path in listOf("", "/"))
                if ("maxLeases" in v.jsonObject) v.jsonObject.intValue("maxLeases",1..20)
                if ("maxLeaseMinutes" in v.jsonObject) v.jsonObject.intValue("maxLeaseMinutes",5..240)
            }
            return buildJsonObject { v.jsonObject.forEach { (key, value) -> put(key, value) }; put("id",name); put("kind",kind) }
        }
        HostField.ProjectServer -> {
            require(name.matches(Regex("[a-z][a-z0-9_-]{0,47}")) && name !in setOf("t3-code","t3-code-direct"))
            v.jsonObject.flagValue("enabled")
            require(v.jsonObject.keys.all { it in setOf("enabled","transport","eager") })
            if ("eager" in v.jsonObject) v.jsonObject.flagValue("eager")
            v.jsonObject["transport"]?.jsonObject?.let {
                when (it.need("type")) {
                    "stdio" -> it.need("command")
                    "http" -> require(ServerTools.validEndpoint(it.need("url")) != null)
                    else -> error("Unsupported transport")
                }
            }
        }
        HostField.Migrate -> {
            require(v.jsonObject.isNotEmpty())
            v.jsonObject.forEach { (k, data) ->
                require(raw?.jsonObject?.get(k) == JsonNull)
                if (k == "favorites") data.jsonArray.forEach { it.jsonObject.need("provider"); it.jsonObject.need("model") }
                else require(k == "providerModelPreferences" && data is JsonObject)
            }
        }
        else -> error("Unexpected structured input")
    }
    return v
}
