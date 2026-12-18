package io.rebrowser.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.rebrowser.reui.R

fun Activity.showTools(title: String, secure: Boolean = false, content: @Composable ColumnScope.(Dialog) -> Unit) {
    val dialog = androidx.activity.ComponentDialog(this)
    val window = requireNotNull(dialog.window)
    window.requestFeature(android.view.Window.FEATURE_NO_TITLE)
    if (secure || this.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    val wide = resources.configuration.screenWidthDp >= 680
    window.setGravity(if (wide) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM)
    val view = reView(this) {
        Surface(Modifier.padding(10.dp).widthIn(max = 440.dp).fillMaxWidth(), shape = PanelShape) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Tool(R.drawable.i_x, "关闭") { dialog.dismiss() }
                }
                content(dialog)
            }
        }
    }
    dialog.setContentView(view)
    dialog.setCanceledOnTouchOutside(true)
    window.setLayout(if (wide) (460 * resources.displayMetrics.density).toInt() else -1, -2)
    dialog.show()
}
