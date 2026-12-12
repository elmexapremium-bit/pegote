package com.pegote.app.ui

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pegote.app.Nav
import com.pegote.app.data.Store
import com.pegote.app.media.Caption
import com.pegote.app.media.Compose512
import com.pegote.app.media.Encode
import com.pegote.app.media.Fit
import com.pegote.app.media.FrameSource
import com.pegote.app.media.GifSource
import com.pegote.app.media.Layout
import com.pegote.app.media.Limits
import com.pegote.app.media.VideoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

val BG_CHOICES = listOf(
    AColor.TRANSPARENT to "Sin fondo",
    AColor.WHITE to "Blanco",
    AColor.BLACK to "Negro",
    0xFFFFD23F.toInt() to "Amarillo",
    0xFFFF5DA2.toInt() to "Rosa",
)

@Composable
fun AnimEditorScreen(nav: Nav, packId: String, uri: Uri, gif: Boolean) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<FrameSource?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uri) {
        try {
            source = withContext(Dispatchers.IO) { if (gif) GifSource(ctx, uri) else VideoSource(ctx, uri) }
        } catch (e: Exception) {
            error = "No pude abrir ese archivo."
        }
    }
    DisposableEffect(Unit) { onDispose { source?.release() } }

    var start by remember { mutableFloatStateOf(0f) }
    var end by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(10) }
    var speed by remember { mutableFloatStateOf(1f) }
    var layout by remember { mutableStateOf(Layout()) }
    var captionEdit by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var result by remember { mutableStateOf<ByteArray?>(null) }
    var emojiAsk by remember { mutableStateOf(false) }

    var confirmExit by remember { mutableStateOf(false) }
    // Si ya hay un sticker generado sin guardar, salir pide confirmación.
    fun goBack() { if (result != null) confirmExit = true else nav.back() }
    androidx.activity.compose.BackHandler(enabled = result != null) { goBack() }

    val src = source
    LaunchedEffect(src) {
        if (src != null) { start = 0f; end = min(src.durationMs, 3000).toFloat() }
    }
    LaunchedEffect(src, start, layout) {
        val s = src ?: return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            val f = s.frameAt(start.toInt())
            Compose512.draw(f, layout).also { if (f != null) f.recycle() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Halftone(base = Pop.Pink, dot = Pop.Ink.copy(alpha = 0.10f))
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(if (gif) "Desde GIF" else "Desde vídeo", onBack = { goBack() })
            if (src == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error!!, fontWeight = FontWeight.Bold) else CircularProgressIndicator(color = Pop.Ink)
                }
                return@Column
            }
            Box(
                Modifier.padding(horizontal = 40.dp).fillMaxWidth().aspectRatio(1f)
                    .comic(Pop.White, corner = 16.dp, shadow = 6.dp).checker(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    result != null -> AnimatedSticker(result, Modifier.fillMaxSize())
                    preview != null -> Image(preview!!.asImageBitmap(), null, Modifier.fillMaxSize())
                }
                progress?.let {
                    Column(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.8f)), Arrangement.Center, Alignment.CenterHorizontally) {
                        ComicTitle("¡Cocinando!", size = 26.sp, fill = Pop.Yellow)
                        VSpace(10.dp)
                        LinearProgressIndicator({ it }, Modifier.padding(horizontal = 30.dp).fillMaxWidth(), color = Pop.Red, trackColor = Pop.Ink.copy(alpha = 0.15f))
                    }
                }
            }
            result?.let {
                Text(
                    "${it.size / 1024} KB · límite ${Limits.ANIMATED_MAX / 1024} KB", Modifier.fillMaxWidth().padding(top = 8.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            VSpace(10.dp)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                val maxWin = Limits.ANIMATED_MAX_MS.toFloat()
                SectionLabel("Tramo: ${"%.1f".format(start / 1000)}s – ${"%.1f".format(end / 1000)}s")
                RangeSlider(
                    value = start..end,
                    onValueChange = { r ->
                        var a = r.start; var b = r.endInclusive
                        if (b - a > maxWin) { if (a != start) b = a + maxWin else a = b - maxWin }
                        if (b - a < 300) b = (a + 300).coerceAtMost(src.durationMs.toFloat())
                        start = a; end = b; result = null
                    },
                    valueRange = 0f..src.durationMs.toFloat().coerceAtLeast(300f),
                    colors = SliderDefaults.colors(thumbColor = Pop.Red, activeTrackColor = Pop.Ink, inactiveTrackColor = Pop.Ink.copy(alpha = 0.2f)),
                )
                Text("Máximo 10 s. Cuanto más corto, más nítido.", fontSize = 12.sp, color = Pop.Ink)
                VSpace(10.dp)
                SectionLabel("Velocidad")
                ChipRow(listOf(0.5f to "×0,5", 1f to "×1", 1.5f to "×1,5", 2f to "×2"), speed) { speed = it; result = null }
                SectionLabel("Fluidez")
                ChipRow(listOf(8 to "8 fps", 10 to "10 fps", 12 to "12 fps", 15 to "15 fps"), fps) { fps = it; result = null }
                SectionLabel("Recorte con IA")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)) {
                    ComicChip("🤖 Solo la persona", layout.cutPerson, Pop.Sky) {
                        layout = layout.copy(cutPerson = !layout.cutPerson, background = AColor.TRANSPARENT); result = null
                    }
                    if (layout.cutPerson) ComicChip("Borde blanco", layout.outline, Pop.Yellow) {
                        layout = layout.copy(outline = !layout.outline); result = null
                    }
                }
                Text("Quita el fondo en cada fotograma: cara y cuerpo, aunque salgan a medias. Tarda un poco más.", fontSize = 12.sp, color = Pop.Ink)
                VSpace(10.dp)
                SectionLabel("Encuadre")
                ChipRow(Fit.entries.map { it to it.label }, layout.fit) { layout = layout.copy(fit = it); result = null }
                SectionLabel("Fondo")
                ChipRow(BG_CHOICES, layout.background) { layout = layout.copy(background = it); result = null }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    ComicChip("Esquinas redondas", layout.round, Pop.Yellow) { layout = layout.copy(round = !layout.round); result = null }
                }
                SectionLabel("Texto")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ComicButton(if (layout.caption.isBlank()) "Añadir texto" else "\"${layout.caption}\"", small = true, color = Pop.White) { captionEdit = true }
                    if (layout.caption.isNotBlank()) {
                        Caption.entries.forEach { c -> ComicChip(c.label, layout.captionPos == c, Pop.Yellow) { layout = layout.copy(captionPos = c); result = null } }
                    }
                }
                if (layout.caption.isNotBlank()) {
                    VSpace(8.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TEXT_COLORS.forEach { c ->
                            Box(
                                Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                                    .border(if (c == layout.captionColor) 4.dp else 2.dp, Pop.Ink, CircleShape)
                                    .clickable { layout = layout.copy(captionColor = c); result = null },
                            )
                        }
                    }
                }
                VSpace(16.dp)
            }
            Row(
                Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ComicButton("Generar", Modifier.weight(1f), color = Pop.Yellow, enabled = progress == null) {
                    scope.launch {
                        progress = 0f
                        result = null
                        val outDur = ((end - start) / speed).toInt()
                        val lay = layout
                        val s0 = start
                        val sp = speed
                        result = try {
                            withContext(Dispatchers.IO) {
                                Encode.animated(outDur, fps, { t ->
                                    val f = src.frameAt((s0 + t * sp).toInt())
                                    Compose512.draw(f, lay).also { f?.recycle() }
                                }) { p -> progress = p }.bytes
                            }
                        } catch (e: Exception) {
                            nav.say("Algo falló: ${e.message}"); null
                        }
                        progress = null
                    }
                }
                ComicButton("Guardar", Modifier.weight(1f), color = Pop.Red, textColor = Pop.White, enabled = result != null && progress == null) {
                    emojiAsk = true
                }
            }
        }
    }

    if (confirmExit) ConfirmDialog("¿Salir sin guardar?", "El sticker generado se perderá.", "Salir", { confirmExit = false }) {
        confirmExit = false; nav.back()
    }
    if (captionEdit) TextInputDialog("Texto", layout.caption, "¡Escribe algo!", { captionEdit = false }) {
        layout = layout.copy(caption = it.trim()); captionEdit = false; result = null
    }
    if (emojiAsk) EmojiPickerDialog(listOf("😂"), { emojiAsk = false }) { emojis ->
        emojiAsk = false
        val bytes = result ?: return@EmojiPickerDialog
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val tray = preview?.let { Encode.tray(it) }
                store.addSticker(packId, bytes, emojis, tray)
            }
            nav.say(if (ok) "¡Pegado!" else "El pack está lleno")
            nav.back()
        }
    }
}

@Composable
fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (v, l) -> ComicChip(l, v == selected, Pop.Yellow) { onSelect(v) } }
    }
}
