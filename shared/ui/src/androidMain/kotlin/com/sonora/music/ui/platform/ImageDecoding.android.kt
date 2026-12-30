package com.sonora.music.ui.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    val maxDim = maxOf(opts.outWidth, opts.outHeight)
    val sample = if (maxDim > 720) (maxDim / 512).coerceAtLeast(1) else 1
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
}.getOrNull()

actual fun extractDominantColor(bytes: ByteArray): Color? = runCatching {
    val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    val scaled = Bitmap.createScaledBitmap(bmp, 24, 24, true)
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var weightSum = 0L
    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val px = scaled.getPixel(x, y)
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            val sat = maxC - minC
            val lum = (r + g + b) / 3
            if (lum in 25..225) {
                val weight = 1L + (sat / 24L)
                rSum += r * weight
                gSum += g * weight
                bSum += b * weight
                weightSum += weight
            }
        }
    }
    if (scaled != bmp) scaled.recycle()
    bmp.recycle()
    if (weightSum <= 0L) return null
    Color(
        red = ((rSum / weightSum).toInt().coerceIn(28, 175)) / 255f,
        green = ((gSum / weightSum).toInt().coerceIn(28, 175)) / 255f,
        blue = ((bSum / weightSum).toInt().coerceIn(36, 190)) / 255f,
    )
}.getOrNull()
