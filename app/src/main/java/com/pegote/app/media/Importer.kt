package com.pegote.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/** Convierte imágenes descargadas en stickers válidos para WhatsApp. */
object Importer {

    fun isWebp(b: ByteArray) = b.size > 12 && String(b, 0, 4) == "RIFF" && String(b, 8, 4) == "WEBP"

    /** Animado ya válido (512×512, ≤ 500 KB) → tal cual; si no, null. */
    fun animatedAsIs(b: ByteArray): ByteArray? {
        if (!isWebp(b) || !WebpAnim.isAnimated(b)) return null
        val size = WebpAnim.canvasSize(b) ?: return null
        return if (size.first == 512 && size.second == 512 && b.size <= Limits.ANIMATED_MAX) b else null
    }

    /** Imagen fija (o primer fotograma) → sticker estático 512 con un pequeño margen. */
    fun still(b: ByteArray, margin: Float = 16f): Pair<ByteArray, Bitmap>? {
        val src = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return null
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val s = minOf((512 - 2 * margin) / src.width, (512 - 2 * margin) / src.height)
        val w = src.width * s; val h = src.height * s
        Canvas(out).drawBitmap(src, null, RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return Encode.staticSticker(out) to out
    }

    /** GIF → WebP animado ≤ 500 KB. */
    fun fromGif(gif: ByteArray): ByteArray {
        val g = GifSource(gif)
        val dur = g.durationMs.coerceIn(300, Limits.ANIMATED_MAX_MS)
        return Encode.animated(dur, 15, { t ->
            val f = g.frameAt(t)
            Compose512.draw(f, Layout(fit = Fit.FIT)).also { f.recycle() }
        }).bytes
    }

    fun trayFrom(webp: ByteArray): ByteArray? =
        BitmapFactory.decodeByteArray(webp, 0, webp.size)?.let { Encode.tray(it) }
}
