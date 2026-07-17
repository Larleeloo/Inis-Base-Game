package com.larson.inis.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ClashStep { CITADELS, RESOLUTION }

/** A clash waiting to be resolved (multi-clash effects queue them). */
@Serializable
data class PendingClash(
    val territory: TerritoryId,
    val instigator: PlayerId,
)

/** An Attack maneuver in progress (declared, awaiting reactions/response). */
@Serializable
data class AttackContext(
    val attacker: PlayerId,
    val target: PlayerId,
    /**
     * Progress: 0 = declared (attacker/target reaction windows pending), 1 = response
     * being collected, 2 = response done (post-attack windows pending).
     */
    val stage: Int = 0,
    /** Iron Mine played: target must remove a clan AND discard an Action card. */
    val ironMine: Boolean = false,
    /** Dagda's Club (b) played: the attacker picks the target's answer. */
    val attackerChooses: Boolean = false,
    /** Hills advantage played: the whole attack is ignored. */
    val ignored: Boolean = false,
)

/** A pending proposal to end the clash by agreement. */
@Serializable
data class EndProposal(
    val proposer: PlayerId,
    /** Players who still need to vote. */
    val awaiting: List<PlayerId>,
)

/**
 * The full state of the clash currently being resolved.
 *
 * Clan counts in the territory stay authoritative in [Territory.clans]; [sheltered]
 * tracks how many of each player's clans sit in Citadels, so a player's exposed clans
 * are `clans - sheltered - cauldron`.
 */
@Serializable
data class ClashState(
    val territory: TerritoryId,
    val instigator: PlayerId,
    val step: ClashStep = ClashStep.CITADELS,
    /** Clans currently protected inside Citadels, per player. */
    val sheltered: Map<PlayerId, Int> = emptyMap(),
    /** Whose Citadels-step or maneuver decision it is. */
    val current: PlayerId? = null,
    /** Players who declined to shelter (a new shelter by someone else re-opens choices). */
    val citadelDeclined: List<PlayerId> = emptyList(),
    /** Lug's Spear: no Triskel cards may be played during this clash. */
    val noTriskels: Boolean = false,
    /** Clans saved on Dagda's Cauldron, per player who played it. */
    val cauldron: Map<PlayerId, Int> = emptyMap(),
    val attack: AttackContext? = null,
    val endProposal: EndProposal? = null,
    /**
     * True once the first maneuver decision has been issued — used by the Highlands
     * advantage window, which may only redirect the start of the resolution step.
     */
    val resolutionStarted: Boolean = false,
    /** Warlord (b): forced next maneuver-taker. */
    val nextChooser: PlayerId? = null,
    /** Opposing clans removed by the current maneuver (Bard's Deed trigger). */
    val maneuverRemovals: Int = 0,
    /** A maneuver is being resolved (attack in progress or an Epic maneuver card on the stack). */
    val maneuverInProgress: Boolean = false,
    /** The clash is over; only Dagda's Cauldron returns remain before it is discarded. */
    val ending: Boolean = false,
)
