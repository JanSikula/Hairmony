package cz.hairmony.calls

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import cz.hairmony.HairmonyApp
import cz.hairmony.core.CallPhase
import cz.hairmony.core.CallSession
import cz.hairmony.core.CallTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Android ohlásí začátek a konec hovoru i tehdy, když aplikace zrovna neběží. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val phase = when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> CallPhase.RINGING
            TelephonyManager.EXTRA_STATE_OFFHOOK -> CallPhase.ACTIVE
            TelephonyManager.EXTRA_STATE_IDLE -> CallPhase.IDLE
            else -> return
        }
        // U příchozích i odchozích hovorů; vyplněné jen s povolením Telefon a Seznamy hovorů.
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        (context.applicationContext as HairmonyApp).container.calls.onState(phase, number)
    }
}

/**
 * Číslo probíhajícího (nebo právě skončeného) hovoru. Pamatuje si jen poslední hovor, uložený v telefonu,
 * protože aplikace se často otevře až během hovoru.
 */
class CallMonitor(private val context: Context) {
    private val prefs = context.getSharedPreferences("hovor", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val session: StateFlow<CallSession?> = state

    @Synchronized
    fun onState(phase: CallPhase, number: String?) {
        save(CallTracker.onState(state.value, phase, number, System.currentTimeMillis()))
    }

    /** Srovná uložený hovor se skutečným stavem telefonu a vrátí hovor, který se má ukázat. */
    @Synchronized
    fun current(): CallSession? {
        if (!hasPermission()) return null
        if (state.value?.ongoing == true) save(CallTracker.settle(state.value, phoneIsIdle()))
        return CallTracker.visible(state.value, System.currentTimeMillis())
    }

    private fun hasPermission() = PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun phoneIsIdle(): Boolean = runCatching {
        context.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_IDLE
    }.getOrDefault(false)

    private fun load(): CallSession? {
        val numbers = prefs.getString("cisla", null) ?: return null
        return CallSession(
            numbers = numbers.split(',').filter { it.isNotEmpty() },
            ongoing = prefs.getBoolean("probiha", false),
            changedAt = prefs.getLong("zmena", 0),
        )
    }

    private fun save(s: CallSession?) {
        if (s == state.value) return
        state.value = s
        prefs.edit().apply {
            if (s == null) clear() else {
                putString("cisla", s.numbers.joinToString(","))
                putBoolean("probiha", s.ongoing)
                putLong("zmena", s.changedAt)
            }
        }.apply()
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG)
    }
}
