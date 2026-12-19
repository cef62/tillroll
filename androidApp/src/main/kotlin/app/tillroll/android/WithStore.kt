package app.tillroll.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import app.tillroll.shared.ui.screens.DataProblem
import app.tillroll.shared.ui.screens.DataProblemScreen

/**
 * Draws [content] with the open store, or a screen titled [title] that says why it cannot (opening, key lost,
 * restoring). [MainActivity] opens the store once the app is unlocked. Keyed on the store, so a restore that replaces
 * it rebuilds [content] and nothing keeps reading the closed one.
 */
@Composable
fun WithStore(
    title: String,
    onBack: (() -> Unit)? = null,
    content: @Composable (Store) -> Unit,
) {
    val state by AppData.state.collectAsState()
    when (val s = state) {
        is StoreState.Ready -> key(s.store) { content(s.store) }
        is StoreState.KeyLost -> DataProblemScreen(title, DataProblem.KEY_LOST, onBack)
        is StoreState.Unavailable -> DataProblemScreen(title, DataProblem.UNAVAILABLE, onBack)
        StoreState.Opening, StoreState.Restoring -> DataProblemScreen(title, DataProblem.OPENING, onBack)
    }
}
