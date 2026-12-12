package com.pegote.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** Miniatura estática de un archivo (primer fotograma si es animado). */
@Composable
fun FileThumb(file: File?, modifier: Modifier = Modifier, key: Any? = null, size: Int = 256) {
    // Caché en memoria: al hacer scroll o volver a una pantalla no se vuelve a decodificar.
    val ck = file?.let { "${it.path}:${it.lastModified()}:$size" }
    val bmp by produceState(ck?.let { thumbCache.get(it) }, ck, key) {
        if (value != null || file == null || ck == null) return@produceState
        value = withContext(Dispatchers.IO) { decodeSampled(file, size)?.also { thumbCache.put(ck, it) } }
    }
    bmp?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Fit) }
}

private val thumbCache = object : android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

fun decodeSampled(file: File, size: Int): Bitmap? {
    if (!file.exists()) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= size && o.outHeight / (s * 2) >= size) s *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
}

/** Reproduce un WebP animado (o muestra uno fijo) a partir de bytes o de un archivo. */
@Composable
fun AnimatedSticker(bytes: ByteArray?, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { v ->
            if (bytes == null) { v.setImageDrawable(null); return@AndroidView }
            val d = try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
            } catch (e: Exception) {
                null
            }
            v.setImageDrawable(d)
            (d as? AnimatedImageDrawable)?.apply { repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; start() }
        },
        modifier = modifier,
    )
}

@Composable
fun AnimatedFile(file: File, modifier: Modifier = Modifier, key: Any? = null) {
    val bytes by produceState<ByteArray?>(null, file.path, key) {
        value = withContext(Dispatchers.IO) { if (file.exists()) file.readBytes() else null }
    }
    AnimatedSticker(bytes, modifier)
    DisposableEffect(file.path) { onDispose { } }
}
