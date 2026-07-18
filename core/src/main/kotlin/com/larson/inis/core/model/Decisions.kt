package com.larson.inis.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Triskel reaction triggers. After a qualifying event the engine opens a [PendingDecision.TriskelWindow]
 * for each player (in turn order) who actually holds a matching, currently legal Triskel card.
 */
@Serializable
enum class TriskelTrigger {
    /** An opponent fully declared an Action card (Geis). */
    ACTION_DECLARED,

    /** An Action card finished resolving (Lug Samildanach). */
    ACTION_RESOLVED,

    /** You finished resolving a Season card (Valley, Salt Mine, Cove, Lost Vale). */
    AFTER_YOUR_SEASON_CARD,

    /** You played an Epic Tale card (Forest, Stone Circle, Master Craftsman). */
    AFTER_YOUR_EPIC_CARD,

    /** Any player played an Epic Tale or Advantage card — window to cancel it (The Dagda). */
    EPIC_OR_ADVANTAGE_DECLARED,

    /** Start of the Assembly phase (CathBad's Word). */
    ASSEMBLY_START,

    /** You drew an Epic Tale card (Meadows). */
    EPIC_DRAWN,

    /** The Gates of Tir Na Nog territory effect is resolving for you (Gates Advantage). */
    GATES_EFFECT,

    /** A clash just started, before the Citadels step (Lug's Spear). */
    CLASH_START,

    /** End of the Citadels step (Battle Frenzy). */
    CITADELS_END,

    /** The resolution step of a clash in the Highlands is starting (Highlands Advantage). */
    CLASH_RESOLUTION_START_HIGHLANDS,

    /** A maneuver was performed in a clash you are involved in (Warlord b). */
    MANEUVER_PERFORMED,

    /** You declared an Attack maneuver (Iron Mine, The Dagda's Club b). */
    YOU_DECLARED_ATTACK,

    /** An Attack maneuver targets you in the Hills (Hills Advantage). */
    ATTACKED_IN_HILLS,

    /** Your Attack maneuver fully resolved (Raid, Streng's Resolve, Bard b if it removed clans). */
    AFTER_YOUR_ATTACK,

    /** One of your clans is being removed (Dagda's Club a, Diarmuid and Grainne, Dagda's Cauldron). */
    YOUR_CLAN_REMOVED,

    /** A player's Season-phase turn just ended (Oengus's Ploy). */
    TURN_END,

    /** One or more of your clans just moved into the Mountains (Mountains Advantage). */
    MOVED_TO_MOUNTAINS,

    /** Your maneuver removed one or more opposing clans (Bard's Triskel side). */
    MANEUVER_REMOVED_CLANS,
}

/**
 * A pending input the game is waiting on. The engine always exposes at least one pending
 * decision while a game is running (drafts expose one per player simultaneously).
 *
 * Players respond with [GameAction.Answer] carrying the decision [id] and a [Targets] bag.
 */
@Serializable
sealed class PendingDecision {
    /** Unique, monotonically increasing id — protects against answering a stale decision. */
    abstract val id: Long

    /** Seat that must answer. */
    abstract val player: PlayerId

    /** Human-readable prompt for the UI. */
    abstract val prompt: String

    // ------------------------------------------------------------------ Setup

    /** Brenn chooses the Capital territory (never the Swamp). */
    @Serializable
    @SerialName("choose_capital")
    data class ChooseCapital(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val choices: List<TerritoryId>,
    ) : PendingDecision()

    /** Place one starting clan in any territory (setup goes around twice). */
    @Serializable
    @SerialName("initial_clan")
    data class PlaceInitialClan(
        override val id: Long, override val player: PlayerId, override val prompt: String,
    ) : PendingDecision()

    // --------------------------------------------------------------- Assembly

    /** Pick [picks] card(s) to keep from [pack]; the rest is passed on. Simultaneous. */
    @Serializable
    @SerialName("draft_pick")
    data class DraftPick(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val pack: List<CardId>,
        val picks: Int,
    ) : PendingDecision()

    // ----------------------------------------------------------------- Season

    /**
     * The player's Season-phase turn: play a Season card (fully declared), pass, or take a
     * Pretender token.
     */
    @Serializable
    @SerialName("season_turn")
    data class SeasonTurn(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val canTakePretender: Boolean,
        /** True when this is the Brenn's forced first card of the Season. */
        val mustPlaySeasonCard: Boolean,
    ) : PendingDecision()

