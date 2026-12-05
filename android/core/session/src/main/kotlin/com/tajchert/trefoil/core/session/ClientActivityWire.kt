package com.tajchert.trefoil.core.session

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import java.time.temporal.ChronoUnit

/* `server.reportClientActivity` from T3 Code `packages/contracts/src/background.ts` and the mobile reporter
 * `apps/mobile/src/connection/background-activity.ts` (MIT). Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */

/** T3 mobile `REPORT_INTERVAL_MS`: a foreground app renews its lease this often. */
internal const val CLIENT_ACTIVITY_INTERVAL_MS = 25_000L
/** T3 mobile `REPORT_TIMEOUT_MS`: shorter than the interval, so a report that never settles cannot hold up the next one. */
internal const val CLIENT_ACTIVITY_TIMEOUT_MS = 15_000L
/** T3 mobile `LEASE_TTL_MS`. */
internal const val CLIENT_ACTIVITY_TTL_MS = 45_000L
/** T3 mobile debounces report requests (foreground changes, connections) by this. */
internal const val CLIENT_ACTIVITY_DEBOUNCE_MS = 250L
/** T3 `ClientActivityReportInput.clientId` limit. */
internal const val CLIENT_ACTIVITY_ID_MAX = 128

/**
 * T3 `ClientActivityReportInput` for this phone: `clientKind: "mobile"`, `visible`/`focused`/`recentlyInteracted` all equal to
 * [foreground] (as T3 mobile), `appState` `active` or `background`, the baseline `provider-status` scope only (Trefoil holds no
 * diagnostics or VCS-status subscriptions), a 45 s lease and [observedAt] in UTC milliseconds.
 */
internal fun clientActivityPayload(environmentId: String?, clientId: String, foreground: Boolean, observedAt: Instant): JsonObject = buildJsonObject {
    environmentId?.takeIf { it.isNotBlank() }?.let { put("environmentId", it) }
    put("clientId", clientId)
    put("clientKind", "mobile")
    put("visible", foreground)
    put("focused", foreground)
    put("recentlyInteracted", foreground)
    put("appState", if (foreground) "active" else "background")
    putJsonArray("scopes") { addJsonObject { put("type", "provider-status") } }
    put("ttlMs", CLIENT_ACTIVITY_TTL_MS)
    put("observedAt", observedAt.truncatedTo(ChronoUnit.MILLIS).toString())
}

/** A client id `server.reportClientActivity` accepts: trimmed, non-empty, at most 128 characters. */
fun clientActivityIdValid(clientId: String): Boolean = clientId.isNotBlank() && clientId == clientId.trim() && clientId.length <= CLIENT_ACTIVITY_ID_MAX
