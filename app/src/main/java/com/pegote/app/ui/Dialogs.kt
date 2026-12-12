package com.pegote.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pegote.app.data.Pack
import java.io.File

@Composable
fun ComicDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        // Con scroll: en móviles pequeños los diálogos largos no se cortan.
        Column(
            Modifier.fillMaxWidth().comic(Pop.Paper, corner = 18.dp, shadow = 7.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(18.dp),
        ) {
            ComicTitle(title, size = 28.sp, fill = Pop.Yellow)
            VSpace(12.dp)
            content()
        }
    }
}

@Composable
fun ComicField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().comic(Pop.White, corner = 10.dp, shadow = 3.dp, border = 2.5.dp).padding(14.dp)) {
        if (value.isEmpty()) Text(hint, color = Pop.Muted, fontSize = 16.sp)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Pop.Ink),
            cursorBrush = SolidColor(Pop.Red),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun NewPackDialog(onDismiss: () -> Unit, onImport: (() -> Unit)? = null, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    ComicDialog("¡Nuevo pack!", onDismiss) {
        ComicField(name, { name = it.take(60) }, "Nombre del pack")
        VSpace(10.dp)
        ComicField(author, { author = it.take(60) }, "Autor (tu nombre)")
        VSpace(8.dp)
        Text(
            "Mezcla lo que quieras: fotos, vídeos, GIF e imágenes con efecto en el mismo pack.",
            fontSize = 13.sp, color = Pop.Muted,
        )
        VSpace(16.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            ComicButton("Cancelar", color = Pop.White, small = true, onClick = onDismiss)
            ComicButton("Crear", color = Pop.Red, textColor = Pop.White, small = true) { onCreate(name, author) }
        }
        if (onImport != null) {
            VSpace(14.dp)
            Text(
                "¿Te han pasado un pack? Impórtalo (.wastickers o .zip)",
                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Pop.Blue,
                modifier = Modifier.clickable(onClick = onImport).padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    ComicDialog(title, onDismiss) {
        Text(text, fontSize = 15.sp, color = Pop.Ink)
        VSpace(16.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            ComicButton("Cancelar", color = Pop.White, small = true, onClick = onDismiss)
            ComicButton(ok, color = Pop.Red, textColor = Pop.White, small = true, onClick = onOk)
        }
    }
}

@Composable
fun TextInputDialog(title: String, initial: String, hint: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    ComicDialog(title, onDismiss) {
        ComicField(t, { t = it.take(60) }, hint)
        VSpace(16.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            ComicButton("Cancelar", color = Pop.White, small = true, onClick = onDismiss)
            ComicButton("Vale", color = Pop.Yellow, small = true) { onOk(t) }
        }
    }
}

val EMOJIS = listOf(
    "😀", "😂", "🤣", "😍", "🥰", "😘", "😎", "🤩", "🥳", "😇", "🙃", "😉",
    "😜", "🤪", "🤔", "🤨", "😐", "🙄", "😏", "😴", "🤤", "😱", "😭", "😢",
    "😡", "🤬", "🤯", "😳", "🥺", "🤗", "🤭", "🤫", "😬", "🤢", "🤮", "🥴",
    "👍", "👎", "👏", "🙌", "🙏", "💪", "👋", "🤝", "✌️", "🤞", "👌", "🫶",
    "❤️", "💔", "🔥", "✨", "💯", "🎉", "💩", "👀", "💀", "🤡", "👻", "🐱",
    "🐶", "🍕", "🍺", "☕", "⚽", "🎂", "😺", "🙈", "💤", "❓", "‼️", "✅",
)

@Composable
fun EmojiPickerDialog(initial: List<String>, onDismiss: () -> Unit, onOk: (List<String>) -> Unit) {
    val sel = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    ComicDialog("Emojis", onDismiss) {
        Text("WhatsApp usa hasta 3 emojis para sugerir el sticker al escribir.", fontSize = 13.sp, color = Pop.Muted)
        VSpace(10.dp)
        LazyVerticalGrid(GridCells.Fixed(6), Modifier.heightIn(max = 300.dp)) {
            items(EMOJIS) { e ->
                val on = e in sel
                Box(
                    Modifier.padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (on) Pop.Yellow else Pop.Paper)
                        .border(if (on) 2.5.dp else 0.dp, Pop.Ink, RoundedCornerShape(10.dp))
                        .clickable {
                            if (on) sel.remove(e) else if (sel.size < 3) sel.add(e) else { sel.removeAt(0); sel.add(e) }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 24.sp) }
            }
        }
        VSpace(14.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(sel.joinToString(" ").ifEmpty { "—" }, fontSize = 22.sp, modifier = Modifier.weight(1f))
            ComicButton("Vale", color = Pop.Yellow, small = true) { onOk(sel.toList()) }
        }
    }
}

/** Elegir un sticker de cualquier pack (para hacerlo con sonido). */
@Composable
fun StickerPickerDialog(packs: List<Pack>, dirOf: (String) -> File, onDismiss: () -> Unit, onPick: (Pack, String) -> Unit) {
    ComicDialog("Elige un sticker", onDismiss) {
        val all = packs.flatMap { p -> p.stickers.map { p to it.file } }
        if (all.isEmpty()) {
            Text("Aún no tienes stickers. Crea un pack primero.", color = Pop.Ink)
        } else {
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 380.dp)) {
                items(all) { (p, f) ->
                    Box(
                        Modifier.padding(4.dp).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).checker(6.dp)
                            .border(2.dp, Pop.Ink, RoundedCornerShape(10.dp)).clickable { onPick(p, f) }
                            .padding(4.dp),
                    ) { FileThumb(File(dirOf(p.id), f), Modifier.size(80.dp), size = 128) }
                }
            }
        }
    }
}
