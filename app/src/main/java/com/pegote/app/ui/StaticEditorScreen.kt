package com.pegote.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as ACanvas
import android.graphics.Color as AColor
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as APath
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pegote.app.Nav
import com.pegote.app.R
import com.pegote.app.data.Store
import com.pegote.app.media.Ai
import com.pegote.app.media.Effect
import com.pegote.app.media.Encode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class Tool(val label: String) {
    AI("🤖 Recorte IA"), MOVE("✋ Mover"), ERASE("🧽 Borrar"), RESTORE("🖌️ Recuperar"), LASSO("✂️ Recortar"),
    WAND("🪄 Varita"), TEXT("🔤 Texto"), BORDER("⬜ Borde"),
}

class TextItem(var text: String, var x: Float, var y: Float, var size: Float, var color: Int, var comic: Boolean)

/** Estado del editor: imagen, borrados, posición y textos, en coordenadas del sticker (512). */
class StickerDoc(val source: Bitmap) {
    var work: Bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
    var scale = 1f
    var rotation = 0f
    var offX = 0f
    var offY = 0f
    val texts = mutableStateListOf<TextItem>()
    var outline = 10f
    var outlineColor = AColor.WHITE
    private val undo = ArrayDeque<Bitmap>()
    /** Ya se ha recortado algo con IA: los siguientes toques añaden en vez de sustituir. */
    var aiKept = false

    /** Aplica una máscara de IA (alfa, tamaño de la imagen). */
    fun applyMask(alpha: Bitmap, union: Boolean) {
        val dstIn = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        if (!union) {
            ACanvas(work).drawBitmap(alpha, 0f, 0f, dstIn)
        } else {
            val add = source.copy(Bitmap.Config.ARGB_8888, true)
            ACanvas(add).drawBitmap(alpha, 0f, 0f, dstIn)
            ACanvas(work).drawBitmap(add, 0f, 0f, null)
            add.recycle()
        }
        aiKept = true
    }

