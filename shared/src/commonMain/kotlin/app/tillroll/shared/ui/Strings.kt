package app.tillroll.shared.ui

import app.tillroll.shared.ui.screens.BackupResult
import app.tillroll.shared.update.UpdateState

// ponytail: English only, in one object so a move to Compose resources (when a second language comes) is mechanical.
internal object Strings {
    const val OVERVIEW = "Overview"
    const val EXPENSES = "Expenses"
    const val BUDGETS = "Budgets"
    const val SETTINGS = "Settings"
    const val BACK = "Back"
    const val OK = "OK"

    fun pickDate(field: String) = "Pick a date: $field"

    // Attachment previews (ADR 0190).
    const val OPEN_FILE = "Open"
    const val CANNOT_SHOW_FILE = "This file cannot be shown. It may be damaged or protected by a password."
    const val PREVIOUS_PAGE = "Previous page"
    const val NEXT_PAGE = "Next page"
    const val ZOOM_IN = "Zoom in"
    const val ZOOM_OUT = "Zoom out"

    fun page(
        page: Int,
        count: Int,
    ) = "Page $page of $count"

    const val OVERVIEW_EMPTY_TITLE = "No spending yet this month"
    const val OVERVIEW_EMPTY_BODY = "Google Pay payments and the receipts you scan show up here."

    const val EXPENSES_EMPTY_TITLE = "No expenses yet"
    const val EXPENSES_EMPTY_BODY = "Add one by hand, or scan a receipt."
    const val ADD_EXPENSE = "Add expense"
    const val SCAN_RECEIPT = "Scan receipt"

    const val BUDGETS_EMPTY_TITLE = "No budgets yet"
    const val BUDGETS_EMPTY_BODY = "Set a monthly limit for a category. Each currency keeps its own total."

    const val SETTINGS_CAPTURE = "Capture"
    const val SETTINGS_EXPORT = "Export"
    const val TRIP_EXPORT = "Trip export"
    const val TRIP_EXPORT_BODY = "Work expenses to CSV, with a zip of receipts"
    const val GOOGLE_PAY_CAPTURE = "Google Pay payments"
    const val GOOGLE_PAY_CAPTURE_BODY = "Read payment notifications from Google Wallet"
    const val SETTINGS_UPDATES = "Updates"
    const val APP_UPDATES = "App updates"
    const val PARSING_RULES = "Payment parsing rules"

    fun updateStatus(
        appVersion: String,
        state: UpdateState,
    ): String =
        when (state) {
            UpdateState.Idle -> "Version $appVersion. Tap to check for updates"
            UpdateState.Checking -> "Checking for updates…"
            UpdateState.UpToDate -> "Version $appVersion is the latest"
            is UpdateState.Available -> "Version ${state.version} is ready. Tap to install"
            is UpdateState.Downloading -> "Downloading version ${state.version}…"
            UpdateState.Installing -> "Confirm the update in the system dialog"
            is UpdateState.Failed ->
                when (state.reason) {
                    UpdateState.Reason.Network -> "Could not reach the update server. Tap to retry"
                    UpdateState.Reason.Rejected -> "The update failed its security check and was deleted. Tap to retry"
                    UpdateState.Reason.NotInstalled -> "The update was not installed. Tap to retry"
                }
        }

    fun rulesStatus(version: Int) = "Version $version"

    const val CAPTURE_ON = "Capture is on"
    const val CAPTURE_OFF = "Capture is off"
    const val CAPTURE_WHAT =
        "After you pay with your phone, Google Wallet shows a notification. Tillroll reads it and keeps the amount, " +
            "the shop and the card nickname as a draft for you to confirm. Nothing leaves your phone."
    const val CAPTURE_TURN_ON = "Turn on notification access"
    const val CAPTURE_MANAGE = "Notification access settings"
    const val CAPTURE_RESTRICTED_TITLE = "If the switch is greyed out"
    const val CAPTURE_RESTRICTED_STEPS =
        "Android blocks this setting for apps installed from a file. To allow it:\n" +
            "1. Open App info.\n" +
            "2. Tap ⋮ at the top right, then Allow restricted settings, and confirm.\n" +
            "3. Come back here and turn on notification access."
    const val CAPTURE_APP_INFO = "Open App info"
    const val CAPTURE_DRAFTS = "Captured payments"
    const val CAPTURE_NO_DRAFTS = "No payments captured yet."
    const val CAPTURE_STORE_UNAVAILABLE =
        "Tillroll's storage is not available, so captured payments wait on this phone and are saved once it opens."

    const val EXPENSE = "Expense"
    const val EDIT_EXPENSE = "Edit expense"
    const val NOT_BUILT_TITLE = "Coming soon"
    const val EXPENSE_DETAIL_BODY = "Amount, shop, category and the attached receipt will show here."
    const val EDIT_EXPENSE_BODY = "A form for amount, currency, date, shop and category will show here."
    const val SCAN_BODY = "The camera opens here to scan a paper receipt."

