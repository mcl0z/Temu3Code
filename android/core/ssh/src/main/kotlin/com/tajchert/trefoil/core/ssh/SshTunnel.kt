/* SSH authentication/crypto patterns adapted from Flocket (Apache-2.0). */
package com.tajchert.trefoil.core.ssh

import com.tajchert.trefoil.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.DefaultConfig
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.keepalive.KeepAliveRunner
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.transport.DisconnectListener
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.*
import java.net.*
import java.util.Base64
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean

class SshHostKeyException(val presented: SshHostKey, val changed: Boolean) : Exception(if (changed) "SSH host key changed. Verify it independently before reconnecting." else "Confirm the SSH host key before connecting.")
class SshConnectionException(message: String, val transientNetworkFailure: Boolean = false) : Exception(message)
internal fun remoteQuote(value: String): String { require('\u0000' !in value); return "'" + value.replace("'", "'\\''") + "'" }
internal fun remotePath(value: String): String = if (value.startsWith("~/")) "\"\$HOME\"/" + remoteQuote(value.drop(2)) else remoteQuote(value)
private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
private fun parse(value: String) = Json.parseToJsonElement(value).jsonObject
private fun validVersion(value: String) = value.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?"))
private fun fingerprint(key: PublicKey) = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(Buffer.PlainBuffer().putPublicKey(key).compactData))

/**
 * Script for one exec: print ONE snapshot of the runtime file, then (only when exactly one `"pid": <digits>` is found in
 * that snapshot, newlines folded) run `kill -0` on it and, only when that probe succeeds, append a trailer naming the pid it
 * checked. The pattern is a guess (an escaped key such as `"\u0070id"` is missed), so a failed probe never fails the exec:
 * the snapshot is still returned. The client parses the snapshot's top-level pid itself and accepts the verdict only when
 * both agree; otherwise it runs its own `kill -0`.
 */
internal fun runtimeReadScript(quotedFile: String, nonce: String): String =
    "s=\$(cat -- $quotedFile) || exit 1; printf '%s\\n' \"\$s\"; " +
    "m=\$(printf '%s' \"\$s\" | tr -d '\\r\\n' | grep -o '\"pid\"[[:space:]]*:[[:space:]]*[0-9][0-9]*'); " +
    "if [ -n \"\$m\" ] && [ \"\$(printf '%s\\n' \"\$m\" | wc -l | tr -d ' ')\" = 1 ]; then " +
    "p=\$(printf '%s' \"\$m\" | tr -dc '0-9'); if kill -0 \"\$p\" 2>/dev/null; then printf 'trefoil-live-$nonce:%s\\n' \"\$p\"; fi; fi; exit 0"

internal class RuntimeRead(val runtime: JsonObject, val checkedPid: Long?)
internal fun parseRuntimeRead(output: String, nonce: String): RuntimeRead {
    val body = output.trimEnd('\n')
    val split = body.lastIndexOf('\n')
    val last = body.substring(split + 1)
    val prefix = "trefoil-live-$nonce:"
    return if (split >= 0 && last.startsWith(prefix)) RuntimeRead(parse(body.substring(0, split)), last.removePrefix(prefix).toLongOrNull())
    else RuntimeRead(parse(output), null)
}

/** Reads and decrypts the private key. sshj parses lazily, so this forces the KDF-heavy work to happen here. */
internal fun interface KeyLoader { fun load(client: SSHClient, input: SshConnectionInput): net.schmizz.sshj.userauth.keyprovider.KeyProvider }
private val DefaultKeyLoader = KeyLoader { client, input ->
    client.loadKeys(input.privateKey.trim(), null, input.passphrase.takeIf { it.isNotEmpty() }?.let { PasswordUtils.createOneOff(it.toCharArray()) })
        .also { it.private; it.public }
}

