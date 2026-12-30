package cz.hairmony.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Modrá vybraných tlačítek. Pevná: barvy podle tapety se od nevybraných špatně poznají. */
val ActiveBlue = Color(0xFF1565C0)

/** Filtr, který je vybraný (aktivní), je celý modrý. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun blueChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = ActiveBlue,
    selectedLabelColor = Color.White,
    selectedTrailingIconColor = Color.White,
)

@Composable
fun WarningCard(text: String, action: String, onAction: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** Dialog s upravitelným textem SMS. [onSend] vrací chybu, nebo null při úspěchu. */
@Composable
fun SmsDialog(
    title: String,
    initialText: String,
    onSend: (String) -> String?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initialText) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                )
                Spacer(Modifier.height(4.dp))
                Text("${text.length} znaků", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = onSend(text)
                if (err == null) {
                    Toast.makeText(context, "SMS odeslána", Toast.LENGTH_SHORT).show()
                    onDismiss()
                } else {
                    error = err
                }
            }) { Text("Odeslat") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Neposílat") } },
    )
}
