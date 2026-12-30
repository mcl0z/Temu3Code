package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshHostKey
import com.tajchert.trefoil.core.session.CachedShell
import com.tajchert.trefoil.core.session.ComposerDraftPersistence
import com.tajchert.trefoil.core.session.ComposerDraftStore
import com.tajchert.trefoil.core.session.CorruptComposerDraftsException
import com.tajchert.trefoil.core.session.Dpop
import com.tajchert.trefoil.core.session.DpopKey
import com.tajchert.trefoil.core.session.DpopPublicJwk
import com.tajchert.trefoil.core.session.JcaDpopKey
import com.tajchert.trefoil.core.session.ShellCacheCodec
import com.tajchert.trefoil.core.session.ShellCacheSequencer
import com.tajchert.trefoil.core.session.ShellCacheStore
import com.tajchert.trefoil.core.session.ShellCacheTicket
import com.tajchert.trefoil.security.EnvironmentStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.EnumSet
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

/**
 * Resolves the platform-specific configuration & vault directory for Trefoil Desktop:
 * - Windows: `%APPDATA%\Trefoil`
 * - macOS: `~/Library/Application Support/Trefoil`
 * - Linux/Unix: `~/.config/trefoil` (respecting `XDG_CONFIG_HOME`)
 */
fun defaultDesktopDataDir(): File {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val userHome = System.getProperty("user.home").orEmpty().ifBlank { "." }
    return when {
        "win" in os -> {
            val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            if (appData != null) File(appData, "Temu3Code") else File(userHome, "AppData/Roaming/Temu3Code")
        }
        "mac" in os || "darwin" in os -> File(userHome, "Library/Application Support/Temu3Code")
        else -> {
            val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            if (xdg != null) File(xdg, "temu3code") else File(userHome, ".config/temu3code")
        }
    }
}

/**
 * Local 256-bit AES-GCM box backed by a user-only (`0600`) master key persisted in [dataDir].
 */
