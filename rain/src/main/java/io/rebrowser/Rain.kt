package io.rebrowser

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import org.json.JSONObject

internal class Rain : WebTask() {
    override fun module() = "rain"
    override fun startUrl() = "https://www.yuketang.cn/web"
    override fun desktop() = true
    override fun configure() { super.configure(); page.engine.viewport(tablet() && landscape() && !isInMultiWindowMode) }
    override fun decorate() = floating(I.i_file_text, "课堂助手", ::tools)
    private var awaiting: String? = null
    private val expire = Runnable { awaiting = null }
    private val focus get() = prefs.getBoolean("focus", false)
    override fun opened(url: String) { awaiting = null }
    override fun message(url: String, event: JSONObject) {
        when (event.optString("type")) {
            "ready" -> command(if (focus) "focus" else "normal")
            "empty" -> note("当前页面没有可续播的视频")
            "tap" -> note("请点击视频播放按钮")
            "selection" -> {
                if (awaiting != current || !resumed) return
                awaiting = null
                input("向学习助手提问 · 确认后选择分享目标", event.optString("text")) { question ->
                    if (question.isNotEmpty()) {
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, question)
                        startActivity(Intent.createChooser(share, "将这段文字发送到…"))
                    }
                }
            }
        }
    }
    override fun tools() {
        val lesson = Uri.parse(current.ifEmpty { startUrl() })
        val key = lesson.buildUpon().clearQuery().apply {
            for (name in lesson.queryParameterNames.sorted()) {
                if (name.lowercase().endsWith("id") || name in setOf("lesson", "chapter", "unit", "page"))
                    appendQueryParameter(name, lesson.getQueryParameter(name))
            }
        }.build().toString()
        val notes = getSharedPreferences("lesson-notes", MODE_PRIVATE)
        val trusted = Sites.trusted(module(), key)
        showTools("课堂助手") { panel ->
            Entry(I.i_house, "我的课程") { panel.dismiss(); go(startUrl()) }
            if (trusted) {
                Entry(I.i_monitor, if (focus) "恢复完整讲义" else "专注讲义", "切换课程侧栏与讲义空间") {
                    prefs.edit().putBoolean("focus", !focus).apply(); command(if (focus) "focus" else "normal"); panel.dismiss()
                }
                Entry(I.i_play, "继续学习", "恢复本课视频进度") { panel.dismiss(); command("resume") }
                Entry(I.i_share_2, "提问", "编辑选中文字，确认后分享") {
                    panel.dismiss(); awaiting = current; command("selection"); frame.removeCallbacks(expire); frame.postDelayed(expire, 4000)
                }
                var text by remember { mutableStateOf(notes.getString(key, "").orEmpty()) }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    label = { Text("本课笔记 · 仅保存在设备上") }, minLines = if (shortScreen()) 3 else 6, maxLines = 10)
                Button(onClick = {
                    notes.edit().apply { if (text.isBlank()) remove(key) else putString(key, text) }.apply()
                    note(if (text.isBlank()) "笔记已移除" else "笔记已保存"); panel.dismiss()
                }, modifier = Modifier.padding(16.dp, 8.dp)) { Text("保存笔记") }
            }
            Entry(I.i_refresh_cw, "重新加载") { panel.dismiss(); page.engine.reload() }
        }
    }
}
