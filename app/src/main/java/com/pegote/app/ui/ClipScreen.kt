package com.pegote.app.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.pegote.app.Nav
import com.pegote.app.data.Store
import com.pegote.app.wa.WhatsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ClipScreen(nav: Nav, clipId: String) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val db by store.db.collectAsState()
    val clip = db.clips.firstOrNull { it.id == clipId }
    if (clip == null) { LaunchedEffect(Unit) { nav.back() }; return }
    val file = File(store.clipsDir, clip.file)
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }

    fun save() = scope.launch {
        val ok = withContext(Dispatchers.IO) { saveToGallery(ctx, file, "Pegote-" + clip.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "") + ".mp4") }
        nav.say(if (ok) "Guardado en Galería › Películas › Pegote" else "No se pudo guardar")
    }
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) save() }

    Box(Modifier.fillMaxSize()) {
        Halftone(base = Pop.Sky, dot = Pop.Ink.copy(alpha = 0.10f))
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(clip.name, onBack = { nav.back() }) {
                RoundIconButton(Icons.Rounded.Edit, desc = "Renombrar") { rename = true }
                RoundIconButton(Icons.Rounded.Delete, Pop.Red, desc = "Borrar") { del = true }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                Box(Modifier.padding(horizontal = 30.dp).fillMaxWidth().aspectRatio(1f).comic(Pop.White, corner = 16.dp, shadow = 6.dp)) {
                    AndroidView(
                        factory = { c ->
                            VideoView(c).apply {
                                setVideoPath(file.path)
                                setOnPreparedListener { mp -> mp.isLooping = true; start() }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                VSpace(18.dp)
                SpeechBubble {
                    Column {
                        ComicTitle("Así se pega", size = 24.sp, fill = Pop.Yellow)
                        VSpace(6.dp)
                        listOf(
                            "1. Guarda el clip en la galería.",
                            "2. En WhatsApp abre un chat → icono de stickers → Crear.",
                            "3. Elige este vídeo; el sonido viene incluido (o añádelo con «Sonido»).",
                            "4. Envíalo: se queda en tus stickers con sonido.",
                        ).forEach { Text(it, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 2.dp)) }
                        VSpace(6.dp)
                        Text(
                            "Los stickers con sonido están llegando poco a poco: si no ves la opción, actualiza WhatsApp.",
                            fontSize = 12.sp, color = Pop.Muted,
                        )
                    }
                }
                VSpace(12.dp)
            }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                ComicButton("Guardar en galería", Modifier.fillMaxWidth(), color = Pop.Yellow) {
                    if (Build.VERSION.SDK_INT < 29 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    ) askWrite.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else save()
                }
                VSpace(10.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ComicButton("Abrir WhatsApp", Modifier.weight(1f), color = Pop.Mint) {
                        val pkg = WhatsApp.installedApps(ctx).firstOrNull()
                        val i = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
                        if (i != null) ctx.startActivity(i) else nav.say("No encuentro WhatsApp instalado.")
                    }
                    ComicButton("Compartir", Modifier.weight(1f), color = Pop.White) { shareFile(ctx, file, "video/mp4") }
                }
            }
        }
    }

    if (rename) TextInputDialog("Renombrar", clip.name, "Nombre", { rename = false }) {
        rename = false; if (it.isNotBlank()) store.renameClip(clip.id, it.trim())
    }
    if (del) ConfirmDialog("¿Borrar el clip?", "Se borra de Pegote (no de tu galería).", "Borrar", { del = false }) {
        del = false; store.deleteClip(clip.id); nav.back()
    }
}

fun saveToGallery(ctx: Context, file: File, name: String): Boolean = try {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Pegote")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        cr.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
        cr.update(uri, values, null, null)
        true
    } else {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Pegote").apply { mkdirs() }
        val out = File(dir, name)
        file.copyTo(out, overwrite = true)
        MediaScannerConnection.scanFile(ctx, arrayOf(out.path), arrayOf("video/mp4"), null)
        true
    }
} catch (e: Exception) {
    false
}
