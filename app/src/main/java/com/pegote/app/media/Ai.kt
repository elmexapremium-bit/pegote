package com.pegote.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.NormalizedKeypoint
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.interactivesegmenter.InteractiveSegmenter
import java.nio.ByteOrder

/**
 * Recorte con IA, todo en el móvil y sin conexión (MediaPipe):
 *  - persona: cara, pelo, cuerpo y ropa, aunque salga solo una parte;
 *  - toque mágico: tocas cualquier cosa (persona, mascota, objeto) y se separa del fondo.
 */
object Ai {
    private lateinit var app: Context
    fun init(ctx: Context) { app = ctx.applicationContext }

    /** Máscara de confianza 0..1 del tamaño indicado. */
    class Mask(val w: Int, val h: Int, val v: FloatArray) {
        fun at(x: Int, y: Int) = v[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]

        /** Bitmap con alfa = máscara (bordes suaves), escalado al tamaño pedido. */
        fun toAlpha(tw: Int, th: Int, invert: Boolean = false): Bitmap {
            val px = IntArray(w * h)
            for (i in px.indices) {
                val c = if (invert) 1f - v[i] else v[i]
                val a = ((c - 0.35f) / 0.3f).coerceIn(0f, 1f)
                px[i] = (a * 255).toInt() shl 24
            }
            val small = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            if (w == tw && h == th) return small
            return Bitmap.createScaledBitmap(small, tw, th, true).also { small.recycle() }
        }
    }

    private var selfie: ImageSegmenter? = null
    private var magic: InteractiveSegmenter? = null

    private fun selfie(): ImageSegmenter = selfie ?: ImageSegmenter.createFromOptions(
        app,
        ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_multiclass.tflite").build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build(),
    ).also { selfie = it }

    private fun magic(): InteractiveSegmenter = magic ?: InteractiveSegmenter.createFromOptions(
        app,
        InteractiveSegmenter.InteractiveSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("magic_touch.tflite").build())
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build(),
    ).also { magic = it }

    private fun read(img: MPImage): Mask {
        val buf = ByteBufferExtractor.extract(img).order(ByteOrder.nativeOrder())
        buf.rewind()
        val f = buf.asFloatBuffer()
        val arr = FloatArray(img.width * img.height)
        f.get(arr, 0, minOf(arr.size, f.remaining()))
        return Mask(img.width, img.height, arr)
    }

    private fun argb(b: Bitmap) = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)

    /** Probabilidad de "persona" por píxel. */
    @Synchronized
    fun personMask(bmp: Bitmap): Mask {
        val res = selfie().segment(BitmapImageBuilder(argb(bmp)).build())
        val masks = res.confidenceMasks().get()
        return if (masks.size > 1) {
            // Multiclase: 0 = fondo; el resto (pelo, piel, ropa…) es la persona.
            val bg = read(masks[0])
            Mask(bg.w, bg.h, FloatArray(bg.v.size) { 1f - bg.v[it] })
        } else read(masks[0])
    }

    /** Máscara del objeto que hay bajo el punto (x, y) en píxeles de la imagen. */
    @Synchronized
    fun objectMask(bmp: Bitmap, x: Float, y: Float): Mask {
        val roi = InteractiveSegmenter.RegionOfInterest.create(
            NormalizedKeypoint.create((x / bmp.width).coerceIn(0f, 1f), (y / bmp.height).coerceIn(0f, 1f)),
        )
        val res = magic().segment(BitmapImageBuilder(argb(bmp)).build(), roi)
        val m = read(res.confidenceMasks().get().last())
        // Por si el modelo devuelve la máscara al revés: el punto tocado debe quedar dentro.
        val inside = m.at((x / bmp.width * m.w).toInt(), (y / bmp.height * m.h).toInt())
        return if (inside >= 0.5f) m else Mask(m.w, m.h, FloatArray(m.v.size) { 1f - m.v[it] })
    }

    /** Copia de [src] con todo lo que no es persona transparente. */
    fun cutPerson(src: Bitmap): Bitmap {
        val mask = personMask(src).toAlpha(src.width, src.height)
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        mask.recycle()
        return out
    }
}
