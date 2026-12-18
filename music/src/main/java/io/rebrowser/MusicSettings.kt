package io.rebrowser

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

private val levels = listOf("lossless", "exhigh", "higher", "standard")
private val labels = listOf("无损 SQ", "极高 HQ", "较高", "标准")
private val descriptions = listOf("优先保留无损音质", "兼顾清晰度和存储空间", "适合日常移动网络", "节省流量与存储空间")
private val themes = listOf("浅色", "深色", "双晕")

@Composable private fun Quality(c: Catalog, key: String, title: String) {
    var index by remember { mutableIntStateOf(levels.indexOf(c.prefs.getString(key, "lossless")).coerceAtLeast(0)) }
    OptionEntry(if (key == "stream") I.i_music_2 else I.i_download, title, labels, descriptions, index) { i ->
        index = i
        c.prefs.edit().putString(key, levels[i]).apply()
    }
}

@Composable internal fun MusicSettings(a: Music, p: PlayerService, importAudio: () -> Unit, back: () -> Unit) {
    val c = p.catalog
    var push by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    if (push) { Push(p) { push = false }; return }
    if (clearing) MusicConfirm("清理缓存？", "移除临时音频、歌词和封面。已下载歌曲和随附文件将保留。", { clearing = false }, c::clearCache)
    Page("音乐设置", back, background = settingsBackground) {
        item { Heading("外观与歌词") }
        item { SettingsGroup {
            OptionEntry(I.i_palette, "主题风格", themes, listOf("明亮的纸白背景", "低亮度深色界面", "双晕壁纸与半透明控件"), c.theme, true) { i ->
                c.theme = i
                c.prefs.edit().putInt("theme", i).apply()
            }
            OptionEntry(I.i_file_text, "桌面歌词", listOf("关闭", "可拖动", "锁定"),
                listOf("不在其他应用上显示", "长按或拖动调整位置", "点击穿透，不遮挡操作"), p.lyricMode) { mode ->
                if (mode != 0 && !Settings.canDrawOverlays(a))
                    a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${a.packageName}")))
                else p.setLyricsMode(mode)
            }
        } }
        item { Heading("播放与下载 · 音质不可用时逐级降低") }
        item { SettingsGroup {
            Quality(c, "stream", "试听音质")
            Quality(c, "download", "下载音质")
        } }
        if (p.onlineAllowed) item { Heading("网易云音乐") }
        if (p.onlineAllowed) item { SettingsGroup {
            Entry(I.i_key_round, "网易云登录", "登录后自动获取云端歌单，覆盖网易云来源的收藏") { a.login(false) }
            if (a.tablet() && a.landscape()) Entry(I.i_monitor, "扫码登录") { a.login(true) }
            Entry(I.i_external_link, "推送目标歌单到云端", if (c.fetchingCloud) "正在获取云端歌单…" else "仅推送手动勾选的网易云歌曲") {
                if (!c.busy && !c.fetchingCloud) push = true
            }
        } }
        item { Heading("本机与应用") }
        item { SettingsGroup {
            Entry(I.i_folder_open, "导入音乐", "支持 NCM 自动转换，保留原文件", action = importAudio)
            Entry(I.i_trash_2, "清理缓存", "上限 256 MB · 保留下载和原文件") {
                clearing = true
            }
            Entry(I.i_layout_grid, "应用中心") { a.startActivity(Intent("io.rebrowser.APPS").setClassName(a, "io.rebrowser.Browser")) }
        } }
    }
}

@Composable private fun Push(p: PlayerService, close: () -> Unit) {
    val db = p.library
    val selected = remember { mutableStateMapOf<String, Set<String>>() }
    var detail by remember { mutableStateOf("") }
    val lists = listOf("likes") + db.shelves.keys.filter { it.startsWith("mine:") }
    fun back() { if (detail.isEmpty()) close() else detail = "" }
    androidx.activity.compose.BackHandler { back() }
    val count = selected.values.sumOf { it.size }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) MusicConfirm("推送 $count 首歌曲？", "喜欢将追加到云端，自建歌单将新建为私密歌单。不会删除云端歌曲。", { confirm = false }) {
        p.catalog.push(selected.filterValues { it.isNotEmpty() }.mapValues { it.value.toList() })
        close()
    }
    Page(db.shelves[detail]?.name ?: "推送目标歌单到云端", ::back, background = settingsBackground, tools = {
        TextButton(enabled = count > 0 && !p.catalog.busy && !p.catalog.fetchingCloud, onClick = { confirm = true }) { Text("推送 ($count)") }
    }) {
        if (detail.isEmpty()) items(lists) { key ->
            val eligible = db.ids(key).filter { it.startsWith("n:") }
            val n = selected[key].orEmpty().size
            SettingsGroup { Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(n > 0 && n == eligible.size, { selected[key] = if (it) eligible.toSet() else emptySet() }, enabled = eligible.isNotEmpty())
                Box(Modifier.weight(1f)) { Entry(0, db.shelves[key]?.name ?: "我喜欢", "已选 $n / ${eligible.size} · 点按选曲") { detail = key } }
            } }
        } else items(db.tracks(detail), key = { it.id }) { song ->
            val checked = selected[detail].orEmpty()
            SettingsGroup { Row(Modifier.fillMaxWidth().clickable(enabled = song.cloud) {
                selected[detail] = if (song.id in checked) checked - song.id else checked + song.id
            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(song.id in checked, null, enabled = song.cloud)
                Column(Modifier.padding(start = 12.dp)) {
                    Caption(song.title, color = colors.onSurface)
                    Caption(if (song.cloud) song.artist else "非网易云歌曲 · 不可推送")
                }
            } }
        }
    }
}
