package com.pegote.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.pegote.app.Nav
import com.pegote.app.Screen
import com.pegote.app.data.Pack
import com.pegote.app.data.Store
import com.pegote.app.wa.WhatsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val db by store.db.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var newPack by remember { mutableStateOf(false) }
    var newClip by remember { mutableStateOf(false) }
    var pickSticker by remember { mutableStateOf(false) }
    var resume by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resume++ }

    val added by produceState(emptySet<String>(), db.packs, resume) {
        value = withContext(Dispatchers.IO) { db.packs.filter { it.ready && WhatsApp.isAdded(ctx, it.id) }.map { it.id }.toSet() }
    }

    var update by remember { mutableStateOf<com.pegote.app.update.AppRelease?>(null) }
    var dl by remember { mutableStateOf<Float?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        (com.pegote.app.update.AppUpdater.checkOnce() as? com.pegote.app.update.UpdateCheck.Available)?.let { update = it.release }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) nav.go(Screen.SoundMaker(SoundSource.FromVideo(uri)))
    }

    Box(Modifier.fillMaxSize()) {
        Halftone()
        Column(Modifier.fillMaxSize()) {
            // Cabecera
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    ComicTitle("¡PEGOTE!", size = 46.sp, fill = Pop.Red, modifier = Modifier.rotate(-3f))
                    Text("Tus stickers, a lo grande", fontWeight = FontWeight.Black, color = Pop.Ink, fontSize = 14.sp)
                }
                RoundIconButton(Icons.Rounded.Settings, desc = "Ajustes y copias") { nav.go(Screen.Settings) }
            }
            update?.let { r ->
                Row(
                    Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp).fillMaxWidth()
                        .comic(Pop.Sky, corner = 12.dp, shadow = 4.dp).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("¡Nueva versión ${r.version}!", fontFamily = Bangers, fontSize = 19.sp, modifier = Modifier.weight(1f))
                    if (dl != null) Text("${((dl ?: 0f) * 100).toInt()}%", fontWeight = FontWeight.Black)
                    else ComicButton("Actualizar", small = true, color = Pop.Yellow) {
                        installUpdate(ctx, r, scope, { dl = it }) { nav.say(it) }
                    }
                }
            }
            Spacer(Modifier.padding(6.dp))
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TabPill("Packs", db.packs.size, tab == 0, Pop.White) { tab = 0 }
                TabPill("Con sonido", db.clips.size, tab == 1, Pop.Sky) { tab = 1 }
                TabPill("Explorar", null, tab == 2, Pop.Mint) { tab = 2 }
            }
            Spacer(Modifier.padding(4.dp))
            when (tab) {
                0 -> PacksList(db.packs, added, store, nav)
                1 -> ClipsGrid(nav, store)
                else -> ExploreTab(nav)
            }
        }
        if (tab != 2) BurstButton(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
            color = if (tab == 0) Pop.Red else Pop.Blue,
            onClick = { if (tab == 0) newPack = true else newClip = true },
        ) { Icon(Icons.Rounded.Add, "Nuevo", tint = Pop.White, modifier = Modifier.size(38.dp)) }
    }

    val importPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val p = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)!!.use { com.pegote.app.data.PackZip.import(ctx, it) } } catch (e: Exception) { null }
            }
            if (p == null) nav.say("No he podido importar ese archivo") else { nav.say("Importados ${p.stickers.size} stickers"); nav.go(Screen.PackDetail(p.id)) }
        }
    }
    if (newPack) NewPackDialog(onDismiss = { newPack = false }, onImport = { newPack = false; importPack.launch(arrayOf("*/*")) }) { n, a ->
        newPack = false
        val p = store.createPack(n, a)
        nav.go(Screen.PackDetail(p.id))
    }
    if (newClip) ComicDialog("Sticker con sonido", { newClip = false }) {
        Text(
            "Pegote prepara el clip (imagen o animación + audio) y tú lo conviertes en sticker con sonido desde el editor de stickers de WhatsApp.",
            fontSize = 14.sp, color = Pop.Ink,
        )
        VSpace(14.dp)
        ComicButton("Desde un vídeo", Modifier.fillMaxWidth(), color = Pop.Sky) {
            newClip = false
            pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }
        VSpace(10.dp)
        ComicButton("Desde uno de mis stickers", Modifier.fillMaxWidth(), color = Pop.Yellow) {
            newClip = false; pickSticker = true
        }
    }
    if (pickSticker) StickerPickerDialog(db.packs, { store.packDir(it) }, { pickSticker = false }) { p, f ->
        pickSticker = false
        nav.go(Screen.SoundMaker(SoundSource.FromSticker(p.id, f)))
    }

    // Algo compartido desde otra app.
    nav.shared.value?.let { (uri, type) -> SharedDialog(nav, store, uri, type) }
}

