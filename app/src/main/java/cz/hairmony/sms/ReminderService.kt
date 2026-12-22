package cz.hairmony.sms

import cz.hairmony.core.Catalog
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Phones
import cz.hairmony.core.Reminders
import cz.hairmony.core.SmsTemplates
import cz.hairmony.data.AppSettings
import cz.hairmony.data.Appointment
import cz.hairmony.data.AppointmentDao
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.toKey
import cz.hairmony.sync.DeviceStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/** Posílá připomínky den před termínem (výchozí 16:00) a potvrzovací SMS. */
class ReminderService(
    private val dao: AppointmentDao,
    private val settings: AppSettings,
    private val sender: SmsSender,
    private val catalog: Catalog,
    private val device: DeviceStore,
    /** Stáhne změny z druhého telefonu, aby připomínka neodešla ke zrušenému nebo přesunutému termínu. */
    private val refresh: suspend () -> Unit,
) {
    private val mutex = Mutex()

    val reminderTime get() = catalog.rules.reminderTime

    /** Odešle všechny připomínky, které jsou na řadě. Vrací počet odeslaných SMS. */
    suspend fun sendDue(now: LocalDateTime = LocalDateTime.now()): Int {
        // Při synchronizaci posílá připomínky jen jeden telefon, jinak by klientce přišly dvě.
        if (!settings.remindersEnabled || !device.sendsReminders) return 0
        return mutex.withLock {
            if (due(now).isEmpty()) return 0
            refresh()
            if (!settings.remindersEnabled || !device.sendsReminders) return 0
            sendDueLocked(now)
        }
    }

    /** Termíny na zítřek, kterým se má připomínka teď poslat. */
    private suspend fun due(now: LocalDateTime): List<Appointment> {
        val tomorrow = now.toLocalDate().plusDays(1)
        return dao.inRange(tomorrow.atStartOfDay().toKey(), tomorrow.plusDays(1).atStartOfDay().toKey()).filter {
            (it.reminderStatus == ReminderStatus.PENDING || it.reminderStatus == ReminderStatus.FAILED) &&
                Reminders.isDue(it.start, now, alreadySent = false, at = reminderTime)
        }
    }

    private suspend fun sendDueLocked(now: LocalDateTime): Int {
        var sent = 0
        for (a in due(now)) {
            val phone = Phones.classify(a.phone)
            if (phone.type != PhoneType.MOBILE) {
                dao.setReminder(a.id, ReminderStatus.NO_MOBILE, a.reminderSentAt, a.reminderError)
                continue
            }
            try {
                sender.send(phone.normalized, reminderText(a))
                dao.setReminder(a.id, ReminderStatus.SENT, System.currentTimeMillis(), null)
                sent++
            } catch (e: Exception) {
                dao.setReminder(a.id, ReminderStatus.FAILED, a.reminderSentAt, e.message ?: e.javaClass.simpleName)
            }
        }
        return sent
    }

    fun reminderText(a: Appointment): String = render(settings.reminderTemplate, a)

    fun confirmationText(a: Appointment): String = render(settings.confirmationTemplate, a)

    private fun render(template: String, a: Appointment) = SmsTemplates.render(
        template = template,
        start = a.start,
        clientName = a.clientName,
        salonPhone = settings.salonPhone,
        services = a.servicesLabel,
        withoutDiacritics = settings.withoutDiacritics,
    )

    /** Odešle libovolnou SMS klientce (potvrzení, změna termínu). */
    fun sendManual(phone: String, text: String) {
        val p = Phones.classify(phone)
        require(p.type == PhoneType.MOBILE) { "Číslo není mobilní, SMS nejde poslat" }
        sender.send(p.normalized, text)
    }
}