    /** "No clans anywhere" rule: place two clans (deed was already discarded if held). */
    @Serializable
    @SerialName("place_two_clans")
    data class PlaceTwoClans(
        override val id: Long, override val player: PlayerId, override val prompt: String,
    ) : PendingDecision()

    // ---------------------------------------------------------------- Generic

    /**
     * Option to play one of [cards] in reaction to [trigger] (answer option "play" with the
     * card, or "decline").
     */
    @Serializable
    @SerialName("triskel_window")
    data class TriskelWindow(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val trigger: TriskelTrigger,
        val cards: List<CardId>,
    ) : PendingDecision()

    /**
     * Choose one card from [cards]. [purpose] tells the engine what the choice feeds
     * (see [Purpose] constants). If [optional], option "decline" is accepted.
     */
    @Serializable
    @SerialName("choose_card")
    data class ChooseCard(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        val cards: List<CardId>,
        val optional: Boolean = false,
        /** Extra context, e.g. the player a chosen card is given to. */
        val aboutPlayer: PlayerId? = null,
    ) : PendingDecision()

    /** Choose one territory from [choices] (optionally declinable). */
    @Serializable
    @SerialName("choose_territory")
    data class ChooseTerritory(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        val choices: List<TerritoryId>,
        val optional: Boolean = false,
        /** Context territory (e.g. where Diarmuid's rescued clan comes from). */
        val about: TerritoryId? = null,
    ) : PendingDecision()

    /** Choose one player from [choices]. */
    @Serializable
    @SerialName("choose_player")
    data class ChoosePlayer(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        val choices: List<PlayerId>,
        /** Extra context, e.g. the Epic Tale card being given away. */
        val aboutCard: CardId? = null,
    ) : PendingDecision()

    /** Choose between named [options] (e.g. Mountains toll: discard vs lose a clan). */
    @Serializable
    @SerialName("choose_option")
    data class ChooseOption(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        val options: List<String>,
    ) : PendingDecision()

    /**
     * Choose where a new territory tile goes: answer with `targets.adjacency` = the set of
     * existing territories (2..6) the new tile touches. The tile slots into the free hex
     * cell whose neighbors are exactly that set, so the set must match one.
     */
    @Serializable
    @SerialName("place_territory")
    data class PlaceNewTerritory(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        val tile: TileType,
    ) : PendingDecision()

    /**
     * Distribute clan moves/placements; the acceptable shape is validated per [purpose]
     * (withdraw split, Migration, Conquest, New Clans, Eriu, The Otherworld, …).
     */
    @Serializable
    @SerialName("distribute")
    data class Distribute(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val purpose: String,
        /** Focal territory if the effect has one (e.g. clashing territory, Conquest target). */
        val territory: TerritoryId? = null,
        val optional: Boolean = false,
    ) : PendingDecision()

    // ------------------------------------------------------------------ Clash

    /** Citadels step: shelter one clan in a free Citadel ("shelter") or "decline". */
    @Serializable
    @SerialName("citadel_option")
    data class CitadelOption(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val territory: TerritoryId,
        val freeCitadels: Int,
    ) : PendingDecision()

    /**
     * Perform a clash maneuver. Options: "attack" (+player), "withdraw" (+moves),
     * "epic" (+card, then possibly more decisions), "propose_end".
     */
    @Serializable
    @SerialName("maneuver")
    data class Maneuver(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val territory: TerritoryId,
        val attackTargets: List<PlayerId>,
        val canWithdraw: Boolean,
        val epicManeuvers: List<CardId>,
        val canProposeEnd: Boolean,
    ) : PendingDecision()

    /** Attacked player's choice: "discard" (+card) or "remove" a clan. */
    @Serializable
    @SerialName("attack_response")
    data class AttackResponse(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val attacker: PlayerId,
        val canDiscard: Boolean,
        val canRemove: Boolean,
    ) : PendingDecision()

    /** Vote on a proposal to end the clash: option "agree" or "refuse". */
    @Serializable
    @SerialName("end_clash_vote")
    data class EndClashVote(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val proposer: PlayerId,
    ) : PendingDecision()

    /** Multiple clashes are queued: instigator picks which territory clashes next. */
    @Serializable
    @SerialName("choose_next_clash")
    data class ChooseNextClash(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val choices: List<TerritoryId>,
    ) : PendingDecision()

