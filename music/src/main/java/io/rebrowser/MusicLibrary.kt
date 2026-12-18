package io.rebrowser

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONArray
import java.io.IOException
import java.util.UUID

internal data class Song(val id: String, val title: String, val artist: String, val duration: Long,
                         val art: String = "", val document: String = "", val album: String = "") {
    val cloud get() = id.startsWith("n:")
    val session get() = id.startsWith("s:")
    fun json() = JSONArray(listOf(id, title, artist, duration, art, document, album)).toString()
}

internal val sessions = if (!io.rebrowser.music.BuildConfig.DEBUG) emptyList() else listOf("夜航", "冰层之下", "金色余晖", "回声落下", "星尘", "两重天光").mapIndexed { i, title ->
    Song("s:$i", title, listOf("Nocturne", "Glacier", "Afterglow", "Echoes", "Dust", "Twilight")[i],
        48000, listOf("arc", "ice", "classic", "petal", "dust", "orb")[i])
}

internal data class Shelf(val name: String, val ids: List<String>, val art: String = "", val loaded: Boolean = true)
internal data class Verse(val start: Long, val text: String)
private val stamp = Regex("""\[(\d{1,3}):(\d\d)(?:[.:](\d{1,3}))?]""")
internal fun parseLrc(text: String): List<Verse> = buildList {
    for (line in text.lineSequence()) {
        val words = line.substringAfterLast(']').trim()
        if (words.isEmpty()) continue
        stamp.findAll(line).forEach { match ->
            val (min, sec, fraction) = match.destructured
            add(Verse(min.toLong() * 60000 + sec.toInt() * 1000 + fraction.padEnd(3, '0').toInt(), words))
        }
    }
}.sortedBy { it.start }

internal fun List<Verse>.at(ms: Long): Int {
    val index = binarySearch { it.start.compareTo(ms) }
    return if (index >= 0) index else -index - 2
}