class DesktopSecretBox(
    private val dataDir: File = defaultDesktopDataDir(),
) {
    private val keyFile = File(dataDir, MASTER_KEY_FILE)
    private val random = SecureRandom()
    @Volatile private var cachedKey: SecretKey? = null
    private val keyLock = Any()

    fun seal(plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val iv = ByteArray(GCM_NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        require(ciphertext.size >= 16)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = ENVELOPE_VERSION
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    fun open(envelope: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(envelope.size >= ENVELOPE_OVERHEAD && envelope[0] == ENVELOPE_VERSION) {
            "Invalid secret envelope"
        }
        val iv = envelope.copyOfRange(1, 1 + GCM_NONCE_BYTES)
        val ciphertext = envelope.copyOfRange(1 + GCM_NONCE_BYTES, envelope.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun masterKey(): SecretKey = cachedKey ?: synchronized(keyLock) {
        cachedKey ?: loadOrCreateKey().also { cachedKey = it }
    }

    private fun loadOrCreateKey(): SecretKey {
        ensurePrivateDirectory(dataDir)
        if (keyFile.isFile) {
            val encoded = keyFile.readBytes()
            require(encoded.size == AES_KEY_BYTES) { "Invalid master key length" }
            applyOwnerOnlyPermissions(keyFile)
            return SecretKeySpec(encoded, "AES")
        }
        val generated = KeyGenerator.getInstance("AES").apply { init(256, random) }.generateKey()
        atomicWriteBytes(keyFile, generated.encoded, ownerOnly = true)
        return SecretKeySpec(generated.encoded, "AES")
    }

    companion object {
        private const val MASTER_KEY_FILE = "master.key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ENVELOPE_VERSION: Byte = 1
        private const val GCM_NONCE_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val AES_KEY_BYTES = 32
        internal const val ENVELOPE_OVERHEAD = 1 + GCM_NONCE_BYTES + 16
    }
}

private val SUPPORTS_POSIX_PERMISSIONS: Boolean = runCatching {
    FileSystems.getDefault().supportedFileAttributeViews().contains("posix")
}.getOrDefault(false)

private val IS_WINDOWS_OS: Boolean =
    System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)

private val OWNER_ONLY_DIR_PERMS = EnumSet.of(
    PosixFilePermission.OWNER_READ,
    PosixFilePermission.OWNER_WRITE,
    PosixFilePermission.OWNER_EXECUTE,
)

private val OWNER_ONLY_FILE_PERMS = EnumSet.of(
    PosixFilePermission.OWNER_READ,
    PosixFilePermission.OWNER_WRITE,
)

internal fun ensurePrivateDirectory(dir: File) {
    if (!dir.exists()) dir.mkdirs()
    if (!SUPPORTS_POSIX_PERMISSIONS) return
    runCatching {
        Files.setPosixFilePermissions(dir.toPath(), OWNER_ONLY_DIR_PERMS)
    }
}

internal fun applyOwnerOnlyPermissions(file: File) {
    if (!SUPPORTS_POSIX_PERMISSIONS) return
    runCatching {
        Files.setPosixFilePermissions(file.toPath(), OWNER_ONLY_FILE_PERMS)
    }.onFailure {
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }
}

internal fun atomicWriteBytes(target: File, bytes: ByteArray, ownerOnly: Boolean = true) {
    val parent = target.parentFile
    if (parent != null) ensurePrivateDirectory(parent)
    val enforceOwnerOnly = ownerOnly && SUPPORTS_POSIX_PERMISSIONS
    val temp = Files.createTempFile((parent ?: File(".")).toPath(), ".${target.name}.", ".tmp").toFile()
    try {
        if (enforceOwnerOnly) applyOwnerOnlyPermissions(temp)
        temp.writeBytes(bytes)
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            if (enforceOwnerOnly) applyOwnerOnlyPermissions(target)
        }
    } finally {
        if (temp.exists()) runCatching { temp.delete() }
    }
}

/**
 * Encrypted desktop vault implementing [EnvironmentStore] for `environments.v1` and `ssh-host-keys.v1`.
 */
class DesktopEnvironmentVault(
    private val dataDir: File = defaultDesktopDataDir(),
    private val secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
) : EnvironmentStore {
    private val file = File(dataDir, "environments.v1")
    private val hostKeysFile = File(dataDir, "ssh-host-keys.v1")
    // SavedEnvironment.pinned defaults to false when reading older JSON payloads without the field (or with null).
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val serializer = ListSerializer(SavedEnvironment.serializer())
    private val hostKeysSerializer = ListSerializer(SshHostKey.serializer())

    override fun read(): List<SavedEnvironment> = synchronized(LOCK) {
        (readEncrypted(file, AAD_ENVIRONMENTS)?.let { json.decodeFromString(serializer, it) } ?: emptyList())
            .also { lastRead = it }
    }

    override val lastKnown: List<SavedEnvironment>?
        get() = synchronized(LOCK) { lastRead }

    override fun readHostKeys(): List<SshHostKey> = synchronized(LOCK) {
        readEncrypted(hostKeysFile, AAD_HOST_KEYS)?.let { json.decodeFromString(hostKeysSerializer, it) } ?: emptyList()
    }

    override fun writeHostKeys(keys: List<SshHostKey>) = synchronized(LOCK) {
        writeEncrypted(hostKeysFile, json.encodeToString(hostKeysSerializer, keys), AAD_HOST_KEYS)
    }

    override fun write(environments: List<SavedEnvironment>) = synchronized(LOCK) {
        writeEncrypted(file, json.encodeToString(serializer, environments), AAD_ENVIRONMENTS)
        lastRead = environments
    }

    override fun <T> locked(block: () -> T): T = synchronized(LOCK) { block() }

    private fun readEncrypted(source: File, aad: ByteArray): String? {
        if (!source.isFile) return null
        return secretBox.open(source.readBytes(), aad).decodeToString()
    }

    private fun writeEncrypted(destination: File, plaintext: String, aad: ByteArray) {
        val sealed = secretBox.seal(plaintext.encodeToByteArray(), aad)
        atomicWriteBytes(destination, sealed, ownerOnly = true)
        val committed = destination.exists() && destination.length() == sealed.size.toLong()
        if (!committed) throw IOException("Desktop vault write was not committed")
    }

    private companion object {
        val LOCK = Any()
        var lastRead: List<SavedEnvironment>? = null
        val AAD_ENVIRONMENTS = "trefoil.desktop.environments.v1".encodeToByteArray()
        val AAD_HOST_KEYS = "trefoil.desktop.ssh-host-keys.v1".encodeToByteArray()
    }
}

/**
 * Encrypted desktop shell cache implementing [ShellCacheStore] in `shell-cache.v1/`.
 */
class DesktopShellCacheStore(
    dataDir: File = defaultDesktopDataDir(),
    private val secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
    private val maxBytes: Int = ShellCacheCodec.MAX_ENCODED_BYTES,
) : ShellCacheStore {
    private val dir = File(dataDir, "shell-cache.v1")
    private val sequencer = ShellCacheSequencer()

    private fun file(environmentId: String) = File(dir, fileName(environmentId))

    override fun ticket(environmentId: String): ShellCacheTicket = sequencer.ticket(environmentId)

    override fun valid(environmentId: String, ticket: ShellCacheTicket): Boolean = sequencer.valid(environmentId, ticket)

    override suspend fun read(environmentId: String): CachedShell? = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val target = file(environmentId)
            if (!target.isFile) return@synchronized null
            if (target.length() > (maxBytes + DesktopSecretBox.ENVELOPE_OVERHEAD).toLong()) {
                target.delete()
                return@synchronized null
            }
            val bytes = runCatching { target.readBytes() }.getOrNull() ?: return@synchronized null
            val plaintext = try {
                secretBox.open(bytes, aad(environmentId))
            } catch (_: IllegalArgumentException) {
                target.delete()
                return@synchronized null
            } catch (_: AEADBadTagException) {
                target.delete()
                return@synchronized null
            } catch (_: Exception) {
                return@synchronized null
            }
            ShellCacheCodec.decode(plaintext, environmentId) ?: run {
                target.delete()
                null
            }
        }
    }

    override suspend fun write(shell: CachedShell, ticket: ShellCacheTicket): Boolean = withContext(Dispatchers.IO) {
        val id = shell.environmentId
        if (!sequencer.valid(id, ticket)) return@withContext false
        val encoded = ShellCacheCodec.encode(shell, maxBytes) ?: return@withContext false
        val sealed = secretBox.seal(encoded, aad(id))
        synchronized(LOCK) {
            if (!sequencer.mayCommit(id, ticket)) return@synchronized false
            val target = file(id)
            atomicWriteBytes(target, sealed, ownerOnly = true)
            val committed = target.exists() && target.length() == sealed.size.toLong()
            if (!committed) return@synchronized false
            sequencer.committed(id, ticket)
            true
        }
    }

    override suspend fun delete(environmentId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            sequencer.invalidate(environmentId)
            file(environmentId).delete()
            Unit
        }
    }

    override suspend fun retainOnly(environmentIds: Set<String>) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            sequencer.invalidateAllExcept(environmentIds)
            val keep = environmentIds.mapTo(HashSet()) { fileName(it) }
            dir.listFiles()?.forEach { candidate ->
                if (candidate.name !in keep) candidate.delete()
            }
            Unit
        }
    }

    companion object {
        private val LOCK = Any()

        internal fun fileName(environmentId: String): String =
            sha256Hex(environmentId) + ".bin"

        private fun aad(environmentId: String): ByteArray =
            "trefoil.shell-cache.v1:$environmentId".encodeToByteArray()
    }
}

