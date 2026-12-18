package io.rebrowser

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import org.json.JSONObject

private fun JSONObject.rows(name: String): List<JSONObject> {
    val items = optJSONArray(name) ?: return emptyList()
    return List(items.length()) { items.getJSONObject(it) }
}

internal class AdminUi(private val a: AdminScreen) {
    private enum class Tab(val title: String) { Overview("设备管理"), People("身份与授权"), Log("操作审计") }
    private var tab by mutableStateOf(Tab.Overview)
    private var status by mutableStateOf(JSONObject())
    private var data by mutableStateOf(JSONObject())
    val view = reView(a) { Dashboard() }
    fun render(summary: JSONObject) {
        status = summary
        if (tab == Tab.Log && summary.optInt("seconds") == 0) tab = Tab.Overview
        data = when (tab) {
            Tab.Overview -> summary
            Tab.People -> a.call("inbox")
            Tab.Log -> a.call("audit")
        }
    }
    private fun show(value: Tab) { tab = value; a.draw() }
    fun back(): Boolean {
        if (tab == Tab.Overview) return false
        show(Tab.Overview)
        return true
    }
    @Composable private fun Dashboard() {
        val seconds = status.optInt("seconds")
        val owner = seconds > 0
        val minutes = (seconds + 59) / 60
        key(tab) {
            Page(tab.title, { if (!back()) a.finish() }, tools = { Tool(I.i_refresh_cw, "刷新") { a.draw() } }) {
                when (tab) {
                    Tab.Overview -> {
                        item { Group {
                            Entry(I.i_shield_check, if (owner) "机主授权 · 剩余 $minutes 分钟" else "机主临时授权",
                                if (owner) "点按结束本机最高权限会话" else "通过系统认证后生效 15 分钟", active = owner) { a.owner(owner) }
                            Entry(I.i_key_round, "身份与授权", "核对桌面端公钥指纹，分配管理范围") { show(Tab.People) }
                            if (owner) Entry(I.i_history, "操作审计", "最近 200 条") { show(Tab.Log) }
                        } }
                        item { Heading("模块与资源") }
                        item { Group {
                            Entry(I.i_layers, "${status.optString("engine")}  ·  ${status.optString("version")}",
                                if (status.has("pid")) "宿主进程 ${status.optInt("pid")}  ·  PSS ${status.optInt("pssKB") / 1024} MB" else "认证后可查看宿主内存和调整策略")
                        } }
                        items(status.rows("modules")) { module ->
                            val enabled = module.getBoolean("enabled")
                            val detail = buildList {
                                add(if (enabled) "允许" else "已暂停")
                                if (!module.getBoolean("javascript")) add("脚本已关闭")
                                if (!module.getBoolean("downloads")) add("下载已关闭")
                                if (module.getString("id") == "browser") add("驻留上限 ${status.optInt("limit")} 页")
                            }.joinToString(" · ")
                            Group { Entry(if (enabled) I.i_globe else I.i_pause, module.getString("name"), detail) {
                                if (!owner) a.note("请先通过机主认证") else controls(module)
                            } }
                        }
                    }
                    Tab.People -> {
                        item { Group {
                            val mode = when {
                                status.optBoolean("deviceDisabled") -> "专属免确认已撤销"
                                status.optBoolean("designated") -> "指定设备 · 根签名免机主确认"
                                else -> "普通设备 · 长期根授权需机主认证"
                            }
                            Entry(I.i_shield_check, mode, "预置根公钥指纹")
                            SelectionContainer { Text(status.optString("root"), Modifier.padding(16.dp, 0.dp, 16.dp, 16.dp), style = MaterialTheme.typography.bodySmall) }
                        } }
                        for ((key, label) in listOf("requests" to "待审批 · 申请有效期 5 分钟", "admins" to "已授权")) {
                            val rows = data.rows(key)
                            item { Heading(label) }
                            if (rows.isEmpty()) item { Group { Entry(I.i_key_round, if (key == "requests") "暂无申请" else "暂无管理员") } }
                            items(rows) { row ->
                                val id = row.getString("id")
                                val pending = key == "requests"
                                Group {
                                    val pinned = row.optBoolean("pinned")
                                    val session = row.optBoolean("temporary")
                                    val detail = when {
                                        !pending -> "点按撤销此身份"
                                        session -> "临时最高权限 · 核对指纹后认证 15 分钟"
                                        pinned -> "根签名已验证 · 认证后长期授权"
                                        else -> "下属管理员 · 核对完整指纹后审批"
                                    }
                                    Entry(I.i_key_round, if (pending) row.optString("name") else "${row.optString("role")} · ${row.optString("scope")}", detail) {
                                        if (pending) a.approve(id, pinned, session) else a.revoke(id)
                                    }
                                    SelectionContainer { Text(id, Modifier.padding(16.dp, 0.dp, 16.dp, 16.dp), style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                    Tab.Log -> {
                        val lines = data.optJSONArray("audit")
                        if (lines != null) items(lines.length()) { i -> Group { Text(lines.getString(i), Modifier.padding(16.dp)) } }
                    }
                }
            }
        }
    }
    private fun controls(m: JSONObject) {
        val id = m.getString("id")
        a.showTools(m.getString("name")) { panel ->
            fun update(op: String, title: String, value: Boolean) {
                panel.dismiss()
                a.confirm(title, "将应用到 ${m.getString("name")}，可能中断未保存的工作。") {
                    a.call(op, "target", id, "value", value); a.draw()
                }
            }
            val enabled = m.getBoolean("enabled")
            Entry(I.i_play, "允许运行", end = { Switch(enabled, null) }) {
                update(if (enabled) "pause" else "resume", if (enabled) "暂停模块" else "恢复模块", !enabled)
            }
            for ((op, title) in listOf("javascript" to "JavaScript", "downloads" to "接收下载")) {
                val on = m.getBoolean(op)
                Entry(if (op == "javascript") I.i_file_text else I.i_download, title, end = { Switch(on, null) }) {
                    update(op, (if (on) "停用" else "启用") + title, !on)
                }
            }
            if (id == "browser") Entry(I.i_layers, "驻留子页上限", "当前 ${status.optInt("limit")} 页") {
                panel.dismiss()
                a.select("驻留子页上限", Array(8) { (it + 1).toString() }) { n -> a.call("limit", "target", id, "value", n + 1); a.draw() }
            }
            Entry(I.i_archive, "释放会话", "保留网站存储") { update("release", "释放会话", true) }
        }
    }
}
