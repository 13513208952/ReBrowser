package io.rebrowser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.blur
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*
import java.util.UUID

private val sections = listOf(Mark.Discover, Mark.Heart, Mark.List)
private const val search = "搜索"
private const val queue = "播放队列"
private const val picker = "添加到歌单"

internal fun musicView(activity: Music, service: PlayerService) = reView(activity) {
    val theme = service.catalog.theme
    val dark = theme != 0
    val scheme = reColors(dark).let { base ->
        base.copy(primary = if (dark) Color(0xffffa2b7) else Color(0xffcc3254),
            primaryContainer = if (dark) Color(0xff522638) else Color(0xfffce2e9),
            onPrimary = if (dark) Color.Black else Color.White,
            onSurfaceVariant = if (theme == 2) Color(0xffe0deef) else base.onSurfaceVariant)
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, LocalOrb provides (theme == 2)) {
            if (service.library.ready) {
                LaunchedEffect(activity, service) {
                    activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        snapshotFlow { service.onlineAllowed && service.catalog.network }.first { it }
                        service.catalog.refreshOnEntry()
                    }
                }
                LibraryScreen(activity, service)
            } else Box(Modifier.fillMaxSize().background(colors.surface), Alignment.Center) { Text("ReMusic", color = colors.primary) }
        }
    }
}

