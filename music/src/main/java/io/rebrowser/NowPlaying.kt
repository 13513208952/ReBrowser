package io.rebrowser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

private fun clock(ms: Long) = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"

@Composable private fun Words(host: PlayerService, modifier: Modifier) {
    val verses = host.verses
    val song = host.library.song ?: return
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (verses.isEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Caption(if (song.session) "ReMusic Sessions" else song.artist, size = 16, color = Color.White.copy(.7f))
                Caption(song.title, size = 22, color = Color.White, bold = true)
                Caption(if (song.session) "纯音乐，请欣赏" else "暂无歌词 · 可在菜单导入 LRC", color = Color.White.copy(.7f))
            }
        } else {
            val index by remember(verses) { derivedStateOf { verses.at(host.position) } }
            val list = rememberLazyListState()
            LaunchedEffect(index) { list.animateScrollToItem(index.coerceAtLeast(0)) }
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = (maxHeight / 2 - 24.dp).coerceAtLeast(0.dp))) {
                itemsIndexed(verses) { i, verse ->
                    Text(verse.text, Modifier.fillMaxWidth().clickable { host.seek(verse.start) }.padding(10.dp),
                        textAlign = TextAlign.Center, color = if (index == i) Color.White else Color.White.copy(.59f),
                        fontWeight = if (index == i) FontWeight.Bold else FontWeight.Normal, fontSize = if (index == i) 21.sp else 16.sp)
                }
            }
        }
    }
}

@Composable private fun Timeline(host: PlayerService) {
    var drag by remember(host.library.current) { mutableStateOf<Float?>(null) }
    val value = drag ?: host.position.toFloat()
    val end = host.duration.coerceAtLeast(1).toFloat()
    Column {
        Slider(value.coerceIn(0f, end), { drag = it }, valueRange = 0f..end, enabled = host.duration > 0,
            onValueChangeFinished = { drag?.let { host.seek(it.toLong()) }; drag = null },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(.22f)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption(clock(value.toLong()), color = Color.White)
            Caption(clock(host.duration), color = Color.White)
        }
    }
}

@Composable internal fun NowPlaying(host: PlayerService, close: () -> Unit, menu: () -> Unit, queue: () -> Unit) {
    val song = host.library.song ?: return
    var words by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xff20192d))) {
            val wide = maxWidth >= 600.dp && maxWidth > maxHeight
            val compact = maxHeight < 480.dp
            Cover(host, song, Modifier.fillMaxSize().blur(42.dp))
            BackHandler(enabled = words && !wide) { words = false }
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x5e130c23), Color(0xda130f24)))).safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Symbol(Mark.Collapse) }
                    Text(if (compact) song.title else "正在播放", Modifier.weight(1f), textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Tool(I.i_ellipsis_vertical, "播放设置", action = menu)
                }
                Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (wide) 32.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (wide || !words) Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly) {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val size = minOf(maxWidth, maxHeight * .92f, 380.dp)
                            Cover(host, song, Modifier.size(size).clickable(enabled = !wide, onClickLabel = "切换歌词") { words = true }, title = true, big = true)
                        }
                        if (!compact) Row(Modifier.widthIn(max = 380.dp).fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Caption(song.title, size = 24, color = Color.White, bold = true)
                                Caption(song.artist, size = 15, color = Color.White.copy(.78f))
                            }
                            Like(host.library, song)
                        }
                    }
                    if (wide || words) Words(host, Modifier.weight(1f).fillMaxHeight().clickable(enabled = !wide, onClickLabel = "显示封面") { words = false })
                }
                Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = if (compact) 2.dp else 26.dp)) {
                    Timeline(host)
                    Row(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 15.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ host.library.toggleRepeat(host.position); host.notice(if (host.library.repeatOne) "单曲循环" else "列表循环") }) {
                            Symbol(if (host.library.repeatOne) Mark.Single else Mark.Repeat)
                        }
                        IconButton({ host.skip(-1) }) { Symbol(Mark.Previous, filled = true, size = 26) }
                        Box(Modifier.size(if (compact) 50.dp else 68.dp).background(Color.White, CircleShape)
                            .clickable { if (host.requested) host.pause() else host.play() }, Alignment.Center) {
                            if (host.requested && !host.playing) CircularProgressIndicator(Modifier.size(25.dp))
                            else Glyph(if (host.playing) I.i_pause else I.i_play, if (host.playing) "暂停" else "播放", Color(0xff242036), 30)
                        }
                        IconButton({ host.skip(1) }) { Symbol(Mark.Next, filled = true, size = 26) }
                        IconButton(queue) { Symbol(Mark.List, "播放队列") }
                    }
                }
            }
        }
    }
}
