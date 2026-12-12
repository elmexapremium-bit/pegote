package com.pegote.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pegote.app.Nav
import com.pegote.app.Screen
import com.pegote.app.data.SoundClip
import com.pegote.app.data.Store
import com.pegote.app.media.BitmapsSource
import com.pegote.app.media.ClipMaker
import com.pegote.app.media.Compose512
import com.pegote.app.media.Fit
import com.pegote.app.media.FrameSource
import com.pegote.app.media.Layout
import com.pegote.app.media.VideoSource
import com.pegote.app.media.WebpAnim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed interface SoundSource {
    data class FromVideo(val uri: Uri) : SoundSource
    data class FromSticker(val packId: String, val file: String) : SoundSource
}

private enum class AudioMode(val label: String) { ORIGINAL("🎬 Audio del vídeo"), RECORD("🎙️ Grabar"), FILE("🎵 Archivo") }

const val CLIP_MAX_MS = 10_000L

@Composable
fun SoundMakerScreen(nav: Nav, sourceSpec: SoundSource) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val scope = rememberCoroutineScope()

    var visual by remember { mutableStateOf<FrameSource?>(null) }
    var videoHasAudio by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sourceSpec) {
        try {
            withContext(Dispatchers.IO) {
                when (sourceSpec) {
                    is SoundSource.FromVideo -> VideoSource(ctx, sourceSpec.uri).also { videoHasAudio = it.hasAudio; visual = it }
                    is SoundSource.FromSticker -> {
                        val bytes = File(store.packDir(sourceSpec.packId), sourceSpec.file).readBytes()
                        val (frames, durs) = WebpAnim.decodeFrames(bytes)
                        visual = BitmapsSource(frames, durs)
                    }
                }
            }
        } catch (e: Exception) {
            error = "No pude abrirlo."
        }
    }
    val isVideo = sourceSpec is SoundSource.FromVideo
    var mode by remember { mutableStateOf(AudioMode.RECORD) }
    LaunchedEffect(videoHasAudio) { if (videoHasAudio) mode = AudioMode.ORIGINAL }

    // Tramo del vídeo (si la imagen viene de un vídeo).
    var vStart by remember { mutableFloatStateOf(0f) }
    var vEnd by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(visual) {
        val v = visual
        if (v is VideoSource) { vStart = 0f; vEnd = minOf(v.durationMs.toLong(), 5000L).toFloat() }
    }

    // Audio externo (grabación o archivo) y su tramo.
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var audioDur by remember { mutableLongStateOf(0L) }
    var aStart by remember { mutableFloatStateOf(0f) }
    var aEnd by remember { mutableFloatStateOf(0f) }
    var recording by remember { mutableStateOf(false) }
    var recElapsed by remember { mutableLongStateOf(0L) }
    val recorder = remember { mutableStateOf<MediaRecorder?>(null) }
    val recFile = remember { File(ctx.cacheDir, "grabacion.m4a") }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }

    var layout by remember { mutableStateOf(Layout(background = AColor.WHITE, fit = if (isVideo) Fit.CROP else Fit.FIT)) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }

    fun stopPlayer() { player.value?.release(); player.value = null }
    fun stopRecording() {
        val r = recorder.value ?: return
        try { r.stop() } catch (_: Exception) { }
        r.release(); recorder.value = null; recording = false
        val d = ClipMaker.audioDurationMs(ctx, Uri.fromFile(recFile))
        if (d > 0) {
            audioUri = Uri.fromFile(recFile); audioDur = d; aStart = 0f; aEnd = minOf(d, CLIP_MAX_MS).toFloat()
        }
    }
    fun startRecording() {
        stopPlayer()
        recFile.delete()
        @Suppress("DEPRECATION")
        val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioSamplingRate(44100)
        r.setAudioEncodingBitRate(128_000)
        r.setMaxDuration(CLIP_MAX_MS.toInt())
        r.setOutputFile(recFile.path)
        r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) stopRecording() }
        r.prepare(); r.start()
        recorder.value = r; recording = true; recElapsed = 0
    }
    LaunchedEffect(recording) {
        val t0 = System.currentTimeMillis()
        while (recording && isActive) { recElapsed = System.currentTimeMillis() - t0; delay(100) }
    }
    DisposableEffect(Unit) {
        onDispose {
            recorder.value?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
            player.value?.release()
            visual?.release()
        }
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startRecording() else nav.say("Sin permiso de micrófono no puedo grabar.")
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val d = ClipMaker.audioDurationMs(ctx, uri)
            if (d <= 0) nav.say("Ese archivo no tiene audio.")
            else { audioUri = uri; audioDur = d; aStart = 0f; aEnd = minOf(d, CLIP_MAX_MS).toFloat() }
        }
    }

    // Duración final del clip.
    val clipMs: Long = when (mode) {
        AudioMode.ORIGINAL -> (vEnd - vStart).toLong()
        else -> if (audioUri != null) (aEnd - aStart).toLong() else 0L
    }

    LaunchedEffect(visual, vStart, layout) {
        val v = visual ?: return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            val f = v.frameAt(vStart.toInt())
            Compose512.draw(f, layout).also { if (v is VideoSource) f?.recycle() }
        }
    }

    fun playPreview() {
        stopPlayer()
        val (u, s, e) = when (mode) {
            AudioMode.ORIGINAL -> Triple((sourceSpec as SoundSource.FromVideo).uri, vStart.toLong(), vEnd.toLong())
            else -> Triple(audioUri ?: return, aStart.toLong(), aEnd.toLong())
        }
        val mp = MediaPlayer()
        try {
            mp.setDataSource(ctx, u); mp.prepare(); mp.seekTo(s.toInt()); mp.start()
            player.value = mp
            scope.launch {
                while (player.value === mp && mp.currentPosition < e) delay(50)
                if (player.value === mp) stopPlayer()
            }
        } catch (ex: Exception) {
            mp.release(); nav.say("No se puede reproducir.")
        }
    }

    var confirmExit by remember { mutableStateOf(false) }
    val dirty = audioUri != null || recording
    fun goBack() { if (progress != null) return; if (dirty) confirmExit = true else nav.back() }
    androidx.activity.compose.BackHandler(enabled = dirty || progress != null) { goBack() }
    if (confirmExit) ConfirmDialog("¿Salir sin crear el clip?", "Se perderá el sonido elegido o grabado.", "Salir", { confirmExit = false }) {
        confirmExit = false; nav.back()
    }

    Box(Modifier.fillMaxSize()) {
        Halftone(base = Pop.Sky, dot = Pop.Ink.copy(alpha = 0.10f))
        Column(Modifier.fillMaxSize()) {
            ComicTopBar("Con sonido", onBack = { goBack() })
            val v = visual
            if (v == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error!!, fontWeight = FontWeight.Bold) else CircularProgressIndicator(color = Pop.Ink)
                }
                return@Column
            }
            Box(
                Modifier.padding(horizontal = 60.dp).fillMaxWidth().aspectRatio(1f).comic(Pop.White, corner = 16.dp, shadow = 6.dp).checker(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                progress?.let {
                    Column(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.85f)), Arrangement.Center, Alignment.CenterHorizontally) {
                        ComicTitle("¡Mezclando!", size = 24.sp, fill = Pop.Yellow)
                        VSpace(10.dp)
                        LinearProgressIndicator({ it }, Modifier.padding(horizontal = 24.dp).fillMaxWidth(), color = Pop.Red, trackColor = Pop.Ink.copy(alpha = 0.15f))
                    }
                }
            }
            VSpace(12.dp)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                if (v is VideoSource) {
                    SectionLabel("Tramo del vídeo: ${"%.1f".format(vStart / 1000)}s – ${"%.1f".format(vEnd / 1000)}s")
                    RangeSlider(
                        value = vStart..vEnd,
                        onValueChange = { r ->
                            var a = r.start; var b = r.endInclusive
                            if (b - a > CLIP_MAX_MS) { if (a != vStart) b = a + CLIP_MAX_MS else a = b - CLIP_MAX_MS }
                            vStart = a; vEnd = b.coerceAtLeast(a + 300)
                        },
                        valueRange = 0f..v.durationMs.toFloat().coerceAtLeast(300f),
                        colors = SliderDefaults.colors(thumbColor = Pop.Red, activeTrackColor = Pop.Ink, inactiveTrackColor = Pop.Ink.copy(alpha = 0.2f)),
                    )
                }
                SectionLabel("Sonido")
                val modes = AudioMode.entries.filter { it != AudioMode.ORIGINAL || (isVideo && videoHasAudio) }
                ChipRow(modes.map { it to it.label }, mode) { mode = it; stopPlayer() }
                when (mode) {
                    AudioMode.ORIGINAL -> Hint("Se usa el audio del tramo elegido.")
                    AudioMode.RECORD -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ComicButton(
                                if (recording) "■ Parar" else "● Grabar", small = true,
                                color = if (recording) Pop.Red else Pop.Yellow, textColor = if (recording) Pop.White else Pop.Ink,
                            ) {
                                if (recording) stopRecording()
                                else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                                else askMic.launch(Manifest.permission.RECORD_AUDIO)
                            }
                            if (recording) Text("${"%.1f".format(recElapsed / 1000f)} s / 10 s", fontWeight = FontWeight.Black)
                        }
                        VSpace(8.dp)
                    }
                    AudioMode.FILE -> {
                        ComicButton(if (audioUri == null) "Elegir audio" else "Cambiar audio", small = true, color = Pop.Yellow) {
                            pickAudio.launch("audio/*")
                        }
                        VSpace(8.dp)
                    }
                }
                if (mode != AudioMode.ORIGINAL && audioUri != null && !recording) {
                    SectionLabel("Tramo del audio: ${"%.1f".format(aStart / 1000)}s – ${"%.1f".format(aEnd / 1000)}s")
                    RangeSlider(
                        value = aStart..aEnd,
                        onValueChange = { r ->
                            var a = r.start; var b = r.endInclusive
                            if (b - a > CLIP_MAX_MS) { if (a != aStart) b = a + CLIP_MAX_MS else a = b - CLIP_MAX_MS }
                            aStart = a; aEnd = b.coerceAtLeast(a + 300)
                        },
                        valueRange = 0f..audioDur.toFloat().coerceAtLeast(300f),
                        colors = SliderDefaults.colors(thumbColor = Pop.Red, activeTrackColor = Pop.Ink, inactiveTrackColor = Pop.Ink.copy(alpha = 0.2f)),
                    )
                }
                if (clipMs > 0) {
                    ComicButton(if (player.value != null) "■ Parar" else "▶ Escuchar", small = true, color = Pop.White) {
                        if (player.value != null) stopPlayer() else playPreview()
                    }
                    VSpace(12.dp)
                }
                SectionLabel("Fondo")
                ChipRow(BG_CHOICES.drop(1), layout.background) { layout = layout.copy(background = it) }
                if (isVideo) {
                    Row(Modifier.padding(bottom = 12.dp)) {
                        ComicChip("🤖 Solo la persona (IA)", layout.cutPerson, Pop.Sky) { layout = layout.copy(cutPerson = !layout.cutPerson) }
                    }
                }
                SectionLabel("Encuadre")
                ChipRow(Fit.entries.map { it to it.label }, layout.fit) { layout = layout.copy(fit = it) }
                Hint("WhatsApp suele limitar el sonido a unos segundos: si es largo, lo recortará en su editor.")
            }
            Row(Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(16.dp)) {
                ComicButton(
                    if (clipMs > 0) "Crear clip (${"%.1f".format(clipMs / 1000f)} s)" else "Falta el sonido",
                    Modifier.fillMaxWidth(), color = Pop.Red, textColor = Pop.White,
                    enabled = clipMs > 0 && progress == null && !recording,
                ) {
                    stopPlayer()
                    scope.launch {
                        progress = 0f
                        val id = "c" + System.currentTimeMillis().toString(36)
                        val out = File(store.clipsDir, "$id.mp4")
                        val lay = layout
                        val vs = vStart.toLong()
                        val loopMs = if (v is VideoSource) (vEnd - vStart).toLong().coerceAtLeast(1) else v.durationMs.toLong()
                        val audio = when (mode) {
                            AudioMode.ORIGINAL -> ClipMaker.AudioSpec((sourceSpec as SoundSource.FromVideo).uri, vStart.toLong(), vEnd.toLong())
                            else -> ClipMaker.AudioSpec(audioUri!!, aStart.toLong(), aEnd.toLong())
                        }
                        val dur = clipMs
                        try {
                            withContext(Dispatchers.Default) {
                                ClipMaker.make(ctx, out, dur, { t ->
                                    val st = (if (v is VideoSource) vs else 0L) + (t % loopMs)
                                    val f = v.frameAt(st.toInt())
                                    Compose512.draw(f, lay).also { if (v is VideoSource) f?.recycle() }
                                }, audio) { p -> progress = p }
                                // Miniatura
                                val thumb = "$id.png"
                                preview?.let { b -> FileOutputStream(File(store.clipsDir, thumb)).use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
                                val n = store.db.value.clips.size + 1
                                store.addClip(SoundClip(id, "Sonido $n", out.name, thumb, dur))
                            }
                            progress = null
                            nav.replace(Screen.Clip(id))
                        } catch (e: Exception) {
                            out.delete()
                            progress = null
                            nav.say("No se pudo crear: ${e.message ?: "error"}")
                        }
                    }
                }
            }
        }
    }
}
