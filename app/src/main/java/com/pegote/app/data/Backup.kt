package com.pegote.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Copias de seguridad: un .zip con db.json, los packs y los clips. */
object Backup {

    fun fileName(prefix: String = "Pegote-copia"): String =
        prefix + "-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(Date()) + ".zip"

    fun export(ctx: Context, out: OutputStream) {
        val store = Store.get(ctx)
        val root = store.root
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("pegote.json"))
            zip.write(JSONObject().put("app", "Pegote").put("fecha", System.currentTimeMillis()).toString().toByteArray())
            zip.closeEntry()
            root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(root).path))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    class Restored(val packs: Int, val stickers: Int, val clips: Int)

    fun restore(ctx: Context, input: InputStream): Restored {
        val store = Store.get(ctx)
        val tmp = File(ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var isPegote = false
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == "pegote.json") isPegote = true
                val f = File(tmp, e.name)
                // Evita rutas que salgan de la carpeta (zip slip).
                if (!f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue
                if (e.isDirectory) { f.mkdirs(); continue }
                f.parentFile?.mkdirs()
                f.outputStream().use { zip.copyTo(it) }
            }
        }
        val dbFile = File(tmp, "db.json")
        require(isPegote && dbFile.exists()) { "Este archivo no es una copia de Pegote." }
        val db = Store.fromJson(JSONObject(dbFile.readText()))
        db.packs.forEach { p ->
            val src = File(tmp, "packs/${p.id}")
            if (src.exists()) {
                val dst = File(store.root, "packs/${p.id}")
                dst.deleteRecursively()
                src.copyRecursively(dst, overwrite = true)
            }
        }
        File(tmp, "clips").takeIf { it.exists() }?.copyRecursively(store.clipsDir, overwrite = true)
        store.merge(db)
        tmp.deleteRecursively()
        return Restored(db.packs.size, db.packs.sumOf { it.stickers.size }, db.clips.size)
    }

    // ---------- Copia automática en una carpeta elegida ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)

    fun autoFolder(ctx: Context): Uri? = prefs(ctx).getString("tree", null)?.let(Uri::parse)
    fun setAutoFolder(ctx: Context, uri: Uri?) = prefs(ctx).edit().putString("tree", uri?.toString()).apply()
    fun autoDays(ctx: Context): Int = prefs(ctx).getInt("days", 0) // 0 = desactivada
    fun setAutoDays(ctx: Context, d: Int) = prefs(ctx).edit().putInt("days", d).apply()
    fun lastBackup(ctx: Context): Long = prefs(ctx).getLong("last", 0)
    fun markBackup(ctx: Context) = prefs(ctx).edit().putLong("last", System.currentTimeMillis()).apply()

    /** Hace la copia automática si toca. Guarda las 3 últimas y borra las anteriores. */
    fun autoIfDue(ctx: Context): Boolean {
        val days = autoDays(ctx)
        val tree = autoFolder(ctx) ?: return false
        if (days <= 0) return false
        if (System.currentTimeMillis() - lastBackup(ctx) < days * 86_400_000L) return false
        return try {
            writeToTree(ctx, tree)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun writeToTree(ctx: Context, tree: Uri) {
        val cr = ctx.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(cr, parent, "application/zip", fileName("Pegote-auto"))
            ?: throw IllegalStateException("No se pudo crear el archivo")
        cr.openOutputStream(doc)!!.use { export(ctx, it) }
        markBackup(ctx)
        // Limpieza: deja solo las 3 copias automáticas más recientes.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val autos = mutableListOf<Pair<String, String>>()
        cr.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith("Pegote-auto-") && name.endsWith(".zip")) autos += c.getString(0) to name
            }
        }
        autos.sortedByDescending { it.second }.drop(3).forEach { (id, _) ->
            try {
                DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, id))
            } catch (_: Exception) {
            }
        }
    }
}
