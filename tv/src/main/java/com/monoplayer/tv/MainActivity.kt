package com.monoplayer.tv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme

class MainActivity : ComponentActivity() {

    private lateinit var model: TvModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model = TvModel(this)
        model.start()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                TvApp(model)
            }
        }
    }

    override fun onDestroy() {
        model.stop()
        super.onDestroy()
    }
}
