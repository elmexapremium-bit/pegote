package com.pegote.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * WebP animado sin librerías nativas: cada fotograma se comprime con el codificador WebP de Android
 * y luego se empaqueta a mano en el contenedor RIFF (VP8X + ANIM + ANMF), como pide WhatsApp.
 */
object WebpAnim {

    private class Chunk(val fourcc: String, val data: ByteArray)

    @Suppress("DEPRECATION")
    fun compressStill(bmp: Bitmap, quality: Int, lossless: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val fmt = if (Build.VERSION.SDK_INT >= 30) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else Bitmap.CompressFormat.WEBP
        bmp.compress(fmt, if (lossless && Build.VERSION.SDK_INT < 30) 100 else quality, out)
        return out.toByteArray()
    }

    private fun parseChunks(webp: ByteArray): List<Chunk> {
        val b = ByteBuffer.wrap(webp).order(ByteOrder.LITTLE_ENDIAN)
        require(webp.size >= 12 && String(webp, 0, 4) == "RIFF" && String(webp, 8, 4) == "WEBP") { "No es WebP" }
        var p = 12
        val list = mutableListOf<Chunk>()
        while (p + 8 <= webp.size) {
            val cc = String(webp, p, 4)
            val size = b.getInt(p + 4)
            if (size < 0 || p + 8 + size > webp.size) break
            list += Chunk(cc, webp.copyOfRange(p + 8, p + 8 + size))
            p += 8 + size + (size and 1)
        }
        return list
    }

    private class Out {
        val bytes = ByteArrayOutputStream()
        fun u8(v: Int) = bytes.write(v and 0xFF)
        fun u16(v: Int) { u8(v); u8(v shr 8) }
        fun u24(v: Int) { u8(v); u8(v shr 8); u8(v shr 16) }
        fun u32(v: Int) { u8(v); u8(v shr 8); u8(v shr 16); u8(v shr 24) }
        fun cc(s: String) = bytes.write(s.toByteArray(Charsets.US_ASCII))
        fun chunk(fourcc: String, data: ByteArray) {
            cc(fourcc); u32(data.size); bytes.write(data); if (data.size and 1 == 1) u8(0)
        }
    }

    /** Une fotogramas WebP (todos del tamaño del lienzo) en un WebP animado que se repite sin fin. */
    fun assemble(frames: List<ByteArray>, durationsMs: List<Int>, width: Int, height: Int): ByteArray {
        val body = Out()
        // VP8X: animación + alfa.
        val vp8x = Out().apply {
            u8(0x10 or 0x02); u8(0); u8(0); u8(0)
            u24(width - 1); u24(height - 1)
        }
        body.chunk("VP8X", vp8x.bytes.toByteArray())
        val anim = Out().apply { u32(0x00000000); u16(0) } // fondo transparente, bucle infinito
        body.chunk("ANIM", anim.bytes.toByteArray())
        frames.forEachIndexed { i, webp ->
            val parts = parseChunks(webp).filter { it.fourcc == "ALPH" || it.fourcc == "VP8 " || it.fourcc == "VP8L" }
            val f = Out().apply {
                u24(0); u24(0)
                u24(width - 1); u24(height - 1)
                u24(durationsMs[i].coerceAtLeast(8))
                u8(0x02) // sin mezcla: cada fotograma sustituye al anterior (respeta la transparencia)
                parts.forEach { chunk(it.fourcc, it.data) }
            }
            body.chunk("ANMF", f.bytes.toByteArray())
        }
        val all = Out()
        all.cc("RIFF"); all.u32(body.bytes.size() + 4); all.cc("WEBP")
        all.bytes.write(body.bytes.toByteArray())
        return all.bytes.toByteArray()
    }

    /** Tamaño del lienzo (ancho, alto) o null si no es WebP. */
    fun canvasSize(webp: ByteArray): Pair<Int, Int>? = try {
        val vp8x = parseChunks(webp).firstOrNull { it.fourcc == "VP8X" }?.data
        if (vp8x != null) (u24(vp8x, 4) + 1) to (u24(vp8x, 7) + 1)
        else BitmapFactory.Options().let { o ->
            o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(webp, 0, webp.size, o); o.outWidth to o.outHeight
        }
    } catch (e: Exception) {
        null
    }

    fun isAnimated(webp: ByteArray): Boolean = try {
        parseChunks(webp).any { it.fourcc == "ANMF" }
    } catch (e: Exception) {
        false
    }

    /** Lee los fotogramas de un WebP animado (los que crea Pegote: lienzo completo, sin mezcla). */
    fun decodeFrames(webp: ByteArray): Pair<List<Bitmap>, List<Int>> {
        val chunks = parseChunks(webp)
        val anmf = chunks.filter { it.fourcc == "ANMF" }
        if (anmf.isEmpty()) {
            val bmp = BitmapFactory.decodeByteArray(webp, 0, webp.size) ?: return emptyList<Bitmap>() to emptyList()
            return listOf(bmp) to listOf(1000)
        }
        val vp8x = chunks.firstOrNull { it.fourcc == "VP8X" }?.data
        val cw = if (vp8x != null) u24(vp8x, 4) + 1 else 512
        val ch = if (vp8x != null) u24(vp8x, 7) + 1 else 512
        val bmps = mutableListOf<Bitmap>()
        val durs = mutableListOf<Int>()
        val canvasBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(canvasBmp)
        val clear = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC) }
        for (f in anmf) {
            val d = f.data
            val x = u24(d, 0) * 2
            val y = u24(d, 3) * 2
            val w = u24(d, 6) + 1
            val h = u24(d, 9) + 1
            val dur = u24(d, 12)
            val sub = parseSub(d.copyOfRange(16, d.size))
            val hasAlpha = sub.any { it.fourcc == "ALPH" }
            val single = Out()
            val inner = Out()
            if (hasAlpha) {
                val x8 = Out().apply { u8(0x10); u8(0); u8(0); u8(0); u24(w - 1); u24(h - 1) }
                inner.chunk("VP8X", x8.bytes.toByteArray())
            }
            sub.forEach { inner.chunk(it.fourcc, it.data) }
            single.cc("RIFF"); single.u32(inner.bytes.size() + 4); single.cc("WEBP")
            single.bytes.write(inner.bytes.toByteArray())
            val arr = single.bytes.toByteArray()
            val fb = BitmapFactory.decodeByteArray(arr, 0, arr.size) ?: continue
            val noBlend = d[15].toInt() and 0x02 != 0
            if (noBlend) {
                canvas.drawBitmap(fb, null, android.graphics.Rect(x, y, x + w, y + h), clear)
            } else {
                canvas.drawBitmap(fb, x.toFloat(), y.toFloat(), null)
            }
            fb.recycle()
            bmps += canvasBmp.copy(Bitmap.Config.ARGB_8888, false)
            durs += dur.coerceAtLeast(10)
        }
        canvasBmp.recycle()
        return bmps to durs
    }

    private fun parseSub(data: ByteArray): List<Chunk> {
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var p = 0
        val list = mutableListOf<Chunk>()
        while (p + 8 <= data.size) {
            val cc = String(data, p, 4)
            val size = b.getInt(p + 4)
            if (size < 0 || p + 8 + size > data.size) break
            list += Chunk(cc, data.copyOfRange(p + 8, p + 8 + size))
            p += 8 + size + (size and 1)
        }
        return list
    }

    private fun u24(d: ByteArray, o: Int) =
        (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8) or ((d[o + 2].toInt() and 0xFF) shl 16)
}