/**
 * Encrypted recent-thread snapshot store (up to [maxEntries], default 3) matching [EncryptedThreadSnapshotStore].
 */
class DesktopThreadSnapshotStore(
    dataDir: File = defaultDesktopDataDir(),
    private val secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
    private val maxBytes: Int = MAX_SNAPSHOT_BYTES,
    private val maxEntries: Int = MAX_RECENT_THREADS,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val dir = File(dataDir, "thread-snapshots.v1")
    private var accessCounter = 0L
    private val accessOrder = HashMap<String, Long>()

    fun read(environmentId: String, threadId: String): ByteArray? {
        if (environmentId.isBlank() || threadId.isBlank()) return null
        return synchronized(LOCK) {
            val name = fileName(environmentId, threadId)
            val target = File(dir, name)
            if (!target.isFile) return@synchronized null
            if (target.length() > (maxBytes + DesktopSecretBox.ENVELOPE_OVERHEAD).toLong()) {
                target.delete()
                accessOrder.remove(name)
                return@synchronized null
            }
            val bytes = runCatching { target.readBytes() }.getOrNull() ?: return@synchronized null
            val plaintext = try {
                secretBox.open(bytes, aad(environmentId, threadId))
            } catch (_: IllegalArgumentException) {
                target.delete()
                accessOrder.remove(name)
                return@synchronized null
            } catch (_: AEADBadTagException) {
                target.delete()
                accessOrder.remove(name)
                return@synchronized null
            } catch (_: Exception) {
                return@synchronized null
            }
            touch(name, target)
            plaintext
        }
    }

    fun write(environmentId: String, threadId: String, payload: ByteArray) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        if (payload.isEmpty() || payload.size > maxBytes) return
        synchronized(LOCK) {
            val sealed = try {
                secretBox.seal(payload, aad(environmentId, threadId))
            } catch (_: Exception) {
                return@synchronized
            }
            try {
                val name = fileName(environmentId, threadId)
                val target = File(dir, name)
                atomicWriteBytes(target, sealed, ownerOnly = true)
                touch(name, target)
                trimExcessLocked()
            } catch (_: Exception) {
                // Best-effort snapshot cache.
            }
        }
    }

    fun writeAsync(environmentId: String, threadId: String, payload: ByteArray) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        if (payload.isEmpty() || payload.size > maxBytes) return
        val copy = payload.copyOf()
        writerExecutor.execute { write(environmentId, threadId, copy) }
    }

    fun clear(environmentId: String) {
        if (environmentId.isBlank()) return
        synchronized(LOCK) {
            val prefix = envPrefix(environmentId)
            dir.listFiles()?.forEach { candidate ->
                if (candidate.name.startsWith(prefix)) {
                    candidate.delete()
                    accessOrder.remove(candidate.name)
                }
            }
        }
    }

    fun clearAsync(environmentId: String) {
        if (environmentId.isBlank()) return
        writerExecutor.execute { clear(environmentId) }
    }

    private fun touch(name: String, file: File) {
        accessOrder[name] = ++accessCounter
        runCatching { file.setLastModified(clockMillis()) }
    }

    private fun trimExcessLocked() {
        val entries = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".bin") }.orEmpty()
        if (entries.size <= maxEntries) return
        val sorted = entries.sortedWith(
            compareByDescending<File> { it.lastModified() }
                .thenByDescending { accessOrder[it.name] ?: 0L },
        )
        for (stale in sorted.drop(maxEntries)) {
            stale.delete()
            accessOrder.remove(stale.name)
        }
    }

    companion object {
        private val LOCK = Any()
        const val MAX_SNAPSHOT_BYTES = 512 * 1024
        const val MAX_RECENT_THREADS = 3

        private val writerExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-desktop-thread-snapshot").apply { isDaemon = true }
            }
        }

        internal fun envPrefix(environmentId: String): String = sha256Hex(environmentId) + "_"

        internal fun fileName(environmentId: String, threadId: String): String =
            envPrefix(environmentId) + sha256Hex(threadId) + ".bin"

        private fun aad(environmentId: String, threadId: String): ByteArray {
            val env = URLEncoder.encode(environmentId, "UTF-8")
            val thread = URLEncoder.encode(threadId, "UTF-8")
            return "trefoil.thread-snapshot.v1:$env/$thread".encodeToByteArray()
        }
    }
}

