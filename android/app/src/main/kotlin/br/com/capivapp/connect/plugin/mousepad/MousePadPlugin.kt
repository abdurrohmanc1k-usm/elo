package br.com.capivapp.connect.plugin.mousepad

import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.device.Device
import br.com.capivapp.connect.plugin.DeviceStates
import br.com.capivapp.connect.plugin.PacketHandler
import br.com.capivapp.connect.plugin.Plugin
import br.com.capivapp.connect.protocol.Packet
import br.com.capivapp.connect.protocol.PacketTypes
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** Botões que o touchpad sabe mandar. */
enum class MouseClick(val field: String) {
    SINGLE("singleclick"),
    DOUBLE("doubleclick"),
    MIDDLE("middleclick"),
    RIGHT("rightclick"),
    HOLD("singlehold"),
    RELEASE("singlerelease"),
}

/** Modificadores que o protocolo leva junto de uma tecla (`ctrl`, `alt`, `shift`, `super`). */
enum class KeyModifier(val field: String) {
    CTRL("ctrl"),
    ALT("alt"),
    SHIFT("shift"),
    SUPER("super"),
}

/** Teclas especiais do protocolo (`specialKey`), a mesma tabela do KDE Connect. */
object SpecialKeys {
    const val BACKSPACE = 1
    const val TAB = 2
    const val LEFT = 4
    const val UP = 5
    const val RIGHT = 6
    const val DOWN = 7
    const val PAGE_UP = 8
    const val PAGE_DOWN = 9
    const val HOME = 10
    const val END = 11
    const val ENTER = 12
    const val DELETE = 13
    const val ESCAPE = 14
    const val F1 = 21
}

/**
 * O celular como touchpad e teclado do PC (`kdeconnect.mousepad.request`). O PC diz por
 * `kdeconnect.mousepad.keyboardstate` se aceita a entrada: o PC com LineageOS manda `false` até a
 * pessoa ligar o controle remoto deste celular lá, e também enquanto está bloqueado, com o motivo
 * em `reason`.
 */
class MousePadPlugin : Plugin() {
    override val key = "mousepad"
    override val titleRes = R.string.plugin_mousepad
    override val descriptionRes = R.string.plugin_mousepad_description
    override val outgoingTypes = setOf(PacketTypes.MOUSEPAD_REQUEST)
    override val handlers = mapOf(
        PacketTypes.MOUSEPAD_KEYBOARD_STATE to PacketHandler { device, packet, _ ->
            keyboardReady[device.id] = packet.bool("state") ?: false
            refusals[device.id] = packet.string("reason").orEmpty()
        },
        PacketTypes.MOUSEPAD_ECHO to PacketHandler { _, _, _ -> },
    )

    /** Ausente: o PC não disse (KDE Connect, versões antigas). `false`: o PC recusa a entrada. */
    val keyboardReady = DeviceStates<Boolean>()

    /** Por que o PC recusa (`not_allowed`, `locked`); vazio quando ele não disse. */
    val refusals = DeviceStates<String>()

    val settings by lazy { RemoteInputSettings(Elo.context) }

    override fun onDisconnected(device: Device) {
        keyboardReady.remove(device.id)
        refusals.remove(device.id)
    }

    fun move(deviceId: String, dx: Float, dy: Float) = send(deviceId) {
        put("dx", dx.toDouble())
        put("dy", dy.toDouble())
    }

    fun scroll(deviceId: String, dx: Float, dy: Float) = send(deviceId) {
        put("dx", dx.toDouble())
        put("dy", dy.toDouble())
        put("scroll", true)
    }

    fun click(deviceId: String, click: MouseClick) = send(deviceId) { put(click.field, true) }

    fun typeText(deviceId: String, text: String, modifiers: Set<KeyModifier> = emptySet()) = send(deviceId) {
        put("key", text)
        putModifiers(modifiers)
    }

    fun pressSpecial(deviceId: String, code: Int, modifiers: Set<KeyModifier> = emptySet()) = send(deviceId) {
        put("specialKey", code)
        putModifiers(modifiers)
    }

    private fun JsonObjectBuilder.putModifiers(modifiers: Set<KeyModifier>) = modifiers.forEach { put(it.field, true) }

    private fun send(deviceId: String, body: JsonObjectBuilder.() -> Unit) {
        Elo.registry.find(deviceId)?.send(Packet.create(PacketTypes.MOUSEPAD_REQUEST, body))
    }
}
