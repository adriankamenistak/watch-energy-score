package com.adrian.watchtasks

import android.app.RemoteInput
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.DatePicker
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SplitCheckboxButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val SYNC_EVERY_MS = 60_000L
private val warning = Color(0xFFF2B8B5)
private val colors = ColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
)

class MainActivity : ComponentActivity() {
    private val vm: TasksViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Sync when the app is opened and keep syncing while it is on screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.sync()
                    delay(SYNC_EVERY_MS)
                }
            }
        }
        setContent {
            MaterialTheme(colorScheme = colors) {
                AppScaffold { if (vm.signedIn) App(vm) else SignIn(vm) }
            }
        }
    }
}

@Composable
private fun App(vm: TasksViewModel) {
    val nav = rememberSwipeDismissableNavController()
    SwipeDismissableNavHost(nav, startDestination = "tasks") {
        composable("tasks") { TasksScreen(vm, openLists = { nav.navigate("lists") }, openTask = { nav.navigate("task/$it") }) }
        composable("lists") { ListsScreen(vm, close = { nav.popBackStack() }) }
        composable("task/{id}") { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            TaskScreen(vm, id, pickDate = { nav.navigate("date/$id") }, close = { nav.popBackStack() })
        }
        composable("date/{id}") { entry ->
            val task = vm.task(entry.arguments?.getString("id").orEmpty())
            DatePicker(
                initialDate = task?.due ?: LocalDate.now(),
                onDatePicked = { date ->
                    task?.let { vm.setDue(it, date) }
                    nav.popBackStack()
                },
            )
        }
    }
}

@Composable
private fun Screen(content: TransformingLazyColumnScope.() -> Unit) {
    val state = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = state) { padding ->
        TransformingLazyColumn(state = state, contentPadding = padding, content = content)
    }
}

private fun TransformingLazyColumnScope.message(text: String, color: Color = Color.Unspecified) = item {
    Text(text, Modifier.fillMaxWidth().padding(8.dp), color = color, textAlign = TextAlign.Center)
}

@Composable
private fun SignIn(vm: TasksViewModel) {
    // The watch freezes the app soon after the screen turns off, which would lose the phone's answer.
    val view = LocalView.current
    DisposableEffect(vm.signingIn) {
        view.keepScreenOn = vm.signingIn
        onDispose { view.keepScreenOn = false }
    }
    Screen { signInItems(vm) }
}

private fun TransformingLazyColumnScope.signInItems(vm: TasksViewModel) {
    item { ListHeader { Text("Tasks") } }
    if (BuildConfig.CLIENT_ID.isEmpty()) {
        message("Google client ID is missing. Add it to local.properties and rebuild.")
        return
    }
    message(if (vm.signingIn) "Continue on your phone…" else "Sign in with Google on your phone")
    vm.error?.let { message(it, warning) }
    item { Button(onClick = vm::signIn, modifier = Modifier.fillMaxWidth()) { Text(if (vm.signingIn) "Try again" else "Sign in") } }
}