/**
 * Pure-Java P-256 [DpopKey] implementation backed by an encrypted PKCS#8/X.509 keypair in [DesktopSecretBox].
 */
class DesktopDpopKey private constructor(
    private val delegate: JcaDpopKey,
) : DpopKey {
    override val publicJwk: DpopPublicJwk get() = delegate.publicJwk

    override fun sign(signingInput: ByteArray): ByteArray = delegate.sign(signingInput)

    fun proof(
        method: String,
        url: HttpUrl,
        accessToken: String?,
        issuedAtSeconds: Long,
        jti: String = UUID.randomUUID().toString(),
    ): String = Dpop.proof(this, method, url, accessToken, issuedAtSeconds, jti)

    companion object {
        private const val KEY_FILE = "dpop-key.v1"
        private val AAD = "trefoil.desktop.dpop.v1".encodeToByteArray()
        private val LOCK = Any()
        @Volatile private var cached: DesktopDpopKey? = null

        fun loadOrCreate(
            dataDir: File = defaultDesktopDataDir(),
            secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
        ): DesktopDpopKey = cached ?: synchronized(LOCK) {
            cached ?: loadOrGenerate(File(dataDir, KEY_FILE), secretBox).also { cached = it }
        }

        private fun loadOrGenerate(file: File, secretBox: DesktopSecretBox): DesktopDpopKey {
            if (file.isFile) {
                runCatching {
                    val plaintext = secretBox.open(file.readBytes(), AAD)
                    return DesktopDpopKey(decodeKeyPair(plaintext))
                }
            }
            val pair = KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
            val encoded = encodeKeyPair(pair.private.encoded, pair.public.encoded)
            atomicWriteBytes(file, secretBox.seal(encoded, AAD), ownerOnly = true)
            return DesktopDpopKey(JcaDpopKey(pair.private, pair.public as ECPublicKey))
        }

        private fun encodeKeyPair(privatePkcs8: ByteArray, publicX509: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { data ->
                data.writeInt(privatePkcs8.size)
                data.write(privatePkcs8)
                data.writeInt(publicX509.size)
                data.write(publicX509)
            }
            return out.toByteArray()
        }

        private fun decodeKeyPair(bytes: ByteArray): JcaDpopKey {
            DataInputStream(ByteArrayInputStream(bytes)).use { data ->
                val privLen = data.readInt()
                require(privLen in 1..4096) { "Invalid private key length" }
                val privBytes = ByteArray(privLen).also { data.readFully(it) }
                val pubLen = data.readInt()
                require(pubLen in 1..4096) { "Invalid public key length" }
                val pubBytes = ByteArray(pubLen).also { data.readFully(it) }
                val factory = KeyFactory.getInstance("EC")
                val priv = factory.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                val pub = factory.generatePublic(X509EncodedKeySpec(pubBytes)) as ECPublicKey
                return JcaDpopKey(priv, pub)
            }
        }
    }
}

