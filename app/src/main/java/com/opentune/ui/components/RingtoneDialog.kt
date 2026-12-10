package com.opentune.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.opentune.data.Ringtones
import com.opentune.data.model.Song
import com.opentune.data.model.durationMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Sets [song] as the ringtone, notification sound or alarm. Asks for
 * "Modify system settings" the first time, which Android grants on its own
 * settings page, and finishes the job when the user comes back.
 */
@Composable
fun RingtoneDialog(song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasLocalAudio = remember(song.videoId) { Ringtones.hasLocalAudio(song) }
    var kind by remember { mutableStateOf(Ringtones.Kind.RINGTONE) }
    var busy by remember { mutableStateOf(false) }
    var clipMode by remember(song.videoId) { mutableStateOf(false) }
    var durationMs by remember(song.videoId) { mutableStateOf(song.durationMillis()) }
    var startMs by remember(song.videoId) { mutableStateOf(0f) }
    var endMs by remember(song.videoId) { mutableStateOf(minOf(song.durationMillis().let { if (it > 0L) it else 30_000L }, 30_000L).toFloat()) }
    var previewing by remember(song.videoId) { mutableStateOf(false) }
    var loadingPreview by remember(song.videoId) { mutableStateOf(false) }
    val previewPlayer = remember(song.videoId) { MediaPlayer() }
    DisposableEffect(previewPlayer) { onDispose { runCatching { previewPlayer.release() } } }
    LaunchedEffect(previewing, clipMode, startMs, endMs) {
        if (previewing) while (previewPlayer.isPlaying) {
            if (clipMode && previewPlayer.currentPosition >= endMs.toInt()) {
                previewPlayer.pause()
                previewPlayer.seekTo(startMs.toInt())
                previewing = false
                break
            }
            delay(80)
        }
    }

    fun startPreview(seekMs: Int) {
        if (previewing) {
            runCatching { previewPlayer.pause(); previewPlayer.seekTo(seekMs) }
            previewing = false
            return
        }
        if (loadingPreview) return
        loadingPreview = true
        scope.launch {
            val prepared = runCatching { Ringtones.preparePreviewUri(context, song) }
            prepared.fold(
                onSuccess = { uri ->
                    runCatching {
                        previewPlayer.reset()
                        previewPlayer.setDataSource(context, uri)
                        previewPlayer.setOnCompletionListener { previewing = false }
                        previewPlayer.setOnErrorListener { _, _, _ ->
                            previewing = false
                            loadingPreview = false
                            true
                        }
                        previewPlayer.setOnPreparedListener { player ->
                            loadingPreview = false
                            if (durationMs <= 0L && player.duration > 0) {
                                durationMs = player.duration.toLong()
                                endMs = minOf(durationMs, 30_000L).toFloat()
                            }
                            if (seekMs > 0) player.seekTo(seekMs)
                            player.start()
                            previewing = true
                        }
                        previewPlayer.prepareAsync()
                    }.onFailure {
                        loadingPreview = false
                        com.opentune.data.Pills.error("Couldn't preview this audio: ${it.message}", context)
                    }
                },
                onFailure = {
                    loadingPreview = false
                    com.opentune.data.Pills.error("Couldn't preview this audio: ${it.message}", context)
                },
            )
        }
    }

    fun apply() {
        busy = true
        previewing = false
        runCatching { previewPlayer.pause() }
        scope.launch {
            val result = runCatching {
                if (clipMode) Ringtones.setClip(context, song, kind, startMs.toLong(), endMs.toLong())
                else Ringtones.set(context, song, kind)
            }
            busy = false
            result.fold(
                { com.opentune.data.Pills.done("${song.title} is your ${kind.label.lowercase()}", context) },
                { com.opentune.data.Pills.error("Couldn't set it: ${it.message}", context) },
            )
            onDismiss()
        }
    }

    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) apply() else com.opentune.data.Pills.error("Storage access is needed to save the ringtone", context)
    }
    fun proceed() {
        if (Ringtones.needsStoragePermission &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            apply()
        }
    }
    val systemSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Ringtones.allowed(context)) proceed()
        else com.opentune.data.Pills.error("OpenBlast needs \"Modify system settings\" to change the ringtone", context)
    }

    FloatingDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use as") },
        text = {
            Column {
                Ringtones.Kind.entries.forEach { k ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { kind = k }.padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = kind == k, onClick = { kind = k })
                        Text(k.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !clipMode, onClick = { clipMode = false })
                    Text("Full track", style = MaterialTheme.typography.bodyMedium)
                    RadioButton(selected = clipMode, onClick = { clipMode = true })
                    Text("Use a clip", style = MaterialTheme.typography.bodyMedium)
                }
                AnimatedVisibility(visible = clipMode, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                  Column {
                    Text("Start · ${formatClipTime(startMs.toLong())}", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = startMs.coerceIn(0f, (durationMs - 1_000).coerceAtLeast(0).toFloat()),
                        onValueChange = { startMs = it.coerceAtMost((endMs - 1_000).coerceAtLeast(0f)) },
                        valueRange = 0f..(durationMs - 1_000).coerceAtLeast(0).toFloat(),
                        enabled = durationMs >= 1_000,
                    )
                    Text("End · ${formatClipTime(endMs.toLong())}", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = endMs.coerceIn((startMs + 1_000).coerceAtMost(durationMs.toFloat()), durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = { endMs = it.coerceAtLeast(startMs + 1_000) },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        enabled = durationMs >= 1_000,
                    )
                    Text("OpenBlast creates an AAC ringtone cleanly, even if the track hasn't been downloaded beforehand.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(
                        onClick = { startPreview(startMs.toInt()) },
                        enabled = !loadingPreview && (durationMs <= 0L || (durationMs >= 1_000 && endMs > startMs)),
                    ) {
                        Text(when {
                            loadingPreview -> "Preparing preview…"
                            previewing -> "Pause preview"
                            else -> "Preview clip"
                        })
                    }
                  }
                }
                if (!clipMode) {
                    TextButton(
                        onClick = { startPreview(0) },
                        enabled = !loadingPreview,
                    ) {
                        Text(when {
                            loadingPreview -> "Preparing preview…"
                            previewing -> "Pause preview"
                            else -> "Preview track"
                        })
                    }
                }
                if (!hasLocalAudio) {
                    Text(
                        "Not downloaded yet — OpenBlast will prepare the audio automatically when you preview or set.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (!Ringtones.allowed(context)) {
                    Text(
                        "Android will ask you to allow OpenBlast to modify system settings. That's what lets an app change the default sounds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            SheetButton(
                when {
                    busy -> "Saving…"
                    clipMode -> "Set clip"
                    else -> "Set"
                },
                enabled = !busy && Ringtones.canUse(song) && (!clipMode || (endMs - startMs >= 1_000f)),
                onClick = {
                if (Ringtones.allowed(context)) {
                    proceed()
                } else {
                    systemSettings.launchSafely(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:${context.packageName}".toUri()))
                }
            })
        },
        dismissButton = { SheetButton("Cancel", onClick = onDismiss, closes = true) },
    )
}

private fun formatClipTime(ms: Long): String = "%d:%02d".format(ms / 60_000, (ms / 1_000) % 60)
