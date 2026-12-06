package com.opentune.data

import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.opentune.data.download.Downloads
import com.opentune.data.local.LocalMusic
import com.opentune.data.model.Song
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A song as the phone's ringtone, notification or alarm sound.
 *
 * A file on the phone is used where it is. A downloaded song lives in the
 * app's private storage, which the system's ringer can't read, so a copy
 * goes to Ringtones/OpenTune first, marked as a ringtone rather than music
 * so it doesn't turn up in music apps.
 */
object Ringtones {
    enum class Kind(val label: String, val type: Int, val column: String) {
        RINGTONE("Ringtone", RingtoneManager.TYPE_RINGTONE, MediaStore.Audio.Media.IS_RINGTONE),
        NOTIFICATION("Notification sound", RingtoneManager.TYPE_NOTIFICATION, MediaStore.Audio.Media.IS_NOTIFICATION),
        ALARM("Alarm", RingtoneManager.TYPE_ALARM, MediaStore.Audio.Media.IS_ALARM),
    }

    /** Whether [song] has audio on the phone to make a ringtone from. */
    fun canUse(song: Song) = LocalMusic.isLocal(song.videoId) || Downloads.fileFor(song.videoId) != null

    fun previewUri(context: Context, song: Song): Uri = if (LocalMusic.isLocal(song.videoId)) {
        LocalMusic.contentUri(song.videoId)
    } else {
        Uri.fromFile(Downloads.fileFor(song.videoId) ?: error("Download this song first"))
    }

    /** Android only lets an app change the default sounds once the user allows "Modify system settings". */
    fun allowed(context: Context) = Settings.System.canWrite(context)

    /** Android 9 and older write the copy to shared storage with the storage permission. */
    val needsStoragePermission get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /** Sets [song] as the default sound of [kind]; the URI it was set from. */
    suspend fun set(context: Context, song: Song, kind: Kind): Uri = withContext(Dispatchers.IO) {
        val uri = if (LocalMusic.isLocal(song.videoId)) {
            LocalMusic.contentUri(song.videoId)
        } else {
            val file = Downloads.fileFor(song.videoId) ?: error("The song isn't downloaded")
            publish(context, song, file, kind)
        }
        RingtoneManager.setActualDefaultRingtoneUri(context, kind.type, uri)
        uri
    }

    /** Creates an AAC clip from a local/downloaded song, publishes it, then selects it as the system sound. */
    suspend fun setClip(context: Context, song: Song, kind: Kind, startMs: Long, endMs: Long): Uri = withContext(Dispatchers.IO) {
        require(startMs >= 0 && endMs > startMs) { "Choose a valid clip range" }
        val output = File(context.cacheDir, "ringtone-${song.videoId}-${System.nanoTime()}.m4a")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val local = if (LocalMusic.isLocal(song.videoId)) LocalMusic.contentUri(song.videoId) else null
            val download = if (local == null) Downloads.fileFor(song.videoId) ?: error("Download this song before making a ringtone clip") else null
            if (local != null) extractor.setDataSource(context, local, null) else extractor.setDataSource(download!!.absolutePath)
            val sourceTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track was found")
            val format = extractor.getTrackFormat(sourceTrack)
            require(format.getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm") {
                "Clip export currently supports AAC audio. You can still set the full song as a sound."
            }
            val outputFormat = format
            extractor.selectTrack(sourceTrack)
            extractor.seekTo(startMs * 1_000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrack = muxer.addTrack(outputFormat)
            muxer.start()
            muxerStarted = true
            val info = android.media.MediaCodec.BufferInfo()
            val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
            var firstTimestamp = Long.MIN_VALUE
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val timestamp = extractor.sampleTime
                if (timestamp >= endMs * 1_000) break
                if (timestamp >= startMs * 1_000) {
                    if (firstTimestamp == Long.MIN_VALUE) firstTimestamp = timestamp
                    val sampleFlags = extractor.sampleFlags
                    require(sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0) { "Encrypted audio cannot be exported as a ringtone clip" }
                    val codecFlags =
                        (if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) or
                            (if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) android.media.MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0)
                    info.set(0, size, timestamp - firstTimestamp, codecFlags)
                    muxer.writeSampleData(outputTrack, buffer, info)
                }
                if (!extractor.advance()) break
            }
            muxer.stop()
            muxerStarted = false
            check(output.isFile && output.length() > 0) { "No audio was found in that clip range" }
            publish(context, song, output, kind, clipSuffix = " (clip ${startMs / 1_000}-${endMs / 1_000}s)").also {
                RingtoneManager.setActualDefaultRingtoneUri(context, kind.type, it)
            }
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            output.delete()
        }
    }

    private fun publish(context: Context, song: Song, file: File, kind: Kind, clipSuffix: String = ""): Uri {
        val ext = file.extension.ifEmpty { "m4a" }
        val name = fileName(song, ext, clipSuffix)
        val mime = if (ext == "m4a") "audio/mp4" else "audio/webm"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.TITLE, song.title)
            put(MediaStore.Audio.Media.ARTIST, song.artist)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.IS_MUSIC, 0)
            put(kind.column, 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            existing(context, collection, name)?.let { uri ->
                resolver.update(uri, ContentValues().apply { put(kind.column, 1) }, null, null)
                return uri
            }
            values.put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_RINGTONES}/OpenTune")
            values.put(MediaStore.Audio.Media.IS_PENDING, 1)
            val uri = resolver.insert(collection, values) ?: error("Couldn't add the ringtone")
            try {
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("Couldn't write the ringtone")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES), "OpenTune").apply { mkdirs() }
        val target = File(dir, name)
        if (!target.exists()) file.copyTo(target)
        @Suppress("DEPRECATION")
        values.put(MediaStore.Audio.Media.DATA, target.absolutePath)
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        return existing(context, collection, name) ?: resolver.insert(collection, values) ?: error("Couldn't add the ringtone")
    }

    @android.annotation.SuppressLint("Recycle") // closed by use below; lint doesn't follow the elvis
    private fun existing(context: Context, collection: Uri, name: String): Uri? {
        val cursor = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ?",
            arrayOf(name),
            null,
        ) ?: return null
        return cursor.use { c -> if (c.moveToFirst()) android.content.ContentUris.withAppendedId(collection, c.getLong(0)) else null }
    }

    /** "Artist - Title.ext", with characters file systems refuse taken out. */
    internal fun fileName(song: Song, ext: String, suffix: String = ""): String {
        val base = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { song.videoId }
        return base.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().take(110) + suffix + ".$ext"
    }
}
