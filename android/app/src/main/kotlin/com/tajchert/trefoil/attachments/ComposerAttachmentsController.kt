/* Composer attachment uploads adapted from T3 Code (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.attachments

import com.tajchert.trefoil.core.model.AttachmentUploadSpec
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.core.model.UploadedAttachment
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.ui.l10n
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * One attachment item attached to a composer draft ([ComposerDraftKey]).
 * Never logs or prints file names/paths in [toString].
 */
data class ComposerAttachment(
    val id: String,
    val name: String,
    val isImage: Boolean,
    val sizeBytes: Long? = null,
    val progress: Float? = null,
    val uploaded: UploadedAttachment? = null,
    val error: String? = null,
    val sending: Boolean = false,
) {
    val pending: Boolean get() = uploaded == null && error == null
    val failed: Boolean get() = uploaded == null && error != null

    override fun toString() =
        "ComposerAttachment(id=$id, isImage=$isImage, sizeBytes=$sizeBytes, progress=$progress, ready=${uploaded != null}, failed=$failed, sending=$sending)"
}

/**
 * Local pick waiting to be uploaded via [TrefoilClient.uploadAttachment].
 * [prepare] returns the validated [AttachmentUploadSpec] and a reusable [InputStream] factory so
 * an upload broken by a lost connection can restart cleanly without re-picking.
 */
class AttachmentPick(
    val name: String,
    val isImage: Boolean,
    val prepare: suspend () -> Pair<AttachmentUploadSpec, () -> InputStream>,
    val discard: (final: Boolean) -> Unit = {},
)

/** Chip error shown when a thread moved to another machine ([ComposerAttachmentsController.move]). */
internal fun attachmentMovedMessage(): String = l10n("Thread moved. Retry to upload", "对话已迁移至其他机器，请重试上传")

/** Why a composer with these attachments cannot send yet, or null when it can. */
fun attachmentSendHold(attachments: List<ComposerAttachment>): String? = when {
    attachments.any { it.pending } -> l10n("Wait for attachments to finish uploading", "请等待附件上传完成")
    attachments.any { it.failed } -> l10n("Retry or remove failed attachments", "请重试或移除上传失败的附件")
    else -> null
}

/**
 * Attachments per composer draft ([ComposerDraftKey]).
 * Each pick is prepared and uploaded on its draft's environment (at most two concurrent uploads);
 * waits until the target machine is connected and writable, and automatically restarts uploads
 * interrupted by a lost connection up to [MAX_RESTARTS] times. Removing an uploaded attachment
 * releases it via [TrefoilClient.discardAttachment].
 *
 * Local adaptation: uses Temu3Code's `TrefoilClient.uploadAttachment(spec, openInput, environmentId, threadId, onProgress)`
 * and `TrefoilClient.discardAttachment(attachmentId, environmentId)` signatures.
 */
