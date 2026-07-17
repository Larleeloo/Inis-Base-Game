package com.larson.inis.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Any input a player can submit to the engine. All gameplay flows through [Answer]
 * (responding to the current [PendingDecision]); the rest are lobby management and the
 * special "at any time" Moor advantage.
 */
@Serializable
sealed class GameAction {

    // ------------------------------------------------------------------ Lobby

    @Serializable
    @SerialName("join")
    data class Join(val name: String, val deviceId: String) : GameAction()

    @Serializable
    @SerialName("leave")
    data class Leave(val player: PlayerId) : GameAction()

    @Serializable
    @SerialName("set_color")
    data class SetColor(val color: PlayerColor) : GameAction()

    /** Host starts the game once 2-4 players are seated. */
    @Serializable
    @SerialName("start")
    data object StartGame : GameAction()

    // --------------------------------------------------------------- Gameplay

    /** Answer the pending decision [decisionId] with a [Targets] bag. */
    @Serializable
    @SerialName("answer")
    data class Answer(val decisionId: Long, val targets: Targets) : GameAction()

    /**
     * Play the Moor Advantage card ("At any time: look at the Epic Tale cards in 1
     * opponent's hand"). Legal whenever the holder could conceivably act; reveals via log.
     */
    @Serializable
    @SerialName("play_moor")
    data class PlayMoor(val opponent: PlayerId) : GameAction()
}
