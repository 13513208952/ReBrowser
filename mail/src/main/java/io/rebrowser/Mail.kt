package io.rebrowser

import android.content.ContentValues
import android.database.sqlite.*
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal class Mail : WebTask() {
    private var pending: String? = null
    private val expire = Runnable { pending = null; note("邮件读取超时，请打开正文后重试") }
    private val db by lazy {
        object : SQLiteOpenHelper(applicationContext, "offline.db", null, 1) {
            override fun onCreate(db: SQLiteDatabase) = db.execSQL("CREATE TABLE mail(id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL)")
            override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("未知的离线库版本")
        }
    }
    override fun module() = "mail"
    override fun startUrl() = "https://outlook.office.com/mail/"
    override fun onCreate(saved: Bundle?) { super.onCreate(saved); window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    override fun opened(url: String) { cancelRead() }
    private fun cancelRead() { pending = null; frame.removeCallbacks(expire) }
    override fun onPause() { cancelRead(); super.onPause() }
    override fun release() { cancelRead(); super.release() }
    override fun tools() = showTools("ReOutlook") { panel ->
        val mail = startUrl()
        Entry(I.i_mail, "收件箱") { panel.dismiss(); go(mail) }
        Entry(I.i_square_plus, "撰写邮件") { panel.dismiss(); go(mail + "deeplink/compose") }
        Entry(I.i_download, "保存当前邮件正文", "仅保存纯文本，不包括附件") {
            panel.dismiss()
            if (Sites.trusted("mail", current)) {
                cancelRead(); pending = current; command("read"); frame.postDelayed(expire, 4000)
            } else note("请先打开一封邮件")
        }
        Entry(I.i_archive, "离线阅读", "搜索或移除本机副本") { panel.dismiss(); library() }
        Entry(I.i_refresh_cw, "刷新") { panel.dismiss(); page.engine.reload() }
    }
    override fun message(url: String, event: JSONObject) {
        if (pending != current || !resumed || event.optString("type") != "body") return
        cancelRead()
        val body = event.optString("text")
        if (body.isBlank()) { note("没有找到打开的邮件正文"); return }
        val title = event.optString("title").ifBlank { "无主题邮件" }
        val detail = if (event.optBoolean("truncated")) "仅保存前 80,000 个字符。" else "不包括附件。"
        showTools("保存离线副本？") { panel ->
            Entry(I.i_mail, title, "$detail 本机副本在退出邮箱后仍可阅读。")
            Button(onClick = {
                panel.dismiss()
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        db.writableDatabase.insert("mail", null, ContentValues().apply { put("title", title); put("body", body) })
                    }
                    note(if (result >= 0) "已保存到离线阅读" else "保存失败，请检查存储空间")
                }
            }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("确认保存") }
        }
    }
    private fun library() = showTools("离线阅读") { panel ->
        var query by remember { mutableStateOf("") }
        var limit by remember { mutableIntStateOf(24) }
        var selected by remember { mutableStateOf<Long?>(null) }
        val rows by produceState<List<Pair<Long,String>>?>(null, query, limit, selected) {
            value = null
            if (query.isNotBlank()) delay(150)
            value = withContext(Dispatchers.IO) {
                db.readableDatabase.rawQuery("SELECT id,title FROM mail WHERE instr(lower(title),lower(?))>0 OR instr(lower(body),lower(?))>0 ORDER BY id DESC LIMIT ?",
                    arrayOf(query, query, (limit + 1).toString())).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }
            }
        }
        val id = selected
        if (id == null) {
            OutlinedTextField(query, { query = it; limit = 24 }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                singleLine = true, label = { Text("搜索标题或正文") })
            rows?.let { list ->
                if (list.isEmpty()) Heading(if (query.isBlank()) "还没有离线邮件" else "没有匹配的邮件")
                list.take(limit).forEach { (key, title) -> Entry(I.i_mail, title) { selected = key } }
                if (list.size > limit) TextButton(onClick = { limit += 24 }) { Text("加载更多") }
            }
        } else {
            val body by produceState("", id) {
                value = withContext(Dispatchers.IO) {
                    db.readableDatabase.rawQuery("SELECT title,body FROM mail WHERE id=?", arrayOf(id.toString())).use { c ->
                        if (c.moveToFirst()) c.getString(0) + "\n\n" + c.getString(1) else "副本已移除"
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { selected = null }) { Text("返回列表") }
                TextButton(onClick = { confirm("删除本机副本？", "邮箱内的原件不受影响。") {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { db.writableDatabase.delete("mail", "id=?", arrayOf(id.toString())) }
                        selected = null
                    }
                } }) { Text("移除副本") }
            }
            SelectionContainer { Text(body, Modifier.padding(16.dp)) }
        }
    }
}
