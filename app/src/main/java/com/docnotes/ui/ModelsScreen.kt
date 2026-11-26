package com.docnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.foundation.layout.Spacer
import com.docnotes.ThemeMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docnotes.AppContainer
import com.docnotes.models.ModelCatalog
import com.docnotes.models.ModelKind
import com.docnotes.models.ModelSpec
import com.docnotes.models.ModelState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(c: AppContainer, onBack: () -> Unit) {
    val states by c.models.states.collectAsStateWithLifecycle()
    val speech by c.models.speech.collectAsStateWithLifecycle()
    val writer by c.models.writer.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val all by c.models.all.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    if (adding) AddModelDialog(c) { adding = false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = theme == mode,
                        onClick = { c.settings.setTheme(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                    ) { Text(mode.label) }
                }
            }
            Group("Speech model", ModelKind.SPEECH, speech, states, all, c)
            Group("Note model", ModelKind.WRITER, writer, states, all, c)
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Add from Hugging Face")
            }
            Text(
                "Runs on this phone (${c.models.deviceRamGb} GB RAM). Nothing is uploaded." +
                    (c.models.sideloadDir?.let { "\nOffline install: copy model files to ${it.absolutePath}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun Group(title: String, kind: ModelKind, selected: ModelSpec, states: Map<String, ModelState>, all: List<ModelSpec>, c: AppContainer) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    all.filter { it.kind == kind }.forEach { spec ->
        ModelCard(spec, spec.id == selected.id, states[spec.id] ?: ModelState.Missing, c)
    }
}

@Composable
private fun ModelCard(spec: ModelSpec, selected: Boolean, state: ModelState, c: AppContainer) {
    val tooBig = c.models.deviceRamGb < spec.minRamGb
    Card(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { c.models.select(spec) }
    ) {
        Column(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(spec.name, style = MaterialTheme.typography.titleSmall)
                    Text("%.1f GB · %s".format(spec.sizeBytes / 1e9, spec.description), style = MaterialTheme.typography.bodySmall)
                    if (tooBig) Text(
                        "Needs ${spec.minRamGb} GB RAM",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                when (state) {
                    ModelState.Missing -> {
                        Spacer(Modifier.weight(1f))
                        if (spec.custom) TextButton(onClick = { c.models.remove(spec) }) { Text("Remove") }
                        TextButton(onClick = { c.models.download(spec) }) { Text("Download") }
                    }
                    is ModelState.Downloading -> {
                        Column(Modifier.weight(1f)) {
                            LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                            Text("%.0f%%".format(state.fraction * 100), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { c.models.cancel(spec) }) { Text("Cancel") }
                    }
                    ModelState.Verifying -> {
                        Text("Verifying…", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    }
                    ModelState.Ready -> {
                        Text("Installed", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { if (spec.custom) c.models.remove(spec) else c.models.delete(spec) }) {
                            Text(if (spec.custom) "Remove" else "Delete")
                        }
                    }
                    is ModelState.Failed -> {
                        Text(state.message, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error)
                        if (spec.custom) TextButton(onClick = { c.models.remove(spec) }) { Text("Remove") }
                        TextButton(onClick = { c.models.download(spec) }) { Text("Retry") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddModelDialog(c: AppContainer, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Add model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it; error = null },
                    label = { Text("Hugging Face file link") },
                    placeholder = { Text("huggingface.co/…/model.gguf") },
                    singleLine = true,
                    enabled = !busy,
                    isError = error != null,
                    supportingText = { Text(error ?: ".gguf for notes, .bin for speech") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = link.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        runCatching { c.models.addFromHuggingFace(link) }
                            .onSuccess { onDismiss() }
                            .onFailure { error = it.message ?: "Couldn't add model" }
                        busy = false
                    }
                },
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}
