package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.serialization.json.*

/*
 * Turn diffs of the selected thread (`orchestration.getFullThreadDiff` / `getTurnDiff`) and the projection reads behind
 * them (`checkpoints`, `thread.pullRequests`). Diff text, file paths and PR titles are conversation content: nothing
 * here logs them.
 */

/** Parses one diff reply: each part is (repository label or null, unified diff text), in wire order. */
fun interface DiffParser { fun parse(parts: List<Pair<String?, String>>): DiffDocument }

/** A turn diff could not be shown. [message] is safe to display: it never carries the server's error or `cause`. */
class TurnDiffException(message: String) : IllegalStateException(message) {
    companion object {
        const val TOO_LARGE = "Diff too large for mobile"
        const val UNAVAILABLE = "Could not load this diff"
        const val THREAD_CHANGED = "Thread changed; open the diff again"
    }
}

/** The RPC a turn diff needs: turn 1 is the full thread diff up to it, turn n the diff between n-1 and n. */
internal data class TurnDiffRequest(val tag: String, val payload: JsonObject)

internal fun turnDiffRequest(threadId: String, turnCount: Int): TurnDiffRequest {
    require(turnCount >= 1) { "Turns start at 1" }
    return if (turnCount == 1) TurnDiffRequest("orchestration.getFullThreadDiff", buildJsonObject {
        put("threadId", threadId); put("toTurnCount", 1)
    }) else TurnDiffRequest("orchestration.getTurnDiff", buildJsonObject {
        put("threadId", threadId); put("fromTurnCount", turnCount - 1); put("toTurnCount", turnCount); put("ignoreWhitespace", false)
    })
}

private fun JsonObject.repositoryFolder() = string("relativePath").trimEnd('/').takeUnless { it.isEmpty() || it == "." }

/** T3 sends an independent root patch and a patch per tracked folder. Use folder names as
 * parser keys so repositories with the same display name still have distinct paths. */
internal fun turnDiffParts(reply: JsonObject): List<Pair<String?, String>> {
    val root = reply.string("diff")
    val repositories = reply.objects("repositories").filter { it.string("diff").isNotBlank() }
    if (repositories.isEmpty()) return listOf(null to root)
    // Older replies used an aggregate patch plus unscoped parts, sometimes including the root as ".".
    val aggregate = repositories.none { "relativePath" in it } ||
        (repositories.any { it.string("relativePath") == "." } && repositories.any { "repositoryPath" !in it })
    if (aggregate && repositories.size == 1 && root.isNotBlank()) return listOf(null to root)
    return buildList {
        if (!aggregate && root.isNotBlank()) add(null to root)
        for (repo in repositories) {
            val label = repo.repositoryFolder() ?: repo.string("name").ifBlank { null }
            add(label to repo.string("diff"))
        }
    }
}

/** Resolve parsed paths, including rename sources, without modifying quoted Git headers or patch text. */
internal fun parseTurnDiff(reply: JsonObject, parser: DiffParser): DiffDocument {
    val document = parser.parse(turnDiffParts(reply))
    val folders = reply.objects("repositories").mapNotNull { repo ->
        repo.repositoryFolder()?.let { it to repo.string("name").ifBlank { it } }
    }.toMap()
    if (folders.isEmpty()) return document
    return document.copy(files = document.files.map { file ->
        val folder = file.repository ?: return@map file
        val label = folders[folder] ?: return@map file
        file.copy(path = "$folder/${file.path}", oldPath = file.oldPath?.let { "$folder/$it" }, repository = label)
    })
}

/**
 * Parsed turn diffs, per environment, most recently used last: at most [maxDocuments] per environment and [maxRows]
 * rows in total. Memory only. A repository checkpoint may arrive after the root for the same turn.
 */
internal class TurnDiffCache(private val maxDocuments: Int = 6, private val maxRows: Int = 120_000) {
    private data class Key(val threadId: String, val turnCount: Int)
    private data class Entry(val checkpoint: ThreadCheckpoint?, val document: DiffDocument)
    private val environments = linkedMapOf<String, LinkedHashMap<Key, Entry>>()

