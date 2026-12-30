package cz.hairmony.eet

import cz.hairmony.core.EetSale
import cz.hairmony.data.Appointment
import cz.hairmony.data.AppointmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Zaplacení termínu: nejdřív se opraví podle toho, co se opravdu dělalo, pak se zapíše tržba. */
class VisitPayment(private val appointments: AppointmentRepository, private val eet: EetService) {
    /**
     * [actual] je termín se skutečnými úkony, nebo null, když se nic nezměnilo. Když tržbu nejde zapsat, termín se nemění.
     * Vrací uložený termín i při chybě tržby, aby ho další pokus neopravoval podruhé podle starého stavu.
     */
    suspend fun pay(planned: Appointment, actual: Appointment?, amount: Long, label: String): Pair<Appointment, Result<EetSale>> =
        withContext(NonCancellable + Dispatchers.IO) {
            eet.notReady()?.let { return@withContext planned to Result.failure(EetNotReadyException(it)) }
            val saved = if (actual == null) planned else appointments.reschedule(planned, actual)
            saved to runCatching { eet.sell(amount, label, saved.uid) }
        }
}
