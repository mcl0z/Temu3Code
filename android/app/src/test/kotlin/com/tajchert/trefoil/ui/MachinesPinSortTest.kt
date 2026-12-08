package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.SavedEnvironment
import org.junit.Assert.assertEquals
import org.junit.Test

class MachinesPinSortTest {
    private fun env(id: String, name: String = id) =
        SavedEnvironment(id = id, name = name, baseUrl = "https://$id.test", accessToken = "tok-$id")

    @Test fun emptyListRemainsEmpty() {
        assertEquals(emptyList<SavedEnvironment>(), sortMachinesByPinned(emptyList(), setOf("a")))
        assertEquals(emptyList<SavedEnvironment>(), sortMachinesByPinned(emptyList(), emptySet()))
    }

    @Test fun noPinnedIdsPreservesOriginalOrder() {
        val saved = listOf(env("a"), env("b"), env("c"))
        assertEquals(listOf("a", "b", "c"), sortMachinesByPinned(saved, emptySet()).map { it.id })
    }

    @Test fun pinnedEnvironmentsMoveToFrontPreservingRelativeOrder() {
        val saved = listOf(env("a"), env("b"), env("c"), env("d"), env("e"))
        val sorted = sortMachinesByPinned(saved, setOf("d", "b"))
        assertEquals(listOf("b", "d", "a", "c", "e"), sorted.map { it.id })
        // Input list is untouched (pure function).
        assertEquals(listOf("a", "b", "c", "d", "e"), saved.map { it.id })
    }

    @Test fun unknownPinnedIdsAreIgnoredWithoutAffectingValidPins() {
        val saved = listOf(env("a"), env("b"), env("c"))
        assertEquals(listOf("c", "a", "b"), sortMachinesByPinned(saved, setOf("ghost", "c", "missing")).map { it.id })
        assertEquals(listOf("a", "b", "c"), sortMachinesByPinned(saved, setOf("ghost", "missing")).map { it.id })
    }

    @Test fun allPinnedPreservesOriginalOrder() {
        val saved = listOf(env("a"), env("b"), env("c"))
        assertEquals(listOf("a", "b", "c"), sortMachinesByPinned(saved, setOf("c", "a", "b")).map { it.id })
    }

    @Test fun singleElementListWorksRegardlessOfPinState() {
        val saved = listOf(env("only"))
        assertEquals(listOf("only"), sortMachinesByPinned(saved, setOf("only")).map { it.id })
        assertEquals(listOf("only"), sortMachinesByPinned(saved, emptySet()).map { it.id })
    }
}
