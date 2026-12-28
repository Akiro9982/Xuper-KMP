package com.xuperclean.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.xuperclean.core.history.HistoryLocations
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.tv.data.WatchStore
import com.xuperclean.tv.ui.AppRoot
import com.xuperclean.tv.ui.theme.XuperTheme
import com.xuperclean.tv.ui.theme.XuperTvTheme

/**
 * Actividad única de la app TV. Todo el flujo es Compose con foco D-pad.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WatchStore.init(this)
        HistoryRuntime.init(
            historyFile = HistoryLocations.androidHistoryFile(filesDir),
            legacyRaw = WatchStore.legacyHistoryJson(),
        )
        setContent {
            XuperTheme {
                XuperTvTheme {
                    AppRoot()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        HistoryRuntime.flush()
    }
}