    @Synchronized fun get(environmentId: String, threadId: String, turnCount: Int, checkpoint: ThreadCheckpoint? = null): DiffDocument? {
        val docs = environments[environmentId] ?: return null
        val key = Key(threadId, turnCount)
        val entry = docs.remove(key) ?: return null
        if (entry.checkpoint != checkpoint) return null
        docs[key] = entry
        return entry.document
    }

    @Synchronized fun put(environmentId: String, threadId: String, turnCount: Int, document: DiffDocument, checkpoint: ThreadCheckpoint? = null) {
        if (document.rows.size > maxRows) return
        val docs = environments.getOrPut(environmentId) { linkedMapOf() }
        val key = Key(threadId, turnCount)
        docs.remove(key)
        docs[key] = Entry(checkpoint, document)
        while (docs.size > maxDocuments) docs.remove(docs.keys.first())
        while (totalRows() > maxRows) evictOldest()
    }

    @Synchronized fun forgetEnvironment(environmentId: String?) { environments.remove(environmentId) }

    /** Drops every environment except [environmentId] (an environment switch). */
    @Synchronized fun retainOnly(environmentId: String?) { environments.keys.retainAll { it == environmentId } }

    @Synchronized fun size(environmentId: String): Int = environments[environmentId]?.size ?: 0

    @Synchronized fun contains(environmentId: String, threadId: String, turnCount: Int): Boolean =
        environments[environmentId]?.containsKey(Key(threadId, turnCount)) == true

    private fun totalRows() = environments.values.sumOf { docs -> docs.values.sumOf { it.document.rows.size } }

    /** Evicts the least recently used document of the environment holding the most rows. */
    private fun evictOldest() {
        val (id, docs) = environments.entries.filter { it.value.isNotEmpty() }
            .maxByOrNull { entry -> entry.value.values.sumOf { it.document.rows.size } }?.toPair() ?: return
        docs.remove(docs.keys.first())
        if (docs.isEmpty()) environments.remove(id)
    }
}

private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
private fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

// The host and the device may have different path conventions. These are display paths for
// matching diffs, never local filesystem paths. Sibling repositories can start with "../".
private fun relativeRepositoryFolder(parent: String, child: String): String? {
    val from = parent.replace('\\', '/').trimEnd('/')
    val to = child.replace('\\', '/').trimEnd('/')
    val windows = from.getOrNull(1) == ':'
    if (parent.isBlank() || child.isBlank()) return null
    if (windows && !from.take(2).equals(to.take(2), ignoreCase = true)) return null
    if (!windows && (parent.first() != '/' || child.first() != '/')) return null
    val a = from.split('/').filter(String::isNotEmpty)
    val b = to.split('/').filter(String::isNotEmpty)
    var common = 0
    while (common < minOf(a.size, b.size) && a[common].equals(b[common], ignoreCase = windows)) common++
    return (List(a.size - common) { ".." } + b.drop(common)).joinToString("/")
}

private fun repositoryFolders(projection: JsonObject): Map<String, String> {
    val scopes = projection.objects("checkpointScopes")
    if (scopes.none { it.text("repositoryPath") != null }) return emptyMap()
    val byId = scopes.associateBy { it.string("id") }
    return buildMap {
        for (scope in scopes) {
            if (scope.text("repositoryPath") == null) continue
            val parent = byId[scope.text("parentScopeId")] ?: continue
            val folder = relativeRepositoryFolder(parent.string("cwd"), scope.string("cwd")) ?: continue
            put(scope.string("id"), folder)
        }
    }
}

private fun JsonObject.checkpointFiles(folder: String): List<CheckpointFile> =
    objects("files").mapNotNull { file ->
        val path = file.text("path")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        CheckpointFile(if (folder.isEmpty()) path else "$folder/$path", file.string("kind"),
            file.int("additions") ?: 0, file.int("deletions") ?: 0)
    }

private fun JsonObject.checkpointTotals() = (this["filesTotal"] as? JsonObject)?.let { total ->
    val count = total.int("count") ?: return@let null
    CheckpointFileTotals(count, total.int("additions") ?: 0, total.int("deletions") ?: 0)
}

/** Repository snapshots have no appRunOrdinal. Join by run id to the root turn even when
 * the thread folder itself isn't a Git repository. Baseline snapshots have no run id. */
