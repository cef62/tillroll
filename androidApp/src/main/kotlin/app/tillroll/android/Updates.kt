package app.tillroll.android

import android.content.Context
import app.tillroll.capture.WalletRules
import app.tillroll.updater.AppUpdater

/** The one self-updater per process (ADR 0140), shared by the UI and the Wallet listener (rules, ADR 0141). */
object Updates {
    fun get(context: Context): AppUpdater {
        // Application assets: the updater lives for the whole process and must not hold an activity or service.
        val assets = context.applicationContext.assets
        return AppUpdater.get(
            context,
            BuildConfig.UPDATE_BASE_URL,
            bundledRules = { assets.open("rules.json").use { it.readBytes() } },
            // A signed file the Wallet parser cannot use never replaces the bundled rules.
            acceptRules = { runCatching { WalletRules.parse(it) }.isSuccess },
        )
    }
}
