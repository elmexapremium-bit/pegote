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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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

class TextItem(var text: String, var x: Float, var y: Float, var size: Float, var color: Int, var font: Int, var rot: Float = 0f)

/** Estado del editor: imagen, borrados, posición y textos, en coordenadas del sticker (512). */
class StickerDoc(val source: Bitmap, private val fontOf: (Int) -> Typeface) {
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

    private val redo = ArrayDeque<Bitmap>()

    fun pushUndo() {
        while (redo.isNotEmpty()) redo.pop().recycle()
        undo.push(work.copy(Bitmap.Config.ARGB_8888, true))
        trimUndo()
    }

    // Cada paso guarda la imagen entera: con fotos grandes, 6 pasos ya son bastante memoria.
    private fun trimUndo() { while (undo.size > 6) undo.removeLast().recycle() }

    /** Sustituye la imagen de trabajo por una ya calculada (guardando la anterior para deshacer). */
    fun replaceWork(b: Bitmap) {
        while (redo.isNotEmpty()) redo.pop().recycle()
        undo.push(work); work = b; trimUndo()
    }

    /** Anula el trazo recién empezado (al poner el segundo dedo) sin ensuciar "rehacer". */
    fun cancelStroke() { if (undo.isNotEmpty()) { work.recycle(); work = undo.pop() } }

    fun canUndo() = undo.isNotEmpty()
    fun undo() { if (undo.isNotEmpty()) { redo.push(work); work = undo.pop() } }
    fun canRedo() = redo.isNotEmpty()
    fun redo() { if (redo.isNotEmpty()) { undo.push(work); work = redo.pop() } }

    /** Deja la imagen original entera (como "Seleccionar todo"). */
    fun resetCut() { pushUndo(); work.recycle(); work = source.copy(Bitmap.Config.ARGB_8888, true); aiKept = false }

    /** Recorta con una forma dada en coordenadas del sticker (cuadrado, círculo…). */
    fun clipSticker(path: APath) {
        val inv = Matrix(); matrix().invert(inv)
        val p = APath(path); p.transform(inv)
        pushUndo()
        val out = Bitmap.createBitmap(work.width, work.height, Bitmap.Config.ARGB_8888)
        val c = ACanvas(out); c.clipPath(p); c.drawBitmap(work, 0f, 0f, null)
        work.recycle(); work = out
    }

    fun centre() { rotation = 0f; offX = 0f; offY = 0f; scale = min(480f / source.width, 480f / source.height) }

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

    /**
     * Varita mágica: devuelve una copia con la zona del mismo color borrada (o null si el punto está fuera).
     * Se calcula sobre una copia en segundo plano; la imagen visible no se toca hasta aplicar el resultado.
     */
    fun wandResult(ix: Int, iy: Int, tolerance: Int): Bitmap? {
        if (ix !in 0 until work.width || iy !in 0 until work.height) return null
        return floodErase(listOf(ix to iy), tolerance)
    }

    /** Quita el fondo liso partiendo de todos los bordes de la imagen. */
    fun autoBackgroundResult(tolerance: Int): Bitmap {
        val seeds = mutableListOf<Pair<Int, Int>>()
        val w = work.width; val h = work.height
        val step = max(1, min(w, h) / 40)
        for (x in 0 until w step step) { seeds += x to 0; seeds += x to h - 1 }
        for (y in 0 until h step step) { seeds += 0 to y; seeds += w - 1 to y }
        return floodErase(seeds, tolerance)
    }

    private fun floodErase(seeds: List<Pair<Int, Int>>, tol: Int): Bitmap {
        val src = work
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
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
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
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
            typeface = fontOf(t.font)
            textSize = t.size
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(p).apply {
            style = Paint.Style.STROKE; strokeWidth = t.size / 7; strokeJoin = Paint.Join.ROUND
            color = if (AColor.luminance(t.color) > 0.5f) AColor.BLACK else AColor.WHITE
        }
        p.color = t.color
        val lines = t.text.split("\n")
        c.save(); c.rotate(t.rot, t.x, t.y)
        lines.forEachIndexed { i, line ->
            val y = t.y + (i - (lines.size - 1) / 2f) * t.size * 1.05f + t.size / 3
            if (t.font != Fonts.EMOJI) c.drawText(line, t.x, y, stroke)
            c.drawText(line, t.x, y, p)
        }
        c.restore()
    }

