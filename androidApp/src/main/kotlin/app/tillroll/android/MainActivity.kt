package app.tillroll.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tillroll.shared.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { App(scan = { ScanEntry(it) }) }
    }
}
