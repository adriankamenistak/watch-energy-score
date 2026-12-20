package com.adrian.watchtasks

import org.json.JSONArray
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TaskTest {
    private val tasks = parseTasks(
        JSONArray(
            """[
            {"id":"b","title":"B","status":"needsAction","position":"00000000000000000002"},
            {"id":"a2","title":"A2","status":"needsAction","position":"00000000000000000001","parent":"a"},
            {"id":"orphan","title":"O","status":"needsAction","position":"00000000000000000003","parent":"gone"},
            {"id":"a","title":"A","status":"needsAction","position":"00000000000000000001","due":"2026-12-24T00:00:00.000Z","notes":"n"},
            {"id":"a1","title":"A1","status":"completed","position":"00000000000000000000","parent":"a"}]"""
        )
    )

    @Test
    fun subtasksFollowTheirParent() {
        assertEquals(listOf("a", "a1", "a2", "b", "orphan"), ordered(tasks).map { it.id })
    }

    @Test
    fun parsesFields() {
        val a = tasks.first { it.id == "a" }
        assertEquals(LocalDate.of(2026, 12, 24), a.due)
        assertEquals("2026-12-24T00:00:00.000Z", dueJson(a.due!!))
        assertEquals("n", a.notes)
        assertNull(a.parent)
        assertNull(tasks.first { it.id == "b" }.due)
        assertEquals(listOf("a1"), tasks.filter { it.done }.map { it.id })
    }

    @Test
    fun dueLabels() {
        val today = LocalDate.of(2026, 12, 31)
        assertEquals("Today", dueLabel(today, today))
        assertEquals("Tomorrow", dueLabel(LocalDate.of(2027, 1, 1), today))
        assertEquals("Yesterday", dueLabel(LocalDate.of(2026, 12, 30), today))
    }
}
