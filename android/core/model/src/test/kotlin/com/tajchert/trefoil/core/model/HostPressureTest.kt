package com.tajchert.trefoil.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostPressureTest {
    private val severe = HostPressureLevel.Severe
    private val elevated = HostPressureLevel.Elevated
    private fun agent(thread: String?, name: String = "claude") = HostPressureAgent(thread, name, 1_000, null)

    @Test fun severeKindsAreListedMostActionableFirstAndElevatedIsNotSevere() {
        val pressure = HostPressure(memory = severe, cpu = severe, io = severe, disk = severe)
        assertEquals(listOf(HostPressureKind.Memory, HostPressureKind.Disk, HostPressureKind.Cpu, HostPressureKind.Io), pressure.severeKinds)
        assertEquals(emptyList<HostPressureKind>(), HostPressure(memory = elevated, cpu = elevated).severeKinds)
    }

    @Test fun rankingFollowsTheMorePressuredOfMemoryAndCpuWithMemoryOnATie() {
        assertEquals(HostPressureKind.Memory, HostPressure(memory = severe, cpu = severe).ranking)
        assertEquals(HostPressureKind.Cpu, HostPressure(memory = elevated, cpu = severe).ranking)
        assertEquals(HostPressureKind.Memory, HostPressure().ranking)
    }

    @Test fun culpritIsTheThreadsAgentOnlyWhileMemoryOrCpuIsSevere() {
        val agents = listOf(agent(null, "codex"), agent("t1"), agent("t2"))
        assertEquals("t1", HostPressure(memory = severe, heaviestAgents = agents).culprit("t1")?.threadId)
        assertEquals("t2", HostPressure(cpu = severe, heaviestAgents = agents).culprit("t2")?.threadId)
        assertNull("Elevated pressure names no culprit", HostPressure(memory = elevated, cpu = elevated, heaviestAgents = agents).culprit("t1"))
        assertNull("Disk or IO pressure names no culprit", HostPressure(disk = severe, io = severe, heaviestAgents = agents).culprit("t1"))
        assertNull("A shared process belongs to no thread", HostPressure(memory = severe, heaviestAgents = agents).culprit("codex"))
        assertNull(HostPressure(memory = severe, heaviestAgents = agents).culprit("other"))
    }

    @Test fun hidingUntilClearCoversOneEpisodeAndANewSeverelySinceShowsItAgain() {
        val first = HostPressure(memory = severe, disk = severe, severeSince = mapOf(HostPressureKind.Memory to 100L, HostPressureKind.Disk to 200L))
        assertTrue(canHideHostPressureUntilClear(first))
        val hidden = hideHostPressure(emptyList(), first, listOf(HostPressureKind.Memory), now = 1_000)
        assertEquals(listOf(HostPressureKind.Disk), shownHostPressureKinds(hidden, first, now = 2_000))
        // Hours later the same episode stays hidden; the problem returning is a new episode.
        assertEquals(listOf(HostPressureKind.Disk), shownHostPressureKinds(hidden, first, now = 10 * 3_600_000L))
        val returned = first.copy(severeSince = mapOf(HostPressureKind.Memory to 900L, HostPressureKind.Disk to 200L))
        assertEquals(listOf(HostPressureKind.Memory, HostPressureKind.Disk).sorted(), shownHostPressureKinds(hidden, returned, now = 2_000).sorted())
    }

    @Test fun withoutEpisodeTimesOnlyATimedHideIsOfferedAndItExpires() {
        val pressure = HostPressure(memory = severe)
        assertFalse(canHideHostPressureUntilClear(pressure))
        val hidden = hideHostPressure(emptyList(), pressure, listOf(HostPressureKind.Memory), now = 1_000)
        assertEquals(HostPressureDismissal(HostPressureKind.Memory, since = null, until = 1_000 + 3_600_000), hidden.single())
        assertEquals(emptyList<HostPressureKind>(), shownHostPressureKinds(hidden, pressure, now = 1_000 + 3_599_999))
        assertEquals(listOf(HostPressureKind.Memory), shownHostPressureKinds(hidden, pressure, now = 1_000 + 3_600_000))
        // Hiding again replaces the kind's hide and drops expired ones.
        val again = hideHostPressure(hidden, pressure, listOf(HostPressureKind.Memory), now = 5_000_000)
        assertEquals(listOf(5_000_000 + 3_600_000L), again.map { it.until })
    }

    @Test fun aKindThatIsNotSevereIsNeverShown() {
        val pressure = HostPressure(memory = elevated, severeSince = emptyMap())
        assertEquals(emptyList<HostPressureKind>(), shownHostPressureKinds(emptyList(), pressure, now = 0))
    }

    private fun List<HostPressureKind>.sorted() = sortedBy { it.ordinal }
}