    fun draw(c: ACanvas, comicFont: Typeface?, withOutline: Boolean = true) {
        if (outline > 0f && withOutline) {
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
fun StaticEditorScreen(nav: Nav, packId: String, uri: Uri?, animate: Boolean, replace: String? = null) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val scope = rememberCoroutineScope()
    val font = remember { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.bangers) }
    var doc by remember { mutableStateOf<StickerDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var tool by remember { mutableStateOf(Tool.AI) }
    var brush by remember { mutableFloatStateOf(26f) }
    var tolerance by remember { mutableFloatStateOf(28f) }
    var lassoPts by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var cursor by remember { mutableStateOf<Offset?>(null) } // en coordenadas del sticker
    var vZoom by remember { mutableFloatStateOf(1f) }
    var vPan by remember { mutableStateOf(Offset.Zero) }
    var canvasPx by remember { mutableIntStateOf(1) }
    var confirmExit by remember { mutableStateOf(false) }
    var editText by remember { mutableStateOf<TextItem?>(null) }
    var newTextAt by remember { mutableStateOf<Offset?>(null) }
    var step by remember { mutableIntStateOf(0) } // 0 = editar, 1 = efecto (animado)
    var emojiAsk by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // Resultado listo para guardar.
    var finalSticker by remember { mutableStateOf<Bitmap?>(null) }
    var effect by remember { mutableStateOf(Effect.BOUNCE) }
    var animBytes by remember { mutableStateOf<ByteArray?>(null) }
    var offsetDp by remember { mutableFloatStateOf(0f) }
    var addEmoji by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try {
            doc = withContext(Dispatchers.IO) {
                val src = if (uri == null) Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888) else loadBitmap(ctx, uri)
                StickerDoc(src) { Fonts.typeface(ctx, it) }.also { if (uri == null) it.scale = 1f }
            }
            if (uri == null) { tool = Tool.TEXT; newTextAt = Offset(256f, 256f) }
        } catch (e: Exception) {
            error = "No pude abrir esa imagen."
        }
    }

