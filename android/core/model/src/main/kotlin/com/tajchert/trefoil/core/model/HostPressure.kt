/* Host pressure rules adapted from T3 Code `packages/contracts/src/resourceTelemetry.ts` and
 * `packages/client-runtime/src/hostPressureDismissals.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** Whether work on a machine is stalling, by cause; busy is not stalling. Order is severity. */
enum class HostPressureLevel { None, Elevated, Severe }

/** Most actionable first: memory and disk failures end turns, overload only slows them (T3 `HOST_PRESSURE_KINDS`). */
enum class HostPressureKind(val wire: String) { Memory("memory"), Disk("disk"), Cpu("cpu"), Io("io") }

/** One of the largest agents by the resource under pressure. [threadId] is null for a process several threads share. */
data class HostPressureAgent(val threadId: String?, val agent: String, val memoryBytes: Long, val cpuCores: Double?)

/**
 * The host's `hostPressureUpdated` payload. Live state only: it is never cached and is dropped with the connection or
 * the config stream, since a stale sample is not a current warning.
 *
 * [severeSince] is when each severe kind became severe (server epoch ms); a new time is a new episode. Null from a
 * server that does not send it, which makes the end of an episode unknowable.
 */
data class HostPressure(
    val memory: HostPressureLevel = HostPressureLevel.None,
    val cpu: HostPressureLevel = HostPressureLevel.None,
    val io: HostPressureLevel = HostPressureLevel.None,
    val disk: HostPressureLevel = HostPressureLevel.None,
    val diskFreeBytes: Long? = null,
    val heaviestAgents: List<HostPressureAgent> = emptyList(),
    val severeSince: Map<HostPressureKind, Long>? = null,
) {
    fun level(kind: HostPressureKind): HostPressureLevel = when (kind) {
        HostPressureKind.Memory -> memory
        HostPressureKind.Disk -> disk
        HostPressureKind.Cpu -> cpu
        HostPressureKind.Io -> io
    }

    /** Severe kinds, most actionable first (T3 `severeHostPressureKinds`). */
    val severeKinds: List<HostPressureKind> get() = HostPressureKind.entries.filter { level(it) == HostPressureLevel.Severe }

    /** What [heaviestAgents] is ranked by: the more pressured of memory and CPU, memory on a tie (T3 `hostPressureRanking`). */
    val ranking: HostPressureKind get() = if (cpu > memory) HostPressureKind.Cpu else HostPressureKind.Memory

    /** The episode of [kind]: its `severeSince`, or null when the server does not send it. */
    fun episode(kind: HostPressureKind): Long? = severeSince?.get(kind)

    /**
     * The agent of thread [threadId] when it is among the heaviest while memory or CPU is severe (T3
     * `hostPressureCulprit`); null otherwise.
     */
    fun culprit(threadId: String): HostPressureAgent? =
        if (memory != HostPressureLevel.Severe && cpu != HostPressureLevel.Severe) null
        else heaviestAgents.firstOrNull { it.threadId == threadId }
}

/** One severe kind hidden on this device. [until] null hides it until [since]'s episode ends. */
data class HostPressureDismissal(val kind: HostPressureKind, val since: Long?, val until: Long?)

/**
 * The severe kinds of [pressure] not hidden. A timed hide lasts until its time; "until it clears" covers one episode, so
 * the problem returning (a new `severeSince`) shows it again (T3 `shownHostPressureKinds`).
 */
fun shownHostPressureKinds(dismissals: List<HostPressureDismissal>, pressure: HostPressure, now: Long): List<HostPressureKind> =
    pressure.severeKinds.filter { kind ->
        dismissals.none { it.kind == kind && (if (it.until == null) it.since == pressure.episode(kind) else now < it.until) }
    }

/** Without episode times the end of a problem is unknowable, so only timed hides are offered (T3 `canHideHostPressureUntilClear`). */
fun canHideHostPressureUntilClear(pressure: HostPressure): Boolean = pressure.severeSince != null

private const val HOUR_MS = 60L * 60 * 1000

/**
 * Hides [kinds] (the ones the notice displayed, not recomputed here) for their current episode, or for an hour when
 * the server sends no episode times. Expired hides are dropped (T3 `hideHostPressure`).
 */
fun hideHostPressure(dismissals: List<HostPressureDismissal>, pressure: HostPressure, kinds: List<HostPressureKind>, now: Long): List<HostPressureDismissal> {
    val added = kinds.map { kind ->
        val since = pressure.episode(kind)
        HostPressureDismissal(kind, since, until = if (since == null) now + HOUR_MS else null)
    }
    return dismissals.filter { d -> added.none { it.kind == d.kind } && (d.until == null || now < d.until) } + added
}
