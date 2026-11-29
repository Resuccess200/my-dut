package com.zhchmmx.idutmaterial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.zhchmmx.idutmaterial.data.LoginBus
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.ui.LoginScreen
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme

class LoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    LoginScreen(
                        onBack = { finish() },
                        onWebLogin = {
                            openWeb(
                                this,
                                "${ModuleCatalog.SSO_LOGIN}?service=${encode(ModuleCatalog.EHALL)}",
                                "统一身份认证",
                                false
                            )
                            finish()
                        },
                        onSuccess = {
                            LoginBus.refresh(this)
                            setResult(RESULT_OK)
                            finish()
                        }
                    )
                }
            }
        }
    }

    private fun encode(url: String): String =
        java.net.URLEncoder.encode(url, "UTF-8")
}
