package com.docnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class WriteState { Pending, Writing, Done }

/**
 * A SOAP section while the model drafts it: placeholder bars → live text → done.
 * Deliberately static (no infinite animations): on big.LITTLE phones continuous
 * frames steal CPU from the model's threads and made generation ~40% slower.
 * The only updates are one recomposition per generated token.
 */
@Composable
fun WritingSection(label: String, text: String, state: WriteState) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = if (state == WriteState.Pending) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            when (state) {
                WriteState.Writing -> Icon(Icons.Filled.Edit, "Writing", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                WriteState.Done -> Icon(Icons.Filled.CheckCircle, "Done", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                WriteState.Pending -> {}
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .padding(16.dp),
        ) {
            when {
                state == WriteState.Pending || (state == WriteState.Writing && text.isBlank()) -> Placeholder()
                else -> Text(
                    text.ifBlank { "Not documented." } + if (state == WriteState.Writing) " ▍" else "",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun Placeholder() {
    val color = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(0.92f, 0.75f, 0.55f).forEach { w ->
            Box(Modifier.fillMaxWidth(w).height(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
        }
    }
}
