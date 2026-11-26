package com.docnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.docnotes.soap.Grounding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docnotes.AppContainer
import com.docnotes.soap.SoapFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteScreen(c: AppContainer, id: Long, onBack: () -> Unit, onModels: () -> Unit) {
    val vm: NoteViewModel = viewModel(key = "note-$id") { NoteViewModel(c, id) }
    val ctx = LocalContext.current
    val running by c.generator.running.collectAsStateWithLifecycle()
    val errors by c.generator.errors.collectAsStateWithLifecycle()
    val writer by c.models.writer.collectAsStateWithLifecycle()
    val states by c.models.states.collectAsStateWithLifecycle()
    val progress = running[id]
    val generating = progress != null
    var showTranscript by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val note = vm.note

    LaunchedEffect(vm.deleted) { if (vm.deleted) onBack() }
    // With the screen off, phones like the OPPO SD662 run inference ~15x slower.
    KeepScreenOn(generating)

    fun plain() = SoapFormatter.plainText(
        vm.value(Field.Title), vm.value(Field.Subjective), vm.value(Field.Objective),
        vm.value(Field.Assessment), vm.value(Field.Plan),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Note") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { copy(ctx, plain()) }, enabled = note?.hasSoap == true) {
                        Icon(Icons.Filled.ContentCopy, "Copy note")
                    }
                    IconButton(onClick = { share(ctx, plain()) }, enabled = note?.hasSoap == true) {
                        Icon(Icons.Filled.Share, "Share note")
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete note") }
                },
            )
        },
    ) { pad ->
        if (note == null) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = vm.value(Field.Title).ifBlank { progress?.partial?.title.orEmpty() },
                onValueChange = { vm.edit(Field.Title, it) },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            when {
                generating -> Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (progress.loading) "Reading…"
                                else "Writing ${progress.section?.takeIf { it != "title" }?.replaceFirstChar { it.uppercase() } ?: "note"}…",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                rememberElapsed(progress.startedAt),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            )
                        }
                        TextButton(onClick = { c.generator.cancel(id) }, modifier = Modifier.align(Alignment.End)) { Text("Stop") }
                    }
                }
                errors[id] != null -> Text("Couldn't write note: ${errors[id]}", color = MaterialTheme.colorScheme.error)
            }

            if (!note.hasSoap && !generating) {
                val ready = states[writer.id] == com.docnotes.models.ModelState.Ready
                Button(onClick = { if (ready) vm.regenerate() else onModels() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.AutoAwesome, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (ready) "Write note" else "Download a note model")
                }
            }

            if (note.hasSoap || generating) {
                if (progress != null) {
                    val p = progress.partial
                    fun st(key: String) = when {
                        key in progress.done -> WriteState.Done
                        key == progress.section -> WriteState.Writing
                        else -> WriteState.Pending
                    }
                    WritingSection("Subjective", p.subjective, st("subjective"))
                    WritingSection("Objective", p.objective, st("objective"))
                    WritingSection("Assessment", p.assessment, st("assessment"))
                    WritingSection("Plan", p.plan, st("plan"))
                } else {
                    val transcript = vm.value(Field.Transcript)
                    val fields = listOf(Field.Subjective, Field.Objective, Field.Assessment, Field.Plan)
                    val flagged = fields.associateWith { f ->
                        val text = vm.value(f)
                        remember(text, transcript) { Grounding.ungrounded(text, transcript) }
                    }
                    Section("Subjective", Field.Subjective, vm, generating, flagged.getValue(Field.Subjective))
                    Section("Objective", Field.Objective, vm, generating, flagged.getValue(Field.Objective))
                    Section("Assessment", Field.Assessment, vm, generating, flagged.getValue(Field.Assessment))
                    Section("Plan", Field.Plan, vm, generating, flagged.getValue(Field.Plan))
                    if (flagged.values.any { it.isNotEmpty() }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                " abc ",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.background(flagColor(), RoundedCornerShape(3.dp)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Not in the transcript. Check before use.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (note.generatedBy.isNotBlank()) {
                    Text(
                        "Drafted by ${note.generatedBy}" +
                            (if (note.generationMs > 0) " in ${formatDuration(note.generationMs)}" else "") +
                            ". Review before use.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!generating) {
                    OutlinedButton(onClick = { vm.regenerate() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.AutoAwesome, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Rewrite")
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Transcript", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { showTranscript = !showTranscript }) {
                    Icon(if (showTranscript || !note.hasSoap) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, "Toggle transcript")
                }
            }
            if (showTranscript || !note.hasSoap) {
                OutlinedTextField(
                    value = vm.value(Field.Transcript),
                    onValueChange = { vm.edit(Field.Transcript, it) },
                    enabled = !generating,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Fix errors, then rewrite.") },
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete note?") },
            text = { Text("This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(label: String, field: Field, vm: NoteViewModel, generating: Boolean, flagged: List<IntRange>) {
    val color = flagColor()
    Column {
        Text(label.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = vm.value(field),
            onValueChange = { vm.edit(field, it) },
            enabled = !generating,
            // Highlights words the transcript doesn't support; display only, the text is unchanged.
            visualTransformation = remember(flagged, color) { HighlightTransformation(flagged, color) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

private fun copy(ctx: Context, text: String) {
    val clip = ClipData.newPlainText("SOAP note", text).apply {
        // Ask the keyboard/clipboard UI not to preview the contents.
        description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    Toast.makeText(ctx, "Note copied", Toast.LENGTH_SHORT).show()
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Share note"))
}

/** Soft amber that reads in both light and dark themes. */
@Composable
private fun flagColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0x66C88A00) else Color(0x55FFB300)

private class HighlightTransformation(private val ranges: List<IntRange>, private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (ranges.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            ranges.forEach { r ->
                if (r.last < text.length) addStyle(SpanStyle(background = color), r.first, r.last + 1)
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is HighlightTransformation && other.ranges == ranges && other.color == color
    override fun hashCode() = ranges.hashCode() * 31 + color.hashCode()
}
