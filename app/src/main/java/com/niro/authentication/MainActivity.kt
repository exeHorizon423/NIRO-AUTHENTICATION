package com.niro.authentication

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.niro.authentication.ui.NiroApp
import com.niro.authentication.ui.NiroTheme
import com.niro.authentication.util.ClipboardHelper

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Blocks screenshots, screen recording and the recent-apps thumbnail, so codes can't leak.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        super.onCreate(savedInstanceState)
        setContent {
            Root()
        }
    }

    @Composable
    private fun Root() {
        val mode = vm.themeMode // 0 system, 1 light, 2 dark, 3 AMOLED
        val dark = when (mode) {
            1 -> false
            2, 3 -> true
            else -> isSystemInDarkTheme()
        }
        DisposableEffect(dark) {
            val style = if (dark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose { }
        }
        NiroTheme(dark = dark, amoled = mode == 3) {
            NiroApp(vm)
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onAppForegrounded()
        ClipboardHelper.clearIfExpired(this)
    }

    override fun onStop() {
        vm.onAppBackgrounded()
        super.onStop()
    }
}
