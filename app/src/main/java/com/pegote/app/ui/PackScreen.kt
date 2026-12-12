package com.pegote.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.pegote.app.Nav
import com.pegote.app.Screen
import com.pegote.app.data.Pack
import com.pegote.app.data.PackZip
import com.pegote.app.data.Store
import com.pegote.app.media.Encode
import com.pegote.app.wa.WhatsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PackScreen(nav: Nav, packId: String) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val db by store.db.collectAsState()
    val pack = db.packs.firstOrNull { it.id == packId }
    if (pack == null) { androidx.compose.runtime.LaunchedEffect(Unit) { nav.back() }; return }
    val dir = store.packDir(pack.id)
    val scope = rememberCoroutineScope()

    var addMenu by remember { mutableStateOf(false) }
    var editInfo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var resume by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resume++ }
    val added by produceState(false, pack.dataVersion, resume) {
        value = pack.ready && withContext(Dispatchers.IO) { WhatsApp.isAdded(ctx, pack.id) }
    }

    var withEffect by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val gif = ctx.contentResolver.getType(uri) == "image/gif"
            if (gif) nav.go(Screen.AnimEditor(pack.id, uri, gif = true))
            else nav.go(Screen.StaticEditor(pack.id, uri, animate = withEffect))
        }
    }
    // Guardado aunque Android cierre la app mientras está abierta la cámara.
    var camUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) nav.go(Screen.StaticEditor(pack.id, u, animate = withEffect))
    }
    fun launchCamera() {
        val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "camara_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        camUri = u
        try { takePhoto.launch(u) } catch (e: ActivityNotFoundException) { nav.say("No hay app de cámara") }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) nav.go(Screen.AnimEditor(pack.id, uri, gif = false))
    }
    val pickGif = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) nav.go(Screen.AnimEditor(pack.id, uri, gif = true))
    }
    val addToWa = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_CANCELED) {
            val err = r.data?.getStringExtra("validation_error")
            if (err != null) nav.say("WhatsApp dice: $err")
        } else {
            nav.say("¡Pack añadido a WhatsApp!")
        }
        resume++
    }

    val full = pack.stickers.size >= Pack.MAX_STICKERS
    fun onAdd() {
        if (full) { nav.say("Ya tienes ${Pack.MAX_STICKERS}: es el máximo de WhatsApp."); return }
        addMenu = true
    }

    Box(Modifier.fillMaxSize()) {
        Halftone(base = when { pack.mixed -> Pop.Yellow; pack.animated -> Pop.Pink; else -> Pop.Sky }, dot = Pop.Ink.copy(alpha = 0.10f))
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(pack.name, onBack = { nav.back() }) {
                RoundIconButton(Icons.Rounded.Share, desc = "Compartir pack") {
                    if (pack.stickers.isEmpty()) nav.say("El pack está vacío")
                    else scope.launch {
                        val f = withContext(Dispatchers.IO) { PackZip.export(ctx, pack) }
                        shareFile(ctx, f, "application/zip")
                    }
                }
                RoundIconButton(Icons.Rounded.Edit, desc = "Editar") { editInfo = true }
                RoundIconButton(Icons.Rounded.Delete, Pop.Red, desc = "Borrar pack") { confirmDelete = true }
            }
            Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.comic(Pop.Yellow, corner = 8.dp, shadow = 3.dp, border = 2.5.dp).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(
                        "${pack.stickers.size}/${Pack.MAX_STICKERS} · ${packKind(pack).uppercase()}",
                        fontFamily = Bangers, fontSize = 17.sp,
                    )
                }
                Spacer(Modifier.size(10.dp))
                Text("de ${pack.author}", fontWeight = FontWeight.Bold, color = Pop.Ink, fontSize = 14.sp)
            }
            if (pack.mixed) Text(
                "Pack mixto: en WhatsApp los fijos irán como animados quietos (WhatsApp no deja mezclarlos de otra forma).",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Pop.Ink,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp),
            )
            LazyVerticalGrid(
                GridCells.Fixed(3),
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
            ) {
                itemsIndexed(pack.stickers, key = { _, s -> s.file }) { i, s ->
                    Box(
                        Modifier.padding(6.dp).aspectRatio(1f)
                            .rotate(if (i % 3 == 1) 2f else if (i % 3 == 2) -1.5f else 0f)
                            .comic(Pop.White, corner = 14.dp, shadow = 4.dp, border = 2.5.dp)
                            .checker(8.dp)
                            .clickable { selected = s.file }
                            .padding(6.dp),
                    ) {
                        FileThumb(File(dir, s.file), Modifier.fillMaxSize(), size = 200)
                        if (s.animated) Box(Modifier.align(Alignment.TopStart)) { Badge("▶", Pop.Pink) }
                        Text(
                            s.emojis.firstOrNull() ?: "", fontSize = 14.sp,
                            modifier = Modifier.align(Alignment.BottomEnd),
                        )
                    }
                }
                if (!full) item {
                    Box(
                        Modifier.padding(6.dp).aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                            .background(Pop.White.copy(alpha = 0.6f))
                            .border(3.dp, Pop.Ink, RoundedCornerShape(14.dp))
                            .clickable { onAdd() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.Add, null, tint = Pop.Ink, modifier = Modifier.size(36.dp))
                            Text("AÑADIR", fontFamily = Bangers, fontSize = 16.sp)
                        }
                    }
                }
            }
            // Barra inferior: añadir a WhatsApp
            Column(Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(16.dp)) {
                val problem = WhatsApp.validate(pack)
                if (problem != null) {
                    Text(
                        if (pack.stickers.size < Pack.MIN_STICKERS) "Te faltan ${Pack.MIN_STICKERS - pack.stickers.size} para poder añadirlo a WhatsApp." else problem,
                        fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Pop.Ink,
                    )
                    VSpace(8.dp)
                }
                ComicButton(
                    if (added) "Ya está en WhatsApp ✓" else "Añadir a WhatsApp",
                    Modifier.fillMaxWidth(),
                    color = if (added) Pop.Mint else Pop.Red,
                    textColor = if (added) Pop.Ink else Pop.White,
                    enabled = problem == null,
                ) {
                    val i = WhatsApp.addIntent(ctx, pack)
                    if (i == null) nav.say("No encuentro WhatsApp instalado.")
                    else try {
                        addToWa.launch(i)
                    } catch (e: ActivityNotFoundException) {
                        nav.say("Tu WhatsApp no admite añadir packs.")
                    }
                }
            }
        }
    }

    if (addMenu) ComicDialog("Nuevo sticker", { addMenu = false }) {
        ComicButton("📷 Foto o imagen", Modifier.fillMaxWidth(), color = Pop.White) {
            addMenu = false; withEffect = false
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ComicButton("📸 Cámara", Modifier.weight(1f), color = Pop.White) { addMenu = false; withEffect = false; launchCamera() }
            ComicButton("🔤 Solo texto", Modifier.weight(1f), color = Pop.White) {
                addMenu = false; nav.go(Screen.StaticEditor(pack.id, null, animate = false))
            }
        }
        VSpace(10.dp)
        ComicButton("🎬 Desde un vídeo", Modifier.fillMaxWidth(), color = Pop.Pink) {
            addMenu = false; pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }
        VSpace(10.dp)
        ComicButton("🌀 Desde un GIF", Modifier.fillMaxWidth(), color = Pop.Sky) {
            addMenu = false; pickGif.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.SingleMimeType("image/gif")))
        }
        VSpace(10.dp)
        ComicButton("✨ Imagen + efecto", Modifier.fillMaxWidth(), color = Pop.Yellow) {
            addMenu = false; withEffect = true; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    if (editInfo) {
        var name by remember { mutableStateOf(pack.name) }
        var author by remember { mutableStateOf(pack.author) }
        ComicDialog("Editar pack", { editInfo = false }) {
            ComicField(name, { name = it.take(60) }, "Nombre")
            VSpace(10.dp)
            ComicField(author, { author = it.take(60) }, "Autor")
            VSpace(16.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                ComicButton("Cancelar", color = Pop.White, small = true) { editInfo = false }
                ComicButton("Guardar", color = Pop.Yellow, small = true) {
                    editInfo = false
                    store.updatePack(pack.id) { it.copy(name = name.trim().ifEmpty { it.name }, author = author.trim().ifEmpty { it.author }) }
                }
            }
        }
    }

    if (confirmDelete) ConfirmDialog(
        "¿Borrar el pack?", "Se borran sus ${pack.stickers.size} stickers de Pegote (y desaparecerá de WhatsApp).", "Borrar",
        { confirmDelete = false },
    ) {
        confirmDelete = false
        store.deletePack(pack.id)
        nav.back()
    }

    selected?.let { file ->
        val st = pack.stickers.firstOrNull { it.file == file } ?: return@let
        StickerSheet(
            animated = st.animated, file = File(dir, file), emojis = st.emojis,
            onDismiss = { selected = null },
            onEmojis = { store.setEmojis(pack.id, file, it) },
            onTray = {
                scope.launch(Dispatchers.IO) {
                    val bmp = BitmapFactory.decodeFile(File(dir, file).path) ?: return@launch
                    store.setTray(pack.id, Encode.tray(bmp))
                    withContext(Dispatchers.Main) { nav.say("Icono del pack cambiado") }
                }
            },
            onSound = { selected = null; nav.go(Screen.SoundMaker(SoundSource.FromSticker(pack.id, file))) },
            onShare = { shareFile(ctx, File(dir, file), "image/webp") },
            onSharePng = {
                scope.launch {
                    val png = withContext(Dispatchers.IO) {
                        val b = BitmapFactory.decodeFile(File(dir, file).path) ?: return@withContext null
                        File(File(ctx.cacheDir, "share").apply { mkdirs() }, file.removeSuffix(".webp") + ".png").also { o ->
                            o.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        }
                    }
                    if (png != null) shareFile(ctx, png, "image/png")
                }
            },
            onEdit = {
                selected = null
                nav.go(Screen.StaticEditor(pack.id, android.net.Uri.fromFile(File(dir, file)), animate = false, replace = file))
            },
            onMove = { d ->
                val i = pack.stickers.indexOfFirst { it.file == file }
                store.moveSticker(pack.id, i, (i + d).coerceIn(0, pack.stickers.lastIndex))
            },
            onDelete = {
                selected = null
                store.removeSticker(pack.id, file)
                nav.say("Sticker borrado")
            },
        )
    }
}