    // App lock (step 2D, ADR 0110).
    const val SETTINGS_SECURITY = "Security"
    const val APP_LOCK = "App lock"
    const val APP_LOCK_ON = "On: locks 30 seconds after you leave Tillroll"
    const val APP_LOCK_OFF = "Off"
    const val LOCKED_TITLE = "Tillroll is locked"
    const val PASSWORD = "Password"
    const val UNLOCK = "Unlock"
    const val CHECKING_PASSWORD = "Checking password"
    const val USE_FINGERPRINT = "Use fingerprint"
    const val WRONG_PASSWORD = "Wrong password"
    const val BIOMETRIC_INVALIDATED =
        "Fingerprints changed on this phone, so fingerprint unlock was turned off. Unlock with your password, " +
            "then turn it on again in Settings."
    const val SET_PASSWORD = "Set a password"
    const val SET_PASSWORD_BODY = "Ask for it when you open Tillroll"
    const val CHANGE_PASSWORD = "Change password"
    const val TURN_OFF_LOCK = "Turn off app lock"
    const val TURN_OFF_LOCK_BODY = "Stop asking for the password"
    const val CURRENT_PASSWORD = "Current password"
    const val NEW_PASSWORD = "New password"
    const val CONFIRM_PASSWORD = "Repeat new password"
    const val PASSWORDS_DIFFER = "The two passwords differ"
    const val FINGERPRINT_UNLOCK = "Unlock with fingerprint"
    const val FINGERPRINT_ON = "Asks for your fingerprint first; the password always works"
    const val FINGERPRINT_UNAVAILABLE = "Needs a password, Android 11 or later and an enrolled fingerprint"
    const val SAVE = "Save"
    const val CANCEL = "Cancel"
    const val TURN_OFF = "Turn off"
    const val APP_LOCK_NOTE =
        "Your data is always encrypted on this phone. The app lock keeps out someone holding your unlocked phone. " +
            "Forgot the password? There is no reset: clear Tillroll's data in Android settings and import your last export."

    fun tooShort(min: Int) = "Use at least $min characters"

    fun waitSeconds(seconds: Int) = "Too many wrong tries. Try again in $seconds s"

    // Backup (step 2E, ADR 0120; Settings wiring ADR 0150).
    const val SETTINGS_BACKUP = "Backup"
    const val BACKUP = "Backup"
    const val BACKUP_ROW_BODY = "Export to a folder, or restore from one"
    const val BACKUP_WHAT =
        "Tillroll keeps your data only on this phone. An export copies every expense, photo, category and limit " +
            "into a folder you pick, as readable JSON files. Pick a folder that is copied off the phone, such as a " +
            "cloud drive."
    const val BACKUP_FOLDER = "Backup folder"
    const val BACKUP_NO_FOLDER = "None yet. Tap to pick one"
    const val BACKUP_ACTIONS = "Actions"
    const val EXPORT_NOW = "Export now"
    const val EXPORTING = "Exporting…"
    const val EXPORT_NOW_BODY = "Write this phone's data to the folder. Nothing in the folder is removed"
    const val EXPORT_UNAVAILABLE = "Your data is not open, so there is nothing to export"
    const val PICK_FOLDER_FIRST = "Pick a backup folder first"
    const val RESTORE = "Erase and restore"
    const val RESTORING = "Restoring…"
    const val RESTORE_BODY = "Replace this phone's data with the export in the folder"
    const val RESTORE_CONFIRM_TITLE = "Erase and restore?"
    const val RESTORE_CONFIRM = "Erase and restore"
    const val BACKUP_KEY_LOST =
        "Your data could not be opened on this phone, so nothing can be shown or exported. Nothing was changed or " +
            "deleted. Pick the folder with your last export and restore it."
    const val BACKUP_RESTORE_PENDING =
        "The last restore did not finish, so some data may be missing. Restore again from the same folder."
    const val DATA_KEY_LOST_TITLE = "Your data could not be opened"
    const val DATA_KEY_LOST_BODY =
        "Nothing was changed or deleted. To get it back, restore your last export in Settings, Backup."
    const val DATA_UNAVAILABLE_BODY = "Nothing was changed or deleted. Close Tillroll and open it again."
    const val DATA_OPENING = "Opening your data…"

    fun restoreConfirm(
        folder: String,
        keyLost: Boolean,
    ) = if (keyLost) {
        "The unreadable data on this phone is erased, then the export in $folder is imported."
    } else {
        "Every expense, photo, category and limit on this phone is erased, then the export in $folder is imported. " +
            "Anything not in that export is lost. Export first if you are not sure."
    }

    fun backupResult(result: BackupResult): String =
        when (result) {
            is BackupResult.Exported -> "Exported ${expenses(result.expenses)}." + problems(result.problems)
            is BackupResult.Restored -> "Restored ${expenses(result.expenses)}." + problems(result.problems)
            is BackupResult.NothingToRestore ->
                "This folder holds no Tillroll export. Nothing was erased." + problems(result.problems)
            is BackupResult.Failed -> "Failed: ${result.reason}"
        }

    private fun expenses(count: Int) = if (count == 1) "1 expense" else "$count expenses"

    // ponytail: lists at most 5 paths; the rest are only counted.
    private fun problems(paths: List<String>) =
        when {
            paths.isEmpty() -> ""
            else ->
                " ${paths.size} " + (if (paths.size == 1) "file" else "files") + " could not be used: " +
                    paths.take(5).joinToString() + (if (paths.size > 5) ", …" else "") + "."
        }
}
