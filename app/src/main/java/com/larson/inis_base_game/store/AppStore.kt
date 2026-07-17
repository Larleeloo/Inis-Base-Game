package com.larson.inis_base_game.store

import android.content.Context
import android.content.SharedPreferences
import com.larson.inis.core.InisJson
import com.larson.inis.core.model.GameState
import java.io.File
import java.util.UUID

/** A saved game reference shown on the home screen. */
data class SaveInfo(
    val id: String,
    val online: Boolean,
    val title: String,
    val subtitle: String,
    val updatedAt: Long,
)

/**
 * Device-local persistence: settings (SharedPreferences) and saved games
 * (JSON files in the app's private files directory).
 */
class AppStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("inis_settings", Context.MODE_PRIVATE)
    private val dir: File = File(context.filesDir, "games").apply { mkdirs() }

    // ------------------------------------------------------------------ Settings

    var serverUrl: String
        get() = prefs.getString("server_url", "") ?: ""
        set(value) = prefs.edit().putString("server_url", value.trim()).apply()

    var playerName: String
        get() = prefs.getString("player_name", "") ?: ""
        set(value) = prefs.edit().putString("player_name", value.trim()).apply()

    /** Stable random id identifying this device's seat in online games. */
    val deviceId: String
        get() {
            prefs.getString("device_id", null)?.let { return it }
            val id = UUID.randomUUID().toString()
            prefs.edit().putString("device_id", id).apply()
            return id
        }

    // -------------------------------------------------------------------- Saves

    private fun fileFor(id: String, online: Boolean): File =
        File(dir, if (online) "online_$id.json" else "local_$id.json")

    fun saveLocal(id: String, state: GameState) {
        fileFor(id, online = false).writeText(InisJson.encode(state))
    }

    fun cacheOnline(code: String, state: GameState) {
        fileFor(code, online = true).writeText(InisJson.encode(state))
    }

    fun load(info: SaveInfo): GameState? = runCatching {
        InisJson.decode(fileFor(info.id, info.online).readText())
    }.getOrNull()

    fun delete(info: SaveInfo) {
        fileFor(info.id, info.online).delete()
    }

    fun newLocalId(): String = System.currentTimeMillis().toString()

    fun listSaves(): List<SaveInfo> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") }
            .mapNotNull { f ->
                val online = f.name.startsWith("online_")
                val id = f.name.removePrefix("online_").removePrefix("local_")
                    .removeSuffix(".json")
                val state = runCatching { InisJson.decode(f.readText()) }.getOrNull()
                    ?: return@mapNotNull null
                val names = state.players.joinToString(", ") { it.name }
                SaveInfo(
                    id = id,
                    online = online,
                    title = if (online) "Online $id" else "Hot-seat",
                    subtitle = when {
                        state.players.isEmpty() -> "Empty lobby"
                        state.winner != null ->
                            "Finished — ${state.players[state.winner!!].name} won ($names)"
                        state.round == 0 -> "Lobby: $names"
                        else -> "Round ${state.round}: $names"
                    },
                    updatedAt = f.lastModified(),
                )
            }
            .sortedByDescending { it.updatedAt }
}