internal fun readSong(context: Context, uri: Uri, media: Uri = uri, tags: org.json.JSONObject? = null): Song {
    val resolver = context.contentResolver
    val file = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "本地音乐"
    val meta = MediaMetadataRetriever()
    try {
        meta.setDataSource(context, media)
        fun tag(key: Int) = meta.extractMetadata(key)?.takeIf { it.isNotBlank() }
        if (tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") throw IOException("无法读取音频")
        if (media == uri) resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val artists = tags?.optJSONArray("artist")?.let { rows ->
            (0 until minOf(rows.length(), 64)).mapNotNull { rows.optJSONArray(it)?.optString(0)?.takeIf(String::isNotBlank) }
                .joinToString(" / ").takeIf(String::isNotBlank)
        }
        return Song("f:" + UUID.nameUUIDFromBytes(uri.toString().toByteArray()),
            (tags?.optString("musicName")?.takeIf(String::isNotBlank) ?: tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: file.substringBeforeLast('.')).take(256),
            (artists ?: tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "本地音乐").take(256),
            tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0, document = media.toString(),
            album = (tags?.optString("album")?.takeIf(String::isNotBlank) ?: tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()).take(256))
    } finally { meta.release() }
}

/** One ordered writer across service restarts. Only changed shelves and metadata are serialized. */
private val databaseIO = Dispatchers.IO.limitedParallelism(1)
internal class MusicLibrary(context: Context, private val failure: () -> Unit) : SQLiteOpenHelper(context, "remusic.db", null, 1) {
    private val writer = CoroutineScope(SupervisorJob() + databaseIO)
    val songs = mutableStateMapOf<String, Song>().apply { sessions.forEach { put(it.id, it) } }
    val shelves = mutableStateMapOf<String, Shelf>()
    var queue by mutableStateOf(sessions.map { it.id }); private set
    var current by mutableStateOf(queue.firstOrNull().orEmpty()); private set
    var repeatOne by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    val song get() = songs[current]
    fun ids(key: String) = shelves[key]?.ids.orEmpty()
    fun tracks(key: String) = ids(key).mapNotNull(songs::get)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE library (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = error("不支持的曲库版本")

    suspend fun restore(): Long {
        val tracks = mutableMapOf<String, Song>()
        val lists = mutableMapOf<String, Shelf>()
        var cursor: JSONArray? = null
        withContext(databaseIO) {
            readableDatabase.rawQuery("SELECT key,value FROM library", null).use { c ->
                while (c.moveToNext()) {
                    val key = c.getString(0)
                    if (sessions.isEmpty() && (key == "sessions" || key.startsWith("track/s:"))) continue
                    val a = JSONArray(c.getString(1))
                    when {
                        key == "position" -> cursor = a
                        key.startsWith("track/") -> tracks[a.getString(0)] = Song(a.getString(0), a.getString(1), a.getString(2), a.getLong(3), a.getString(4), a.getString(5), a.optString(6))
                        else -> {
                            val ids = a.getJSONArray(1)
                            val restored = List(ids.length(), ids::getString)
                            lists[key] = Shelf(a.getString(0), if (sessions.isEmpty()) restored.filterNot { it.startsWith("s:") } else restored, a.getString(2),
                                a.optBoolean(3, !key.startsWith("cloud:") || ids.length() > 0))
                        }
                    }
                }
            }
        }
        songs.putAll(tracks)
        shelves.putAll(lists)
        queue = ids("queue").filter(songs::containsKey).ifEmpty { queue }
        val saved = cursor
        current = saved?.getString(0)?.takeIf(queue::contains) ?: queue.firstOrNull().orEmpty()
        repeatOne = saved?.optBoolean(2) == true
        ready = true
        return if (saved != null && current == saved.getString(0)) saved.getLong(1) else 0
    }

    private fun write(block: SQLiteDatabase.() -> Unit) {
        writer.launch {
            try {
                writableDatabase.apply {
                    beginTransaction()
                    try { block(); setTransactionSuccessful() } finally { endTransaction() }
                }
            } catch (_: android.database.SQLException) { withContext(Dispatchers.Main) { failure() } }
        }
    }
    private fun SQLiteDatabase.save(key: String, value: String) = execSQL("INSERT OR REPLACE INTO library VALUES (?,?)", arrayOf(key, value))
    fun remember(items: List<Song>) {
        val changed = items.filter { songs[it.id] != it }
        if (changed.isEmpty()) return
        changed.forEach { songs[it.id] = it }
        write { for (s in changed) save("track/" + s.id, s.json()) }
    }
    fun put(key: String, title: String, ids: List<String>, art: String = "", loaded: Boolean = true) {
        val unique = ids.distinct()
        val shelf = Shelf(title, if (key == "likes") unique.sortedBy { !it.startsWith("n:") } else unique, art, loaded)
        if (shelves[key] == shelf) return
        shelves[key] = shelf
        write { save(key, JSONArray().put(title).put(JSONArray(shelf.ids)).put(art).put(loaded).toString()) }
    }
    fun delete(key: String) {
        shelves.remove(key)
        write { delete("library", "key=?", arrayOf(key)) }
    }
    fun toggle(key: String, id: String) {
        val ids = ids(key)
        val next = if (id in ids) ids - id else listOf(id) + ids
        put(key, shelves[key]?.name ?: "我喜欢", next)
    }
    fun select(order: List<String>, id: String) {
        require(id in order && id in songs)
        if (queue != order) {
            put("queue", "播放队列", order)
            queue = ids("queue")
        }
        current = id
    }
    fun toggleRepeat(ms: Long) { repeatOne = !repeatOne; checkpoint(ms) }
    fun checkpoint(ms: Long) {
        if (!ready) return
        val value = JSONArray().put(current).put(ms).put(repeatOne).toString()
        write { save("position", value) }
    }
    fun shutdown() { writer.launch { close() } }
}