class SshTunnelConnector internal constructor(private val keyLoader: KeyLoader) {
    constructor() : this(DefaultKeyLoader)
    private companion object {
        /** Bounded: decryption ignores interruption, so abandoned attempts can occupy at most these threads until they finish. */
        val keyPool = ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { task -> Thread(task, "trefoil-ssh-keys").apply { isDaemon = true } }
            .apply { allowCoreThreadTimeOut(true) }

        @Volatile
        private var cachedConfig: DefaultConfig? = null

        /**
         * Registers BouncyCastle and builds sshj's [DefaultConfig] (which probes all JCE ciphers) once
         * off the caller/main thread, avoiding multi-second ANRs and repeated CPU burn on watch reconnects.
         */
        fun ensureSshConfig(): DefaultConfig {
            cachedConfig?.let { return it }
            return synchronized(SshTunnelConnector::class.java) {
                cachedConfig?.let { return it }
                if (Security.getProvider("BC") !is BouncyCastleProvider) {
                    Security.removeProvider("BC")
                    Security.insertProviderAt(BouncyCastleProvider(), 1)
                }
                DefaultConfig().apply {
                    keepAliveProvider = KeepAliveProvider.KEEP_ALIVE
                }.also { cachedConfig = it }
            }
        }
    }
    suspend fun open(input: SshConnectionInput, expectedFingerprint: String?, lowPower: Boolean = false): SshTunnel = coroutineScope {
        sshInputValidationError(input)?.let { throw SshConnectionException(it) }
        val cancelledFlag = AtomicBoolean(false)
        val clientRef = AtomicReference<SSHClient?>(null)
        val tunnelRef = AtomicReference<SshTunnel?>(null)
        val attempt = async(Dispatchers.IO) {
            val context = currentCoroutineContext()
            val client = SSHClient(ensureSshConfig())
            clientRef.set(client)
            if (cancelledFlag.get() || !context.isActive) {
                clientRef.compareAndSet(client, null)
                runCatching { client.close() }
                throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
            }
            try {
                val opened = connect(client, input, expectedFingerprint, lowPower, tunnelRef) { cancelledFlag.get() || !context.isActive }
                if (cancelledFlag.get() || !context.isActive) {
                    tunnelRef.compareAndSet(opened, null)
                    runCatching { opened.close() }
                    throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
                }
                opened
            } catch (e: Exception) {
                context.ensureActive()
                throw e
            }
        }
        try {
            val opened = attempt.await()
            if (cancelledFlag.get()) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { tunnelRef.getAndSet(null)?.close() }
                    runCatching { opened.close() }
                    runCatching { clientRef.getAndSet(null)?.close() }
                }
                throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
            }
            opened
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelledFlag.set(true)
            attempt.cancel()
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { tunnelRef.getAndSet(null)?.close() }
                runCatching { clientRef.getAndSet(null)?.close() }
            }
            throw e
        }
    }
    /** Waits for the key in slices so a cancelled connect stops waiting at once; a failed read is reported as an unlock failure. */
    private fun awaitKeys(task: Future<net.schmizz.sshj.userauth.keyprovider.KeyProvider>, cancelled: () -> Boolean): net.schmizz.sshj.userauth.keyprovider.KeyProvider {
        while (true) {
            try { return task.get(50, TimeUnit.MILLISECONDS) }
            catch (_: TimeoutException) { if (cancelled()) throw kotlinx.coroutines.CancellationException("SSH connect cancelled") }
            catch (_: ExecutionException) { throw SshConnectionException("Could not unlock the private key. Check its format and passphrase; select the private key, not its .pub file.") }
        }
    }
    private fun connect(
        client: SSHClient,
        input: SshConnectionInput,
        pin: String?,
        lowPower: Boolean,
        tunnelRef: AtomicReference<SshTunnel?>,
        cancelled: () -> Boolean,
    ): SshTunnel {
        val presented = AtomicReference<SshHostKey>()
        var tunnel: SshTunnel? = null
        var keyLoad: Future<net.schmizz.sshj.userauth.keyprovider.KeyProvider>? = null
        try {
            if (input.host.isBlank() || input.username.isBlank() || input.port !in 1..65535) throw SshConnectionException("Enter a valid SSH address, port and username.")
            client.addHostKeyVerifier(object : HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                    val info = SshHostKey(input.host, input.port, KeyType.fromKey(key).toString(), fingerprint(key))
                    presented.set(info); return pin != null && info.fingerprint == pin
                }
                override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
            })
            client.connectTimeout = 10_000; client.transport.timeoutMs = 15_000
            // Decrypting the key needs no connection, so overlap it with TCP and key exchange. Its result is only used after
            // connect() returned, i.e. after the host key was verified; a failure surfaces after that too.
            if (input.authMethod == SshAuthMethod.PrivateKey) keyLoad = keyPool.submit(Callable { keyLoader.load(client, input) })
            client.connect(input.host, input.port)
            client.connection.keepAlive.keepAliveInterval = if (lowPower) 20 else 15
            (client.connection.keepAlive as? KeepAliveRunner)?.maxAliveCount = 2
            val keys = keyLoad?.let { awaitKeys(it, cancelled) }
            // Nothing is sent to the server once the caller gave up.
            if (cancelled()) throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
            when (input.authMethod) {
                SshAuthMethod.Password -> client.authPassword(input.username.trim(), input.password.toCharArray())
                SshAuthMethod.PrivateKey -> client.authPublickey(input.username.trim(), keys!!)
            }
            tunnel = SshTunnel(client, presented.get(), input.copy(password = "", privateKey = "", passphrase = ""), lowPower)
            tunnelRef.set(tunnel)
            if (cancelled()) throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
            tunnel.initialize()
            if (cancelled()) throw kotlinx.coroutines.CancellationException("SSH connect cancelled")
            return tunnel
        } catch (e: Throwable) {
            tunnelRef.compareAndSet(tunnel, null)
            runCatching { tunnel?.close() }; runCatching { client.close() }
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e !is Exception) throw e
            val key = presented.get()
            if (key != null && key.fingerprint != pin) throw SshHostKeyException(key, pin != null)
            if (e is SshConnectionException) throw e
            throw SshConnectionException(when (e) {
                is net.schmizz.sshj.userauth.UserAuthException -> "SSH authentication failed. The server rejected the username or credentials. Edit your login and try again."
                is UnknownHostException -> "SSH hostname could not be resolved. Check the address."
                is ConnectException -> "SSH connection was refused. Check the address, SSH port and that SSH is enabled on the server."
                is SocketTimeoutException -> "SSH connection timed out. Check the address, port and network."
                else -> "SSH connection failed during login or server discovery. Check the address, credentials and running T3 installation."
            }, transientNetworkFailure = e is UnknownHostException || e is ConnectException || e is SocketTimeoutException)
        } finally { keyLoad?.let { it.cancel(true); keyPool.remove(it as Runnable) } }
    }
}

