package com.larson.inis.core.model

import kotlinx.serialization.Serializable

// TileType is used by the Tailtu's Land scratch field below.

@Serializable
enum class Phase { LOBBY, SETUP, ASSEMBLY, SEASON, FINISHED }

/** Seat identity: fixed once the game starts. Seat order == players list order. */
@Serializable
data class PlayerInfo(
    val name: String,
    val color: PlayerColor,
    /** Random UUID of the device that owns this seat (online games). */
    val deviceId: String = "",
)

/** Per-seat game material. */
@Serializable
data class PlayerState(
    val actionHand: List<CardId> = emptyList(),
    val advantageHand: List<CardId> = emptyList(),
    val epicHand: List<CardId> = emptyList(),
    /** Clans still in reserve (12 total per player). */
    val reserve: Int = 12,
    val deeds: Int = 0,
    val hasPretender: Boolean = false,
) {
    fun hand(type: CardType): List<CardId> = when (type) {
        CardType.ACTION -> actionHand
        CardType.ADVANTAGE -> advantageHand
        CardType.EPIC -> epicHand
    }
}

/** A territory tile in play. */
@Serializable
data class Territory(
    val id: TerritoryId,
    val tile: TileType,
    val adjacent: Set<TerritoryId> = emptySet(),
    /** Axial hex-grid coordinates of the tile's cell; [adjacent] mirrors the grid. */
    val hexQ: Int = 0,
    val hexR: Int = 0,
    val clans: Map<PlayerId, Int> = emptyMap(),
    val sanctuaries: Int = 0,
    /** Regular Citadels here (the Capital adds one more shelter slot). */
    val citadels: Int = 0,
    val hasCapital: Boolean = false,
) {
    val shelterSlots: Int get() = citadels + if (hasCapital) 1 else 0
    fun clansOf(p: PlayerId): Int = clans[p] ?: 0
    val totalClans: Int get() = clans.values.sum()
    fun present(p: PlayerId): Boolean = clansOf(p) > 0

    /** The player with strictly the most clans here, or null on a tie/empty. */
    val chieftain: PlayerId?
        get() {
            val max = clans.values.maxOrNull() ?: return null
            if (max == 0) return null
            val leaders = clans.filterValues { it == max }.keys
            return leaders.singleOrNull()
        }
}

/** Where an Advantage card currently is. */
@Serializable
enum class AdvLoc { NOT_IN_PLAY, ON_TABLE, IN_HAND, PLAYED_THIS_ROUND }

@Serializable
data class AdvantageState(val loc: AdvLoc = AdvLoc.NOT_IN_PLAY, val holder: PlayerId? = null)

/** Ongoing Action-card draft (Assembly step 6). */
@Serializable
data class DraftState(
    /** 0-based pick round. 3-4p: stages 0,1,2 picking 1,2,3 cards. 2p: stages 0,1 picking 1,2. */
    val stage: Int = 0,
    /** 2-player game only: 0 = first deal of 3, 1 = second deal of 3. */
    val batch: Int = 0,
    /** The full pack each player is currently considering (their held cards merged in). */
    val packs: Map<PlayerId, List<CardId>> = emptyMap(),
    /** Answers received this stage (playerId -> cards held). */
    val picked: Map<PlayerId, List<CardId>> = emptyMap(),
    /**
     * Legacy (kept for old saves): 2p batch-0 cards used to be parked here; they now go
     * straight to the players' hands so the second deal can be drafted around them.
     */
    val banked: Map<PlayerId, List<CardId>> = emptyMap(),
)

/** Lifecycle of a played card. */
@Serializable
enum class PlayStage {
    /** Declared with full targets; cancel windows (Geis / The Dagda) may still fire. */
    DECLARED,

    /** Effect applied (its follow-up decisions may still be pending). */
    RESOLVED,
}

/** A card that has been played and is somewhere in its declare/resolve/discard lifecycle. */
@Serializable
data class PlayedCard(
    val card: CardId,
    val player: PlayerId,
    val targets: Targets = Targets.NONE,
    val stage: PlayStage = PlayStage.DECLARED,
    val canceled: Boolean = false,
    /** True when this is the card of the current Season-phase turn. */
    val isSeasonPlay: Boolean = false,
    /** Discard was redirected (Stone Circle take-back, Master Craftsman give-away). */
    val redirected: Boolean = false,
    /** For Triskel plays: the trigger and context of the window this card answered. */
    val triskelTrigger: TriskelTrigger? = null,
    val aboutCard: CardId? = null,
    val aboutPlayer: PlayerId? = null,
    val aboutTerritory: TerritoryId? = null,
    /** The window this play came from — re-offered after resolution ("one or more Triskel cards can respond to the same action"). */
    val fromWindow: QueuedWindow? = null,
)

/** A single clan of [player] about to be removed from [territory] (reaction windows may fire). */
@Serializable
data class PendingRemoval(
    val player: PlayerId,
    val territory: TerritoryId,
    /** "attack", "festival", "toll", "gates", "maneuver" (Cuchulain) or "effect". */
    val cause: String,
)

/** Mountains toll owed by [player] for moving clans into [territory] (the Mountains). */
@Serializable
data class PendingToll(
    val player: PlayerId,
    val territory: TerritoryId,
)

