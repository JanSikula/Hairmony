package cz.hairmony.data

import android.content.Context
import android.content.SharedPreferences
import cz.hairmony.core.SmsTemplates

/** Nastavení aplikace uložené v telefonu (zálohuje se spolu s daty). */
class AppSettings(context: Context, prefs: String = "settings") {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)

    var calendarId: Long
        get() = p.getLong(K_CALENDAR, -1L)
        set(v) = p.edit().putLong(K_CALENDAR, v).apply()

    /** Kalendář navíc, který se na přehledu jen zobrazuje (nikdy se do něj nezapisuje). -1 = žádný. */
    var extraCalendarId: Long
        get() = p.getLong(K_EXTRA_CALENDAR, -1L)
        set(v) = p.edit().putLong(K_EXTRA_CALENDAR, v).apply()

    /** Je kalendář navíc na přehledu zrovna zobrazený? */
    var extraCalendarShown: Boolean
        get() = p.getBoolean(K_EXTRA_SHOWN, true)
        set(v) = p.edit().putBoolean(K_EXTRA_SHOWN, v).apply()

    /** Je kalendář navíc už vybraný, i kdyby „žádný“? */
    val extraCalendarChosen: Boolean get() = p.contains(K_EXTRA_CALENDAR)

    /**
     * Vybrané kalendáře podle účtu a názvu ([CalendarInfo.ref]). Číslo kalendáře platí jen v jednom telefonu, tohle se
     * zálohuje, aby je nový telefon našel sám. Prázdné = nevybráno.
     */
    var calendarRef: String
        get() = p.getString(K_CALENDAR_REF, "") ?: ""
        set(v) = p.edit().putString(K_CALENDAR_REF, v).apply()

    var extraCalendarRef: String
        get() = p.getString(K_EXTRA_REF, "") ?: ""
        set(v) = p.edit().putString(K_EXTRA_REF, v).apply()

    var salonPhone: String
        get() = p.getString(K_PHONE, "") ?: ""
        set(v) = p.edit().putString(K_PHONE, v).apply()

    var remindersEnabled: Boolean
        get() = p.getBoolean(K_REMINDERS, true)
        set(v) = p.edit().putBoolean(K_REMINDERS, v).apply()

    var withoutDiacritics: Boolean
        get() = p.getBoolean(K_NO_DIACRITICS, true)
        set(v) = p.edit().putBoolean(K_NO_DIACRITICS, v).apply()

    var reminderTemplate: String
        get() = SmsTemplates.savedOr(p.getString(K_REMINDER_TPL, null), SmsTemplates.DEFAULT_REMINDER)
        set(v) = p.edit().putString(K_REMINDER_TPL, v).apply()

    var confirmationTemplate: String
        get() = SmsTemplates.savedOr(p.getString(K_CONFIRM_TPL, null), SmsTemplates.DEFAULT_CONFIRMATION)
        set(v) = p.edit().putString(K_CONFIRM_TPL, v).apply()

    /** Účet pro QR platby („123/0800“). Prázdné = nezadaný. */
    var paymentAccount: String
        get() = p.getString(K_ACCOUNT, "") ?: ""
        set(v) = p.edit().putString(K_ACCOUNT, v).apply()

    /** Skrytá nabídka rozpoznání klientky podle hovoru (zapnout jde dál v Nastavení). */
    var callHintHidden: Boolean
        get() = p.getBoolean(K_CALL_HINT, false)
        set(v) = p.edit().putBoolean(K_CALL_HINT, v).apply()

    /** Den platnosti ceníku, na který už se objednané termíny přecenily ([PriceUpdate]). Platí jen v tomto telefonu. */
    var repricedFrom: String
        get() = p.getString(K_REPRICED, "") ?: ""
        set(v) = p.edit().putString(K_REPRICED, v).apply()

    // Předvolby drží posluchače jen slabě, proto odkaz.
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Zavolá [action] po změně nastavení, které se zálohuje ([toMap]). */
    fun onChange(action: () -> Unit) {
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key in SHARED) action() }
            .also(p::registerOnSharedPreferenceChangeListener)
    }

    fun toMap(): Map<String, String> = mapOf(
        K_PHONE to salonPhone,
        K_REMINDERS to remindersEnabled.toString(),
        K_NO_DIACRITICS to withoutDiacritics.toString(),
        K_REMINDER_TPL to reminderTemplate,
        K_CONFIRM_TPL to confirmationTemplate,
    ) + accountMap()

    /** Účet se zálohuje až po zadání, aby ho telefon, kde ještě nikdy nebyl, v druhém telefonu nesmazal. */
    private fun accountMap() = if (p.contains(K_ACCOUNT)) mapOf(K_ACCOUNT to paymentAccount) else emptyMap()

    fun fromMap(m: Map<String, String>) {
        m[K_PHONE]?.let { salonPhone = it }
        m[K_REMINDERS]?.let { remindersEnabled = it.toBoolean() }
        m[K_NO_DIACRITICS]?.let { withoutDiacritics = it.toBoolean() }
        m[K_REMINDER_TPL]?.let { reminderTemplate = it }
        m[K_CONFIRM_TPL]?.let { confirmationTemplate = it }
        m[K_ACCOUNT]?.let { paymentAccount = it }
    }

    /** Kalendáře pro synchronizaci, zvlášť od [toMap] (viz `SyncData.CONFIG`). */
    fun calendarRefs(): Map<String, String> =
        mapOf(K_CALENDAR_REF to calendarRef, K_EXTRA_REF to extraCalendarRef).filterValues { it.isNotEmpty() }

    fun setCalendarRef(key: String, value: String) {
        when (key) {
            K_CALENDAR_REF -> calendarRef = value
            K_EXTRA_REF -> extraCalendarRef = value
        }
    }

    private companion object {
        const val K_CALENDAR = "calendarId"
        const val K_EXTRA_CALENDAR = "extraCalendarId"
        const val K_EXTRA_SHOWN = "extraCalendarShown"
        const val K_CALENDAR_REF = "calendarRef"
        const val K_EXTRA_REF = "extraCalendarRef"
        const val K_CALL_HINT = "callHintHidden"
        const val K_REPRICED = "terminyPrecenenyOd"
        const val K_PHONE = "salonPhone"
        const val K_REMINDERS = "remindersEnabled"
        const val K_NO_DIACRITICS = "withoutDiacritics"
        const val K_REMINDER_TPL = "reminderTemplate"
        const val K_CONFIRM_TPL = "confirmationTemplate"
        const val K_ACCOUNT = "paymentAccount"
        val SHARED = setOf(K_PHONE, K_REMINDERS, K_NO_DIACRITICS, K_REMINDER_TPL, K_CONFIRM_TPL, K_ACCOUNT, K_CALENDAR_REF, K_EXTRA_REF)
    }
}
