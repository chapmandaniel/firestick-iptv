package com.example.firetvmovies

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import com.example.firetvmovies.ui.DetailsScreen
import com.example.firetvmovies.ui.LoginScreen
import com.example.firetvmovies.ui.MainScreen
import com.example.firetvmovies.ui.PasswordScreen
import com.example.firetvmovies.ui.PlayerScreen
import com.example.firetvmovies.ui.ShowScreen
import com.example.firetvmovies.ui.TrailerScreen

val Background = Color(0xFF0E1016)
val DefaultAccent = Color(0xFFF5B841)

/** Reads "#RRGGBB" from the config; falls back to the default if it is missing or wrong. */
fun accentFrom(hex: String?): Color =
    hex?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: DefaultAccent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: AppViewModel = viewModel()
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = accentFrom(vm.config.accentColor),
                    onPrimary = Color.Black,
                    background = Background,
                    surface = Background,
                ),
            ) {
                val screen = vm.screen
                val stateHolder = rememberSaveableStateHolder()

                BackHandler(
                    enabled = screen !is Screen.Main && !(screen is Screen.Login && vm.playlists.isEmpty()) ||
                        (screen is Screen.Main && vm.section != Section.Home && vm.active != null),
                ) { vm.back() }

                // Text defaults to black outside a TV Surface, so set white for the whole app.
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Box(Modifier.fillMaxSize().background(Background)) {
                        when (screen) {
                            Screen.Login -> LoginScreen(vm)
                            is Screen.Password -> PasswordScreen(vm, screen.playlist)
                            // Keeps scroll positions while a movie is open.
                            Screen.Main -> stateHolder.SaveableStateProvider("main") { MainScreen(vm) }
                            is Screen.Details -> DetailsScreen(vm, screen.movie)
                            is Screen.Show -> ShowScreen(vm, screen.movie)
                            is Screen.Player -> PlayerScreen(vm, screen.movie, screen.url, screen.startAt, screen.episode)
                            is Screen.Trailer -> TrailerScreen(vm, screen.movie, screen.videoId)
                        }
                    }
                }
            }
        }
    }
}
