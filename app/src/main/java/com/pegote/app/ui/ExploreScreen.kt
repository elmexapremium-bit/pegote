package com.pegote.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pegote.app.Nav
import com.pegote.app.Screen
import com.pegote.app.data.Emojis
import com.pegote.app.data.EmojiInfo
import com.pegote.app.data.Fluent
import com.pegote.app.data.Net
import com.pegote.app.data.Noto
import com.pegote.app.data.NotoEmoji
import com.pegote.app.data.Pack
import com.pegote.app.data.SignalPack
import com.pegote.app.data.SignalStickers
import com.pegote.app.data.Store
import com.pegote.app.media.Importer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

// ---------------- Elementos descargables ----------------

sealed interface ExploreItem {
    val key: String
    val emoji: String

    data class NotoItem(val code: String, override val emoji: String) : ExploreItem { override val key = "noto:$code" }
    data class FluentItem(val code: String, override val emoji: String) : ExploreItem { override val key = "fluent:$code" }
    data class SignalItem(val packId: String, val packKey: String, val stickerId: Int, override val emoji: String) : ExploreItem {
        override val key = "signal:$packId:$stickerId"
    }
}

/** Descarga y convierte al formato de WhatsApp. */
suspend fun ExploreItem.toSticker(ctx: Context): ByteArray? = withContext(Dispatchers.IO) {
    try {
        when (this@toSticker) {
            is ExploreItem.NotoItem -> {
                val webp = runCatching { Net.get(ctx, Noto.webp(code)) }.getOrNull()
                webp?.let { Importer.animatedAsIs(it) } ?: Importer.fromGif(Net.get(ctx, Noto.gif(code)))
            }
            is ExploreItem.FluentItem -> Importer.still(Fluent.get(ctx, code))?.first
            is ExploreItem.SignalItem -> {
                val raw = SignalStickers.sticker(ctx, packId, packKey, stickerId)
                Importer.animatedAsIs(raw) ?: Importer.still(raw)?.first
            }
        }
    } catch (e: Exception) {
        null
    }
}

// ---------------- Imágenes de internet con caché ----------------

private val memCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@Composable
fun NetImage(key: String, modifier: Modifier = Modifier, size: Int = 160, loader: suspend () -> ByteArray) {
    val bmp by produceState(memCache.get(key), key) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val b = loader()
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)
                var s = 1
                while (o.outWidth / (s * 2) >= size && o.outHeight / (s * 2) >= size) s *= 2
                BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
                    ?.also { memCache.put(key, it) }
            } catch (e: Exception) {
                null
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Box(Modifier.size(18.dp).clip(RoundedCornerShape(9.dp)).background(Pop.Ink.copy(alpha = 0.08f)))
    }
}

fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

// ---------------- Pestaña Explorar ----------------

@Composable
fun ExploreTab(nav: Nav) {
    var source by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val selection = remember { mutableStateMapOf<String, ExploreItem>() }
    var adding by remember { mutableStateOf<List<ExploreItem>?>(null) }
    val ctx = LocalContext.current
    val adult = remember { SignalStickers.showAdult(ctx) }
    if (!adult && source == 3) source = 0

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ComicChip("📦 Packs de Signal", source == 0, Pop.Sky) { source = 0 }
            ComicChip("🎞️ Emojis animados", source == 1, Pop.Pink) { source = 1 }
            ComicChip("🧸 Emojis 3D", source == 2, Pop.Mint) { source = 2 }
            // Pestaña aparte para +18 (solo si se activó en Ajustes): así no se mezclan con el resto.
            if (adult) ComicChip("🔞 +18", source == 3, Pop.Red) { source = 3 }
        }
        ComicField(
            query, { query = it.take(40) },
            if (source == 0 || source == 3) "Buscar packs (gato, meme, anime…)" else "Buscar emoji (risa, corazón, perro…)",
            Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
        )
        Box(Modifier.weight(1f)) {
            when (source) {
                0 -> SignalList(nav, query, adultOnly = false)
                3 -> SignalList(nav, query, adultOnly = true)
                1 -> NotoGrid(query, selection)
                else -> FluentGrid(query, selection)
            }
        }
        if (selection.isNotEmpty() && (source == 1 || source == 2)) {
            Row(
                Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ComicButton("Quitar", small = true, color = Pop.White) { selection.clear() }
                ComicButton("Añadir ${selection.size} a un pack", Modifier.weight(1f), color = Pop.Red, textColor = Pop.White) {
                    adding = selection.values.toList()
                }
            }
        }
    }
    adding?.let { items ->
        AddToPackFlow(nav, items, suggestedName = if (source == 1) "Emojis animados" else "Emojis 3D") {
            adding = null; selection.clear()
        }
    }
}

