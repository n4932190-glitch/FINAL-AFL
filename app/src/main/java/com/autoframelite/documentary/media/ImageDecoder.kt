package com.autoframelite.documentary.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder as AndroidImageDecoder
import android.net.Uri
import kotlin.math.max
import kotlin.math.roundToInt

data class DecodedBitmapFrame(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
)

object ImageDecoder {

    /**
     * Decodes a content URI into a software ARGB_8888 Bitmap bounded smoothly for GPU texture upload.
     * Uses Android's ImageDecoder (API 28+) so EXIF orientation, WEBP, PNG, and JPEG are handled natively
     * without loading unbounded full-resolution bitmaps into memory.
     */
    fun decodeForRender(
        context: Context,
        uri: Uri,
        targetCanvasWidth: Int,
        targetCanvasHeight: Int,
    ): DecodedBitmapFrame? {
        val maxTargetDim = (max(targetCanvasWidth, targetCanvasHeight) * 1.25f)
            .roundToInt()
            .coerceIn(640, 4096)

        return runCatching {
            val source = AndroidImageDecoder.createSource(context.contentResolver, uri)
            val bitmap = AndroidImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = AndroidImageDecoder.ALLOCATOR_SOFTWARE
                val srcW = info.size.width.coerceAtLeast(1)
                val srcH = info.size.height.coerceAtLeast(1)
                val largest = max(srcW, srcH)
                if (largest > maxTargetDim) {
                    val scale = maxTargetDim.toFloat() / largest.toFloat()
                    val outW = (srcW * scale).roundToInt().coerceAtLeast(1)
                    val outH = (srcH * scale).roundToInt().coerceAtLeast(1)
                    decoder.setTargetSize(outW, outH)
                }
            }
            val argbBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                val converted = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                bitmap.recycle()
                converted
            }
            DecodedBitmapFrame(
                bitmap = argbBitmap,
                width = argbBitmap.width,
                height = argbBitmap.height,
            )
        }.getOrNull()
    }
}
