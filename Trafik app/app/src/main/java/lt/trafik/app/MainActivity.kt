package lt.trafik.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import lt.trafik.app.ui.nav.TrafikNavHost
import lt.trafik.app.ui.theme.TrafikTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as TrafikApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                TrafikTheme { TrafikNavHost() }
            }
        }
    }

    override fun onStart() { super.onStart(); container.location.start() }
    override fun onStop() { super.onStop(); container.location.stop() }
}
