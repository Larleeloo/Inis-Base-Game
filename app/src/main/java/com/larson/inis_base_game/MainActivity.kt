package com.larson.inis_base_game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.larson.inis.core.engine.Engine
import com.larson.inis.core.engine.Setup
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.PlayerColor
import com.larson.inis.core.online.AppsScriptClient
import com.larson.inis.core.online.NetResult
import com.larson.inis.core.session.GameSession
import com.larson.inis.core.session.HotSeatSession
import com.larson.inis.core.session.OnlineSession
import com.larson.inis_base_game.store.AppStore
import com.larson.inis_base_game.store.SaveInfo
import com.larson.inis_base_game.ui.HomeScreen
import com.larson.inis_base_game.ui.LobbyScreen
import com.larson.inis_base_game.ui.NewLocalScreen
import com.larson.inis_base_game.ui.OnlineScreen
import com.larson.inis_base_game.ui.SettingsScreen
import com.larson.inis_base_game.ui.game.GameScreen
import com.larson.inis_base_game.ui.theme.InisBaseGameTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            InisBaseGameTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    InisApp(Modifier.padding(innerPadding))
                }
            }
        }
    }
}

private sealed interface Nav {
    data object Home : Nav
    data object Settings : Nav
    data object NewLocal : Nav
    data object Online : Nav
    data class Play(val session: GameSession, val code: String?) : Nav
}

@Composable
fun InisApp(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { AppStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var nav by remember { mutableStateOf<Nav>(Nav.Home) }
    var busy by remember { mutableStateOf(false) }
    var netError by remember { mutableStateOf<String?>(null) }

    fun openHotSeat(names: List<String>) {
        var st = Setup.newLobby()
        for (name in names) st = Engine.apply(st, -1, GameAction.Join(name, ""))
        st = Engine.apply(st, 0, GameAction.StartGame)
        val id = store.newLocalId()
        store.saveLocal(id, st)
        val session = HotSeatSession(st) { store.saveLocal(id, it) }
        nav = Nav.Play(session, null)
    }

    fun openOnline(code: String, join: Boolean) {
        val client = AppsScriptClient(store.serverUrl)
        busy = true
        netError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { client.get(code) }
            busy = false
            when (result) {
                is NetResult.Ok -> {
                    val remote = result.value
                    val session = OnlineSession(
                        client = client,
                        code = code,
                        deviceId = store.deviceId,
                        scope = scope,
                        initialVersion = remote.version,
                        initialState = remote.state!!,
                        onPersist = { store.cacheOnline(code, it) },
                    )
                    store.cacheOnline(code, remote.state!!)
                    session.startPolling()
                    nav = Nav.Play(session, code)
                    if (join && session.mySeat == null &&
                        remote.state!!.phase == Phase.LOBBY
                    ) {
                        session.submit(
                            -1,
                            GameAction.Join(store.playerName, store.deviceId),
                        )
                    }
                }
                is NetResult.Conflict -> netError = "Unexpected conflict"
                is NetResult.Error -> netError = result.message
            }
        }
    }

    fun createOnline() {
        val client = AppsScriptClient(store.serverUrl)
        busy = true
        netError = null
        scope.launch {
            var lobby = Setup.newLobby()
            lobby = Engine.apply(
                lobby, -1, GameAction.Join(store.playerName, store.deviceId),
            )
            val created = withContext(Dispatchers.IO) { client.create(lobby) }
            busy = false
            when (created) {
                is NetResult.Ok -> {
                    val session = OnlineSession(
                        client = client,
                        code = created.value.code,
                        deviceId = store.deviceId,
                        scope = scope,
                        initialVersion = created.value.version,
                        initialState = lobby,
                        onPersist = { store.cacheOnline(created.value.code, it) },
                    )
                    store.cacheOnline(created.value.code, lobby)
                    session.startPolling()
                    nav = Nav.Play(session, created.value.code)
                }
                is NetResult.Conflict -> netError = "Unexpected conflict"
                is NetResult.Error -> netError = created.message
            }
        }
    }

    fun resume(save: SaveInfo) {
        if (save.online) {
            openOnline(save.id, join = false)
        } else {
            val st = store.load(save) ?: return
            val session = HotSeatSession(st) { store.saveLocal(save.id, it) }
            nav = Nav.Play(session, null)
        }
    }

    // The modifier carries the Scaffold's system-bar insets: without it the UI draws
    // edge-to-edge and the in-game status bar ends up under Android's pull-down shade.
    Box(modifier) {
        when (val screen = nav) {
            Nav.Home -> HomeScreen(
                store = store,
                onNewLocal = { nav = Nav.NewLocal },
                onOnline = { nav = Nav.Online },
                onSettings = { nav = Nav.Settings },
                onResume = { resume(it) },
                onDelete = { store.delete(it) },
            )

            Nav.Settings -> SettingsScreen(store) { nav = Nav.Home }

            Nav.NewLocal -> NewLocalScreen(
                onStart = { names -> openHotSeat(names) },
                onBack = { nav = Nav.Home },
            )

            Nav.Online -> OnlineScreen(
                store = store,
                busy = busy,
                error = netError,
                onCreate = { createOnline() },
                onJoin = { code -> openOnline(code, join = true) },
                onBack = { nav = Nav.Home },
            )

            is Nav.Play -> {
                val session = screen.session
                DisposableEffect(session) {
                    onDispose { (session as? OnlineSession)?.stopPolling() }
                }
                val state by session.state.collectAsState()
                val st = state
                if (st != null && st.phase == Phase.LOBBY) {
                    LobbyScreen(
                        state = st,
                        mySeat = session.mySeat ?: 0,
                        code = screen.code,
                        busy = busy,
                        onSetColor = { color: PlayerColor ->
                            scope.launch {
                                session.submit(session.mySeat ?: 0, GameAction.SetColor(color))
                            }
                        },
                        onStart = {
                            scope.launch { session.submit(0, GameAction.StartGame) }
                        },
                        onLeave = {
                            (session as? OnlineSession)?.stopPolling()
                            nav = Nav.Home
                        },
                    )
                } else {
                    GameScreen(session) {
                        (session as? OnlineSession)?.stopPolling()
                        nav = Nav.Home
                    }
                }
            }
        }
    }
}
