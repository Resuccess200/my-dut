package com.zhchmmx.idutmaterial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.zhchmmx.idutmaterial.ui.SettingsScreen
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                SettingsScreen(onBack = { finish() })
            }
        }
    }
}
