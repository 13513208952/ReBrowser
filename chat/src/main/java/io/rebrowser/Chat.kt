package io.rebrowser

import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import org.json.JSONObject

internal class Chat : WebTask() {
    override fun module() = "chat"
    override fun startUrl() = "https://chatgpt.com/"
    override fun desktop() = false
    override fun decorate() = floating(I.i_ellipsis_vertical, "对话工具", ::tools)
    private var outline: String? = null
    override fun tools() = showTools("对话工具") { panel ->
        Entry(I.i_square_plus, "新对话") { panel.dismiss(); go(startUrl()) }
        Entry(I.i_folder_open, "添加附件") { panel.dismiss(); command("attach") }
        Entry(I.i_layers, "我的提问", "在当前对话中定位问题") {
            panel.dismiss()
            if (Sites.trusted(module(), current)) {
                outline = current
                command("outline")
            } else note("请先打开对话")
        }
        Entry(I.i_arrow_right, "定位最后一条消息") { panel.dismiss(); command("end") }
        Entry(I.i_arrow_left, "回到对话顶部") { panel.dismiss(); command("top") }
        Entry(I.i_refresh_cw, "刷新") { panel.dismiss(); page.engine.reload() }
    }
    override fun opened(url: String) { outline = null }
    override fun message(url: String, event: JSONObject) {
        when (event.optString("type")) {
            "manual" -> note("请使用输入框旁的附件按钮")
            "outline" -> {
                if (!resumed || outline != current) return
                outline = null
                val questions = event.optJSONArray("items") ?: return
                if (questions.length() == 0) { note("没有已加载的提问"); return }
                val route = current
                showTools("最近的提问", secure = true) { panel ->
                    for (i in 0 until minOf(questions.length(), 32)) {
                        val question = questions.optString(i)
                        Entry(I.i_file_text, question.ifBlank { "附件消息" }) {
                            panel.dismiss()
                            if (current == route) command("jump:$i")
                        }
                    }
                }
            }
        }
    }
}
