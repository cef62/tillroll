package app.tillroll.shared.update

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The self-updater as the UI sees it (ADR 0140). The Android app implements it in `:updater`. */
interface AppUpdates {
    /** Installed version name, such as `0.2.0`. */
    val appVersion: String

    val state: StateFlow<UpdateState>

    /** Version of the parsing rules in use: bundled, or a newer signed file fetched by [check] (ADR 0141). */
    val rulesVersion: StateFlow<Int>

    /** Looks for a newer app and newer parsing rules. Does nothing while a check or download runs. */
    fun check()

    /** Downloads the update found by [check], verifies it and opens the system installer. */
    fun install()

    /** For screenshots, previews and platforms without a self-updater. */
    class Fixed(
        override val appVersion: String,
        state: UpdateState = UpdateState.Idle,
        rulesVersion: Int = 1,
    ) : AppUpdates {
        override val state = MutableStateFlow(state)
        override val rulesVersion = MutableStateFlow(rulesVersion)

        override fun check() = Unit

        override fun install() = Unit
    }
}

sealed interface UpdateState {
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class Available(
        val version: String,
    ) : UpdateState

    data class Downloading(
        val version: String,
    ) : UpdateState

    /** The system installer has the APK; the user confirms there. */
    data object Installing : UpdateState

    data class Failed(
        val reason: Reason,
    ) : UpdateState

    enum class Reason {
        /** No network, server error, or a file over its size limit. */
        Network,

        /** The update file or APK failed a check (hash, package, signer, version): nothing was installed. */
        Rejected,

        /** The system installer refused or the user cancelled. */
        NotInstalled,
    }
}
