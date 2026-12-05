package com.tajchert.trefoil.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/** T3 `turnItemNeedsDetailFetch` for notifications: `detailTruncated`, or a blank detail on a shortened command summary. */
class NotificationDetailTest {
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun notification(extra: String) = json("""{"id":"n","type":"notification","status":"completed","updatedAt":"one",$extra}""")
    private val command = """"source":{"kind":"command"}"""

    @Test fun detailTruncatedNeedsAJsonTrue() {
        assertTrue(notificationDetailTruncated(notification(""""detail":"partial","detailTruncated":true""")))
        assertFalse(notificationDetailTruncated(notification(""""detail":"partial","detailTruncated":"true"""")))
        assertFalse(notificationDetailTruncated(notification(""""detail":"full"""")))
        assertFalse("Other kinds never read this flag",
            notificationDetailTruncated(json("""{"id":"c","type":"command_execution","detailTruncated":true}""")))
    }

    @Test fun blankDetailOnAShortenedCommandSummaryNeedsTheFullItem() {
        val summary = """"summary":"Command \"./gradlew te…\" finished (exit 1)""""
        assertTrue(notificationDetailTruncated(notification("""$command,$summary,"runId":"r"""")))
        assertTrue(notificationDetailTruncated(notification("""$command,$summary,"runId":"r","detail":"  """")))
        assertFalse("A run is required", notificationDetailTruncated(notification("""$command,$summary""")))
        assertFalse("A detail is already there", notificationDetailTruncated(notification("""$command,$summary,"runId":"r","detail":"out"""")))
        assertFalse("Only command sources", notificationDetailTruncated(notification(""""source":{"kind":"subagent"},$summary,"runId":"r"""")))
        assertFalse("An unshortened command", notificationDetailTruncated(notification("""$command,"summary":"Command \"ls\" finished","runId":"r"""")))
        for (ending in listOf("failed", "was stopped", "updated", "finished (exit -2)")) {
            assertEquals(ending, "make", truncatedCommandNotificationPrefix(notification("""$command,"summary":"Command \"make…\" $ending"""")))
        }
        assertNull(truncatedCommandNotificationPrefix(notification("""$command,"summary":"Command \"make…\" exploded"""")))
    }

    @Test fun notificationsMapSummaryAndDetail() {
        val activity = toolActivities(json("""{"thread":{"id":"t"},"turnItems":[{"id":"n","type":"notification","status":"completed",
            "summary":"Command \"make…\" failed","detail":"error: boom","detailTruncated":true}]}""")).single()
        assertEquals("Command \"make…\" failed", activity.title)
        assertEquals("error: boom", activity.detail)
        assertTrue(activity.detailTruncated)
    }

    @Test fun hydratingClearsTheFlagAndKeepsItCleared() {
        val projection = json("""{"thread":{"id":"t"},"turnItems":[{"id":"n","type":"notification","status":"completed","updatedAt":"one",
            $command,"summary":"Command \"make…\" failed","runId":"r","detailTruncated":true,"detail":"part"}]}""")
        assertTrue(activityDetailsOmitted(presentationItems(projection).single()))
        val full = json("""{"id":"n","type":"notification","status":"completed","updatedAt":"one","detail":"part and the rest"}""")
        val hydrated = hydrateActivityProjection(projection, "n", full)
        val activity = toolActivities(hydrated).single()
        assertFalse(activity.detailTruncated)
        assertEquals("part and the rest", activity.detail)
        assertFalse(activityDetailsOmitted(presentationItems(hydrated).single()))
        // The same truncated revision again keeps the read body; a newer one drops it.
        assertEquals("part and the rest", toolActivities(retainHydratedActivities(projection, hydrated)).single().detail)
        val newer = json(projection.toString().replace("\"one\"", "\"two\""))
        assertTrue(toolActivities(retainHydratedActivities(newer, hydrated)).single().detailTruncated)
    }

    @Test fun aBlankFullDetailStillCountsAsLoaded() {
        val projection = json("""{"thread":{"id":"t"},"turnItems":[{"id":"n","type":"notification","status":"completed","updatedAt":"one",
            $command,"summary":"Command \"make…\" failed","runId":"r"}]}""")
        val hydrated: JsonObject = hydrateActivityProjection(projection, "n", json("""{"id":"n","type":"notification","status":"completed"}"""))
        assertFalse(toolActivities(hydrated).single().detailTruncated)
    }
}
