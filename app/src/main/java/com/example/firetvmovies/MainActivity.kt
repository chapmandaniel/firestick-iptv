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
import com.example.firetvmovies.ui.BrowseScreen
import com.example.firetvmovies.ui.DetailsScreen
import com.example.firetvmovies.ui.LoginScreen
import com.example.firetvmovies.ui.PlayerScreen

val Background = Color(0xFF0E1016)
val Accent = Color(0xFFF5B841)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    onPrimary = Color.Black,
                    background = Background,
                    surface = Background,
                ),
            ) {
                val vm: AppViewModel = viewModel()
                val screen = vm.screen
                val stateHolder = rememberSaveableStateHolder()

                BackHandler(enabled = screen is Screen.Details || screen is Screen.Player) { vm.back() }

                // Text defaults to black outside a TV Surface, so set white for the whole app.
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Box(Modifier.fillMaxSize().background(Background)) {
                        when (screen) {
                            Screen.Login -> LoginScreen(vm)
                            // Keeps the grid's scroll position while a movie is open.
                            Screen.Browse -> stateHolder.SaveableStateProvider("browse") { BrowseScreen(vm) }
                            is Screen.Details -> DetailsScreen(vm, screen.movie)
                            is Screen.Player -> PlayerScreen(vm, screen.movie, screen.url)
                        }
                    }
                }
            }
        }
    }
}