    /** Encaja lo que queda visible en el lienzo (tras recortar). */
    fun fitVisible() {
        val w = work.width; val h = work.height
        val px = IntArray(w * h); work.getPixels(px, 0, w, 0, 0, w, h)
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 20) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) return
        val bw = (x1 - x0 + 1).toFloat(); val bh = (y1 - y0 + 1).toFloat()
        rotation = 0f
        scale = min(440f / bw, 440f / bh)
        offX = -((x0 + x1) / 2f - w / 2f) * scale
        offY = -((y0 + y1) / 2f - h / 2f) * scale
    }

    init {
        // Encajar con margen de 16 px, como recomienda WhatsApp.
        scale = min(480f / source.width, 480f / source.height)
    }

    fun matrix(): Matrix = Matrix().apply {
        postTranslate(-work.width / 2f, -work.height / 2f)
        postScale(scale, scale)
        postRotate(rotation)
        postTranslate(256f + offX, 256f + offY)
    }

    fun toImage(x: Float, y: Float): FloatArray {
        val inv = Matrix(); matrix().invert(inv)
        val p = floatArrayOf(x, y); inv.mapPoints(p); return p
    }

    fun pushUndo() {
        undo.push(work.copy(Bitmap.Config.ARGB_8888, true))
        while (undo.size > 10) undo.removeLast().recycle()
    }

    fun canUndo() = undo.isNotEmpty()
    fun undo() { if (undo.isNotEmpty()) { work.recycle(); work = undo.pop() } }

    fun brush(from: FloatArray, to: FloatArray, radiusSticker: Float, restore: Boolean) {
        val c = ACanvas(work)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = radiusSticker * 2 / scale
            if (restore) {
                shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
            } else {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
        }
        c.drawLine(from[0], from[1], to[0], to[1], p)
    }

    fun lasso(points: List<Offset>) {
        if (points.size < 6) return
        val path = APath()
        points.forEachIndexed { i, o ->
            val q = toImage(o.x, o.y)
            if (i == 0) path.moveTo(q[0], q[1]) else path.lineTo(q[0], q[1])
        }
        path.close()
        val out = Bitmap.createBitmap(work.width, work.height, Bitmap.Config.ARGB_8888)
        val c = ACanvas(out)
        c.clipPath(path)
        c.drawBitmap(work, 0f, 0f, null)
        work.recycle()
        work = out
    }

    /** Borra la zona del mismo color conectada al punto (varita mágica). */
    fun wand(ix: Int, iy: Int, tolerance: Int) {
        if (ix !in 0 until work.width || iy !in 0 until work.height) return
        floodErase(listOf(ix to iy), tolerance)
    }

    /** Quita el fondo liso partiendo de todos los bordes de la imagen. */
    fun autoBackground(tolerance: Int) {
        val seeds = mutableListOf<Pair<Int, Int>>()
        val w = work.width; val h = work.height
        val step = max(1, min(w, h) / 40)
        for (x in 0 until w step step) { seeds += x to 0; seeds += x to h - 1 }
        for (y in 0 until h step step) { seeds += 0 to y; seeds += w - 1 to y }
        floodErase(seeds, tolerance)
    }

    private fun floodErase(seeds: List<Pair<Int, Int>>, tol: Int) {
        val w = work.width; val h = work.height
        val px = IntArray(w * h)
        work.getPixels(px, 0, w, 0, 0, w, h)
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var sp: Int
        for ((sx, sy) in seeds) {
            val si = sy * w + sx
            if (seen[si] || (px[si] ushr 24) == 0) continue
            val ref = px[si]
            sp = 0
            stack[sp++] = si
            seen[si] = true
            while (sp > 0) {
                val i = stack[--sp]
                val c = px[i]
                if ((c ushr 24) != 0 && !close(c, ref, tol)) continue
                px[i] = 0
                val x = i % w; val y = i / w
                if (x > 0 && !seen[i - 1]) { seen[i - 1] = true; stack[sp++] = i - 1 }
                if (x < w - 1 && !seen[i + 1]) { seen[i + 1] = true; stack[sp++] = i + 1 }
                if (y > 0 && !seen[i - w]) { seen[i - w] = true; stack[sp++] = i - w }
                if (y < h - 1 && !seen[i + w]) { seen[i + w] = true; stack[sp++] = i + w }
            }
        }
        work.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun close(a: Int, b: Int, tol: Int): Boolean {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return abs(dr) + abs(dg) + abs(db) <= tol * 3
    }

    // ---------- Dibujo (vista previa y exportación usan lo mismo) ----------

    fun drawContent(c: ACanvas, comicFont: Typeface?) {
        c.save(); c.concat(matrix())
        c.drawBitmap(work, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
        texts.forEach { t -> drawText(c, t, comicFont) }
    }

    fun drawText(c: ACanvas, t: TextItem, comicFont: Typeface?) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (t.comic) comicFont ?: Typeface.DEFAULT_BOLD else Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = t.size
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(p).apply {
            style = Paint.Style.STROKE; strokeWidth = t.size / 7; strokeJoin = Paint.Join.ROUND
            color = if (AColor.luminance(t.color) > 0.5f) AColor.BLACK else AColor.WHITE
        }
        p.color = t.color
        val lines = t.text.split("\n")
        lines.forEachIndexed { i, line ->
            val y = t.y + (i - (lines.size - 1) / 2f) * t.size * 1.05f + t.size / 3
            c.drawText(line, t.x, y, stroke)
            c.drawText(line, t.x, y, p)
        }
    }

    fun draw(c: ACanvas, comicFont: Typeface?) {
        if (outline > 0f) {
            val shadow = Paint().apply { colorFilter = PorterDuffColorFilter(AColor.argb(60, 0, 0, 0), PorterDuff.Mode.SRC_IN) }
            ring(c, outline, outline * 0.3f, outline * 0.5f, shadow, comicFont)
            val col = Paint().apply { colorFilter = PorterDuffColorFilter(outlineColor, PorterDuff.Mode.SRC_IN) }
            ring(c, outline, 0f, 0f, col, comicFont)
        }
        drawContent(c, comicFont)
    }

    private fun ring(c: ACanvas, r: Float, dx: Float, dy: Float, paint: Paint, font: Typeface?) {
        val steps = 12
        for (rr in listOf(r * 0.55f, r)) {
            for (i in 0 until steps) {
                val a = 2 * Math.PI * i / steps
                c.saveLayer(null, paint)
                c.translate(dx + (cos(a) * rr).toFloat(), dy + (sin(a) * rr).toFloat())
                drawContent(c, font)
                c.restore()
            }
        }
    }

    fun render(font: Typeface?): Bitmap {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        draw(ACanvas(out), font)
        return out
    }
}

