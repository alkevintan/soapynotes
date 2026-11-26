package com.docnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

enum class SwipeAction { Archive, Delete }

/** Swipe right to archive (or restore), left to delete. The caller offers Undo. */
@Composable
fun SwipeRow(
    archiveLabel: String,
    enabled: Boolean,
    onAction: (SwipeAction) -> Unit,
    content: @Composable () -> Unit,
) {
    // Not saved: LazyColumn keeps saved state per key, so a note restored with Undo would
    // come back already swiped and immediately be archived/deleted again.
    var state: SwipeToDismissBoxState? = null
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        state = rememberSwipeToDismissBoxState()
    }
    val s = state!!
    SwipeBox(s, archiveLabel, enabled, onAction, content)
}

@Composable
private fun SwipeBox(
    state: SwipeToDismissBoxState,
    archiveLabel: String,
    enabled: Boolean,
    onAction: (SwipeAction) -> Unit,
    content: @Composable () -> Unit,
) {
    // Exactly one action per swipe. (SwipeToDismissBox's onDismiss fires again whenever the row
    // recomposes while swiped, and archiving recomposes it: archive → restore → archive….)
    val latest by rememberUpdatedState(onAction)
    // One long-lived collector rather than LaunchedEffect(currentValue): reset() itself changes
    // currentValue, which would cancel that effect mid-animation and leave the row half-swiped.
    LaunchedEffect(state) {
        snapshotFlow { state.currentValue }.collect { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> latest(SwipeAction.Archive)
                SwipeToDismissBoxValue.EndToStart -> latest(SwipeAction.Delete)
                SwipeToDismissBoxValue.Settled -> return@collect
            }
            // Rows that leave the list are disposed first, cancelling this. Rows that stay
            // (search results include archived notes) slide back.
            delay(400)
            state.reset()
        }
    }
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        backgroundContent = {
            val dir = state.dismissDirection
            val archive = dir == SwipeToDismissBoxValue.StartToEnd
            val color = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.secondaryContainer
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                SwipeToDismissBoxValue.Settled -> MaterialTheme.colorScheme.surface
            }
            val onColor = if (archive) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onErrorContainer
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(color).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (archive) Arrangement.Start else Arrangement.End,
            ) {
                if (dir != SwipeToDismissBoxValue.Settled) {
                    Icon(
                        when {
                            !archive -> Icons.Outlined.Delete
                            archiveLabel == "Restore" -> Icons.Outlined.Unarchive
                            else -> Icons.Outlined.Archive
                        },
                        null, tint = onColor,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (archive) archiveLabel else "Delete", color = onColor, style = MaterialTheme.typography.labelLarge)
                }
            }
        },
    ) { content() }
}
