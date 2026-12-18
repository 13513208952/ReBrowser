package io.rebrowser.ui

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.rebrowser.reui.R

private val Day = lightColorScheme(
    primary = Color(0xff5746bd), onPrimary = Color.White, primaryContainer = Color(0xffe8e5ff),
    onPrimaryContainer = Color(0xff42348d), background = Color(0xfff2f2f9), surface = Color.White,
    onSurface = Color(0xff20202b), onSurfaceVariant = Color(0xff696978), outlineVariant = Color(0xffe6e5ed),
    surfaceContainer = Color(0xfff2f2f9), surfaceContainerHigh = Color(0xffecebf5)
)
private val Night = darkColorScheme(
    primary = Color(0xffc9bcff), onPrimary = Color(0xff30265c), primaryContainer = Color(0xff403666),
    onPrimaryContainer = Color(0xffe9e1ff), background = Color(0xff14141c), surface = Color(0xff22222d),
    onSurface = Color(0xfff4f2fb), onSurfaceVariant = Color(0xffbdbacb), outlineVariant = Color(0xff383746),
    surfaceContainer = Color(0xff2b2b38), surfaceContainerHigh = Color(0xff343442)
)
fun reColors(dark: Boolean) = if (dark) Night else Day
val colors: ColorScheme @Composable get() = MaterialTheme.colorScheme
val PanelShape = RoundedCornerShape(22.dp)

fun reView(context: Context, content: @Composable () -> Unit) = ComposeView(context).apply {
    setContent {
        MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Night else Day) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface, content = content)
        }
    }
}

@Composable fun Glyph(icon: Int, label: String? = null, tint: Color = LocalContentColor.current, size: Int = 22) {
    Icon(painterResource(icon), label, Modifier.size(size.dp), tint = tint)
}

@Composable fun Tool(icon: Int, label: String, tint: Color = LocalContentColor.current, action: () -> Unit) {
    Box(Modifier.size(44.dp, 48.dp).clip(CircleShape).clickable(onClick = action), Alignment.Center) {
        Glyph(icon, label, tint)
    }
}

@Composable fun Heading(text: String) {
    Text(text, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp), color = colors.primary,
        fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

@Composable fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(colors.surface), content = content)
}

@Composable fun Entry(icon: Int, title: String, detail: String = "", active: Boolean = false,
                      end: @Composable (() -> Unit)? = null, action: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (active) Modifier.background(colors.primaryContainer) else Modifier)
        .then(if (action != null) Modifier.clickable(onClick = action) else Modifier)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != 0) Glyph(icon, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = colors.onSurfaceVariant, fontSize = 13.sp,
                lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (end != null) end() else if (action != null) Glyph(if (active) R.drawable.i_check else R.drawable.i_chevron_right, tint = colors.onSurfaceVariant, size = 18)
    }
}

@Composable fun Page(title: String, back: () -> Unit, tools: @Composable RowScope.() -> Unit = {},
                     background: Color = colors.background, content: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(R.drawable.i_arrow_left, "返回", action = back)
                Text(title, Modifier.weight(1f).padding(start = 8.dp), fontSize = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                tools()
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}