fun loadBitmap(ctx: Context, uri: Uri, maxSide: Int = 1280): Bitmap {
    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
    return ImageDecoder.decodeBitmap(src) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.isMutableRequired = true
        val s = max(info.size.width, info.size.height)
        if (s > maxSide) {
            val k = maxSide.toFloat() / s
            d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    }.let { if (it.config != Bitmap.Config.ARGB_8888) it.copy(Bitmap.Config.ARGB_8888, true) else it }
}

@Composable
fun StaticEditorScreen(nav: Nav, packId: String, uri: Uri, animate: Boolean) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val scope = rememberCoroutineScope()
    val font = remember { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.bangers) }
    var doc by remember { mutableStateOf<StickerDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uri) {
        try {
            doc = withContext(Dispatchers.IO) { StickerDoc(loadBitmap(ctx, uri)) }
        } catch (e: Exception) {
            error = "No pude abrir esa imagen."
        }
    }
    var tick by remember { mutableIntStateOf(0) }
    var tool by remember { mutableStateOf(Tool.AI) }
    var brush by remember { mutableFloatStateOf(26f) }
    var tolerance by remember { mutableFloatStateOf(28f) }
    var lassoPts by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var editText by remember { mutableStateOf<TextItem?>(null) }
    var newTextAt by remember { mutableStateOf<Offset?>(null) }
    var step by remember { mutableIntStateOf(0) } // 0 = editar, 1 = efecto (animado)
    var emojiAsk by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // Resultado listo para guardar.
    var finalSticker by remember { mutableStateOf<Bitmap?>(null) }
    var effect by remember { mutableStateOf(Effect.BOUNCE) }
    var animBytes by remember { mutableStateOf<ByteArray?>(null) }

    Box(Modifier.fillMaxSize().background(Pop.Paper)) {
        Halftone(base = Pop.Paper, dot = Pop.Yellow)
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(if (step == 0) "Editar" else "Efecto", onBack = { if (step == 1) step = 0 else nav.back() })
            val d = doc
            if (d == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error!!, fontWeight = FontWeight.Bold) else CircularProgressIndicator(color = Pop.Ink)
                }
                return@Column
            }
            if (step == 0) {
                // Lienzo
                Box(
                    Modifier.padding(horizontal = 18.dp).fillMaxWidth().aspectRatio(1f)
                        .comic(Pop.White, corner = 16.dp, shadow = 6.dp).checker(14.dp),
                ) {
                    Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(tool) {
                                val k = { size.width / 512f }
                                when (tool) {
                                    Tool.AI -> detectTapGestures { o ->
                                        val q = d.toImage(o.x / k(), o.y / k())
                                        scope.launch {
                                            busy = true
                                            val ok = withContext(Dispatchers.Default) {
                                                try {
                                                    val m = Ai.objectMask(d.source, q[0], q[1]).toAlpha(d.source.width, d.source.height)
                                                    d.pushUndo(); d.applyMask(m, union = d.aiKept); m.recycle(); true
                                                } catch (e: Throwable) { false }
                                            }
                                            busy = false; tick++
                                            if (!ok) nav.say("La IA no ha podido con esta imagen")
                                        }
                                    }
                                    Tool.MOVE, Tool.BORDER -> detectTransformGestures { _, pan, zoom, rot ->
                                        d.offX += pan.x / k(); d.offY += pan.y / k()
                                        d.scale = (d.scale * zoom).coerceIn(0.05f, 20f)
                                        d.rotation += rot
                                        tick++
                                    }
                                    Tool.ERASE, Tool.RESTORE -> {
                                        var last: FloatArray? = null
                                        detectDragGestures(
                                            onDragStart = { o ->
                                                d.pushUndo()
                                                val q = d.toImage(o.x / k(), o.y / k())
                                                d.brush(q, q, brush, tool == Tool.RESTORE)
                                                last = q; cursor = o; tick++
                                            },
                                            onDragEnd = { last = null; cursor = null; tick++ },
                                            onDragCancel = { last = null; cursor = null },
                                        ) { change, _ ->
                                            val q = d.toImage(change.position.x / k(), change.position.y / k())
                                            d.brush(last ?: q, q, brush, tool == Tool.RESTORE)
                                            last = q; cursor = change.position; tick++
                                        }
                                    }
                                    Tool.LASSO -> detectDragGestures(
                                        onDragStart = { o -> lassoPts = listOf(Offset(o.x / k(), o.y / k())) },
                                        onDragEnd = {
                                            d.pushUndo(); d.lasso(lassoPts); lassoPts = emptyList(); tick++
                                        },
                                        onDragCancel = { lassoPts = emptyList() },
                                    ) { change, _ -> lassoPts = lassoPts + Offset(change.position.x / k(), change.position.y / k()) }
                                    Tool.WAND -> detectTapGestures { o ->
                                        val q = d.toImage(o.x / k(), o.y / k())
                                        scope.launch {
                                            busy = true
                                            withContext(Dispatchers.Default) { d.pushUndo(); d.wand(q[0].toInt(), q[1].toInt(), tolerance.toInt()) }
                                            busy = false; tick++
                                        }
                                    }
                                    Tool.TEXT -> {
                                        var dragging: TextItem? = null
                                        detectDragGestures(
                                            onDragStart = { o ->
                                                val x = o.x / k(); val y = o.y / k()
                                                dragging = d.texts.minByOrNull { hypot(it.x - x, it.y - y) }
                                                    ?.takeIf { hypot(it.x - x, it.y - y) < 120 }
                                            },
                                            onDragEnd = { dragging = null },
                                        ) { change, amount ->
                                            dragging?.let { it.x += amount.x / k(); it.y += amount.y / k(); tick++ }
                                            change.consume()
                                        }
                                    }
                                }
                            }
                            .pointerInput(tool, "tap") {
                                if (tool == Tool.TEXT) detectTapGestures { o ->
                                    val k = size.width / 512f
                                    val x = o.x / k; val y = o.y / k
                                    val hit = d.texts.minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { hypot(it.x - x, it.y - y) < 120 }
                                    if (hit != null) editText = hit else newTextAt = Offset(x, y)
                                }
                            },
                    ) {
                        val redraw = tick; if (redraw < 0) return@Canvas
                        val k = size.width / 512f
                        drawIntoCanvas { c ->
                            val nc = c.nativeCanvas
                            nc.save(); nc.scale(k, k)
                            d.draw(nc, font)
                            nc.restore()
                        }
                        if (lassoPts.size > 1) {
                            val path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(lassoPts[0].x * k, lassoPts[0].y * k)
                                lassoPts.drop(1).forEach { lineTo(it.x * k, it.y * k) }
                            }
                            drawPath(path, Pop.Ink, style = Stroke(4.dp.toPx()))
                            drawPath(path, Pop.Yellow, style = Stroke(2.dp.toPx()))
                        }
                        cursor?.let { drawCircle(Pop.Red, brush * k, it, style = Stroke(2.dp.toPx())) }
                    }
                    if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Pop.Red)
                }
                VSpace(14.dp)
                // Herramientas
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tool.entries.forEach { t -> ComicChip(t.label, tool == t, Pop.Yellow) { tool = t } }
                }
                VSpace(10.dp)
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                    when (tool) {
                        Tool.AI -> {
                            Hint("Toca a la persona, mascota u objeto que quieras quedarte. Toca más cosas para añadirlas. Luego repasa con Borrar o Recuperar.")
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ComicButton("🧍 Recortar persona", small = true, color = Pop.Sky) {
                                    scope.launch {
                                        busy = true
                                        val ok = withContext(Dispatchers.Default) {
                                            try {
                                                val m = Ai.personMask(d.source).toAlpha(d.source.width, d.source.height)
                                                d.pushUndo(); d.applyMask(m, union = false); m.recycle(); d.fitVisible(); true
                                            } catch (e: Throwable) { false }
                                        }
                                        busy = false; tick++
                                        nav.say(if (ok) "¡Recortado! Repasa los bordes si hace falta" else "No he encontrado a nadie")
                                    }
                                }
                                ComicButton("Encajar", small = true, color = Pop.White) { d.fitVisible(); tick++ }
                            }
                        }
                        Tool.MOVE -> Hint("Arrastra para mover, pellizca para hacer zoom y gira con dos dedos.")
                        Tool.ERASE, Tool.RESTORE -> {
                            Hint(if (tool == Tool.ERASE) "Pasa el dedo para borrar." else "Pasa el dedo para recuperar lo borrado.")
                            LabeledSlider("Pincel", brush, 6f..90f) { brush = it }
                        }
                        Tool.LASSO -> Hint("Dibuja con el dedo el contorno de lo que quieres conservar.")
                        Tool.WAND -> {
                            Hint("Toca un color para borrar esa zona. O quita el fondo liso de golpe:")
                            LabeledSlider("Tolerancia", tolerance, 5f..120f) { tolerance = it }
                            ComicButton("Quitar fondo", small = true, color = Pop.Sky) {
                                scope.launch {
                                    busy = true
                                    withContext(Dispatchers.Default) { d.pushUndo(); d.autoBackground(tolerance.toInt()) }
                                    busy = false; tick++
                                }
                            }
                        }
                        Tool.TEXT -> Hint("Toca el lienzo para añadir texto, toca un texto para editarlo y arrástralo para moverlo.")
                        Tool.BORDER -> {
                            LabeledSlider("Grosor del borde", d.outline, 0f..28f) { d.outline = it; tick++ }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(AColor.WHITE, AColor.BLACK, Pop.Yellow.toArgb(), Pop.Pink.toArgb(), Pop.Sky.toArgb()).forEach { col ->
                                    Box(
                                        Modifier.size(38.dp).clip(CircleShape).background(Color(col))
                                            .border(if (d.outlineColor == col) 4.dp else 2.dp, Pop.Ink, CircleShape)
                                            .clickable { d.outlineColor = col; tick++ },
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ComicButton("Deshacer", Modifier.weight(1f), color = Pop.White, enabled = d.canUndo() || tick < 0) {
                        d.undo(); tick++
                    }
                    ComicButton(if (animate) "Siguiente" else "¡Listo!", Modifier.weight(1f), color = Pop.Red, textColor = Pop.White) {
                        finalSticker = d.render(font)
                        if (animate) { step = 1; animBytes = null } else emojiAsk = true
                    }
                }
            } else {
                // Paso de efecto (pack animado)
                val base = finalSticker!!
                LaunchedEffect(effect) {
                    animBytes = null
                    animBytes = withContext(Dispatchers.Default) {
                        Encode.animated(effect.durationMs, 15, { t -> effect.frame(base, t.toFloat() / effect.durationMs) }).bytes
                    }
                }
                Box(
                    Modifier.padding(horizontal = 18.dp).fillMaxWidth().aspectRatio(1f)
                        .comic(Pop.White, corner = 16.dp, shadow = 6.dp).checker(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (animBytes == null) CircularProgressIndicator(color = Pop.Ink)
                    else AnimatedSticker(animBytes, Modifier.fillMaxSize())
                }
                VSpace(14.dp)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    Effect.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                            row.forEach { e -> ComicChip("${e.emoji} ${e.label}", effect == e, Pop.Pink) { effect = e } }
                        }
                    }
                    animBytes?.let { Text("${it.size / 1024} KB de 500", fontSize = 12.sp, color = Pop.Muted) }
                }
                Row(Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(16.dp)) {
                    ComicButton("¡Listo!", Modifier.fillMaxWidth(), color = Pop.Red, textColor = Pop.White, enabled = animBytes != null) {
                        emojiAsk = true
                    }
                }
            }
        }
    }

    if (newTextAt != null) TextItemDialog(null, { newTextAt = null }, onDelete = {}) { txt, size, color, comic ->
        val at = newTextAt!!
        doc?.texts?.add(TextItem(txt, at.x, at.y, size, color, comic))
        newTextAt = null; tick++
    }
    editText?.let { t ->
        TextItemDialog(t, { editText = null }, onDelete = { doc?.texts?.remove(t); editText = null; tick++ }) { txt, size, color, comic ->
            t.text = txt; t.size = size; t.color = color; t.comic = comic
            editText = null; tick++
        }
    }

    if (emojiAsk) EmojiPickerDialog(listOf("😀"), { emojiAsk = false }) { emojis ->
        emojiAsk = false
        val bmp = finalSticker ?: return@EmojiPickerDialog
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.Default) {
                val webp = if (animate) animBytes!! else Encode.staticSticker(bmp)
                store.addSticker(packId, webp, emojis, Encode.tray(bmp))
            }
            busy = false
            nav.say(if (ok) "¡Pegado!" else "El pack está lleno")
            nav.back()
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Pop.Ink, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text("$label: ${value.toInt()}", fontWeight = FontWeight.Black, fontSize = 13.sp)
        Slider(
            value, onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Pop.Red, activeTrackColor = Pop.Ink, inactiveTrackColor = Pop.Ink.copy(alpha = 0.2f)),
        )
    }
}