@Composable
private fun Credit(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 11.sp, color = Pop.Ink, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Loading(error: String?) {
    Box(Modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.Center) {
        if (error != null) SpeechBubble { Text(error, fontWeight = FontWeight.Bold) } else CircularProgressIndicator(color = Pop.Ink)
    }
}

@Composable
private fun SignalList(nav: Nav, query: String, adultOnly: Boolean) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val packs by produceState(SignalStickers.cached(ctx)) {
        if (value != null) return@produceState
        value = try { SignalStickers.list(ctx) } catch (e: Exception) { error = "No hay conexión con la galería. Prueba más tarde."; null }
    }
    val loaded = packs ?: return Loading(error)
    val all = remember(loaded, adultOnly) { loaded.filter { it.nsfw == adultOnly } }
    val q = norm(query.trim())
    val shown = remember(all, q) {
        if (q.isEmpty()) all else all.filter { p -> norm(p.title).contains(q) || norm(p.author).contains(q) || p.tags.any { norm(it).contains(q) } }
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 40.dp)) {
        item { Credit(SignalStickers.CREDIT + " · ${shown.size} packs") }
        items(shown, key = { it.id }) { p ->
            Row(
                Modifier.padding(vertical = 6.dp).fillMaxWidth().comic(Pop.White, corner = 14.dp, shadow = 4.dp)
                    .clickable { nav.go(Screen.SignalPack(p.id, p.key, p.title, p.author)) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NetImage("sig:${p.id}:${p.coverId}", Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).checker(6.dp), 128) {
                    SignalStickers.sticker(ctx, p.id, p.key, p.coverId)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title, fontFamily = Bangers, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.author, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Pop.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        if (p.featured) Badge("⭐ DESTACADO", Pop.Yellow)
                        if (p.animated) Badge("ANIMADO", Pop.Pink)
                        if (p.nsfw) Badge("+18", Pop.Red)
                    }
                }
            }
        }
    }
}

@Composable
fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.comic(color, corner = 5.dp, shadow = 1.dp, border = 1.5.dp).padding(horizontal = 6.dp, vertical = 1.dp)) {
        Text(text, fontFamily = Bangers, fontSize = 12.sp)
    }
}

@Composable
private fun SelTile(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(4.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Pop.Yellow else Pop.White.copy(alpha = 0.75f))
            .border(if (selected) 3.dp else 1.5.dp, Pop.Ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (selected) Text("✓", Modifier.align(Alignment.TopEnd), fontWeight = FontWeight.Black, fontSize = 14.sp)
    }
}

