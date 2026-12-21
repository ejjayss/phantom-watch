package dev.phantomwatch.player

import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.DecoderOutputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import java.nio.ByteBuffer

// ac3/eac3 frames through libac3dec.so (minimal ffmpeg decoder), s16 stereo 48k out
@UnstableApi
internal class Ac3AudioDecoder(format: Format) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, Ac3AudioDecoder.Fail>(
    Array(INPUT_BUFFERS) { DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL) },
    Array(OUTPUT_BUFFERS) { SimpleDecoderOutputBuffer { } },
), DecoderOutputBuffer.Owner<SimpleDecoderOutputBuffer> {
    override fun releaseOutputBuffer(outputBuffer: SimpleDecoderOutputBuffer) {
        super.releaseOutputBuffer(outputBuffer)
    }

    private var handle = nativeOpen(if (format.sampleMimeType == MimeTypes.AUDIO_E_AC3) 1 else 0)
    private val out = ByteArray(OUT_BYTES)
    private val tmp = ByteArray(OUT_BYTES)
    private val scratch = ByteArray(MAX_INPUT)

    init {
        if (handle == 0L) throw Fail("ac3 native open failed")
    }

    override fun getName(): String = "libac3"

    override fun createInputBuffer(): DecoderInputBuffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer = SimpleDecoderOutputBuffer(this)

    override fun createUnexpectedDecodeException(error: Throwable): Fail = Fail("ac3 decode failed", error)

    override fun decode(inputBuffer: DecoderInputBuffer, outputBuffer: SimpleDecoderOutputBuffer, reset: Boolean): Fail? {
        if (reset && handle != 0L) nativeReset(handle)
        val data = inputBuffer.data ?: return null
        val size = data.remaining()
        if (size <= 0 || size > scratch.size) return null
        data.get(scratch, 0, size)
        var total = 0
        var pos = 0
        while (pos + 8 <= size) {
            val frame = nativeFrameSize(scratch, pos, size - pos)
            if (frame <= 0 || pos + frame > size) break
            val n = nativeFeed(handle, scratch, pos, frame, tmp, out.size - total)
            if (n < 0) return Fail("ac3 feed error $n")
            val take = n.coerceAtMost(out.size - total)
            System.arraycopy(tmp, 0, out, total, take)
            total += take
            pos += frame
        }
        if (pos == 0) {
            val n = nativeFeed(handle, scratch, 0, size, out, out.size)
            if (n < 0) return Fail("ac3 feed error $n")
            total = n.coerceAtMost(out.size)
        }
        if (total <= 0) {
            outputBuffer.shouldBeSkipped = true
            return null
        }
        val dst: ByteBuffer = outputBuffer.init(inputBuffer.timeUs, total)
        dst.put(out, 0, total)
        dst.position(0)
        return null
    }

    override fun release() {
        super.release()
        val h = handle
        handle = 0L
        if (h != 0L) nativeClose(h)
    }

    class Fail(message: String, cause: Throwable? = null) : DecoderException(message, cause)

    companion object {
        private const val INPUT_BUFFERS = 4
        private const val OUTPUT_BUFFERS = 4
        private const val OUT_BYTES = 65536
        private const val MAX_INPUT = 64 * 1024

        @JvmStatic
        external fun nativeOpen(codecId: Int): Long

        @JvmStatic
        external fun nativeFrameSize(data: ByteArray, offset: Int, length: Int): Int

        @JvmStatic
        @Suppress("LongParameterList")
        external fun nativeFeed(handle: Long, data: ByteArray, offset: Int, length: Int, out: ByteArray, outCap: Int): Int

        @JvmStatic
        external fun nativeReset(handle: Long)

        @JvmStatic
        external fun nativeClose(handle: Long)

        fun load(): Boolean = runCatching {
            System.loadLibrary("ac3dec")
            true
        }.getOrDefault(false)
    }
}

@UnstableApi
internal class Ac3AudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
) : DecoderAudioRenderer<Ac3AudioDecoder>(eventHandler, eventListener, audioSink) {
    private var outputFormat: Format? = null

    override fun getName(): String = "LibAc3AudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_AC3 && format.sampleMimeType != MimeTypes.AUDIO_E_AC3) {
            return C.FORMAT_UNSUPPORTED_SUBTYPE
        }
        if (!sinkSupportsFormat(pcmFormat())) return C.FORMAT_UNSUPPORTED_SUBTYPE
        return C.FORMAT_HANDLED
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): Ac3AudioDecoder {
        outputFormat = pcmFormat()
        return Ac3AudioDecoder(format)
    }

    override fun getOutputFormat(decoder: Ac3AudioDecoder): Format = outputFormat ?: pcmFormat()

    private fun pcmFormat(): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setChannelCount(2)
        .setSampleRate(OUT_RATE)
        .build()

    companion object {
        const val OUT_RATE = 48000
    }
}
