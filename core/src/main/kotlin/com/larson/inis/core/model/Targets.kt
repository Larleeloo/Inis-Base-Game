package com.larson.inis.core.model

import kotlinx.serialization.Serializable

/** A movement of [count] clans belonging to [owner] (defaults to the acting player). */
@Serializable
data class ClanMove(
    val from: TerritoryId,
    val to: TerritoryId,
    val count: Int = 1,
    /** Owner of the moved clans; null = the acting player. (Breas' Tyranny moves opponents.) */
    val owner: PlayerId? = null,
)

/** Placement of [count] clans from the acting player's reserve into [territory]. */
@Serializable
data class Placement(val territory: TerritoryId, val count: Int = 1)

/** Removal of [count] clans belonging to [player] (territory comes from context). */
@Serializable
data class Removal(val player: PlayerId, val count: Int = 1)

/**
 * Flexible, serializable bag of targets accompanying a player input. Which fields are
 * required/allowed is validated by the engine per decision/card. Unused fields stay null.
 */
@Serializable
data class Targets(
    /** Named choice between decision options ("play", "pass", "attack", "discard", …). */
    val option: String? = null,
    /** Card-effect mode where a card has several ("place"/"replace", "flip", …). */
    val mode: String? = null,
    val territory: TerritoryId? = null,
    val territories: List<TerritoryId>? = null,
    val player: PlayerId? = null,
    val card: CardId? = null,
    val cards: List<CardId>? = null,
    val moves: List<ClanMove>? = null,
    val placements: List<Placement>? = null,
    /** For new-territory placement: the chosen set of adjacent territories (2..6). */
    val adjacency: List<TerritoryId>? = null,
    val count: Int? = null,
    val removals: List<Removal>? = null,
) {
    companion object {
        val NONE = Targets()
        fun option(id: String) = Targets(option = id)
        fun territory(t: TerritoryId) = Targets(territory = t)
        fun card(c: CardId) = Targets(card = c)
        fun player(p: PlayerId) = Targets(player = p)
    }
}
