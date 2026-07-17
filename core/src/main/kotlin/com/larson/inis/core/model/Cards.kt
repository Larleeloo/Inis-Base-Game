package com.larson.inis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CardType { ACTION, ADVANTAGE, EPIC }

/** When a card may be played. BOTH = card has a Season effect and a Triskel effect. */
@Serializable
enum class Timing { SEASON, TRISKEL, BOTH }

/**
 * Static definition of a card. Instances on the table/hands are referenced by [id];
 * there is exactly one copy of every card in Inis.
 */
data class CardDef(
    val id: CardId,
    val name: String,
    val type: CardType,
    val timing: Timing,
    /** Only shuffled in for 4-player games (marked with a "4" on the card). */
    val fourPlayerOnly: Boolean = false,
    /** Shows the clash icon: playing it may initiate a clash. */
    val mayClash: Boolean = false,
    /** Effect text of the Season use (null if Triskel-only). */
    val seasonText: String? = null,
    /** Trigger condition of the Triskel use (null if Season-only). */
    val triskelTrigger: String? = null,
    /** Effect text of the Triskel use (null if Season-only). */
    val triskelText: String? = null,
    /** For Advantage cards: the tile this card belongs to. */
    val tile: TileType? = null,
) {
    val hasSeason: Boolean get() = timing != Timing.TRISKEL
    val hasTriskel: Boolean get() = timing != Timing.SEASON
}
