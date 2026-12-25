/* Thread group ordering and row outlines adapted from T3 Code client-runtime `state/threadGroups.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

import kotlinx.serialization.Serializable
import java.util.IdentityHashMap

/**
 * Visual icon override for a [ThreadGroup], matching T3 Code `ProjectIconOverride`
 * (`emoji` | `lucide` with `name` + `color` | `monogram` with `text` + `color`).
 */
@Serializable
data class ThreadGroupIcon(
    /** `"emoji"`, `"lucide"`, or `"monogram"`. */
    val kind: String,
    /** Lucide icon name (kebab-case) when [kind] == `"lucide"`. */
    val name: String? = null,
    /** Emoji glyph when [kind] == `"emoji"`. */
    val emoji: String? = null,
    /** 1–2 grapheme monogram text when [kind] == `"monogram"`. */
    val text: String? = null,
    /** One of T3 Code's 18 `ProjectIconColor` values when [kind] is `"lucide"` or `"monogram"`. */
    val color: String? = null,
) {
    /** Stable key matching T3 `iconKey` for equality and cache keys. */
    fun key(): String = when (kind) {
        "emoji" -> "emoji:${emoji.orEmpty()}"
        "lucide" -> "lucide:${name.orEmpty()}:${color.orEmpty()}"
        "monogram" -> "monogram:${text.orEmpty()}:${color.orEmpty()}"
        else -> "$kind:${name ?: emoji ?: text ?: ""}:${color.orEmpty()}"
    }
}

/** T3 Code `ProjectIconColor` palette names in canonical order. */
val THREAD_GROUP_ICON_COLORS: List<String> = listOf(
    "gray", "red", "orange", "amber", "yellow", "lime",
    "green", "emerald", "teal", "cyan", "sky", "blue",
    "indigo", "violet", "purple", "fuchsia", "pink", "rose",
)

val THREAD_GROUP_ICON_COLOR_SET: Set<String> = THREAD_GROUP_ICON_COLORS.toSet()

/**
 * A group of related threads across projects and machines (T3 `ThreadGroup`).
 * Joined by [id] across environments; [Serializable] for the encrypted shell cache.
 */
@Serializable
data class ThreadGroup(
    val id: String,
    val name: String,
    val icon: ThreadGroupIcon? = null,
)

/** T3 `threadGroupName`: control characters become spaces, trimmed, at most 80 characters; null when nothing is left. */
fun threadGroupName(raw: String): String? =
    raw.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().takeSafeUtf16(80).trim().ifEmpty { null }

/**
 * The groups a thread can join (T3 `listedThreadGroups`): those with an unarchived, unsettled member, one entry per id
 * (preferring a member that has the icon), sorted by name.
 */
fun listedThreadGroups(threads: List<ThreadSummary>): List<ThreadGroup> =
    threadGroups(threads.filter { !it.archived && it.archivedAt == null && it.deletedAt == null }) { it.group }.values
        .filter { members -> members.any { it.settledOverride != "settled" } }
        .map { members -> members.firstNotNullOfOrNull { member -> member.group?.takeIf { it.icon != null } } ?: members[0].group!! }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

/** Outline metadata attached to grouped rows in a thread list section. */
data class ThreadGroupRow(
    val groupId: String,
    /** Group heading (`"<name>  ·  <count>"`) on the first member in the section; null on following members. */
    val heading: String?,
    val isLast: Boolean = false,
    val groupName: String = "",
    val memberCount: Int = 0,
    val icon: ThreadGroupIcon? = null,
)

/** Groups [threads] by `group.id`, preserving each member's relative order. */
fun <T> threadGroups(threads: List<T>, groupOf: (T) -> ThreadGroup?): Map<String, List<T>> {
    val groups = LinkedHashMap<String, MutableList<T>>()
    for (thread in threads) {
        val group = groupOf(thread) ?: continue
        groups.getOrPut(group.id) { mutableListOf() }.add(thread)
    }
    return groups
}

/**
 * Keeps members of each group adjacent in [threads], placing each group at its first member's position
 * (T3 `adjacentGroupMembers`). Returns [threads] unchanged when no thread belongs to a group.
 */
fun <T> adjacentGroupMembers(threads: List<T>, groupOf: (T) -> ThreadGroup?): List<T> {
    val groups = threadGroups(threads, groupOf).toMutableMap()
    if (groups.isEmpty()) return threads
    val result = ArrayList<T>(threads.size)
    for (thread in threads) {
        val group = groupOf(thread)
        if (group == null) {
            result.add(thread)
        } else {
            val members = groups.remove(group.id)
            if (members != null) result.addAll(members)
        }
    }
    return result
}

fun adjacentGroupMembers(threads: List<ThreadSummary>): List<ThreadSummary> =
    adjacentGroupMembers(threads) { it.group }

/**
 * Builds per-row outline metadata for [threads] in a single list section (T3 `threadGroupRows`).
 * Keyed by object identity so duplicate ids across environments never collide.
 */
fun threadGroupRows(threads: List<ThreadSummary>): Map<ThreadSummary, ThreadGroupRow> {
    val groups = threadGroups(threads) { it.group }
    if (groups.isEmpty()) return emptyMap()
    val rows = IdentityHashMap<ThreadSummary, ThreadGroupRow>()
    for ((id, members) in groups) {
        val representative = members.firstOrNull { it.group?.icon != null } ?: members[0]
        val group = representative.group!!
        val name = group.name
        val icon = group.icon
        val count = members.size
        members.forEachIndexed { index, thread ->
            rows[thread] = ThreadGroupRow(
                groupId = id,
                heading = if (index == 0) "$name  ·  $count" else null,
                isLast = index == members.lastIndex,
                groupName = name,
                memberCount = count,
                icon = icon,
            )
        }
    }
    return rows
}