/**
 * Encrypted [ComposerDraftPersistence] for Desktop, pairing with core-session's [ComposerDraftStore].
 */
class DesktopComposerDraftPersistence(
    dataDir: File = defaultDesktopDataDir(),
    private val secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
) : ComposerDraftPersistence {
    private val file = File(dataDir, "composer-drafts.v1")

    override suspend fun load(): String? = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            if (!file.isFile) return@synchronized null
            val bytes = file.readBytes()
            try {
                secretBox.open(bytes, AAD).decodeToString()
            } catch (e: IllegalArgumentException) {
                throw CorruptComposerDraftsException(e)
            } catch (e: AEADBadTagException) {
                throw CorruptComposerDraftsException(e)
            }
        }
    }

    override suspend fun save(json: String?) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            if (json == null) {
                file.delete()
                return@synchronized
            }
            val sealed = secretBox.seal(json.encodeToByteArray(), AAD)
            atomicWriteBytes(file, sealed, ownerOnly = true)
        }
    }

    private companion object {
        val LOCK = Any()
        val AAD = "trefoil.desktop.composer-drafts.v1".encodeToByteArray()
    }
}

object DesktopComposerDraftStore {
    private val LOCK = Any()
    @Volatile private var shared: ComposerDraftStore? = null

    fun create(
        scope: CoroutineScope,
        dataDir: File = defaultDesktopDataDir(),
        secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
    ): ComposerDraftStore = ComposerDraftStore(DesktopComposerDraftPersistence(dataDir, secretBox), scope)

    fun get(
        dataDir: File = defaultDesktopDataDir(),
        secretBox: DesktopSecretBox = DesktopSecretBox(dataDir),
    ): ComposerDraftStore = shared ?: synchronized(LOCK) {
        shared ?: create(CoroutineScope(SupervisorJob() + Dispatchers.IO), dataDir, secretBox).also { shared = it }
    }
}

