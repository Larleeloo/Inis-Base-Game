package com.larson.inis.core.session

import com.larson.inis.core.engine.Engine
import com.larson.inis.core.engine.IllegalActionException
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.online.AppsScriptClient
import com.larson.inis.core.online.NetResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A running game the UI observes. Hot-seat and online games share this interface; the
 * UI just renders [state] and calls [submit].
 */
abstract class GameSession {
    protected val stateFlow = MutableStateFlow<GameState?>(null)
    protected val errorFlow = MutableStateFlow<String?>(null)

    val state: StateFlow<GameState?> get() = stateFlow
    val error: StateFlow<String?> get() = errorFlow

    /** The seat this device controls, or null for hot-seat (all seats local). */
    abstract val mySeat: PlayerId?

    abstract suspend fun submit(actor: PlayerId, action: GameAction)

    fun clearError() {
        errorFlow.value = null
    }
}

/** Local pass-and-play: every seat is played from this device. */
class HotSeatSession(
    initial: GameState,
    private val onPersist: (GameState) -> Unit = {},
) : GameSession() {
    init {
        stateFlow.value = initial
    }

    override val mySeat: PlayerId? = null

    override suspend fun submit(actor: PlayerId, action: GameAction) {
        val current = stateFlow.value ?: return
        try {
            val next = Engine.apply(current, actor, action)
            if (next === current) return // no-op (e.g. a stale reaction-window timeout)
            stateFlow.value = next
            onPersist(next)
        } catch (e: IllegalActionException) {
            errorFlow.value = e.message
        }
    }
}

/**
 * Online game backed by the Apps Script + Drive store.
 *
 * The acting client applies the move locally through the engine and uploads the full
 * new state with optimistic concurrency; everyone else polls. On a conflict the
 * server's state wins and the submitted action is discarded with a visible error.
 */
class OnlineSession(
    private val client: AppsScriptClient,
    val code: String,
    private val deviceId: String,
    private val scope: CoroutineScope,
    initialVersion: Long,
    initialState: GameState,
    private val pollIntervalMs: Long = 4000,
    private val onPersist: (GameState) -> Unit = {},
) : GameSession() {

    private var version = initialVersion
    private var pollJob: Job? = null

    init {
        stateFlow.value = initialState
    }

    override val mySeat: PlayerId?
        get() = stateFlow.value?.players?.indexOfFirst { it.deviceId == deviceId }
            ?.takeIf { it >= 0 }

    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(pollIntervalMs)
                refresh()
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    suspend fun refresh() {
        val result = withContext(Dispatchers.IO) { client.get(code, version) }
        if (result is NetResult.Ok && result.value.state != null) {
            synchronized(this) {
                if (result.value.version > version) {
                    version = result.value.version
                    stateFlow.value = result.value.state
                    onPersist(result.value.state!!)
                }
            }
        }
    }

    override suspend fun submit(actor: PlayerId, action: GameAction) {
        val current = stateFlow.value ?: return
        val next = try {
            Engine.apply(current, actor, action)
        } catch (e: IllegalActionException) {
            errorFlow.value = e.message
            return
        }
        if (next === current) return // no-op (e.g. a stale reaction-window timeout)

        when (val result = withContext(Dispatchers.IO) { client.put(code, version, next) }) {
            is NetResult.Ok -> {
                synchronized(this) {
                    version = result.value
                    stateFlow.value = next
                }
                onPersist(next)
            }
            is NetResult.Conflict -> {
                synchronized(this) {
                    version = result.version
                    stateFlow.value = result.state
                }
                onPersist(result.state)
                errorFlow.value = "Someone moved first — the game was refreshed, please retry."
            }
            is NetResult.Error -> errorFlow.value = result.message
        }
    }
}