@Composable
private fun NotoGrid(query: String, sel: SnapshotStateMap<String, ExploreItem>) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val list by produceState(Noto.cached) {
        if (value != null) return@produceState
        value = try { Noto.list(ctx) } catch (e: Exception) { error = "No he podido cargar la lista. ¿Hay conexión?"; null }
    }
    val all = list ?: return Loading(error)
    val q = norm(query.trim())
    val shown = remember(all, q) { if (q.isEmpty()) all else all.filter { norm(it.name).contains(q) || it.char == query.trim() } }
    var preview by remember { mutableStateOf<NotoEmoji?>(null) }
    LazyVerticalGrid(GridCells.Adaptive(68.dp), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 30.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Credit(Noto.CREDIT + ". Toca para elegir; mantén pulsado para verlo moverse.")
        }
        items(shown, key = { it.code }) { e ->
            val k = "noto:${e.code}"
            Box(
                Modifier.padding(4.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (k in sel) Pop.Yellow else Pop.White.copy(alpha = 0.75f))
                    .border(if (k in sel) 3.dp else 1.5.dp, Pop.Ink, RoundedCornerShape(12.dp))
                    .pointerInput(e.code) {
                        detectTapGestures(
                            onTap = { if (k in sel) sel.remove(k) else sel[k] = ExploreItem.NotoItem(e.code, e.char) },
                            onLongPress = { preview = e },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(e.char, fontSize = 32.sp)
                if (k in sel) Text("✓", Modifier.align(Alignment.TopEnd).padding(4.dp), fontWeight = FontWeight.Black, fontSize = 14.sp)
            }
        }
    }
    preview?.let { e ->
        ComicDialog(e.name.ifBlank { "Emoji" }, { preview = null }) {
            val bytes by produceState<ByteArray?>(null, e.code) {
                value = try { Net.get(ctx, Noto.webp(e.code)) } catch (x: Exception) { null }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(14.dp)).checker(), contentAlignment = Alignment.Center) {
                if (bytes == null) CircularProgressIndicator(color = Pop.Ink) else AnimatedSticker(bytes, Modifier.fillMaxSize().padding(16.dp))
            }
            VSpace(12.dp)
            ComicButton(if ("noto:${e.code}" in sel) "Quitar de la selección" else "Elegir", Modifier.fillMaxWidth(), color = Pop.Yellow) {
                val k = "noto:${e.code}"
                if (k in sel) sel.remove(k) else sel[k] = ExploreItem.NotoItem(e.code, e.char)
                preview = null
            }
        }
    }
}

@Composable
private fun FluentGrid(query: String, sel: SnapshotStateMap<String, ExploreItem>) {
    val ctx = LocalContext.current
    val all = remember { Fluent.list(ctx) }
    val q = norm(query.trim())
    val shown: List<EmojiInfo> = remember(all, q) {
        if (q.isEmpty()) all else all.filter { norm(it.es).contains(q) || norm(it.en).contains(q) || it.char == query.trim() }
    }
    LazyVerticalGrid(GridCells.Adaptive(76.dp), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 30.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Credit(Fluent.CREDIT) }
        items(shown, key = { it.code }) { e ->
            val k = "fluent:${e.code}"
            SelTile(k in sel, { if (k in sel) sel.remove(k) else sel[k] = ExploreItem.FluentItem(e.code, e.char) }) {
                NetImage(k, Modifier.fillMaxSize(), 128) { Fluent.get(ctx, e.code) }
            }
        }
    }
}

// ---------------- Pantalla de un pack de Signal ----------------

