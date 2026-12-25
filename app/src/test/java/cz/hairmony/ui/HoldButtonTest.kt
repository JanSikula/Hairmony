package cz.hairmony.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HoldButtonTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private var count = 0
    private val enabled = mutableStateOf(true)
    private val button get() = rule.onNodeWithText("Zaevidovat")

    @Before
    fun show() {
        rule.setContent { HoldButton("Zaevidovat", enabled.value, onHeld = { count++ }) }
        rule.mainClock.autoAdvance = false
    }

    private fun hold(ms: Long) {
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(ms)
    }

    private fun release() {
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
    }

    @Test
    fun `klepnuti a predcasne pusteni nic neudela`() {
        button.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(HOLD_MS * 2)
        hold(HOLD_MS - 200)
        release()
        // Další držení začíná od nuly, zbytek času z minula nestačí.
        hold(HOLD_MS - 200)
        release()
        assertEquals(0, count)
    }

    @Test
    fun `po cele dobe se spusti jen jednou, i kdyz prst zustane`() {
        hold(HOLD_MS + 200)
        assertEquals(1, count)
        rule.mainClock.advanceTimeBy(HOLD_MS * 3)
        release()
        assertEquals(1, count)
    }

    @Test
    fun `odjeti prstem mimo tlacitko nic neudela`() {
        hold(HOLD_MS / 2)
        button.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 2000f)) }
        rule.mainClock.advanceTimeBy(HOLD_MS * 2)
        release()
        assertEquals(0, count)
    }

    @Test
    fun `vypnute tlacitko nereaguje`() {
        enabled.value = false
        rule.mainClock.advanceTimeBy(100)
        hold(HOLD_MS * 2)
        release()
        assertEquals(0, count)
    }
}
