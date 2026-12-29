package br.com.capivapp.connect.plugin.screenview

import android.view.Surface
import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.device.Device
import br.com.capivapp.connect.link.IncomingPayload
import br.com.capivapp.connect.plugin.DeviceStates
import br.com.capivapp.connect.plugin.PacketHandler
import br.com.capivapp.connect.plugin.Plugin
import br.com.capivapp.connect.protocol.Packet
import br.com.capivapp.connect.protocol.PacketTypes
import br.com.capivapp.connect.stream.H264Decoder
import kotlin.concurrent.thread
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** O que a tela "Ver a tela" mostra. */
sealed interface ScreenView {
    /** Pedido enviado: o PC está perguntando à pessoa. */
    data object Asking : ScreenView

    data class Showing(val width: Int, val height: Int) : ScreenView

    /** Acabou ou foi recusado; [reason] é o do PC (`denied`, `locked`, `busy`, `not_allowed`, `stopped`). */
    data class Ended(val reason: String) : ScreenView
}

/**
 * A tela do PC no celular: o espelhamento do celular (`kdeconnect.elo.screen.*`) com os papéis
 * trocados. Este lado pede (`screen.request`), recebe o fluxo H.264 (`screen` com payload `-1`) e
 * manda os toques (`screen.input`). Só um PC por vez. Aparece só para quem anuncia que recebe
 * `screen.request` (o LineageOS para PCs); o PC com o `elod` não anuncia.
 */
class ScreenViewerPlugin : Plugin() {
    override val key = "screenview"
    override val titleRes = R.string.plugin_screen_view
    override val descriptionRes = R.string.plugin_screen_view_description
    override val outgoingTypes = setOf(PacketTypes.ELO_SCREEN_REQUEST, PacketTypes.ELO_SCREEN_INPUT)
    override val handlers = mapOf(
        PacketTypes.ELO_SCREEN to PacketHandler { device, packet, payload -> onScreen(device, packet, payload) },
    )

    val views = DeviceStates<ScreenView>()

    @Volatile private var watching: Watch? = null

    /** O PC sendo visto, a superfície onde a imagem vai e o decoder ativo. */
    private class Watch(val deviceId: String, val surface: Surface) {
        @Volatile var decoder: H264Decoder? = null
    }

    /** O fluxo começou (`streaming: true` com payload) ou acabou (`streaming: false`). */
    private val answers: Map<Boolean, (Device, Packet, IncomingPayload?) -> Unit> = mapOf(
        true to { device, packet, payload -> onStreaming(device, packet, payload) },
        false to { device, packet, _ -> end(device.id, packet.string("reason") ?: REASON_STOPPED) },
    )

    override fun onDisconnected(device: Device) {
        if (watching?.deviceId == device.id) end(device.id, REASON_STOPPED)
    }

    /** Começa a ver a tela do PC em [surface]. */
    fun start(deviceId: String, surface: Surface, maxSize: Int) {
        watching?.takeIf { it.deviceId != deviceId }?.let { stop(it.deviceId) }
        watching = Watch(deviceId, surface)
        views[deviceId] = ScreenView.Asking
        send(deviceId, PacketTypes.ELO_SCREEN_REQUEST) {
            put("start", true)
            put("maxSize", maxSize)
            put("bitrate", DEFAULT_BITRATE)
            put("fps", DEFAULT_FPS)
        }
    }

    /** Sai da tela (ou a superfície sumiu): o PC para de transmitir. */
    fun stop(deviceId: String) {
        val current = watching?.takeIf { it.deviceId == deviceId } ?: return
        watching = null
        current.decoder?.stop()
        views.remove(deviceId)
        send(deviceId, PacketTypes.ELO_SCREEN_REQUEST) { put("stop", true) }
    }

    /** Toque, arrasto e soltar em [x], [y] (0 a 1 da imagem). */
    fun touch(deviceId: String, action: String, x: Float, y: Float) = sendInput(deviceId) {
        put("action", action)
        put("x", x.toDouble())
        put("y", y.toDouble())
    }

    fun scroll(deviceId: String, x: Float, y: Float, dx: Float, dy: Float) = sendInput(deviceId) {
        put("action", ACTION_SCROLL)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("dx", dx.toDouble())
        put("dy", dy.toDouble())
    }

    /** `back`, `home` ou `recents`. */
    fun pressSystem(deviceId: String, action: String) = sendInput(deviceId) { put("action", action) }

    private fun onScreen(device: Device, packet: Packet, payload: IncomingPayload?) {
        answers.getValue(packet.bool("streaming") == true)(device, packet, payload)
    }

    private fun onStreaming(device: Device, packet: Packet, payload: IncomingPayload?) {
        val current = watching?.takeIf { it.deviceId == device.id } ?: return
        val width = packet.int("width") ?: return
        val height = packet.int("height") ?: return
        val stream = payload ?: return
        current.decoder?.stop()
        views[device.id] = ScreenView.Showing(width, height)
        // Abrir o payload conecta pela rede: fora da thread que lê os pacotes.
        thread(name = "elo-screen-view", isDaemon = true) {
            val input = runCatching { stream.open() }.getOrNull() ?: return@thread end(device.id, REASON_STOPPED)
            // A pessoa saiu da tela enquanto conectava.
            if (watching !== current) return@thread input.close()
            val decoder = H264Decoder(input, current.surface, width, height) { onDecoderEnded(current) }
            current.decoder = decoder
            decoder.start()
        }
    }

    /** O fluxo acabou sem o PC avisar (rede caiu): a tela mostra que parou. */
    private fun onDecoderEnded(ended: Watch) {
        if (watching !== ended) return
        views[ended.deviceId] = ScreenView.Ended(REASON_STOPPED)
    }

    private fun end(deviceId: String, reason: String) {
        val current = watching?.takeIf { it.deviceId == deviceId } ?: return
        current.decoder?.stop()
        current.decoder = null
        views[deviceId] = ScreenView.Ended(reason)
    }

    private fun sendInput(deviceId: String, body: JsonObjectBuilder.() -> Unit) {
        if (watching?.deviceId != deviceId) return
        send(deviceId, PacketTypes.ELO_SCREEN_INPUT, body)
    }

    private fun send(deviceId: String, type: String, body: JsonObjectBuilder.() -> Unit) {
        Elo.registry.find(deviceId)?.send(Packet.create(type, body))
    }

    companion object {
        const val ACTION_DOWN = "down"
        const val ACTION_MOVE = "move"
        const val ACTION_UP = "up"
        const val ACTION_RIGHT_CLICK = "rightclick"
        const val ACTION_BACK = "back"
        const val ACTION_HOME = "home"
        const val ACTION_RECENTS = "recents"
        private const val ACTION_SCROLL = "scroll"

        const val REASON_STOPPED = "stopped"
        const val DEFAULT_MAX_SIZE = 1600
        private const val DEFAULT_BITRATE = 6_000_000
        private const val DEFAULT_FPS = 30
    }
}
