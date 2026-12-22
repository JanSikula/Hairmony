package cz.hairmony.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HairmonyTheme {
                HairmonyRoot()
            }
        }
    }
}

enum class Screen { HOME, NEW, SLOTS, PICK_CLIENT, SETTINGS, CLIENTS, CLIENT, CHEM_EDIT, CHEM_PLAN, WORK_HOURS }

@Composable
fun HairmonyRoot() {
    val booking: BookingViewModel = viewModel()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var clientId by rememberSaveable { mutableLongStateOf(0L) }
    val home = rememberHomeState()
    var chemTarget by rememberSaveable(stateSaver = ChemTarget.Saver) { mutableStateOf<ChemTarget?>(null) }
    // Kam se vrátit ze zápisu chemie.
    var chemReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
    fun openChemistry(t: ChemTarget) {
        chemTarget = t
        chemReturn = screen
        screen = Screen.CHEM_EDIT
    }

    BackHandler(enabled = screen != Screen.HOME) {
        screen = when (screen) {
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
                screen = Screen.NEW
            },
            onSettings = { screen = Screen.SETTINGS },
            onClients = { screen = Screen.CLIENTS },
            onEdit = { a ->
                booking.startEdit(a)
                screen = Screen.NEW
            },
            onChemistry = ::openChemistry,
            onChemPlan = { screen = Screen.CHEM_PLAN },
            onWorkHours = { screen = Screen.WORK_HOURS },
            home = home,
        )
        Screen.NEW -> NewBookingScreen(
            vm = booking,
            onBack = { screen = Screen.HOME },
            onFindSlot = {
                booking.loadGrid()
                screen = Screen.SLOTS
            },
        )
        Screen.SLOTS -> SlotsScreen(
            vm = booking,
            onBack = { screen = Screen.NEW },
            onBooked = { screen = Screen.HOME },
            onPickClient = { screen = Screen.PICK_CLIENT },
        )
        Screen.PICK_CLIENT -> ClientPickScreen(
            vm = booking,
            onBack = { screen = Screen.SLOTS },
            onBooked = { screen = Screen.HOME },
        )
        Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.HOME })
        Screen.CLIENTS -> ClientsScreen(
            onBack = { screen = Screen.HOME },
            onOpen = {
                clientId = it
                screen = Screen.CLIENT
            },
            onSettings = { screen = Screen.SETTINGS },
        )
        Screen.CLIENT -> ClientDetailScreen(clientId, onBack = { screen = Screen.CLIENTS }, onChemistry = ::openChemistry)
        Screen.CHEM_EDIT -> {
            val t = chemTarget
            if (t != null) ChemistryEditScreen(t, onBack = { screen = chemReturn }) else LaunchedEffect(Unit) { screen = Screen.HOME }
        }
        Screen.CHEM_PLAN -> ChemistryPlanScreen(onBack = { screen = Screen.HOME }, onOpen = ::openChemistry)
        Screen.WORK_HOURS -> WorkHoursScreen(onBack = { screen = Screen.HOME })
    }
}
