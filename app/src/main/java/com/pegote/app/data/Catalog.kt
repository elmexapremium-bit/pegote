package com.pegote.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Descargas con caché en disco (se limpia sola si crece mucho). */
object Net {
    private val limit = Semaphore(6)

    private fun cacheFile(ctx: Context, url: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(ctx.cacheDir, "net").apply { mkdirs() }, h)
    }

    suspend fun get(ctx: Context, url: String, maxAgeMs: Long = Long.MAX_VALUE): ByteArray = withContext(Dispatchers.IO) {
        val f = cacheFile(ctx, url)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < maxAgeMs) return@withContext f.readBytes()
        val bytes = try {
            limit.withPermit { download(url) }
        } catch (e: Exception) {
            if (f.exists()) return@withContext f.readBytes() // sin conexión: lo último que hubiera
            throw e
        }
        f.writeBytes(bytes)
        trim(ctx)
        bytes
    }

    fun download(url: String): ByteArray {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("User-Agent", "Pegote")
        }
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private var lastTrim = 0L
    private fun trim(ctx: Context) {
        if (System.currentTimeMillis() - lastTrim < 60_000) return
        lastTrim = System.currentTimeMillis()
        val files = File(ctx.cacheDir, "net").listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total < 150L * 1024 * 1024) return
        files.sortedBy { it.lastModified() }.forEach { if (total > 100L * 1024 * 1024) { total -= it.length(); it.delete() } }
    }
}

/** Emoji con nombre en español (lista incluida en la app). */
data class EmojiInfo(val code: String, val char: String, val es: String, val en: String)

object Emojis {
    @Volatile private var list: List<EmojiInfo>? = null
    fun all(ctx: Context): List<EmojiInfo> = list ?: synchronized(this) {
        list ?: run {
            val arr = JSONArray(ctx.assets.open("emojis.json").bufferedReader().use { it.readText() })
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                EmojiInfo(o.getString("c"), o.getString("e"), o.getString("es"), o.getString("en"))
            }.also { list = it }
        }
    }

    fun byCode(ctx: Context): Map<String, EmojiInfo> = all(ctx).associateBy { it.code.replace("-fe0f", "") }
}

// ---------------- Noto: emojis animados de Google (CC BY 4.0) ----------------

data class NotoEmoji(val code: String, val char: String, val name: String)

object Noto {
    const val CREDIT = "Emojis animados Noto © Google, licencia CC BY 4.0"
    fun webp(code: String) = "https://fonts.gstatic.com/s/e/notoemoji/latest/$code/512.webp"
    fun gif(code: String) = "https://fonts.gstatic.com/s/e/notoemoji/latest/$code/512.gif"

    @Volatile var cached: List<NotoEmoji>? = null

    suspend fun list(ctx: Context): List<NotoEmoji> = cached ?: load(ctx).also { cached = it }

    private suspend fun load(ctx: Context): List<NotoEmoji> {
        val json = JSONObject(String(Net.get(ctx, "https://googlefonts.github.io/noto-emoji-animation/data/api.json", 7 * 86_400_000L)))
        val names = Emojis.byCode(ctx)
        val icons = json.getJSONArray("icons")
        return List(icons.length()) { i ->
            val o = icons.getJSONObject(i)
            val code = o.getString("codepoint")
            val key = code.replace('_', '-').replace("-fe0f", "")
            val info = names[key]
            val char = info?.char ?: code.split('_').joinToString("") { String(Character.toChars(it.toInt(16))) }
            val tag = o.optJSONArray("tags")?.optString(0)?.trim(':')?.replace('-', ' ') ?: ""
            NotoEmoji(code, char, info?.es ?: tag)
        }
    }
}

// ---------------- Fluent Emoji 3D de Microsoft (MIT) ----------------

object Fluent {
    const val CREDIT = "Fluent Emoji 3D © Microsoft, licencia MIT"
    fun url(code: String) = "https://fluent-emoji.ciffelia.com/${code}_3d.webp"

    /** Algunos nombres llevan fe0f y otros no: se prueban las dos formas. */
    suspend fun get(ctx: Context, code: String): ByteArray = try {
        Net.get(ctx, url(code))
    } catch (e: Exception) {
        val alt = if (code.contains("-fe0f")) code.replace("-fe0f", "") else "$code-fe0f"
        Net.get(ctx, url(alt))
    }

    fun list(ctx: Context): List<EmojiInfo> = Emojis.all(ctx).filterNot { e ->
        // Fluent no tiene banderas de países.
        e.code.split('-').any { it.toInt(16) in 0x1F1E6..0x1F1FF } || e.code.startsWith("1f3f4-e00")
    }
}

// ---------------- Galería comunitaria de packs de Signal ----------------

data class SignalPack(
    val id: String,
    val key: String,
    val title: String,
    val author: String,
    val coverId: Int,
    val animated: Boolean,
    val tags: List<String>,
    val featured: Boolean,
    val views: Int,
    val nsfw: Boolean = false,
)

data class SignalSticker(val id: Int, val emoji: String)
data class SignalManifest(val title: String, val author: String, val stickers: List<SignalSticker>)

