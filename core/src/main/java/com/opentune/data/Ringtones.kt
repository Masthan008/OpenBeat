package com.opentune.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.opentune.data.download.Downloads
import com.opentune.data.download.RangedFetch
import com.opentune.data.innertube.StreamResolver
import com.opentune.data.local.LocalMusic
import com.opentune.data.model.Song
import com.opentune.data.radio.Radio
import com.opentune.data.subsonic.Subsonic
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A song as the phone's ringtone, notification or alarm sound.
 *
 * Audio is taken from the local device library, finished downloads, or fetched into
 * temporary ringtone cache automatically so listeners never have to manually download
 * first. Every ringtone is published cleanly to Ringtones/OpenBlast as a ringtone,
 * notification, or alarm asset with IS_MUSIC = 0 for reliable OEM playback.
 */
object Ringtones {
    private const val DIR_NAME = "OpenBlast"
    private const val CACHE_DIR = "ringtone-src"
    private const val MAX_CACHE_FILES = 6
    private const val STREAM_KBPS = 256

    enum class Kind(val label: String, val type: Int, val column: String) {
        RINGTONE("Ringtone", RingtoneManager.TYPE_RINGTONE, MediaStore.Audio.Media.IS_RINGTONE),
        NOTIFICATION("Notification sound", RingtoneManager.TYPE_NOTIFICATION, MediaStore.Audio.Media.IS_NOTIFICATION),
        ALARM("Alarm", RingtoneManager.TYPE_ALARM, MediaStore.Audio.Media.IS_ALARM),
    }

    sealed interface AudioSource {
        data class LocalUri(val uri: Uri, val ext: String = "m4a") : AudioSource
        data class LocalFile(val file: File) : AudioSource
    }

    /** True when [song] can be used to create or preview a system sound. */
    fun canUse(song: Song): Boolean = !Radio.isRadio(song.videoId)

    /** True when audio for [song] is already stored on this device. */
    fun hasLocalAudio(song: Song): Boolean = LocalMusic.isLocal(song.videoId) || Downloads.fileFor(song.videoId) != null

    /** Local URI or file if already present on the phone without network work. */
    fun previewUri(context: Context, song: Song): Uri = when {
        LocalMusic.isLocal(song.videoId) -> LocalMusic.contentUri(song.videoId)
        Downloads.fileFor(song.videoId) != null -> Uri.fromFile(Downloads.fileFor(song.videoId)!!)
        cachedFile(context, song.videoId) != null -> Uri.fromFile(cachedFile(context, song.videoId)!!)
        else -> error("Preparing audio first failed; tap Preview again")
    }

    /** Ensures a playable local Uri or File exists for previewing [song]. */
    suspend fun preparePreviewUri(context: Context, song: Song): Uri = withContext(Dispatchers.IO) {
        when (val source = resolveSource(context, song, preferRingtoneCompatible = false)) {
            is AudioSource.LocalUri -> source.uri
            is AudioSource.LocalFile -> Uri.fromFile(source.file)
        }
    }

    /** Android only lets an app change the default sounds once the user allows "Modify system settings". */
    fun allowed(context: Context) = Settings.System.canWrite(context)

    /** Android 9 and older write the copy to shared storage with the storage permission. */
    val needsStoragePermission get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /** Sets [song] as the default sound of [kind]; returns the published ringtone URI. */
    suspend fun set(context: Context, song: Song, kind: Kind): Uri = withContext(Dispatchers.IO) {
        val source = resolveSource(context, song, preferRingtoneCompatible = true)
        val uri = when (source) {
            is AudioSource.LocalFile -> {
                if (source.file.extension.equals("webm", ignoreCase = true)) {
                    val output = File(context.cacheDir, "ringtone-full-${safeId(song.videoId)}-${System.nanoTime()}.m4a")
                    try {
                        transcodeSegmentToAac(context, source, 0L, Long.MAX_VALUE, output)
                        publishFile(context, song, output, kind)
                    } finally {
                        output.delete()
                    }
                } else {
                    publishFile(context, song, source.file, kind)
                }
            }
            is AudioSource.LocalUri -> publishLocalUri(context, song, source.uri, source.ext, kind)
        }
        RingtoneManager.setActualDefaultRingtoneUri(context, kind.type, uri)
        uri
    }

