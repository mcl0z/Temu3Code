// T3 Code server RPC contracts (MIT, see licenses/T3-Code-MIT.txt), revision 42c1d0ab.
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import kotlinx.serialization.json.*
import java.net.URI

interface ServerToolRunner {
    fun pendingLogin(environmentId: String, instance: String): PendingLogin? = null
    suspend fun <T> runTool(environmentId: String, tool: ServerTool<T>): T
}

internal enum class ToolScope { Read, Diagnostics, Retry, Settings, Secrets, Manage, Operate, Maintain, Desktop }

/** Only the factories below define RPC names, allowed fields and result projections. */
class ServerTool<T> internal constructor(
    internal val method: String,
    internal val scope: ToolScope,
    internal val payload: JsonObject = JsonObject(emptyMap()),
    internal val write: Boolean = false,
    internal val decode: (JsonElement) -> T,
) {
    internal fun allowed(state: ClientState, host: ServerMaintenance?): Boolean {
        val maintain = host != null && host.environmentId == state.environment?.id && host.canMaintain
        val permission = when (scope) {
            ToolScope.Read -> true
            ToolScope.Diagnostics -> state.canReadUsage
            ToolScope.Retry -> maintain && state.canReadUsage
            ToolScope.Settings -> state.canWriteSettings
            ToolScope.Secrets -> state.canWriteSettings && state.canManageProviders
            ToolScope.Manage -> state.canManageProviders
            ToolScope.Operate -> state.canWriteThreads
            ToolScope.Maintain -> maintain
            ToolScope.Desktop -> maintain && host?.desktopAppUpdate == true && host.updatesManagedBy == null &&
                host.selfUpdate == ServerSelfUpdateKind.DesktopManaged
        }
        val project = payload.text("projectId")
        val instance = payload.text("instanceId")
        return permission && (project == null || state.projects.any { it.id == project }) &&
            (instance == null || state.providers.any { it.instanceId == instance })
    }
}

