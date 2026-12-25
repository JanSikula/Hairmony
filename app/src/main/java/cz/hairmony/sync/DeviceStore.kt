package cz.hairmony.sync

import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Údaje o tomto telefonu pro synchronizaci. Vlastní soubor předvoleb `sync`, který se nesmí zálohovat přes
 * Google ani přenášet do nového telefonu (viz `res/xml/zaloha_*.xml`): dva telefony se stejným [id] by si
 * přepisovaly data.
 */
class DeviceStore(private val context: Context, prefs: String = "sync") {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)

    val id: String = p.getString("id", null) ?: UUID.randomUUID().toString().take(8).also { p.edit().putString("id", it).commit() }

    /** Název telefonu, jak si ho pojmenoval majitel, jinak model. */
    val name: String
        get() = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "telefon"

    private val enabledState = MutableStateFlow(p.getBoolean("enabled", false))
    val enabledFlow: StateFlow<Boolean> = enabledState.asStateFlow()
    var enabled: Boolean
        get() = enabledState.value
        set(v) {
            p.edit().putBoolean("enabled", v).apply()
            enabledState.value = v
        }

    /** Google účet, na kterém jsou data. */
    var account: String?
        get() = p.getString("account", null)
        set(v) = p.edit().putString("account", v).apply()

    var lastSync: Long
        get() = p.getLong("lastSync", 0)
        set(v) = p.edit().putLong("lastSync", v).apply()

    /** Otisk naposledy nahraného stavu, aby se beze změny nenahrával znovu. */
    var uploaded: String?
        get() = p.getString("uploaded", null)
        set(v) = p.edit().putString("uploaded", v).apply()

    /** Telefon, který posílá SMS připomínky (společné pro všechny telefony). Prázdné = zatím neurčený. */
    var smsDevice: String
        get() = p.getString("smsDevice", "") ?: ""
        set(v) = p.edit().putString("smsDevice", v).apply()
    var smsDeviceName: String
        get() = p.getString("smsDeviceName", "") ?: ""
        set(v) = p.edit().putString("smsDeviceName", v).apply()

    fun claimSms() {
        smsDevice = id
        smsDeviceName = name
    }

    /** Posílá připomínky tento telefon? Bez synchronizace vždy. */
    val sendsReminders: Boolean get() = !enabled || smsDevice.isEmpty() || smsDevice == id

    private val eetState = MutableStateFlow(p.getString("eetDevice", "") ?: "")

    /** Telefon, který jako jediný eviduje tržby (EET). Prázdné = zatím neurčený. */
    val eetDeviceFlow: StateFlow<String> = eetState.asStateFlow()
    val eetDevice: String get() = eetState.value
    val eetDeviceName: String get() = p.getString("eetDeviceName", "") ?: ""

    fun setEetDevice(id: String, name: String) {
        p.edit().putString("eetDevice", id).putString("eetDeviceName", name).apply()
        eetState.value = id
    }

    /**
     * Eviduje tržby tento telefon? Na rozdíl od připomínek musí být vždy výslovně určený, i bez synchronizace,
     * aby tržba neodešla ze dvou telefonů.
     */
    val registersSales: Boolean get() = eetDevice == id

    /** Smí tento telefon zapisovat a opravovat událost, kterou zapsal telefon [owner]? */
    fun ownsEvent(owner: String?): Boolean = !enabled || owner == id || (owner == null && sendsReminders)
}
