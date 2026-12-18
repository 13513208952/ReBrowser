package io.rebrowser

import android.app.Service
import android.content.Intent
import android.database.ContentObserver
import android.os.*
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import io.rebrowser.Diagnostics.Event
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.IOException

internal fun trace(event: Event) = Diagnostics.history.add("music", event)

internal class PlayerService : Service(), Player.Listener {
    inner class Connection : Binder() { val service get() = this@PlayerService }
    override fun onBind(intent: Intent) = Connection()
    private val main = Handler(Looper.getMainLooper())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val library by lazy { MusicLibrary(this) { notice("曲库保存失败，请检查存储空间") } }
    val files by lazy { MusicFiles(this) }
    val catalog by lazy { Catalog(this) }
    private val window by lazy { LyricWindow(this) }
    private var player: ExoPlayer? = null
    private var session: MusicSession? = null
    private var loading: Job? = null
    private var ticking: Job? = null
    private var lyricsJob: Job? = null
    private var generation = -1
    private var enabled = false
    var onlineAllowed by mutableStateOf(false); private set
    var downloadAllowed by mutableStateOf(false); private set
    var requested by mutableStateOf(false); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var verses by mutableStateOf(emptyList<Verse>()); private set
    var lyricMode by mutableIntStateOf(0); private set
    @Volatile private var source = "idle"
    private var lastSave = 0L
    private val idle = Runnable { if (!requested) stop() }
    private val observer = object : ContentObserver(main) { override fun onChange(selfChange: Boolean) = policy() }
    private fun policy() {
        val p = Platform.policy(this, "music")
        val wasOnline = onlineAllowed
        val release = p.getInt("release")
        enabled = p.getBoolean("enabled") && (generation == -1 || generation == release)
        generation = release
        onlineAllowed = enabled && p.getBoolean("javascript")
        downloadAllowed = enabled && p.getBoolean("downloads")
        if (!downloadAllowed || wasOnline && !onlineAllowed) catalog.cancelTransfers()
        if (!onlineAllowed) catalog.disconnect()
        if (!enabled || (!onlineAllowed && source == "online")) stop()
    }
    override fun onCreate() {
        super.onCreate()
        contentResolver.registerContentObserver(Platform.uri(this), true, observer)
        policy()
        scope.launch {
            try {
                position = library.restore()
                duration = library.song?.duration ?: 0
                trace(Event.LIBRARY_READY)
                Platform.music = control
                readLyrics(false)
                catalog.inventory()
            } catch (_: android.database.SQLException) { notice("曲库读取失败，请检查存储空间") }
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!library.ready || !enabled || session == null) stopSelf(startId)
        else when (intent?.action) {
            "play" -> play()
            "pause" -> pause()
            "next" -> skip(1)
            "previous" -> skip(-1)
            "stop" -> stop()
        }
        return START_NOT_STICKY
    }
    fun notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun engine(): ExoPlayer = player ?: ExoPlayer.Builder(this).build().also {
        it.setAudioAttributes(AudioAttributes.DEFAULT, true)
        it.setHandleAudioBecomingNoisy(true)
        it.setWakeMode(C.WAKE_MODE_LOCAL)
        it.addListener(this)
        player = it
    }
    fun choose(id: String, order: List<String> = library.queue) {
        if (!enabled || !library.ready || id !in order) return
        resetTrack()
        library.select(order, id)
        duration = library.songs.getValue(id).duration
        position = 0
        library.checkpoint(0)
        play()
    }
    fun play() {
        if (!enabled || !library.ready || requested) return
        val song = library.song ?: return
        main.removeCallbacks(idle)
        requested = true
        if (session == null) {
            try {
                startService(Intent(this, PlayerService::class.java))
                session = MusicSession(this)
                session!!.publish()
            } catch (_: IllegalStateException) { stop(); notice("请在前台启动播放"); return }
        } else session?.publish()
        val existing = player
        if (existing != null && existing.currentMediaItem != null && existing.playerError == null && existing.playbackState != Player.STATE_IDLE) {
            existing.play()
            return
        }
        trace(Event.PREPARE)
        loading = scope.launch {
            try {
                val local = files.local(song)
                val audio = if (local != null) {
                    source = when (local.source) { Event.OFFLINE_SOURCE -> "download"; Event.CACHE_HIT -> "cache"; else -> "local" }
                    local
                } else {
                    source = "online"
                    LocalAudio(android.net.Uri.parse(catalog.stream(song)), Event.STREAM_SOURCE)
                }
                ensureActive()
                trace(audio.source)
                val p = engine()
                p.setMediaItem(MediaItem.Builder().setMediaId(song.id).setUri(audio.uri).build(), position)
                p.prepare()
                p.play()
                readLyrics(source == "online")
                if (song.session) catalog.inventory()
            } catch (e: SourceError) { fail(e.message!!) }
            catch (_: IOException) { fail("无法打开音频，请检查文件或网络") }
            catch (_: SecurityException) { fail("文件访问授权已失效，请重新导入") }
        }
    }
    fun pause() {
        if (!requested) return
        requested = false
        loading?.cancel()
        player?.pause()
        save()
        trace(Event.PAUSE)
        session?.publish()
        main.postDelayed(idle, 120000)
    }
    fun stop() {
        main.removeCallbacks(idle)
        save()
        resetTrack()
        player?.release(); player = null
        session?.close(); session = null
        window.close(); lyricMode = 0
        stopSelf()
    }
    private fun resetTrack() {
        requested = false
        playing = false
        source = "idle"
        loading?.cancel(); ticking?.cancel(); lyricsJob?.cancel()
        player?.apply { pause(); stop(); clearMediaItems() }
        verses = emptyList()
        if (lyricMode != 0) window.update("")
    }
    private fun fail(reason: String) {
        trace(Event.ERROR)
        stop()
        notice(reason)
    }
    private fun save() {
        player?.takeIf { it.currentMediaItem != null && it.playbackState != Player.STATE_ENDED }?.let { position = it.currentPosition }
        library.checkpoint(position)
    }
    fun seek(ms: Long) {
        position = ms.coerceIn(0, duration)
        player?.seekTo(position)
        library.checkpoint(position)
        session?.publish()
    }
    fun skip(direction: Int) {
        val list = library.queue
        if (list.isNotEmpty()) choose(list[Math.floorMod(list.indexOf(library.current) + direction, list.size)])
    }
    fun queueNext(song: Song) {
        if (song.id == library.current) return
        if (library.queue.isEmpty()) {
            library.select(listOf(song.id), song.id)
            duration = song.duration
            library.checkpoint(0)
            notice("已添加到播放队列")
            return
        }
        val order = (library.queue - song.id).toMutableList()
        order.add(order.indexOf(library.current) + 1, song.id)
        library.select(order, library.current)
        notice("已添加到下一首")
    }
    fun setLyricsMode(mode: Int) {
        window.setMode(mode)
        lyricMode = window.mode
        updateLine()
    }
    private fun updateLine() {
        if (lyricMode != 0) {
            window.update(if (playing) verses.getOrNull(verses.at(position))?.text ?: library.song?.title.orEmpty() else "")
            lyricMode = window.mode
        }
    }
    fun readLyrics(remote: Boolean) {
        lyricsJob?.cancel()
        val s = library.song ?: return
        lyricsJob = scope.launch {
            try {
                verses = files.lrc(s)
                if (remote && verses.isEmpty()) {
                    val lyrics = catalog.lyrics(s)
                    if (lyrics.original.isNotBlank()) verses = files.lrc(s, lyrics)
                }
            } catch (_: IOException) { /* Lyrics never gate playback. */ }
        }
    }
    override fun onPlayerError(error: PlaybackException) = fail("音频不可用或格式不受支持，请重新选择音源")
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && requested && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) pause()
    }
    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_ENDED && requested) {
            if (library.repeatOne) choose(library.current) else skip(1)
        } else if (state == Player.STATE_READY) {
            player?.duration?.takeIf { it > 0 }?.let { duration = it }
            session?.publish()
        }
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        playing = isPlaying
        ticking?.cancel()
        updateLine()
        session?.publish()
        if (!isPlaying) return
        trace(Event.PLAY)
        val id = library.current
        library.put("history", "最近播放", listOf(id) + (library.ids("history") - id).take(99))
        ticking = scope.launch {
            while (isActive) {
                position = player!!.currentPosition
                updateLine()
                val now = SystemClock.elapsedRealtime()
                if (now - lastSave >= 10000) { library.checkpoint(position); lastSave = now }
                delay(300)
            }
        }
    }
    // Binder calls may hold the provider lock. Never block that thread waiting for the main looper.
    private val control = Platform.BrowserControl { _, q ->
        val action = q.getString("action")
        val n = q.optInt("value", -1)
        val list = library.queue
        val command: () -> Unit = when (action) {
            "state" -> return@BrowserControl JSONObject().put("source", source).put("playing", playing)
                .put("requested", requested).put("positionMs", position).put("durationMs", duration)
                .put("index", list.indexOf(library.current) + 1).put("count", list.size).put("repeatOne", library.repeatOne)
            "play" -> ::play
            "pause" -> ::pause
            "stop" -> ::stop
            "next" -> { { skip(1) } }
            "previous" -> { { skip(-1) } }
            "repeat" -> { { library.toggleRepeat(position) } }
            "refresh" -> { { catalog.refresh() } }
            "seek" -> { require(n.toLong() in 0..duration); { seek(n.toLong()) } }
            "select" -> { require(n in 1..list.size); { choose(list[n - 1]) } }
            else -> throw IllegalArgumentException("未知播放操作")
        }
        main.post { if (enabled && scope.isActive) command() }
        JSONObject().put("queued", true)
    }
    override fun onDestroy() {
        Platform.music = null
        contentResolver.unregisterContentObserver(observer)
        enabled = false
        stop()
        catalog.shutdown()
        scope.cancel()
        library.shutdown()
        super.onDestroy()
    }
}
