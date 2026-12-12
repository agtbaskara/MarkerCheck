package com.markercheck.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.readingLabel
import com.markercheck.platform.formatTime
import com.markercheck.storage.HistoryEntry
import com.markercheck.storage.HistorySource
import com.markercheck.storage.HistoryStore
import com.markercheck.storage.entryKey

/**
 * Markers read so far (camera and photos), newest first. Stored on the phone
 * only. Long-press a row to remove it; the bin icon clears everything.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(store: HistoryStore) {
    val p = LocalPalette.current
    val entries by store.entries.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<HistoryEntry?>(null) }

    Column(Modifier.fillMaxSize().background(p.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("History", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                Icon(
                    Icons.delete, contentDescription = "Clear history", tint = p.muted,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { confirmClear = true }.padding(4.dp),
                )
            }
        }
        if (entries.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.history, contentDescription = null, Modifier.size(48.dp), tint = p.muted)
                Text("No markers yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "Markers you scan or read from photos show up here.",
                    fontSize = 15.sp, color = p.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            val listState = rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().verticalScrollbar(listState, p.muted), state = listState) {
                itemsIndexed(entries, key = { _, e -> entryKey(e) }) { i, e ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 74.dp), thickness = 0.5.dp, color = p.divider)
                    Row(
                        Modifier.fillMaxWidth().background(p.card)
                            .combinedClickable(onLongClick = { confirmRemove = e }, onClick = {})
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(p.subtle), contentAlignment = Alignment.Center) {
                            Icon(
                                if (e.source == HistorySource.Photo) Icons.gallery else Icons.marker,
                                contentDescription = if (e.source == HistorySource.Photo) "From a photo" else "From the camera",
                                Modifier.size(22.dp), tint = p.text,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(readingLabel(e.reading), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                            if (e.ambiguous) {
                                Text(
                                    "Ambiguous, could also be " + e.alternatives.joinToString(" or ") { readingLabel(it) },
                                    fontSize = 14.sp, color = DarkUi.warning, modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            val detail = buildString {
                                append(formatTime(e.lastSeen))
                                if (e.count > 1) append(" · seen ${e.count}× · first ${formatTime(e.firstSeen)}")
                            }
                            Text(detail, fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear history?",
            text = "This removes every marker in the list.",
            action = "Clear",
            onConfirm = { store.clear() },
            onDismiss = { confirmClear = false },
        )
    }
    confirmRemove?.let { e ->
        ConfirmDialog(
            title = readingLabel(e.reading),
            text = "Remove this marker from the history?",
            action = "Remove",
            onConfirm = { store.remove(e) },
            onDismiss = { confirmRemove = null },
        )
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