    /** Creates an AAC clip from a local, downloaded, or streamed song, publishes it, then sets it as [kind]. */
    suspend fun setClip(context: Context, song: Song, kind: Kind, startMs: Long, endMs: Long): Uri = withContext(Dispatchers.IO) {
        require(startMs >= 0 && endMs > startMs) { "Choose a valid clip range" }
        val output = File(context.cacheDir, "ringtone-${safeId(song.videoId)}-${System.nanoTime()}.m4a")
        try {
            val source = resolveSource(context, song, preferRingtoneCompatible = true)
            val copiedDirectly = tryFastAacCopy(context, source, startMs, endMs, output)
            if (!copiedDirectly) {
                output.delete()
                transcodeSegmentToAac(context, source, startMs, endMs, output)
            }
            check(output.isFile && output.length() > 0) { "No audio was found in that clip range" }
            publishFile(context, song, output, kind, clipSuffix = " (clip ${startMs / 1_000}-${endMs / 1_000}s)").also { uri ->
                RingtoneManager.setActualDefaultRingtoneUri(context, kind.type, uri)
            }
        } finally {
            output.delete()
        }
    }

    private suspend fun resolveSource(
        context: Context,
        song: Song,
        preferRingtoneCompatible: Boolean,
    ): AudioSource {
        if (LocalMusic.isLocal(song.videoId)) {
            val uri = LocalMusic.contentUri(song.videoId)
            val ext = extensionForMime(context.contentResolver.getType(uri))
            return AudioSource.LocalUri(uri, ext)
        }
        val downloaded = Downloads.fileFor(song.videoId)
        if (downloaded != null) {
            val isWebm = downloaded.extension.equals("webm", ignoreCase = true)
            if (!preferRingtoneCompatible || !isWebm) {
                return AudioSource.LocalFile(downloaded)
            }
            // Downloaded WebM/Opus is valid locally, so prefer an M4A AAC stream if cached or online;
            // otherwise keep the local file and transcode offline below.
            cachedFile(context, song.videoId)?.let { return AudioSource.LocalFile(it) }
            if (com.opentune.data.isYouTubeId(song.videoId)) {
                runCatching { fetchYoutubeM4aToCache(context, song.videoId) }
                    .getOrNull()
                    ?.let { return AudioSource.LocalFile(it) }
            }
            return AudioSource.LocalFile(downloaded)
        }
        cachedFile(context, song.videoId)?.let { return AudioSource.LocalFile(it) }
        return when {
            Subsonic.isSubsonic(song.videoId) -> {
                val url = Subsonic.streamUrl(song.videoId) ?: error("Couldn't resolve Subsonic audio stream")
                AudioSource.LocalFile(fetchUrlToCache(context, song.videoId, url, emptyMap(), "m4a"))
            }
            com.opentune.data.isYouTubeId(song.videoId) -> AudioSource.LocalFile(fetchYoutubeM4aToCache(context, song.videoId))
            else -> error("Could not resolve playable audio for this track")
        }
    }

    private suspend fun fetchYoutubeM4aToCache(context: Context, videoId: String): File {
        val stream = runCatching {
            StreamResolver.resolveForDownload(videoId, maxKbps = STREAM_KBPS, requireM4a = true)
        }.getOrElse {
            val url = StreamResolver.resolve(videoId)
            return fetchUrlToCache(context, videoId, url, StreamResolver.mediaHeadersFor(url), "audio")
        }
        return fetchUrlToCache(
            context,
            videoId,
            stream.url,
            StreamResolver.mediaHeadersFor(stream.url),
            stream.downloadExtension.ifBlank { "m4a" },
        )
    }

    private suspend fun fetchUrlToCache(
        context: Context,
        videoId: String,
        url: String,
        headers: Map<String, String>,
        ext: String,
    ): File {
        val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
        pruneCache(dir)
        val cleanExt = ext.lowercase().takeIf { it in setOf("m4a", "mp3", "ogg", "opus", "flac", "wav", "webm") } ?: "m4a"
        val target = File(dir, "${safeId(videoId)}.$cleanExt")
        if (target.isFile && target.length() > 0) return target
        val part = File(dir, "${safeId(videoId)}.part.${System.nanoTime()}")
        try {
            RangedFetch.fetch(Http.client, url, headers, part, maxBytes = 128L * 1024 * 1024) {}
            check(part.isFile && part.length() > 0) { "Downloaded audio was empty" }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            return target
        } finally {
            if (part.exists()) part.delete()
        }
    }

    private fun cachedFile(context: Context, videoId: String): File? {
        val dir = File(context.cacheDir, CACHE_DIR)
        if (!dir.isDirectory) return null
        val prefix = safeId(videoId) + "."
        return dir.listFiles()
            ?.firstOrNull { it.isFile && it.length() > 0 && it.name.startsWith(prefix) && !it.name.contains(".part.") }
    }

