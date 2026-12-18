package io.rebrowser

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

@Composable private fun TransferRow(host: PlayerService, task: Transfer) {
    val song = task.song
    val progress = if (task.total > 0) (task.bytes.toFloat() / task.total).coerceIn(0f, 1f) else null
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(host, song, Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Caption(song.title, size = 16, color = colors.onSurface, bold = true)
            if (task.failed) Text(task.stage, color = colors.error, style = MaterialTheme.typography.bodySmall)
            else {
                Row {
                    Caption(task.stage, Modifier.weight(1f), color = colors.primary)
                    if (progress != null) Caption("${(progress * 100).toInt()}%")
                    else if (task.bytes > 0) Caption(Formatter.formatShortFileSize(host, task.bytes))
                }
                if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                else if (task.stage != "等待下载") LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (task.failed && host.downloadAllowed) Tool(I.i_refresh_cw, "重试") { host.catalog.download(listOf(song)) }
        Tool(I.i_x, if (task.failed) "移除任务" else "取消下载") { host.catalog.cancel(song) }
    }
}

@Composable internal fun Downloads(host: PlayerService, back: () -> Unit, play: (Song, List<String>) -> Unit) {
    val c = host.catalog
    val tasks = c.transfers.values.filter { it.pin }.sortedBy { it.failed }
    val saved = c.downloaded.mapNotNull(host.library.songs::get)
    var removal by remember { mutableStateOf<Song?>(null) }
    Page("下载管理", back) {
        item {
            Row(Modifier.fillMaxWidth().background(colors.primaryContainer, PanelShape).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).background(colors.surface, CircleShape), Alignment.Center) { Glyph(I.i_download, tint = colors.primary) }
                Column {
                    Caption("已下载 ${saved.size} 首", size = 21, color = colors.onPrimaryContainer, bold = true)
                    Caption("${tasks.count { !it.failed }} 首进行中  ·  ${tasks.count { it.failed }} 首未完成", color = colors.onPrimaryContainer)
                }
            }
        }
        if (tasks.isNotEmpty()) {
            item { Heading("下载任务") }
            items(tasks, key = { "job/" + it.song.id }) { task -> Group { TransferRow(host, task) } }
        }
        item { Heading("离线歌曲") }
        if (saved.isEmpty()) item { Group { Entry(I.i_music_2, "暂无离线歌曲", "在歌曲菜单中选择「下载到本机」，或批量勾选下载。") } }
        items(saved, key = { it.id }) { song ->
            Group {
                Row(Modifier.fillMaxWidth().clickable { play(song, saved.map { it.id }) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(host, song, Modifier.size(48.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Caption(song.title, size = 16, color = colors.onSurface, bold = true)
                        Caption(song.artist)
                    }
                    Tool(I.i_trash_2, "删除下载") { removal = song }
                }
            }
        }
    }
    removal?.let { s -> MusicConfirm("删除下载？", "将移除《${s.title}》的离线副本，保留歌单中的歌曲。", { removal = null }) { c.remove(listOf(s)) } }
}
