package com.pegote.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Sticker(
    val file: String,
    val emojis: List<String> = listOf("😀"),
    val animated: Boolean = false,
)

data class Pack(
    val id: String,
    val name: String,
    val author: String,
    val stickers: List<Sticker> = emptyList(),
    val trayFile: String? = null,
    val dataVersion: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val ready get() = stickers.size >= MIN_STICKERS && trayFile != null

    /**
     * WhatsApp no mezcla fijos y animados en un pack. Pegote sí: si hay alguno animado, el pack
     * se entrega como animado y los fijos se envían como animación quieta (ver StickerProvider).
     */
    val animated get() = stickers.any { it.animated }
    val mixed get() = animated && stickers.any { !it.animated }
    companion object {
        const val MIN_STICKERS = 3
        const val MAX_STICKERS = 30
    }
}

/** Clip de vídeo con audio para convertir en sticker con sonido dentro de WhatsApp. */
data class SoundClip(
    val id: String,
    val name: String,
    val file: String,
    val thumb: String,
    val durationMs: Long,
    val createdAt: Long = System.currentTimeMillis(),
)

data class Db(
    val packs: List<Pack> = emptyList(),
    val clips: List<SoundClip> = emptyList(),
)

/**
 * Todo se guarda en archivos internos de la app:
 *   pegote/db.json
 *   pegote/packs/<id>/  (stickers .webp + tray.png)
 *   pegote/clips/       (clips .mp4 + miniaturas)
 */
class Store private constructor(private val ctx: Context) {

    val root: File = File(ctx.filesDir, "pegote").apply { mkdirs() }
    val clipsDir: File get() = File(root, "clips").apply { mkdirs() }
    private val dbFile get() = File(root, "db.json")

    private val _db = MutableStateFlow(load())
    val db: StateFlow<Db> = _db

    fun packDir(id: String) = File(root, "packs/$id").apply { mkdirs() }
    fun stickerFile(packId: String, name: String) = File(packDir(packId), name)
    fun pack(id: String) = _db.value.packs.firstOrNull { it.id == id }

    @Synchronized
    fun reload() { _db.value = load() }

    @Synchronized
    private fun commit(db: Db) {
        val tmp = File(root, "db.json.tmp")
        tmp.writeText(toJson(db).toString(1))
        tmp.renameTo(dbFile)
        _db.value = db
    }

    @Synchronized
    fun createPack(name: String, author: String): Pack {
        val id = "p" + UUID.randomUUID().toString().replace("-", "").take(16)
        val p = Pack(id, name.trim().ifEmpty { "Mi pack" }, author.trim().ifEmpty { "Pegote" })
        packDir(id)
        commit(_db.value.copy(packs = _db.value.packs + p))
        return p
    }

    @Synchronized
    fun updatePack(id: String, bumpVersion: Boolean = true, f: (Pack) -> Pack) {
        val packs = _db.value.packs.map {
            if (it.id == id) f(it).let { n -> if (bumpVersion) n.copy(dataVersion = n.dataVersion + 1) else n } else it
        }
        commit(_db.value.copy(packs = packs))
    }

    @Synchronized
    fun deletePack(id: String) {
        File(root, "packs/$id").deleteRecursively()
        commit(_db.value.copy(packs = _db.value.packs.filterNot { it.id == id }))
    }

    /** Añade un sticker ya codificado (bytes WebP). La primera vez también genera el icono del pack. */
    fun addSticker(packId: String, webp: ByteArray, emojis: List<String>, trayPng: ByteArray?): Boolean {
        val p = pack(packId) ?: return false
        if (p.stickers.size >= Pack.MAX_STICKERS) return false
        val name = "s" + System.currentTimeMillis().toString(36) + ".webp"
        stickerFile(packId, name).writeBytes(webp)
        var tray = p.trayFile
        if (tray == null && trayPng != null) {
            tray = "tray_" + System.currentTimeMillis().toString(36) + ".png"
            stickerFile(packId, tray).writeBytes(trayPng)
        }
        val t = tray
        val anim = com.pegote.app.media.WebpAnim.isAnimated(webp)
        updatePack(packId) { it.copy(stickers = it.stickers + Sticker(name, emojis.ifEmpty { listOf("😀") }, anim), trayFile = t) }
        return true
    }

    /** Sustituye un sticker ya existente (al volver a editarlo). */
    fun replaceSticker(packId: String, file: String, webp: ByteArray) {
        val name = "s" + System.currentTimeMillis().toString(36) + ".webp"
        stickerFile(packId, name).writeBytes(webp)
        stickerFile(packId, file).delete()
        stickerFile(packId, animName(file)).delete()
        val anim = com.pegote.app.media.WebpAnim.isAnimated(webp)
        updatePack(packId) {
            it.copy(stickers = it.stickers.map { s -> if (s.file == file) s.copy(file = name, animated = anim) else s })
        }
    }

