package cz.hairmony.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import cz.hairmony.HairmonyApp
import cz.hairmony.data.Appointment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Otevřená aplikace se ptá na změny z druhého telefonu častěji než na pozadí.
        lifecycleScope.launch {
            val sync = (application as HairmonyApp).container.sync
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(Dispatchers.IO) { sync.sync() }
                    delay(30_000)
                }
            }
        }
        enableEdgeToEdge()
        setContent {
            HairmonyTheme {
                // Klávesnice zmenší celou obrazovku, takže nezakryje psané pole. Platí pro všechny obrazovky.
                Box(Modifier.fillMaxSize().imePadding()) { HairmonyRoot() }
            }
        }
    }
}

enum class Screen { HOME, NEW, SLOTS, PICK_CLIENT, SETTINGS, CLIENTS, CLIENT, CHEM_EDIT, CHEM_PLAN, WORK_HOURS, SALES, PAY }

@Composable
fun HairmonyRoot() {
    val booking: BookingViewModel = viewModel()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var clientId by rememberSaveable { mutableLongStateOf(0L) }
    // Část nastavení, která se má otevřít rovnou (null = nabídka).
    var settingsSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    fun openSettings(section: SettingsSection?) {
        settingsSection = section
        screen = Screen.SETTINGS
    }
    val home = rememberHomeState()
    var chemTarget by rememberSaveable(stateSaver = ChemTarget.Saver) { mutableStateOf<ChemTarget?>(null) }
    var chemPlanVisit by rememberSaveable { mutableIntStateOf(0) }
    val chemPlan = rememberChemPlanState(chemPlanVisit)
    // Kam se vrátit ze zápisu chemie.
    var chemReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
    // Kam se vrátit z nového termínu nebo úpravy (přehled, nebo karta klientky).
    var bookingReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
    fun openEdit(a: Appointment) {
        booking.startEdit(a)
        bookingReturn = screen
        screen = Screen.NEW
    }
    fun openPay(a: Appointment) {
        booking.startPay(a)
        bookingReturn = screen
        screen = Screen.PAY
    }
    // Hledání a listování hovory v seznamu klientek přežije otevření karty, návratem na přehled se zahodí.
    val saved = rememberSaveableStateHolder()
    LaunchedEffect(screen) { if (screen == Screen.HOME) saved.removeState(Screen.CLIENTS) }
    fun openChemistry(t: ChemTarget) {
        chemTarget = t
        chemReturn = screen
        screen = Screen.CHEM_EDIT
    }

    BackHandler(enabled = screen != Screen.HOME) {
        screen = when (screen) {
            Screen.NEW, Screen.PAY -> bookingReturn
            Screen.SLOTS -> Screen.NEW
            Screen.PICK_CLIENT -> Screen.SLOTS
            Screen.CLIENT -> Screen.CLIENTS
            Screen.CHEM_EDIT -> chemReturn
            else -> Screen.HOME
        }
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            onNew = {
                booking.reset()
                bookingReturn = Screen.HOME
                screen = Screen.NEW
            },
            onSettings = ::openSettings,
            onClients = { screen = Screen.CLIENTS },
            onEdit = ::openEdit,
            onPay = ::openPay,
            onChemistry = ::openChemistry,
            onChemPlan = {
                chemPlanVisit++
                screen = Screen.CHEM_PLAN
            },
            onWorkHours = { screen = Screen.WORK_HOURS },
            onSales = { screen = Screen.SALES },
            home = home,
        )
        Screen.NEW -> NewBookingScreen(
            vm = booking,
            onBack = { screen = bookingReturn },
            onFindSlot = {
                booking.loadGrid()
                screen = Screen.SLOTS
            },
        )
        Screen.SLOTS -> SlotsScreen(
            vm = booking,
            onBack = { screen = Screen.NEW },
            onBooked = { screen = bookingReturn },
            onPickClient = { screen = Screen.PICK_CLIENT },
        )
        Screen.PICK_CLIENT -> ClientPickScreen(
            vm = booking,
            onBack = { screen = Screen.SLOTS },
            onBooked = { screen = bookingReturn },
        )
        Screen.SETTINGS -> SettingsScreen(settingsSection, onBack = { screen = Screen.HOME })
        Screen.CLIENTS -> saved.SaveableStateProvider(Screen.CLIENTS) {
            ClientsScreen(
                onBack = { screen = Screen.HOME },
                onOpen = {
                    clientId = it
                    screen = Screen.CLIENT
                },
                onSettings = { openSettings(SettingsSection.HISTORY) },
            )
        }
        Screen.CLIENT -> ClientDetailScreen(
            clientId,
            onBack = { screen = Screen.CLIENTS },
            onChemistry = ::openChemistry,
            onEdit = ::openEdit,
            onPay = ::openPay,
        )
        Screen.CHEM_EDIT -> {
            val t = chemTarget
            if (t != null) ChemistryEditScreen(t, onBack = { screen = chemReturn }) else LaunchedEffect(Unit) { screen = Screen.HOME }
        }
        Screen.CHEM_PLAN -> ChemistryPlanScreen(chemPlan, onBack = { screen = Screen.HOME }, onOpen = ::openChemistry)
        Screen.WORK_HOURS -> WorkHoursScreen(onBack = { screen = Screen.HOME })
        Screen.PAY -> PaymentScreen(booking, onDone = { screen = bookingReturn })
        Screen.SALES -> EetScreen(onBack = { screen = Screen.HOME })
    }
}
