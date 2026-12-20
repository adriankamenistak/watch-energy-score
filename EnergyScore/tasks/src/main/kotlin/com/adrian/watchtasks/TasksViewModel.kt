package com.adrian.watchtasks

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

class TasksViewModel(app: Application) : AndroidViewModel(app) {
    private val google = GoogleTasks(app)
    private val cache = app.getSharedPreferences("cache", Context.MODE_PRIVATE) // last sync, shown until the next one lands
    private val network = Mutex() // one request chain at a time, so edits reach Google in the order they were made
    private var pendingEdits = 0
    private var signInJob: Job? = null

    var signedIn by mutableStateOf(google.signedIn)
        private set
    var signingIn by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var lists by mutableStateOf(parseLists(cached("lists")))
        private set
    var listId by mutableStateOf(cache.getString("listId", null))
        private set
    var tasks by mutableStateOf(listId?.let { parseTasks(cached(it)) }.orEmpty())
        private set
    var completed by mutableStateOf<List<Task>?>(null) // null = section closed
        private set

    private fun cached(key: String) = JSONArray(cache.getString(key, null) ?: "[]")

    fun signIn() {
        signInJob?.cancel() // the phone reports nothing if its page was just closed, so a new tap starts over
        signingIn = true
        signInJob = viewModelScope.launch {
            attempt { google.signIn() }
            signingIn = false
            if (signedIn) sync()
        }
    }

    fun signOut() {
        google.signOut()
        cache.edit { clear() }
        lists = emptyList()
        listId = null
        tasks = emptyList()
        completed = null
        error = null
        signedIn = false
    }

    private fun refresh() = viewModelScope.launch { sync() }

    suspend fun sync() {
        if (!google.signedIn) return
        loading = true
        try {
            attempt { network.withLock { fetch() } }
        } finally {
            loading = false
        }
    }

    private suspend fun fetch() {
        val newLists = google.lists()
        if (!google.signedIn) return // signed out while loading
        cache.edit { putString("lists", newLists.toString()) }
        lists = parseLists(newLists)
        if (lists.none { it.id == listId }) select(lists.firstOrNull()?.id)
        val id = listId ?: return
        val open = google.openTasks(id)
        val done = if (completed != null) parseTasks(google.completedTasks(id)).filter { it.done } else null
        // Skip the result if the user switched list, edited or signed out meanwhile; a newer sync follows.
        if (id != listId || pendingEdits > 0 || !google.signedIn) return
        cache.edit { putString(id, open.toString()) }
        tasks = parseTasks(open)
        if (completed != null && done != null) completed = done
    }

    fun openList(id: String) {
        select(id)
        refresh()
    }

    private fun select(id: String?) {
        listId = id
        cache.edit { putString("listId", id) }
        tasks = id?.let { parseTasks(cached(it)) }.orEmpty()
        completed = null
    }

    fun toggleCompletedSection() {
        completed = if (completed == null) emptyList() else null
        if (completed != null) refresh()
    }

    fun task(id: String) = tasks.find { it.id == id } ?: completed?.find { it.id == id }

    fun add(title: String, parent: String? = null) = edit { google.add(it, title, parent) }

    /** Like Google Tasks, completing a task also completes its subtasks. */
    fun setDone(task: Task, done: Boolean) {
        val family = if (done) tasks.filter { it.parent == task.id } + task else listOf(task)
        val ids = family.map { it.id }
        if (done) {
            tasks = tasks.filter { it.id !in ids }
            completed = completed?.let { old -> family.map { it.copy(done = true) } + old }
        } else {
            completed = completed?.filter { it.id !in ids }
            tasks = tasks + task.copy(done = false)
        }
        val status = JSONObject().put("status", if (done) "completed" else "needsAction")
        if (!done) status.put("completed", JSONObject.NULL)
        edit { list -> ids.forEach { google.patch(list, it, status) } }
    }

    fun setTitle(task: Task, title: String) = change(task.copy(title = title), "title", title)
    fun setNotes(task: Task, notes: String) = change(task.copy(notes = notes), "notes", notes)
    fun setDue(task: Task, due: LocalDate?) = change(task.copy(due = due), "due", due?.let(::dueJson) ?: JSONObject.NULL)

    private fun change(new: Task, field: String, value: Any) {
        tasks = tasks.map { if (it.id == new.id) new else it }
        completed = completed?.map { if (it.id == new.id) new else it }
        edit { google.patch(it, new.id, JSONObject().put(field, value)) }
    }

    fun delete(task: Task) {
        tasks = tasks.filter { it.id != task.id }
        completed = completed?.filter { it.id != task.id }
        edit { google.delete(it, task.id) }
    }

    // shortcut: edits need a connection; a failed one shows an error and the list reverts. Add a queue if offline edits matter.
    private fun edit(call: suspend (listId: String) -> Unit) {
        val list = listId ?: return
        pendingEdits++
        viewModelScope.launch {
            val failure = attempt { network.withLock { call(list) } }
            pendingEdits--
            if (failure != null && list == listId) {
                tasks = parseTasks(cached(list))
                completed = null // not cached, so close it rather than show the failed edit
            }
            sync()
            if (failure != null) Toast.makeText(getApplication(), "Not saved. $failure", Toast.LENGTH_LONG).show()
        }
    }

    /** Runs a network call; shows and returns a readable message if it failed. */
    private suspend fun attempt(block: suspend () -> Unit): String? {
        val message = try {
            block()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            Log.w("Tasks", e)
            "Google error ${e.code}"
        } catch (e: IOException) {
            Log.w("Tasks", e)
            e.message?.takeIf { signingIn } ?: "No connection"
        } catch (e: Exception) {
            Log.e("Tasks", "Unexpected", e)
            "Something went wrong"
        }
        error = message
        signedIn = google.signedIn
        return message
    }
}
