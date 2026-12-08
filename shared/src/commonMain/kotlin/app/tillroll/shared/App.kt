package app.tillroll.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Root of the UI, shared by every platform. Shows the app name, plus an optional status line and action that the
 * platform shell fills in (spike 1A uses them for notification access).
 */
@Composable
fun App(
    notice: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(AppInfo.NAME, style = MaterialTheme.typography.headlineMedium)
                notice?.let { Text(it) }
                actionLabel?.let { Button(onClick = onAction) { Text(it) } }
            }
        }
    }
}