/** A queued Triskel opportunity, offered to [offer] players one at a time in order. */
@Serializable
data class QueuedWindow(
    val trigger: TriskelTrigger,
    val offer: List<PlayerId>,
    val aboutCard: CardId? = null,
    val aboutPlayer: PlayerId? = null,
    val territory: TerritoryId? = null,
    /** Extra small payload (e.g. number of clans a removal event covers). */
    val amount: Int = 0,
)

@Serializable
data class LogEntry(
    val round: Int,
    val text: String,
    /** The card this entry is about, if any — lets the UI offer a details view. */
    val card: CardId? = null,
)

/**
 * Complete, serializable game state. This is the single JSON document shared through
 * Google Drive for online play and saved locally for hot-seat games.
 */
@Serializable
data class GameState(
    // ------------------------------------------------------------------- Meta
    val players: List<PlayerInfo> = emptyList(),
    val phase: Phase = Phase.LOBBY,
    val round: Int = 0,
    /** Seed-chained RNG state: every random step replaces it via Random(rngState).nextLong(). */
    val rngState: Long = 0,
    val nextDecisionId: Long = 1,
    val nextTerritoryId: Int = 1,

    // ------------------------------------------------------------------ Board
    val territories: List<Territory> = emptyList(),
    /** Facedown stack of undrawn tiles, index 0 = top. */
    val tileStack: List<TileType> = emptyList(),

    // ------------------------------------------------------------------ Cards
    val actionDeck: List<CardId> = emptyList(),
    val actionDiscard: List<CardId> = emptyList(),
    val setAsideAction: CardId? = null,
    val epicDeck: List<CardId> = emptyList(),
    val epicDiscard: List<CardId> = emptyList(),
    val advantage: Map<CardId, AdvantageState> = emptyMap(),

    // ---------------------------------------------------------------- Players
    val playerStates: List<PlayerState> = emptyList(),

    // ------------------------------------------------------------- Round flow
    val brenn: PlayerId = 0,
    val clockwise: Boolean = true,
    val turnPlayer: PlayerId = 0,
    val consecutivePasses: Int = 0,
    /** True until the Brenn has played the mandatory first Season card of the round. */
    val awaitingFirstSeasonCard: Boolean = false,
    val festivalTerritory: TerritoryId? = null,
    /**
     * Assembly progress: 0 = not in assembly, 1 = start windows offered (CathBad's Word),
     * 2 = core steps done / Gates effects draining, 3 = draft running, 4 = end-of-assembly
     * swaps (CathBad) pending.
     */
    val assemblyStep: Int = 0,
    /** Player who played CathBad's Word this Assembly (owed the end-of-assembly swap). */
    val cathbadPlayer: PlayerId? = null,
    /**
     * Season turn teardown: 0 = none, 1 = turn done (queue Oengus windows), 2 = windows
     * offered (advance to the next turn when everything drains).
     */
    val turnEndStage: Int = 0,
    /** Oengus's Ploy: who takes the next turn instead of natural order. */
    val nextTurnOverride: PlayerId? = null,

    // --------------------------------------------------------------- Supplies
    val deedSupply: Int = 8,
    val pretenderSupply: Int = 4,
    val sanctuarySupply: Int = 9,
    val citadelSupply: Int = 8,

    // ----------------------------------------------------------- Sub-machines
    val draft: DraftState? = null,
    val clash: ClashState? = null,
    val pendingClashes: List<PendingClash> = emptyList(),
    /** Clan removals awaiting reaction windows / finalization (processed head-first). */
    val pendingRemovals: List<PendingRemoval> = emptyList(),
    /** Mountains tolls awaiting resolution (processed head-first). */
    val pendingTolls: List<PendingToll> = emptyList(),
    /** Generic scratch list for multi-step effects (e.g. Maeve's Wealth givers). */
    val effectScratch: List<Int> = emptyList(),
    /** Tiles drawn by Tailtu's Land awaiting the player's pick. */
    val effectTiles: List<TileType> = emptyList(),
    /** Cards mid-lifecycle (innermost last). */
    val playStack: List<PlayedCard> = emptyList(),
    /** Triskel windows waiting to be offered. */
    val windowQueue: List<QueuedWindow> = emptyList(),
    /** Decisions currently awaiting answers (one, or one per player during drafts). */
    val decisions: List<PendingDecision> = emptyList(),

    // ----------------------------------------------------------------- Ending
    val winner: PlayerId? = null,
    val log: List<LogEntry> = emptyList(),
) {
    val playerCount: Int get() = players.size

    fun player(p: PlayerId): PlayerState = playerStates[p]

    fun territory(id: TerritoryId): Territory =
        territories.firstOrNull { it.id == id } ?: error("No territory $id")

    val capital: Territory? get() = territories.firstOrNull { it.hasCapital }

    /** Next seat in the current turn direction. */
    fun nextPlayer(p: PlayerId): PlayerId {
        val n = playerCount
        return if (clockwise) (p + 1) % n else (p - 1 + n) % n
    }

    /** All seats starting at [from] (inclusive) following the current direction. */
    fun turnOrder(from: PlayerId): List<PlayerId> {
        var cur = from
        return List(playerCount) { cur.also { _ -> cur = nextPlayer(cur) } }
    }

    fun decision(id: Long): PendingDecision? = decisions.firstOrNull { it.id == id }
}
