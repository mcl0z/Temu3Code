package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.AccessTokenType
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.protocol.EffectRpc
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The host definitely refused to renew (session expired or revoked, key not bound): auth-definite, pair again. */
class TokenRenewalRejected(val credentialFailureReason: String? = null) : IllegalStateException(credentialFailureMessage(credentialFailureReason))

/**
 * What to tell the user for a rejected credential (T3 `EnvironmentAuthInvalidError.credentialFailureReason`,
 * `session_expired` | `session_revoked`). Absent or unknown values (a newer server) keep the generic text.
 */
fun credentialFailureMessage(reason: String?): String = when (reason) {
    "session_expired" -> "Session expired; pair again."
    "session_revoked" -> "This device was revoked; pair again."
    else -> "This device's sign-in expired or was revoked; pair again."
}

/** `credentialFailureReason` of an `invalid_credential` auth rejection body, or null. */
fun credentialFailureReason(body: JsonObject?): String? {
    if ((body?.get("reason") as? JsonPrimitive)?.takeIf { it.isString }?.content != "invalid_credential") return null
    return (body["credentialFailureReason"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}

/** Renewal did not reach a definite answer (network, timeout, server error): keep the session and try again later. */
class TokenRenewalUnavailable(cause: Throwable? = null, message: String = "Could not renew this device's sign-in. Check the network and try again.") :
    IllegalStateException(message, cause)

/** A DPoP proof refused again after its one retry (`replay` or `time_window`): the device clock, not the sign-in. */
const val DPOP_PROOF_REFUSED = "The server did not accept this device's sign-in proof. Check the phone's date and time, then try again."

/** The token fields of [renewed] on this saved environment; routes, name and SSH settings stay this copy's. */
fun SavedEnvironment.withTokenOf(renewed: SavedEnvironment): SavedEnvironment =
    copy(accessToken = renewed.accessToken, tokenType = renewed.tokenType, accessTokenExpiresAtMillis = renewed.accessTokenExpiresAtMillis)

/**
 * Renews DPoP sessions from a plain pairing link (T3 `EnvironmentAuth.renewAccessToken`): `POST /oauth/token` token
 * exchange with the current access token, even an expired one, as `subject_token` of the access-token type, a proof from
 * the same key and no scope. Each renewal moves the session's expiry 30 days out and returns a fresh 1-hour token for the
 * same session, so live sockets keep their session and earlier tokens of it stay renewable.
 *
 * Renewals of one environment are serialized: a caller that waited behind another's renewal reuses its result instead of
 * renewing again. [onRenewed] persists a renewal (encrypted vault); `replaces` holds the earlier tokens of the same
 * session, so a store only overwrites a token of that session, never one from a newer pairing. Persisting happens after
 * the renewal lock is released, so a slow store never holds up the next renewal, and stores of one environment are
 * serialized newest-wins: a slower store of an older token never lands after a newer one. `replaces` reaches back to
 * the last token confirmed stored, however many renewals happened meanwhile, so the stored token is always among them.
 * [storeRenewed], when given, says whether the store holds the token afterwards (written, or already there); a store
 * that is not confirmed keeps the whole chain for the next one. Bearer environments are returned unchanged.
 */
class EnvironmentTokenRenewer(
    dpopKey: (() -> DpopKey)? = null,
    http: OkHttpClient = OkHttpClient(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val onRenewed: suspend (renewed: SavedEnvironment, replaces: Set<String>) -> Unit = { _, _ -> },
    timeoutMillis: Long = 15_000,
    /** Like [onRenewed], returning whether the store now holds the renewed token; replaces [onRenewed] when given. */
    storeRenewed: (suspend (renewed: SavedEnvironment, replaces: Set<String>) -> Boolean)? = null,
) {
    private val storeRenewed: suspend (SavedEnvironment, Set<String>) -> Boolean = storeRenewed ?: { renewed, replaces -> onRenewed(renewed, replaces); true }
    /** Proof and header builder; shared with the clients so a learned server clock offset serves every request. */
    val authorizer = EnvironmentAuthorizer(dpopKey, clockMillis)
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS).build()
    /**
     * [serial] orders renewals across the process; [replaces] holds the session's recent earlier tokens plus this one;
     * [sinceStored] every token of the session from the last one confirmed stored up to this one, in order.
     */
    private class Latest(
        val environment: SavedEnvironment,
        val replaces: Set<String>,
        val serial: Long,
        val sinceStored: List<String>,
        val forgetGeneration: Long,
    ) {
        fun holds(token: String) = token in replaces || token in sinceStored
    }
    private val stateLock = Any()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val latest = HashMap<String, Latest>()
    private val forgetGenerations = HashMap<String, Long>()
    private val serials = AtomicLong()
    /** Serializes [onRenewed] per environment, apart from [locks]. */
    private val storeLocks = ConcurrentHashMap<String, Mutex>()
    /** Serial of the newest renewal stored per environment. */
    private val stored = HashMap<String, Long>()
    /** When a renewal last failed without a definite answer (and against which base URL / monotonic sequence). */
    private class FailedAttempt(val atMillis: Long, val base: HttpUrl, val seq: Long)
    private val failedAt = HashMap<String, FailedAttempt>()
    private val failureSeqs = AtomicLong()

    /** The newest token known for [environment]'s session: a renewal made through any caller, or [environment] itself. */
    fun current(environment: SavedEnvironment): SavedEnvironment = synchronized(stateLock) {
        currentLocked(environment)
    }

    private fun currentLocked(environment: SavedEnvironment): SavedEnvironment =
        latest[environment.id]?.takeIf { it.holds(environment.accessToken) }?.let { environment.withTokenOf(it.environment) } ?: environment

    /** True for a DPoP token within [RENEW_BEFORE_EXPIRY_MS] of its expiry (or past it). An unknown expiry renews only on rejection. */
    fun renewalDue(environment: SavedEnvironment, now: Long = clockMillis()): Boolean =
        environment.tokenType == AccessTokenType.DPoP && environment.accessTokenExpiresAtMillis?.let { it - RENEW_BEFORE_EXPIRY_MS <= now } == true

    fun isExpired(environment: SavedEnvironment): Boolean = environment.accessTokenExpiresAtMillis?.let { it <= clockMillis() } == true

    /** Drops what this renewer knows of [environmentId]'s session (forgotten or paired again). */
    fun forget(environmentId: String) {
        synchronized(stateLock) {
            forgetGenerations[environmentId] = (forgetGenerations[environmentId] ?: 0L) + 1L
            latest.remove(environmentId)
            failedAt.remove(environmentId)
            stored.remove(environmentId)
        }
        locks[environmentId]?.let { if (!it.isLocked) locks.remove(environmentId, it) }
        storeLocks[environmentId]?.let { if (!it.isLocked) storeLocks.remove(environmentId, it) }
    }

    /**
     * A usable token for [environment], renewing at [base] (an identity-verified route) when it is due, or when
     * [rejectedToken] is still the newest token (the host refused it). Throws [TokenRenewalRejected],
     * [TokenRenewalUnavailable] or [DpopKeyUnavailable].
     */
    suspend fun fresh(environment: SavedEnvironment, base: HttpUrl, rejectedToken: String? = null): SavedEnvironment {
        if (environment.tokenType != AccessTokenType.DPoP) return environment
        var adopted: Latest? = null
        // Snapshot the latest failure seq BEFORE waiting on the per-environment mutex so concurrent callers
        // queued behind an in-flight timeout share its failure immediately, while subsequent sequential retries
        // (arriving after the failed call has finished) always make a fresh attempt.
        val seenFailureSeq = synchronized(stateLock) { failedAt[environment.id]?.seq ?: 0L }
        val result = locks.getOrPut(environment.id) { Mutex() }.withLock {
            val now = clockMillis()
            val (current, gen, decision) = synchronized(stateLock) {
                val cur = currentLocked(environment)
                val forgetGen = forgetGenerations[environment.id] ?: 0L
                val lastFailure = failedAt[environment.id]
                val failedWhileQueued = lastFailure != null && lastFailure.seq > seenFailureSeq && lastFailure.base == base
                val action = if (cur.accessToken != rejectedToken) {
                    if (!renewalDue(cur, now)) {
                        1 // return current
                    } else if (!isExpired(cur) && lastFailure != null && now - lastFailure.atMillis in 0 until RETRY_AFTER_MS) {
                        1 // return current (unexpired cooldown)
                    } else if (isExpired(cur) && failedWhileQueued) {
                        2 // fast-fail concurrent callers that were already queued behind the failed in-flight attempt
                    } else {
                        0 // proceed to renew
                    }
                } else if (failedWhileQueued) {
                    2
                } else {
                    0
                }
                Triple(cur, forgetGen, action)
            }
            if (decision == 1) return@withLock current
            if (decision == 2) throw TokenRenewalUnavailable()
            val renewed = try {
                current.withTokenOf(renew(current, base))
            } catch (error: TokenRenewalUnavailable) {
                synchronized(stateLock) {
                    if ((forgetGenerations[environment.id] ?: 0L) == gen) {
                        failedAt[environment.id] = FailedAttempt(clockMillis(), base, failureSeqs.incrementAndGet())
                    }
                }
                throw error
            }
            adopted = synchronized(stateLock) {
                if ((forgetGenerations[environment.id] ?: 0L) != gen) {
                    null
                } else {
                    failedAt.remove(environment.id)
                    val previous = latest[environment.id]?.takeIf { it.holds(environment.accessToken) }
                    val chain = (previous?.replaces.orEmpty() + environment.accessToken + current.accessToken).toList().takeLast(MAX_CHAIN).toSet()
                    val sinceStored = (previous?.sinceStored.orEmpty() + environment.accessToken + current.accessToken + renewed.accessToken).distinct()
                    // Adopted before the lock is released: every later caller sees this token, whether or not it is stored yet.
                    Latest(renewed, chain + renewed.accessToken, serials.incrementAndGet(), sinceStored, gen).also { latest[environment.id] = it }
                }
            }
            renewed
        }
        // No suspension point since the lock was released, so even a caller cancelled right after [renew] reaches [store].
        adopted?.let { store(environment.id, it) }
        return result
    }

    /**
     * Persists [renewal] or a newer renewal of the same session adopted meanwhile, unless a newer one is already stored.
     * The host already moved the session, so this runs to completion even for a cancelled caller.
     */
    private suspend fun store(environmentId: String, renewal: Latest) = withContext(NonCancellable) {
        storeLocks.getOrPut(environmentId) { Mutex() }.withLock {
            val newest = synchronized(stateLock) {
                if ((forgetGenerations[environmentId] ?: 0L) != renewal.forgetGeneration) {
                    null
                } else {
                    val candidate = latest[environmentId]
                        ?.takeIf { it.forgetGeneration == renewal.forgetGeneration && it.serial > renewal.serial && it.holds(renewal.environment.accessToken) }
                        ?: renewal
                    if (candidate.serial <= (stored[environmentId] ?: 0L)) null else candidate
                }
            } ?: return@withLock
            val token = newest.environment.accessToken
            val confirmed = try { storeRenewed(newest.environment, newest.replaces + newest.sinceStored - token) }
            catch (error: CancellationException) { throw error } catch (_: Exception) { false }
            // Not confirmed: the in-memory token still works, the stored one still renews the same session, and the next
            // store still replaces it because the chain keeps reaching back to it.
            if (!confirmed) return@withLock
            synchronized(stateLock) {
                if ((forgetGenerations[environmentId] ?: 0L) != newest.forgetGeneration) return@synchronized
                stored[environmentId] = maxOf(stored[environmentId] ?: 0L, newest.serial)
                val current = latest[environmentId]
                if (current != null && current.forgetGeneration == newest.forgetGeneration) {
                    val from = current.sinceStored.indexOf(token)
                    if (from > 0) {
                        latest[environmentId] = Latest(current.environment, current.replaces, current.serial, current.sinceStored.drop(from), current.forgetGeneration)
                    }
                }
            }
        }
    }

    private suspend fun renew(current: SavedEnvironment, base: HttpUrl): SavedEnvironment {
        val tokenUrl = base.newBuilder().encodedPath("/oauth/token").query(null).fragment(null).build()
        val form = FormBody.Builder().add("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange")
            .add("subject_token", current.accessToken).add("subject_token_type", ACCESS_TOKEN_TYPE)
            .add("requested_token_type", ACCESS_TOKEN_TYPE).build()
        // The proof (no `ath`) is a keystore signature, so build it off the caller's thread.
        suspend fun request() = withContext(Dispatchers.IO) {
            Request.Builder().url(tokenUrl).post(form).header("DPoP", authorizer.proof("POST", tokenUrl, null)).build()
        }
        // A cancelled caller (a route probe that gave up) cancels the blocking call, so the renewal lock is released
        // promptly. The call runs non-cancellable otherwise: a response already read is returned, and stored, even when
        // the caller was cancelled meanwhile, because the host has already moved the session.
        suspend fun exchange(request: Request): Pair<Int, JsonObject?> {
            val call = http.newCall(request)
            val caller = currentCoroutineContext().job
            val abort = CoroutineScope(currentCoroutineContext()).launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                // Two steps on purpose: returning from an IO hop straight into a cancelled caller would drop the result.
                return withContext(NonCancellable) { withContext(Dispatchers.IO) {
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                if (authorizer.shouldRetry(response)) return@use response.code to RETRY
                                // A definite refusal must carry a valid JSON error body or an explicit OAuth/DPoP
                                // WWW-Authenticate header; proxy/CDN HTML error pages are treated as transient unavailable.
                                if (response.code == 400 || response.code == 401 || response.code == 403) {
                                    val rawBody = response.body?.string().orEmpty()
                                    val parsed = try {
                                        EffectRpc.json.parseToJsonElement(rawBody) as? JsonObject
                                    } catch (_: kotlinx.serialization.SerializationException) {
                                        null
                                    }
                                    val hasAuthChallenge = response.headers("WWW-Authenticate").any { header ->
                                        header.contains("DPoP", ignoreCase = true) ||
                                            header.contains("Bearer", ignoreCase = true) ||
                                            header.contains("error=", ignoreCase = true)
                                    }
                                    val isHtmlGatewayPage = response.header("Content-Type")
                                        ?.contains("text/html", ignoreCase = true) == true ||
                                        rawBody.trimStart().startsWith("<")
                                    if (parsed == null && !hasAuthChallenge && isHtmlGatewayPage) {
                                        throw TokenRenewalUnavailable()
                                    }
                                    return@use response.code to parsed
                                }
                                return@use response.code to null
                            }
                            response.code to (EffectRpc.json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject)
                        }
                    } catch (error: IOException) {
                        // OkHttp's own call timeout also cancels the call; only the caller's cancellation is a cancellation.
                        if (caller.isCancelled) throw CancellationException("Token renewal cancelled").apply { initCause(error) }
                        throw TokenRenewalUnavailable(error)
                    } catch (error: kotlinx.serialization.SerializationException) { throw TokenRenewalUnavailable(error) }
                } }
            } finally { abort.cancel() }
        }
        var (status, body) = exchange(request())
        // `replay` or clock skew: one retry with a fresh proof, as for any DPoP request.
        if (body === RETRY) { val retried = exchange(request()); status = retried.first; body = retried.second }
        if (body === RETRY) throw TokenRenewalUnavailable(message = DPOP_PROOF_REFUSED)
        if (status == 400 || status == 401 || status == 403) throw TokenRenewalRejected(credentialFailureReason(body))
        if (status !in 200..299 || body == null || body === RETRY) throw TokenRenewalUnavailable()
        val token = (body["access_token"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val expiresIn = (body["expires_in"] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
        if ((body["token_type"] as? JsonPrimitive)?.content != "DPoP" || token.isNullOrBlank() || expiresIn == null || expiresIn <= 0) throw TokenRenewalUnavailable()
        return current.copy(accessToken = token, tokenType = AccessTokenType.DPoP, accessTokenExpiresAtMillis = clockMillis() + (expiresIn * 1000).toLong())
    }

    companion object {
        /** T3 client runtime `DPOP_ACCESS_TOKEN_REFRESH_SKEW_MS`. */
        const val RENEW_BEFORE_EXPIRY_MS = 60_000L
        private const val RETRY_AFTER_MS = 5_000L
        private const val EXPIRED_RETRY_AFTER_MS = 2_500L
        private const val MAX_CHAIN = 8
        private const val ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token"
        private val RETRY = JsonObject(emptyMap())
    }
}
