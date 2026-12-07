package com.manikant.valo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.navigation.ValoNavHost

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ValoTheme {
                ValoNavHost()
            }
        }
    }
}
