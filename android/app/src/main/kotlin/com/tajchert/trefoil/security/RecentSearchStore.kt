package com.tajchert.trefoil.security

import android.content.Context
import android.util.AtomicFile
import com.tajchert.trefoil.core.model.rememberSearchQuery
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Seals the history file; replaced in tests, where there is no Android Keystore. */
internal interface SearchCipher {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * The recent thread searches of each machine, newest first, encrypted in `noBackupFilesDir` with its own Keystore
 * AES-GCM key (the [ComposerDraftFileStore] pattern, adapted from Flocket's KeystoreSecretCipher, Apache-2.0).
 * Queries are user content and are never logged. The history is disposable: a file that cannot be read starts over.
 * Every operation runs in order on one background thread, so a search added before the load finished is not lost.
 */
class RecentSearchStore internal constructor(
    context: Context,
    private val cipher: SearchCipher = KeystoreSearchCipher(),
    dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    companion object {
        @Volatile private var store: RecentSearchStore? = null
        /** The process-wide store: it outlives screens, so a write started on the way out of one completes. */
        fun get(context: Context): RecentSearchStore = store ?: synchronized(this) {
            store ?: RecentSearchStore(context.applicationContext).also { store = it }
        }
    }

    private val context = context.applicationContext
    private val file by lazy { AtomicFile(File(this.context.noBackupFilesDir, "recent-searches.v1")) }
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutable = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private var loaded = false
    /** By environment id; empty until [load] or the first change. */
    val searches: StateFlow<Map<String, List<String>>> = mutable.asStateFlow()

    fun load(): Job = change { it }

    fun remember(environmentId: String, query: String): Job = change { all ->
        val next = rememberSearchQuery(all[environmentId].orEmpty(), query)
        if (next.isEmpty()) all else all + (environmentId to next)
    }

    fun clear(environmentId: String): Job = change { it - environmentId }

    private fun change(transform: (Map<String, List<String>>) -> Map<String, List<String>>): Job = scope.launch {
        if (!loaded) {
            // The plaintext preferences an earlier build of this screen wrote.
            context.deleteSharedPreferences("trefoil.search")
            mutable.value = read()
            loaded = true
        }
        val before = mutable.value
        val next = transform(before)
        if (next == before) return@launch
        mutable.value = next
        // A failed write keeps the history for this process only; there is nothing to tell the user.
        runCatching { write(next) }
    }

    private fun read(): Map<String, List<String>> = runCatching {
        val json = JSONObject(cipher.open(file.readFully()).decodeToString())
        json.keys().asSequence().associateWith { key ->
            json.getJSONArray(key).let { array -> List(array.length()) { array.getString(it) } }
        }
    }.getOrDefault(emptyMap())

    private fun write(all: Map<String, List<String>>) {
        if (all.isEmpty()) { file.delete(); return }
        val json = JSONObject().apply { all.forEach { (key, queries) -> put(key, JSONArray(queries)) } }
        val bytes = cipher.seal(json.toString().encodeToByteArray())
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
    }
}

private class KeystoreSearchCipher : SearchCipher {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        KEY.use { cipher.init(Cipher.ENCRYPT_MODE, it) }
        return SecretEnvelope.encode(cipher.iv, cipher.doFinal(plain))
    }

    override fun open(sealed: ByteArray): ByteArray {
        val (nonce, encrypted) = SecretEnvelope.decode(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        KEY.use { cipher.init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(128, nonce)) }
        return cipher.doFinal(encrypted)
    }

    private companion object {
        val KEY = ProcessKeyCache { keystoreKey("trefoil.recent-searches.v1") }
    }
}
