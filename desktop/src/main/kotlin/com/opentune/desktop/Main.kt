package com.opentune.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.opentune.data.Http
import com.opentune.data.settings.AppSettings
import com.opentune.data.subsonic.Subsonic
import java.io.File

/** Where the desktop keeps what it saves: ~/.openblast (migrating from ~/.opentune if needed). */
internal fun desktopDataDir(): File {
    val home = File(System.getProperty("user.home"))
    val newDir = File(home, ".openblast")
    val oldDir = File(home, ".opentune")
    if (!newDir.exists() && oldDir.exists()) {
        runCatching { oldDir.copyRecursively(newDir, overwrite = false) }
    }
    newDir.mkdirs()
    return if (newDir.exists()) newDir else oldDir
}

internal val appContext by lazy {
    android.content.Context(desktopDataDir())
}

fun main(args: Array<String>) {
    if ("--self-check" in args) return selfCheck()
    // The shared settings and music server, as the phone starts them.
    AppSettings.init(appContext)
    Subsonic.init(appContext)
    com.opentune.data.config.RemoteConfig.init(appContext)
    // What's playing: Last.fm scrobbles and Discord Rich Presence when turned on.
    LastFmDesktop.start()
    DiscordPresence.start()
    // FFmpeg's natives unpack once on first use: done now, off the window's thread, so the first song doesn't wait.
    Thread({ Ffmpeg.available }, "ffmpeg-load").apply { isDaemon = true; start() }
    // Covers on the same HTTP client as everything else.
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .build()
    }
    application {
        var trayInstalled by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        var windowVisible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
        val exitAll: () -> Unit = {
            trayInstalled = false
            exitApplication()
        }
        Window(
            onCloseRequest = {
                if (trayInstalled && Player.playing.value) windowVisible = false
                else exitAll()
            },
            visible = windowVisible,
            title = "OpenBlast",
            icon = rememberLogo(Logo.APP),
            state = rememberWindowState(size = DpSize(1180.dp, 760.dp)),
            // On Windows the app draws its own title bar (see WindowsFrame), and on Windows 11 the
            // window is see-through for Mica or Acrylic to show. Both are fixed when it's made.
            undecorated = WindowsFrame.drawn,
            transparent = WindowsFrame.transparent,
        ) {
            window.minimumSize = java.awt.Dimension(760, 520)
            DesktopWindow.style(window)
            DesktopWindow.window = window
            DesktopWindow.close = {
                if (trayInstalled && Player.playing.value) windowVisible = false
                else exitAll()
            }
            androidx.compose.runtime.DisposableEffect(window) {
                val dispatcher = java.awt.KeyEventDispatcher { e ->
                    if (e.id != java.awt.event.KeyEvent.KEY_PRESSED) return@KeyEventDispatcher false
                    when (e.keyCode) {
                        179 /* VK_MEDIA_PLAY_PAUSE */ -> { Player.toggle(); true }
                        176 /* VK_MEDIA_NEXT_TRACK */ -> { Player.next(); true }
                        177 /* VK_MEDIA_PREVIOUS_TRACK */ -> { Player.previous(); true }
                        178 /* VK_MEDIA_STOP */ -> { if (Player.playing.value) Player.toggle(); true }
                        else -> false
                    }
                }
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
                val trayIcon = installDesktopTray(
                    onShow = { windowVisible = true; window.toFront() },
                    onExit = exitAll,
                )
                trayInstalled = trayIcon != null
                onDispose {
                    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher)
                    if (trayIcon != null && java.awt.SystemTray.isSupported()) {
                        runCatching { java.awt.SystemTray.getSystemTray().remove(trayIcon) }
                    }
                }
            }
            if (WindowsFrame.drawn) androidx.compose.runtime.LaunchedEffect(Unit) {
                // The handle exists once the window is on screen.
                repeat(20) {
                    if (window.isDisplayable && window.windowHandle != 0L && WindowsFrame.install(window.windowHandle)) return@LaunchedEffect
                    kotlinx.coroutines.delay(100)
                }
            }
            DesktopApp()
        }
    }
}

private fun installDesktopTray(onShow: () -> Unit, onExit: () -> Unit): java.awt.TrayIcon? {
    if (!java.awt.SystemTray.isSupported()) return null
    return runCatching {
        val tray = java.awt.SystemTray.getSystemTray()
        val imgStream = Thread.currentThread().contextClassLoader?.getResourceAsStream("logo-app.png")
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream("icon.png")
        val image = imgStream?.use { javax.imageio.ImageIO.read(it) }
            ?: java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB).apply {
                createGraphics().apply {
                    color = java.awt.Color(0xFF, 0x8A, 0x65)
                    fillOval(1, 1, 14, 14)
                    dispose()
                }
            }
        val popup = java.awt.PopupMenu().apply {
            add(java.awt.MenuItem("Open OpenBlast").apply { addActionListener { onShow() } })
            add(java.awt.MenuItem("Play / Pause").apply { addActionListener { Player.toggle() } })
            add(java.awt.MenuItem("Next Track").apply { addActionListener { Player.next() } })
            addSeparator()
            add(java.awt.MenuItem("Quit").apply { addActionListener { onExit() } })
        }
        java.awt.TrayIcon(image, "OpenBlast", popup).apply {
            isImageAutoSize = true
            addActionListener { onShow() }
            tray.add(this)
        }
    }.getOrNull()
}

/**
 * `OpenBlast --self-check`: loads what the installer must carry (FFmpeg,
 * GraalJS, SQLite), prints what it found and exits, failing if any is
 * missing. For checking a packaged build, where the trimmed Java runtime
 * could be short of a module the tests' full one has.
 */
private fun selfCheck() {
    val checks = listOf(
        "FFmpeg" to { check(Ffmpeg.available) { "didn't load" }; "loaded" },
        "GraalJS" to {
            val got = org.schabi.newpipe.extractor.utils.JavaScript.run("var f = (a) => a?.at(-1) ?? 'x';", "f", "abc")
            check(got == "c") { "got $got" }
            "ran"
        },
        "SQLite" to { "${Library.playlists.value.size} playlists, ${Library.liked.value.size} liked" },
    )
    var failed = false
    for ((name, run) in checks) {
        val result = runCatching(run)
        println("$name: " + result.fold({ "ok, $it" }, { failed = true; "FAILED, $it" }))
    }
    kotlin.system.exitProcess(if (failed) 1 else 0)
}
