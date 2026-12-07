package com.pegote.app.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat
import com.pegote.app.R

/** Tipografías para los textos de los stickers (todas libres, licencia OFL). */
class StickerFont(val name: String, val res: Int?, val system: Typeface? = null) {
    val family: FontFamily = when {
        res != null -> FontFamily(Font(res))
        system == Typeface.SERIF -> FontFamily.Serif
        system == Typeface.MONOSPACE -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
}

object Fonts {
    /** Índice especial para emojis (fuente del sistema, sin contorno). */
    const val EMOJI = -1

    val all = listOf(
        StickerFont("Cómic", R.font.bangers),
        StickerFont("Normal", null, Typeface.DEFAULT_BOLD),
        StickerFont("Luckiest", R.font.f_luckiest_guy),
        StickerFont("Chewy", R.font.f_chewy),
        StickerFont("Lobster", R.font.f_lobster),
        StickerFont("Pacifico", R.font.f_pacifico),
        StickerFont("Rotulador", R.font.f_permanent_marker),
        StickerFont("Bungee", R.font.f_bungee),
        StickerFont("Anton", R.font.f_anton),
        StickerFont("Bebas", R.font.f_bebas_neue),
        StickerFont("Righteous", R.font.f_righteous),
        StickerFont("Retro 8 bits", R.font.f_press_start_2p),
        StickerFont("Terror", R.font.f_creepster),
        StickerFont("Militar", R.font.f_black_ops_one),
        StickerFont("Neón", R.font.f_monoton),
        StickerFont("Rubik Mono", R.font.f_rubik_mono_one),
        StickerFont("Máquina", R.font.f_special_elite),
        StickerFont("A mano", R.font.f_caveat),
        StickerFont("Caligrafía", R.font.f_dancing_script),
        StickerFont("Tiza", R.font.f_shadows_into_light),
        StickerFont("Serif", null, Typeface.create(Typeface.SERIF, Typeface.BOLD)),
        StickerFont("Mono", null, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)),
    )

    private val cache = HashMap<Int, Typeface>()

    fun typeface(ctx: Context, index: Int): Typeface {
        if (index == EMOJI) return Typeface.DEFAULT
        val f = all.getOrNull(index) ?: return Typeface.DEFAULT_BOLD
        return cache.getOrPut(index) {
            f.res?.let { ResourcesCompat.getFont(ctx, it) } ?: f.system ?: Typeface.DEFAULT_BOLD
        }
    }
}
