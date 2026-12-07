package com.pegote.app.wa

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.pegote.app.BuildConfig
import com.pegote.app.data.Pack
import com.pegote.app.data.Store
import com.pegote.app.media.WebpAnim
import java.io.File

/**
 * Proveedor que WhatsApp consulta para leer los packs (mismo contrato que la app de ejemplo
 * oficial github.com/WhatsApp/stickers). Solo WhatsApp puede leerlo (readPermission del manifiesto).
 */
class StickerProvider : ContentProvider() {

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        val a = BuildConfig.STICKER_AUTHORITY
        addURI(a, METADATA, ALL_PACKS)
        addURI(a, "$METADATA/*", ONE_PACK)
        addURI(a, "$STICKERS/*", PACK_STICKERS)
        addURI(a, "$STICKERS_ASSET/*/*", STICKER_FILE)
    }

    override fun onCreate(): Boolean = true

    private fun store() = Store.get(context!!).also { it.reload() }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor? {
        val db = store().db.value
        return when (matcher.match(uri)) {
            ALL_PACKS -> packsCursor(db.packs.filter { it.ready })
            ONE_PACK -> packsCursor(db.packs.filter { it.id == uri.lastPathSegment && it.ready })
            PACK_STICKERS -> {
                val c = MatrixCursor(arrayOf(STICKER_FILE_NAME, STICKER_EMOJI, STICKER_ACCESSIBILITY))
                db.packs.firstOrNull { it.id == uri.lastPathSegment }?.stickers?.forEach {
                    c.addRow(arrayOf<Any>(it.file, it.emojis.joinToString(","), ""))
                }
                c
            }
            else -> throw IllegalArgumentException("URI desconocida: $uri")
        }
    }

    private fun packsCursor(packs: List<Pack>): Cursor {
        val c = MatrixCursor(
            arrayOf(
                PACK_ID, PACK_NAME, PACK_PUBLISHER, PACK_ICON, ANDROID_STORE, IOS_STORE,
                PUBLISHER_EMAIL, PUBLISHER_WEBSITE, PRIVACY_POLICY, LICENSE, IMAGE_DATA_VERSION,
                AVOID_CACHE, ANIMATED,
            )
        )
        packs.forEach { p ->
            c.addRow(
                arrayOf<Any>(
                    p.id, p.name, p.author, p.trayFile ?: "", "", "", "", "", "", "",
                    p.dataVersion.toString(), 0, if (p.animated) 1 else 0,
                )
            )
        }
        return c
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (matcher.match(uri) != STICKER_FILE) return null
        val seg = uri.pathSegments
        val packId = seg[seg.size - 2]
        val name = seg.last()
        // Sin rutas raras: solo nombres de archivo simples dentro de la carpeta del pack.
        if (name.contains('/') || name.contains("..") || packId.contains("..")) return null
        val store = Store.get(context!!)
        var f = File(store.root, "packs/$packId/$name")
        if (!f.exists()) return null
        // Pack mezclado: los stickers fijos se entregan como animación de 2 fotogramas iguales.
        val pack = store.db.value.packs.firstOrNull { it.id == packId }
        val sticker = pack?.stickers?.firstOrNull { it.file == name }
        if (pack != null && pack.animated && sticker != null && !sticker.animated) {
            val a = File(store.root, "packs/$packId/${Store.animName(name)}")
            if (!a.exists() || a.lastModified() < f.lastModified()) {
                val still = f.readBytes()
                a.writeBytes(WebpAnim.assemble(listOf(still, still), listOf(1000, 1000), 512, 512))
            }
            f = a
        }
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        ALL_PACKS -> "vnd.android.cursor.dir/vnd.${BuildConfig.STICKER_AUTHORITY}.$METADATA"
        ONE_PACK -> "vnd.android.cursor.item/vnd.${BuildConfig.STICKER_AUTHORITY}.$METADATA"
        PACK_STICKERS -> "vnd.android.cursor.dir/vnd.${BuildConfig.STICKER_AUTHORITY}.$STICKERS"
        STICKER_FILE -> if (uri.lastPathSegment?.endsWith(".png") == true) "image/png" else "image/webp"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        const val METADATA = "metadata"
        const val STICKERS = "stickers"
        const val STICKERS_ASSET = "stickers_asset"
        private const val ALL_PACKS = 1
        private const val ONE_PACK = 2
        private const val PACK_STICKERS = 3
        private const val STICKER_FILE = 4

        const val PACK_ID = "sticker_pack_identifier"
        const val PACK_NAME = "sticker_pack_name"
        const val PACK_PUBLISHER = "sticker_pack_publisher"
        const val PACK_ICON = "sticker_pack_icon"
        const val ANDROID_STORE = "android_play_store_link"
        const val IOS_STORE = "ios_app_download_link"
        const val PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val PRIVACY_POLICY = "sticker_pack_privacy_policy_website"
        const val LICENSE = "sticker_pack_license_agreement_website"
        const val IMAGE_DATA_VERSION = "image_data_version"
        const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val ANIMATED = "animated_sticker_pack"
        const val STICKER_FILE_NAME = "sticker_file_name"
        const val STICKER_EMOJI = "sticker_emoji"
        const val STICKER_ACCESSIBILITY = "sticker_accessibility_text"
    }
}
