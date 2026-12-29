package br.com.capivapp.connect.plugin.hotspot

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat
import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.core.NotificationChannels
import br.com.capivapp.connect.core.Notifier
import br.com.capivapp.connect.core.runQuietly
import br.com.capivapp.connect.device.Device
import br.com.capivapp.connect.plugin.PacketHandler
import br.com.capivapp.connect.plugin.Plugin
import br.com.capivapp.connect.plugin.devicesAccepting
import br.com.capivapp.connect.protocol.Packet
import br.com.capivapp.connect.protocol.PacketTypes
import br.com.capivapp.connect.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/**
 * Ponto de acesso instantâneo: o PC sem internet pede (`kdeconnect.elo.hotspot.request`) e este lado
 * responde com o nome e a senha do ponto de acesso (`kdeconnect.elo.hotspot`), para o PC entrar nele.
 *
 * Um app da Play não liga o ponto de acesso: o `TetheringManager` exige TETHER_PRIVILEGED (no Android
 * 16 e depois, fora isso só o dono do aparelho ou a operadora) e não lê o nome e a senha. O
 * `LocalOnlyHotspot` não serve: é uma rede só local, sem internet. Então a pessoa digita o nome e a
 * senha uma vez nas Configurações, e quando o PC pede com o ponto de acesso desligado uma notificação
 * leva às configurações do ponto de acesso; o aviso do sistema de que ele ligou (ou "Está ligado" na
 * notificação) manda o nome e a senha.
 */
class HotspotPlugin(private val context: Context) : Plugin() {
    override val key = "hotspot"
    override val titleRes = R.string.plugin_hotspot
    override val descriptionRes = R.string.plugin_hotspot_description
    override val outgoingTypes = setOf(PacketTypes.ELO_HOTSPOT)
    override val handlers = mapOf(
        PacketTypes.ELO_HOTSPOT_REQUEST to PacketHandler { device, packet, _ -> onRequest(device, packet) },
    )

    val settings by lazy { HotspotSettings(context) }

    /** Ligado, desligado, ou `null` enquanto o sistema não avisou (ele só avisa quando muda). */
    @Volatile private var isOn: Boolean? = null

