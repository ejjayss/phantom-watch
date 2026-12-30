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

internal fun audioCodecId(mime: String?): Int? = when (mime) {
    MimeTypes.AUDIO_AC3 -> 0
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> 1
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> 2
    MimeTypes.AUDIO_TRUEHD -> 3
    else -> null
}

// framed ac3, eac3, dts and truehd through libffmpeg_audio.so, s16 stereo 48k out
@UnstableApi
internal class FfmpegAudioDecoder(format: Format) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, FfmpegAudioDecoder.Fail>(
    Array(INPUT_BUFFERS) { DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL) },
    Array(OUTPUT_BUFFERS) { SimpleDecoderOutputBuffer { } },
), DecoderOutputBuffer.Owner<SimpleDecoderOutputBuffer> {
    override fun releaseOutputBuffer(outputBuffer: SimpleDecoderOutputBuffer) {
        super.releaseOutputBuffer(outputBuffer)
    }

    private var handle = nativeOpen(audioCodecId(format.sampleMimeType) ?: -1)
    private val out = ByteArray(OUT_BYTES)
    private val scratch = ByteArray(MAX_INPUT)

    init {
        if (handle == 0L) throw Fail("ffmpeg audio open failed")
    }

    override fun getName(): String = "ffmpeg-audio"

    override fun createInputBuffer(): DecoderInputBuffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer = SimpleDecoderOutputBuffer(this)

    override fun createUnexpectedDecodeException(error: Throwable): Fail = Fail("audio decode failed", error)

    override fun decode(inputBuffer: DecoderInputBuffer, outputBuffer: SimpleDecoderOutputBuffer, reset: Boolean): Fail? {
        if (reset && handle != 0L) nativeReset(handle)
        val data = inputBuffer.data ?: return null
        val size = data.remaining()
        if (size <= 0 || size > scratch.size) return null
        data.get(scratch, 0, size)
        val total = nativeFeed(handle, scratch, 0, size, out, out.size)
        if (total < 0) return Fail("audio feed error $total")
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
        @Suppress("LongParameterList")
        external fun nativeFeed(handle: Long, data: ByteArray, offset: Int, length: Int, out: ByteArray, outCap: Int): Int

        @JvmStatic
        external fun nativeReset(handle: Long)

        @JvmStatic
        external fun nativeClose(handle: Long)

        fun load(): Boolean = runCatching {
            System.loadLibrary("ffmpeg_audio")
            true
        }.getOrDefault(false)
    }
}

@UnstableApi
internal class FfmpegAudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
) : DecoderAudioRenderer<FfmpegAudioDecoder>(eventHandler, eventListener, audioSink) {
    private var outputFormat: Format? = null

    override fun getName(): String = "FfmpegAudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (audioCodecId(format.sampleMimeType) == null) return C.FORMAT_UNSUPPORTED_SUBTYPE
        if (!sinkSupportsFormat(pcmFormat())) return C.FORMAT_UNSUPPORTED_SUBTYPE
        return C.FORMAT_HANDLED
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): FfmpegAudioDecoder {
        outputFormat = pcmFormat()
        return FfmpegAudioDecoder(format)
    }

    override fun getOutputFormat(decoder: FfmpegAudioDecoder): Format = outputFormat ?: pcmFormat()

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
