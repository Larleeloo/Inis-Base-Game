package com.larson.inis.core.data

import com.larson.inis.core.model.CardDef
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.CardType.ACTION
import com.larson.inis.core.model.CardType.ADVANTAGE
import com.larson.inis.core.model.CardType.EPIC
import com.larson.inis.core.model.TileType
import com.larson.inis.core.model.Timing.BOTH
import com.larson.inis.core.model.Timing.SEASON
import com.larson.inis.core.model.Timing.TRISKEL

/**
 * The complete card database of the Inis base game:
 * 17 Action cards, 16 Advantage cards (one per territory), 30 Epic Tale cards.
 *
 * Effect texts follow the designer-approved clarification sheets provided with the
 * project (which supersede the printed card texts where they differ, e.g. Tale of
 * Cuchulain "up to 2").
 */
object CardDefs {

    // ---------------------------------------------------------------- Action cards

    val ACTION_CARDS: List<CardDef> = listOf(
        CardDef(
            id = "bard", name = "Bard", type = ACTION, timing = BOTH,
            seasonText = "Draw 1 Epic Tale card.",
            triskelTrigger = "After 1 of your maneuvers removes 1 or more opposing clans",
            triskelText = "Gain 1 Deed.",
        ),
        CardDef(
            id = "citadel", name = "Citadel", type = ACTION, timing = SEASON,
            seasonText = "Place 1 Citadel in a territory where you are present. If that " +
                "territory's Advantage card has not been played this round, add it to your " +
                "hand (from the table or from an opponent's hand).",
        ),
        CardDef(
            id = "conquest", name = "Conquest", type = ACTION, timing = SEASON, mayClash = true,
            seasonText = "Choose 1 territory. You may move any number of your clans from " +
                "territories adjacent to the chosen territory into it.",
        ),
        CardDef(
            id = "craftsmen_peasants", name = "Craftsmen & Peasants", type = ACTION, timing = SEASON,
            seasonText = "In each territory where you are present, you may place 1 clan for " +
                "each Citadel in that territory.",
        ),
        CardDef(
            id = "druid", name = "Druid", type = ACTION, timing = SEASON,
            seasonText = "If the Druid is the last Action card in your hand, you cannot play " +
                "it. Look at the discarded Action cards and add 1 to your hand.",
        ),
        CardDef(
            id = "emissaries", name = "Emissaries", type = ACTION, timing = SEASON,
            fourPlayerOnly = true,
            seasonText = "Move 1 of your clans to any adjacent territory. This does not " +
                "initiate a clash.",
        ),
        CardDef(
            id = "exploration", name = "Exploration", type = ACTION, timing = SEASON,
            seasonText = "The Brenn chooses an empty location adjacent to 2 territories. " +
                "Draw 1 new territory and place it there. Then place 1 clan in this new " +
                "territory.",
        ),
        CardDef(
            id = "festival", name = "Festival", type = ACTION, timing = SEASON,
            seasonText = "In a territory both where you are present and that has 1 or more " +
                "Sanctuaries, place 1 of your clans and the Festival marker there. A player " +
                "who initiates a clash in that territory removes 1 of their clans from " +
                "there (if possible). At the end of the Season, remove the Festival marker.",
        ),
        CardDef(
            id = "geis", name = "Geis", type = ACTION, timing = TRISKEL,
            triskelTrigger = "When an opponent plays an Action card",
            triskelText = "Ignore the effect of the Action card just played and discard it. " +
                "(May be played only after decisions have been stated, but not after the " +
                "game state has changed.)",
        ),
        CardDef(
            id = "master_craftsman", name = "Master Craftsman", type = ACTION, timing = BOTH,
            fourPlayerOnly = true,
            seasonText = "Discard 1 card from your hand if able. Then draw 1 Epic Tale card.",
            triskelTrigger = "After you play an Epic Tale card",
            triskelText = "Instead of discarding it, give it to any other player and gain " +
                "1 Deed.",
        ),
        CardDef(
            id = "migration", name = "Migration", type = ACTION, timing = SEASON, mayClash = true,
            seasonText = "Choose 1 territory. Move 1 or more of your clans from the chosen " +
                "territory to 1 or more adjacent territories.",
        ),
        CardDef(
            id = "new_alliance", name = "New Alliance", type = ACTION, timing = SEASON,
            seasonText = "In a territory where you are present: place 1 clan, OR choose an " +
                "opponent with 2 or more clans in this territory and replace 1 of their " +
                "clans with 1 of yours.",
        ),
        CardDef(
            id = "new_clans", name = "New Clans", type = ACTION, timing = SEASON,
            seasonText = "Place 2 clans in any territories where you are present. Both clans " +
                "can be placed either in the same territory or in different territories.",
        ),
        CardDef(
            id = "raid", name = "Raid", type = ACTION, timing = TRISKEL, fourPlayerOnly = true,
            triskelTrigger = "During a clash, after you have performed an Attack maneuver",
            triskelText = "Take 1 random Action card from the attacked player's hand. If the " +
                "attacked player has 0 Action cards, remove 1 of their exposed clans instead.",
        ),
        CardDef(
            id = "sanctuary", name = "Sanctuary", type = ACTION, timing = SEASON,
            seasonText = "Place 1 Sanctuary in a territory where you are present. Draw 1 " +
                "Epic Tale card.",
        ),
        CardDef(
            id = "scouts_spies", name = "Scouts & Spies", type = ACTION, timing = SEASON,
            fourPlayerOnly = true, mayClash = true,
            seasonText = "Look at the Action cards in 1 opponent's hand. Then you may move " +
                "1 or more of your clans from 1 territory to 1 adjacent territory.",
        ),
        CardDef(
            id = "warlord", name = "Warlord", type = ACTION, timing = BOTH, mayClash = true,
            seasonText = "Initiate a clash in a territory where you are present, with you " +
                "as the Instigator.",
            triskelTrigger = "During a clash with you involved, after a maneuver is performed",
            triskelText = "Place 1 exposed clan in this territory and choose who performs " +
                "the next maneuver.",
        ),
    )