    /** Dagda's Cauldron at clash end: return 0..[max] saved clans to the territory. */
    @Serializable
    @SerialName("cauldron_return")
    data class CauldronReturn(
        override val id: Long, override val player: PlayerId, override val prompt: String,
        val territory: TerritoryId,
        val max: Int,
    ) : PendingDecision()

    /** Engine-internal purposes for the generic decision kinds. */
    object Purpose {
        // choose_card
        const val DRUID_TAKE = "druid_take"
        const val TUAN_KEEP = "tuan_keep"
        const val DEIRDRE_PICK = "deirdre_pick"
        const val KEEP_ONE_DRAWN = "keep_one_drawn" // Meadows / Gates advantage / Misty Lands
        const val SALT_MINE_GIVE = "salt_mine_give"
        const val MAEVE_GIVE = "maeve_give"
        const val MAEVE_GIVE_BACK = "maeve_give_back"
        const val COVE_SET_ASIDE = "cove_set_aside"
        const val CATHBAD_SET_ASIDE = "cathbad_set_aside"
        const val CATHBAD_SWAP = "cathbad_swap"
        const val MASTER_CRAFTSMAN_DISCARD = "master_craftsman_discard"
        const val MISTY_LANDS_DISCARD = "misty_lands_discard"
        const val MOUNTAINS_TOLL_DISCARD = "mountains_toll_discard"
        const val FESTIVAL_TOLL_DISCARD = "festival_toll_discard" // unused; festival removes clan only

        // choose_territory
        const val EXPLORATION_CLAN = "exploration_clan" // unused; clan placement automatic
        const val BREAS_MOVE_TO = "breas_move_to"
        const val DIARMUID_PLACE = "diarmuid_place"
        const val NEW_ALLIANCE_TERRITORY = "new_alliance_territory"
        const val KERNUNOS_TERRITORY = "kernunos_territory"
        const val FESTIVAL_TERRITORY = "festival_territory"
        const val CITADEL_TERRITORY = "citadel_territory"
        const val SANCTUARY_TERRITORY = "sanctuary_territory"
        const val TAILTU_MOVE_FROM = "tailtu_move_from"
        const val LOST_VALE_MOVE = "lost_vale_move"
        const val VALLEY_PLACE = "valley_place"
        const val DAGDAS_HARP_TERRITORY = "dagdas_harp_territory"
        const val MOUNTAINS_TOLL_CLAN = "mountains_toll_clan" // unused; loss is from Mountains itself

        // choose_player
        const val MORRIGAN_INSTIGATOR = "morrigan_instigator"
        const val WARLORD_NEXT_MANEUVER = "warlord_next_maneuver"
        const val HIGHLANDS_STARTER = "highlands_starter"
        const val SCOUTS_SPIES_TARGET = "scouts_spies_target"
        const val MOOR_TARGET = "moor_target"
        const val MASTER_CRAFTSMAN_GIVE = "master_craftsman_give"
        const val SALT_MINE_TARGET = "salt_mine_target"

        // choose_option
        const val MOUNTAINS_TOLL = "mountains_toll"
        const val DAGDAS_CLUB_ATTACK = "dagdas_club_attack"

        // distribute
        const val WITHDRAW = "withdraw"
        const val MIGRATION = "migration"
        const val CONQUEST = "conquest"
        const val PLAINS = "plains"
        const val SCOUTS_SPIES_MOVE = "scouts_spies_move"
        const val NEW_CLANS = "new_clans"
        const val CRAFTSMEN_PLACE = "craftsmen_place"
        const val ERIU_PLACE = "eriu_place"
        const val NUADA_PLACE = "nuada_place"
        const val OTHERWORLD = "otherworld"
        const val FIANNA_MOVE = "fianna_move"
        const val MOYTURA_MOVE = "moytura_move"
        const val CUCHULAIN_REMOVE = "cuchulain_remove"
        const val BALOR_REMOVE = "balor_remove"
        const val DEIRDRE_REMOVE = "deirdre_remove"
        const val PLACE_TWO = "place_two"
        const val STONE_OF_FAL = "stone_of_fal"
        const val DAGDAS_HARP = "dagdas_harp"
        const val MANANNAN_MOVE = "manannan_move"
        const val BREAS_PICK = "breas_pick"

        // place_territory
        const val EXPLORATION = "exploration"
        const val TAILTU = "tailtu"
    }
}
