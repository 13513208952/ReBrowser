package io.rebrowser

import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import org.json.JSONArray
import androidx.compose.runtime.*
import io.rebrowser.Diagnostics.Event
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.IOException

internal class SourceError(message: String) : IOException(message)

internal class Catalog(private val host: PlayerService) {
    private val library get() = host.library
    private val files get() = host.files
    private var adapter: NetEase? = null
    val prefs = host.getSharedPreferences("music-options", 0)
    var theme by mutableIntStateOf(prefs.getInt("theme", 0))
    var network by mutableStateOf(false); private set
    private val connectivity = host.getSystemService(ConnectivityManager::class.java)
    private val observer = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
            network = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        override fun onLost(n: Network) { network = false }
    }
    init { connectivity.registerDefaultNetworkCallback(observer, android.os.Handler(host.mainLooper)) }
    fun shutdown() { connectivity.unregisterNetworkCallback(observer); disconnect() }
    private var browsing: Job? = null
    private var fetching: Job? = null
    var fetchingCloud by mutableStateOf(false); private set
    var cloudStatus by mutableStateOf(""); private set
    private val slots = Semaphore(2)
    val transfers = mutableStateMapOf<String, Transfer>()
    var busy by mutableStateOf(false); private set
    var connected by mutableStateOf(false); private set
    var downloaded by mutableStateOf(emptySet<String>()); private set
    var cached by mutableStateOf(emptySet<String>()); private set
    var results by mutableStateOf(emptyList<Song>()); private set
    var status by mutableStateOf(""); private set
    fun saving(s: Song) = transfers[s.id]?.failed == false
    suspend fun inventory() {
        val (saved, buffer) = files.inventory()
        downloaded = saved
        cached = buffer
    }
    fun importAudio(uris: List<Uri>) {
        if (uris.isEmpty()) return
        host.scope.launch {
            val imported = mutableListOf<Song>()
            for (uri in uris.distinct()) {
                try { imported += files.importSong(uri) }
                catch (_: IOException) { continue }
                catch (_: SecurityException) { continue }
                catch (_: IllegalArgumentException) { continue }
            }
            library.remember(imported)
            library.put("local", "本地音乐", imported.map { it.id } + library.ids("local"))
            val converted = imported.count { it.document.startsWith("file:") }
            host.notice("已导入 ${imported.size} 首" + (if (converted > 0) "，已转换 $converted 首 NCM" else "") +
                if (imported.size < uris.size) "，其余文件不可用或重复" else "")
        }
    }
    fun importLyrics(song: Song, uri: Uri) {
        host.scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    host.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val data = ByteArray(8192)
                        while (true) {
                            val n = input.read(data)
                            if (n < 0) break
                            if (out.size() + n > 512 * 1024) throw IOException()
                            out.write(data, 0, n)
                        }
                        out.toString("UTF-8")
                    } ?: throw IOException()
                }
                if (parseLrc(text).isEmpty()) throw IOException()
                files.lrc(song, Lyrics(text))
                if (library.current == song.id) host.readLyrics(false)
                host.notice("已导入歌词")
            } catch (_: IOException) { host.notice("请选择含时间戳的 UTF-8 LRC 文件（不超过 512 KB）") }
            catch (_: SecurityException) { host.notice("无法读取此文件") }
        }
    }
    fun clearCache() { host.scope.launch { files.clear(); inventory(); host.notice("缓存已清理，已下载歌曲不受影响") } }
    fun remove(songs: List<Song>) {
        host.scope.launch {
            val failed = files.remove(songs)
            inventory()
            if (failed > 0) host.notice("$failed 首未能移除")
        }
    }
    fun download(songs: List<Song>) {
        if (!host.downloadAllowed) { host.notice("管理员已关闭下载"); return }
        val targets = songs.filter { it.cloud && it.id !in downloaded && !saving(it) }.distinctBy { it.id }
        if (targets.isEmpty()) { host.notice("没有需要下载的网易云歌曲"); return }
        host.notice("开始下载")
        targets.forEach { save(it, true) }
    }
    fun save(s: Song, pin: Boolean) {
        if (!host.downloadAllowed || saving(s) || s.id in downloaded || pin && !s.cloud) return
        val transfer = Transfer(s, pin)
        transfers[s.id] = transfer
        transfer.job = host.scope.launch {
            try {
                slots.withPermit {
                    transfer.stage = "获取音源"
                    val asset = if (s.cloud) audio(s, "download") else null
                    transfer.stage = "下载中"
                    files.save(s, pin, asset, transfer) { lyrics(s) }
                    if (pin) {
                        downloaded = setOf(s.id) + downloaded
                        cached = cached - s.id
                        if (s.id == library.current) host.readLyrics(false)
                    } else inventory()
                    trace(Event.DOWNLOAD_READY)
                    if (!pin) host.notice("已缓存，可离线播放")
                }
            } catch (e: IOException) {
                transfer.fail(if (e is SourceError) e.message!! else "文件不完整或网络不可用")
            } catch (_: IllegalArgumentException) { transfer.fail("无法识别音频格式") }
            catch (_: SecurityException) { transfer.fail("无法访问文件") }
            finally {
                if (!pin && transfer.failed) host.notice(transfer.stage)
                if ((!pin || !transfer.failed) && transfers[s.id] === transfer) transfers.remove(s.id)
            }
        }
    }
    fun cancel(s: Song) { transfers.remove(s.id)?.job?.cancel() }
    fun cancelTransfers() = transfers.values.toList().forEach { cancel(it.song) }
    fun disconnect() {
        browsing?.cancel()
        fetching?.cancel()
        adapter?.close()
        adapter = null
        connected = false
    }
    private suspend fun request(op: String, value: String = ""): JSONObject {
        if (!host.onlineAllowed) throw SourceError("管理员已关闭在线服务，本地播放仍可用")
        val provider = adapter ?: NetEase(host).also { adapter = it }
        return provider.request(op, value, prefs.getString(op, "lossless") ?: "lossless").also { connected = true }
    }
    private suspend fun audio(s: Song, op: String): AudioAsset {
        val response = request(op, s.id.removePrefix("n:"))
        val url = response.optString("url")
        if (!musicCdn(url)) throw SourceError("官方未提供可用的授权音源")
        return AudioAsset(url, response.optString("level"))
    }
    suspend fun stream(s: Song) = audio(s, "stream").url
    suspend fun lyrics(s: Song): Lyrics {
        val reply = request("lyrics", s.id.removePrefix("n:"))
        return Lyrics(reply.optString("lyrics"), reply.optString("translation"))
    }
    private fun browse(task: suspend () -> Unit) {
        browsing?.cancel()
        browsing = host.scope.launch {
            status = ""
            busy = true
            try { task() } catch (e: SourceError) { status = e.message!!; host.notice(status) }
            finally { busy = false }
        }
    }
    private fun songs(reply: JSONObject): List<Song> {
        val rows = reply.optJSONArray("songs") ?: throw SourceError("官方曲目数据不可用")
        val items = buildList {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val id = row.optLong("id")
                if (id > 0 && row.optString("title").isNotBlank()) add(Song("n:$id", row.optString("title").take(256),
                    row.optString("artist").take(256), row.optLong("ms").coerceAtLeast(0), row.optString("art").takeIf(::musicCdn).orEmpty(),
                    album = row.optString("album").take(256)))
            }
        }.distinctBy { it.id }
        library.remember(items)
        return items
    }
    fun search(query: String) {
        results = emptyList()
        if (query.isBlank()) return
        browse {
            results = songs(request("search", query.trim().take(120)))
            if (results.isEmpty()) status = "没有匹配的在线歌曲"
        }
    }
    fun push(selection: Map<String, List<String>>) {
        if (busy || fetchingCloud || selection.isEmpty()) return
        val payloads = selection.map { (key, ids) ->
            require(key == "likes" || key.startsWith("mine:"))
            val shelf = library.shelves.getValue(key)
            val wanted = ids.toSet()
            val existing = if (key == "likes") library.ids("cloudLikes").toSet() else emptySet()
            val permitted = shelf.ids.filter { it in wanted && it !in existing && library.songs[it]?.cloud == true }
            if (permitted.isEmpty()) return@map null
            JSONObject().put("name", shelf.name).put("likes", key == "likes")
                .put("ids", JSONArray(permitted.map { it.removePrefix("n:") })).toString()
        }
        browse {
            for (body in payloads.filterNotNull()) if (!request("push", body).optBoolean("ok")) throw SourceError("推送未完成，请核对云端")
            status = "推送完成"
            host.notice(status)
        }
    }
    fun recommend() = browse {
        val tracks = songs(request("discover"))
        if (tracks.isEmpty()) throw SourceError("暂无网易云推荐")
        library.put("daily", "今日漫游", tracks.map { it.id })
        host.notice("已更新推荐")
    }
    fun refreshOnEntry() {
        if (host.onlineAllowed && network && library.ready) fetchCloud(false)
    }
    fun refresh() = fetchCloud(true)
    // Search and navigation must not cancel a multi-page import of the user's likes.
    private fun fetchCloud(manual: Boolean) {
        if (fetchingCloud) return
        fetching = host.scope.launch {
            fetchingCloud = true
            try {
                cloudStatus = importCloud()
            } catch (e: SourceError) {
                cloudStatus = e.message!!
            } finally {
                fetchingCloud = false
            }
            if (manual) host.notice(cloudStatus)
        }
    }
    private suspend fun importCloud(): String {
        val data = request("discover")
        val lists = data.optJSONArray("lists") ?: throw SourceError("暂时无法获取歌单")
        val keys = mutableSetOf<String>()
        var favorite = ""
        for (i in 0 until lists.length()) {
            val item = lists.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            if (id <= 0) continue
            val key = "cloud:$id"
            if (item.optBoolean("likes")) { favorite = key; continue }
            keys += key
            library.put(key, item.optString("title").take(128), library.ids(key), item.optString("art").takeIf(::musicCdn).orEmpty(),
                loaded = library.shelves[key]?.loaded == true)
        }
        library.shelves.keys.filter { it.startsWith("cloud:") && it !in keys }.forEach(library::delete)
        val items = songs(data)
        if (items.isNotEmpty()) library.put("daily", "今日漫游", items.map { it.id })
        if (favorite.isNotEmpty()) {
            val imported = readPlaylist(favorite)
            library.put("cloudLikes", "云端喜欢", imported)
            library.put("likes", "我喜欢", imported + library.ids("likes").filterNot { it.startsWith("n:") })
        }
        return "已获取 ${keys.size} 张歌单 · 喜欢 ${library.ids("cloudLikes").size} 首"
    }
    fun loadPlaylist(key: String) = browse { playlistIds(key, true) }
    suspend fun playlistIds(key: String, refresh: Boolean = false): List<String> {
        val current = library.shelves[key] ?: throw SourceError("歌单不存在")
        if (current.loaded && !refresh) return current.ids
        val ids = readPlaylist(key)
        if (key !in library.shelves) throw SourceError("歌单已移除")
        library.put(key, current.name, ids, current.art)
        return ids
    }
    private suspend fun readPlaylist(key: String): List<String> {
        val ids = mutableListOf<String>()
        var offset = 0
        do {
            val page = request("playlist", "${key.substringAfter(':')}:$offset")
            ids += songs(page).map { it.id }
            val next = page.optInt("next")
            if (next <= offset) break
            offset = next
        } while (true)
        return ids
    }
}