    // ------------------------------------------------------------- Advantage cards

    val ADVANTAGE_CARDS: List<CardDef> = listOf(
        CardDef(
            id = "adv_cove", name = "Cove", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.COVE,
            triskelTrigger = "After you play a Season card",
            triskelText = "Take the Action card that was set aside during the Assembly " +
                "phase and add it to your hand. Then set aside 1 Action card from your " +
                "hand (it may be the same card).",
        ),
        CardDef(
            id = "adv_forest", name = "Forest", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.FOREST,
            triskelTrigger = "After you play an Epic Tale card",
            triskelText = "Draw 1 Epic Tale card.",
        ),
        CardDef(
            id = "adv_gates_of_tir_na_nog", name = "Gates of Tír Na Nóg", type = ADVANTAGE,
            timing = TRISKEL, tile = TileType.GATES_OF_TIR_NA_NOG,
            triskelTrigger = "When resolving the Gates of Tír Na Nóg's territory effect",
            triskelText = "Draw 1 more Epic Tale card, choose 1 to keep, and discard the rest.",
        ),
        CardDef(
            id = "adv_highlands", name = "Highlands", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.HIGHLANDS,
            triskelTrigger = "When starting the resolution of a clash in the Highlands",
            triskelText = "Choose 1 player with 1 or more exposed clans. Begin the " +
                "resolution step with this chosen player.",
        ),
        CardDef(
            id = "adv_hills", name = "Hills", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.HILLS,
            triskelTrigger = "When an Attack maneuver is performed against you in the Hills",
            triskelText = "Ignore the attack; you do not remove a clan or discard an Action " +
                "card. (May be played to counter the Iron Mine.)",
        ),
        CardDef(
            id = "adv_iron_mine", name = "Iron Mine", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.IRON_MINE,
            triskelTrigger = "When you perform an Attack maneuver",
            triskelText = "The attacked player must both remove 1 exposed clan and discard " +
                "1 Action card. (Without Action cards, the attacked player only removes 1 " +
                "clan as normal.)",
        ),
        CardDef(
            id = "adv_lost_vale", name = "Lost Vale", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.LOST_VALE,
            triskelTrigger = "After you play a Season card",
            triskelText = "Move any 1 clan from a territory adjacent to the Lost Vale into " +
                "it. This move does not initiate a clash.",
        ),
        CardDef(
            id = "adv_meadows", name = "Meadows", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.MEADOWS,
            triskelTrigger = "When you draw an Epic Tale card",
            triskelText = "Draw 1 more Epic Tale card, choose 1 to keep, and discard the rest.",
        ),
        CardDef(
            id = "adv_misty_lands", name = "Misty Lands", type = ADVANTAGE, timing = SEASON,
            tile = TileType.MISTY_LANDS,
            seasonText = "Discard 1 or more Action cards to draw that number of Epic Tale " +
                "cards. Choose 1 to keep and discard the rest.",
        ),
        CardDef(
            id = "adv_moor", name = "Moor", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.MOOR,
            triskelTrigger = "At any time",
            triskelText = "Look at the Epic Tale cards in 1 opponent's hand.",
        ),
        CardDef(
            id = "adv_mountains", name = "Mountains", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.MOUNTAINS,
            triskelTrigger = "When 1 or more of your clans move to the Mountains",
            triskelText = "Ignore the Mountains' territory effect.",
        ),
        CardDef(
            id = "adv_plains", name = "Plains", type = ADVANTAGE, timing = SEASON,
            tile = TileType.PLAINS, mayClash = true,
            seasonText = "Move 1 or more of your clans from the Plains to 1 or more " +
                "adjacent territories.",
        ),
        CardDef(
            id = "adv_salt_mine", name = "Salt Mine", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.SALT_MINE,
            triskelTrigger = "After you play a Season card",
            triskelText = "Randomly take 1 Action card from an opponent and add it to your " +
                "hand. Then give that player 1 of your Action cards (it may be the same " +
                "card).",
        ),
        CardDef(
            id = "adv_stone_circle", name = "Stone Circle", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.STONE_CIRCLE,
            triskelTrigger = "After you play an Epic Tale card",
            triskelText = "You may remove 1 of your clans from the Stone Circle to take " +
                "that Epic Tale card back into your hand instead of discarding it.",
        ),
        CardDef(
            id = "adv_swamp", name = "Swamp", type = ADVANTAGE, timing = SEASON,
            tile = TileType.SWAMP,
            seasonText = "This card has no effect, but you can play it instead of passing.",
        ),
        CardDef(
            id = "adv_valley", name = "Valley", type = ADVANTAGE, timing = TRISKEL,
            tile = TileType.VALLEY,
            triskelTrigger = "After you play a Season card",
            triskelText = "Place 1 clan in a territory where you are present.",
        ),
    )