@Composable private fun Navigation(current: Mark, wide: Boolean, orb: Boolean, select: (Mark) -> Unit) {
    @Composable fun item(mark: Mark) {
        val tint = if (mark == current) colors.primary else colors.onSurfaceVariant
        if (wide) Row(Modifier.fillMaxWidth().background(if (current == mark) colors.primaryContainer else Color.Transparent, CircleShape)
            .clickable { select(mark) }.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Symbol(mark, tint = tint); Caption(mark.label, size = 16, color = tint, bold = current == mark)
        } else Column(Modifier.widthIn(min = 76.dp).clickable { select(mark) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Symbol(mark, tint = tint); Caption(mark.label, size = 12, color = tint, bold = mark == current)
        }
    }
    if (wide) Column(Modifier.width(194.dp).fillMaxHeight().background(if (orb) Color(0x55100d25) else colors.background).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caption("ReMusic", Modifier.padding(12.dp), 23, colors.primary, true)
        sections.forEach { item(it) }
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { sections.forEach { item(it) } }
}

@Composable private fun Albums(host: PlayerService, songs: List<Song>, wide: Boolean, open: (Song) -> Unit) {
    val count = if (wide) 5 else 3
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (song in songs.take(count)) Column(Modifier.weight(1f).clickable { open(song) }) {
            Box {
                Cover(host, song, Modifier.fillMaxWidth().aspectRatio(1f), title = true)
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp).background(Color(0x76000000), CircleShape), Alignment.Center) {
                    Glyph(I.i_play, tint = Color.White, size = 14)
                }
            }
            Caption(song.title, Modifier.padding(top = 7.dp), 15, colors.onSurface, true)
            Caption(if (song.session) "声音实验 0${sessions.indexOf(song) + 1}" else song.artist, size = 12)
        }
        repeat((count - songs.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun LibraryScreen(activity: Music, host: PlayerService) {
    val db = host.library
    val catalog = host.catalog
    var tab by remember { mutableStateOf(Mark.Discover) }
    var detail by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf("") }
    var choice by remember { mutableStateOf<Song?>(null) }
    var full by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var downloads by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(emptyList<String>()) }
    val batch = remember(tab, detail) { Batch() }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun closeMenu() { scope.launch { drawer.close() } }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    val audio = rememberLauncherForActivityResult(OpenMultipleDocuments()) { catalog.importAudio(it) }
    val lrc = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) choice?.let { catalog.importLyrics(it, uri) } }
    fun importAudio() = audio.launch(arrayOf("audio/*", "application/octet-stream", "application/x-ncm", "application/ncm"))
    fun change(mark: Mark) { tab = mark; detail = "" }
    fun more(song: Song) { choice = song; sheet = "歌曲选项" }
    fun add(ids: List<String>) { adding = ids; sheet = picker }
    fun added() { sheet = ""; batch.clear(); adding = emptyList() }
    if (creating) NewPlaylist({ creating = false }) { name ->
        db.put("mine:" + UUID.randomUUID(), name, if (sheet == picker) adding else emptyList())
        added()
    }
    if (deleting) MusicConfirm("删除歌单？", "不会删除原始音乐文件。", { deleting = false }) { db.delete(detail); detail = "" }
    if (removing) MusicConfirm("删除下载？", "只移除本机下载和随附文件。", { removing = false }) { catalog.remove(listOfNotNull(choice)) }
    fun back() { when {
        sheet.isNotEmpty() -> sheet = ""
        batch.active -> batch.clear()
        full -> full = false
        detail.isNotEmpty() -> detail = ""
        else -> activity.moveTaskToBack(true)
    } }
    BackHandler { back() }
    val orb = LocalOrb.current
    SideEffect {
        activity.dark = catalog.theme != 0
        activity.bars(full && !settings)
    }
    if (downloads && !full) {
        BackHandler { downloads = false }
        Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()) {
            Downloads(host, { downloads = false }) { song, order -> host.choose(song.id, order); full = true }
        }
        return
    }
    if (settings) {
        BackHandler { settings = false }
        Box(Modifier.fillMaxSize().background(colors.background)) {
            if (orb) OrbBackdrop()
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                MusicSettings(activity, host, ::importAudio) { settings = false }
            }
        }
        return
    }
    val mine = db.shelves.filterKeys { it.startsWith("mine:") }.toList().sortedBy { it.second.name }
    val lists = linkedMapOf("saved" to Shelf("已下载", catalog.downloaded.toList()),
        "history" to Shelf("最近播放", db.ids("history")), "local" to Shelf("本地音乐", db.ids("local")),
        "likes" to Shelf("我喜欢", db.ids("likes")))
    if (sessions.isNotEmpty()) lists["sessions"] = db.shelves["sessions"] ?: Shelf("ReMusic Sessions", sessions.map { it.id })
    lists.putAll(mine)
    lists.putAll(db.shelves.filterKeys { it.startsWith("cloud:") }.toList().sortedBy { it.second.name })
    val searching = detail == search
    val discover = detail.isEmpty() && tab == Mark.Discover
    val heading = if (searching) search else lists[detail]?.name ?: tab.label
    val tracks = when {
        searching -> if (query.isBlank()) emptyList() else (db.songs.values.filter { it.title.contains(query, true) || it.artist.contains(query, true) } +
            if (submitted == query) catalog.results else emptyList()).distinctBy { it.id }
        detail.isNotEmpty() -> lists[detail]?.ids.orEmpty().mapNotNull(db.songs::get)
        tab == Mark.Heart -> db.tracks("likes")
        discover -> db.tracks("daily").ifEmpty { db.tracks("local") }.ifEmpty { sessions }
        else -> emptyList()
    }
    val root = tab == Mark.List && detail.isEmpty()
    val compact = !root && !discover && !searching
    val keys = if (!batch.active) emptyList() else if (root) lists.keys.toList() else tracks.map { it.id }
    fun choose(song: Song) { host.choose(song.id, tracks.map { it.id }) }
    fun submit() { submitted = query; catalog.search(query) }
    if (full) NowPlaying(host, { full = false }, { db.song?.let(::more) }, { sheet = queue })
    else ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen,
        scrimColor = if (orb) Color(0x35100b21) else DrawerDefaults.scrimColor,
        drawerContent = {
            MusicDrawer(host, ::closeMenu, { creating = true }, { downloads = true }, { settings = true })
        }) {
        val blur = orb && (drawer.isOpen || drawer.isAnimationRunning || drawer.targetValue == DrawerValue.Open)
        val backdrop = if (blur) Modifier.blur(24.dp) else Modifier
        BoxWithConstraints(backdrop.fillMaxSize().background(colors.surface)) {
        val wide = maxWidth >= 720.dp
        if (orb) OrbBackdrop()
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.weight(1f)) {
                if (wide) Navigation(tab, true, orb, ::change)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (batch.active) BatchHeading(batch, keys) else {
                            if (detail.isEmpty()) IconButton({ scope.launch { drawer.open() } }) { Symbol(Mark.Menu) }
                            else Tool(I.i_arrow_left, "返回", action = ::back)
                            Caption(heading, Modifier.weight(1f).padding(start = 5.dp), if (compact) 19 else 22, colors.onSurface, true)
                            if (root) Tool(I.i_plus, "新建歌单") { creating = true }
                            if (detail == "local") Tool(I.i_folder_open, "导入音乐", action = ::importAudio)
                            if (detail.startsWith("mine:")) Tool(I.i_trash_2, "删除歌单") { deleting = true }
                            if (detail.startsWith("cloud:")) Tool(I.i_refresh_cw, "刷新歌单") { catalog.loadPlaylist(detail) }
                            if (root || compact) IconButton({ batch.active = true }) { Symbol(Mark.Batch) }
                            if (!searching) Tool(I.i_search, search) { detail = search }
                            if (discover) Tool(I.i_download, "下载管理") { downloads = true }
                            if (detail.isEmpty()) Tool(I.i_settings, "音乐设置") { settings = true }
                        }
                    }
                    if (catalog.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (compact && tracks.isNotEmpty() && !batch.active) PlayAll(tracks) { choose(tracks.first()) }
                    key(tab, detail) {
                        LazyColumn(Modifier.widthIn(max = 1060.dp).fillMaxSize(), contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 20.dp)) {
                            if (searching) item {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("歌曲、歌手") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() }),
                                    trailingIcon = { TextButton(::submit, enabled = query.isNotBlank() && host.onlineAllowed) { Text("搜网易云") } })
                                Caption(if (query != submitted || submitted.isBlank()) "输入即搜本地曲库，在线搜索需登录" else catalog.status.ifEmpty { "本地与在线结果" }, Modifier.padding(vertical = 12.dp))
                            }
                            if (discover && tracks.isEmpty()) item {
                                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Glyph(I.i_music_2, tint = colors.primary, size = 48)
                                    Caption("开始听音乐", size = 22, color = colors.onSurface, bold = true)
                                    Button(::importAudio) { Text("导入本地音乐") }
                                    if (host.onlineAllowed) TextButton({ activity.login(false) }) { Text("登录网易云音乐") }
                                }
                            }
                            if (discover && tracks.isNotEmpty()) item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Caption("为你推荐", Modifier.weight(1f), 18, colors.onSurface, true)
                                    TextButton({ catalog.recommend() }, enabled = !catalog.busy && host.onlineAllowed) { Text("刷新推荐") }
                                }
                                Albums(host, tracks, wide) { choose(it); full = true }
                                Row(Modifier.padding(top = 19.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Caption("今日漫游", Modifier.weight(1f), 18, colors.onSurface, true)
                                    Caption(when { tracks.first().session -> "本地合成试听"; tracks.first().cloud -> "网易云推荐"; else -> "本地音乐" })
                                }
                            }
                            if (tab == Mark.List && detail.isEmpty()) {
                                items(lists.keys.toList(), key = { it }) { key ->
                                    val shelf = lists.getValue(key)
                                    val cloud = key.startsWith("cloud:")
                                    val first = shelf.ids.firstOrNull()?.let(db.songs::get) ?: if (cloud) Song("n:list" + key.substringAfter(':'), shelf.name, "", 0, shelf.art) else null
                                    Row(Modifier.fillMaxWidth().clickable {
                                        if (batch.active) batch.toggle(key) else {
                                            detail = key
                                            if (cloud && !shelf.loaded) catalog.loadPlaylist(key)
                                        }
                                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (batch.active) Checkbox(key in batch.selected, { batch.toggle(key) }, Modifier.size(38.dp))
                                        if (first != null) Cover(host, first, Modifier.size(57.dp))
                                        else Box(Modifier.size(57.dp).background(colors.primaryContainer, PanelShape), Alignment.Center) { Symbol(Mark.List, tint = colors.primary) }
                                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                            Caption(shelf.name, size = 16, color = colors.onSurface, bold = true)
                                            Caption(if (!shelf.loaded) "网易云 · 点按载入" else (if (cloud) "网易云 · " else "") + "${shelf.ids.size} 首")
                                        }
                                        if (!batch.active) Glyph(I.i_chevron_right, tint = colors.onSurfaceVariant)
                                    }
                                }
                            } else {
                                if (searching && tracks.isNotEmpty()) item { PlayAll(tracks) { choose(tracks.first()) } }
                                items(tracks, key = { it.id }) { song ->
                                    SongLine(host, song, action = { if (batch.active) batch.toggle(song.id) else choose(song) },
                                        more = { more(song) }, checked = if (batch.active) song.id in batch.selected else null, compact = compact)
                                }
                                if (tracks.isEmpty() && !catalog.busy && !searching && !discover) item {
                                    Text(when { detail.isEmpty() -> "点按爱心，收藏喜欢的歌曲"; detail.startsWith("mine:") -> "从歌曲菜单添加到这张歌单"; else -> "暂无歌曲" }, Modifier.padding(vertical = 24.dp), color = colors.onSurfaceVariant)
                                    if (detail == "local") Button(::importAudio) { Text("导入音乐") }
                                }
                            }
                        }
                    }
                }
            }
            if (batch.active) BatchBar(host, batch, lists, if (tab == Mark.Heart) "likes" else detail, keys, ::add)
            else {
                val playerBar = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    .background(if (orb) Color(0xc5201b39) else colors.surfaceContainer, CircleShape)
                    .border(1.dp, if (orb) Color.White.copy(.16f) else colors.outlineVariant.copy(.4f), CircleShape)
                    .padding(start = 8.dp, end = 12.dp)
                db.song?.let { song -> Box(playerBar) { SongLine(host, song, true, { full = true }, { sheet = queue }) } }
                if (!wide) Navigation(tab, false, orb, ::change)
            }
        }
        }
    }
    // Register after the drawer content so a system back cannot fall through to the task.
    BackHandler(enabled = drawer.isOpen || drawer.isAnimationRunning || drawer.targetValue == DrawerValue.Open) {
        closeMenu()
    }
    if (sheet.isEmpty()) return
    ModalBottomSheet(onDismissRequest = { sheet = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface) {
        if (sheet == picker) Destinations(host, lists, adding, { creating = true }, ::added)
        else LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 22.dp)) {
            item { Caption(if (sheet == "歌曲选项") choice?.title.orEmpty() else sheet, Modifier.padding(12.dp), 21, colors.onSurface, true) }
            when (sheet) {
                queue -> items(db.queue, key = { it }) { id ->
                    val song = db.songs.getValue(id)
                    SongLine(host, song, action = { host.choose(id); sheet = "" }, more = { more(song) })
                }
                else -> item {
                    val selected = choice ?: return@item
                    Entry(I.i_music_2, if (selected.id in db.ids("likes")) "取消喜欢" else "喜欢", end = { Like(db, selected) }) { db.toggle("likes", selected.id) }
                    if (selected.id != db.current) Entry(I.i_music_2, "下一首播放") { host.queueNext(selected); sheet = "" }
                    if (selected.id in db.queue && selected.id != db.current) Entry(I.i_x, "从队列移除") { db.select(db.queue - selected.id, db.current); sheet = "" }
                    Entry(I.i_plus, picker) { add(listOf(selected.id)) }
                    Entry(I.i_file_text, "导入 LRC 歌词") { sheet = ""; lrc.launch(arrayOf("*/*")) }
                    when {
                        catalog.saving(selected) -> Entry(I.i_x, "取消保存") { catalog.cancel(selected) }
                        selected.id in catalog.downloaded -> Entry(I.i_trash_2, "删除下载副本") {
                            sheet = ""; removing = true
                        }
                        host.downloadAllowed -> {
                            if (selected.id !in catalog.cached) Entry(I.i_archive, "缓存音频", "空间不足时自动清理较早的缓存") { catalog.save(selected, false) }
                            if (selected.cloud) Entry(I.i_download, "下载到本机", "含封面、歌词和可用译文") {
                                sheet = ""
                                catalog.download(listOf(selected))
                            }
                        }
                    }
                    if (selected == db.song && full) Entry(I.i_settings, "音乐设置") { sheet = ""; settings = true }
                }
            }
        }
    }
}
