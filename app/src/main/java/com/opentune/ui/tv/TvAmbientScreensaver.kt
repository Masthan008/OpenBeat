package com.opentune.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentune.data.lyrics.Lyrics
import com.opentune.data.lyrics.activeIndex
import com.opentune.data.model.Song
import com.opentune.data.model.artworkAt
import com.opentune.ui.LyricsState
import com.opentune.ui.components.Artwork
import java.text.DateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * OLED-safe ambient screensaver for Android TV. Displays dimmed cover art,
 * current time, track metadata, subtle progress, and live synced lyric lines
 * with gentle anti-burn-in pixel shifting.
 */
@Composable
internal fun TvAmbientScreensaver(
    visible: Boolean,
    song: Song?,
    lyrics: LyricsState,
    positionMs: () -> Long,
    durationMs: Long,
    onWake: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && song != null,
        enter = fadeIn(tween(700)),
        exit = fadeOut(tween(260)),
        modifier = modifier,
    ) {
        if (song == null) return@AnimatedVisibility
        val wakeFocus = remember { FocusRequester() }
        var clockText by remember { mutableStateOf(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())) }
        var currentPos by remember { mutableLongStateOf(positionMs()) }

        LaunchedEffect(Unit) {
            runCatching { wakeFocus.requestFocus() }
            while (true) {
                clockText = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
                currentPos = positionMs()
                delay(500)
            }
        }

        // Slow continuous orbital shift to prevent static pixel burn-in on OLED/QLED panels.
        val drift by rememberInfiniteTransition(label = "tvScreensaverDrift").animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 48_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "tvDriftAngle",
        )
        val shiftX = (cos(drift) * 24f).roundToInt()
        val shiftY = (sin(drift) * 14f).roundToInt()

        val activeLyric = remember(lyrics, currentPos) {
            val synced = (lyrics as? LyricsState.Found)?.lyrics as? Lyrics.Synced ?: return@remember null
            val lines = synced.lines.filter { it.text.isNotBlank() }
            if (lines.isEmpty()) null else lines[lines.activeIndex(currentPos).coerceAtLeast(0)].text
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(wakeFocus)
                .focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && tvMediaAction(e.nativeKeyEvent.keyCode) == null) {
                        onWake()
                        true
                    } else {
                        false
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { onWake() }
                },
        ) {
            Artwork(
                song.thumbnailUrl.artworkAt(1080),
                Modifier.fillMaxSize().blur(42.dp).alpha(0.32f),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.65f),
                            Color.Black.copy(alpha = 0.45f),
                            Color.Black.copy(alpha = 0.85f),
                        ),
                    ),
                ),
            )

            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 64.dp, vertical = 48.dp)
                    .offset { IntOffset(shiftX, shiftY) },
            ) {
                Column(Modifier.align(Alignment.TopEnd), horizontalAlignment = Alignment.End) {
                    Text(
                        clockText,
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 48.sp),
                        fontWeight = FontWeight.Light,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                    Text(
                        "Press any key to return",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.45f),
                    )
                }

                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth(0.85f),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (!activeLyric.isNullOrBlank()) {
                        Text(
                            activeLyric,
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(
                            song.thumbnailUrl.artworkAt(540),
                            Modifier.size(120.dp).shadow(16.dp, RoundedCornerShape(14.dp)),
                            RoundedCornerShape(14.dp),
                        )
                        Spacer(Modifier.width(24.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(
                                    song.artist.takeIf { it.isNotBlank() },
                                    song.albumName?.takeIf { it.isNotBlank() },
                                ).joinToString(" — "),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (durationMs > 0L) {
                                Spacer(Modifier.height(6.dp))
                                val fraction = (currentPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color.White.copy(alpha = 0.16f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
