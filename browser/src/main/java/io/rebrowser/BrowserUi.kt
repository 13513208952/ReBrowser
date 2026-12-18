package io.rebrowser

import android.app.DownloadManager
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import java.net.URI

internal enum class Route { Menu, Address, Tabs, Spaces, History, Stars, Apps, Settings, Photos, Engines }
internal fun host(url: String) = if (url.isEmpty()) "新标签页" else URI.create(url).host.removePrefix("www.")
internal class BrowserUi(val a: Browser) {
    private val stack = mutableStateListOf<Route>()
    private var url by mutableStateOf("")
    private var loading by mutableIntStateOf(100)
    private var verifiedHost by mutableStateOf("")
    var changes by mutableIntStateOf(0)
        private set
    val book get() = a.book
    val prefs get() = a.prefs
    val photo get() = BrowserRules.wallpaper(a.tablet(), a.landscape(), prefs.getString("photo", ""))
    val view = reView(a) { Chrome() }
    fun progress(percent: Int) { loading = percent }
    fun security(value: String) { verifiedHost = value }
    fun location(value: String) { url = value }
    fun render(percent: Int) {
        location(a.tab().url)
        progress(percent)
        refresh()
    }
    fun refresh() { changes++ }
    fun dismiss() = stack.clear()
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }
    fun open(route: Route) {
        if (stack.lastOrNull() == Route.Menu) back()
        stack.add(route)
    }
    fun commit() { book.save(); dismiss(); a.draw() }
    private fun action(op: String) { dismiss(); a.action(op); refresh() }

    @Composable private fun Chrome() {
        val route = stack.lastOrNull()
        val home = url.isEmpty()
        val revision = changes
        val onPhoto = home && photo != "plain"
        val overlay = route != null && route != Route.Menu
        LocalConfiguration.current
        SideEffect { a.bars(onPhoto && !overlay) }
        if (home && !overlay) Wallpaper(photo, prefs.getInt("zoom:$photo", 100), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (home && !overlay) Start(revision)
            if (!overlay) {
                Toolbar(onPhoto)
                if (!home && loading < 100) LinearProgressIndicator(progress = { loading / 100f }, modifier = Modifier.padding(top = 50.dp).fillMaxWidth().height(2.dp))
            }
            if (route == Route.Menu) Menu()
            else if (route != null) key(route) {
                // Keep the live GeckoView attached below the panel without passing taps through it.
                Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {})
                when (route) {
                    Route.Address -> Address()
                    Route.Tabs, Route.Spaces -> Workspaces(route == Route.Spaces)
                    Route.History, Route.Stars -> Library(route == Route.Stars, revision)
                    Route.Apps -> Applications()
                    Route.Photos -> Photos()
                    Route.Engines -> Engines()
                    Route.Settings -> Settings()
                    Route.Menu -> Unit
                }
            }
        }
    }

    @Composable private fun Toolbar(onPhoto: Boolean) {
        val count = remember(changes) { book.current.tabs.size }
        val wide = LocalConfiguration.current.screenWidthDp >= 620
        val color = if (onPhoto) Color.White else colors.onSurface
        Row(Modifier.fillMaxWidth().height(52.dp).background(if (url.isEmpty()) Color.Transparent else colors.surface)
            .padding(horizontal = if (wide) 14.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(I.i_house, "首页", color) { a.homepage() }
            if (url.isNotEmpty() && wide) {
                Tool(I.i_arrow_left, "后退") { action("back") }
                Tool(I.i_arrow_right, "前进") { action("forward") }
                Tool(I.i_refresh_cw, "刷新") { action("refresh") }
            }
            if (url.isEmpty()) Spacer(Modifier.weight(1f)) else {
                Row(Modifier.weight(1f).height(40.dp).clip(CircleShape).background(colors.surfaceContainer)
                    .clickable { open(Route.Address) }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val verified = BrowserRules.verified(url, verifiedHost)
                    Glyph(if (verified) I.i_lock else I.i_globe, if (verified) "安全连接" else "网站", size = 16)
                    Text(host(url), Modifier.padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                }
            }
            Tool(I.i_plus, "新建子标签页", color) { a.newTab() }
            Box(Modifier.size(44.dp,48.dp).clip(CircleShape).clickable { open(Route.Tabs) }.semantics { contentDescription = "标签与环境" }, Alignment.Center) {
                Box(Modifier.size(23.dp).border(1.8.dp, color, RoundedCornerShape(6.dp)), Alignment.Center) {
                    Text(if (count > 99) "99+" else count.toString(), color = color, fontSize = if (count > 99) 10.sp else 13.sp, lineHeight = 16.sp)
                }
            }
            Tool(I.i_ellipsis_vertical, "更多", color) { open(Route.Menu) }
        }
    }

    @Composable private fun Menu() {
        val conf = LocalConfiguration.current
        val columns = if (conf.screenHeightDp < 530 && conf.screenWidthDp >= 460) 2 else 1
        val rows = listOf(
            Triple(I.i_square_plus, "新建子标签页", null), Triple(I.i_layers, "标签与环境", Route.Spaces),
            Triple(I.i_history, "历史记录", Route.History), Triple(I.i_bookmark, "收藏夹", Route.Stars),
            Triple(I.i_download, "下载内容", null), Triple(I.i_monitor, "桌面版网站", null),
            Triple(I.i_layout_grid, "应用中心", Route.Apps), Triple(I.i_settings, "设置", Route.Settings)
        )
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { back() }.padding(8.dp), Alignment.TopEnd) {
            androidx.compose.material3.Surface(Modifier.width(if (columns == 2) 432.dp else 248.dp), shape = RoundedCornerShape(18.dp), shadowElevation = 12.dp) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                    Row(Modifier.fillMaxWidth().height(50.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                        Tool(I.i_arrow_left, "后退") { action("back") }
                        Tool(I.i_arrow_right, "前进") { action("forward") }
                        Tool(I.i_refresh_cw, "刷新") { action("refresh") }
                        Tool(I.i_star, "收藏", if (url in book.stars) colors.primary else colors.onSurface) { action("star") }
                        Tool(I.i_share_2, "分享") { action("share") }
                    }
                    HorizontalDivider()
                    rows.chunked(columns).forEach { row ->
                        Row { row.forEach { (icon, label, route) ->
                            Row(Modifier.weight(1f).height(48.dp).clickable {
                                if (route != null) open(route) else {
                                    dismiss()
                                    when (icon) {
                                        I.i_square_plus -> a.newTab()
                                        I.i_monitor -> action("desktop")
                                        I.i_download -> try { a.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                                            catch (_: android.content.ActivityNotFoundException) { a.note("未找到系统下载管理器") }
                                    }
                                }
                            }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Glyph(icon, size = 20)
                                Text(label, Modifier.padding(start = 16.dp).weight(1f), fontSize = 15.sp)
                                if (icon == I.i_monitor && a.tab().desktop) Glyph(I.i_check, tint = colors.primary, size = 18)
                            }
                        } }
                    }
                }
            }
        }
    }

    @Composable private fun Address() {
        var input by remember { mutableStateOf(TextFieldValue(url, TextRange(0, url.length))) }
        val focus = remember { FocusRequester() }
        fun submit(text: String) { if (text.isNotBlank()) { dismiss(); a.search(text) } }
        Column(Modifier.fillMaxSize().background(colors.surface).padding(8.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(colors.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
                Tool(I.i_arrow_left, "返回") { back() }
                BasicTextField(input, { input = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurface), cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit(input.text) }), decorationBox = {
                        if (input.text.isEmpty()) Text("搜索或输入网址", color = colors.onSurfaceVariant)
                        it()
                    })
                if (input.text.isNotEmpty()) Tool(I.i_x, "清空") { input = TextFieldValue() }
                Tool(I.i_arrow_right, "前往", colors.primary) { submit(input.text) }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
            val matches = remember(input.text) {
                val pool = if (book.current.temporary) book.stars.asSequence() else book.stars.asSequence() + book.history.asSequence()
                pool.filter { it.contains(input.text, ignoreCase = true) }.distinct().take(12).toList()
            }
            LazyColumn {
                items(matches) { link -> Entry(if (link in book.stars) I.i_star else I.i_history, host(link), link) { submit(link) } }
            }
        }
    }
}
