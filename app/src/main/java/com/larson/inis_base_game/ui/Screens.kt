package com.larson.inis_base_game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PlayerColor
import com.larson.inis_base_game.store.AppStore
import com.larson.inis_base_game.store.SaveInfo
import com.larson.inis_base_game.ui.game.playerColor
import com.larson.inis_base_game.ui.game.playerTextColor

@Composable
fun HomeScreen(
    store: AppStore,
    onNewLocal: () -> Unit,
    onOnline: () -> Unit,
    onSettings: () -> Unit,
    onResume: (SaveInfo) -> Unit,
    onDelete: (SaveInfo) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    val saves = remember(refresh) { store.listSaves() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
    ) {
        Text("INIS", fontSize = 42.sp, fontWeight = FontWeight.Black)
        Text(
            "Chieftains, claim your island",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))

        Button(onClick = onNewLocal, modifier = Modifier.fillMaxWidth()) {
            Text("New pass-and-play game")
        }
        Button(onClick = onOnline, modifier = Modifier.fillMaxWidth()) {
            Text("Play online (Google Drive)")
        }
        OutlinedButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
            Text("Settings")
        }

        Spacer(Modifier.height(16.dp))
        if (saves.isNotEmpty()) {
            Text("Saved games", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            LazyColumn {
                items(saves) { save ->
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onResume(save) },
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(save.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    save.subtitle,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { onDelete(save); refresh++ }) { Text("✕") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(store: AppStore, onBack: () -> Unit) {
    var url by remember { mutableStateOf(store.serverUrl) }
    var name by remember { mutableStateOf(store.playerName) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Your name") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Server URL (Google Apps Script /exec)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Deploy google-apps-script/Code.gs from the project repository as a web app " +
                "and paste its URL here. See google-apps-script/README.md.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                store.serverUrl = url
                store.playerName = name
                onBack()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun NewLocalScreen(onStart: (List<String>) -> Unit, onBack: () -> Unit) {
    var count by remember { mutableIntStateOf(2) }
    val names = remember { mutableStateOf(listOf("Player 1", "Player 2", "Player 3", "Player 4")) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Pass-and-play", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in 2..4) {
                val selected = count == n
                Button(
                    onClick = { count = n },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ),
                ) { Text("$n players") }
            }
        }
        for (i in 0 until count) {
            OutlinedTextField(
                value = names.value[i],
                onValueChange = { new ->
                    names.value = names.value.toMutableList().also { it[i] = new }
                },
                label = { Text("Player ${i + 1}") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = { onStart(names.value.take(count)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Start game") }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun OnlineScreen(
    store: AppStore,
    busy: Boolean,
    error: String?,
    onCreate: () -> Unit,
    onJoin: (String) -> Unit,
    onBack: () -> Unit,
) {
    var code by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Online game", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (store.serverUrl.isBlank() || store.playerName.isBlank()) {
            Text(
                "Set your name and the server URL in Settings first.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = onCreate,
            enabled = !busy && store.serverUrl.isNotBlank() && store.playerName.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Create a new game") }

        OutlinedTextField(
            value = code,
            onValueChange = { code = it.uppercase().take(5) },
            label = { Text("Game code") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { onJoin(code) },
            enabled = !busy && code.length == 5 && store.serverUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Join game") }

        if (busy) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun LobbyScreen(
    state: GameState,
    mySeat: Int?,
    code: String?,
    busy: Boolean,
    onSetColor: (PlayerColor) -> Unit,
    onStart: () -> Unit,
    onLeave: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Lobby", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        code?.let {
            Text("Game code:", fontSize = 14.sp)
            Text(
                it,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Share this code (and the server URL) with the other players.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        for ((i, p) in state.players.withIndex()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(playerColor(p.color)),
                )
                Spacer(Modifier.padding(4.dp))
                Text(
                    "${p.name}${if (i == mySeat) " (you)" else ""}${if (i == 0) " — host" else ""}",
                    fontSize = 16.sp,
                )
            }
        }

        if (mySeat != null) {
            Text("Your color:", fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (c in PlayerColor.entries) {
                    val taken = state.players.withIndex()
                        .any { (i, p) -> p.color == c && i != mySeat }
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (taken) playerColor(c).copy(alpha = 0.25f) else playerColor(c))
                            .clickable(enabled = !taken) { onSetColor(c) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.players.getOrNull(mySeat)?.color == c) {
                            Text("✓", color = playerTextColor(c), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (mySeat == 0) {
            Button(
                onClick = onStart,
                enabled = state.players.size in 2..4 && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start game (${state.players.size} players)") }
        } else {
            Text("Waiting for the host to start…", fontSize = 13.sp)
        }
        OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text("Leave") }
    }
}
