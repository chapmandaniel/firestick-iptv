package com.example.firetvmovies.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.firetvmovies.data.Playlist
import com.example.firetvmovies.AppViewModel

@Composable
fun LoginScreen(vm: AppViewModel) {
    var server by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Sign in to your IPTV account", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Use the server address, username and password from your provider.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
            Field("Server (for example http://host:8080)", server, { server = it }, Modifier.focusRequester(first),
                keyboardType = KeyboardType.Uri, onNext = { focus.moveFocus(FocusDirection.Down) })
            Field("Username", username, { username = it },
                onNext = { focus.moveFocus(FocusDirection.Down) })
            Field("Password", password, { password = it }, keyboardType = KeyboardType.Password, hidden = true,
                onNext = { focus.moveFocus(FocusDirection.Down) })

            Button(onClick = { vm.login(server, username, password) }, enabled = !vm.loginBusy) {
                Text(if (vm.loginBusy) "Signing in…" else "Sign in")
            }
            vm.loginError?.let { Text(it, color = Color(0xFFFF8A80)) }
        }
    }
}

/** Asks for the password of a playlist that the config file lists. */
@Composable
fun PasswordScreen(vm: AppViewModel, playlist: Playlist) {
    var password by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Password for ${playlist.name}", style = MaterialTheme.typography.headlineMedium)
            Text(
                "${playlist.username} at ${playlist.server}. The password is saved on this device only.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
            Field("Password", password, { password = it }, Modifier.focusRequester(first),
                keyboardType = KeyboardType.Password, hidden = true,
                onNext = { focus.moveFocus(FocusDirection.Down) })
            Button(onClick = { vm.submitPassword(playlist, password) }, enabled = !vm.loginBusy) {
                Text(if (vm.loginBusy) "Checking…" else "Save and open")
            }
            vm.loginError?.let { Text(it, color = Color(0xFFFF8A80)) }
        }
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    hidden: Boolean = false,
    onNext: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val accent = MaterialTheme.colorScheme.primary
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { androidx.compose.material3.Text(label) },
        singleLine = true,
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = accent,
            focusedLabelColor = accent,
            unfocusedBorderColor = Color.White.copy(alpha = 0.4f),
            unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
            cursorColor = accent,
        ),
        // Text boxes swallow the remote's Up/Down keys, so move focus by hand.
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionUp -> FocusDirection.Up
                else -> null
            }
            if (direction == null) false
            else {
                if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
                true
            }
        },
    )
}