internal fun threadCheckpoints(projection: JsonObject): List<ThreadCheckpoint> {
    val checkpoints = projection.objects("checkpoints")
    val folders = repositoryFolders(projection)
    val byRun = if (folders.isEmpty()) emptyMap() else checkpoints.filter {
        it.text("runId") != null && it.string("status") == "ready" && it.string("scopeId") in folders && it.int("appRunOrdinal") == null
    }.groupBy { it.string("runId") }
    return checkpoints.mapNotNull { value ->
        val turn = value.int("appRunOrdinal")?.takeIf { it >= 1 } ?: return@mapNotNull null
        val status = when (value.string("status")) {
            "ready" -> CheckpointStatus.Ready
            "missing" -> CheckpointStatus.Missing
            "error" -> CheckpointStatus.Error
            "stale" -> CheckpointStatus.Stale
            else -> CheckpointStatus.Unknown
        }
        val repositories = byRun[value.text("runId")].orEmpty()
        val files = value.checkpointFiles("")
        val totals = value.checkpointTotals()
        val root = ThreadCheckpoint(value.string("id"), turn, status, files, totals, value.text("capturedAt"))
        if (repositories.isEmpty()) return@mapNotNull root.takeIf { status == CheckpointStatus.Ready || it.fileCount > 0 }
        var count = root.fileCount
        var added = root.additions
        var removed = root.deletions
        val merged = files.toMutableList()
        for (repo in repositories) {
            val entries = repo.checkpointFiles(folders.getValue(repo.string("scopeId")))
            val all = repo.checkpointTotals()
            count += all?.count ?: entries.size
            added += all?.additions ?: entries.sumOf { it.additions }
            removed += all?.deletions ?: entries.sumOf { it.deletions }
            merged.addAll(entries)
        }
        if (status != CheckpointStatus.Ready && count == 0) return@mapNotNull null
        val combined = if (count > merged.size || totals != null) CheckpointFileTotals(count, added, removed) else null
        root.copy(files = merged, filesTotal = combined, hasRepositoryChanges = count > root.fileCount)
    }.sortedBy { it.turnCount }
}

/**
 * Thread `pullRequests` links, without `stack-dismissed` ones (hidden upstream), in wire order. [projectId] is the
 * thread's: links carry none. A link without repository or a positive number is skipped; a malformed snapshot is null.
 */
internal fun threadPullRequestLinks(thread: JsonObject, projectId: String): List<ThreadPullRequest> =
    thread.objects("pullRequests").mapNotNull { link ->
        val source = link.string("source")
        if (source == "stack-dismissed") return@mapNotNull null
        val repository = link.string("repository").trim().ifEmpty { return@mapNotNull null }
        val number = link.int("number")?.takeIf { it > 0 } ?: return@mapNotNull null
        val key = PullRequestKey(projectId, link.text("host")?.trim()?.ifEmpty { null }, repository, number)
        ThreadPullRequest(key, link.string("url"), source, (link["snapshot"] as? JsonObject)?.let(::prSnapshot))
    }

/** Upstream `ThreadPullRequestSnapshot`, read leniently: null without a known state or a title. */
internal fun prSnapshot(value: JsonObject): PrSnapshot? {
    val state = PrState.fromWire(value.text("state")) ?: return null
    val title = value.text("title")?.takeIf { it.isNotBlank() } ?: return null
    val author = (value["author"] as? JsonObject)?.let { actor ->
        val login = actor.text("login")?.takeIf { it.isNotBlank() } ?: return@let null
        PrActor(login, actor.text("name"), actor.bool("isBot") == true)
    }
    return PrSnapshot(
        state = state, title = title,
        headRef = value.string("headBranch"), baseRef = value.string("baseBranch"),
        isDraft = value.bool("isDraft") == true, updatedAt = value.text("updatedAt"), author = author,
        additions = value.int("additions"), deletions = value.int("deletions"), changedFiles = value.int("changedFiles"),
        reviewDecision = PrReviewDecision.fromWire(value.text("reviewDecision")),
        checksState = PrChecksState.fromWire(value.text("checksState")),
        mergeability = value.text("mergeability")?.let(PrMergeability::fromWire),
        rebaseRequired = value.bool("rebaseRequired") == true,
    )
}

/** Placeholder until the T2 parser lands: one document with no rows. */
internal val UnifiedDiffParserAdapter = DiffParser { UnifiedDiffParser.parseRepositories(it) }
