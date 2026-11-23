package com.tubedrive.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubedrive.ui.home.HomeScreen
import com.tubedrive.ui.settings.SettingsScreen
import com.tubedrive.ui.setup.SetupScreen
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TubeDriveTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TubeDriveTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Td.c.bg)
                ) { AppRoot(vm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }
}

private enum class Screen { Setup, Home, Settings }

@Composable
private fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return
    var showSettings by rememberSaveable { mutableStateOf(false) }

    val screen = when {
        !s.setupComplete -> Screen.Setup
        showSettings -> Screen.Settings
        else -> Screen.Home
    }
    if (screen == Screen.Settings) BackHandler { showSettings = false }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            when {
                // Home ⇄ Settings: standard push/pop slide.
                initialState == Screen.Home && targetState == Screen.Settings ->
                    (slideInHorizontally(tween(300)) { it } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(200)))
                initialState == Screen.Settings && targetState == Screen.Home ->
                    (slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(300)) { it } + fadeOut(tween(200)))
                // Finishing setup (or resetting): gentle fade + scale.
                else -> (fadeIn(tween(400)) + scaleIn(tween(400), initialScale = 0.96f)) togetherWith fadeOut(tween(250))
            }
        },
        label = "screen",
    ) { target ->
        when (target) {
            Screen.Setup -> SetupScreen(vm)
            Screen.Home -> HomeScreen(vm, s, onOpenSettings = { showSettings = true })
            Screen.Settings -> SettingsScreen(vm, s, onBack = { showSettings = false })
        }
    }
}
