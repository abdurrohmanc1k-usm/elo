package br.com.capivapp.connect.plugin.hotspot

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Segurança do ponto de acesso, como vai no pacote (`security`). */
enum class HotspotSecurity(val wire: String) {
    WPA2("wpa2"),
    WPA3("wpa3"),
    OPEN("open"),
    ;

    companion object {
        fun parse(text: String?): HotspotSecurity = entries.firstOrNull { it.wire == text } ?: WPA2
    }
}

/** Nome e senha do ponto de acesso do celular, digitados uma vez pela pessoa. */
data class HotspotNetwork(val ssid: String = "", val password: String = "", val security: HotspotSecurity = HotspotSecurity.WPA2) {
    /** Um app comum não consegue ler o nome e a senha do ponto de acesso: sem eles, nada a mandar. */
    val isSetUp: Boolean
        get() = ssid.isNotBlank() && (security == HotspotSecurity.OPEN || password.length >= MIN_PASSWORD)

    private companion object {
        const val MIN_PASSWORD = 8
    }
}

/** Guarda o [HotspotNetwork] nas preferências privadas do app. */
class HotspotSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val flow = MutableStateFlow(read())
    val network: StateFlow<HotspotNetwork> = flow.asStateFlow()

    fun save(network: HotspotNetwork) {
        flow.value = network
        prefs.edit {
            putString(KEY_SSID, network.ssid)
            putString(KEY_PASSWORD, network.password)
            putString(KEY_SECURITY, network.security.wire)
        }
    }

    private fun read() = HotspotNetwork(
        ssid = prefs.getString(KEY_SSID, null).orEmpty(),
        password = prefs.getString(KEY_PASSWORD, null).orEmpty(),
        security = HotspotSecurity.parse(prefs.getString(KEY_SECURITY, null)),
    )

    private companion object {
        const val PREFS = "elo_hotspot"
        const val KEY_SSID = "ssid"
        const val KEY_PASSWORD = "password"
        const val KEY_SECURITY = "security"
    }
}
