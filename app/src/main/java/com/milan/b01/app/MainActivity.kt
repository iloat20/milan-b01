package com.milan.b01.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.milan.b01.ui.login.LoginScreen
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MilanTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MilanBackground) {
                    LoginScreen()
                }
            }
        }
    }
}
