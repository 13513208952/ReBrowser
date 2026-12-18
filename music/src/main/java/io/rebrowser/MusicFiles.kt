package io.rebrowser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import io.rebrowser.reui.R.drawable as I
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import io.rebrowser.Diagnostics.Event
import kotlinx.coroutines.*
import java.io.*
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal fun musicCdn(value: String): Boolean {
    if (!BrowserRules.web(value)) return false
    val uri = URI.create(value)
    return uri.scheme == "https" && uri.port in listOf(-1, 443) &&
        (uri.host.endsWith(".music.126.net") || uri.host.endsWith(".music.163.com"))
}

internal data class LocalAudio(val uri: Uri, val source: Event)
internal class MusicFiles(private val app: Context) {
    private val cache = File(app.cacheDir, "music")
    private val downloads = File(app.filesDir, "music")
    private val transfer = Dispatchers.IO.limitedParallelism(2)
    private val artwork = Dispatchers.IO.limitedParallelism(1)
    private val bitmaps = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private fun audio(s: Song, pinned: Boolean) = File(if (pinned) downloads else cache, s.id + ".audio")
    private fun bundle(s: Song) = File(downloads, s.id)
    private fun File.recording() = listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.complete() }
    private fun File.taggedLyrics() = File(this, "lyrics.lrc")
    private fun File.touch() = apply { setLastModified(System.currentTimeMillis()) }
    private fun File.complete() = isFile && length() > 0
    private suspend fun publish(file: File, write: suspend (File) -> Unit) {
        val dir = file.parentFile!!
        dir.mkdirs()
        val part = File.createTempFile("incoming", ".part", dir)
        try {
            write(part)
            currentCoroutineContext().ensureActive()
            if (!part.complete() || !part.renameTo(file)) throw IOException("写入失败")
        } finally { part.delete() }
    }
    suspend fun importSong(uri: Uri): Song = withContext(transfer) {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException("无法读取音乐")
        input.buffered().use { source ->
            val ncm = Ncm.open(source, readTags = true) ?: return@use null
            val imports = File(downloads, "imports")
            imports.mkdirs()
            val stage = File(imports, "${java.util.UUID.randomUUID()}.part")
            if (!stage.mkdir()) throw IOException("无法创建转换目录")
            try {
                val audio = File(stage, "source")
                copy(source, audio, 512L shl 20, ncm = ncm)
                val track = prepareOffline(audio)
                val tags = ncm.metadata?.let { try { org.json.JSONObject(it) } catch (_: org.json.JSONException) { null } }
                val song = readSong(app, uri, Uri.fromFile(track), tags)
                val target = File(imports, song.id + "." + track.extension)
                currentCoroutineContext().ensureActive()
                if (!track.renameTo(target)) throw IOException("无法保存转换结果")
                val picture = File(imports, song.id + ".art")
                if (ncm.cover != null) publish(picture) { it.writeBytes(ncm.cover) } else picture.delete()
                bitmaps.remove(song.id)
                song.copy(document = Uri.fromFile(target).toString())
            } finally { stage.deleteRecursively() }
        } ?: readSong(app, uri)
    }
    private suspend fun copy(input: InputStream, file: File, max: Long, length: Long = -1, progress: Transfer? = null, ncm: Ncm? = null) {
        val header = ncm?.headerBytes ?: 0L
        progress?.total = length
        if (ncm != null) progress?.stage = "下载并转换 NCM"
        if (length > max) throw IOException("文件过大")
        file.outputStream().use { out ->
            val buffer = ByteArray(65536)
            var total = header
            while (true) {
                currentCoroutineContext().ensureActive()
                val size = input.read(buffer)
                if (size < 0) break
                ncm?.decode(buffer, size, total - header)
                total += size
                if (total > max) throw IOException("文件过大")
                out.write(buffer, 0, size)
                if (progress != null && total - progress.bytes >= 131072) progress.bytes = total
            }
            if (length >= 0 && total != length) throw IOException("文件不完整")
            progress?.bytes = total
        }
    }
    private suspend fun fetch(url: String, file: File, limit: Long, progress: Transfer? = null) {
        if (!musicCdn(url)) throw IOException("非官方资源")
        val connection = URI.create(url).toURL().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 9000
        connection.readTimeout = 15000
        try {
            if (connection.responseCode != 200) throw IOException("资源不可用")
            connection.inputStream.buffered().use { input ->
                val ncm = if (progress != null) Ncm.open(input, readTags = false) else null
                copy(input, file, limit, connection.contentLengthLong, progress, ncm)
            }
        } finally { connection.disconnect() }
    }
    suspend fun inventory() = withContext(Dispatchers.IO) {
        fun ids(dir: File) = dir.listFiles().orEmpty().filter { it.extension == "audio" && it.complete() }.map { it.nameWithoutExtension }.toSet()
        val bundles = downloads.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith("n:") && it.recording() != null }
        (bundles.sortedByDescending { it.lastModified() }.map { it.name }.toSet() + ids(downloads)) to ids(cache)
    }
    @Synchronized private fun trim(limit: Long = 256L shl 20) {
        val files = cache.listFiles().orEmpty().filter { it.extension != "part" }
        var used = files.sumOf { it.length() }
        if (used > limit) for (file in files.sortedBy { it.lastModified() }) {
            val size = file.length()
            if (file.delete()) used -= size
            if (used <= limit) break
        }
    }
    suspend fun clear() = withContext(Dispatchers.IO) { trim(0); bitmaps.evictAll() }
    suspend fun remove(songs: List<Song>) = withContext(Dispatchers.IO) {
        songs.count { song ->
            val dir = bundle(song)
            if (dir.exists()) !dir.deleteRecursively() else !audio(song, true).delete()
        }
    }
    suspend fun local(song: Song): LocalAudio? = withContext(Dispatchers.IO) {
        val offline = bundle(song).recording() ?: audio(song, true)
        val buffered = audio(song, false)
        when {
            offline.complete() -> LocalAudio(Uri.fromFile(offline), Event.OFFLINE_SOURCE)
            buffered.complete() -> LocalAudio(Uri.fromFile(buffered.touch()), Event.CACHE_HIT)
            song.session -> {
                publish(buffered) { file -> file.outputStream().use { renderSession(song.id.last().digitToInt(), it) } }
                trim()
                LocalAudio(Uri.fromFile(buffered), Event.LOCAL_SOURCE)
            }
            song.document.isNotEmpty() -> LocalAudio(Uri.parse(song.document), Event.LOCAL_SOURCE)
            else -> null
        }
    }
    private suspend fun saveBundle(song: Song, asset: AudioAsset, task: Transfer, getLyrics: suspend () -> Lyrics) {
        downloads.mkdirs()
        val staging = File(downloads, ".${song.id}-${java.util.UUID.randomUUID()}.part")
        if (!staging.mkdir()) throw IOException("无法创建下载目录")
        try {
            coroutineScope {
                val words = async(Dispatchers.Main) { getLyrics() }
                val cover = async {
                    if (song.art.isNotEmpty()) {
                        val picture = File(staging, "cover")
                        val cached = File(cache, song.id + ".art")
                        if (cached.complete()) cached.copyTo(picture)
                        else fetch(song.art.substringBefore('?') + "?param=640y640", picture, 5L shl 20)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(picture.path, bounds)
                        if (bounds.outWidth <= 0) throw IOException("封面不可用")
                    }
                }
                val input = File(staging, "source")
                fetch(asset.url, input, 512L shl 20, task)
                task.stage = "整理音频与歌词"
                val track = prepareOffline(input)
                val lyrics = words.await()
                if (lyrics.original.isNotBlank()) staging.taggedLyrics().writeText(lyrics.original)
                if (lyrics.translation.isNotBlank()) File(staging, "zh-CN.lrc").writeText(lyrics.translation)
                cover.await()
                val info = org.json.JSONObject().put("id", song.id).put("title", song.title)
                    .put("artist", song.artist).put("album", song.album).put("durationMs", song.duration)
                    .put("quality", asset.level).put("format", track.extension).put("bytes", track.length())
                File(staging, "metadata.json").writeText(info.toString())
            }
            currentCoroutineContext().ensureActive()
            if (!staging.renameTo(bundle(song))) throw IOException("下载保存失败")
            audio(song, false).delete()
        } finally { if (staging.exists()) staging.deleteRecursively() }
    }
    suspend fun save(song: Song, pin: Boolean, asset: AudioAsset?, task: Transfer, getLyrics: suspend () -> Lyrics) = withContext(transfer) {
        if (pin) {
            saveBundle(song, requireNotNull(asset), task, getLyrics)
            return@withContext
        }
        val target = audio(song, false)
        publish(target) { file ->
            when {
                song.session -> file.outputStream().use { renderSession(song.id.last().digitToInt(), it) }
                song.cloud -> fetch(requireNotNull(asset).url, file, 200L shl 20, task)
                else -> app.contentResolver.openInputStream(Uri.parse(song.document))?.use {
                    copy(it, file, 200L shl 20, progress = task)
                } ?: throw IOException("文件不可用")
            }
            if (!song.session) {
                val meta = MediaMetadataRetriever()
                try {
                    meta.setDataSource(file.path)
                    if (meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") throw IOException("音频不可用")
                } finally { meta.release() }
            }
        }
        trim()
    }
    suspend fun lrc(song: Song, value: Lyrics? = null) = withContext(Dispatchers.IO) {
        val dir = bundle(song)
        val stored = dir.isDirectory
        val file = if (stored) dir.taggedLyrics() else File(if (song.cloud) cache else downloads, song.id + ".lrc")
        val translated = if (stored) File(dir, "zh-CN.lrc") else File(cache, song.id + ".zh.lrc")
        if (value != null) {
            publish(file) { it.writeText(value.original) }
            if (value.translation.isNotBlank()) publish(translated) { it.writeText(value.translation) }
            else translated.delete()
        }
        Lyrics(if (file.complete()) file.touch().readText() else "",
            if (translated.complete()) translated.touch().readText() else "").verses()
    }
    // Decode each shipped cover once, not once per display size (grid, list, mini and full player).
    suspend fun sessionArt(name: String): Bitmap? = withContext(artwork) {
        bitmaps[name]?.let { return@withContext it }
        val id = when (name) {
            "arc" -> I.arc
            "ice" -> I.ice
            "classic" -> I.classic
            "petal" -> I.petal
            "orb" -> I.orb
            else -> return@withContext null
        }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.resources, id)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = 640f / minOf(w, h)
            val width = (w * scale).toInt().coerceAtLeast(640)
            val height = (h * scale).toInt().coerceAtLeast(640)
            val x = (width - 640) / 2
            val y = (height - 640) / 2
            decoder.setTargetSize(width, height)
            decoder.crop = android.graphics.Rect(x, y, x + 640, y + 640)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.also { bitmaps.put(name, it) }
    }
    suspend fun cover(song: Song, network: Boolean): Bitmap? = withContext(transfer) {
        val key = song.id + song.art
        bitmaps[key]?.let { return@withContext it }
        val saved = if (song.cloud) File(bundle(song), "cover") else File(downloads, "imports/${song.id}.art")
        val file = saved.takeIf { it.complete() } ?: File(cache, song.id + ".art")
        try {
            if (!file.complete()) {
                if (song.cloud && (!network || !musicCdn(song.art))) return@withContext null
                publish(file) { part ->
                    if (song.cloud) fetch(song.art.substringBefore('?') + "?param=640y640", part, 5L shl 20)
                    else {
                        val meta = MediaMetadataRetriever()
                        try {
                            meta.setDataSource(app, Uri.parse(song.document))
                            val bytes = meta.embeddedPicture ?: throw IOException("无内嵌封面")
                            part.writeBytes(bytes)
                        } finally { meta.release() }
                    }
                }
                trim()
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.touch().path, opts)
            opts.inJustDecodeBounds = false
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 1024) opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            BitmapFactory.decodeFile(file.path, opts)?.also { bitmaps.put(key, it) } ?: run { file.delete(); null }
        } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null } catch (_: SecurityException) { null }
    }
}
