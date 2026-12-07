package com.pegote.app.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Crea el MP4 (512×512, H.264 + AAC) que WhatsApp convierte en sticker con sonido.
 * Todo con MediaCodec/MediaMuxer del sistema, sin librerías externas.
 */
object ClipMaker {

    private class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    class AudioSpec(val uri: Uri, val startMs: Long, val endMs: Long)

    const val FPS = 20
    private const val TIMEOUT = 10_000L

    fun make(
        ctx: Context,
        out: File,
        durationMs: Long,
        frameAt: (Long) -> Bitmap,
        audio: AudioSpec?,
        onProgress: (Float) -> Unit,
    ) {
        val (aFormat, aSamples) = if (audio != null) encodeAudio(ctx, audio) { onProgress(it * 0.3f) } else null to emptyList()
        val (vFormat, vSamples) = encodeVideo(durationMs, frameAt) { onProgress(0.3f + it * 0.65f) }
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val vt = muxer.addTrack(vFormat)
            val at = if (aFormat != null) muxer.addTrack(aFormat) else -1
            muxer.start()
            val info = MediaCodec.BufferInfo()
            fun write(track: Int, s: Sample) {
                val buf = ByteBuffer.wrap(s.data)
                info.set(0, s.data.size, s.ptsUs, s.flags)
                muxer.writeSampleData(track, buf, info)
            }
            vSamples.forEach { write(vt, it) }
            if (at >= 0) aSamples.forEach { if (it.ptsUs <= durationMs * 1000) write(at, it) }
            muxer.stop()
        } finally {
            muxer.release()
        }
        onProgress(1f)
    }

    // ---------- Vídeo ----------

    private fun encodeVideo(durationMs: Long, frameAt: (Long) -> Bitmap, onProgress: (Float) -> Unit): Pair<MediaFormat, List<Sample>> {
        val w = 512
        val h = 512
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val total = ((durationMs * FPS) / 1000).toInt().coerceAtLeast(1)
        val samples = mutableListOf<Sample>()
        var outFormat: MediaFormat? = null
        var frame = 0
        var inputDone = false
        var outputDone = false
        val info = MediaCodec.BufferInfo()
        val argb = IntArray(w * h)
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(TIMEOUT)
                    if (idx >= 0) {
                        if (frame >= total) {
                            codec.queueInputBuffer(idx, 0, 0, frame * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = frame * 1_000_000L / FPS
                            val bmp = frameAt(pts / 1000)
                            val scaled = if (bmp.width != w || bmp.height != h) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
                            scaled.getPixels(argb, 0, w, 0, 0, w, h)
                            if (scaled !== bmp) scaled.recycle()
                            bmp.recycle()
                            val image = codec.getInputImage(idx)!!
                            writeYuv(image, argb, w, h)
                            codec.queueInputBuffer(idx, 0, w * h * 3 / 2, pts, 0)
                            frame++
                            onProgress(frame.toFloat() / total)
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = codec.outputFormat
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val data = ByteArray(info.size)
                            buf.position(info.offset); buf.get(data)
                            samples += Sample(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            codec.stop(); codec.release()
        }
        return (outFormat ?: throw IllegalStateException("El codificador de vídeo no respondió")) to samples
    }

    private fun writeYuv(image: android.media.Image, argb: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val y = planes[0]; val u = planes[1]; val v = planes[2]
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        for (j in 0 until h) {
            for (i in 0 until w) {
                val c = argb[j * w + i]
                val a = (c ushr 24) and 0xFF
                // Lo transparente se pinta sobre blanco.
                val r = blend((c shr 16) and 0xFF, a)
                val g = blend((c shr 8) and 0xFF, a)
                val b = blend(c and 0xFF, a)
                val yy = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yb.put(j * y.rowStride + i * y.pixelStride, yy.coerceIn(0, 255).toByte())
                if (j % 2 == 0 && i % 2 == 0) {
                    val uu = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val vv = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    ub.put((j / 2) * u.rowStride + (i / 2) * u.pixelStride, uu.coerceIn(0, 255).toByte())
                    vb.put((j / 2) * v.rowStride + (i / 2) * v.pixelStride, vv.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    private fun blend(c: Int, a: Int) = (c * a + 255 * (255 - a)) / 255

    // ---------- Audio ----------

    /** Decodifica el tramo de audio (de un vídeo, una grabación o un archivo) y lo recodifica a AAC. */
    private fun encodeAudio(ctx: Context, spec: AudioSpec, onProgress: (Float) -> Unit): Pair<MediaFormat?, List<Sample>> {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, spec.uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
        }
        if (track < 0) { ex.release(); return null to emptyList() }
        ex.selectTrack(track)
        val inFmt = ex.getTrackFormat(track)
        val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val startUs = spec.startMs * 1000
        val endUs = spec.endMs * 1000
        ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val dec = MediaCodec.createDecoderByType(mime)
        dec.configure(inFmt, null, null, 0)
        dec.start()

        // 1) Todo el tramo a PCM 16 bits.
        val pcm = java.io.ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        var floatPcm = false
        try {
            while (!outDone) {
                if (!inDone) {
                    val idx = dec.dequeueInputBuffer(TIMEOUT)
                    if (idx >= 0) {
                        val buf = dec.getInputBuffer(idx)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > endUs) {
                            dec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            dec.queueInputBuffer(idx, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, TIMEOUT)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val buf = dec.getOutputBuffer(o)!!
                    if (info.size > 0 && info.presentationTimeUs >= startUs && info.presentationTimeUs <= endUs) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val raw = ByteArray(info.size); buf.get(raw)
                        pcm.write(if (floatPcm) floatTo16(raw) else raw)
                        onProgress(((info.presentationTimeUs - startUs).toFloat() / (endUs - startUs)).coerceIn(0f, 1f) * 0.5f)
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
        } finally {
            dec.stop(); dec.release(); ex.release()
        }

        // Más de 2 canales: se quedan los dos primeros.
        var pcmBytes = pcm.toByteArray()
        if (channels > 2) {
            pcmBytes = downmix(pcmBytes, channels)
            channels = 2
        }

        // 2) PCM → AAC.
        val encFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val samples = mutableListOf<Sample>()
        var outFormat: MediaFormat? = null
        val bytesPerFrame = 2 * channels
        var pos = 0
        inDone = false
        outDone = false
        try {
            while (!outDone) {
                if (!inDone) {
                    val idx = enc.dequeueInputBuffer(TIMEOUT)
                    if (idx >= 0) {
                        val buf = enc.getInputBuffer(idx)!!
                        buf.clear()
                        val pts = (pos / bytesPerFrame) * 1_000_000L / sampleRate
                        if (pos >= pcmBytes.size) {
                            enc.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            val n = minOf(buf.capacity() / bytesPerFrame * bytesPerFrame, pcmBytes.size - pos, 8192)
                            buf.put(pcmBytes, pos, n)
                            enc.queueInputBuffer(idx, 0, n, pts, 0)
                            pos += n
                            onProgress(0.5f + 0.5f * pos / pcmBytes.size)
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, TIMEOUT)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outFormat = enc.outputFormat
                else if (o >= 0) {
                    val buf = enc.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        val data = ByteArray(info.size)
                        buf.position(info.offset); buf.get(data)
                        samples += Sample(data, info.presentationTimeUs, 0)
                    }
                    enc.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
        } finally {
            enc.stop(); enc.release()
        }
        return outFormat to samples
    }

    private fun floatTo16(raw: ByteArray): ByteArray {
        val fb = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val out = ByteBuffer.allocate(fb.remaining() * 2).order(ByteOrder.LITTLE_ENDIAN)
        while (fb.hasRemaining()) out.putShort((fb.get().coerceIn(-1f, 1f) * 32767).toInt().toShort())
        return out.array()
    }

    private fun downmix(pcm: ByteArray, ch: Int): ByteArray {
        val src = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = src.remaining() / ch
        val out = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            out.putShort(src.get(f * ch)); out.putShort(src.get(f * ch + 1))
        }
        return out.array()
    }

    /** Duración del audio de un archivo (ms) o 0 si no tiene. */
    fun audioDurationMs(ctx: Context, uri: Uri): Long {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            r.release()
        }
    }
}
