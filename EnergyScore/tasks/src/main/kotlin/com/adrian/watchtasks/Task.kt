package com.adrian.watchtasks

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class TaskList(val id: String, val title: String)

data class Task(
    val id: String,
    val title: String,
    val notes: String,
    val due: LocalDate?,
    val done: Boolean,
    val parent: String?,
    val position: String,
)

fun parseLists(items: JSONArray) = items.objects().map { TaskList(it.getString("id"), it.optString("title")) }

fun parseTasks(items: JSONArray) = items.objects().map {
    Task(
        id = it.getString("id"),
        title = it.optString("title"),
        notes = it.optString("notes"),
        due = it.optString("due").takeIf(String::isNotEmpty)?.let { d -> LocalDate.parse(d.take(10)) },
        done = it.optString("status") == "completed",
        parent = it.optString("parent").ifEmpty { null },
        position = it.optString("position"),
    )
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

/** Google Tasks order: by position, each subtask right under its parent. A subtask whose parent is gone moves to the top level. */
fun ordered(tasks: List<Task>): List<Task> {
    val ids = tasks.mapTo(HashSet()) { it.id }
    val (children, top) = tasks.sortedBy { it.position }.partition { it.parent in ids }
    val byParent = children.groupBy { it.parent }
    return top.flatMap { listOf(it) + byParent[it.id].orEmpty() }
}

/** The API keeps only the date of a due date, so midnight UTC is what Google itself returns. */
fun dueJson(date: LocalDate) = "${date}T00:00:00.000Z"

fun dueLabel(due: LocalDate, today: LocalDate): String = when (due) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> due.format(DateTimeFormatter.ofPattern(if (due.year == today.year) "EEE d MMM" else "d MMM yyyy"))
}
