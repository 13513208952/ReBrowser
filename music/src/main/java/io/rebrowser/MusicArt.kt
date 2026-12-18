package io.rebrowser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

internal enum class Mark(val path: String, val label: String) {
    Heart("M20.8,5.5 C18.5,3.2 14.4,3.5 12,6.4 C9.6,3.5 5.5,3.2 3.2,5.5 C0.5,8.3 2.3,12.6 4.8,15 L12,21 L19.2,15 C21.7,12.6 23.5,8.3 20.8,5.5 Z", "喜欢"),
    Discover("M22,12 A10,10 0 1,1 2,12 A10,10 0 1,1 22,12 M16.5,7.5 L13.5,13.5 L7.5,16.5 L10.5,10.5 Z", "发现"),
    List("M3,5 H15 M3,10 H12 M3,15 H9 M18,17 V8 L22,7 M18,17 A3,3 0 1,1 12,17 A3,3 0 1,1 18,17", "歌单列表"),
    Previous("M5,5 V19 M19,5 L9,12 L19,19 Z", "上一首"),
    Next("M19,5 V19 M5,5 L15,12 L5,19 Z", "下一首"),
    Repeat("M4,10 V8 Q4,5 7,5 H20 M17,2 L20,5 L17,8 M20,14 V16 Q20,19 17,19 H4 M7,22 L4,19 L7,16", "列表循环"),
    Single("M4,10 V8 Q4,5 7,5 H20 M17,2 L20,5 L17,8 M20,14 V16 Q20,19 17,19 H4 M7,22 L4,19 L7,16 M10.5,11 L12,9.5 V15", "单曲循环"),
    Collapse("M5,9 L12,16 L19,9", "收起播放器"),
    Batch("M3,5 H20 M3,11 H13 M3,17 H10 M14,16 L17,19 L22,12", "批量勾选"),
    Menu("M3,6 H21 M3,12 H21 M3,18 H21", "音乐菜单")
}

@Composable internal fun Symbol(mark: Mark, label: String = mark.label, filled: Boolean = false,
                                size: Int = 23, tint: Color = LocalContentColor.current) {
    val vector = remember(mark, filled) {
        ImageVector.Builder(mark.name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(addPathNodes(mark.path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                fill = if (filled) SolidColor(Color.Black) else null)
        }.build()
    }
    Icon(vector, label, Modifier.size(size.dp), tint = tint)
}

@Composable internal fun Like(library: MusicLibrary, song: Song) {
    val liked = song.id in library.ids("likes")
    IconButton({ library.toggle("likes", song.id) }, Modifier.size(42.dp)) {
        Symbol(Mark.Heart, if (liked) "取消喜欢" else "喜欢", liked, 21, if (liked) Color(0xffed4268) else LocalContentColor.current)
    }
}

@Composable internal fun Caption(value: String, modifier: Modifier = Modifier, size: Int = 13,
                                 color: Color = colors.onSurfaceVariant, bold: Boolean = false) {
    Text(value, modifier, fontSize = size.sp, lineHeight = (size + 5).sp, color = color,
        maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
}

@Composable internal fun Cover(host: PlayerService, song: Song, modifier: Modifier, title: Boolean = false,
                               big: Boolean = false, round: Boolean = false) {
    val shape = if (round) CircleShape else RoundedCornerShape((if (big) 22 else if (title) 15 else 10).dp)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xff562a57), Color(0xffce5864), Color(0xffdfa75b)))), Alignment.Center) {
        if (song.session) {
            if (song.art == "dust") {
                Canvas(Modifier.fillMaxSize()) {
                    val random = kotlin.random.Random(196)
                    repeat(115) {
                        drawCircle(Color.White.copy(.25f + .65f * random.nextFloat()),
                            size.minDimension * (.001f + random.nextFloat() * .004f),
                            androidx.compose.ui.geometry.Offset(random.nextFloat() * size.width, random.nextFloat() * size.height))
                    }
                }
            } else key(song.art) {
                val image by produceState<android.graphics.Bitmap?>(null) { value = host.files.sessionArt(song.art) }
                image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            if (title) {
                Spacer(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8c171022)))))
                Caption(song.artist, Modifier.align(Alignment.BottomStart).padding(if (big) 22.dp else 9.dp),
                    if (big) 36 else 13, Color.White, true)
            }
        } else key(song.id, song.art) {
            val network = host.catalog.network && host.onlineAllowed
            val image by produceState<android.graphics.Bitmap?>(null, network) { value = host.files.cover(song, network) }
            val bitmap = image
            if (bitmap == null) Glyph(I.i_music_2, tint = Color.White, size = if (big) 64 else 22)
            else Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable internal fun SongLine(host: PlayerService, song: Song, mini: Boolean = false, action: () -> Unit, more: () -> Unit,
                                 checked: Boolean? = null, compact: Boolean = false) {
    val catalog = host.catalog
    val downloaded = song.id in catalog.downloaded
    val unavailable = song.cloud && !downloaded && song.id !in catalog.cached && !(catalog.network && host.onlineAllowed)
    Row(Modifier.fillMaxWidth().height(if (mini) 64.dp else if (compact) 60.dp else 65.dp), verticalAlignment = Alignment.CenterVertically) {
        if (checked != null) Checkbox(checked, { action() }, Modifier.size(38.dp))
        Row(Modifier.weight(1f).fillMaxHeight().clickable(onClick = action), verticalAlignment = Alignment.CenterVertically) {
            Cover(host, song, if (mini) Modifier.size(48.dp).background(Color(0xff292731), CircleShape).padding(4.dp)
                else Modifier.size(if (compact) 43.dp else 47.dp), round = mini)
            Column(Modifier.padding(start = 12.dp, end = 3.dp)) {
                Caption(song.title, size = 16, color = when {
                    unavailable -> colors.onSurface.copy(.38f)
                    !mini && host.library.current == song.id -> colors.primary
                    else -> colors.onSurface
                }, bold = mini)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloaded) Glyph(I.i_check, "已下载", colors.primary, 15)
                    val album = if (compact && song.album.isNotBlank()) " · ${song.album}" else ""
                    Caption((if (song.session) "ReMusic · " else "") + song.artist + album, color = colors.onSurfaceVariant.copy(if (unavailable) .45f else 1f))
                }
            }
        }
        if (mini) {
            if (host.requested && !host.playing) IconButton(host::pause) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
            else if (host.requested) Tool(I.i_pause, "暂停", action = host::pause) else Tool(I.i_play, "播放", action = host::play)
            IconButton(more) { Symbol(Mark.List, "播放队列") }
        } else if (checked == null) {
            if (!compact) Like(host.library, song)
            Tool(I.i_ellipsis_vertical, "${song.title} · 更多", action = more)
        }
    }
}