@Composable
private fun StickerSheet(
    animated: Boolean,
    file: File,
    emojis: List<String>,
    onDismiss: () -> Unit,
    onEmojis: (List<String>) -> Unit,
    onTray: () -> Unit,
    onSound: () -> Unit,
    onShare: () -> Unit,
    onSharePng: () -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    var pickEmoji by remember { mutableStateOf(false) }
    ComicDialog("Sticker", onDismiss) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(14.dp)).checker()
                .border(2.5.dp, Pop.Ink, RoundedCornerShape(14.dp)).padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (animated) AnimatedFile(file, Modifier.fillMaxSize())
            else FileThumb(file, Modifier.fillMaxSize(), size = 512)
        }
        VSpace(6.dp)
        Text("${file.length() / 1024} KB", fontSize = 12.sp, color = Pop.Muted)
        VSpace(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ComicButton("Emojis ${emojis.joinToString("")}", color = Pop.Yellow, small = true) { pickEmoji = true }
            ComicButton("◀", color = Pop.White, small = true) { onMove(-1) }
            ComicButton("▶", color = Pop.White, small = true) { onMove(1) }
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComicButton("Icono", color = Pop.Sky, small = true, onClick = onTray)
            ComicButton("🔊 Sonido", color = Pop.Pink, small = true, onClick = onSound)
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!animated) ComicButton("✏️ Editar", color = Pop.Yellow, small = true, onClick = onEdit)
            if (!animated) ComicButton("PNG", color = Pop.White, small = true, onClick = onSharePng)
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComicButton("Enviar", color = Pop.White, small = true, onClick = onShare)
            ComicButton("Borrar", color = Pop.Red, textColor = Pop.White, small = true, onClick = onDelete)
        }
    }
    if (pickEmoji) EmojiPickerDialog(emojis, { pickEmoji = false }) { pickEmoji = false; onEmojis(it) }
}

fun shareFile(ctx: Context, file: File, mime: String) {
    val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
    // Si ya está en la carpeta compartida se usa tal cual (copiarlo sobre sí mismo lo borraba).
    val copy = if (file.parentFile?.canonicalPath == dir.canonicalPath) file else File(dir, file.name).also { file.copyTo(it, overwrite = true) }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", copy)
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "Compartir",
        )
    )
}
