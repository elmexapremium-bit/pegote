package com.pegote.app.wa

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.pegote.app.BuildConfig
import com.pegote.app.data.Pack

object WhatsApp {
    const val CONSUMER = "com.whatsapp"
    const val BUSINESS = "com.whatsapp.w4b"
    private const val ACTION_ENABLE = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"

    fun installed(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun installedApps(ctx: Context) = listOf(CONSUMER, BUSINESS).filter { installed(ctx, it) }

    /** Pregunta a WhatsApp si el pack ya está añadido. */
    fun isAdded(ctx: Context, packId: String): Boolean {
        val apps = installedApps(ctx)
        if (apps.isEmpty()) return false
        return apps.all { pkg ->
            val provider = if (pkg == CONSUMER) "com.whatsapp.provider.sticker_whitelist_check"
            else "com.whatsapp.w4b.provider.sticker_whitelist_check"
            try {
                val uri = Uri.Builder().scheme("content").authority(provider).appendPath("is_whitelisted")
                    .appendQueryParameter("authority", BuildConfig.STICKER_AUTHORITY)
                    .appendQueryParameter("identifier", packId).build()
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow("result")) == 1
                } ?: false
            } catch (e: Exception) {
                false
            }
        }
    }

    /** Intent para añadir el pack. Con las dos WhatsApp instaladas, se ofrece elegir. */
    fun addIntent(ctx: Context, pack: Pack): Intent? {
        val apps = installedApps(ctx)
        if (apps.isEmpty()) return null
        val base = Intent(ACTION_ENABLE).apply {
            putExtra("sticker_pack_id", pack.id)
            putExtra("sticker_pack_authority", BuildConfig.STICKER_AUTHORITY)
            putExtra("sticker_pack_name", pack.name)
        }
        return if (apps.size == 1) base.setPackage(apps.first())
        else Intent.createChooser(base, "Añadir a…")
    }

    /** Comprueba las reglas de WhatsApp antes de intentarlo. Devuelve el problema o null. */
    fun validate(pack: Pack): String? = when {
        pack.stickers.size < Pack.MIN_STICKERS -> "Un pack necesita al menos ${Pack.MIN_STICKERS} stickers."
        pack.stickers.size > Pack.MAX_STICKERS -> "Máximo ${Pack.MAX_STICKERS} stickers por pack."
        pack.trayFile == null -> "Falta el icono del pack."
        pack.name.length > 128 -> "El nombre es demasiado largo."
        else -> null
    }
}
