package io.rebrowser

import android.content.pm.PackageManager.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

private fun BrowserUi.createSpace() {
    a.select("新建独立环境", arrayOf("持久 · 保留子页和登录状态", "临时 · 进程结束后丢弃")) { kind ->
        a.input("环境名称", (if (kind == 1) "临时" else "环境") + book.spaces.size) { name ->
            if (name.isNotEmpty()) { book.create(name, kind == 1); commit() }
        }
    }
}

private fun BrowserUi.manage(space: Workspace.Space) {
    val choices = buildList {
        add("重命名")
        if (space.id != "primary") {
            if (!space.temporary) add(if (space.parked) "恢复" else "搁置")
            add("删除环境")
        }
    }
    a.select(space.name, choices.toTypedArray()) { index ->
        when (choices[index]) {
            "重命名" -> a.input("环境名称", space.name) { name ->
                if (name.isNotEmpty()) { space.name = name; book.save(); a.draw() }
            }
            "删除环境" -> a.confirm("删除「${space.name}」？", "将关闭全部子页并清理该环境的网站数据，无法撤销。") {
                a.unload(space); book.discard(a, space); commit()
            }
            else -> {
                space.parked = !space.parked
                if (space.parked) {
                    a.unload(space)
                    if (book.current == space) book.current = book.spaces.first()
                }
                book.save(); a.draw()
            }
        }
    }
}

private data class SpaceRow(val space: Workspace.Space, val title: String, val detail: String, val parked: Boolean)

@Composable internal fun BrowserUi.Workspaces(all: Boolean) {
    val revision = changes
    val current = book.current
    val selected = current.tab()
    val spaces = remember(all, revision) {
        if (!all) emptyList() else book.spaces.sortedBy { it.parked }.map { space ->
            val type = when { space.parked -> "已搁置"; space.temporary -> "临时"; else -> "持久" }
            SpaceRow(space, space.name, "$type · ${space.tabs.size} 个子页", space.parked)
        }
    }
    val tabs = remember(all, revision) { if (all) emptyList() else current.tabs.toList() }
    Page(if (all) "标签与环境" else current.name, { back() }, tools = {
        Tool(I.i_plus, if (all) "新建环境" else "新建子标签页") {
            if (all) createSpace() else { dismiss(); a.newTab() }
        }
    }) {
        if (all) {
            item { Group { Entry(I.i_square_plus, "新建独立环境", "每个环境独立保存网站数据") { createSpace() } } }
            items(spaces, key = { it.space.id }) { row ->
                val s = row.space
                Group { Entry(if (row.parked) I.i_archive else I.i_layers, row.title, row.detail, s == current,
                    end = { Tool(I.i_ellipsis_vertical, "管理${s.name}") { manage(s) } }) {
                    s.parked = false; book.current = s; book.save(); a.draw(); open(Route.Tabs)
                } }
            }
        } else {
            item { Group { Entry(I.i_layers, "所有环境", if (current.temporary) "临时浏览 · 不记录历史" else "当前环境内共享登录状态") {
                dismiss(); open(Route.Spaces)
            } } }
            item { Heading("子标签页 · ${tabs.size}") }
            items(tabs) { tab -> Group {
                Entry(if (tab.url.isEmpty()) I.i_house else I.i_globe, host(tab.url), tab.url, tab == selected, end = {
                    Tool(I.i_x, "关闭子页") { a.closeTab(current, tab) }
                }) {
                    val index = current.tabs.indexOf(tab)
                    if (index >= 0) { current.index = index; commit() }
                }
            } }
        }
    }
}

