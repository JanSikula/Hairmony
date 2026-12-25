package cz.hairmony.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Jak dlouho se tlačítko drží. */
internal const val HOLD_MS = 1200L

private val HoldFill = Color(0xFF2E7D32)

/**
 * Tlačítko proti nechtěnému klepnutí: při držení se vybarvuje zleva doprava a [onHeld] se zavolá, až je vybarvené celé.
 * Dřívější puštění nic neudělá a vybarvení zmizí. Průběh se počítá z času, ne z animací, protože ty jde v telefonu vypnout
 * a tlačítko by pak reagovalo na pouhé klepnutí.
 */
@Composable
internal fun HoldButton(text: String, enabled: Boolean, onHeld: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val held by rememberUpdatedState(onHeld)
    var progress by remember { mutableFloatStateOf(0f) }
    val colors = MaterialTheme.colorScheme

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(CircleShape)
                .background(if (enabled) ActiveBlue else colors.onSurface.copy(alpha = 0.12f))
                .drawBehind { drawRect(HoldFill, size = Size(size.width * progress, size.height)) }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    // Čtečka obrazovky držení neumí, její potvrzení už je dvojí klepnutí na vybrané tlačítko.
                    if (enabled) onClick { held(); true } else disabled()
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(onPress = {
                        val filling = scope.launch {
                            val start = withFrameNanos { it }
                            while (progress < 1f) progress = withFrameNanos { (it - start) / (HOLD_MS * 1_000_000f) }.coerceIn(0f, 1f)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            held()
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            filling.cancel()
                            progress = 0f
                        }
                    })
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                color = if (enabled) Color.White else colors.onSurface.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
        }
        Text("Podržte, dokud se tlačítko celé nevybarví.", style = MaterialTheme.typography.bodySmall)
    }
}