@Composable
private fun TasksScreen(vm: TasksViewModel, openLists: () -> Unit, openTask: (String) -> Unit) {
    val addTask = rememberTextInput("New task") { vm.add(it) }
    val open = remember(vm.tasks) { ordered(vm.tasks) }
    Screen {
        item {
            Button(onClick = openLists, colors = ButtonDefaults.childButtonColors(), modifier = Modifier.fillMaxWidth()) {
                Text(
                    (vm.lists.find { it.id == vm.listId }?.title ?: "Tasks") + "  ▾",
                    Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        vm.error?.let { message(it, warning) }
        item { Button(onClick = addTask, modifier = Modifier.fillMaxWidth()) { Text("+  Add a task") } }
        if (open.isEmpty()) message(if (vm.loading) "Loading…" else "All done")
        items(open, key = { it.id }) { TaskRow(it, vm, openTask) }
        item {
            FilledTonalButton(onClick = vm::toggleCompletedSection, modifier = Modifier.fillMaxWidth()) {
                Text(if (vm.completed == null) "Show completed" else "Hide completed")
            }
        }
        vm.completed?.let { done ->
            if (done.isEmpty()) message(if (vm.loading) "Loading…" else "Nothing completed in 30 days")
            items(done, key = { "done-" + it.id }) { TaskRow(it, vm, openTask) }
        }
    }
}

@Composable
private fun TaskRow(task: Task, vm: TasksViewModel, openTask: (String) -> Unit) {
    val today = LocalDate.now()
    val detail = task.due?.let { dueLabel(it, today) } ?: task.notes.ifEmpty { null }
    val overdue = !task.done && task.due?.isBefore(today) == true
    SplitCheckboxButton(
        checked = task.done,
        onCheckedChange = { vm.setDone(task, it) },
        toggleContentDescription = if (task.done) "Mark not completed" else "Mark completed",
        onContainerClick = { openTask(task.id) },
        containerClickLabel = "Details",
        modifier = Modifier.fillMaxWidth().padding(start = if (task.parent != null) 16.dp else 0.dp),
        secondaryLabel = detail?.let {
            { Text(it, color = if (overdue) warning else Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        label = { Text(task.title.ifEmpty { "(No title)" }, maxLines = 3, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun ListsScreen(vm: TasksViewModel, close: () -> Unit) = Screen {
    item { ListHeader { Text("Lists") } }
    items(vm.lists, key = { it.id }) { list ->
        val onClick = {
            vm.openList(list.id)
            close()
        }
        if (list.id == vm.listId) Button(onClick, Modifier.fillMaxWidth()) { Text(list.title) }
        else FilledTonalButton(onClick, Modifier.fillMaxWidth()) { Text(list.title) }
    }
    item {
        Button(vm::signOut, Modifier.fillMaxWidth(), colors = ButtonDefaults.childButtonColors()) { Text("Sign out") }
    }
}

@Composable
private fun TaskScreen(vm: TasksViewModel, id: String, pickDate: () -> Unit, close: () -> Unit) {
    val task = vm.task(id)
    if (task == null) { // completed or deleted on another device
        Screen { message("This task is gone") }
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val editTitle = rememberTextInput("Title") { vm.setTitle(task, it) }
    val editNotes = rememberTextInput("Details") { vm.setNotes(task, it) }
    val addSubtask = rememberTextInput("New subtask") {
        vm.add(it, parent = id)
        close()
    }
    val wide = Modifier.fillMaxWidth()
    Screen {
        item { ListHeader { Text(task.title.ifEmpty { "(No title)" }, textAlign = TextAlign.Center) } }
        item {
            Button(
                onClick = {
                    vm.setDone(task, !task.done)
                    close()
                },
                modifier = wide,
            ) { Text(if (task.done) "Mark not completed" else "Mark completed") }
        }
        item {
            val date = task.due?.let { dueLabel(it, LocalDate.now()) } ?: "None"
            FilledTonalButton(pickDate, wide, secondaryLabel = { Text(date) }) { Text("Date") }
        }
        if (task.due != null) item { FilledTonalButton({ vm.setDue(task, null) }, wide) { Text("Remove date") } }
        item { FilledTonalButton(editNotes, wide, secondaryLabel = { Text(task.notes.ifEmpty { "None" }) }) { Text("Details") } }
        item { FilledTonalButton(editTitle, wide) { Text("Rename") } }
        if (task.parent == null && !task.done) item { FilledTonalButton(addSubtask, wide) { Text("Add subtask") } }
        item { FilledTonalButton({ confirmDelete = true }, wide) { Text("Delete", color = warning) } }
    }
    AlertDialog(
        visible = confirmDelete,
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this task?") },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    confirmDelete = false
                    vm.delete(task)
                    close()
                }
            )
        },
    )
}

/** Opens the watch's own keyboard / voice input. Returns the function that launches it. */
@Composable
private fun rememberTextInput(label: String, onText: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence("text")?.toString()?.trim()
        if (!text.isNullOrEmpty()) onText(text)
    }
    return {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(RemoteInput.Builder("text").setLabel(label).build()))
        launcher.launch(intent)
    }
}
