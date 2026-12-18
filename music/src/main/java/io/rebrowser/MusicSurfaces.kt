package io.rebrowser

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R.drawable as I
import io.rebrowser.ui.*

internal val LocalOrb = staticCompositionLocalOf { false }
internal val settingsBackground: Color @Composable get() = if (LocalOrb.current) Color.Transparent else colors.background
internal val floatingSurface: Color @Composable get() = if (LocalOrb.current) Color(0xf3211b37) else colors.surface

private val shade = Brush.verticalGradient(0f to Color(0xa4100d25), .35f to Color(0x8009071c),
    .76f to Color(0x9a0a081c), 1f to Color(0xee0e0c20))
private val rim = Brush.linearGradient(listOf(Color(0x50ffffff), Color(0x14c3b9ff), Color(0x33ffc9db)))
private val glass = Brush.linearGradient(listOf(Color(0x8a453d68), Color(0x93201a37), Color(0x8c39233e)))

@Composable internal fun OrbBackdrop() {
    Wallpaper("orb", 100, Modifier.fillMaxSize(), 1.5f)
    Spacer(Modifier.fillMaxSize().background(shade))
}

@Composable internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    if (!LocalOrb.current) Group(content)
    else Column(Modifier.fillMaxWidth().clip(PanelShape).background(glass).border(1.dp, rim, PanelShape), content = content)
}

private val drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
private val drawerTint = Brush.verticalGradient(
    0f to Color(0xb7413c74), .36f to Color(0x991f1935), .72f to Color(0xb51a152e), 1f to Color(0xb3482947))
private val softTint = Brush.verticalGradient(0f to Color(0xff302955), .22f to Color(0xfe403b72),
    .56f to Color(0xfd211b37), .84f to Color(0xfe1b162e), 1f to Color(0xff362137))

@Composable internal fun MusicDrawer(host: PlayerService, dismiss: () -> Unit, create: () -> Unit,
                                     downloads: () -> Unit, settings: () -> Unit) {
    val orb = LocalOrb.current
    val catalog = host.catalog
    val width = minOf(300.dp, LocalConfiguration.current.screenWidthDp.dp * .76f)
    val panel = if (orb) Modifier.clip(drawerShape).drawBehind {
        // Software Canvas ignores RenderEffect even on Android 12+. Don't let two layers of text overlap.
        val canBlur = Build.VERSION.SDK_INT >= 31 && drawContext.canvas.nativeCanvas.isHardwareAccelerated
        drawRect(if (canBlur) drawerTint else softTint)
    }.border(1.dp, rim, drawerShape) else Modifier
    ModalDrawerSheet(modifier = Modifier.width(width).then(panel), drawerShape = drawerShape,
        drawerContainerColor = if (orb) Color.Transparent else colors.surface, drawerContentColor = colors.onSurface,
        windowInsets = WindowInsets.safeDrawing) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(38.dp).background(if (orb) Color.White.copy(.15f) else colors.primaryContainer, CircleShape), Alignment.Center) {
                    Glyph(I.i_music_2, tint = colors.primary, size = 21)
                }
                Caption("ReMusic", Modifier.weight(1f), 21, colors.onSurface, true)
                Tool(I.i_x, "关闭菜单", action = dismiss)
            }
            if (host.onlineAllowed) Entry(I.i_refresh_cw, "获取云端歌单",
                if (catalog.fetchingCloud) "正在获取…" else catalog.cloudStatus, end = {}) { dismiss(); catalog.refresh() }
            Entry(I.i_plus, "新建歌单", end = {}) { dismiss(); create() }
            Entry(I.i_download, "下载管理", "已下载 ${catalog.downloaded.size} 首") { dismiss(); downloads() }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = if (orb) Color.White.copy(.16f) else colors.outlineVariant)
            Entry(I.i_settings, "音乐设置") { dismiss(); settings() }
            Entry(I.i_x, "停止播放", end = {}) { dismiss(); host.stop() }
        }
    }
}
