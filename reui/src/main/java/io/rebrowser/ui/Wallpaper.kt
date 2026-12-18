package io.rebrowser.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.rebrowser.reui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class Crop(val name: String, val w: Int, val h: Int, val zoom: Int)
private val photos = object : LruCache<Crop, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: Crop, value: Bitmap) = value.allocationByteCount
}
private val decoder = Dispatchers.IO.limitedParallelism(1)
fun trimPhotos() = photos.evictAll()

@Composable fun Wallpaper(name: String, zoom: Int, modifier: Modifier = Modifier, brightness: Float = 1f) {
    val id = when (name) {
        "classic" -> R.drawable.classic
        "arc" -> R.drawable.arc
        "ice" -> R.drawable.ice
        "petal" -> R.drawable.petal
        "orb" -> R.drawable.orb
        else -> 0
    }
    val res = LocalContext.current.resources
    BoxWithConstraints(modifier.background(if (id == 0) colors.background else Color(0xff36265a))) {
        if (id == 0 || constraints.maxWidth == 0 || constraints.maxHeight == 0) return@BoxWithConstraints
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val crop = Crop(name, w, h, zoom)
        val image by key(name) { produceState(photos[crop], crop) {
            value = photos[crop] ?: withContext(decoder) {
                photos[crop] ?: try {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(res, id)) { d, info, _ ->
                        val sw = info.size.width
                        val sh = info.size.height
                        val orb = name == "orb"
                        val ratio = w.toFloat() / h
                        val extra = when { !orb -> 1f; ratio < .75f -> 1.18f; ratio < 1f -> 1.08f; else -> 1f }
                        val scale = maxOf(w.toFloat() / sw, h.toFloat() / sh) * zoom / 100f * extra
                        val tw = (sw * scale).roundToInt().coerceAtLeast(w)
                        val th = (sh * scale).roundToInt().coerceAtLeast(h)
                        val x = ((tw - w) * when (name) { "orb" -> .37f; "arc" -> .22f; else -> .5f }).roundToInt()
                        val y = if (orb || name == "classic") 0 else (th - h) / 2
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        d.setTargetSize(tw, th)
                        d.crop = Rect(x, y, x + w, y + h)
                    }.also { photos.put(crop, it) }
                } catch (error: java.io.IOException) {
                    android.util.Log.e("Wallpaper", "照片解码失败", error); null
                }
            }
        } }
        val gain = remember(brightness) {
            if (brightness == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(brightness, brightness, brightness, 1f) })
        }
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = gain) }
        val shade = if (isSystemInDarkTheme()) Brush.verticalGradient(listOf(Color(0x66090827), Color(0x1c0a0922), Color(0x47090721)))
            else Brush.verticalGradient(0f to Color(0x4a080621), .25f to Color.Transparent, .8f to Color.Transparent, 1f to Color(0x2e0c0523))
        Spacer(Modifier.fillMaxSize().background(shade))
    }
}
