package com.docnotes.ui

import androidx.compose.foundation.background

import androidx.compose.foundation.layout.height

import androidx.compose.ui.res.stringResource
import com.docnotes.R

import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import com.docnotes.data.likePattern
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docnotes.AppContainer
import com.docnotes.data.NoteSummary
import com.docnotes.models.ModelState
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
fun NotesScreen(
    c: AppContainer,
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    onModels: () -> Unit,
    archived: Boolean = false,
    onArchived: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    /**
     * Archives/restores or deletes [targets] (note id → whether it was archived; search results mix
     * both), then offers Undo. If every target is archived, Archive means restore.
     */
    fun act(targets: Map<Long, Boolean>, action: SwipeAction) = scope.launch {
        if (targets.isEmpty()) return@launch
        val dao = c.db.notes()
        val ids = targets.keys
        val n = if (ids.size > 1) "${ids.size} notes" else ""
        val restore = targets.values.all { it }
        // Delete keeps copies in memory so Undo can put them back.
        var deleted = emptyList<com.docnotes.data.Note>()
        val label = when (action) {
            SwipeAction.Archive -> { dao.setArchived(ids, !restore); if (restore) "Restored $n" else "Archived $n" }
            SwipeAction.Delete -> { deleted = dao.getAll(ids); dao.deleteAll(ids); "Deleted $n" }
        }.trim()
        snackbar.currentSnackbarData?.dismiss()
        val r = snackbar.showSnackbar(label, actionLabel = "Undo", duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed) {
            if (action == SwipeAction.Delete) dao.insertAll(deleted)
            else targets.entries.groupBy({ it.value }, { it.key }).forEach { (was, group) -> dao.setArchived(group, was) }
        }
    }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    val selecting = selected.isNotEmpty()
    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val dao = c.db.notes()
    // Debounced so each keystroke doesn't run a full-table scan.
    val notesFlow = remember(dao) {
        snapshotFlow { query.trim() }
            .debounce { if (it.isEmpty()) 0L else 200L }
            .distinctUntilChanged()
            .flatMapLatest { q -> if (q.isEmpty()) dao.observeSummaries(archived) else dao.search(likePattern(q)) }
    }
    // null until the encrypted database answers the first query: show skeleton rows, not "No notes yet."
    val loaded by notesFlow.collectAsStateWithLifecycle(null)
    val notes = loaded.orEmpty()
    val loading = loaded == null
    BackHandler(enabled = searching) { searching = false; query = "" }
    // Registered after search's handler, so Back clears the selection first.
    BackHandler(enabled = selecting) { selected = emptySet() }
    // Drop selected ids that left the list (archived, deleted, filtered out by search).
    androidx.compose.runtime.LaunchedEffect(notes) {
        val present = notes.mapTo(HashSet()) { it.id }
        if (!present.containsAll(selected)) selected = selected.filterTo(HashSet()) { it in present }
    }
    // One formatter for the whole list; creating one per row per frame is expensive.
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val states by c.models.states.collectAsStateWithLifecycle()
    val speech by c.models.speech.collectAsStateWithLifecycle()
    val writer by c.models.writer.collectAsStateWithLifecycle()
    val running by c.generator.running.collectAsStateWithLifecycle()
    val modelsReady = states[speech.id] == ModelState.Ready && states[writer.id] == ModelState.Ready

    Scaffold(
        topBar = {
            if (selecting) {
                val chosen = notes.filter { it.id in selected }
                val allArchived = chosen.isNotEmpty() && chosen.all { it.archived }
                val targets = { chosen.associate { it.id to it.archived } }
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Filled.Close, "Clear selection") }
                    },
                    title = { Text("${selected.size} selected") },
                    actions = {
                        IconButton(onClick = { selected = notes.mapTo(HashSet()) { it.id } }) {
                            Icon(Icons.Filled.SelectAll, "Select all")
                        }
                        IconButton(onClick = { act(targets(), SwipeAction.Archive); selected = emptySet() }) {
                            if (allArchived) Icon(Icons.Outlined.Unarchive, "Restore")
                            else Icon(Icons.Outlined.Archive, "Archive")
                        }
                        IconButton(onClick = { act(targets(), SwipeAction.Delete); selected = emptySet() }) {
                            Icon(Icons.Outlined.Delete, "Delete")
                        }
                    },
                )
            } else if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search")
                        }
                    },
                    title = {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search notes") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    },
                    actions = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear") }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(if (archived) "Archived" else stringResource(R.string.app_name)) },
                    navigationIcon = {
                        if (archived) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                        if (!archived) {
                            IconButton(onClick = onArchived) { Icon(Icons.Outlined.Archive, "Archived") }
                            IconButton(onClick = onModels) { Icon(Icons.Outlined.Settings, "Settings") }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!searching && !archived && !selecting) ExtendedFloatingActionButton(
                onClick = if (modelsReady) onNew else onModels,
                icon = { Icon(Icons.Filled.Mic, null) },
                text = { Text("New dictation") },
            )
        },
        // imePadding: otherwise Undo hides behind the keyboard while searching.
        snackbarHost = { SnackbarHost(snackbar, Modifier.imePadding()) },
    ) { pad ->
        val index = remember(notes) { DateIndex.build(notes, { it.id }, { it.createdAt }) }
        val byId = remember(notes) { notes.associateBy { it.id } }
        val listState = rememberLazyListState()
        val showSetup = !modelsReady && !archived
        val lead = if (showSetup) 1 else 0
        FastScroller(listState, index, lead, Modifier.fillMaxSize().padding(pad)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showSetup) item { SetupCard(onModels) }
                if (loading) {
                    item(key = "skeleton-header") { SkeletonBar(0.3f, 14.dp, Modifier.padding(top = 8.dp, start = 4.dp)) }
                    items(SKELETON_ROWS, key = { "skeleton-$it" }) { SkeletonRow() }
                }
                if (notes.isEmpty() && !showSetup && !loading) item {
                    Text(
                        when {
                            query.isNotBlank() -> "No matches."
                            archived -> "Nothing archived."
                            else -> "No notes yet."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
                items(index.rows, key = { r ->
                    when (r) {
                        is ListRow.Header -> "h-${r.year}-${r.month}"
                        is ListRow.Item -> r.noteId
                    }
                }, contentType = { if (it is ListRow.Header) 0 else 1 }) { r ->
                    when (r) {
                        is ListRow.Header -> Text(
                            DateIndex.monthTitle(r.year, r.month),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                        )
                        is ListRow.Item -> byId[r.noteId]?.let { n ->
                            val generating = n.id in running
                            SwipeRow(
                                archiveLabel = if (n.archived) "Restore" else "Archive",
                                enabled = !generating && !selecting,
                                onAction = { act(mapOf(n.id to n.archived), it) },
                            ) {
                                NoteRow(
                                    n, dateFormat.format(Date(n.createdAt)), generating,
                                    selected = n.id in selected,
                                    onClick = { if (selecting) toggle(n.id) else onOpen(n.id) },
                                    onLongClick = { toggle(n.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupCard(onModels: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Download models", style = MaterialTheme.typography.titleMedium)
                Text("One-time, ~2 GB. Works offline after.", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onModels) { Text("Set up") }
        }
    }
}

@Composable
private fun NoteRow(
    note: NoteSummary,
    date: String,
    generating: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Card(
        Modifier.fillMaxWidth().combinedClickable(
            onClick = onClick,
            onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onLongClick() },
        ),
        colors = if (selected) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                note.title.ifBlank { "Untitled dictation" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                date +
                    when {
                        generating -> " · writing note…"
                        note.archived -> " · archived"
                        !note.hasSoap -> " · transcript only"
                        else -> ""
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                note.preview,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) Icon(
            Icons.Filled.CheckCircle, "Selected",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 16.dp),
        )
        }
    }
}

private const val SKELETON_ROWS = 8

/** Same shape as [NoteRow]: title, date line, two preview lines. Static: no shimmer animation. */
@Composable
private fun SkeletonRow() {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonBar(0.55f, 18.dp)
            SkeletonBar(0.35f, 12.dp)
            SkeletonBar(0.9f, 14.dp)
            SkeletonBar(0.7f, 14.dp)
        }
    }
}

@Composable
private fun SkeletonBar(fraction: Float, height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxWidth(fraction).height(height)
            .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
    )
}
