package io.rebrowser

import android.net.Uri
import android.os.Handler
import android.os.Looper
import io.rebrowser.Diagnostics.Event
import kotlinx.coroutines.*
import org.json.JSONException
import org.json.JSONObject
import java.io.InputStream
import java.util.function.Consumer

/** Created only by explicit online operations. No Activity, cookies or reusable media URLs retained. */
internal class NetEase(private val host: PlayerService) : Engine.Host {
    private val page = "https://music.163.com/st/webplayer"
    private val main = Handler(Looper.getMainLooper())
    private val idle = Runnable { close() }
    private var engine: Engine? = null
    private var ready = CompletableDeferred<Unit>()
    private var ticket = 0L
    private val pending = mutableMapOf<Long, CompletableDeferred<JSONObject>>()
    suspend fun request(operation: String, value: String, quality: String): JSONObject {
        main.removeCallbacks(idle)
        val key = ++ticket
        val reply = CompletableDeferred<JSONObject>()
        pending[key] = reply
        try {
            if (engine == null) {
                ready = CompletableDeferred()
                engine = Backend.factory.open(this, "app-music", false, "music").apply {
                    settings(true, true)
                    load(page)
                }
            }
            val result = withTimeoutOrNull(24000) {
                ready.await()
                engine?.send(JSONObject().put("request", key).put("op", operation).put("value", value).put("quality", quality).toString())
                reply.await()
            } ?: run { trace(Event.TIMEOUT); throw SourceError("网易云连接超时，请稍后重试") }
            return when (result.optString("error")) {
                "" -> result
                "login" -> throw SourceError("请先从音乐菜单登录网易云")
                "rights" -> throw SourceError("此歌曲未提供可直接使用的授权音源")
                else -> throw SourceError("网易云服务暂不可用，请稍后刷新")
            }
        } finally {
            pending.remove(key)
            if (pending.isEmpty()) {
                if (!ready.isCompleted || !reply.isCompleted) close() else main.postDelayed(idle, 90000)
            }
        }
    }
    fun close() {
        main.removeCallbacks(idle)
        engine?.close()
        engine = null
        val error = SourceError("在线会话已结束，本地播放不受影响")
        val requests = pending.values.toList()
        ready.completeExceptionally(error)
        requests.forEach { it.completeExceptionally(error) }
    }
    override fun context() = host
    override fun allow(address: String) = address == page
    override fun event(source: String, json: String) {
        if (source.substringBefore('#') != page || json.length > 768000) return
        val data = try { JSONObject(json) } catch (_: JSONException) { return }
        when (data.optString("type")) {
            "diagnostic" -> Diagnostics.history.script("music", data.optString("code"))
            "available" -> ready.complete(Unit)
            "failure" -> close()
            "result" -> pending[data.optLong("request")]?.complete(data)
        }
    }
    override fun crashed() = close()
    override fun loadFailed(url: String, reason: String) = close()
    override fun error(reason: String) = close()
    override fun download(url: String?, mime: String?, disposition: String?, content: InputStream?) { content?.close() }
    override fun pick(types: Array<String>?, multiple: Boolean, callback: Consumer<Array<Uri>?>) = callback.accept(null)
    override fun fullScreen(enter: Boolean, exit: Runnable) { if (enter) exit.run() }
    override fun location(url: String) { if (url.substringBefore('#') != page) close() }
    override fun progress(percent: Int) = Unit
    override fun loadStarted(url: String) = trace(Event.LOAD)
    override fun loadFinished() = Unit
}
