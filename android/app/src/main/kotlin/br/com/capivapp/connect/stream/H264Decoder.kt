package br.com.capivapp.connect.stream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import br.com.capivapp.connect.core.runQuietly
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Decodifica um fluxo H.264 Annex-B direto numa `Surface`, sem relógio de apresentação: cada quadro
 * aparece assim que sai do decoder. SPS e PPS entram como configuração; as fatias de um quadro vão
 * juntas num buffer (o quadro acaba no AUD que o PC manda depois dele, ou na fatia de outro quadro).
 */
class H264Decoder(
    private val input: InputStream,
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
    private val onEnded: () -> Unit,
) {
    @Volatile private var isRunning = true
    private var codec: MediaCodec? = null
    private val frame = ByteArrayOutputStream()
    private var frameHasSlice = false
    private val info = MediaCodec.BufferInfo()

    /** O que cada tipo de unidade NAL faz; o resto entra no quadro atual (SEI e afins). */
    private val units: Map<Int, (ByteArray) -> Unit> = mapOf(
        NAL_SPS to { unit -> queueConfig(unit) },
        NAL_PPS to { unit -> queueConfig(unit) },
        NAL_AUD to { _ -> queueFrame() },
        NAL_SLICE to ::addSlice,
        NAL_IDR to ::addSlice,
    )

    fun start() {
        thread(name = "elo-h264-decoder", isDaemon = true) { run() }
    }

    private fun run() {
        try {
            codec = createCodec()
            val reader = AnnexBReader(input)
            while (isRunning) {
                val unit = reader.next() ?: break
                (units[AnnexBReader.typeOf(unit)] ?: ::addToFrame)(unit)
                drain()
            }
        } catch (error: Exception) {
            Log.i(TAG, "decodificação parou: ${error.message}")
        } finally {
            release()
            onEnded()
        }
    }

    private fun createCodec(): MediaCodec {
        val created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        // Um quadro chave inteiro num buffer só: o tamanho padrão do decoder pode ser menor.
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, width * height)
        if (isLowLatencySupported(created)) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        created.configure(format, surface, null, 0)
        created.start()
        return created
    }

    private fun isLowLatencySupported(codec: MediaCodec): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val capabilities = runCatching { codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull()
        return capabilities?.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency) == true
    }

    /** Uma fatia que começa outro quadro fecha o anterior. */
    private fun addSlice(unit: ByteArray) {
        if (frameHasSlice && AnnexBReader.isFirstSlice(unit)) queueFrame()
        addToFrame(unit)
        frameHasSlice = true
    }

    private fun addToFrame(unit: ByteArray) = frame.write(unit)

    private fun queueConfig(unit: ByteArray) {
        queueFrame()
        queue(unit, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
    }

    private fun queueFrame() {
        if (!frameHasSlice) return frame.reset()
        queue(frame.toByteArray(), 0)
        frame.reset()
        frameHasSlice = false
    }

    private fun queue(bytes: ByteArray, flags: Int) {
        val decoder = codec ?: return
        var index = decoder.dequeueInputBuffer(INPUT_TIMEOUT_US)
        while (index < 0 && isRunning) {
            drain()
            index = decoder.dequeueInputBuffer(INPUT_TIMEOUT_US)
        }
        if (index < 0) return
        val buffer = decoder.getInputBuffer(index) ?: return
        buffer.clear()
        buffer.put(bytes, 0, minOf(bytes.size, buffer.remaining()))
        decoder.queueInputBuffer(index, 0, buffer.position(), SystemClock.elapsedRealtimeNanos() / 1000, flags)
    }

    /** Mostra na hora todo quadro pronto. */
    private fun drain() {
        val decoder = codec ?: return
        while (true) {
            val index = decoder.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (index >= 0) decoder.releaseOutputBuffer(index, true)
        }
    }

    /** Para de ler e solta o decoder; quem lê o fluxo fecha a conexão. */
    fun stop() {
        isRunning = false
        runQuietly { input.close() }
    }

    private fun release() {
        codec?.let { runQuietly { it.stop() }; runQuietly { it.release() } }
        codec = null
    }

    private companion object {
        const val TAG = "Elo/H264Decoder"
        const val INPUT_TIMEOUT_US = 10_000L
        const val NAL_SLICE = 1
        const val NAL_IDR = 5
        const val NAL_SPS = 7
        const val NAL_PPS = 8
        const val NAL_AUD = 9
    }
}
