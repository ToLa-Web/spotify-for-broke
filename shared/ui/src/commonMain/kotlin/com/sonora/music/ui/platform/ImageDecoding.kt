package com.sonora.music.ui.platform

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

expect fun extractDominantColor(bytes: ByteArray): Color?
