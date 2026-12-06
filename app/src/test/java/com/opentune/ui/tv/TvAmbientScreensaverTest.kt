package com.opentune.ui.tv

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.opentune.data.lyrics.LyricLine
import com.opentune.data.lyrics.Lyrics
import com.opentune.data.model.Song
import com.opentune.ui.LyricsState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class TvAmbientScreensaverTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun screensaverShowsSongAndLyricAndWakesOnDpad() {
        var woke = 0
        val song = Song("tv1", "Night Lights", "The Band", null, "3:30")
        val lyrics = LyricsState.Found(
            Lyrics.Synced(
                lines = listOf(
                    LyricLine(0L, 9_000L, "First line", emptyList(), false),
                    LyricLine(10_000L, 20_000L, "Second line now playing", emptyList(), false),
                ),
                source = "test",
            )
        )
        compose.setContent {
            MaterialTheme {
                TvAmbientScreensaver(
                    visible = true,
                    song = song,
                    lyrics = lyrics,
                    positionMs = { 12_000L },
                    durationMs = 210_000L,
                    onWake = { woke++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Night Lights").assertIsDisplayed()
        compose.onNodeWithText("Second line now playing").assertIsDisplayed()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, woke) }
    }
}
