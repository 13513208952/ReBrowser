package io.rebrowser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

private enum class Search(val id: String, val title: String, val icon: Int, val logo: Int, val white: Int, val width: Int) {
    Bing("bing", "Bing", I.rb_brand_bing_icon, I.rb_brand_bing_logo, I.bing_white, 164),
    Google("google", "Google", I.rb_brand_google_icon, I.rb_brand_google_logo, I.google_white, 220),
    Duck("duckduckgo", "DuckDuckGo", I.rb_brand_duckduckgo_icon, I.rb_brand_duckduckgo_logo, I.duckduckgo_white, 236),
    Baidu("baidu", "百度", I.rb_brand_baidu_icon, I.rb_brand_baidu_logo, I.rb_brand_baidu_logo, 178)
}
private val BrowserUi.engine get() = Search.entries.first { it.id == a.searchEngine() }
private val choices = listOf("" to "跟随设备", "orb" to "双晕", "classic" to "经典", "arc" to "流弧", "ice" to "霜晶", "petal" to "薄暮", "plain" to "纯色")

@Composable internal fun BrowserUi.Start(revision: Int) {
    val brand = engine
    val name = photo
    val onPhoto = name != "plain"
    val foreground = if (onPhoto) Color.White else colors.onSurface
    val recent = remember(revision) {
        if (!prefs.getBoolean("recent", true) || book.current.temporary) emptyList()
        else book.history.asSequence().distinctBy(::host).take(4).toList()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 500.dp
        val wide = maxWidth >= 700.dp && !short
        val top = maxOf(52.dp, maxHeight * when { short -> .17f; wide -> .27f; else -> .24f })
        val space = maxHeight - top
        Column(Modifier.align(Alignment.TopCenter).padding(top = top).padding(horizontal = 19.dp)
            .widthIn(max = if (short) 450.dp else 580.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(if (onPhoto || isSystemInDarkTheme()) brand.white else brand.logo), "切换搜索引擎",
                Modifier.width((brand.width * if (wide) 1.17f else 1f).dp).height(when { short -> 44.dp; wide -> 80.dp; else -> 67.dp })
                    .clickable(interactionSource = null, indication = null) { open(Route.Engines) })
            Spacer(Modifier.height(when { short -> 13.dp; wide -> 34.dp; else -> 29.dp }))
            Row(Modifier.fillMaxWidth().height(if (short) 50.dp else 61.dp).shadow(9.dp, CircleShape).background(colors.surface)
                .clickable { open(Route.Address) }.padding(start = 19.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(brand.icon), null, Modifier.size(26.dp))
                Text("搜索或输入网址", Modifier.padding(start = 13.dp).weight(1f), color = colors.onSurfaceVariant, fontSize = 16.sp, maxLines = 1)
                Box(Modifier.size(if (short) 38.dp else 46.dp).background(colors.primaryContainer, CircleShape), Alignment.Center) {
                    Glyph(I.i_search, tint = colors.primary)
                }
            }
            if (recent.isNotEmpty() && space >= (if (short) 252.dp else 345.dp)) {
                Row(Modifier.padding(top = if (short) 12.dp else 25.dp).widthIn(max = 390.dp).fillMaxWidth(), Arrangement.SpaceEvenly) {
                    recent.forEach { url ->
                        val site = host(url)
                        Column(Modifier.width(78.dp).clickable { a.navigate(url) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(44.dp).background(colors.surface.copy(alpha = .94f), CircleShape), Alignment.Center) {
                                Text(site.take(1).uppercase(), color = colors.primary, fontSize = 19.sp)
                            }
                            Text(site, Modifier.padding(top = 6.dp), style = TextStyle(color = foreground, fontSize = 12.sp,
                                shadow = if (onPhoto) Shadow(Color(0xcc171331), blurRadius = 7f) else null), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (space >= 185.dp) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = if (short) 10.dp else 22.dp)) {
            val glass = if (onPhoto) Color(0x52221b39) else colors.surface
            Row(Modifier.align(if (short) Alignment.CenterStart else Alignment.Center).height(46.dp).clip(CircleShape)
                .background(glass).border(1.dp, foreground.copy(alpha = .24f), CircleShape).clickable { open(Route.Apps) }
                .padding(horizontal = 19.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(I.i_layout_grid, tint = foreground, size = 19)
                Text("应用中心", Modifier.padding(start = 9.dp), color = foreground, fontSize = 14.sp)
            }
            Box(Modifier.align(Alignment.CenterEnd).size(46.dp).clip(CircleShape).background(glass).clickable { open(Route.Photos) }, Alignment.Center) {
                Glyph(I.i_palette, "首页取景", foreground)
            }
        }
    }
}

@Composable internal fun BrowserUi.Engines() {
    Page("搜索引擎", { back() }) {
        items(Search.entries) { option -> Group {
            Entry(0, option.title, active = engine == option, end = { Image(painterResource(option.icon), null, Modifier.size(26.dp)) }) {
                prefs.edit().putString("search", option.id).apply(); back(); refresh()
            }
        } }
    }
}

@Composable internal fun BrowserUi.Photos() {
    val selected = remember(changes) { prefs.getString("photo", "") }
    val name = photo
    val zoomKey = "zoom:$name"
    val applied = remember(changes, zoomKey) { prefs.getInt(zoomKey, 100) }
    var zoom by remember(name, applied) { mutableFloatStateOf(applied.toFloat()) }
    Page("首页与新标签页", { back() }) {
        item { Group {
            Wallpaper(name, applied, Modifier.fillMaxWidth().aspectRatio(if (a.landscape()) 2.4f else 1.35f))
            if (name != "plain") Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("取景缩放  ${zoom.toInt()}%", Modifier.weight(1f))
                    TextButton(onClick = { zoom = 100f; prefs.edit().remove(zoomKey).apply(); refresh() }) { Text("还原") }
                }
                Slider(zoom, { zoom = it }, valueRange = 100f..200f, onValueChangeFinished = { prefs.edit().putInt(zoomKey, zoom.toInt()).apply(); refresh() })
            }
        } }
        item { Group { choices.forEach { (key, title) ->
            Entry(if (key.isEmpty()) I.i_monitor else I.i_palette, title, if (key.isEmpty()) "横屏平板使用经典，其他窗口使用双晕" else "", key == selected) {
                prefs.edit().putString("photo", key).apply(); refresh()
            }
        } } }
    }
}
