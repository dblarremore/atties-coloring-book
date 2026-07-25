package com.hayesbh.averyscoloringbook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.hayesbh.averyscoloringbook.ui.AverysColoringBookApp
import com.hayesbh.averyscoloringbook.ui.theme.AverysColoringBookTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AverysColoringBookTheme {
                AverysColoringBookApp()
            }
        }
    }
}

