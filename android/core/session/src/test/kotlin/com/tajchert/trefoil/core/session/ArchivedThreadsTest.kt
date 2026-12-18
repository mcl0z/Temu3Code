package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivedThreadsTest {
    @Test
    fun decodesCompactArchivedShellSnapshotWithIdTableAndSortsNewestFirst() {
        val raw = Json.parseToJsonElement(
            """
            {
              "schemaVersion": 1,
              "snapshotSequence": 42,
              "compactShell": true,
              "ids": ["proj-1", "/work/repo", "t-old", "t-new", "t-del"],
              "projects": [
                { "id": 0, "title": "Repo", "workspaceRoot": 1, "createdAt": "2026-12-01T00:00:00Z" }
              ],
              "threads": [
                {
                  "id": 2,
                  "projectId": 0,
                  "title": "Older archived",
                  "createdAt": "2026-12-01T01:00:00Z",
                  "archivedAt": "2026-12-10T08:00:00Z"
                },
                {
                  "id": 3,
                  "projectId": 0,
                  "title": "Newer archived",
                  "createdAt": "2026-12-02T01:00:00Z",
                  "archivedAt": "2026-12-18T09:00:00Z"
                },
                {
                  "id": 4,
                  "projectId": 0,
                  "title": "Deleted archived",
                  "createdAt": "2026-12-03T01:00:00Z",
                  "archivedAt": "2026-12-18T10:00:00Z",
                  "deletedAt": "2026-12-18T10:05:00Z"
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val fallback = listOf(
            ThreadSummary(
                id = "t-fallback",
                projectId = "proj-1",
                title = "Legacy inline archived",
                archived = true,
                archivedAt = "2026-12-15T12:00:00Z",
            ),
            ThreadSummary(
                id = "t-new",
                projectId = "proj-1",
                title = "Duplicate lower priority",
                archived = true,
                archivedAt = "2026-12-01T00:00:00Z",
            ),
        )

        val (projects, threads) = decodeArchivedShellSnapshot(
            reply = raw,
            parseProject = { obj ->
                Project(
                    id = obj.string("id"),
                    title = obj.string("title"),
                    path = obj.string("workspaceRoot"),
                )
            },
            fallbackArchivedThreads = fallback,
        )

        assertEquals(1, projects.size)
        assertEquals("proj-1", projects.single().id)
        assertEquals("/work/repo", projects.single().path)
        assertEquals(listOf("t-new", "t-fallback", "t-old"), threads.map { it.id })
        assertEquals("Newer archived", threads.first().title)
        assertTrue(threads.all { it.archived })
    }
}