val TEXT_COLORS = listOf(AColor.WHITE, AColor.BLACK, 0xFFFFD23F.toInt(), 0xFFE8364F.toInt(), 0xFF1D4ED8.toInt(), 0xFF2EC4B6.toInt(), 0xFFFF5DA2.toInt())

@Composable
fun TextItemDialog(
    item: TextItem?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onOk: (String, Float, Int, Boolean) -> Unit,
) {
    var text by remember { mutableStateOf(item?.text ?: "") }
    var size by remember { mutableFloatStateOf(item?.size ?: 72f) }
    var color by remember { mutableIntStateOf(item?.color ?: AColor.WHITE) }
    var comic by remember { mutableStateOf(item?.comic ?: true) }
    ComicDialog(if (item == null) "Texto" else "Editar texto", onDismiss) {
        ComicField(text, { text = it.take(40) }, "¡Escribe algo!")
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComicChip("CÓMIC", comic, Pop.Yellow) { comic = true }
            ComicChip("Normal", !comic, Pop.Yellow) { comic = false }
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TEXT_COLORS.forEach { c ->
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                        .border(if (c == color) 4.dp else 2.dp, Pop.Ink, CircleShape).clickable { color = c },
                )
            }
        }
        LabeledSlider("Tamaño", size, 28f..160f) { size = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            if (item != null) ComicButton("Quitar", color = Pop.White, small = true, onClick = onDelete)
            ComicButton("Vale", color = Pop.Yellow, small = true, enabled = text.isNotBlank()) { onOk(text.trim(), size, color, comic) }
        }
    }
}