    // ------------------------------------------------------------- Epic Tale cards

    val EPIC_CARDS: List<CardDef> = listOf(
        CardDef(
            id = "epic_balors_eye", name = "Balor's Eye", type = EPIC, timing = SEASON,
            seasonText = "Remove 1 clan from any territory.",
        ),
        CardDef(
            id = "epic_battle_frenzy", name = "Battle Frenzy", type = EPIC, timing = TRISKEL,
            triskelTrigger = "During a clash, at the end of the Citadels step",
            triskelText = "Take all clans out of their Citadels in this territory. These " +
                "are now exposed clans.",
        ),
        CardDef(
            id = "epic_battle_of_moytura", name = "The Battle of Moytura", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "During a clash, as a maneuver",
            triskelText = "Move 1 or more of your clans from 1 or more territories adjacent " +
                "to the clashing territory into it. Then place 1 exposed clan in this " +
                "territory.",
        ),
        CardDef(
            id = "epic_breas_tyranny", name = "Breas' Tyranny", type = EPIC, timing = SEASON,
            seasonText = "Move 1 opposing clan from 1 territory where you are present to an " +
                "adjacent territory. This does not initiate a clash.",
        ),
        CardDef(
            id = "epic_cathbads_word", name = "CathBad's Word", type = EPIC, timing = TRISKEL,
            triskelTrigger = "At the start of the Assembly phase",
            triskelText = "Choose the Action card to be set aside for the Assembly phase. " +
                "At the end of the Assembly phase, add that Action card to your hand, and " +
                "then set aside 1 Action card from your hand.",
        ),
        CardDef(
            id = "epic_champions_share", name = "The Champion's Share", type = EPIC,
            timing = SEASON,
            seasonText = "Add the Action card that was set aside during the Assembly phase " +
                "to your hand.",
        ),
        CardDef(
            id = "epic_children_of_dana", name = "Children of Dana", type = EPIC,
            timing = SEASON,
            seasonText = "Place 1 clan in any territory.",
        ),
        CardDef(
            id = "epic_the_dagda", name = "The Dagda", type = EPIC, timing = TRISKEL,
            triskelTrigger = "When an Epic Tale card or an Advantage card is played",
            triskelText = "Ignore the effect on the card just played and discard it. When " +
                "The Dagda is discarded, shuffle the Epic Tale deck and its discard pile " +
                "together to create a new deck.",
        ),
        CardDef(
            id = "epic_dagdas_cauldron", name = "Dagda's Cauldron", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "During a clash, when 1 of your clans is removed",
            triskelText = "Place this card faceup in front of you. Place the clan that was " +
                "just removed and any of your future removed clans on this card. At the " +
                "end of the clash, return up to 3 of these clans back to the clashing " +
                "territory and discard this card.",
        ),
        CardDef(
            id = "epic_dagdas_club", name = "The Dagda's Club", type = EPIC, timing = TRISKEL,
            triskelTrigger = "When 1 of your clans would be removed / when you perform an " +
                "Attack maneuver",
            triskelText = "The clan is not removed. OR: You choose whether the attacked " +
                "player removes 1 clan or discards 1 Action card.",
        ),
        CardDef(
            id = "epic_dagdas_harp", name = "Dagda's Harp", type = EPIC, timing = SEASON,
            seasonText = "For each other Epic Tale card in your hand, place 1 clan in a " +
                "territory where you are present. You can place at most 3 clans in this way.",
        ),
        CardDef(
            id = "epic_deirdres_beauty", name = "Deirdre's Beauty", type = EPIC,
            timing = SEASON,
            seasonText = "Each of your opponents must reveal 1 random Epic Tale card. Add 1 " +
                "of these Epic Tale cards to your hand and discard the others. Then remove " +
                "1 of your clans from any territory.",
        ),
        CardDef(
            id = "epic_diarmuid_and_grainne", name = "Diarmuid and Grainne", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "When 1 of your clans is removed",
            triskelText = "Place the removed clan in a different territory where you are " +
                "present. This does not initiate a clash.",
        ),
        CardDef(
            id = "epic_eriu", name = "Eriu", type = EPIC, timing = SEASON,
            seasonText = "In each territory both where you are present and that has 1 or " +
                "more Sanctuaries, you may place 1 of your clans there. You can place at " +
                "most 3 clans in this way.",
        ),
        CardDef(
            id = "epic_fianna", name = "The Fianna", type = EPIC, timing = TRISKEL,
            triskelTrigger = "During a clash, as a maneuver",
            triskelText = "Move 1 or more of your clans (either exposed or protected) from " +
                "the clashing territory to 1 adjacent territory. This does not initiate a " +
                "clash.",
        ),
        CardDef(
            id = "epic_kernunos_sanctuary", name = "Kernunos' Sanctuary", type = EPIC,
            timing = SEASON,
            seasonText = "In a territory both where you are present and that has no " +
                "Sanctuaries, place 1 clan and 1 Sanctuary there.",
        ),
        CardDef(
            id = "epic_lug_samildanach", name = "Lug Samildanach", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "After an Action card has been resolved",
            triskelText = "Add that Action card to your hand.",
        ),
        CardDef(
            id = "epic_lugs_spear", name = "Lug's Spear", type = EPIC, timing = TRISKEL,
            triskelTrigger = "At the start of a clash (before the Citadels step)",
            triskelText = "Triskel cards cannot be played by anyone during this clash.",
        ),
        CardDef(
            id = "epic_maeves_wealth", name = "Maeve's Wealth", type = EPIC, timing = SEASON,
            seasonText = "Each player who can, must give you 1 Action card, which you add " +
                "to your hand. Then you must give 1 Action card to each player who gave " +
                "you a card.",
        ),
        CardDef(
            id = "epic_manannans_horses", name = "Manannan's Horses", type = EPIC,
            timing = SEASON, mayClash = true,
            seasonText = "Move up to 3 of your clans from 1 territory to 1 other territory " +
                "anywhere in play.",
        ),
        CardDef(
            id = "epic_morrigan", name = "The Morrigan", type = EPIC, timing = SEASON,
            mayClash = true,
            seasonText = "You may flip over the Flock of Crows token. You may initiate a " +
                "clash in any territory, and you choose 1 player who is present to be the " +
                "Instigator.",
        ),
        CardDef(
            id = "epic_nuada_silverhand", name = "Nuada Silverhand", type = EPIC,
            timing = SEASON,
            seasonText = "In each territory where you are chieftain, you may place 1 clan " +
                "for each opponent who is present in that territory.",
        ),
        CardDef(
            id = "epic_oengus_ploy", name = "Oengus's Ploy", type = EPIC, timing = TRISKEL,
            triskelTrigger = "At the end of any player's turn",
            triskelText = "You take the next turn. If the Season phase would have ended, " +
                "it continues instead.",
        ),
        CardDef(
            id = "epic_ogmas_eloquence", name = "Ogma's Eloquence", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "During a clash, as a maneuver",
            triskelText = "The clash ends immediately.",
        ),
        CardDef(
            id = "epic_other_world", name = "The Otherworld", type = EPIC, timing = SEASON,
            seasonText = "In a territory where you are present, for each Sanctuary in this " +
                "territory, you may either place 1 clan there or remove 1 opposing clan. " +
                "You can place and/or remove at most a total of 3 clans in this way.",
        ),
        CardDef(
            id = "epic_stone_of_fal", name = "The Stone of Fal", type = EPIC, timing = SEASON,
            seasonText = "Place up to 2 clans in the Capital's territory.",
        ),
        CardDef(
            id = "epic_strengs_resolve", name = "Streng's Resolve", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "After performing an Attack maneuver",
            triskelText = "Gain 1 Deed.",
        ),
        CardDef(
            id = "epic_tailtus_land", name = "Tailtu's Land", type = EPIC, timing = SEASON,
            seasonText = "Draw 3 territories from the pile and place 1 of them in an empty " +
                "location adjacent to 2 territories. Place the others facedown at the " +
                "bottom of the pile. Then you may move 1 of your clans from an adjacent " +
                "territory to this new territory.",
        ),
        CardDef(
            id = "epic_tale_of_cuchulain", name = "Tale of Cuchulain", type = EPIC,
            timing = TRISKEL,
            triskelTrigger = "During a clash, as a maneuver, if you have only 1 exposed clan",
            triskelText = "Remove up to 2 exposed clans from the territory.",
        ),
        CardDef(
            id = "epic_tuans_memory", name = "Tuan's Memory", type = EPIC, timing = SEASON,
            seasonText = "Draw 3 Epic Tale cards, add 1 to your hand, and discard the others.",
        ),
    )

    // ------------------------------------------------------------------- Lookups

    val ALL: List<CardDef> = ACTION_CARDS + ADVANTAGE_CARDS + EPIC_CARDS

    private val byId: Map<CardId, CardDef> = ALL.associateBy { it.id }

    operator fun get(id: CardId): CardDef =
        byId[id] ?: error("Unknown card id: $id")

    fun advantageFor(tile: TileType): CardDef = get(tile.advantageCardId)

    /** Action cards used for the given player count (4p-only cards removed below 4). */
    fun actionDeck(playerCount: Int): List<CardId> =
        ACTION_CARDS.filter { playerCount >= 4 || !it.fourPlayerOnly }.map { it.id }
}
