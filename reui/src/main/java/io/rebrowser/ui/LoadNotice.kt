package io.rebrowser.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R
import kotlinx.coroutines.delay

fun loadNotice(context: Context, domain: String, error: String?, retry: Runnable, dismiss: Runnable) = reView(context) {
    var slow by remember { mutableStateOf(false) }
    if (error == null) LaunchedEffect(Unit) { delay(9000); slow = true }
    Surface(Modifier.padding(12.dp).widthIn(max = 400.dp).fillMaxWidth(), shape = PanelShape, shadowElevation = 5.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Glyph(R.drawable.i_globe, tint = colors.error)
                Column(Modifier.weight(1f)) {
                    Text(error ?: if (slow) "连接耗时较长" else "正在连接…", style = MaterialTheme.typography.titleMedium)
                    Text(domain, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Tool(R.drawable.i_x, "关闭提示") { dismiss.run() }
            }
            if (error != null || slow) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = retry::run) { Text("重新加载") }
                }
            }
        }
    }
}
