package com.tajchert.trefoil.core.session

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerDiagnosticsTest {
    private fun parse(json: String) = parseServerDiagnostics(Json.parseToJsonElement(json).jsonObject)

    @Test fun keepsOnlyAggregatesIncludingMultiCoreCpuAndLargeResidentMemory() {
        val result = parse(
            """{"readAt":"2026-12-27T12:13:14Z","processCount":3,"totalCpuPercent":215.125,
                "totalRssBytes":5583457484,"error":{"_tag":"None"},
                "processes":[{"name":"private-name","command":"private-argument"}],"extra":1}""",
        )
        assertEquals(ServerDiagnostics(3, 215.125, 5583457484L, Instant.parse("2026-12-27T12:13:14Z")), result)
        assertFalse(result.toString().contains("private-"))
    }

    @Test fun zeroValuesAreValidAndInvalidTimestampsAreNeverShown() {
        val result = parse("""{"processCount":0,"totalCpuPercent":0,"totalRssBytes":0,"readAt":"invalid","error":null}""")
        assertEquals(ServerDiagnostics(0, 0.0, 0L, null), result)
    }

    @Test fun failuresDoNotLeakServerMessagesOrImplyZeroResourceUse() {
        for (payload in listOf(
            """{}""",
            """{"processCount":-1,"totalCpuPercent":0,"totalRssBytes":0}""",
            """{"processCount":1,"totalCpuPercent":1e400,"totalRssBytes":0}""",
            """{"processCount":1,"totalCpuPercent":0,"totalRssBytes":"10"}""",
            """{"processCount":0,"totalCpuPercent":0,"totalRssBytes":0,"error":{"_tag":"Some","value":{"message":"private-error"}}}""",
        )) {
            val error = assertThrows(IllegalArgumentException::class.java) { parse(payload) }
            assertFalse(error.toString().contains("private-error"))
        }
    }

    private fun trace(json: String) = parseServerTraceDiagnostics(Json.parseToJsonElement(json).jsonObject)

    @Test fun traceSummaryRetainsNoPathsCausesOrLogsAndMarksPartialData() {
        val result = trace(
            """{"recordCount":5583457484,"failureCount":2,"interruptionCount":3,"slowSpanCount":4,
                "slowSpanThresholdMs":500,"parseErrorCount":1,"readAt":"2026-12-27T12:13:14Z",
                "partialFailure":{"_tag":"Some","value":true},"error":{"_tag":"Some","value":{
                    "kind":"trace-file-read-failed","message":"private-error"}},
                "traceFilePath":"private-path","scannedFilePaths":["private-path"],
                "latestFailures":[{"cause":"private-cause","traceId":"private-trace"}],
                "latestWarningAndErrorLogs":[{"message":"private-log"}]}""",
        )
        assertEquals(
            ServerTraceDiagnostics.Summary(5583457484L, 2, 3, 4, 500, 1, true, Instant.parse("2026-12-27T12:13:14Z")),
            result,
        )
        assertFalse(result.toString().contains("private-"))
    }

    @Test fun traceReadErrorsAreDistinctFromEmptyTraces() {
        val missing = trace("""{"error":{"_tag":"Some","value":{"kind":"trace-file-not-found","message":"private-path"}}}""")
        assertEquals(ServerTraceDiagnostics.Missing, missing)
        val failed = trace("""{"error":{"_tag":"Some","value":{"kind":"trace-file-read-failed","message":"private-error"}}}""")
        assertEquals(ServerTraceDiagnostics.Unreadable, failed)
        val empty = trace(
            """{"recordCount":0,"failureCount":0,"interruptionCount":0,"slowSpanCount":0,"slowSpanThresholdMs":500,
                "parseErrorCount":0,"partialFailure":{"_tag":"None"},"error":{"_tag":"None"}}""",
        )
        assertEquals(ServerTraceDiagnostics.Summary(0, 0, 0, 0, 500, 0, false, null), empty)
    }

    @Test fun malformedTraceCountersFailWithoutEchoingInput() {
        for (count in listOf("-1", "1.5", "\"private-value\"", "null", "9223372036854775808")) {
            val failure = assertThrows(IllegalArgumentException::class.java) {
                trace("""{"recordCount":$count,"failureCount":0,"interruptionCount":0,"slowSpanCount":0,"slowSpanThresholdMs":10,"parseErrorCount":0}""")
            }
            assertFalse(failure.toString().contains("private-"))
        }
    }
}