    /** PCs esperando o ponto de acesso ligar. */
    private val waiting = ConcurrentHashMap.newKeySet<String>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onApState(intent)
    }

    /** `start` pede o ponto de acesso; `stop` diz que o PC não precisa mais. */
    private val requests: Map<String, (Device) -> Unit> = mapOf(
        "start" to ::start,
        "stop" to ::stop,
    )

    override fun onStart(context: Context) {
        // Enviado pelo sistema: chega mesmo sem exportar o receptor.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_AP_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop(context: Context) {
        runQuietly { context.unregisterReceiver(receiver) }
    }

    override fun onDisconnected(device: Device) = stop(device)

    /** "Está ligado" na notificação: o aviso do sistema pode não ter chegado. */
    fun confirmOn(deviceId: String) {
        isOn = true
        Elo.registry.find(deviceId)?.let(::start)
    }

    private fun onRequest(device: Device, packet: Packet) {
        requests.entries.firstOrNull { (flag, _) -> packet.bool(flag) == true }?.value?.invoke(device)
    }

    private fun start(device: Device) {
        val network = settings.network.value
        if (!network.isSetUp) return askToSetUp(device)
        if (isOn == true) return sendReady(device, network)
        waiting.add(device.id)
        send(device) { put("state", STATE_WAITING) }
        showTurnOn(device)
    }

    private fun stop(device: Device) {
        waiting.remove(device.id)
        Notifier.cancel(context, NOTIFICATION_TAG, device.id.hashCode())
    }

    private fun sendReady(device: Device, network: HotspotNetwork) {
        waiting.remove(device.id)
        Notifier.cancel(context, NOTIFICATION_TAG, device.id.hashCode())
        send(device) {
            put("state", STATE_READY)
            put("ssid", network.ssid)
            put("password", network.password)
            put("security", network.security.wire)
        }
    }

    /** Só o ponto de acesso de verdade conta (modo 1); o `LocalOnlyHotspot` de outro app não. */
    private fun onApState(intent: Intent) {
        if (intent.getIntExtra(EXTRA_AP_MODE, MODE_TETHERED) != MODE_TETHERED) return
        AP_STATES[intent.getIntExtra(EXTRA_AP_STATE, -1)]?.let(::onHotspotChanged)
    }

    private fun onHotspotChanged(on: Boolean) {
        isOn = on
        changes.getValue(on)(this)
    }

    /** Ligou: quem esperava recebe o nome e a senha. Desligou: os PCs saem da rede. */
    private val changes: Map<Boolean, (HotspotPlugin) -> Unit> = mapOf(
        true to { plugin -> plugin.waiting.toList().mapNotNull(Elo.registry::find).forEach { plugin.sendReady(it, plugin.settings.network.value) } },
        false to { _ -> devicesAccepting(PacketTypes.ELO_HOTSPOT).forEach { device -> send(device) { put("state", STATE_OFF) } } },
    )

    private fun askToSetUp(device: Device) {
        send(device) {
            put("state", STATE_UNAVAILABLE)
            put("reason", REASON_NOT_SET_UP)
        }
        val open = Notifier.activityIntent(context, device.id.hashCode(), MainActivity.openSettings(context))
        postNotification(device, context.getString(R.string.hotspot_setup_title, device.name), context.getString(R.string.hotspot_setup_text), open)
    }

    private fun showTurnOn(device: Device) {
        val open = Notifier.activityIntent(context, device.id.hashCode(), hotspotSettingsIntent())
        val confirm = Notifier.broadcastIntent(context, device.id.hashCode(), HotspotActionReceiver.intent(context, device.id))
        postNotification(
            device,
            context.getString(R.string.hotspot_request_title, device.name),
            context.getString(R.string.hotspot_request_text),
            open,
            Notification.Action.Builder(null, context.getString(R.string.hotspot_request_on), confirm).build(),
        )
    }

    private fun postNotification(device: Device, title: String, text: String, open: android.app.PendingIntent, vararg actions: Notification.Action) {
        val notification = Notification.Builder(context, NotificationChannels.REQUESTS)
            .setSmallIcon(R.drawable.ic_elo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { actions.forEach { addAction(it) } }
            .build()
        Notifier.show(context, NOTIFICATION_TAG, device.id.hashCode(), notification)
    }

    /** As configurações do ponto de acesso; sem elas (alguns fabricantes), as de rede. */
    fun hotspotSettingsIntent(): Intent {
        val tether = Intent(ACTION_TETHER_SETTINGS)
        val chosen = tether.takeIf { it.resolveActivity(context.packageManager) != null } ?: Intent(Settings.ACTION_WIRELESS_SETTINGS)
        return chosen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun send(device: Device, body: JsonObjectBuilder.() -> Unit) {
        device.send(Packet.create(PacketTypes.ELO_HOTSPOT, body))
    }

    private companion object {
        const val NOTIFICATION_TAG = "hotspot"

        // WifiManager.WIFI_AP_STATE_CHANGED_ACTION e extras: ocultos no SDK, estáveis desde sempre.
        const val ACTION_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val EXTRA_AP_STATE = "wifi_state"
        const val EXTRA_AP_MODE = "wifi_ap_mode"
        const val MODE_TETHERED = 1
        val AP_STATES = mapOf(13 to true, 11 to false)

        // Settings.ACTION_TETHER_SETTINGS, oculto no SDK; o app Configurações do AOSP atende.
        const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"

        const val STATE_READY = "ready"
        const val STATE_WAITING = "waiting"
        const val STATE_OFF = "off"
        const val STATE_UNAVAILABLE = "unavailable"
        const val REASON_NOT_SET_UP = "not_set_up"
    }
}

/** "Está ligado" na notificação do pedido. */
class HotspotActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val deviceId = intent.getStringExtra(EXTRA_DEVICE) ?: return
        Elo.plugins.get<HotspotPlugin>().confirmOn(deviceId)
    }

    companion object {
        private const val EXTRA_DEVICE = "device"

        fun intent(context: Context, deviceId: String): Intent =
            Intent(context, HotspotActionReceiver::class.java).putExtra(EXTRA_DEVICE, deviceId)
    }
}
