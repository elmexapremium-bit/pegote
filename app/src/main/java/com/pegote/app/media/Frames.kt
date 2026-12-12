package com.pegote.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Algo de lo que sacar fotogramas en un instante dado. */
interface FrameSource {
    val durationMs: Int
    val width: Int
    val height: Int
    fun frameAt(ms: Int): Bitmap?
    fun release() {}
}

class VideoSource(ctx: Context, uri: Uri) : FrameSource {
    private val r = MediaMetadataRetriever().apply { setDataSource(ctx, uri) }
    override val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
    private val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    private val rawW = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 512
    private val rawH = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 512
    override val width = if (rot % 180 == 0) rawW else rawH
    override val height = if (rot % 180 == 0) rawH else rawW
    val hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

    private var released = false

    @Synchronized
    override fun frameAt(ms: Int): Bitmap? {
        // Si la pantalla se cerró mientras se generaba, no se usa el lector ya liberado.
        if (released) return null
        // Tamaño reducido: suficiente para 512 y mucho más rápido.
        val s = min(1f, 720f / max(width, height))
        val tw = (width * s).toInt().coerceAtLeast(2)
        val th = (height * s).toInt().coerceAtLeast(2)
        return r.getScaledFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, tw, th)
            ?: r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    @Synchronized
    override fun release() { if (!released) { released = true; r.release() } }
}

@Suppress("DEPRECATION")
class GifSource(bytes: ByteArray) : FrameSource {
    constructor(ctx: Context, uri: Uri) : this(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() })

    private val movie: Movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalArgumentException("GIF no válido")
    override val durationMs = movie.duration().let { if (it <= 0) 1000 else it }
    override val width = movie.width().coerceAtLeast(1)
    override val height = movie.height().coerceAtLeast(1)

    @Synchronized
    override fun frameAt(ms: Int): Bitmap {
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        movie.setTime(ms % durationMs)
        movie.draw(Canvas(b), 0f, 0f)
        return b
    }
}

/** Fotogramas ya decodificados (un sticker animado existente). */
class BitmapsSource(private val frames: List<Bitmap>, private val durs: List<Int>) : FrameSource {
    override val durationMs = durs.sum().coerceAtLeast(1)
    override val width = frames.firstOrNull()?.width ?: 512
    override val height = frames.firstOrNull()?.height ?: 512
    override fun frameAt(ms: Int): Bitmap? {
        if (frames.isEmpty()) return null
        var t = ms % durationMs
        for (i in frames.indices) {
            if (t < durs[i]) return frames[i]
            t -= durs[i]
        }
        return frames.last()
    }
}

enum class Fit(val label: String) { CROP("Recortar"), FIT("Encajar") }

enum class Caption(val label: String) { TOP("Arriba"), BOTTOM("Abajo") }

/** Cómo se coloca un fotograma de origen en el lienzo 512×512. */
data class Layout(
    val fit: Fit = Fit.CROP,
    val background: Int = Color.TRANSPARENT,
    val caption: String = "",
    val captionPos: Caption = Caption.BOTTOM,
    val captionColor: Int = Color.WHITE,
    val round: Boolean = false,
    /** Recorta a la persona con IA (el fondo se queda transparente o del color elegido). */
    val cutPerson: Boolean = false,
    val outline: Boolean = false,
)

object Compose512 {
    private var font: Typeface? = null
    fun setFont(t: Typeface?) { font = t }

    fun draw(src: Bitmap?, layout: Layout): Bitmap {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (layout.round) {
            val path = android.graphics.Path().apply { addRoundRect(RectF(8f, 8f, 504f, 504f), 80f, 80f, android.graphics.Path.Direction.CW) }
            c.clipPath(path)
        }
        if (layout.background != Color.TRANSPARENT) c.drawColor(layout.background)
        val cut = if (src != null && layout.cutPerson) {
            try { Ai.cutPerson(src) } catch (e: Throwable) { null }
        } else null
        val img = cut ?: src
        if (img != null) {
            val sw = img.width.toFloat()
            val sh = img.height.toFloat()
            val s = if (layout.fit == Fit.CROP) max(512f / sw, 512f / sh) else min(512f / sw, 512f / sh)
            val w = sw * s
            val h = sh * s
            c.drawBitmap(img, null, RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        cut?.recycle()
        if (layout.caption.isNotBlank()) drawCaption(c, layout.caption, layout.captionPos, layout.captionColor)
        if (layout.outline && layout.background == Color.TRANSPARENT) {
            // Para el borde se encoge un poco y así no se corta.
            val shrunk = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            Canvas(shrunk).drawBitmap(out, null, RectF(20f, 20f, 492f, 492f), Paint(Paint.FILTER_BITMAP_FLAG))
            out.recycle()
            return Encode.withOutline(shrunk, 9f).also { shrunk.recycle() }
        }
        return out
    }

    fun drawCaption(c: Canvas, text: String, pos: Caption, color: Int, size: Float = 72f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font ?: Typeface.DEFAULT_BOLD
            textSize = size
            textAlign = Paint.Align.CENTER
        }
        // Encoge el texto si no cabe.
        while (p.measureText(text) > 480 && p.textSize > 28) p.textSize -= 4
        val y = if (pos == Caption.TOP) 24 + p.textSize else 512 - 28f
        val stroke = Paint(p).apply {
            style = Paint.Style.STROKE
            strokeWidth = p.textSize / 6
            this.color = if (Color.luminance(color) > 0.5f) Color.BLACK else Color.WHITE
            strokeJoin = Paint.Join.ROUND
        }
        p.color = color
        c.drawText(text, 256f, y, stroke)
        c.drawText(text, 256f, y, p)
    }
}

/** Efectos para animar una imagen fija. */
enum class Effect(val label: String, val emoji: String, val durationMs: Int) {
    BOUNCE("Rebote", "🏀", 1000),
    PULSE("Latido", "💓", 900),
    SHAKE("Temblor", "🫨", 600),
    SWING("Balanceo", "🎐", 1400),
    SPIN("Giro", "🌀", 1400),
    POP("¡Pop!", "💥", 1600),
    FLOAT("Flotar", "🎈", 2000),
    JELLY("Gelatina", "🍮", 1000),
    RAINBOW("Arcoíris", "🌈", 1600),
    BLINK("Parpadeo", "✨", 800);