object SignalStickers {
    const val CREDIT = "Packs de la galería comunitaria signalstickers.org; los dibujos son de sus autores (uso personal)."

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("explorar", Context.MODE_PRIVATE)
    fun showAdult(ctx: Context) = prefs(ctx).getBoolean("adultos", false)
    fun setShowAdult(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("adultos", on).apply()

    @Volatile private var cache: Pair<Boolean, List<SignalPack>>? = null
    fun cached(ctx: Context): List<SignalPack>? = cache?.takeIf { it.first == showAdult(ctx) }?.second

    suspend fun list(ctx: Context): List<SignalPack> =
        cached(ctx) ?: load(ctx).also { cache = showAdult(ctx) to it }

    private suspend fun load(ctx: Context): List<SignalPack> {
        val arr = JSONArray(String(Net.get(ctx, "https://api.signalstickers.org/v2/packs", 86_400_000L)))
        val out = ArrayList<SignalPack>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val m = o.optJSONObject("manifest") ?: continue
            val meta = o.optJSONObject("meta") ?: continue
            val nsfw = meta.optBoolean("nsfw")
            if (nsfw && !showAdult(ctx)) continue
            val tags = meta.optJSONArray("tags")?.let { t -> List(t.length()) { t.getString(it) } } ?: emptyList()
            out += SignalPack(
                id = meta.getString("id"), key = meta.getString("key"),
                title = m.optString("title"), author = m.optString("author"),
                coverId = m.optInt("cover_id", 0), animated = meta.optBoolean("animated"),
                tags = tags, featured = meta.optBoolean("editorschoice"),
                views = meta.optInt("hotviews", meta.optInt("totalviews", 0)),
                nsfw = nsfw,
            )
        }
        return out.sortedWith(compareByDescending<SignalPack> { it.featured }.thenByDescending { it.views })
    }

    suspend fun manifest(ctx: Context, id: String, key: String): SignalManifest {
        val raw = Net.get(ctx, "https://cdn-ca.signal.org/stickers/$id/manifest.proto")
        return parsePack(decrypt(key, raw))
    }

    suspend fun sticker(ctx: Context, id: String, key: String, stickerId: Int): ByteArray =
        decrypt(key, Net.get(ctx, "https://cdn-ca.signal.org/stickers/$id/full/$stickerId"))

    // HKDF-SHA256(clave, sal = 32 ceros, "Sticker Pack") → 32 bytes AES + 32 bytes HMAC
    private fun deriveKeys(hexKey: String): Pair<ByteArray, ByteArray> {
        val ikm = ByteArray(hexKey.length / 2) { hexKey.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < 64) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t); mac.update("Sticker Pack".toByteArray()); mac.update(i.toByte())
            t = mac.doFinal(); out.write(t); i++
        }
        val k = out.toByteArray()
        return k.copyOfRange(0, 32) to k.copyOfRange(32, 64)
    }

    fun decrypt(hexKey: String, data: ByteArray): ByteArray {
        require(data.size > 48) { "Datos incompletos" }
        val (aes, hmac) = deriveKeys(hexKey)
        val body = data.copyOfRange(0, data.size - 32)
        val theirMac = data.copyOfRange(data.size - 32, data.size)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(hmac, "HmacSHA256")) }.doFinal(body)
        require(MessageDigest.isEqual(mac, theirMac)) { "Firma incorrecta" }
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(aes, "AES"), IvParameterSpec(data.copyOfRange(0, 16)))
        return c.doFinal(data, 16, data.size - 48)
    }

    // Protobuf mínimo: Pack { 1 title, 2 author, 3 cover, 4 repeated Sticker { 1 id, 2 emoji } }
    private class Reader(val b: ByteArray, var p: Int = 0, val end: Int = b.size) {
        fun more() = p < end
        fun varint(): Long {
            var r = 0L; var s = 0
            while (true) {
                val x = b[p++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl s)
                if (x and 0x80 == 0) return r
                s += 7
            }
        }
        fun bytes(): Pair<Int, Int> { val n = varint().toInt(); val s = p; p += n; return s to n }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint(); 1 -> p += 8; 2 -> bytes(); 5 -> p += 4
                else -> throw IllegalStateException("protobuf")
            }
        }
    }

    private fun parseSticker(b: ByteArray, start: Int, len: Int): SignalSticker {
        val r = Reader(b, start, start + len)
        var id = 0; var emoji = ""
        while (r.more()) {
            val tag = r.varint().toInt()
            when {
                tag shr 3 == 1 && tag and 7 == 0 -> id = r.varint().toInt()
                tag shr 3 == 2 && tag and 7 == 2 -> { val (s, n) = r.bytes(); emoji = String(b, s, n) }
                else -> r.skip(tag and 7)
            }
        }
        return SignalSticker(id, emoji)
    }

    private fun parsePack(b: ByteArray): SignalManifest {
        val r = Reader(b)
        var title = ""; var author = ""
        val stickers = mutableListOf<SignalSticker>()
        while (r.more()) {
            val tag = r.varint().toInt()
            val field = tag shr 3
            if (tag and 7 != 2) { r.skip(tag and 7); continue }
            val (s, n) = r.bytes()
            when (field) {
                1 -> title = String(b, s, n)
                2 -> author = String(b, s, n)
                4 -> stickers += parseSticker(b, s, n)
            }
        }
        return SignalManifest(title, author, stickers)
    }
}
