package com.larson.inis.core.model

import kotlinx.serialization.Serializable

/** Stable string id of a card definition (e.g. "bard", "epic_balors_eye", "adv_valley"). */
typealias CardId = String

/** Index of a player in the game's player list (0..3). */
typealias PlayerId = Int

/** Stable id of a territory instance on the board. */
typealias TerritoryId = Int

@Serializable
enum class PlayerColor { GREEN, BLUE, ORANGE, WHITE }
