package com.opentune.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.opentune.data.history.History
import com.opentune.ui.browse.SongActions
import com.opentune.ui.components.PageHeader
import com.opentune.ui.components.SongListItem
import com.opentune.ui.browse.ListSearchField
import com.opentune.ui.components.PillSegmented
import androidx.compose.runtime.saveable.rememberSaveable

/** Every stored listen in time order, including repeat listens; no 30-song preview limit. */
@Composable
fun ListeningHistoryScreen(contentPadding: PaddingValues, actions: SongActions, onBack: () -> Unit) {
    val records by History.records.collectAsState()
    val ordered = remember(records) { records.sortedByDescending { it.playedAt } }
    var query by rememberSaveable { mutableStateOf("") }
    var range by rememberSaveable { mutableStateOf(HistoryRange.ALL) }
    val now = remember(records) { System.currentTimeMillis() }
    val visible = remember(ordered, query, range, now) {
        val cutoff = when (range) {
            HistoryRange.TODAY -> java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            HistoryRange.WEEK -> now - 7L * 24 * 60 * 60 * 1000
            HistoryRange.ALL -> Long.MIN_VALUE
        }
        ordered.filter { record ->
            record.playedAt >= cutoff && (query.isBlank() || record.title.contains(query.trim(), true) || record.artist.contains(query.trim(), true) || record.albumName.orEmpty().contains(query.trim(), true))
        }
    }
    val songs = remember(visible) { visible.map { it.toSong() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item { PageHeader("Listening history", onBack = onBack) }
        if (ordered.isNotEmpty()) {
            item { ListSearchField(query, { query = it }, { query = "" }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            item { PillSegmented(HistoryRange.entries, range, { it.label }, { range = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
            item {
                TextButton(onClick = { if (songs.isNotEmpty()) actions.playAll(songs, 0, false, "Listening history") }, enabled = songs.isNotEmpty(), modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("Play ${songs.size} ${if (songs.size == 1) "listen" else "listens"}")
                }
            }
        }
        if (visible.isEmpty()) item {
            Text(if (ordered.isEmpty()) "Your listening history will appear here." else "No listening history matches this search.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
        }
        itemsIndexed(visible, key = { i, record -> "$i:${record.playedAt}:${record.videoId}" }) { i, record ->
            val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
            val day = date.format(java.util.Date(record.playedAt))
            if (i == 0 || day != date.format(java.util.Date(visible[i - 1].playedAt))) {
                Text(day, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
            }
            val song = songs[i]
            SongListItem(song, onClick = { actions.playAll(songs, i, false, "Listening history") }, modifier = Modifier.animateItem(),
                isCurrent = song.videoId == actions.currentVideoId, isPlaying = actions.isPlaying,
                onPlayNext = { actions.playNext(song) }, onAddToQueue = { actions.addToQueue(song) })
        }
    }
}

private enum class HistoryRange(val label: String) {
    TODAY("Today"), WEEK("7 days"), ALL("All time"),
}