/** Caller holds the store lock when scheduling. Edits during a write enqueue one more snapshot. */
private class DesktopPropertiesWriter(
    private val file: File,
    private val lock: Any,
    private val props: Properties,
    private val title: String,
    private val executor: ExecutorService,
) {
    private var pending = false

    fun scheduleLocked() {
        if (pending) return
        pending = true
        executor.execute {
            val snapshot = synchronized(lock) {
                pending = false
                props.clone() as Properties
            }
            runCatching {
                val out = ByteArrayOutputStream()
                out.writer(Charsets.UTF_8).use { snapshot.store(it, title) }
                atomicWriteBytes(file, out.toByteArray(), ownerOnly = true)
            }
        }
    }

    fun flushSync(timeoutMs: Long) {
        runCatching { executor.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS) }
    }
}

/**
 * Lightweight atomic [Properties]-backed preferences store for Desktop.
 */
class DesktopPrefs(
    private val dataDir: File = defaultDesktopDataDir(),
) {
    private val file = File(dataDir, "prefs.properties")
    private val lock = Any()
    private val props = Properties()
    private val writer = DesktopPropertiesWriter(file, lock, props, "Trefoil Desktop Preferences", writerExecutor)

    init {
        synchronized(lock) {
            if (file.isFile) {
                runCatching { file.bufferedReader(Charsets.UTF_8).use { props.load(it) } }
            }
        }
    }

    var lastEnvironmentId: String?
        get() = getString(KEY_LAST_ENVIRONMENT_ID)
        set(value) = setString(KEY_LAST_ENVIRONMENT_ID, value)

    var hideTestFiles: Boolean
        get() = getBoolean(KEY_HIDE_TEST_FILES, false)
        set(value) = setBoolean(KEY_HIDE_TEST_FILES, value)

    var hideViewedFiles: Boolean
        get() = getBoolean(KEY_HIDE_VIEWED_FILES, false)
        set(value) = setBoolean(KEY_HIDE_VIEWED_FILES, value)

    var limitOrder: String?
        get() = getString(KEY_LIMIT_ARC_ORDER)
        set(value) = setString(KEY_LIMIT_ARC_ORDER, value)

    var leftSidebarWidthDp: Float?
        get() = getString(KEY_LEFT_SIDEBAR_WIDTH_DP)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
        set(value) = setString(KEY_LEFT_SIDEBAR_WIDTH_DP, value?.takeIf { it.isFinite() && it > 0f }?.toString())

    var rightPanelWidthDp: Float?
        get() = getString(KEY_RIGHT_PANEL_WIDTH_DP)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
        set(value) = setString(KEY_RIGHT_PANEL_WIDTH_DP, value?.takeIf { it.isFinite() && it > 0f }?.toString())

    val clientActivityId: String
        get() = synchronized(lock) {
            props.getProperty(KEY_CLIENT_ACTIVITY_ID)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also {
                props.setProperty(KEY_CLIENT_ACTIVITY_ID, it)
                writer.scheduleLocked()
            }
        }

    fun getLastThreadId(environmentId: String): String? =
        getString(KEY_LAST_THREAD_PREFIX + environmentId)

    fun setLastThreadId(environmentId: String, threadId: String?) =
        setString(KEY_LAST_THREAD_PREFIX + environmentId, threadId)

    fun getString(key: String, default: String? = null): String? = synchronized(lock) {
        props.getProperty(key) ?: default
    }

    fun setString(key: String, value: String?) {
        synchronized(lock) {
            if (props.getProperty(key) == value) return
            if (value == null) props.remove(key) else props.setProperty(key, value)
            writer.scheduleLocked()
        }
    }

    fun getBoolean(key: String, default: Boolean = false): Boolean = synchronized(lock) {
        props.getProperty(key)?.toBooleanStrictOrNull() ?: default
    }

    fun setBoolean(key: String, value: Boolean) {
        synchronized(lock) {
            val encoded = value.toString()
            if (props.getProperty(key) == encoded) return
            props.setProperty(key, encoded)
            writer.scheduleLocked()
        }
    }

    fun getLong(key: String, default: Long = 0L): Long = synchronized(lock) {
        props.getProperty(key)?.toLongOrNull() ?: default
    }

    fun setLong(key: String, value: Long) {
        synchronized(lock) {
            val encoded = value.toString()
            if (props.getProperty(key) == encoded) return
            props.setProperty(key, encoded)
            writer.scheduleLocked()
        }
    }

    fun edit(block: (MutableMap<String, String>) -> Unit) {
        synchronized(lock) {
            val snapshot = LinkedHashMap<String, String>(props.size)
            for (name in props.stringPropertyNames()) {
                props.getProperty(name)?.let { snapshot[name] = it }
            }
            val edited = LinkedHashMap(snapshot)
            block(edited)
            if (edited == snapshot) return
            props.clear()
            edited.forEach { (k, v) -> props.setProperty(k, v) }
            writer.scheduleLocked()
        }
    }

    fun remove(key: String) = synchronized(lock) {
        if (props.remove(key) != null) writer.scheduleLocked()
    }

    fun flushSync(timeoutMs: Long = 1_500L) = writer.flushSync(timeoutMs)

    companion object {
        private const val KEY_LAST_ENVIRONMENT_ID = "lastEnvironmentId"
        private const val KEY_LAST_THREAD_PREFIX = "lastThreadId_"
        private const val KEY_CLIENT_ACTIVITY_ID = "client_activity_id"
        private const val KEY_HIDE_TEST_FILES = "hideTestFiles"
        private const val KEY_HIDE_VIEWED_FILES = "prHideViewedFiles"
        private const val KEY_LIMIT_ARC_ORDER = "limitArcOrder"
        private const val KEY_LEFT_SIDEBAR_WIDTH_DP = "desktop_left_sidebar_width_dp"
        private const val KEY_RIGHT_PANEL_WIDTH_DP = "desktop_right_panel_width_dp"

        private val writerExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-desktop-prefs-writer").apply { isDaemon = true }
            }
        }
    }
}

