package com.tajchert.trefoil.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class FallbackModelWireTest {
    @Test fun providerAvailabilityAliasesAndUsageScopesSurviveProjection() {
        val provider = Json.parseToJsonElement("""
            {"instanceId":"fixture","driver":"antigravity","availability":"unavailable","installed":true,
             "models":[{"slug":"gemini-pro","name":"Gemini","aliases":["default",null,1]}],
             "usageLimits":{"checkedAt":"2026-12-27T00:00:00Z","windows":[
               {"id":"one","kind":"other","label":"One","usedPercent":100,"modelIds":["a","b"],"providerIds":["p"]},
               {"id":"two","kind":"other","label":"Two","usedPercent":100,"modelIds":[]}
             ]}}
        """).jsonObject
        val instance = providerInstances(listOf(provider)).single()
        assertEquals("unavailable", instance.availability)
        assertEquals(listOf("default"), catalogModels(listOf(provider)).single().aliases)
        val windows = requireNotNull(instance.usageLimits).windows
        assertEquals(listOf("a", "b"), windows.first().modelIds)
        assertEquals(listOf("p"), windows.first().providerIds)
        assertEquals(emptyList<String>(), windows.last().modelIds)
        assertNull(windows.last().providerIds)
    }
}