private fun JsonObject.text(k: String) = (get(k) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.required(k: String) = requireNotNull(text(k)?.takeIf(String::isNotBlank))
private fun JsonObject.number(k: String) = getValue(k).jsonPrimitive.long.also { require(it >= 0) }
private fun JsonObject.resultFlag(k: String) = getValue(k).jsonPrimitive.boolean
private fun fields(vararg pairs: Pair<String, String?>) = buildJsonObject {
    for ((k,v) in pairs) if (v != null) put(k,v)
}
private fun endpoint(url: String, login: Boolean = false): String {
    val uri = URI.create(url)
    require(login || uri.rawQuery == null)
    require(uri.scheme in listOf("https","http") && uri.host != null && uri.userInfo == null && uri.fragment == null)
    return url
}

data class ResourceSummary(val samples: Long, val cpuPeak: Double?, val memoryPeak: Long?, val buckets: Int)
data class YearSummary(val threads: Int, val prompts: Int, val turns: Int, val tasks: Int, val models: Int)
data class ProcessTarget(val pid: Long, val started: Long, val name: String, val bytes: Long)
data class AcpAgent(val id: String, val name: String, val version: String, val distribution: String, val integrity: String)
data class AcpSession(val id: String, val title: String?, val imported: Boolean, val linked: Boolean = imported)
data class AcpPage(val rows: List<AcpSession>, val cursor: String?, val canImport: Boolean, val canDelete: Boolean)
data class AcpProvider(val id: String, val protocols: List<String>, val required: Boolean, val active: Boolean)
data class TierStatus(val configured: String, val effective: String)
class StagedDesktop internal constructor(val version: String, internal val token: String)
class PendingLogin internal constructor(val instance: String, val url: String, internal val id: String)

object ServerTools {
    fun probe() = ServerTool("server.probe", ToolScope.Read) { it.jsonObject.text("serverTime") }
    fun history(process: Boolean, minutes: Int): ServerTool<ResourceSummary> {
        require(minutes in setOf(15,60,360))
        return ServerTool(if (process) "server.getProcessResourceHistory" else "server.getResourceTelemetryHistory",
            ToolScope.Diagnostics, buildJsonObject { put("windowMs",minutes*60000); put("bucketMs",minutes*1000) }) {
            val obj = it.jsonObject
            check((obj["error"] as? JsonObject)?.text("_tag") != "Some")
            val buckets = obj.getValue("buckets").jsonArray
            ResourceSummary(obj.number("retainedSampleCount"), buckets.maxOfOrNull { b -> b.jsonObject.getValue("maxCpuPercent").jsonPrimitive.double },
                buckets.maxOfOrNull { b -> b.jsonObject.number("maxRssBytes") }, buckets.size)
        }
    }
    fun wrapped() = ServerTool("server.getWrappedHistory", ToolScope.Diagnostics) {
        fun count(k: String) = it.jsonObject.getValue(k).jsonArray.size
        YearSummary(count("threads"),count("prompts"),count("turns"),count("tasks"),count("models"))
    }
    fun retry() = ServerTool("server.retryResourceTelemetry", ToolScope.Retry, write = true) { it.jsonObject.resultFlag("accepted") }
    fun processes() = ServerTool("server.getProcessDiagnostics", ToolScope.Diagnostics) {
        val root = it.jsonObject.number("serverPid")
        it.jsonObject.getValue("processes").jsonArray.mapNotNull { row ->
            val p = row.jsonObject
            val pid = p.number("pid")
            if (pid == root || pid <= 1 || p.number("depth") == 0L) null
            else ProcessTarget(pid,p.number("startTimeMs"),p.text("name").orEmpty().take(96),p.number("rssBytes"))
        }.sortedByDescending { p -> p.bytes }
    }
    fun signal(target: ProcessTarget, force: Boolean): ServerTool<Boolean> {
        require(target.pid > 1 && target.started > 0)
        val signal = if (force) "SIGKILL" else "SIGINT"
        return ServerTool("server.signalProcess", ToolScope.Maintain, buildJsonObject {
            put("pid",target.pid); put("startTimeMs",target.started); put("signal",signal)
        }, true) { it.jsonObject.run { number("pid") == target.pid && text("signal") == signal && resultFlag("signaled") } }
    }
    fun telemetry(tier: String): ServerTool<TierStatus> {
        require(tier in setOf("off","minimal","full"))
        return ServerTool("server.setTelemetryTier", ToolScope.Settings, buildJsonObject {
            put("tier",tier); put("raise",tier != "off")
        },true) { TierStatus(it.jsonObject.required("configuredTier"),it.jsonObject.required("effectiveTier")) }
    }
    fun validEndpoint(url: String): String? = try { endpoint(url) } catch (_: IllegalArgumentException) { null }

    fun checkEndpoint(signal: String, url: String): ServerTool<String> {
        require(signal in setOf("traces","metrics","logs"))
        return ServerTool("server.checkOtlpEndpoint", ToolScope.Settings, fields("signal" to signal,"url" to endpoint(url))) {
            it.jsonObject.required("_tag").also { tag -> require(tag in setOf("Accepted","Rejected","Unreachable")) }
        }
    }
    fun checkSecret(provider: String, reference: String): ServerTool<Boolean> {
        require(provider.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}")) && reference.isNotBlank() && reference.length <= 1024 && reference.none { it == '\n' || it == '\r' })
        return ServerTool("server.checkSecretSource", ToolScope.Secrets, buildJsonObject {
            put("source",fields("provider" to provider,"reference" to reference))
        }) { it.jsonObject.required("_tag") == "Resolved" }
    }
    fun triage(desktop: Boolean) = ServerTool("server.prepareTriage",ToolScope.Operate,buildJsonObject {
        put("client",fields("label" to if (desktop) "Temu3Code Desktop" else "Temu3Code Android"))
    },true) { it.jsonObject.required("prompt") }
    fun desktopError(tag: String): ServerTool<Boolean> {
        require(tag.matches(Regex("[A-Za-z_][A-Za-z0-9_.]{0,63}")))
        return ServerTool("server.reportClientError",ToolScope.Read,
            fields("runtime" to "desktop","source" to "window.error","errorTag" to tag), true) { it.jsonPrimitive.boolean }
    }
    fun binding(command: String, key: String, condition: String, remove: Boolean): ServerTool<Int> {
        require(command.isNotBlank() && key.isNotBlank() && key.length <= 64 && condition.length <= 256)
        return ServerTool(if (remove) "server.removeKeybinding" else "server.upsertKeybinding", ToolScope.Settings,
            fields("command" to command,"key" to key,"when" to condition.takeIf(String::isNotBlank)),true) {
            it.jsonObject.getValue("issues").jsonArray.size
        }
    }
    fun stage(version: String): ServerTool<StagedDesktop> {
        require(exactT3Version(version))
        return ServerTool("server.updateServer",ToolScope.Desktop,buildJsonObject {
            put("targetVersion",version); put("stageOnly",true)
        },true) {
            check(it.jsonObject.text("method") == "desktop-app" && it.jsonObject.text("targetVersion") == version)
            StagedDesktop(version,it.jsonObject.required("desktopUpdateToken"))
        }
    }
    fun commit(stage: StagedDesktop) = ServerTool("server.commitDesktopUpdate",ToolScope.Desktop,
        fields("requestId" to stage.token),true) { it.jsonObject.required("targetVersion") == stage.version }

    fun search(query: String): ServerTool<List<AcpAgent>> {
        require(query.length <= 120)
        return ServerTool("server.searchAcpRegistry",ToolScope.Read,buildJsonObject { put("query",query); put("limit",40) }) {
            it.jsonObject.getValue("agents").jsonArray.map { row -> row.jsonObject.run {
                AcpAgent(required("id"),required("name"),required("version"),required("distribution"),required("integrity"))
            } }
        }
    }
    fun prepare(agent: AcpAgent) = ServerTool("server.prepareAcpRegistryAgent",ToolScope.Manage,
        fields("agentId" to agent.id),true) { it.jsonObject.run { check(resultFlag("prepared") && text("agentId") == agent.id); required("version") } }
    fun uninstall(agent: AcpAgent) = ServerTool("server.uninstallAcpRegistryManagedBinary",ToolScope.Manage,
        fields("agentId" to agent.id),true) { it.jsonObject.run { text("agentId") == agent.id && resultFlag("removed") } }
    fun logout(instance: String) = ServerTool("server.logoutAcpRegistry",ToolScope.Manage,
        fields("instanceId" to instance),true) { it.jsonObject.resultFlag("loggedOut") }
    fun accept(login: PendingLogin) = ServerTool("server.acceptAcpRegistryUrlAuth",ToolScope.Manage,
        fields("instanceId" to login.instance,"elicitationId" to login.id),true) { it.jsonObject.resultFlag("accepted") }
    internal fun login(instance: String, providers: List<JsonObject>): PendingLogin? {
        val provider = providers.firstOrNull { it.text("instanceId") == instance } ?: return null
        val auth = provider["auth"] as? JsonObject ?: return null
        val action = auth["action"] as? JsonObject ?: return null
        val url = action.text("url") ?: return null
        if (!url.startsWith("https://") || runCatching { endpoint(url, login = true) }.isFailure) return null
        return PendingLogin(instance,url,action.text("elicitationId") ?: return null)
    }
    fun sessions(instance: String, project: String, cursor: String?) = ServerTool("server.listAcpRegistrySessions",ToolScope.Read,
        fields("instanceId" to instance,"projectId" to project,"cursor" to cursor)) {
        val obj = it.jsonObject
        val rows = obj.getValue("sessions").jsonArray.map { row -> row.jsonObject.run {
            AcpSession(required("sessionId"),text("title"),text("importedThreadId") != null && this["nativeHistoryPending"] != JsonPrimitive(true),text("importedThreadId") != null)
        } }
        AcpPage(rows,obj.text("longNextCursor") ?: obj.text("nextCursor"),obj.resultFlag("canLoad") || obj.resultFlag("canResume"),obj.resultFlag("canDelete"))
    }
    fun importSession(instance: String, project: String, session: AcpSession) = ServerTool("server.importAcpRegistrySession",ToolScope.Operate,
        fields("instanceId" to instance,"projectId" to project,"sessionId" to session.id,"title" to session.title?.trim()?.takeIf(String::isNotEmpty)),true) {
        it.jsonObject.required("threadId")
    }
    fun deleteSession(instance: String, project: String, session: AcpSession): ServerTool<Boolean> {
        require(!session.linked && !session.imported)
        return ServerTool("server.deleteAcpRegistrySession",ToolScope.Operate,
        fields("instanceId" to instance,"projectId" to project,"sessionId" to session.id),true) { it.jsonObject.resultFlag("deleted") }
    }
    fun providers(instance: String, project: String) = ServerTool("server.listAcpRegistryProviders",ToolScope.Read,
        fields("instanceId" to instance,"projectId" to project)) {
        it.jsonObject.getValue("providers").jsonArray.map { row -> row.jsonObject.run {
            AcpProvider(required("providerId"),getValue("supported").jsonArray.map { v -> v.jsonPrimitive.content },
                resultFlag("required"),this["current"] is JsonObject)
        } }
    }
    fun configure(instance: String, project: String, provider: AcpProvider, protocol: String, url: String, bearer: String): ServerTool<Boolean> {
        require(protocol in provider.protocols && url.length <= 2048 && bearer.length <= 8185 && bearer.none(Char::isISOControl))
        require(bearer.isEmpty() || url.startsWith("https://"))
        return ServerTool("server.setAcpRegistryProvider",ToolScope.Manage,buildJsonObject {
            put("instanceId",instance); put("projectId",project); put("providerId",provider.id)
            put("apiType",protocol); put("baseUrl",endpoint(url))
            if (bearer.isNotBlank()) put("headers",fields("Authorization" to "Bearer $bearer"))
        },true) { it.jsonObject.resultFlag("configured") }
    }
    fun disable(instance: String, project: String, provider: AcpProvider) = ServerTool("server.disableAcpRegistryProvider",ToolScope.Manage,
        fields("instanceId" to instance,"projectId" to project,"providerId" to provider.id),true) { it.jsonObject.resultFlag("disabled") }
}
