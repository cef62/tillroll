package app.tillroll.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.tillroll.shared.App
import app.tillroll.updater.AppUpdater
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Application assets: the updater lives for the whole process and must not hold this activity.
        val assets = applicationContext.assets
        val updates =
            AppUpdater.get(
                this,
                BuildConfig.UPDATE_BASE_URL,
                bundledRules = { assets.open("rules.json").use { it.readBytes() } },
            )
        // The installer's confirmation dialog opens only while the app is in the foreground (ADR 0140).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updates.pendingConfirm.filterNotNull().collect {
                    updates.pendingConfirm.value = null
                    startActivity(it)
                }
            }
        }
        setContent { App(updates) }
    }
}
