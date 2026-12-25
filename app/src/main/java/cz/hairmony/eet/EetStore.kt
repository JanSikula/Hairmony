package cz.hairmony.eet

import android.content.Context
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.ReceiptHeader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Údaje o provozovně pro EET a na účtenku. Nic z toho není tajné, certifikát drží [EetKeys]. */
data class EetProfile(
    /** Zvolené prostředí. Které se opravdu použije, říká [environment]. */
    val chosen: EetEnvironment = EetEnvironment.TEST,
    val unitId: String = "",
    val registerId: String = "1",
    val name: String = "",
    val address: String = "",
    val ico: String = "",
) {
    /** Dokud není ostrý provoz povolený, platí vždy testovací. */
    val environment: EetEnvironment get() = if (EetEnvironment.LIVE_ALLOWED) chosen else EetEnvironment.TEST
    val receiptHeader get() = ReceiptHeader(name.trim(), address.trim(), ico.trim())

    fun toMap(): Map<String, String> = mapOf(
        "prostredi" to chosen.id,
        "provozovna" to unitId,
        "pokladna" to registerId,
        "nazev" to name,
        "adresa" to address,
        "ico" to ico,
    )

    companion object {
        fun fromMap(m: Map<String, String>) = EetProfile(
            chosen = EetEnvironment.fromId(m["prostredi"].orEmpty()),
            unitId = m["provozovna"].orEmpty(),
            registerId = m["pokladna"] ?: "1",
            name = m["nazev"].orEmpty(),
            address = m["adresa"].orEmpty(),
            ico = m["ico"].orEmpty(),
        )
    }
}

class EetStore(context: Context, prefs: String = "eet") {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(EetProfile.fromMap(p.all.filterValues { it is String }.mapValues { it.value.toString() }))
    val flow: StateFlow<EetProfile> = state.asStateFlow()

    var profile: EetProfile
        get() = state.value
        set(v) {
            p.edit().apply { v.toMap().forEach { (k, value) -> putString(k, value) } }.apply()
            state.value = v
        }

    /** Naposledy ohlášená naléhavost neodeslaných tržeb, platí jen v tomto telefonu. */
    var notified: Int
        get() = p.getInt("upozorneno", 0)
        set(v) = p.edit().putInt("upozorneno", v).apply()
}