    /** Dibuja el sticker [base] (512×512) en el instante t (0..1) del bucle. */
    fun frame(base: Bitmap, t: Float): Bitmap {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val m = Matrix()
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val tau = 2 * PI.toFloat()
        // Se reduce un poco para que el movimiento no se salga del lienzo.
        val k = 0.86f
        m.postScale(k, k, 256f, 256f)
        when (this) {
            BOUNCE -> {
                val h = abs(sin(t * PI.toFloat()))
                val squash = if (h < 0.15f) 1f - (0.15f - h) * 1.2f else 1f
                m.postScale(2f - squash, squash, 256f, 470f)
                m.postTranslate(0f, -h * 60f + 20f)
            }
            PULSE -> {
                val s = 1f + 0.12f * max(0f, sin(t * tau * 2)) * (if (t < 0.5f) 1f else 0.6f)
                m.postScale(s, s, 256f, 256f)
            }
            SHAKE -> {
                m.postTranslate(sin(t * tau * 4) * 14f, sin(t * tau * 3 + 1) * 6f)
                m.postRotate(sin(t * tau * 4) * 4f, 256f, 256f)
            }
            SWING -> m.postRotate(sin(t * tau) * 14f, 256f, 60f)
            SPIN -> m.postRotate(t * 360f, 256f, 256f)
            POP -> {
                val s = when {
                    t < 0.25f -> easeOutBack(t / 0.25f)
                    t > 0.85f -> 1f - (t - 0.85f) / 0.15f
                    else -> 1f
                }.coerceAtLeast(0.01f)
                m.postScale(s, s, 256f, 256f)
            }
            FLOAT -> {
                m.postTranslate(0f, sin(t * tau) * 22f)
                m.postRotate(sin(t * tau + 1f) * 3f, 256f, 256f)
            }
            JELLY -> {
                val sx = 1f + sin(t * tau * 2) * 0.08f
                val sy = 1f - sin(t * tau * 2) * 0.08f
                m.postScale(sx, sy, 256f, 470f)
            }
            RAINBOW -> {
                p.colorFilter = ColorMatrixColorFilter(hueMatrix(t * 360f))
            }
            BLINK -> {
                p.alpha = (255 * (0.35f + 0.65f * abs(kotlin.math.cos(t * PI.toFloat() * 2)))).toInt()
                val s = 1f + 0.05f * abs(sin(t * tau))
                m.postScale(s, s, 256f, 256f)
            }
        }
        c.drawBitmap(base, m, p)
        return out
    }

    private fun easeOutBack(x: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1
        return 1 + c3 * (x - 1) * (x - 1) * (x - 1) + c1 * (x - 1) * (x - 1)
    }

    private fun hueMatrix(deg: Float): ColorMatrix {
        val a = Math.toRadians(deg.toDouble())
        val cos = kotlin.math.cos(a).toFloat()
        val sin = sin(a).toFloat()
        val lr = 0.213f; val lg = 0.715f; val lb = 0.072f
        return ColorMatrix(
            floatArrayOf(
                lr + cos * (1 - lr) + sin * (-lr), lg + cos * (-lg) + sin * (-lg), lb + cos * (-lb) + sin * (1 - lb), 0f, 0f,
                lr + cos * (-lr) + sin * 0.143f, lg + cos * (1 - lg) + sin * 0.14f, lb + cos * (-lb) + sin * (-0.283f), 0f, 0f,
                lr + cos * (-lr) + sin * (-(1 - lr)), lg + cos * (-lg) + sin * lg, lb + cos * (1 - lb) + sin * lb, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    }
}
