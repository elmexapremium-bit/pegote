package com.pegote.app.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pegote.app.BuildConfig
import com.pegote.app.Nav
import com.pegote.app.data.Backup
import com.pegote.app.data.SignalStickers
import com.pegote.app.update.AppRelease
import com.pegote.app.update.AppUpdater
import com.pegote.app.update.UpdateCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(Backup.autoFolder(ctx)) }
    var days by remember { mutableIntStateOf(Backup.autoDays(ctx)) }
    var last by remember { mutableLongStateOf(Backup.lastBackup(ctx)) }
    var update by remember { mutableStateOf<UpdateCheck?>(null) }
    var dl by remember { mutableStateOf<Float?>(null) }
    var adult by remember { mutableStateOf(SignalStickers.showAdult(ctx)) }
    var askAdult by remember { mutableStateOf(false) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openOutputStream(uri)!!.use { Backup.export(ctx, it) }
                    Backup.markBackup(ctx); true
                } catch (e: Exception) {
                    false
                }
            }
            busy = false; last = Backup.lastBackup(ctx)
            nav.say(if (ok) "¡Copia guardada!" else "No se pudo guardar la copia")
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val msg = withContext(Dispatchers.IO) {
                try {
                    val r = ctx.contentResolver.openInputStream(uri)!!.use { Backup.restore(ctx, it) }
                    "Restaurados ${r.packs} packs, ${r.stickers} stickers y ${r.clips} clips"
                } catch (e: Exception) {
                    e.message ?: "No se pudo restaurar"
                }
            }
            busy = false
            nav.say(msg)
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            Backup.setAutoFolder(ctx, uri); folder = uri
            if (days == 0) { days = 7; Backup.setAutoDays(ctx, 7) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Halftone(base = Pop.Yellow, dot = Pop.Orange)
        Column(Modifier.fillMaxSize()) {
            ComicTopBar("Ajustes", onBack = { nav.back() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding()) {
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pop.Red, trackColor = Pop.Ink.copy(alpha = 0.15f))
                    VSpace(10.dp)
                }
                Panel("Copia de seguridad", Pop.White) {
                    Text(
                        "Un solo archivo .zip con todos tus packs, stickers y clips. En el selector elige Google Drive, OneDrive, Dropbox… para subirlo a la nube, o una carpeta del móvil.",
                        fontSize = 14.sp,
                    )
                    VSpace(12.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ComicButton("Crear copia", Modifier.weight(1f), color = Pop.Red, textColor = Pop.White, enabled = !busy) {
                            export.launch(Backup.fileName())
                        }
                        ComicButton("Restaurar", Modifier.weight(1f), color = Pop.Sky, enabled = !busy) {
                            restore.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                        }
                    }
                    VSpace(8.dp)
                    Text(
                        if (last > 0) "Última copia: " + DateUtils.getRelativeTimeSpanString(last) else "Aún no has hecho ninguna copia.",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Pop.Muted,
                    )
                }
                VSpace(18.dp)
                Panel("Copia automática", Pop.Paper) {
                    Text(
                        "Pegote guarda una copia sola cada cierto tiempo (al abrir la app) en la carpeta que elijas, y conserva las 3 últimas.",
                        fontSize = 14.sp,
                    )
                    VSpace(10.dp)
                    ChipRow(listOf(0 to "Desactivada", 1 to "Diaria", 7 to "Semanal", 30 to "Mensual"), days) {
                        days = it; Backup.setAutoDays(ctx, it)
                        if (it > 0 && folder == null) pickFolder.launch(null)
                    }
                    Text(
                        folder?.let { "Carpeta: " + (Uri.decode(it.lastPathSegment ?: "").substringAfter(':').ifEmpty { "elegida" }) } ?: "Sin carpeta",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    )
                    VSpace(10.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ComicButton("Elegir carpeta", small = true, color = Pop.Yellow) { pickFolder.launch(null) }
                        if (folder != null) ComicButton("Copiar ya", small = true, color = Pop.White, enabled = !busy) {
                            scope.launch {
                                busy = true
                                val ok = withContext(Dispatchers.IO) {
                                    try { Backup.writeToTree(ctx, folder!!); true } catch (e: Exception) { false }
                                }
                                busy = false; last = Backup.lastBackup(ctx)
                                nav.say(if (ok) "Copia guardada en la carpeta" else "No pude escribir en esa carpeta")
                            }
                        }
                    }
                }
                VSpace(18.dp)
                Panel("Explorar", Pop.Paper) {
                    Text(
                        "Packs para adultos (+18) de la galería de Signal. Están ocultos por defecto; si los activas, salen marcados con «+18».",
                        fontSize = 14.sp,
                    )
                    VSpace(10.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ComicChip("Ocultos", !adult, Pop.Yellow) { adult = false; SignalStickers.setShowAdult(ctx, false) }
                        ComicChip("Mostrar +18", adult, Pop.Red) { if (!adult) askAdult = true }
                    }
                }
                VSpace(18.dp)
                Panel("Actualizaciones", Pop.White) {
                    Text("Versión ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Black)
                    VSpace(8.dp)
                    when (val u = update) {
                        null -> ComicButton("Buscar actualización", small = true, color = Pop.Yellow) {
                            scope.launch { update = AppUpdater.check() }
                        }
                        UpdateCheck.UpToDate -> Text("¡Estás al día!", fontWeight = FontWeight.Bold)
                        is UpdateCheck.Error -> Text(u.message, fontSize = 13.sp)
                        is UpdateCheck.Available -> {
                            Text("Nueva versión ${u.release.version}", fontWeight = FontWeight.Black)
                            if (u.release.notes.isNotBlank()) Text(u.release.notes.take(400), fontSize = 13.sp)
                            VSpace(8.dp)
                            if (dl != null) LinearProgressIndicator({ dl!! }, Modifier.fillMaxWidth(), color = Pop.Red, trackColor = Pop.Ink.copy(alpha = 0.15f))
                            else ComicButton("Descargar e instalar", small = true, color = Pop.Red, textColor = Pop.White) {
                                installUpdate(ctx, u.release, scope, { dl = it }) { nav.say(it) }
                            }
                        }
                    }
                }
                VSpace(18.dp)
                Text(
                    "Pegote no tiene anuncios, ni cuentas, ni rastreadores. Tus stickers se quedan en tu móvil (y en tus copias).",
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Pop.Ink,
                )
                VSpace(30.dp)
            }
        }
    }
    if (askAdult) AdultConfirm({ askAdult = false }) {
        askAdult = false; adult = true; SignalStickers.setShowAdult(ctx, true)
    }
}

fun installUpdate(
    ctx: android.content.Context,
    release: AppRelease,
    scope: kotlinx.coroutines.CoroutineScope,
    onProgress: (Float?) -> Unit,
    say: (String) -> Unit,
) {
    scope.launch {
        onProgress(0f)
        try {
            val apk = AppUpdater.download(ctx, release) { p -> onProgress(p) }
            if (!AppUpdater.install(ctx, apk)) say("Permite instalar apps desde Pegote y vuelve a pulsar")
        } catch (e: Exception) {
            say("Fallo al descargar: ${e.message}")
        }
        onProgress(null)
    }
}

@Composable
private fun AdultConfirm(onDismiss: () -> Unit, onOk: () -> Unit) =
    ConfirmDialog("¿Mostrar +18?", "Confirmas que eres mayor de edad. Podrás volver a ocultarlos aquí cuando quieras.", "Soy mayor", onDismiss, onOk)

@Composable
private fun Panel(title: String, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().comic(color, corner = 16.dp, shadow = 6.dp).padding(16.dp)) {
        ComicTitle(title, size = 26.sp, fill = Pop.Yellow)
        VSpace(8.dp)
        content()
    }
}
