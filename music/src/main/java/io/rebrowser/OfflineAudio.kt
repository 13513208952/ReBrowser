package io.rebrowser

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.compose.runtime.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

internal data class AudioAsset(val url: String, val level: String)
internal data class Lyrics(val original: String, val translation: String = "") {
    fun verses(): List<Verse> {
        val lines = parseLrc(original)
        if (translation.isBlank()) return lines
        val zh = parseLrc(translation).associateBy { it.start }
        return lines.map { line ->
            val text = zh[line.start]?.text
            if (text.isNullOrBlank() || text == line.text) line else line.copy(text = line.text + "\n" + text)
        }
    }
}
internal class Transfer(val song: Song, val pin: Boolean) {
    var job: Job? = null
    var stage by mutableStateOf("等待下载")
    var bytes by mutableLongStateOf(0L)
    var total by mutableLongStateOf(-1L)
    var failed by mutableStateOf(false)
    fun fail(message: String) {
        trace(Diagnostics.Event.DOWNLOAD_FAILED)
        failed = true
        stage = message
    }
}

/** Preserve the original lossless stream. Put raw AAC packets in a seekable M4A container. */
internal suspend fun prepareOffline(input: File): File {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(input.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IOException("未找到音轨")
        extractor.selectTrack(track)
        if (extractor.sampleTime < 0) throw IOException("音轨为空")
        val format = extractor.getTrackFormat(track)
        val suffix = when (format.getString(MediaFormat.KEY_MIME)) {
            "audio/flac" -> "flac"
            "audio/mpeg" -> "mp3"
            "audio/opus" -> "opus"
            "audio/vorbis" -> "ogg"
            "audio/raw" -> "wav"
            "audio/mp4a-latm" -> "m4a"
            else -> throw SourceError("暂不支持此音频格式")
        }
        val result = File(input.parentFile, "audio.$suffix")
        if (suffix != "m4a" || format.getInteger(MediaFormat.KEY_IS_ADTS, 0) == 0) {
            if (!input.renameTo(result)) throw IOException("存储失败")
            return result
        }
        format.removeKey(MediaFormat.KEY_IS_ADTS)
        val muxer = MediaMuxer(result.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val dest = muxer.addTrack(format)
            muxer.start()
            val data = ByteBuffer.allocateDirect(65536)
            val info = MediaCodec.BufferInfo()
            do {
                currentCoroutineContext().ensureActive()
                data.clear()
                val size = extractor.readSampleData(data, 0)
                if (size <= 0) throw IOException("无法读取 AAC 帧")
                val header = if (size >= 7 && data.get(0).toInt() == -1 && data.get(1).toInt() and 0xf6 == 0xf0)
                    (if (data.get(1).toInt() and 1 == 0) 9 else 7) else 0
                info.set(header, size - header, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(dest, data, info)
            } while (extractor.advance())
            muxer.stop()
        } catch (e: IllegalStateException) { throw IOException("重封装失败", e) }
        finally { muxer.release() }
        if (!input.delete()) throw IOException("临时文件无法移除")
        return result
    } finally { extractor.release() }
}