    fun saveNow(emojis: List<String>?) {
        val bmp = finalSticker ?: return
        val anim = animBytes
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.Default) {
                val webp = if (animate) anim ?: return@withContext false else Encode.staticSticker(bmp)
                if (replace != null) { store.replaceSticker(packId, replace, webp); true }
                else store.addSticker(packId, webp, emojis ?: listOf("😀"), Encode.tray(bmp))
            }
            busy = false
            nav.say(if (!ok) "El pack está lleno" else if (replace != null) "Sticker actualizado" else "¡Pegado!")
            nav.back()
        }
    }

    // Salir sin guardar pide confirmación si ya se ha tocado algo.
    val dirty = tick > 0 || (doc?.texts?.isNotEmpty() == true)
    fun goBack() { if (step == 1) step = 0 else if (dirty) confirmExit = true else nav.back() }
    androidx.activity.compose.BackHandler(enabled = step == 1 || dirty) { goBack() }

    Box(Modifier.fillMaxSize().background(Pop.Paper)) {
        Halftone(base = Pop.Paper, dot = Pop.Yellow)
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(if (step == 0) "Editar" else "Efecto", onBack = { goBack() })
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
                        Modifier.fillMaxSize().clipToBounds().onSizeChanged { canvasPx = it.width }
                            .pointerInput(tool) {
                                val k = { size.width / 512f }
                                // Pantalla → coordenadas del sticker (teniendo en cuenta el zoom de la vista).
                                val off = if (tool == Tool.ERASE || tool == Tool.RESTORE) offsetDp * density else 0f
                                fun st(p: Offset) = Offset((p.x - vPan.x) / vZoom / k(), (p.y - off - vPan.y) / vZoom / k())
                                if (tool == Tool.MOVE || tool == Tool.BORDER) {
                                    detectTransformGestures { _, pan, zoom, rot ->
                                        d.offX += pan.x / k() / vZoom; d.offY += pan.y / k() / vZoom
                                        d.scale = (d.scale * zoom).coerceIn(0.05f, 20f)
                                        d.rotation += rot
                                        tick++
                                    }
                                    return@pointerInput
                                }
                                // Un dedo dibuja/toca; dos dedos hacen zoom y mueven la vista.
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val t0 = System.currentTimeMillis()
                                    var multi = false
                                    var moved = 0f
                                    var lastS = st(down.position)
                                    var lastImg = d.toImage(lastS.x, lastS.y)
                                    var dragging: TextItem? = null
                                    when (tool) {
                                        Tool.ERASE, Tool.RESTORE -> {
                                            d.pushUndo(); d.brush(lastImg, lastImg, brush / vZoom, tool == Tool.RESTORE)
                                            cursor = lastS; tick++
                                        }
                                        Tool.LASSO -> { lassoPts = listOf(lastS); cursor = lastS }
                                        Tool.TEXT -> dragging = d.texts.minByOrNull { hypot(it.x - lastS.x, it.y - lastS.y) }
                                            ?.takeIf { hypot(it.x - lastS.x, it.y - lastS.y) < 120 / vZoom }
                                        else -> Unit
                                    }
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        if (pressed.size >= 2) {
                                            if (!multi) {
                                                multi = true
                                                // El trazo empezado con el primer dedo se anula.
                                                if (tool == Tool.ERASE || tool == Tool.RESTORE) d.cancelStroke()
                                                lassoPts = emptyList(); cursor = null; tick++
                                            }
                                            val z = ev.calculateZoom()
                                            val pan = ev.calculatePan()
                                            val c = ev.calculateCentroid()
                                            val nz = (vZoom * z).coerceIn(1f, 10f)
                                            var np = c - (c - vPan) * (nz / vZoom) + pan
                                            val w = size.width.toFloat()
                                            np = Offset(np.x.coerceIn(w * (1 - nz), 0f), np.y.coerceIn(w * (1 - nz), 0f))
                                            vZoom = nz; vPan = np
                                            ev.changes.forEach { it.consume() }
                                        } else if (!multi) {
                                            val ch = pressed[0]
                                            val s = st(ch.position)
                                            moved += (ch.position - ch.previousPosition).getDistance()
                                            when (tool) {
                                                Tool.ERASE, Tool.RESTORE -> {
                                                    val q = d.toImage(s.x, s.y)
                                                    d.brush(lastImg, q, brush / vZoom, tool == Tool.RESTORE)
                                                    lastImg = q; cursor = s; tick++
                                                }
                                                Tool.LASSO -> { lassoPts = lassoPts + s; cursor = s }
                                                Tool.TEXT -> dragging?.let { it.x += s.x - lastS.x; it.y += s.y - lastS.y; tick++ }
                                                else -> Unit
                                            }
                                            lastS = s
                                            ch.consume()
                                        }
                                    }
                                    cursor = null
                                    if (multi) { tick++; return@awaitEachGesture }
                                    val tap = moved < 12f && System.currentTimeMillis() - t0 < 500
                                    when (tool) {
                                        Tool.LASSO -> {
                                            if (lassoPts.size > 5) { d.pushUndo(); d.lasso(lassoPts) }
                                            lassoPts = emptyList()
                                        }
                                        Tool.AI -> if (tap) {
                                            val q = d.toImage(lastS.x, lastS.y)
                                            scope.launch {
                                                busy = true
                                                val m = withContext(Dispatchers.Default) {
                                                    try {
                                                        Ai.objectMask(d.source, q[0], q[1]).toAlpha(d.source.width, d.source.height)
                                                    } catch (e: Throwable) { null }
                                                }
                                                // Se aplica en el hilo principal: nunca mientras se está dibujando la imagen.
                                                if (m != null) { d.pushUndo(); d.applyMask(m, union = d.aiKept); m.recycle() }
                                                busy = false; tick++
                                                if (m == null) nav.say("La IA no ha podido con esta imagen")
                                            }
                                        }
                                        Tool.WAND -> if (tap) {
                                            val q = d.toImage(lastS.x, lastS.y)
                                            scope.launch {
                                                busy = true
                                                val r = withContext(Dispatchers.Default) { d.wandResult(q[0].toInt(), q[1].toInt(), tolerance.toInt()) }
                                                if (r != null) d.replaceWork(r)
                                                busy = false; tick++
                                            }
                                        }
                                        Tool.TEXT -> if (tap) {
                                            val hit = d.texts.minByOrNull { hypot(it.x - lastS.x, it.y - lastS.y) }
                                                ?.takeIf { hypot(it.x - lastS.x, it.y - lastS.y) < 120 / vZoom }
                                            if (hit != null) editText = hit else newTextAt = lastS
                                        }
                                        else -> Unit
                                    }
                                    tick++
                                }
                            },
                    ) {
                        val redraw = tick; if (redraw < 0) return@Canvas
                        val k = size.width / 512f
                        val lineW = 2.dp.toPx()
                        // Escena en coordenadas del sticker, con la escala total indicada.
                        fun scene(nc: android.graphics.Canvas, total: Float) {
                            // Mientras el dedo dibuja se omite el borde: es lo más costoso y así va fluido.
                            d.draw(nc, font, withOutline = cursor == null && lassoPts.isEmpty())
                            if (lassoPts.size > 1) {
                                val path = APath().apply {
                                    moveTo(lassoPts[0].x, lassoPts[0].y)
                                    lassoPts.drop(1).forEach { lineTo(it.x, it.y) }
                                }
                                val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
                                pp.color = AColor.BLACK; pp.strokeWidth = 2 * lineW / total; nc.drawPath(path, pp)
                                pp.color = Pop.Yellow.toArgb(); pp.strokeWidth = lineW / total; nc.drawPath(path, pp)
                            }
                            cursor?.let { cpos ->
                                if (tool == Tool.ERASE || tool == Tool.RESTORE) {
                                    val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        style = Paint.Style.STROKE; color = Pop.Red.toArgb(); strokeWidth = lineW / total
                                    }
                                    nc.drawCircle(cpos.x, cpos.y, brush / vZoom, pp)
                                }
                            }
                        }
                        drawIntoCanvas { c ->
                            val nc = c.nativeCanvas
                            nc.save(); nc.translate(vPan.x, vPan.y); nc.scale(vZoom * k, vZoom * k)
                            scene(nc, vZoom * k)
                            nc.restore()
                            // Lupa: amplía la zona bajo el dedo para recortar con precisión.
                            cursor?.let { cpos ->
                                val r = size.width * 0.17f
                                val fingerX = vPan.x + cpos.x * vZoom * k
                                val cx = if (fingerX < size.width / 2) size.width - r - 12f else r + 12f
                                val cy = r + 12f
                                val mag = vZoom * k * 2.2f
                                val clip = APath().apply { addCircle(cx, cy, r, APath.Direction.CW) }
                                nc.save(); nc.clipPath(clip)
                                nc.drawColor(AColor.WHITE)
                                nc.translate(cx, cy); nc.scale(mag, mag); nc.translate(-cpos.x, -cpos.y)
                                scene(nc, mag)
                                nc.restore()
                                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * lineW / 2; color = AColor.BLACK }
                                nc.drawCircle(cx, cy, r, ring)
                                ring.strokeWidth = lineW / 2
                                nc.drawLine(cx - 8, cy, cx + 8, cy, ring); nc.drawLine(cx, cy - 8, cx, cy + 8, ring)
                            }
                        }
                    }
                    // Controles de zoom de la vista
                    Column(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Zoom hacia el centro de lo que se está viendo.
                        fun zoomTo(nz: Float) {
                            val w = canvasPx.toFloat()
                            val c = Offset(w / 2, w / 2)
                            val np = c - (c - vPan) * (nz / vZoom)
                            vPan = if (nz <= 1f) Offset.Zero else Offset(np.x.coerceIn(w * (1 - nz), 0f), np.y.coerceIn(w * (1 - nz), 0f))
                            vZoom = nz
                        }
                        ZoomBtn("+") { zoomTo((vZoom * 1.5f).coerceAtMost(10f)) }
                        ZoomBtn("−") { zoomTo((vZoom / 1.5f).coerceAtLeast(1f)) }
                        if (vZoom > 1f) ZoomBtn("1:1") { vZoom = 1f; vPan = Offset.Zero }
                    }
                    if (vZoom > 1f) Box(
                        Modifier.align(Alignment.TopStart).padding(8.dp).comic(Pop.Yellow, corner = 6.dp, shadow = 2.dp, border = 2.dp)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) { Text("×${"%.1f".format(vZoom)}", fontWeight = FontWeight.Black, fontSize = 12.sp) }
                    if (busy) Box(
                        // Mientras la IA o la varita trabajan, el lienzo no acepta toques.
                        Modifier.matchParentSize().background(Color.White.copy(alpha = 0.35f)).pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown()
                                do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(color = Pop.Red) }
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
                                    if (!busy) scope.launch {
                                        busy = true
                                        val m = withContext(Dispatchers.Default) {
                                            try { Ai.personMask(d.source).toAlpha(d.source.width, d.source.height) } catch (e: Throwable) { null }
                                        }
                                        if (m != null) { d.pushUndo(); d.applyMask(m, union = false); m.recycle(); d.fitVisible() }
                                        busy = false; tick++
                                        nav.say(if (m != null) "¡Recortado! Repasa los bordes si hace falta" else "No he encontrado a nadie")
                                    }
                                }
                                ComicButton("Encajar", small = true, color = Pop.White) { d.fitVisible(); tick++ }
                            }
                        }
                        Tool.MOVE -> {
                            Hint("Arrastra para mover, pellizca para agrandar la imagen y gira con dos dedos.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ComicButton("↻ 90°", small = true, color = Pop.White) { d.rotation = ((d.rotation / 90f).toInt() + 1) * 90f; tick++ }
                                ComicButton("Centrar", small = true, color = Pop.White) { d.centre(); tick++ }
                            }
                        }
                        Tool.ERASE, Tool.RESTORE -> {
                            Hint((if (tool == Tool.ERASE) "Pasa el dedo para borrar." else "Pasa el dedo para recuperar lo borrado.") + " Con dos dedos haces zoom; la lupa te enseña lo que hay bajo el dedo.")
                            LabeledSlider("Pincel", brush, 6f..90f) { brush = it }
                            LabeledSlider("Desplazamiento (el punto va por encima del dedo)", offsetDp, 0f..120f) { offsetDp = it }
                        }
                        Tool.LASSO -> {
                            Hint("Dibuja con el dedo el contorno de lo que quieres conservar. Pellizca con dos dedos para acercarte.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ComicButton("⬛ Cuadrado", small = true, color = Pop.White) {
                                    d.clipSticker(APath().apply { addRoundRect(RectF(16f, 16f, 496f, 496f), 36f, 36f, APath.Direction.CW) }); tick++
                                }
                                ComicButton("⚪ Círculo", small = true, color = Pop.White) {
                                    d.clipSticker(APath().apply { addCircle(256f, 256f, 240f, APath.Direction.CW) }); tick++
                                }
                                ComicButton("Todo", small = true, color = Pop.Yellow) { d.resetCut(); tick++ }
                            }
                        }
                        Tool.WAND -> {
                            Hint("Toca un color para borrar esa zona. O quita el fondo liso de golpe:")
                            LabeledSlider("Tolerancia", tolerance, 5f..120f) { tolerance = it }
                            ComicButton("Quitar fondo", small = true, color = Pop.Sky) {
                                if (!busy) scope.launch {
                                    busy = true
                                    val r = withContext(Dispatchers.Default) { d.autoBackgroundResult(tolerance.toInt()) }
                                    d.replaceWork(r)
                                    busy = false; tick++
                                }
                            }
                        }
                        Tool.TEXT -> {
                            Hint("Toca el lienzo para añadir texto o un emoji; toca uno para editarlo y arrástralo para moverlo.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ComicButton("Aa Texto", small = true, color = Pop.Yellow) { newTextAt = Offset(256f, 256f) }
                                ComicButton("😀 Emoji", small = true, color = Pop.White) { addEmoji = true }
                            }
                        }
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
                    ComicButton("↶", color = Pop.White, enabled = !busy && (d.canUndo() || tick < 0)) { d.undo(); tick++ }
                    ComicButton("↷", color = Pop.White, enabled = !busy && (d.canRedo() || tick < 0)) { d.redo(); tick++ }
                    ComicButton(if (animate) "Siguiente" else "¡Listo!", Modifier.weight(1f), color = Pop.Red, textColor = Pop.White, enabled = !busy) {
                        finalSticker = d.render(font)
                        if (animate) { step = 1; animBytes = null }
                        else if (replace != null) saveNow(null)
                        else emojiAsk = true
                    }
                }
            } else {
                // Paso de efecto (pack animado)
                val base = finalSticker!!
                LaunchedEffect(effect) {
                    animBytes = null
                    animBytes = withContext(Dispatchers.Default) {
                        try {
                            Encode.animated(effect.durationMs, 15, { t -> effect.frame(base, t.toFloat() / effect.durationMs) }).bytes
                        } catch (e: Exception) {
                            null
                        }
                    }
                    if (animBytes == null) nav.say("Este efecto no ha salido; prueba con otro")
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

    if (newTextAt != null) TextItemDialog(null, { newTextAt = null }, onDelete = {}) { txt, size, color, font, rot ->
        val at = newTextAt!!
        doc?.texts?.add(TextItem(txt, at.x, at.y, size, color, font, rot))
        newTextAt = null; tick++
    }
    editText?.let { t ->
        TextItemDialog(t, { editText = null }, onDelete = { doc?.texts?.remove(t); editText = null; tick++ }) { txt, size, color, font, rot ->
            t.text = txt; t.size = size; t.color = color; t.font = font; t.rot = rot
            editText = null; tick++
        }
    }

    if (confirmExit) ConfirmDialog("¿Salir sin guardar?", "Perderás los cambios de este sticker.", "Salir", { confirmExit = false }) {
        confirmExit = false; nav.back()
    }
    if (addEmoji) EmojiPickerDialog(emptyList(), { addEmoji = false }) { list ->
        addEmoji = false
        list.forEachIndexed { i, e -> doc?.texts?.add(TextItem(e, 256f + i * 60f - (list.size - 1) * 30f, 256f, 150f, AColor.BLACK, Fonts.EMOJI)) }
        tick++
    }
    if (emojiAsk) EmojiPickerDialog(listOf("😀"), { emojiAsk = false }) { emojis ->
        emojiAsk = false
        saveNow(emojis)
    }
}

@Composable
private fun ZoomBtn(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).comic(Pop.White, corner = 18.dp, shadow = 2.dp, border = 2.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontWeight = FontWeight.Black, fontSize = if (label.length > 1) 11.sp else 18.sp) }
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
    onOk: (String, Float, Int, Int, Float) -> Unit,
) {
    val emoji = item?.font == Fonts.EMOJI
    var text by remember { mutableStateOf(item?.text ?: "") }
    var size by remember { mutableFloatStateOf(item?.size ?: 72f) }
    var color by remember { mutableIntStateOf(item?.color ?: AColor.WHITE) }
    var font by remember { mutableIntStateOf(item?.font ?: 0) }
    var rot by remember { mutableFloatStateOf(item?.rot ?: 0f) }
    ComicDialog(if (emoji) "Emoji" else if (item == null) "Texto" else "Editar texto", onDismiss) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            if (!emoji) {
                ComicField(text, { text = it.take(40) }, "¡Escribe algo!")
                VSpace(10.dp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fonts.all.forEachIndexed { i, f ->
                        Box(
                            Modifier.comic(if (font == i) Pop.Yellow else Pop.White, corner = 10.dp, shadow = if (font == i) 3.dp else 1.dp, border = 2.dp)
                                .clickable { font = i }.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) { Text(f.name, fontFamily = f.family, fontSize = 17.sp, color = Pop.Ink) }
                    }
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
            }
            LabeledSlider("Tamaño", size, 28f..260f) { size = it }
            LabeledSlider("Giro", rot, -180f..180f) { rot = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                if (item != null) ComicButton("Quitar", color = Pop.White, small = true, onClick = onDelete)
                ComicButton("Vale", color = Pop.Yellow, small = true, enabled = text.isNotBlank()) {
                    onOk(text.trim(), size, color, if (emoji) Fonts.EMOJI else font, rot)
                }
            }
        }
    }
}