class ComposerAttachmentsController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
) {
    private val _state = MutableStateFlow<Map<ComposerDraftKey, List<ComposerAttachment>>>(emptyMap())
    val state: StateFlow<Map<ComposerDraftKey, List<ComposerAttachment>>> = _state.asStateFlow()

    private val uploads = Semaphore(2)
    private val jobs = HashMap<String, Job>()
    private val picks = HashMap<String, AttachmentPick>()

    /** Adds [pick] to [key] and begins uploading once the machine is ready. Returns the local attachment id. */
    fun add(key: ComposerDraftKey, pick: AttachmentPick): String {
        val id = UUID.randomUUID().toString()
        picks[id] = pick
        val item = ComposerAttachment(id = id, name = pick.name, isImage = pick.isImage)
        _state.update { current -> current + (key to (current[key].orEmpty() + item)) }
        start(key, id)
        return id
    }

    /** Retries a failed upload (including one moved to another machine). */
    fun retry(key: ComposerDraftKey, id: String) {
        val item = find(key, id) ?: return
        if (item.uploaded != null || item.sending || item.pending || picks[id] == null) return
        change(key, id) { it.copy(progress = null, error = null) }
        start(key, id)
    }

    /** Removes [id] from [key], cancelling any in-flight upload and discarding the server copy if uploaded. */
    fun remove(key: ComposerDraftKey, id: String) {
        val item = find(key, id) ?: return
        jobs.remove(id)?.cancel()
        picks.remove(id)?.discard(true)
        _state.update { current -> current.dropItems(key) { it.id == id } }
        item.uploaded?.let { uploaded ->
            scope.launch { withContext(NonCancellable) { runCatching { client.discardAttachment(uploaded.id, key.environmentId) } } }
        }
    }

    /** The machine was removed: stops and drops every attachment of its drafts. */
    fun forget(environmentId: String) {
        val gone = _state.value.filterKeys { it.environmentId == environmentId }
        gone.values.flatten().forEach { jobs.remove(it.id)?.cancel(); picks.remove(it.id)?.discard(true) }
        _state.update { it - gone.keys }
    }

    /** The uploaded attachments to send with [key]'s message; null while any is still uploading or failed. */
    fun ready(key: ComposerDraftKey): List<UploadedAttachment>? {
        val items = _state.value[key].orEmpty()
        if (items.any { it.uploaded == null }) return null
        return items.mapNotNull { it.uploaded }
    }

    /** Marks the currently uploaded attachments for [key] as sending so they cannot be moved or retried mid-send. */
    fun sending(key: ComposerDraftKey, ids: Set<String>, active: Boolean) {
        _state.update { current ->
            current[key]?.let { list ->
                current + (key to list.map { if (it.id in ids) it.copy(sending = active) else it })
            } ?: current
        }
    }

    /** Drops exactly the uploaded attachments identified by [uploadedIds] after a send was accepted. */
    fun sent(key: ComposerDraftKey, uploadedIds: Set<String>) {
        if (uploadedIds.isEmpty()) return
        val gone = _state.value[key].orEmpty().filter { it.uploaded?.id in uploadedIds }.map { it.id }.toSet()
        if (gone.isEmpty()) return
        gone.forEach { jobs.remove(it)?.cancel(); picks.remove(it)?.discard(true) }
        _state.update { current -> current.dropItems(key) { it.id in gone } }
    }

    /** Whether [from]'s attachments can [move] to [to] now: [to] has none, and none of [from]'s is in a message being sent or still being picked. */
    fun canMove(from: ComposerDraftKey, to: ComposerDraftKey): Boolean =
        from != to && _state.value[to].isNullOrEmpty() && _state.value[from].orEmpty().none { it.sending || picks[it.id] == null }

    /**
     * Moves [from]'s attachments to [to] on another machine, or returns false and changes nothing when [canMove] says no.
     * An upload belongs to the machine it went to, so each chip waits for Retry to upload its pick again; until then the send holds.
     */
    fun move(from: ComposerDraftKey, to: ComposerDraftKey): Boolean {
        val items = _state.value[from].orEmpty()
        if (items.isEmpty() || !canMove(from, to)) return false
        val movedMessage = attachmentMovedMessage()
        items.forEach { jobs.remove(it.id)?.cancel() }
        _state.update { it - from + (to to items.map { item -> item.copy(uploaded = null, progress = null, error = movedMessage) }) }
        items.mapNotNull { it.uploaded }.forEach { uploaded ->
            scope.launch { withContext(NonCancellable) { runCatching { client.discardAttachment(uploaded.id, from.environmentId) } } }
        }
        return true
    }

    private fun start(key: ComposerDraftKey, id: String) {
        val pick = picks[id] ?: return
        jobs[id]?.cancel()
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            var uploaded: UploadedAttachment? = null
            var committed = false
            try {
                val result = upload(key, id, pick)
                uploaded = result
                if (find(key, id) == null) {
                    withContext(NonCancellable) { runCatching { client.discardAttachment(result.id, key.environmentId) } }
                    committed = true
                    return@launch
                }
                change(key, id) { it.copy(uploaded = result, progress = 1f, error = null) }
                committed = true
            } catch (e: CancellationException) {
                val orphan = uploaded
                if (orphan != null && !committed) {
                    withContext(NonCancellable) { runCatching { client.discardAttachment(orphan.id, key.environmentId) } }
                }
                throw e
            } catch (e: Exception) {
                val fallback = l10n("Upload failed. Tap to retry.", "上传失败，请点击重试。")
                change(key, id) { it.copy(progress = null, error = e.message?.takeIf { m -> m.isNotBlank() } ?: fallback) }
            } finally {
                if (jobs[id] === job) jobs.remove(id)
            }
        }
        jobs[id] = job
        job.start()
    }

    /**
     * Uploads [pick] once its machine takes uploads, and starts over (a new upload slot, never a message) when that
     * stopped being true under the attempt: up to [MAX_RESTARTS] times. All waiting happens outside the permit.
     */
    private suspend fun upload(key: ComposerDraftKey, id: String, pick: AttachmentPick): UploadedAttachment = coroutineScope {
        val environmentId = key.environmentId
        val threadId = (key as? ComposerDraftKey.Reply)?.threadId
        var prepared: Pair<AttachmentUploadSpec, () -> InputStream>? = null
        var restarts = 0
        var uploaded: UploadedAttachment? = null
        while (uploaded == null) {
            client.state.first { it.takesUploads(environmentId) || it.uploadRefusal(environmentId) != null }
                .uploadRefusal(environmentId)?.let { error(it) }
            val lost = AtomicBoolean()
            try {
                uploaded = uploads.withPermit {
                    // Unconfined, so a drop and reconnect in quick succession is not conflated away.
                    val watch = launch(Dispatchers.Unconfined) {
                        client.state.collect { if (!it.takesUploads(environmentId)) lost.set(true) }
                    }
                    try {
                        val source = prepared ?: pick.prepare().also { prepared = it }
                        // Gone while this one queued or was read: wait again, which costs no restart.
                        if (!client.state.value.takesUploads(environmentId)) return@withPermit null
                        lost.set(false)
                        val (spec, openInput) = source
                        change(key, id) { it.copy(sizeBytes = spec.sizeBytes, progress = 0f) }
                        client.uploadAttachment(spec, openInput, environmentId, threadId) { progress ->
                            val fraction = if (progress.totalBytes > 0) {
                                (progress.bytesUploaded.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
                            } else 0f
                            change(key, id) {
                                if (it.progress == null || fraction - it.progress >= 0.01f || fraction == 1f) it.copy(progress = fraction)
                                else it
                            }
                        }
                    } finally {
                        watch.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (prepared == null || restarts == MAX_RESTARTS || !(lost.get() || !client.state.value.takesUploads(environmentId))) throw e
                restarts++
                change(key, id) { it.copy(progress = null) }
            }
        }
        uploaded
    }

    private fun ClientState.reaches(environmentId: String) =
        environment?.id == environmentId && connection == ConnectionStatus.Connected

    private fun ClientState.takesUploads(environmentId: String) =
        reaches(environmentId) && canWriteThreads

    /** Why [environmentId], connected with its shell in, will not take an upload; null while it may still. */
    private fun ClientState.uploadRefusal(environmentId: String): String? = when {
        !reaches(environmentId) || !shellLive || takesUploads(environmentId) -> null
        else -> l10n("This connection cannot change threads.", "当前连接无权修改对话。")
    }

    private fun find(key: ComposerDraftKey, id: String) = _state.value[key]?.firstOrNull { it.id == id }

    private fun change(key: ComposerDraftKey, id: String, transform: (ComposerAttachment) -> ComposerAttachment) =
        _state.update { current ->
            current[key]?.let { list -> current + (key to list.map { if (it.id == id) transform(it) else it }) } ?: current
        }

    private fun Map<ComposerDraftKey, List<ComposerAttachment>>.dropItems(
        key: ComposerDraftKey,
        predicate: (ComposerAttachment) -> Boolean,
    ): Map<ComposerDraftKey, List<ComposerAttachment>> {
        val remaining = this[key].orEmpty().filterNot(predicate)
        return if (remaining.isEmpty()) this - key else this + (key to remaining)
    }

    companion object {
        const val MAX_RESTARTS = 3
    }
}