    fun setTray(packId: String, trayPng: ByteArray) {
        val p = pack(packId) ?: return
        val name = "tray_" + System.currentTimeMillis().toString(36) + ".png"
        stickerFile(packId, name).writeBytes(trayPng)
        p.trayFile?.let { stickerFile(packId, it).delete() }
        updatePack(packId) { it.copy(trayFile = name) }
    }

    fun removeSticker(packId: String, file: String) {
        stickerFile(packId, file).delete()
        stickerFile(packId, animName(file)).delete()
        updatePack(packId) { it.copy(stickers = it.stickers.filterNot { s -> s.file == file }) }
    }

    fun setEmojis(packId: String, file: String, emojis: List<String>) {
        updatePack(packId) {
            it.copy(stickers = it.stickers.map { s -> if (s.file == file) s.copy(emojis = emojis.ifEmpty { listOf("😀") }) else s })
        }
    }

    fun moveSticker(packId: String, from: Int, to: Int) {
        updatePack(packId) {
            val l = it.stickers.toMutableList()
            if (from !in l.indices || to !in l.indices) return@updatePack it
            l.add(to, l.removeAt(from))
            it.copy(stickers = l)
        }
    }

    @Synchronized
    fun addClip(clip: SoundClip) = commit(_db.value.copy(clips = listOf(clip) + _db.value.clips))

    @Synchronized
    fun renameClip(id: String, name: String) =
        commit(_db.value.copy(clips = _db.value.clips.map { if (it.id == id) it.copy(name = name) else it }))

    @Synchronized
    fun deleteClip(id: String) {
        _db.value.clips.firstOrNull { it.id == id }?.let {
            File(clipsDir, it.file).delete(); File(clipsDir, it.thumb).delete()
        }
        commit(_db.value.copy(clips = _db.value.clips.filterNot { it.id == id }))
    }

    /** Usado al restaurar: fusiona packs y clips (los de la copia sustituyen a los que tengan el mismo id). */
    @Synchronized
    fun merge(other: Db) {
        val ids = other.packs.map { it.id }.toSet()
        val cids = other.clips.map { it.id }.toSet()
        commit(
            Db(
                packs = _db.value.packs.filterNot { it.id in ids } + other.packs.map { it.copy(dataVersion = it.dataVersion + 1) },
                clips = other.clips + _db.value.clips.filterNot { it.id in cids },
            )
        )
    }

    private fun load(): Db = try {
        if (dbFile.exists()) fromJson(JSONObject(dbFile.readText())) else Db()
    } catch (e: Exception) {
        Db()
    }

    companion object {
        /** Nombre de la versión "animación quieta" de un sticker fijo. */
        fun animName(file: String) = file.removeSuffix(".webp") + "_a.webp"

        @Volatile private var instance: Store? = null
        fun get(ctx: Context): Store =
            instance ?: synchronized(this) { instance ?: Store(ctx.applicationContext).also { instance = it } }

        fun toJson(db: Db): JSONObject = JSONObject().apply {
            put("version", 1)
            put("packs", JSONArray().apply {
                db.packs.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id); put("name", p.name); put("author", p.author)
                        put("tray", p.trayFile ?: "")
                        put("dataVersion", p.dataVersion); put("createdAt", p.createdAt)
                        put("stickers", JSONArray().apply {
                            p.stickers.forEach { s ->
                                put(JSONObject().apply {
                                    put("file", s.file); put("emojis", JSONArray(s.emojis)); put("animated", s.animated)
                                })
                            }
                        })
                    })
                }
            })
            put("clips", JSONArray().apply {
                db.clips.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id); put("name", c.name); put("file", c.file); put("thumb", c.thumb)
                        put("durationMs", c.durationMs); put("createdAt", c.createdAt)
                    })
                }
            })
        }

        fun fromJson(o: JSONObject): Db {
            val packs = mutableListOf<Pack>()
            o.optJSONArray("packs")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.getJSONObject(i)
                    val st = mutableListOf<Sticker>()
                    val legacyAnimated = p.optBoolean("animated")
                    p.optJSONArray("stickers")?.let { sa ->
                        for (j in 0 until sa.length()) {
                            val s = sa.getJSONObject(j)
                            val em = mutableListOf<String>()
                            s.optJSONArray("emojis")?.let { ea -> for (k in 0 until ea.length()) em += ea.getString(k) }
                            st += Sticker(s.getString("file"), em, s.optBoolean("animated", legacyAnimated))
                        }
                    }
                    packs += Pack(
                        id = p.getString("id"), name = p.optString("name"), author = p.optString("author"),
                        stickers = st,
                        trayFile = p.optString("tray").ifEmpty { null },
                        dataVersion = p.optInt("dataVersion", 1), createdAt = p.optLong("createdAt"),
                    )
                }
            }
            val clips = mutableListOf<SoundClip>()
            o.optJSONArray("clips")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    clips += SoundClip(
                        c.getString("id"), c.optString("name"), c.getString("file"), c.optString("thumb"),
                        c.optLong("durationMs"), c.optLong("createdAt"),
                    )
                }
            }
            return Db(packs, clips)
        }
    }
}
