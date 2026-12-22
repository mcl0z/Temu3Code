package com.tajchert.trefoil.security

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.crypto.AEADBadTagException

/**
 * Encrypted lightweight snapshot store for recently active threads, keyed by `(environmentId, threadId)`.
 * Keeps at most [maxEntries] (default 3) snapshots on disk in `noBackupFilesDir/thread-snapshots.v1/`, sealed with
 * AES-GCM under an AndroidKeyStore key (`trefoil.thread-snapshot.v1`) via [ShellCacheCipher] and [SecretEnvelope].
 *
 * Payloads exceeding [maxBytes] (default 512 KB) are skipped without touching existing entries. Corrupt, tampered,
 * or oversized files are discarded on read and return `null`; transient Keystore or I/O failures return `null`
 * safely without throwing. All disk operations are serialized under a process-wide lock, and [writeAsync]/[clearAsync]
 * run sequentially on a single daemon thread. Never logs, and no conversation or id content appears in file names.
 */
class EncryptedThreadSnapshotStore internal constructor(
    directory: () -> File,
    private val cipher: ShellCacheCipher,
    private val maxBytes: Int = MAX_SNAPSHOT_BYTES,
    private val maxEntries: Int = MAX_RECENT_THREADS,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    internal constructor(
        dir: File,
        cipher: ShellCacheCipher,
        maxBytes: Int = MAX_SNAPSHOT_BYTES,
        maxEntries: Int = MAX_RECENT_THREADS,
        clockMillis: () -> Long = System::currentTimeMillis,
    ) : this({ dir }, cipher, maxBytes, maxEntries, clockMillis)

    companion object {
        private val LOCK = Any()
        private val KEY = ProcessKeyCache { keystoreKey("trefoil.thread-snapshot.v1") }
        private const val ENVELOPE_OVERHEAD = 1 + 12 + 16
        const val MAX_SNAPSHOT_BYTES = 512 * 1024
        const val MAX_RECENT_THREADS = 3

        @Volatile private var shared: EncryptedThreadSnapshotStore? = null

        private val writerExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-thread-snapshot").apply { isDaemon = true }
            }
        }

        /** Process-wide store; touches neither disk nor Keystore until first operation. */
        fun get(context: Context): EncryptedThreadSnapshotStore = shared ?: synchronized(LOCK) {
            val app = context.applicationContext
            shared ?: EncryptedThreadSnapshotStore(
                { File(app.noBackupFilesDir, "thread-snapshots.v1") },
                ShellCacheCipher(KEY),
            ).also { shared = it }
        }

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

        internal fun envPrefix(environmentId: String): String = sha256Hex(environmentId) + "_"

        internal fun fileName(environmentId: String, threadId: String): String =
            envPrefix(environmentId) + sha256Hex(threadId) + ".bin"

        private fun aad(environmentId: String, threadId: String): ByteArray =
            "trefoil.thread-snapshot.v1:${Uri.encode(environmentId)}/${Uri.encode(threadId)}".encodeToByteArray()
    }

    private val dir: File by lazy(directory)
    private var accessCounter = 0L
    private val accessOrder = HashMap<String, Long>()

    private fun file(name: String) = AtomicFile(File(dir, name))

    fun read(environmentId: String, threadId: String): ByteArray? {
        if (environmentId.isBlank() || threadId.isBlank()) return null
        return synchronized(LOCK) {
            val name = fileName(environmentId, threadId)
            val atomic = file(name)
            val bytes = try {
                atomic.openRead().use { readAtMost(it, maxBytes + ENVELOPE_OVERHEAD) }
            } catch (_: FileNotFoundException) {
                return@synchronized null
            } catch (_: Exception) {
                return@synchronized null
            }
            if (bytes == null) {
                atomic.delete()
                accessOrder.remove(name)
                return@synchronized null
            }
            val plaintext = try {
                cipher.open(bytes, aad(environmentId, threadId))
            } catch (_: IllegalArgumentException) {
                atomic.delete()
                accessOrder.remove(name)
                return@synchronized null
            } catch (_: AEADBadTagException) {
                atomic.delete()
                accessOrder.remove(name)
                return@synchronized null
            } catch (_: Exception) {
                return@synchronized null
            }
            touch(name, atomic.baseFile)
            plaintext
        }
    }

    fun write(environmentId: String, threadId: String, payload: ByteArray) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        if (payload.isEmpty() || payload.size > maxBytes) return
        synchronized(LOCK) {
            val sealed = try {
                cipher.seal(payload, aad(environmentId, threadId))
            } catch (_: Exception) {
                return@synchronized
            }
            try {
                dir.mkdirs()
                val name = fileName(environmentId, threadId)
                val atomic = file(name)
                val stream = atomic.startWrite()
                try {
                    stream.write(sealed)
                    atomic.finishWrite(stream)
                } catch (e: Exception) {
                    atomic.failWrite(stream)
                    throw e
                }
                touch(name, atomic.baseFile)
                trimExcessLocked()
            } catch (_: Exception) {
                // Best-effort snapshot cache: never fail caller on storage or Keystore error.
            }
        }
    }

    /** Callers must pass an exclusively owned [payload] array that will not be mutated afterwards. */
    fun writeAsync(environmentId: String, threadId: String, payload: ByteArray) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        if (payload.isEmpty() || payload.size > maxBytes) return
        writerExecutor.execute { write(environmentId, threadId, payload) }
    }

    fun clear(environmentId: String) {
        if (environmentId.isBlank()) return
        synchronized(LOCK) {
            val prefix = envPrefix(environmentId)
            dir.listFiles()?.forEach { candidate ->
                val base = candidate.name.removeSuffix(".bak").removeSuffix(".new")
                if (base.startsWith(prefix)) {
                    candidate.delete()
                    accessOrder.remove(base)
                }
            }
        }
    }

    fun clearAsync(environmentId: String) {
        if (environmentId.isBlank()) return
        writerExecutor.execute { clear(environmentId) }
    }

    private fun touch(name: String, baseFile: File) {
        accessOrder[name] = ++accessCounter
        runCatching { baseFile.setLastModified(clockMillis()) }
    }

    private fun trimExcessLocked() {
        val entries = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".bin") }.orEmpty()
        if (entries.size <= maxEntries) return
        val sorted = entries.sortedWith(
            compareByDescending<File> { it.lastModified() }
                .thenByDescending { accessOrder[it.name] ?: 0L },
        )
        for (stale in sorted.drop(maxEntries)) {
            file(stale.name).delete()
            accessOrder.remove(stale.name)
        }
    }

    private fun readAtMost(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
    }
}
