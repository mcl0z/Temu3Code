package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.serialization.json.*

// Adapted from T3 Code threadDevicePreviews / mobile preview state (MIT).
internal fun browserScreens(value: JsonObject, threadId: String, interactive: Boolean): List<ScreenTarget.Browser> =
    allBrowserScreens(value, interactive).filter { it.threadId == threadId }

internal fun allBrowserScreens(value: JsonObject, interactive: Boolean): List<ScreenTarget.Browser> =
    value.objects("sessions").filter { it.string("threadId").isNotBlank() && it.string("runtime") == "server" && it.string("tabId").isNotBlank() }.map {
        val nav = it.obj("navStatus")
        ScreenTarget.Browser(
            threadId = it.string("threadId"),
            tabId = it.string("tabId"),
            title = nav.string("title").ifBlank { "Browser" },
            url = nav.string("url"),
            interactive = interactive,
            navState = nav.string("_tag"),
        )
    }

internal fun deviceScreens(value: JsonObject, threadId: String): List<ScreenTarget.Device> =
    allDeviceScreens(value).filter { it.threadId == threadId }

internal fun allDeviceScreens(value: JsonObject): List<ScreenTarget.Device> {
    val hosts = value.objects("hosts") + value.objects("easHosts") + value.objects("simlockHosts")
    return value.objects("sessions").filter { it.string("threadId").isNotBlank() && it.string("hostId").isNotBlank() && it.string("deviceId").isNotBlank() && it.string("platform") in setOf("android", "ios") }.map { session ->
        val device = value.objects("devices").firstOrNull { it.string("hostId") == session.string("hostId") && it.string("id") == session.string("deviceId") }
        ScreenTarget.Device(session.string("threadId"), session.string("hostId"), session.string("deviceId"), session.string("platform"),
            device?.string("name")?.ifBlank { null } ?: if (session.string("platform") == "ios") "iOS Simulator" else "Android Emulator",
            hosts.firstOrNull { it.string("id") == session.string("hostId") }?.string("kind") == "simlock")
    }
}

internal fun screenBasePath(target: ScreenTarget): String = when (target) {
    is ScreenTarget.Browser -> "/api/preview-stream"
    is ScreenTarget.Device -> "/api/device-hub"
}

/**
 * Rechecks the saved URL policy and exact media roots before a WebView receives credentials. The root may be the
 * saved `baseUrl` or one of the environment's own learned routes (a connection may run over any of them).
 */
fun validateScreenAccess(access: ScreenAccess, environment: SavedEnvironment): Boolean = runCatching {
    val target = access.target
    val roots = (listOf(environment.baseUrl) + environment.routes.filter { it.kind != RouteKind.Ssh }.map { it.baseUrl }).mapNotNull { base ->
        runCatching { validatedEnvironmentUrl(base, environment.allowInsecureHttp).resolve(screenBasePath(access.target))!!.toString().removeSuffix("/") }.getOrNull()
    }
    access.environmentId == environment.id && !access.credentials && access.httpBase in roots &&
        access.wsBase == access.httpBase.replaceFirst("http", "ws") &&
        !access.query["wsTicket"].isNullOrBlank() &&
        access.query.keys == (if (target is ScreenTarget.Device) setOf("wsTicket", "hostId") else setOf("wsTicket")) &&
        (target !is ScreenTarget.Device || access.query["hostId"] == target.hostId)
}.getOrDefault(false)

internal fun sameScreenTarget(first: ScreenTarget, second: ScreenTarget): Boolean = when {
    first is ScreenTarget.Browser && second is ScreenTarget.Browser -> first.threadId == second.threadId && first.tabId == second.tabId
    first is ScreenTarget.Device && second is ScreenTarget.Device -> first.threadId == second.threadId && first.hostId == second.hostId && first.deviceId == second.deviceId && first.platform == second.platform
    else -> false
}

/** Null means a process epoch changed: only a fresh list can establish the new baseline. */
internal fun applyPreviewScreenEvent(value: JsonObject, event: JsonObject): JsonObject? {
    val epoch = value.string("serverEpoch")
    if (epoch.isBlank()) return value
    if (epoch != event.string("serverEpoch")) return null
    val revision = (value["revision"] as? JsonPrimitive)?.longOrNull ?: -1
    val incoming = (event["revision"] as? JsonPrimitive)?.longOrNull ?: return value
    if (incoming <= revision) return value
    val sessions = value.objects("sessions").toMutableList()
    val eventTabId = event.string("tabId")
    val eventThreadId = event.string("threadId")
    val index = sessions.indexOfFirst {
        it.string("tabId") == eventTabId && (eventThreadId.isBlank() || it.string("threadId") == eventThreadId)
    }
    when (event.string("type")) {
        "closed" -> if (index >= 0) sessions.removeAt(index)
        "opened", "navigated", "resized", "loading", "navigating", "updated" -> {
            val snapshot = event["snapshot"] as? JsonObject ?: return value
            if (index < 0) sessions.add(snapshot) else sessions[index] = snapshot
        }
        "failed" -> if (index >= 0) sessions[index] = JsonObject(sessions[index] + ("navStatus" to buildJsonObject {
            put("_tag", "LoadFailed"); listOf("url", "title", "code", "description").forEach { key -> event[key]?.let { put(key, it) } }
        }))
        else -> return value
    }
    return JsonObject(value + mapOf("revision" to JsonPrimitive(incoming), "sessions" to JsonArray(sessions)))
}
