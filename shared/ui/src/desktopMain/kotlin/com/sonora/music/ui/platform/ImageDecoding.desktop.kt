package com.sonora.music.ui.platform

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

actual fun extractDominantColor(bytes: ByteArray): Color? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    val sampleW = 24
    val sampleH = 24
    val bitmap = Bitmap()
    bitmap.allocPixels(ImageInfo.makeN32(sampleW, sampleH, ColorAlphaType.PREMUL))
    image.scalePixels(bitmap.peekPixels()!!, org.jetbrains.skia.FilterMipmap(org.jetbrains.skia.FilterMode.LINEAR, org.jetbrains.skia.MipmapMode.NONE), false)

    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var weightSum = 0L
    for (y in 0 until sampleH) {
        for (x in 0 until sampleW) {
            val px = bitmap.getColor(x, y)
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
    if (weightSum <= 0L) return null
    Color(
        red = ((rSum / weightSum).toInt().coerceIn(28, 175)) / 255f,
        green = ((gSum / weightSum).toInt().coerceIn(28, 175)) / 255f,
        blue = ((bSum / weightSum).toInt().coerceIn(36, 190)) / 255f,
    )
}.getOrNull()
