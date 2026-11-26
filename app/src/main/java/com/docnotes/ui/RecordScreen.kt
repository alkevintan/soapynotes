package com.docnotes.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docnotes.AppContainer
import com.docnotes.data.Note
import com.docnotes.dictation.DictationState.Phase
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(c: AppContainer, onBack: () -> Unit, onModels: () -> Unit, onSaved: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by c.dictation.state.collectAsStateWithLifecycle()
    val speech by c.models.speech.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val perms = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true) c.dictation.start() else permissionDenied = true
    }
    fun start() {
        message = null
        if (!c.models.isReady(speech)) { onModels(); return }
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) c.dictation.start() else launcher.launch(perms)
    }
    fun stop() = scope.launch {
        val done = c.dictation.finish()
        if (done.transcript.isBlank()) {
            message = "No speech detected."
            c.dictation.reset()
            return@launch
        }
        val id = c.db.notes().insert(Note(transcript = done.transcript, dictationMs = done.elapsedMs))
        c.dictation.reset()
        if (c.models.isReady(c.models.writer.value)) c.generator.generate(id)
        onSaved(id)
    }

    // Start straight away on first entry.
    LaunchedEffect(Unit) { if (state.phase == Phase.Idle && state.error == null) start() }

    val busy = state.phase in setOf(Phase.Recording, Phase.Paused, Phase.Loading)
    // Live transcription runs while recording; keep it on the fast cores.
    KeepScreenOn(state.phase != Phase.Idle && state.phase != Phase.Done)
    BackHandler(enabled = busy) { confirmDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Dictation") },
                navigationIcon = {
                    IconButton(onClick = { if (busy) confirmDiscard = true else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                formatElapsed(state.elapsedMs),
                style = MaterialTheme.typography.displayMedium,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                when (state.phase) {
                    Phase.Loading -> "Loading…"
                    Phase.Recording -> "Listening"
                    Phase.Paused -> "Paused"
                    Phase.Finishing -> "Finishing transcription…"
                    else -> "Ready"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            LevelMeter(if (state.phase == Phase.Recording) state.level else 0f)
            Spacer(Modifier.height(16.dp))

            Box(
                Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)
            ) {
                val scroll = rememberScrollState()
                LaunchedEffect(state.transcript) { scroll.scrollTo(scroll.maxValue) }
                Column(Modifier.verticalScroll(scroll)) {
                    Text(
                        state.transcript.ifBlank {
                            if (busy) "Speak naturally, in any order." else ""
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (state.transcript.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.pending > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("Transcribing…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            (message ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
            if (state.phase == Phase.Finishing) {
                Text(
                    "Finishing · ${rememberElapsed(state.finishingSince)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state.phase) {
                    Phase.Recording, Phase.Paused -> {
                        OutlinedButton(onClick = {
                            if (state.phase == Phase.Recording) c.dictation.pause() else c.dictation.resume()
                        }) {
                            Icon(if (state.phase == Phase.Recording) Icons.Filled.Pause else Icons.Filled.Mic, null)
                            Text(if (state.phase == Phase.Recording) "  Pause" else "  Resume")
                        }
                        FilledIconButton(
                            onClick = { stop() },
                            modifier = Modifier.size(80.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) { Icon(Icons.Filled.Stop, "Stop and write note", Modifier.size(40.dp)) }
                    }
                    Phase.Loading, Phase.Finishing -> Text("Please wait…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Button(onClick = { start() }) {
                        Icon(Icons.Filled.Mic, null)
                        Text("  Start dictation")
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard dictation?") },
            text = { Text("The recording will be lost.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; c.dictation.discard(); onBack() }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } },
        )
    }
    if (permissionDenied) {
        AlertDialog(
            onDismissRequest = { permissionDenied = false },
            title = { Text("Microphone needed") },
            text = { Text("Required for dictation. Audio stays on this phone.") },
            confirmButton = { TextButton(onClick = { permissionDenied = false }) { Text("OK") } },
        )
    }
}

@Composable
private fun LevelMeter(level: Float) {
    val l = level // raw 10 Hz level, no tweening: keep the CPU for transcription
    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size((64 + 56 * l).dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
        )
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Mic, null, tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

private fun formatElapsed(ms: Long): String = formatDuration(ms).padStart(5, '0')