@Composable internal fun BrowserUi.Library(saved: Boolean, revision: Int) {
    val list = if (saved) book.stars else book.history
    val name = if (saved) "收藏夹" else "历史记录"
    var query by remember { mutableStateOf("") }
    val results = remember(revision, query) { list.filter { it.contains(query.trim(), true) } }
    val hasItems = list.isNotEmpty()
    Page(name, { back() }, tools = {
        if (hasItems) Tool(I.i_trash_2, "清空$name") {
            a.confirm("清空$name？", "这会移除所有条目，无法撤销。") { list.clear(); book.save(); refresh() }
        }
    }) {
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
            leadingIcon = { Glyph(I.i_search) }, placeholder = { Text("搜索$name") }) }
        if (results.isEmpty()) item { Heading(if (query.isEmpty()) "还没有记录" else "没有匹配的地址") }
        items(results, key = { it }) { url -> Group {
            Entry(if (saved) I.i_star else I.i_history, host(url), url, end = {
                Tool(I.i_x, "移除") { list.remove(url); book.save(); refresh() }
            }) { dismiss(); a.navigate(url) }
        } }
    }
}

@Composable internal fun BrowserUi.Applications() {
    val pm = a.packageManager
    Page("应用中心", { back() }) {
        item { Heading("点按打开应用 · 开关控制桌面图标") }
        items(Platform.App.entries) { app ->
            val launcher = app.launcher(a)
            var visible by remember { mutableStateOf(pm.getComponentEnabledSetting(launcher) == COMPONENT_ENABLED_STATE_ENABLED) }
            Group {
                Row(Modifier.fillMaxWidth().clickable { a.startActivity(app.launch(a)) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val music = app == Platform.App.Music
                    if (music) Box(Modifier.size(44.dp).background(Color(0xffda3347), CircleShape), Alignment.Center) {
                        Glyph(app.icon, tint = Color.White)
                    } else Image(painterResource(app.icon), null, Modifier.size(44.dp))
                    Column(Modifier.weight(1f)) { Text(app.title, fontSize = 17.sp); Text(app.detail, fontSize = 13.sp, color = colors.onSurfaceVariant) }
                    Switch(visible, { on ->
                        pm.setComponentEnabledSetting(launcher, if (on) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DISABLED, DONT_KILL_APP)
                        visible = on
                    })
                }
            }
        }
        item { Group {
            Row(Modifier.fillMaxWidth().clickable {
                a.startActivity(android.content.Intent().setClassName(a, "io.rebrowser.Video").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(44.dp).background(Color(0xffe96598), CircleShape), Alignment.Center) {
                    Glyph(I.i_play, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text("BiliClient", fontSize = 17.sp)
                    Text("一个特殊的B站第三方客户端", fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
                Glyph(I.i_external_link, tint = colors.onSurfaceVariant)
            }
        } }
    }
}

@Composable internal fun BrowserUi.Settings() {
    Page("设置", { back() }) {
        item { Heading("浏览体验") }
        item { Group {
            Entry(I.i_search, "搜索引擎", a.searchEngine()) { open(Route.Engines) }
            Entry(I.i_palette, "首页与新标签页", "照片与取景缩放") { open(Route.Photos) }
            val desktop = remember(changes) { a.tab().desktop }
            Entry(I.i_monitor, "桌面版网站", "仅当前子页", end = { Switch(desktop, null) }) { a.action("desktop"); refresh() }
        } }
        item { Heading("隐私与历史") }
        item { Group {
            for ((key, title) in listOf("history" to "记录浏览历史", "recent" to "首页显示最近访问")) {
                val on = remember(changes, key) { prefs.getBoolean(key, true) }
                Entry(I.i_history, title, end = { Switch(on, null) }) { prefs.edit().putBoolean(key, !on).apply(); refresh() }
            }
        } }
        item { Heading("应用与设备") }
        item { Group {
            Entry(I.i_layout_grid, "应用中心", "独立任务与桌面入口") { open(Route.Apps) }
            Entry(I.i_shield_check, "设备管理", "身份、调试权限与资源策略") { a.startActivity(Platform.admin(a)) }
            Entry(I.i_globe, "ReBrowser  ${Platform.version(a)}", "GeckoView · ARM64")
        } }
    }
}