@Composable
private fun TabPill(text: String, count: Int?, selected: Boolean, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(
        Modifier
            .comic(if (selected) color else Pop.Paper.copy(alpha = 0.7f), corner = 50.dp, shadow = if (selected) 4.dp else 0.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text.uppercase(), fontFamily = Bangers, fontSize = 20.sp, color = Pop.Ink)
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(CircleShape).background(Pop.Ink).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text("$count", color = Pop.Yellow, fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PacksList(packs: List<Pack>, added: Set<String>, store: Store, nav: Nav) {
    if (packs.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            SpeechBubble {
                Column {
                    ComicTitle("¡Hola!", size = 30.sp, fill = Pop.Yellow)
                    VSpace(6.dp)
                    Text(
                        "Pulsa la explosión roja para crear tu primer pack. Mínimo 3 stickers y podrás añadirlo a WhatsApp.",
                        fontSize = 15.sp, color = Pop.Ink, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 130.dp)) {
        itemsIndexed(packs.reversed(), key = { _, p -> p.id }) { i, p ->
            PackCard(p, p.id in added, store.packDir(p.id), tilt = if (i % 2 == 0) -1.2f else 1.2f) {
                nav.go(Screen.PackDetail(p.id))
            }
            VSpace(18.dp)
        }
    }
}

@Composable
private fun PackCard(p: Pack, added: Boolean, dir: File, tilt: Float, onClick: () -> Unit) {
    val accent = when { p.mixed -> Pop.Yellow; p.animated -> Pop.Pink; else -> Pop.Sky }
    Column(
        Modifier.fillMaxWidth().rotate(tilt).comic(Pop.White, corner = 16.dp, shadow = 6.dp).clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().background(accent).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).checker(6.dp).border(2.5.dp, Pop.Ink, RoundedCornerShape(12.dp)).padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                FileThumb(p.trayFile?.let { File(dir, it) }, Modifier.fillMaxSize(), key = p.dataVersion, size = 96)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, fontFamily = Bangers, fontSize = 24.sp, color = Pop.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${p.stickers.size}/${Pack.MAX_STICKERS} · ${packKind(p)} · ${p.author}",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Pop.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (added) {
                Box(Modifier.rotate(6f).comic(Pop.Yellow, corner = 6.dp, shadow = 2.dp, border = 2.dp).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("¡EN WHATSAPP!", fontFamily = Bangers, fontSize = 13.sp, color = Pop.Ink)
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Pop.Ink).padding(top = 3.dp))
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val preview = p.stickers.take(5)
            preview.forEach { s ->
                Box(Modifier.weight(1f).aspectRatio(1f)) {
                    FileThumb(File(dir, s.file), Modifier.fillMaxSize(), size = 160)
                }
            }
            repeat(5 - preview.size) {
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Pop.Paper)
                        .border(2.dp, Pop.Ink.copy(alpha = 0.15f), RoundedCornerShape(10.dp)),
                )
            }
        }
    }
}

@Composable
private fun ClipsGrid(nav: Nav, store: Store) {
    val db by store.db.collectAsState()
    if (db.clips.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            SpeechBubble(color = Pop.Sky) {
                Column {
                    ComicTitle("¡Que suene!", size = 30.sp, fill = Pop.Yellow)
                    VSpace(6.dp)
                    Text(
                        "Mezcla un vídeo o uno de tus stickers con tu voz, un sonido o un trozo de canción. Luego, en WhatsApp: Stickers → Crear → elige el clip.",
                        fontSize = 15.sp, color = Pop.Ink, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 130.dp),
    ) {
        items(db.clips, key = { it.id }) { c ->
            Column(
                Modifier.padding(8.dp).comic(Pop.White, corner = 14.dp).clickable { nav.go(Screen.Clip(c.id)) },
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Pop.Paper)) {
                    FileThumb(File(store.clipsDir, c.thumb), Modifier.fillMaxSize(), size = 256)
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(6.dp).comic(Pop.Yellow, corner = 6.dp, shadow = 2.dp, border = 2.dp)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) { Text("🔊 ${"%.1f".format(c.durationMs / 1000f)}s", fontWeight = FontWeight.Black, fontSize = 12.sp) }
                }
                Text(
                    c.name, Modifier.padding(10.dp), fontFamily = Bangers, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SharedDialog(nav: Nav, store: Store, uri: Uri, type: String) {
    val db by store.db.collectAsState()
    val isVideo = type.startsWith("video/")
    val isGif = type == "image/gif"
    val dismiss = { nav.shared.value = null }
    val ok = db.packs.filter { p -> p.stickers.size < Pack.MAX_STICKERS }
    ComicDialog("¿Dónde lo pego?", dismiss) {
        if (isVideo) {
            ComicButton("🔊 Sticker con sonido", Modifier.fillMaxWidth(), color = Pop.Sky) {
                dismiss(); nav.go(Screen.SoundMaker(SoundSource.FromVideo(uri)))
            }
            VSpace(10.dp)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp).padding(vertical = 4.dp)) {
            itemsIndexed(ok) { _, p ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).comic(Pop.White, corner = 10.dp, shadow = 3.dp, border = 2.dp)
                        .clickable {
                            dismiss()
                            nav.go(Screen.PackDetail(p.id))
                            when {
                                isVideo -> nav.go(Screen.AnimEditor(p.id, uri, gif = false))
                                isGif -> nav.go(Screen.AnimEditor(p.id, uri, gif = true))
                                else -> nav.go(Screen.StaticEditor(p.id, uri, animate = false))
                            }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.name, fontFamily = Bangers, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    Text(packKind(p), fontSize = 12.sp, color = Pop.Muted)
                }
            }
        }
        if (ok.isEmpty()) Text("Crea antes un pack para usarlo.", color = Pop.Ink)
        VSpace(10.dp)
        ComicButton("Cancelar", color = Pop.White, small = true, onClick = dismiss)
    }
}

fun packKind(p: Pack) = when {
    p.stickers.isEmpty() -> "vacío"
    p.mixed -> "mixto"
    p.animated -> "animado"
    else -> "estático"
}
