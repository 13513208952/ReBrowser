package io.rebrowser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.rebrowser.ui.*

@Composable internal fun MusicConfirm(title: String, message: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(message) },
        containerColor = floatingSurface, shape = PanelShape,
        dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { Button({ dismiss(); confirm() }) { Text("确定") } })
}

@Composable internal fun NewPlaylist(dismiss: () -> Unit, submit: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text("新建歌单") }, containerColor = floatingSurface,
        text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text("歌单名称") }, singleLine = true, shape = RoundedCornerShape(16.dp)) },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { Button({ submit(name.trim()); dismiss() }, enabled = name.isNotBlank()) { Text("创建") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun OptionEntry(icon: Int, title: String, labels: List<String>, notes: List<String>, selected: Int,
                                     themePreview: Boolean = false, choose: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Entry(icon, title, labels[selected]) { open = true }
    if (!open) return
    val orb = LocalOrb.current
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = floatingSurface, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(title, Modifier.padding(start = 6.dp, bottom = 8.dp), 21, colors.onSurface, true)
            labels.forEachIndexed { index, name ->
                val active = index == selected
                val row = when {
                    !orb -> Modifier.background(if (active) colors.primaryContainer else colors.background, PanelShape)
                    active -> Modifier.background(colors.primary.copy(.20f), PanelShape).border(1.dp, colors.primary.copy(.6f), PanelShape)
                    else -> Modifier.background(Color.White.copy(.07f), PanelShape)
                }
                Row(Modifier.fillMaxWidth().then(row)
                    .clickable { open = false; choose(index) }.padding(15.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (themePreview) Box(Modifier.size(48.dp, 60.dp).background(if (index == 0) Color.White else Color(0xff161523), RoundedCornerShape(10.dp))
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))) {
                        if (index == 2) Wallpaper("orb", 100, Modifier.fillMaxSize().padding(2.dp), 1.5f)
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(3) { line -> Spacer(Modifier.height(4.dp).fillMaxWidth(if (line == 0) .65f else 1f)
                                .background(if (line == 0) Color(0xffed4268) else Color(0x889091a4), PanelShape)) }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Caption(name, size = 16, color = if (active) colors.onPrimaryContainer else colors.onSurface, bold = true)
                        Text(notes[index], color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    RadioButton(active, null)
                }
            }
        }
    }
}
