package cz.hairmony.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

enum class Screen { HOME, NEW, SLOTS, SETTINGS }

@Composable
fun HairmonyRoot() {
    val booking: BookingViewModel = viewModel()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }

    BackHandler(enabled = screen != Screen.HOME) {
        screen = if (screen == Screen.SLOTS) Screen.NEW else Screen.HOME
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            onNew = {
                booking.reset()
                screen = Screen.NEW
            },
            onSettings = { screen = Screen.SETTINGS },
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
        )
        Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.HOME })
    }
}