@Composable
fun SignalPackScreen(nav: Nav, id: String, key: String, title: String, author: String) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val manifest by produceState<com.pegote.app.data.SignalManifest?>(null, id) {
        value = try { SignalStickers.manifest(ctx, id, key) } catch (e: Exception) { error = "No he podido abrir este pack."; null }
    }
    val sel = remember { mutableStateMapOf<String, ExploreItem>() }
    var adding by remember { mutableStateOf<List<ExploreItem>?>(null) }
    Box(Modifier.fillMaxSize()) {
        Halftone(base = Pop.Sky, dot = Pop.Ink.copy(alpha = 0.10f))
        Column(Modifier.fillMaxSize()) {
            ComicTopBar(title, onBack = { nav.back() })
            Text("de $author", Modifier.padding(horizontal = 20.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val m = manifest
            if (m == null) { Box(Modifier.weight(1f)) { Loading(error) }; return@Column }
            val items = m.stickers.map { ExploreItem.SignalItem(id, key, it.id, it.emoji) }
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                items(items, key = { it.key }) { it2 ->
                    SelTile(it2.key in sel, { if (it2.key in sel) sel.remove(it2.key) else sel[it2.key] = it2 }) {
                        NetImage("sig:$id:${it2.stickerId}", Modifier.fillMaxSize(), 160) { SignalStickers.sticker(ctx, id, key, it2.stickerId) }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(Pop.Paper).navigationBarsPadding().padding(14.dp)) {
                Text(
                    "${m.stickers.size} stickers" + if (m.stickers.size > Pack.MAX_STICKERS) " (WhatsApp admite ${Pack.MAX_STICKERS} por pack)" else "",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                )
                VSpace(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ComicButton(if (sel.isEmpty()) "Elegir todos" else "Ninguno", small = true, color = Pop.White) {
                        if (sel.isEmpty()) items.forEach { sel[it.key] = it } else sel.clear()
                    }
                    ComicButton(
                        if (sel.isEmpty()) "Importar pack" else "Añadir ${sel.size}", Modifier.weight(1f),
                        color = Pop.Red, textColor = Pop.White,
                    ) { adding = if (sel.isEmpty()) items else sel.values.toList() }
                }
            }
        }
    }
    adding?.let { list ->
        AddToPackFlow(nav, list, suggestedName = title, suggestedAuthor = author) { adding = null; sel.clear() }
    }
}

// ---------------- Añadir a un pack (elegir destino + progreso) ----------------

@Composable
fun AddToPackFlow(
    nav: Nav,
    items: List<ExploreItem>,
    suggestedName: String,
    suggestedAuthor: String = "Pegote",
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val db by store.db.collectAsState()
    var target by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var newName by remember { mutableStateOf<String?>(null) }

    if (target == null && newName == null) {
        ComicDialog("¿A qué pack?", onDone) {
            ComicButton("➕ Pack nuevo", Modifier.fillMaxWidth(), color = Pop.Yellow) { newName = suggestedName }
            VSpace(8.dp)
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(db.packs.filter { it.stickers.size < Pack.MAX_STICKERS }.reversed(), key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).comic(Pop.White, corner = 10.dp, shadow = 3.dp, border = 2.dp)
                            .clickable { target = p.id }.padding(12.dp),
                    ) {
                        Text(p.name, fontFamily = Bangers, fontSize = 19.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Text("${p.stickers.size}/${Pack.MAX_STICKERS}", fontSize = 12.sp, color = Pop.Muted)
                    }
                }
            }
        }
    } else if (target == null) {
        TextInputDialog("Nombre del pack", newName ?: "", "Nombre", { newName = null }) { n ->
            target = store.createPack(n.ifBlank { suggestedName }, suggestedAuthor).id
        }
    } else {
        val packId = target!!
        LaunchedEffect(packId) {
            var added = 0
            var failed = 0
            var full = false
            for ((i, it) in items.withIndex()) {
                val p = store.pack(packId) ?: break
                if (p.stickers.size >= Pack.MAX_STICKERS) { full = true; break }
                val webp = it.toSticker(ctx)
                if (webp == null) failed++
                else withContext(Dispatchers.IO) {
                    val emoji = it.emoji.takeIf { e -> e.isNotBlank() } ?: "😀"
                    if (store.addSticker(packId, webp, listOf(emoji), Importer.trayFrom(webp))) added++
                }
                progress = (i + 1f) / items.size
            }
            nav.say(
                buildString {
                    append("Añadidos $added")
                    if (failed > 0) append(" · $failed no se pudieron descargar")
                    if (full) append(" · el pack se llenó (máx. ${Pack.MAX_STICKERS})")
                },
            )
            onDone()
            nav.go(Screen.PackDetail(packId))
        }
        ComicDialog("¡Descargando!", {}) {
            Text("${(progress * items.size).toInt()} de ${items.size}", fontWeight = FontWeight.Black)
            VSpace(10.dp)
            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = Pop.Red, trackColor = Pop.Ink.copy(alpha = 0.15f))
        }
    }
}
