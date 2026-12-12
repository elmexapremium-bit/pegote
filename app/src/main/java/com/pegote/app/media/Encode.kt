package com.pegote.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Límites de WhatsApp para stickers. */
object Limits {
    const val SIZE = 512
    const val STATIC_MAX = 100 * 1024
    const val ANIMATED_MAX = 500 * 1024
    const val TRAY_SIZE = 96
    const val TRAY_MAX = 50 * 1024
    const val ANIMATED_MAX_MS = 10_000
}

object Encode {

    /** Sticker estático: WebP 512×512 por debajo de 100 KB, bajando calidad si hace falta. */
    fun staticSticker(bmp: Bitmap): ByteArray {
        val src = fit512(bmp)
        for (q in intArrayOf(92, 85, 75, 65, 55, 45, 35, 25)) {
            val b = WebpAnim.compressStill(src, q)
            if (b.size <= Limits.STATIC_MAX) return b
        }
        return WebpAnim.compressStill(src, 15)
    }

    /** Icono del pack: PNG 96×96 por debajo de 50 KB. */
    fun tray(bmp: Bitmap): ByteArray {
        val out = Bitmap.createBitmap(Limits.TRAY_SIZE, Limits.TRAY_SIZE, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, null, RectF(0f, 0f, 96f, 96f), Paint(Paint.FILTER_BITMAP_FLAG))
        val s = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 100, s)
        return s.toByteArray()
    }

    class AnimResult(val bytes: ByteArray, val fps: Int, val quality: Int)

    /**
     * Codifica una animación a WebP animado ≤ 500 KB. [frameAt] dibuja el fotograma del instante t (ms).
     * Si no cabe, baja la calidad y después los fotogramas por segundo.
     */
    fun animated(
        durationMs: Int,
        fps: Int,
        frameAt: (Int) -> Bitmap,
        onProgress: (Float) -> Unit = {},
    ): AnimResult {
        val dur = durationMs.coerceIn(100, Limits.ANIMATED_MAX_MS)
        val fpsTries = listOf(fps, (fps * 0.75f).toInt(), fps / 2, 6, 4).map { it.coerceAtLeast(3) }.distinct()
        val qTries = intArrayOf(80, 65, 50, 38, 28, 20)
        val totalSteps = fpsTries.size * qTries.size
        var step = 0
        var last: AnimResult? = null
        for (f in fpsTries) {
            val n = max(1, (dur * f / 1000f).toInt())
            val frameMs = dur / n
            // Cada fotograma se dibuja una sola vez y se guarda en alta calidad (poca memoria);
            // al probar calidades más bajas solo se recomprime.
            val masters = (0 until n).map { i ->
                val b = frameAt(i * frameMs)
                val bytes = WebpAnim.compressStill(b, 95)
                b.recycle()
                bytes
            }
            for (q in qTries) {
                val encoded = masters.map { m ->
                    val b = android.graphics.BitmapFactory.decodeByteArray(m, 0, m.size)
                    val e = WebpAnim.compressStill(b, q)
                    b.recycle()
                    e
                }
                val bytes = WebpAnim.assemble(encoded, List(n) { frameMs }, Limits.SIZE, Limits.SIZE)
                step++
                onProgress(step.toFloat() / totalSteps)
                last = AnimResult(bytes, f, q)
                if (bytes.size <= Limits.ANIMATED_MAX) {
                    onProgress(1f)
                    return last
                }
                // Si está muy lejos del límite, no merece la pena probar todas las calidades.
                if (bytes.size > Limits.ANIMATED_MAX * 3) break
            }
        }
        // Aún demasiado grande: se acorta a la mitad (WhatsApp rechazaría el pack entero con uno de más de 500 KB).
        val res = last ?: throw IllegalStateException("No se pudo codificar")
        if (res.bytes.size > Limits.ANIMATED_MAX && dur > 600) return animated(dur / 2, fps, frameAt, onProgress)
        if (res.bytes.size > Limits.ANIMATED_MAX) throw IllegalStateException("Demasiado detalle para 500 KB: prueba con un tramo más corto.")
        return res
    }

    /** Encaja cualquier imagen en el lienzo 512×512 transparente. */
    fun fit512(bmp: Bitmap): Bitmap {
        if (bmp.width == Limits.SIZE && bmp.height == Limits.SIZE) return bmp
        val out = Bitmap.createBitmap(Limits.SIZE, Limits.SIZE, Bitmap.Config.ARGB_8888)
        val s = min(512f / bmp.width, 512f / bmp.height)
        val w = bmp.width * s
        val h = bmp.height * s
        Canvas(out).drawBitmap(bmp, null, RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Silueta (borde de pegatina) alrededor de lo que no es transparente. */
    fun withOutline(src: Bitmap, radius: Float, color: Int = Color.WHITE, shadow: Boolean = true): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (radius > 0f) {
            if (shadow) {
                val sp = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(Color.argb(70, 0, 0, 0), PorterDuff.Mode.SRC_IN)
                }
                stamp(c, src, radius, sp, dx = radius * 0.35f, dy = radius * 0.55f)
            }
            val p = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            }
            stamp(c, src, radius, p, 0f, 0f)
        }
        c.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun stamp(c: Canvas, src: Bitmap, r: Float, p: Paint, dx: Float, dy: Float) {
        val steps = 28
        for (ring in listOf(r * 0.5f, r)) {
            for (i in 0 until steps) {
                val a = 2 * Math.PI * i / steps
                c.drawBitmap(src, dx + (cos(a) * ring).toFloat(), dy + (sin(a) * ring).toFloat(), p)
            }
        }
    }
}
