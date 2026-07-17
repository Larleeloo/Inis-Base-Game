package com.larson.inis.core

import com.larson.inis.core.model.GameState
import kotlinx.serialization.json.Json

/** JSON codec shared by local saves and the Google Drive online protocol. */
object InisJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "kind"
    }

    fun encode(state: GameState): String = json.encodeToString(GameState.serializer(), state)

    fun decode(text: String): GameState = json.decodeFromString(GameState.serializer(), text)
}
