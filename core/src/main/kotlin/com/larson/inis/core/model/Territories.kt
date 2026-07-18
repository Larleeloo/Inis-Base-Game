package com.larson.inis.core.model

import kotlinx.serialization.Serializable

/**
 * The 16 territory tiles of the base game.
 *
 * [assetId] doubles as the expected asset file name (tiles/<assetId>.png) and the
 * suffix of the matching Advantage card id ("adv_<assetId>").
 *
 * Printed tile effects (texts confirmed by the game owner):
 *  - Gates of Tir Na Nog: "If the turn direction changes, each player present in this
 *    territory loses 1 of his clans from this territory and draws 1 Epic Tale Card."
 *  - Swamp: "Citadels cannot be placed in this territory."
 *  - Mountains: "When 1 or more clans are moved to this territory, their owner must
 *    discard 1 action card or lose 1 of his clans from this territory."
 */
@Serializable
enum class TileType(
    val assetId: String,
    val displayName: String,
    /** Placeholder tile color (ARGB) used when no tile image asset is present. */
    val colorArgb: Long,
    val effectText: String? = null,
) {
    COVE("cove", "Cove", 0xFF4FC3F7),
    FOREST("forest", "Forest", 0xFF2E7D32),
    GATES_OF_TIR_NA_NOG(
        "gates_of_tir_na_nog", "Gates of Tír Na Nóg", 0xFFBA68C8,
        "If the turn direction changes, each player present in this territory loses 1 of " +
            "his clans from this territory and draws 1 Epic Tale card.",
    ),
    HIGHLANDS("highlands", "Highlands", 0xFF00897B),
    HILLS("hills", "Hills", 0xFFA1887F),
    IRON_MINE("iron_mine", "Iron Mine", 0xFF78909C),
    LOST_VALE("lost_vale", "Lost Vale", 0xFFFFB74D),
    MEADOWS("meadows", "Meadows", 0xFF66BB6A),
    MISTY_LANDS("misty_lands", "Misty Lands", 0xFF90A4AE),
    MOOR("moor", "Moor", 0xFF9575CD),
    MOUNTAINS(
        "mountains", "Mountains", 0xFF616161,
        "When 1 or more clans are moved to this territory, their owner must discard 1 " +
            "Action card or lose 1 of his clans from this territory.",
    ),
    PLAINS("plains", "Plains", 0xFFCDDC39),
    SALT_MINE("salt_mine", "Salt Mine", 0xFFE0E0E0),
    STONE_CIRCLE("stone_circle", "Stone Circle", 0xFF757575),
    SWAMP(
        "swamp", "Swamp", 0xFF556B2F,
        "Citadels cannot be placed in this territory.",
    ),
    VALLEY("valley", "Valley", 0xFF8BC34A);

    val advantageCardId: CardId get() = "adv_$assetId"

    /** No Citadels (and therefore never the Capital) here. */
    val forbidsCitadels: Boolean get() = this == SWAMP

    /** Moving clans in costs the mover an Action card discard or one moved clan. */
    val hasMoveToll: Boolean get() = this == MOUNTAINS

    /** Reacts to the turn direction changing. */
    val hasTurnDirectionEffect: Boolean get() = this == GATES_OF_TIR_NA_NOG

    /** Enters play with 1 Sanctuary already built (house rule confirmed by the game owner). */
    val startsWithSanctuary: Boolean get() = this == GATES_OF_TIR_NA_NOG || this == STONE_CIRCLE
}
