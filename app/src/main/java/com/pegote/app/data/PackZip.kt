package com.pegote.app.data

import android.content.Context
import android.graphics.BitmapFactory
import com.pegote.app.media.Encode
import com.pegote.app.media.WebpAnim
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Un pack en un solo archivo (formato .wastickers, el que usan las apps de stickers):
 * title.txt, author.txt, tray.png y los stickers .webp.
 */
object PackZip {

    fun export(ctx: Context, pack: Pack): File {
        val store = Store.get(ctx)
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val safe = pack.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "pack" }
        val out = File(dir, "$safe.wastickers")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("title.txt", pack.name.toByteArray())
            put("author.txt", pack.author.toByteArray())
            pack.trayFile?.let { put("tray.png", store.stickerFile(pack.id, it).readBytes()) }
            val emojis = StringBuilder()
            pack.stickers.forEachIndexed { i, s ->
                val n = "%02d.webp".format(i + 1)
                put(n, store.stickerFile(pack.id, s.file).readBytes())
                emojis.append(n).append('\t').append(s.emojis.joinToString(",")).append('\n')
            }
            put("emojis.txt", emojis.toString().toByteArray())
        }
        return out
    }

    /** Crea un pack nuevo a partir de un .wastickers/.zip (acepta también PNG/JPG sueltos). */
    fun import(ctx: Context, input: InputStream): Pack {
        val store = Store.get(ctx)
        var title = "Pack importado"
        var author = "Pegote"
        var tray: ByteArray? = null
        val images = sortedMapOf<String, ByteArray>()
        val emojiMap = mutableMapOf<String, List<String>>()
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val name = e.name.substringAfterLast('/')
                val lower = name.lowercase()
                val bytes = z.readBytes()
                when {
                    lower == "title.txt" -> title = String(bytes).trim().ifEmpty { title }
                    lower == "author.txt" -> author = String(bytes).trim().ifEmpty { author }
                    lower == "emojis.txt" -> String(bytes).lines().forEach { l ->
                        val parts = l.split('\t'); if (parts.size == 2) emojiMap[parts[0]] = parts[1].split(',').filter { it.isNotBlank() }
                    }
                    lower.startsWith("tray") || (tray == null && lower.endsWith(".png") && images.isEmpty() && lower.contains("icon")) -> tray = bytes
                    lower.endsWith(".webp") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> images[name] = bytes
                }
            }
        }
        require(images.isNotEmpty()) { "No hay stickers en ese archivo." }
        val pack = store.createPack(title.take(60), author.take(60))
        images.entries.take(Pack.MAX_STICKERS).forEach { (name, bytes) ->
            val webp = if (name.lowercase().endsWith(".webp") && WebpAnim.isAnimated(bytes)) bytes
            else {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@forEach
                if (name.lowercase().endsWith(".webp") && bmp.width == 512 && bmp.height == 512 && bytes.size <= 100 * 1024) bytes
                else Encode.staticSticker(bmp)
            }
            val first = BitmapFactory.decodeByteArray(webp, 0, webp.size)
            store.addSticker(pack.id, webp, emojiMap[name] ?: listOf("😀"), first?.let { Encode.tray(it) })
        }
        tray?.let { t -> BitmapFactory.decodeByteArray(t, 0, t.size)?.let { store.setTray(pack.id, Encode.tray(it)) } }
        return store.pack(pack.id)!!
    }
}
