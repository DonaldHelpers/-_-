package com.monoplayer.tv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {

    // Переживает пересоздание окна, поэтому сервер и плеер не запускаются дважды.
    private val model: TvModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model.start()
        model.startClock()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color.Black,
                    surface = Color(0xFF111111),
                    onBackground = Color.White,
                    onSurface = Color.White,
                    onSurfaceVariant = Color(0xFF9A9A9A),
                    primary = Color.White
                )
            ) {
                TvApp(model)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.checkUpdate()
    }

    override fun onStop() {
        model.pauseForBackground()
        super.onStop()
    }
}