    private fun pruneCache(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.contains(".part.") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_CACHE_FILES).forEach { it.delete() }
    }

    private fun tryFastAacCopy(
        context: Context,
        source: AudioSource,
        startMs: Long,
        endMs: Long,
        output: File,
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            when (source) {
                is AudioSource.LocalUri -> extractor.setDataSource(context, source.uri, null)
                is AudioSource.LocalFile -> extractor.setDataSource(source.file.absolutePath)
            }
            val sourceTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track was found")
            val format = extractor.getTrackFormat(sourceTrack)
            if (format.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) {
                return false
            }
            extractor.selectTrack(sourceTrack)
            extractor.seekTo(startMs * 1_000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrack = muxer.addTrack(format)
            muxer.start()
            muxerStarted = true
            val info = MediaCodec.BufferInfo()
            val buffer = ByteBuffer.allocate(1024 * 1024)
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
                        (if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) or
                            (if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0)
                    info.set(0, size, timestamp - firstTimestamp, codecFlags)
                    muxer.writeSampleData(outputTrack, buffer, info)
                }
                if (!extractor.advance()) break
            }
            muxer.stop()
            muxerStarted = false
            return output.isFile && output.length() > 0
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Decodes any non-AAC audio clip or full file to PCM and encodes it cleanly as AAC in .m4a. */
    private suspend fun transcodeSegmentToAac(
        context: Context,
        source: AudioSource,
        startMs: Long,
        endMs: Long,
        output: File,
    ) {
        val fromUs = startMs * 1_000L
        val toUs = if (endMs == Long.MAX_VALUE) Long.MAX_VALUE else endMs * 1_000L
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            when (source) {
                is AudioSource.LocalUri -> extractor.setDataSource(context, source.uri, null)
                is AudioSource.LocalFile -> extractor.setDataSource(source.file.absolutePath)
            }
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track was found")
            extractor.selectTrack(track)
            val inFormat = extractor.getTrackFormat(track)
            val inMime = inFormat.getString(MediaFormat.KEY_MIME) ?: error("Audio format missing MIME type")
            val dec = MediaCodec.createDecoderByType(inMime).also {
                decoder = it
                it.configure(inFormat, null, null, 0)
                it.start()
            }
            if (fromUs > 0) extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var sampleRate = if (inFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            var channels = if (inFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            val pcmOut = java.io.ByteArrayOutputStream()
            val decInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!decInputDone) {
                    val idx = dec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = dec.getInputBuffer(idx)!!
                        val n = extractor.readSampleData(buf, 0)
                        val t = extractor.sampleTime
                        if (n < 0 || (toUs != Long.MAX_VALUE && t > toUs + 200_000)) {
                            dec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decInputDone = true
                        } else {
                            dec.queueInputBuffer(idx, 0, n, t, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = dec.dequeueOutputBuffer(decInfo, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (outIdx >= 0) {
                    if (decInfo.size > 0) {
                        val outBuf = dec.getOutputBuffer(outIdx)!!
                        outBuf.position(decInfo.offset).limit(decInfo.offset + decInfo.size)
                        val tUs = decInfo.presentationTimeUs
                        val sampleDurationUs = (decInfo.size.toLong() / (2 * channels.coerceAtLeast(1))) * 1_000_000L / sampleRate.coerceAtLeast(1)
                        val inRange = tUs + sampleDurationUs >= fromUs && (toUs == Long.MAX_VALUE || tUs <= toUs)
                        if (inRange) {
                            val bytes = ByteArray(decInfo.size)
                            outBuf.get(bytes)
                            pcmOut.write(bytes)
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false)
                    if (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || (toUs != Long.MAX_VALUE && decInfo.presentationTimeUs > toUs)) {
                        break
                    }
                }
            }

            val pcm = pcmOut.toByteArray()
            check(pcm.isNotEmpty()) { "No audio was found in that clip range" }

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
                encoder = it
                it.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                it.start()
            }
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1
            var encAt = 0
            var encInputDone = false
            val encInfo = MediaCodec.BufferInfo()
            val bytesPerFrame = (channels * 2).coerceAtLeast(2)
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!encInputDone) {
                    val idx = enc.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = enc.getInputBuffer(idx)!!
                        val avail = (pcm.size - encAt).coerceAtMost(buf.capacity())
                        val aligned = (avail / bytesPerFrame) * bytesPerFrame
                        val us = (encAt / bytesPerFrame).toLong() * 1_000_000L / sampleRate.coerceAtLeast(1)
                        if (aligned <= 0) {
                            enc.queueInputBuffer(idx, 0, 0, us, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encInputDone = true
                        } else {
                            buf.clear()
                            buf.put(pcm, encAt, aligned)
                            enc.queueInputBuffer(idx, 0, aligned, us, 0)
                            encAt += aligned
                        }
                    }
                }
                val outIdx = enc.dequeueOutputBuffer(encInfo, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        muxTrack = muxer.addTrack(enc.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                } else if (outIdx >= 0) {
                    if (encInfo.size > 0 && encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && muxerStarted) {
                        val outBuf = enc.getOutputBuffer(outIdx)!!
                        outBuf.position(encInfo.offset).limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(muxTrack, outBuf, encInfo)
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (muxerStarted) {
                muxer.stop()
                muxerStarted = false
            }
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun publishFile(context: Context, song: Song, file: File, kind: Kind, clipSuffix: String = ""): Uri {
        val ext = file.extension.ifEmpty { "m4a" }.lowercase()
        val mime = mimeTypeFor(ext)
        return publishBytes(context, song, ext, mime, kind, clipSuffix) { out ->
            file.inputStream().use { it.copyTo(out) }
        }
    }

    private fun publishLocalUri(context: Context, song: Song, localUri: Uri, ext: String, kind: Kind): Uri {
        val mime = context.contentResolver.getType(localUri)?.takeIf { it.startsWith("audio/") } ?: mimeTypeFor(ext)
        val cleanExt = extensionForMime(mime).ifBlank { ext }
        return publishBytes(context, song, cleanExt, mime, kind, "") { out ->
            context.contentResolver.openInputStream(localUri)?.use { it.copyTo(out) }
                ?: error("Couldn't read local audio file")
        }
    }

    private fun publishBytes(
        context: Context,
        song: Song,
        ext: String,
        mime: String,
        kind: Kind,
        clipSuffix: String,
        writer: (java.io.OutputStream) -> Unit,
    ): Uri {
        val name = fileName(song, ext, clipSuffix)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.TITLE, song.title)
            put(MediaStore.Audio.Media.ARTIST, song.artist)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.IS_MUSIC, 0)
            put(MediaStore.Audio.Media.IS_RINGTONE, if (kind == Kind.RINGTONE) 1 else 0)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, if (kind == Kind.NOTIFICATION) 1 else 0)
            put(MediaStore.Audio.Media.IS_ALARM, if (kind == Kind.ALARM) 1 else 0)
            put(kind.column, 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            existing(context, collection, name)?.let { uri ->
                val updated = runCatching {
                    resolver.update(uri, ContentValues().apply { put(kind.column, 1) }, null, null) > 0
                }.getOrDefault(false)
                if (updated) return uri
                runCatching { resolver.delete(uri, null, null) }
            }
            val uniqueName = if (existing(context, collection, name) != null) {
                fileName(song, ext, "$clipSuffix-${System.currentTimeMillis() / 1000}")
            } else name
            values.put(MediaStore.Audio.Media.DISPLAY_NAME, uniqueName)
            values.put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_RINGTONES}/$DIR_NAME")
            values.put(MediaStore.Audio.Media.IS_PENDING, 1)
            val uri = resolver.insert(collection, values) ?: error("Couldn't add the ringtone")
            try {
                resolver.openOutputStream(uri)?.use(writer) ?: error("Couldn't write the ringtone")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES), DIR_NAME).apply { mkdirs() }
        val target = File(dir, name)
        if (!target.exists() || target.length() == 0L) {
            target.outputStream().use(writer)
        }
        @Suppress("DEPRECATION")
        values.put(MediaStore.Audio.Media.DATA, target.absolutePath)
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        return existing(context, collection, name)?.also { uri ->
            runCatching { resolver.update(uri, ContentValues().apply { put(kind.column, 1) }, null, null) }
        } ?: resolver.insert(collection, values) ?: error("Couldn't add the ringtone")
    }

    @android.annotation.SuppressLint("Recycle")
    private fun existing(context: Context, collection: Uri, name: String): Uri? {
        val (selection, args) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0 AND ${MediaStore.Audio.Media.SIZE} > 0" to
                arrayOf(name, "%$DIR_NAME%")
        } else {
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ?" to arrayOf(name)
        }
        val cursor = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID),
            selection,
            args,
            null,
        ) ?: return null
        return cursor.use { c -> if (c.moveToFirst()) android.content.ContentUris.withAppendedId(collection, c.getLong(0)) else null }
    }

    internal fun mimeTypeFor(ext: String): String = when (ext.lowercase().trimStart('.')) {
        "m4a", "mp4", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "webm" -> "audio/webm"
        else -> "audio/mp4"
    }

    internal fun extensionForMime(mime: String?): String = when (mime?.lowercase()) {
        "audio/mpeg" -> "mp3"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/webm" -> "webm"
        else -> "m4a"
    }

    private fun safeId(videoId: String): String =
        videoId.replace(Regex("""[^A-Za-z0-9_-]"""), "_").take(64).ifBlank { "track" }

    /** "Artist - Title.ext", with characters file systems refuse taken out. */
    internal fun fileName(song: Song, ext: String, suffix: String = ""): String {
        val base = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { song.videoId }
        return base.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().take(110) + suffix + ".$ext"
    }
}