/**
 * Dedicated lightweight preference store for desktop pane widths so the window shell (`Main.kt`)
 * can load and persist split-pane widths independently without colliding with [DesktopPrefs]'s
 * `prefs.properties` writer.
 */
class DesktopPaneLayoutStore(
    private val dataDir: File = defaultDesktopDataDir(),
) {
    private val file = File(dataDir, "desktop-pane-layout.properties")
    private val lock = Any()
    private val props = Properties()
    private val writer = DesktopPropertiesWriter(file, lock, props, "Trefoil Desktop Pane Layout", writerExecutor)

    init {
        synchronized(lock) {
            if (file.isFile) {
                runCatching { file.bufferedReader(Charsets.UTF_8).use { props.load(it) } }
            }
        }
    }

    fun loadLeftSidebarWidthDp(): Float? = synchronized(lock) {
        props.getProperty(KEY_LEFT_WIDTH)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    fun saveLeftSidebarWidthDp(widthDp: Float?) {
        val sanitized = widthDp?.takeIf { it.isFinite() && it > 0f }?.let { String.format(java.util.Locale.ROOT, "%.1f", it) }
        synchronized(lock) {
            if (props.getProperty(KEY_LEFT_WIDTH) == sanitized) return
            if (sanitized == null) props.remove(KEY_LEFT_WIDTH) else props.setProperty(KEY_LEFT_WIDTH, sanitized)
            writer.scheduleLocked()
        }
    }

    fun loadRightPanelWidthDp(): Float? = synchronized(lock) {
        props.getProperty(KEY_RIGHT_WIDTH)?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    fun saveRightPanelWidthDp(widthDp: Float?) {
        val sanitized = widthDp?.takeIf { it.isFinite() && it > 0f }?.let { String.format(java.util.Locale.ROOT, "%.1f", it) }
        synchronized(lock) {
            if (props.getProperty(KEY_RIGHT_WIDTH) == sanitized) return
            if (sanitized == null) props.remove(KEY_RIGHT_WIDTH) else props.setProperty(KEY_RIGHT_WIDTH, sanitized)
            writer.scheduleLocked()
        }
    }

    fun flushSync(timeoutMs: Long = 1_500L) = writer.flushSync(timeoutMs)

    private companion object {
        const val KEY_LEFT_WIDTH = "left_sidebar_width_dp"
        const val KEY_RIGHT_WIDTH = "right_panel_width_dp"

        val writerExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-desktop-pane-layout").apply { isDaemon = true }
            }
        }
    }
}

internal enum class DesktopRenderApi(val propertyValue: String, val skikoValue: String?) {
    AUTO("AUTO", null),
    DIRECT3D("DIRECT3D", "DIRECT3D"),
    OPENGL("OPENGL", "OPENGL");

