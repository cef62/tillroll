package app.tillroll.shared.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tillroll.shared.ui.Strings
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.Biometric
import app.tillroll.shared.ui.lock.LockMessage
import app.tillroll.shared.ui.lock.MIN_PASSWORD_LENGTH
import app.tillroll.shared.ui.lock.PasswordChange
import kotlinx.coroutines.launch

// Step 2D (ADR 0110). Password fields are secure text fields (no copy, masked) over a TextFieldState kept with plain
// remember, never rememberTextFieldState or rememberSaveable: a saved instance state would put the typed password into
// the activity's Bundle.

/** Shown instead of the app while it is locked. Opens the fingerprint prompt once on arrival when it is on. */
@Composable
fun LockScreen(lock: AppLock) {
    val state by lock.state.collectAsState()
    val password = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (state.biometric == Biometric.On) lock.unlockWithBiometric() }
    val submit = {
        if (!busy && password.text.isNotEmpty()) {
            busy = true
            scope.launch {
                try {
                    lock.unlock(password.text.toString())
                } finally {
                    password.clearText()
                    busy = false
                }
            }
        }
    }
    Scaffold { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The password check takes about a second (PBKDF2, ADR 0110): a ring turns around the lock meanwhile.
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.fillMaxSize().semantics(properties = checking),
                    )
                }
                Icon(
                    TillrollIcons.Lock,
                    contentDescription = null,
                    Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                Strings.LOCKED_TITLE,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            val message = state.message
            OutlinedSecureTextField(
                state = password,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(Strings.PASSWORD) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
                isError = message != null,
                supportingText = message?.let { { Text(it.text()) } },
            )
            Button(
                onClick = { submit() },
                // Always enabled (submit ignores an empty field and a second tap while checking): a disabled
                // button's text fails the contrast check.
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(Strings.UNLOCK)
            }
            if (state.biometric == Biometric.On) {
                OutlinedButton(onClick = lock::unlockWithBiometric, modifier = Modifier.fillMaxWidth()) {
                    Icon(TillrollIcons.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(Strings.USE_FINGERPRINT)
                }
            }
        }
    }
}

/** Settings, Security, App lock: set, change or remove the password and turn fingerprint unlock on or off. */
@Composable
fun AppLockScreen(
    lock: AppLock,
    onBack: () -> Unit,
) {
    val state by lock.state.collectAsState()
    var dialog by remember { mutableStateOf<PasswordDialog?>(null) }
    ScreenScaffold(Strings.APP_LOCK, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(Strings.PASSWORD)
            if (!state.enabled) {
                ActionRow(Strings.SET_PASSWORD, Strings.SET_PASSWORD_BODY, TillrollIcons.Lock) {
                    dialog =
                        PasswordDialog.Set
                }
            } else {
                ActionRow(Strings.CHANGE_PASSWORD, Strings.APP_LOCK_ON, TillrollIcons.Lock) {
                    dialog =
                        PasswordDialog.Change
                }
                ActionRow(Strings.TURN_OFF_LOCK, Strings.TURN_OFF_LOCK_BODY, null) { dialog = PasswordDialog.TurnOff }
            }
            val on = state.biometric == Biometric.On
            val available = state.biometric != Biometric.Unavailable
            // Errors from turning it on show here; on the lock screen they show under the password.
            val error =
                state.message?.takeIf {
                    it is LockMessage.BiometricError ||
                        it is LockMessage.BiometricInvalidated
                }
            ListItem(
                headlineContent = { Text(Strings.FINGERPRINT_UNLOCK) },
                modifier =
                    Modifier.toggleable(
                        value = on,
                        enabled = available,
                        role = Role.Switch,
                        onValueChange = lock::setBiometric,
                    ),
                supportingContent = {
                    Text(error?.text() ?: if (available) Strings.FINGERPRINT_ON else Strings.FINGERPRINT_UNAVAILABLE)
                },
                leadingContent = { Icon(TillrollIcons.Fingerprint, contentDescription = null) },
                // The whole row toggles; the switch only shows the state.
                trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = available) },
            )
            Text(
                Strings.APP_LOCK_NOTE,
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    dialog?.let { PasswordDialog(it, lock) { dialog = null } }
}

/** A row that runs an action in place (opens a dialog), unlike NavigationRow which opens a screen. */
@Composable
private fun ActionRow(
    title: String,
    supporting: String,
    icon: ImageVector?,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        supportingContent = { Text(supporting) },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
    )
}

private enum class PasswordDialog(
    val title: String,
    val current: Boolean,
    val new: Boolean,
    val confirm: String,
) {
    Set(Strings.SET_PASSWORD, current = false, new = true, confirm = Strings.SAVE),
    Change(Strings.CHANGE_PASSWORD, current = true, new = true, confirm = Strings.SAVE),
    TurnOff(Strings.TURN_OFF_LOCK, current = true, new = false, confirm = Strings.TURN_OFF),
}

@Composable
private fun PasswordDialog(
    kind: PasswordDialog,
    lock: AppLock,
    onDismiss: () -> Unit,
) {
    val current = remember { TextFieldState() }
    val new = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(kind.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (kind.current) PasswordField(Strings.CURRENT_PASSWORD, current)
                if (kind.new) {
                    PasswordField(Strings.NEW_PASSWORD, new)
                    PasswordField(Strings.CONFIRM_PASSWORD, repeat)
                }
                if (busy) {
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().semantics(properties = checking),
                    )
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Start,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (kind.new && new.text.toString() != repeat.text.toString()) {
                        error = Strings.PASSWORDS_DIFFER
                        return@TextButton
                    }
                    busy = true
                    scope.launch {
                        val result =
                            when (kind) {
                                PasswordDialog.Set -> lock.setPassword(null, new.text.toString())
                                PasswordDialog.Change -> lock.setPassword(current.text.toString(), new.text.toString())
                                PasswordDialog.TurnOff -> lock.turnOff(current.text.toString())
                            }
                        busy = false
                        error =
                            when (result) {
                                PasswordChange.Done -> return@launch onDismiss()
                                PasswordChange.WrongPassword -> Strings.WRONG_PASSWORD
                                PasswordChange.TooShort -> Strings.tooShort(MIN_PASSWORD_LENGTH)
                                is PasswordChange.Wait -> Strings.waitSeconds(result.seconds)
                            }
                    }
                },
            ) { Text(kind.confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(Strings.CANCEL) } },
    )
}

@Composable
private fun PasswordField(
    label: String,
    state: TextFieldState,
) {
    OutlinedSecureTextField(state = state, label = { Text(label) })
}

// TalkBack announces the check when it starts, without the user moving focus to the indicator.
private val checking: SemanticsPropertyReceiver.() -> Unit = {
    contentDescription = Strings.CHECKING_PASSWORD
    liveRegion = LiveRegionMode.Polite
}

private fun LockMessage.text(): String =
    when (this) {
        LockMessage.WrongPassword -> Strings.WRONG_PASSWORD
        is LockMessage.Wait -> Strings.waitSeconds(seconds)
        LockMessage.BiometricInvalidated -> Strings.BIOMETRIC_INVALIDATED
        is LockMessage.BiometricError -> text
    }