class SshTunnel internal constructor(
    private val client: SSHClient,
    val hostKey: SshHostKey,
    private val input: SshConnectionInput,
    private val lowPower: Boolean = false,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableActive = MutableStateFlow(false)
    val active: StateFlow<Boolean> = mutableActive.asStateFlow()
    @Volatile private var descriptorConnection: HttpURLConnection? = null
    private val forwardedSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val closed = AtomicBoolean(false)
    private val lifecycleLock = Any()
    private var listener: ServerSocket? = null
    private var forwarder: net.schmizz.sshj.connection.channel.direct.LocalPortForwarder? = null
    lateinit var baseUrl: String; private set
    lateinit var serverVersion: String; private set
    private var environmentId: String? = input.savedEnvironmentId
    @Volatile private var executable: String? = null
    @Volatile private var descriptorValidated = false
    private var pairingAttempted = false

    private companion object {
        /** Bounded daemon pool for outer async SSH commands, separated from stream drainers to avoid nested starvation. */
        val commandPool: ExecutorService = ThreadPoolExecutor(
            4,
            16,
            60L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(128),
            ThreadFactory { task -> Thread(task, "trefoil-ssh-cmd").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
        /** Elastic daemon pool for draining SSH exec stdout/stderr; core covers concurrent stdout+stderr pairs so queuing never deadlocks. */
        val outputPool: ExecutorService = ThreadPoolExecutor(
            32,
            64,
            60L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(256),
            ThreadFactory { task -> Thread(task, "trefoil-ssh-output").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }

    /** Reads the runtime file and checks its pid is alive in one exec; a missing or unverifiable verdict gets a separate `kill -0`. */
    private fun readRuntimePort(): Int {
        val file = remotePath(input.t3Home.trimEnd('/') + "/userdata/server-runtime.json")
        val nonce = java.util.UUID.randomUUID().toString()
        val snapshot = parseRuntimeRead(exec("sh -c " + remoteQuote(runtimeReadScript(file, nonce))), nonce)
        val runtime = snapshot.runtime
        val port = runtime["port"]?.jsonPrimitive?.intOrNull ?: 0
        val pid = runtime["pid"]?.jsonPrimitive?.longOrNull ?: 0
        val origin = runCatching { URI(runtime.string("origin")) }.getOrNull()
        if (runtime["version"]?.jsonPrimitive?.intOrNull != 1 || pid <= 0 || port !in 1..65535 || origin?.scheme != "http" || origin.host == null || origin.port != port || origin.userInfo != null || origin.query != null || origin.fragment != null || origin.path.orEmpty().trim('/').isNotEmpty() || runtime.string("devUrl").isNotBlank()) throw SshConnectionException("Unsupported T3 runtime metadata. Use a running production T3 server.")
        // The script's verdict counts only for the very pid of this snapshot's top-level field.
        if (snapshot.checkedPid != pid) exec("kill -0 $pid")
        serverVersion = runtime.string("serverVersion")
        if (serverVersion.isNotBlank() && !validVersion(serverVersion)) throw SshConnectionException("T3 runtime version is unsupported. Specify a current production installation.")
        return port
    }
    /** Finds the T3 executable and checks it matches the running server. Needed only to create a pairing credential. */
    private fun resolveExecutable(): String {
        executable?.let { return it }
        val resolved: String
        val version: String
        if (input.executable.isNotBlank()) {
            resolved = remotePath(input.executable)
            version = exec("$resolved --version").trim().removePrefix("t3 ").removePrefix("v")
        } else {
            val preferred = remotePath(input.t3Home.trimEnd('/') + "/runtime/versions/$serverVersion/t3")
            val fallback = remotePath("~/.t3/bin/t3")
            val combined = exec("if test -x $preferred; then printf 'runtime\\n'; $preferred --version; elif test -x $fallback; then printf 'launcher\\n'; $fallback --version; else exit 1; fi")
            val lines = combined.trimEnd('\r', '\n').split('\n', limit = 2)
            if (lines.size != 2) throw SshConnectionException("The installed T3 CLI does not match the running server. Choose a matching executable.")
            resolved = when (lines[0].trim()) {
                "runtime" -> preferred
                "launcher" -> fallback
                else -> throw SshConnectionException("The installed T3 CLI does not match the running server. Choose a matching executable.")
            }
            version = lines[1].trim().removePrefix("t3 ").removePrefix("v")
        }
        if (version != serverVersion) throw SshConnectionException("The installed T3 CLI does not match the running server. Choose a matching executable.")
        executable = resolved
        return resolved
    }
    internal fun initialize() {
        val port = readRuntimePort()
        val socket = object : ServerSocket() {
            override fun accept(): Socket {
                if (isClosed) throw SocketException("Socket is closed")
                if (!isBound) throw SocketException("Socket is not bound yet")
                val accepted = object : Socket(null as SocketImpl?) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            forwardedSockets.remove(this)
                        }
                    }
                }
                implAccept(accepted)
                forwardedSockets.removeIf { it.isClosed }
                forwardedSockets.add(accepted)
                if (closed.get()) runCatching { accepted.close() }
                return accepted
            }
        }.apply { bind(InetSocketAddress("127.0.0.1", 0)) }
        synchronized(lifecycleLock) {
            if (closed.get()) { socket.close(); throw SshConnectionException("SSH tunnel closed during discovery") }
            listener = socket
            forwarder = client.newLocalPortForwarder(Parameters("127.0.0.1", socket.localPort, "127.0.0.1", port), socket)
        }
        baseUrl = "http://127.0.0.1:${socket.localPort}/"
        // SSHJ 0.41's listener exits only when its thread is interrupted. Closing its
        // socket first makes it catch SocketException forever, even after Job.cancel().
        scope.launch { try { runInterruptible { forwarder!!.listen() } } catch (_: Exception) {} finally { close() } }
        // Pairing is the only user of the executable; a saved machine resolves it there. First-time pairing overlaps it with descriptor validation when serverVersion is already known.
        val executableCheck = if (input.savedEnvironmentId == null && serverVersion.isNotBlank()) {
            commandPool.submit(Callable { resolveExecutable() })
        } else null
        try {
            validateDescriptor()
            if (executableCheck != null) {
                try { executableCheck.get() }
                catch (e: ExecutionException) { throw (e.cause as? Exception ?: SshConnectionException("T3 command failed or timed out. Check the running installation and executable.")) }
            } else if (input.savedEnvironmentId == null) {
                resolveExecutable()
            }
        } finally {
            executableCheck?.cancel(true)
        }
        synchronized(lifecycleLock) {
            check(!closed.get()) { "SSH tunnel closed during discovery" }
            mutableActive.value = true
        }
        // Zero-polling transport disconnect notification: avoids periodic wakeups while reacting immediately to drops.
        val previousListener = client.transport.disconnectListener
        client.transport.setDisconnectListener(DisconnectListener { reason, message ->
            runCatching { previousListener?.notifyDisconnect(reason, message) }
            synchronized(lifecycleLock) {
                mutableActive.value = false
            }
            scope.launch(NonCancellable + Dispatchers.IO) { close() }
        })
        if (!client.isConnected) {
            close()
            throw SshConnectionException("SSH tunnel disconnected during startup.")
        }
    }
    private fun validateDescriptor() {
        val connection = URI(baseUrl + ".well-known/t3/environment").toURL().openConnection() as HttpURLConnection
        descriptorConnection = connection
        try {
            connection.connectTimeout = 10_000; connection.readTimeout = 10_000; connection.instanceFollowRedirects = false
            if (connection.responseCode != 200) throw SshConnectionException("T3 descriptor could not be verified.")
            val bytes = connection.inputStream.use { it.readBounded() }
            if (bytes.size > 65_536) throw SshConnectionException("T3 descriptor is too large.")
            val info = parse(bytes.toString(Charsets.UTF_8))
            if (info["orchestrationProtocolVersion"]?.jsonPrimitive?.intOrNull != 2 || info.string("environmentId").isBlank() || !validVersion(info.string("serverVersion")) || (serverVersion.isNotBlank() && info.string("serverVersion") != serverVersion)) throw SshConnectionException("T3 requires a compatible protocol V2 server and matching runtime version.")
            if (environmentId != null && environmentId != info.string("environmentId")) throw SshConnectionException("The T3 environment identity changed. Pair it as a new environment.")
            environmentId = info.string("environmentId")
            serverVersion = info.string("serverVersion")
            descriptorValidated = true
        } finally { connection.disconnect(); descriptorConnection = null }
    }
    suspend fun issuePairingCredential(): String = coroutineScope {
        val attempt = async(Dispatchers.IO) {
            val attemptContext = currentCoroutineContext()
            synchronized(this@SshTunnel) {
                if (!active.value || pairingAttempted) throw SshConnectionException("Pairing was already attempted or SSH disconnected. Reconnect to reconcile its outcome.")
                try { validateDescriptor() } catch (e: SshConnectionException) { attemptContext.ensureActive(); throw e } catch (_: Exception) {
                    attemptContext.ensureActive()
                    throw SshConnectionException("T3 descriptor could not be verified. Reconnect before pairing.")
                }
                attemptContext.ensureActive()
                val resolved = try { resolveExecutable() } catch (e: SshConnectionException) { attemptContext.ensureActive(); throw e } catch (_: Exception) {
                    attemptContext.ensureActive()
                    throw SshConnectionException("T3 command failed or timed out. Check the running installation and executable.")
                }
                attemptContext.ensureActive()
                pairingAttempted = true
                try {
                    val result = parse(exec("$resolved auth pairing create --base-dir ${remotePath(input.t3Home)} --json --ttl 5m --label Trefoil"))
                    result.string("credential").takeIf { it.isNotBlank() } ?: throw SshConnectionException("T3 did not return a pairing credential. Reconnect before trying again.")
                } catch (e: SshConnectionException) { attemptContext.ensureActive(); throw e } catch (_: Exception) { attemptContext.ensureActive(); throw SshConnectionException("Pairing outcome is unknown. Reconnect and check the server before trying again.") }
            }
        }
        try { attempt.await() } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { close() }
            throw e
        }
    }
    private fun exec(command: String): String {
        client.startSession().use { session ->
            val cmd = session.exec(command)
            var output: Future<ByteArray>? = null
            var errors: Future<ByteArray>? = null
            try {
                output = outputPool.submit(Callable { cmd.inputStream.readBounded(drainExcess = true) })
                errors = outputPool.submit(Callable { cmd.errorStream.readBounded(drainExcess = true) })
                cmd.join(15, TimeUnit.SECONDS)
                if (!cmd.isEOF || cmd.exitStatus == null) throw SshConnectionException("T3 command timed out after 15 seconds. Check the running server and executable.")
                if (cmd.exitStatus != 0) throw SshConnectionException("T3 command failed with exit code ${cmd.exitStatus}. Check the T3 executable and data directory.")
                val bytes = output.get(1, TimeUnit.SECONDS)
                if (bytes.size > 65_536 || errors.get(1, TimeUnit.SECONDS).size > 65_536) throw SshConnectionException("T3 command returned excessive output.")
                return bytes.toString(Charsets.UTF_8)
            } catch (e: SshConnectionException) { throw e } catch (_: Exception) {
                throw SshConnectionException("T3 command failed or timed out. Check the running installation and executable.")
            } finally {
                runCatching { cmd.close() }
                output?.cancel(true)
                errors?.cancel(true)
            }
        }
    }
    /** Closes sockets synchronously; call from an IO dispatcher, including cancellation cleanup. */
    fun close() {
        synchronized(lifecycleLock) {
            if (!closed.compareAndSet(false, true)) return
            mutableActive.value = false
        }
        // Cancel before closing the listener so runInterruptible interrupts its worker.
        // Avoid LocalPortForwarder.close(): it can target a stale pooled worker thread.
        scope.cancel()
        forwardedSockets.forEach { runCatching { it.close() } }
        forwardedSockets.clear()
        runCatching { descriptorConnection?.disconnect() }
        runCatching { listener?.close() }; runCatching { client.close() }
    }
}

private const val MAX_BOUNDED_BYTES = 65_536
private const val BOUNDED_SENTINEL_BYTES = MAX_BOUNDED_BYTES + 1

/** Avoid newer java.io methods unavailable on supported Android releases. */
private fun java.io.InputStream.readBounded(drainExcess: Boolean = false): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val remaining = BOUNDED_SENTINEL_BYTES - output.size()
        if (remaining <= 0) {
            if (!drainExcess || Thread.currentThread().isInterrupted) break
            if (read(buffer) < 0) break
            continue
        }
        val count = read(buffer, 0, minOf(buffer.size, remaining))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