    companion object {
        fun fromProperty(raw: String?): DesktopRenderApi = when (raw?.trim()?.uppercase(java.util.Locale.ROOT)) {
            DIRECT3D.propertyValue -> DIRECT3D
            OPENGL.propertyValue -> OPENGL
            else -> AUTO
        }
    }
}

internal data class DesktopRenderConfig(
    val renderApi: DesktopRenderApi = DesktopRenderApi.AUTO,
    val d3dSyncLiveResize: Boolean = false,
)

/**
 * Lightweight startup rendering config stored in `desktop-render.properties`.
 * Read before Compose/AWT window initialization and updated from Desktop Diagnostics.
 */
internal class DesktopRenderConfigStore(
    dataDir: File = defaultDesktopDataDir(),
) {
    private val file = File(dataDir, RENDER_CONFIG_FILE)
    private val lock = Any()

    fun load(): DesktopRenderConfig = synchronized(lock) {
        if (!file.isFile) return@synchronized DesktopRenderConfig()
        runCatching {
            val props = Properties()
            file.bufferedReader(Charsets.UTF_8).use { props.load(it) }
            DesktopRenderConfig(
                renderApi = DesktopRenderApi.fromProperty(props.getProperty(KEY_RENDER_API)),
                d3dSyncLiveResize = props.getProperty(KEY_D3D_SYNC_LIVE_RESIZE)?.trim()?.toBooleanStrictOrNull() ?: false,
            )
        }.getOrDefault(DesktopRenderConfig())
    }

    fun save(config: DesktopRenderConfig) = synchronized(lock) {
        val props = Properties().apply {
            setProperty(KEY_RENDER_API, config.renderApi.propertyValue)
            setProperty(KEY_D3D_SYNC_LIVE_RESIZE, config.d3dSyncLiveResize.toString())
        }
        val out = ByteArrayOutputStream()
        out.writer(Charsets.UTF_8).use { props.store(it, "Temu3Code Desktop Render Settings") }
        atomicWriteBytes(file, out.toByteArray(), ownerOnly = false)
    }

    companion object {
        internal const val RENDER_CONFIG_FILE = "desktop-render.properties"
        internal const val KEY_RENDER_API = "render_api"
        internal const val KEY_D3D_SYNC_LIVE_RESIZE = "d3d_sync_live_resize"
        internal const val SKIKO_RENDER_API_PROP = "skiko.renderApi"
        internal const val SKIKO_D3D_SYNC_LIVE_RESIZE_PROP = "skiko.rendering.windows.direct3DSynchronousLiveResize"
    }
}

internal fun applyDesktopRenderProperties(
    config: DesktopRenderConfig,
    properties: Properties = System.getProperties(),
    isWindows: Boolean = IS_WINDOWS_OS,
    refreshHz: Int = 0,
    architecture: String = System.getProperty("os.arch", ""),
) {
    // Skiko batches Windows GL swaps and waits for the compositor via DwmFlush.
    // Prefer that path on fast displays, leaving ordinary and unknown rates on
    // the platform default. Windows ARM has no Skiko OpenGL backend.
    val windowsX64 = isWindows && isX64(architecture)
    val api = when {
        isWindows && !windowsX64 && config.renderApi == DesktopRenderApi.OPENGL -> DesktopRenderApi.AUTO
        config.renderApi != DesktopRenderApi.AUTO -> config.renderApi
        windowsX64 && refreshHz >= 90 -> DesktopRenderApi.OPENGL
        else -> DesktopRenderApi.AUTO
    }
    api.skikoValue?.let { value ->
        properties.putIfAbsent(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP, value)
    }
    if (isWindows) {
        properties.putIfAbsent(
            DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP,
            config.d3dSyncLiveResize.toString(),
        )
    }
}

internal fun isX64(architecture: String = System.getProperty("os.arch", "")): Boolean =
    architecture.equals("amd64", ignoreCase = true) || architecture.equals("x86_64", ignoreCase = true)

private val HEX_CHARS = "0123456789abcdef".toCharArray()

private fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
    val chars = CharArray(digest.size * 2)
    for (i in digest.indices) {
        val v = digest[i].toInt() and 0xFF
        chars[i * 2] = HEX_CHARS[v ushr 4]
        chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
    }
    return String(chars)
}
