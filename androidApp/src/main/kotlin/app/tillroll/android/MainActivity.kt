package app.tillroll.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tillroll.shared.App
import app.tillroll.updater.AppUpdater

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val updates =
            AppUpdater.get(this, BuildConfig.UPDATE_BASE_URL) { assets.open("rules.json").use { it.readBytes() } }
        setContent { App(updates) }
    }
}
