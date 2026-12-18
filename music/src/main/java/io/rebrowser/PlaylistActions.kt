package io.rebrowser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import kotlinx.coroutines.launch

internal fun accepts(key: String, id: String) = when {
    key == "saved" || key.startsWith("cloud:") -> id.startsWith("n:")
    key == "local" -> !id.startsWith("n:")
    key == "likes" || key.startsWith("mine:") -> true
    else -> false
}

internal fun additions(key: String, existing: List<String>, ids: List<String>): List<String> {
    val seen = existing.toHashSet()
    return ids.filter { accepts(key, it) && seen.add(it) }
}

internal class Batch {
    var active by mutableStateOf(false)
    var busy by mutableStateOf(false)
    val selected = mutableStateMapOf<String, Boolean>()
    fun toggle(key: String) { if (selected.remove(key) == null) selected[key] = true }
    fun clear() { active = false; selected.clear() }
}

@Composable internal fun RowScope.BatchHeading(batch: Batch, keys: List<String>) {
    val all = keys.isNotEmpty() && keys.all(batch.selected::containsKey)
    Tool(I.i_x, "退出批量选择") { batch.clear() }
    Caption("已选 ${batch.selected.size}", Modifier.weight(1f), 19, colors.onSurface, true)
    TextButton({
        batch.selected.clear()
        if (!all) keys.forEach { batch.selected[it] = true }
    }) { Text(if (all) "全不选" else "全选") }
}

@Composable internal fun BatchBar(host: PlayerService, batch: Batch, lists: Map<String, Shelf>,
                                 source: String, keys: List<String>, add: (List<String>) -> Unit) {
    val scope = rememberCoroutineScope()
    val db = host.library
    val catalog = host.catalog
    val picked = keys.filter(batch.selected::containsKey)
    val root = source.isEmpty()
    val removable = if (root) picked.filter { it.startsWith("mine:") || it.startsWith("cloud:") } else picked
    var confirm by remember { mutableStateOf(false) }
    fun resolve(then: (List<String>) -> Unit) {
        scope.launch {
            batch.busy = true
            try {
                val ids = if (!root) picked else picked.flatMap { key ->
                    if (key.startsWith("cloud:")) catalog.playlistIds(key) else lists.getValue(key).ids
                }.distinct()
                if (ids.isEmpty()) host.notice("所选歌单没有歌曲") else then(ids)
            } catch (e: SourceError) { host.notice(e.message!!) }
            finally { batch.busy = false }
        }
    }
    if (confirm) MusicConfirm(if (root) "移除 ${removable.size} 张歌单？" else "移除 ${removable.size} 首歌曲？",
        when {
            root -> "仅移除自建歌单和本机云端副本。保留固定歌单、原文件及云端数据。"
            source == "saved" -> "删除所选歌曲的本机下载和随附文件。"
            else -> "只从当前列表中移除，不删除原文件，不修改云端。"
        }, { confirm = false }) {
        when {
            root -> removable.forEach(db::delete)
            source == "saved" -> catalog.remove(removable.mapNotNull(db.songs::get))
            else -> lists[source]?.let { db.put(source, it.name, it.ids - removable.toSet(), it.art) }
        }
        batch.clear()
    }
    if (batch.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().background(colors.surface).padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        val enabled = picked.isNotEmpty() && !batch.busy
        TextButton({ confirm = true }, enabled = enabled && removable.isNotEmpty()) { Glyph(I.i_trash_2, size = 18); Text(" 删除") }
        TextButton({ resolve(add) }, enabled = enabled) { Glyph(I.i_plus, size = 18); Text(" 添加到歌单") }
        TextButton({ resolve { ids -> catalog.download(ids.mapNotNull(db.songs::get)); batch.clear() } },
            enabled = enabled && host.downloadAllowed && source != "saved" && (root || picked.any { accepts("saved", it) })) {
            Glyph(I.i_download, size = 18); Text(" 下载")
        }
    }
}

@Composable internal fun Destinations(host: PlayerService, lists: Map<String, Shelf>, ids: List<String>, create: () -> Unit, done: () -> Unit) {
    val catalog = host.catalog
    val db = host.library
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val targets = lists.keys.filter { key -> ids.any { accepts(key, it) } && (key != "saved" || host.downloadAllowed) }
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 22.dp)) {
        item {
            Caption("添加到歌单", Modifier.padding(12.dp), 21, colors.onSurface, true)
            Entry(I.i_plus, "新建歌单") { if (!busy) create() }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        items(targets, key = { it }) { key ->
            val shelf = lists.getValue(key)
            val cloud = key.startsWith("cloud:")
            val count = ids.count { accepts(key, it) }
            val hint = when {
                key == "saved" -> "下载尚未保存的网易云歌曲"
                cloud -> "仅修改本机副本 · 不推送"
                else -> "跳过已有歌曲"
            }
            Entry(if (key == "saved") I.i_download else I.i_music_2, shelf.name, "$count 首可选 · $hint") {
                if (!busy) scope.launch {
                    busy = true
                    try {
                        val current = if (cloud) catalog.playlistIds(key) else shelf.ids
                        val extra = additions(key, current, ids)
                        when {
                            extra.isEmpty() -> host.notice("歌曲已在此歌单中")
                            key == "saved" -> catalog.download(extra.mapNotNull(db.songs::get))
                            else -> {
                                db.put(key, shelf.name, current + extra, shelf.art)
                                host.notice("已添加 ${extra.size} 首")
                            }
                        }
                        done()
                    } catch (e: SourceError) { host.notice(e.message!!) }
                    finally { busy = false }
                }
            }
        }
    }
}

@Composable internal fun PlayAll(tracks: List<Song>, play: () -> Unit) {
    val duration = remember(tracks) { tracks.sumOf { it.duration } / 60000 }
    val time = if (duration < 60) "$duration 分钟" else "${duration / 60} 小时 ${duration % 60} 分钟"
    Row(Modifier.fillMaxWidth().clickable(onClick = play).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).background(colors.primary, CircleShape), Alignment.Center) { Glyph(I.i_play, tint = colors.onPrimary, size = 20) }
        Column {
            Caption("播放全部", size = 16, color = colors.onSurface, bold = true)
            Caption("${tracks.size} 首 · $time")
        }
    }
}
