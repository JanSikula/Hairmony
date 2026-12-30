package cz.hairmony.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.work.Configuration
import androidx.work.WorkManager
import cz.hairmony.HairmonyApp
import cz.hairmony.calls.CallMonitor
import cz.hairmony.core.CallPhase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/** Robolectric spustí aplikaci dřív, než se WorkManager připraví sám. */
class TestApp : HairmonyApp() {
    override fun onCreate() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(this, Configuration.Builder().build())
        super.onCreate()
    }
}

/** Nový termín: klientka podle hovoru a hledání od hodiny. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApp::class, qualifiers = "w411dp-h891dp-420dpi")
class NewBookingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as HairmonyApp
    private lateinit var vm: BookingViewModel

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(*CallMonitor.PERMISSIONS)
        runBlocking { app.container.clientCards.ensure("Jana Vzorová", KNOWN) }
    }

    private fun open(number: String) {
        app.container.calls.onState(CallPhase.RINGING, number)
        app.container.calls.onState(CallPhase.IDLE, null)
        vm = BookingViewModel(app)
        vm.reset()
        rule.setContent { NewBookingScreen(vm, onBack = {}, onFindSlot = {}) }
    }

    @Test
    fun `posledni hovor znameho klienta se nabidne`() {
        open(KNOWN)
        waitFor { rule.onAllNodesWithText("Poslední hovor").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Jana Vzorová").assertExists()
    }

    @Test
    fun `nezname cislo se u ukonu neukaze`() {
        // Napřed známý klient, aby bylo jisté, že se hovor opravdu načetl.
        open(KNOWN)
        waitFor { vm.callers.isNotEmpty() }
        app.container.calls.onState(CallPhase.RINGING, UNKNOWN)
        app.container.calls.onState(CallPhase.IDLE, null)
        waitFor { vm.callers.isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("Poslední hovor").assertDoesNotExist()
        rule.onNodeWithText(UNKNOWN).assertDoesNotExist()
    }

    @Test
    fun `hodina od omezi nabidku v kazdem dni a jde zrusit`() {
        vm = BookingViewModel(app)
        vm.reset()
        vm.fromDate = LocalDate.now().plusDays(1)
        vm.loadGrid()
        rule.setContent { SlotsScreen(vm, onBack = {}, onBooked = {}, onPickClient = {}) }
        waitFor { vm.grid is GridUi.Ready }
        val rows = (vm.grid as GridUi.Ready).rows
        val all = vm.nearest(rows)

        rule.onNodeWithText("Od hodiny").performClick()
        rule.onNode(hasText("Od 14:00")).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(LocalTime.of(14, 0), vm.fromTime)
        val visible = vm.visibleRows(rows)
        assertTrue(visible.size > 20)
        assertTrue(visible.flatMap { r -> r.cells.flatMap { it.slots } }.all { it.start.hour >= 14 })
        rule.onNodeWithText("Dopoledne", useUnmergedTree = true).assertExists() // zůstal jen filtr, sloupec zmizel

        rule.onNodeWithText("Od 14:00").performClick()
        rule.onNodeWithText("Kdykoliv").performClick()
        rule.waitForIdle()
        assertEquals(all, vm.nearest(rows))
    }

    /** Hledání běží na pozadí a výsledek předává hlavnímu vláknu, které se v testu musí posunout ručně. */
    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(20_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private companion object {
        const val KNOWN = "+420600000001"
        const val UNKNOWN = "+420600000002"
    }
}
