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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/** Posílá připomínky den před termínem (výchozí 16:00) a potvrzovací SMS. */
class ReminderService(
    private val dao: AppointmentDao,
    private val settings: AppSettings,
    private val sender: SmsSender,
    private val catalog: Catalog,
) {
    private val mutex = Mutex()

    val reminderTime get() = catalog.rules.reminderTime

    /** Odešle všechny připomínky, které jsou na řadě. Vrací počet odeslaných SMS. */
    suspend fun sendDue(now: LocalDateTime = LocalDateTime.now()): Int {
        if (!settings.remindersEnabled) return 0
        return mutex.withLock { sendDueLocked(now) }
    }

    private suspend fun sendDueLocked(now: LocalDateTime): Int {
        val tomorrow = now.toLocalDate().plusDays(1)
        val list = dao.inRange(tomorrow.atStartOfDay().toKey(), tomorrow.plusDays(1).atStartOfDay().toKey())
        var sent = 0
        for (a in list) {
            if (a.reminderStatus != ReminderStatus.PENDING && a.reminderStatus != ReminderStatus.FAILED) continue
            if (!Reminders.isDue(a.start, now, alreadySent = false, at = reminderTime)) continue
            val phone = Phones.classify(a.phone)
            if (phone.type != PhoneType.MOBILE) {
                dao.update(a.copy(reminderStatus = ReminderStatus.NO_MOBILE))
                continue
            }
            try {
                sender.send(phone.normalized, reminderText(a))
                dao.update(a.copy(reminderStatus = ReminderStatus.SENT, reminderSentAt = System.currentTimeMillis(), reminderError = null))
                sent++
            } catch (e: Exception) {
                dao.update(a.copy(reminderStatus = ReminderStatus.FAILED, reminderError = e.message ?: e.javaClass.simpleName))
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
