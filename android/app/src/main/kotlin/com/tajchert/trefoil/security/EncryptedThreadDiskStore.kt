package com.tajchert.trefoil.security

import android.content.Context
import android.util.AtomicFile
import com.tajchert.trefoil.core.session.CachedThreadWindow
import com.tajchert.trefoil.core.session.ThreadDiskCodec
import com.tajchert.trefoil.core.session.ThreadDiskSequencer
import com.tajchert.trefoil.core.session.ThreadDiskStore
import com.tajchert.trefoil.core.session.ThreadDiskTicket
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Encrypted on-disk copies of opened threads (their last known window: messages, tool output, titles): one [AtomicFile]
 * per (environment, thread) in `noBackupFilesDir/thread-cache.v1/<sha256(environment)>/<sha256(thread)>.bin`, holding a
 * [SecretEnvelope] of the gzipped [ThreadDiskCodec] JSON under its own Keystore AES-GCM key ([ShellCacheCipher], the
 * [EnvironmentVault] pattern adapted from Flocket's KeystoreSecretCipher, Apache-2.0). The AAD binds each file to its
 * environment and thread, so a file moved to another name does not open.
 *
 * Bounded as one least recently used set across environments by [maxEntries] files and [maxTotalBytes] stored bytes;
 * reads and writes make an entry the most recent (file modification time, so the order survives a restart).
 * Never logs, and no content reaches a file name or exception message.
 */
class EncryptedThreadDiskStore internal constructor(
    directory: () -> File,
    private val cipher: ShellCacheCipher,
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxTotalBytes: Long = MAX_TOTAL_BYTES,
    private val maxJsonBytes: Int = ThreadDiskCodec.MAX_JSON_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) : ThreadDiskStore {
    internal constructor(
        dir: File,
        cipher: ShellCacheCipher,
        maxEntries: Int = MAX_ENTRIES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        maxJsonBytes: Int = ThreadDiskCodec.MAX_JSON_BYTES,
        clock: () -> Long = System::currentTimeMillis,
    ) : this({ dir }, cipher, maxEntries, maxTotalBytes, maxJsonBytes, clock)

    companion object {
        const val MAX_ENTRIES = 20
        const val MAX_TOTAL_BYTES = 8L * 1024 * 1024
        private val LOCK = Any()
        /** Last modification time handed out (under [LOCK]), so touches stay strictly ordered within a process. */
        private var lastStamp = 0L
        /** Monotonic per-entry write generation (under [LOCK]) so concurrent writes within the same second are never misclassified as stale. */
        private var writeSeq = 0L
        private val fileWriteSeq = HashMap<File, Long>()
        private val KEY = ProcessKeyCache { keystoreKey("trefoil.thread-cache.v1") }
        /** Version byte, GCM nonce and tag around the ciphertext ([SecretEnvelope]). */
        private const val ENVELOPE_OVERHEAD = 1 + 12 + 16
        @Volatile private var shared: EncryptedThreadDiskStore? = null

        /** The process-wide store; nothing touches the disk or the Keystore until its first operation. */
        fun get(context: Context): EncryptedThreadDiskStore = shared ?: synchronized(LOCK) {
            val app = context.applicationContext
            shared ?: EncryptedThreadDiskStore(
                { File(app.noBackupFilesDir, "thread-cache.v1") },
                ShellCacheCipher(KEY),
            ).also { shared = it }
        }

        private val HEX_CHARS = "0123456789abcdef".toCharArray()

        internal fun hash(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
            val chars = CharArray(digest.size * 2)
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                chars[i * 2] = HEX_CHARS[v ushr 4]
                chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
            }
            return String(chars)
        }

        private fun aad(environmentId: String, threadId: String) =
            "trefoil.thread-cache.v1:$environmentId\u0000$threadId".encodeToByteArray()
    }

    private val dir: File by lazy(directory)
    private val sequencer = ThreadDiskSequencer()
    /** Whether [lastStamp] has been raised past this directory's newest entry. */
    private var seeded = false

    internal fun environmentDir(environmentId: String) = File(dir, hash(environmentId))
    internal fun entryFile(environmentId: String, threadId: String) = File(environmentDir(environmentId), hash(threadId) + ".bin")

    override fun ticket(environmentId: String) = sequencer.ticket(environmentId)
    override fun valid(environmentId: String, ticket: ThreadDiskTicket) = sequencer.valid(environmentId, ticket)
    override fun valid(environmentId: String, threadId: String, ticket: ThreadDiskTicket) = sequencer.valid(environmentId, threadId, ticket)

    override suspend fun contains(environmentId: String, threadId: String): Boolean =
        withContext(Dispatchers.IO) {
            val target = entryFile(environmentId, threadId)
            target.isFile || File(target.path + ".bak").isFile
        }

    override suspend fun read(environmentId: String, threadId: String): CachedThreadWindow? = withContext(Dispatchers.IO) {
        val target = entryFile(environmentId, threadId)
        val (bytes, seqBefore, readLen) = synchronized(LOCK) {
            seed()
            val seqBefore = fileWriteSeq[target] ?: 0L
            val bytes = try {
                AtomicFile(target).openRead().use { readAtMost(it, maxJsonBytes + maxJsonBytes / 64 + 1024 + ENVELOPE_OVERHEAD) }
            } catch (_: FileNotFoundException) {
                return@withContext null
            } catch (_: Exception) {
                return@withContext null
            }
            if (bytes == null) {
                fileWriteSeq[target] = ++writeSeq
                AtomicFile(target).delete()
                return@withContext null
            }
            Triple(bytes, seqBefore, bytes.size.toLong())
        }
        val plaintext = try {
            cipher.open(bytes, aad(environmentId, threadId))
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: AEADBadTagException) {
            null
        } catch (_: Exception) {
            // The Keystore may be briefly unavailable: keep the file for the next open.
            return@withContext null
        }
        val window = plaintext?.let { ThreadDiskCodec.decode(it, environmentId, threadId, maxJsonBytes) }
        val readDigest = if (window == null) sha256Bytes(bytes) else null
        synchronized(LOCK) {
            if ((fileWriteSeq[target] ?: 0L) == seqBefore) {
                if (window == null) {
                    val stillSameCorruptFile = target.isFile &&
                        target.length() == readLen &&
                        runCatching {
                            AtomicFile(target).openRead().use { current ->
                                readAtMost(current, bytes.size)?.let { MessageDigest.isEqual(sha256Bytes(it), readDigest) } == true
                            }
                        }.getOrDefault(false)
                    if (stillSameCorruptFile) {
                        fileWriteSeq[target] = ++writeSeq
                        AtomicFile(target).delete()
                    }
                } else {
                    touch(target)
                }
            }
        }
        window
    }

    override suspend fun write(window: CachedThreadWindow, ticket: ThreadDiskTicket): Boolean =
        writePrepared(window, ticket, preparedGzip = null, rawJsonBytes = -1)

    override suspend fun writePrepared(
        window: CachedThreadWindow,
        ticket: ThreadDiskTicket,
        preparedGzip: ByteArray?,
        rawJsonBytes: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        val env = window.environmentId
        val thread = window.threadId
        if (!sequencer.mayCommit(env, thread, ticket)) return@withContext false
        val encoded = when {
            rawJsonBytes > maxJsonBytes -> null
            preparedGzip != null -> preparedGzip
            rawJsonBytes >= 0 && maxJsonBytes <= ThreadDiskCodec.MAX_JSON_BYTES -> null
            else -> ThreadDiskCodec.encode(window, maxJsonBytes)
        }
        val sealed = encoded?.let { cipher.seal(it, aad(env, thread)) }
        synchronized(LOCK) {
            if (!sequencer.mayCommit(env, thread, ticket)) return@synchronized false
            seed()
            val target = entryFile(env, thread)
            val file = AtomicFile(target)
            if (sealed == null || sealed.size > maxTotalBytes) {
                fileWriteSeq[target] = ++writeSeq
                file.delete()
                return@synchronized false
            }
            target.parentFile?.mkdirs()
            val stream = file.startWrite()
            try { stream.write(sealed); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
            val committed = target.exists() && target.length() == sealed.size.toLong()
            if (!committed) return@synchronized false
            fileWriteSeq[target] = ++writeSeq
            sequencer.committed(env, thread, ticket)
            touch(target)
            evict(keep = target)
            true
        }
    }

    override suspend fun delete(environmentId: String, threadId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            sequencer.invalidate(environmentId, threadId)
            val target = entryFile(environmentId, threadId)
            fileWriteSeq[target] = ++writeSeq
            AtomicFile(target).delete()
        }
    }

    override suspend fun retainThreads(environmentId: String, threadIds: Set<String>) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            sequencer.invalidateThreadsExcept(environmentId, threadIds)
            val keep = threadIds.mapTo(HashSet()) { hash(it) }
            environmentDir(environmentId).listFiles()?.forEach { if (it.name.substringBefore('.') !in keep) it.delete() }
            Unit
        }
    }

    override suspend fun deleteEnvironment(environmentId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) { sequencer.invalidate(environmentId); environmentDir(environmentId).deleteRecursively(); Unit }
    }

    override suspend fun retainOnly(environmentIds: Set<String>) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            sequencer.invalidateAllExcept(environmentIds)
            val keep = environmentIds.mapTo(HashSet()) { hash(it) }
            dir.listFiles()?.forEach { if (it.name !in keep) it.deleteRecursively() }
            Unit
        }
    }

    private fun files() = dir.listFiles().orEmpty()
        .filter { it.isDirectory }
        .flatMap { env -> env.listFiles().orEmpty().toList() }
        .filter { it.isFile }

    private fun seed() {
        if (seeded) return
        seeded = true
        files().forEach { file ->
            when {
                file.name.endsWith(".bin") -> lastStamp = maxOf(lastStamp, file.lastModified())
                file.name.endsWith(".bin.bak") -> {
                    // Keep AtomicFile backup files intact so AtomicFile.openRead() can recover interrupted writes.
                    lastStamp = maxOf(lastStamp, file.lastModified())
                }
                else -> file.delete()
            }
        }
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun touch(file: File) {
        lastStamp = maxOf(clock(), lastStamp + 1)
        if (!file.setLastModified(lastStamp)) lastStamp = maxOf(lastStamp, file.lastModified())
    }

    private fun evict(keep: File) {
        val entries = files()
            .filter { it.name.endsWith(".bin") }
            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
            .toMutableList()
        var count = entries.size
        var bytes = entries.sumOf { it.length() }
        val iterator = entries.iterator()
        while ((count > maxEntries || bytes > maxTotalBytes) && iterator.hasNext()) {
            val victim = iterator.next()
            if (victim == keep) continue
            bytes -= victim.length()
            count--
            AtomicFile(victim).delete()
            victim.parentFile?.takeIf { it.listFiles().isNullOrEmpty() }?.delete()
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
