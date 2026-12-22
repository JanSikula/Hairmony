package cz.hairmony.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

/** Odesílá SMS přímo z telefonu (z čísla salonu). Odeslané zprávy se objeví i ve Zprávách. */
open class SmsSender(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    /** Vyhodí výjimku, pokud SMS nejde odeslat. */
    open fun send(number: String, text: String) {
        check(hasPermission()) { "Aplikace nemá oprávnění posílat SMS" }
        val manager: SmsManager = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        val parts = manager.divideMessage(text)
        if (parts.size <= 1) {
            manager.sendTextMessage(number, null, text, null, null)
        } else {
            manager.sendMultipartTextMessage(number, null, parts, null, null)
        }
    }
}
