package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AdvLoc
import com.larson.inis.core.model.AdvantageState
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.LogEntry
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.PlayerState
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId
import com.larson.inis.core.model.TriskelTrigger
import kotlin.random.Random

/** Thrown when a submitted action is illegal for the current state. */
class IllegalActionException(message: String) : Exception(message)

internal fun require2(condition: Boolean, message: () -> String) {
    if (!condition) throw IllegalActionException(message())
}

// --------------------------------------------------------------------- Basics

internal fun GameState.log(text: String, card: CardId? = null): GameState =
    copy(log = log + LogEntry(round, text, card))

internal fun GameState.playerName(p: PlayerId): String = players[p].name

/** Draws the next value from the seed-chained RNG; returns (random, advanced state). */
internal fun <T> GameState.withRandom(block: (Random) -> T): Pair<T, GameState> {
    val rng = Random(rngState)
    val result = block(rng)
    return result to copy(rngState = rng.nextLong())
}

internal fun GameState.updatePlayer(p: PlayerId, f: (PlayerState) -> PlayerState): GameState =
    copy(playerStates = playerStates.mapIndexed { i, ps -> if (i == p) f(ps) else ps })

internal fun GameState.updateTerritory(id: TerritoryId, f: (Territory) -> Territory): GameState =
    copy(territories = territories.map { if (it.id == id) f(it) else it })

// ------------------------------------------------------------------ Decisions

internal fun GameState.allocDecisionId(): Pair<Long, GameState> =
    nextDecisionId to copy(nextDecisionId = nextDecisionId + 1)

// ---------------------------------------------------------------------- Clans

/** Adds [count] of [p]'s clans to a territory, taking them from the reserve (capped). */
internal fun GameState.placeClans(p: PlayerId, territory: TerritoryId, count: Int): GameState {
    val actual = minOf(count, player(p).reserve)
    if (actual <= 0) return this
    return updatePlayer(p) { it.copy(reserve = it.reserve - actual) }
        .updateTerritory(territory) {
            it.copy(clans = it.clans + (p to it.clansOf(p) + actual))
        }
}

/** Removes [count] of [p]'s clans from a territory back to the reserve (no windows). */
internal fun GameState.removeClansToReserve(p: PlayerId, territory: TerritoryId, count: Int): GameState {
    val here = territory(territory).clansOf(p)
    val actual = minOf(count, here)
    if (actual <= 0) return this
    return updatePlayer(p) { it.copy(reserve = it.reserve + actual) }
        .updateTerritory(territory) {
            it.copy(clans = (it.clans + (p to here - actual)).filterValues { v -> v > 0 })
        }
}

/** Moves clans between two territories without reserve interaction. */
internal fun GameState.shiftClans(
    p: PlayerId,
    from: TerritoryId,
    to: TerritoryId,
    count: Int,
): GameState {
    val available = territory(from).clansOf(p)
    require2(count in 1..available) { "Cannot move $count clans from territory $from" }
    return updateTerritory(from) {
        it.copy(clans = (it.clans + (p to available - count)).filterValues { v -> v > 0 })
    }.updateTerritory(to) {
        it.copy(clans = it.clans + (p to it.clansOf(p) + count))
    }
}

// ---------------------------------------------------------------------- Cards

/** Removes one card from whichever hand of [p] holds it. */
internal fun GameState.takeFromHand(p: PlayerId, card: CardId): GameState {
    val def = CardDefs[card]
    return updatePlayer(p) { ps ->
        when (def.type) {
            CardType.ACTION -> ps.copy(actionHand = ps.actionHand - card)
            CardType.ADVANTAGE -> ps.copy(advantageHand = ps.advantageHand - card)
            CardType.EPIC -> ps.copy(epicHand = ps.epicHand - card)
        }
    }
}

internal fun GameState.addToHand(p: PlayerId, card: CardId): GameState {
    val def = CardDefs[card]
    return updatePlayer(p) { ps ->
        when (def.type) {
            CardType.ACTION -> ps.copy(actionHand = ps.actionHand + card)
            CardType.ADVANTAGE -> ps.copy(advantageHand = ps.advantageHand + card)
            CardType.EPIC -> ps.copy(epicHand = ps.epicHand + card)
        }
    }
}

/**
 * Discards a card that is no longer in any hand.
 * Action cards go to the facedown Action discard, Epic cards to the faceup Epic discard,
 * Advantage cards to the "played this round" area.
 * The Dagda's special rule: when it is discarded, the Epic deck and discard are reshuffled.
 */
internal fun GameState.discardCard(card: CardId): GameState {
    val def = CardDefs[card]
    return when (def.type) {
        CardType.ACTION -> copy(actionDiscard = actionDiscard + card)
        CardType.ADVANTAGE -> copy(
            advantage = advantage + (card to AdvantageState(AdvLoc.PLAYED_THIS_ROUND)),
        )
        CardType.EPIC -> {
            if (card == "epic_the_dagda") {
                val (shuffled, st) = withRandom { rng -> (epicDeck + epicDiscard + card).shuffled(rng) }
                st.copy(epicDeck = shuffled, epicDiscard = emptyList())
                    .log("The Dagda returns: the Epic Tale deck is reshuffled.")
            } else {
                copy(epicDiscard = epicDiscard + card)
            }
        }
    }
}

/** Discards [card] straight from [p]'s hand. */
internal fun GameState.discardFromHand(p: PlayerId, card: CardId): GameState =
    takeFromHand(p, card).discardCard(card)

/**
 * Draws one Epic Tale card for [p] (reshuffling the discard when the deck is empty) and
 * queues the Meadows "when you draw an Epic Tale card" window unless [suppressWindow].
 * Returns the drawn card id (null if none available).
 */
internal fun GameState.drawEpic(p: PlayerId, suppressWindow: Boolean = false): Pair<CardId?, GameState> {
    var st = this
    if (st.epicDeck.isEmpty() && st.epicDiscard.isNotEmpty()) {
        val (shuffled, st2) = st.withRandom { rng -> st.epicDiscard.shuffled(rng) }
        st = st2.copy(epicDeck = shuffled, epicDiscard = emptyList())
    }
    val card = st.epicDeck.firstOrNull() ?: return null to st
    st = st.copy(epicDeck = st.epicDeck.drop(1)).addToHand(p, card)
    st = st.log("${st.playerName(p)} draws an Epic Tale card.")
    if (!suppressWindow) {
        st = st.queueWindow(
            QueuedWindow(TriskelTrigger.EPIC_DRAWN, listOf(p), aboutCard = card, aboutPlayer = p),
        )
    }
    return card to st
}

// -------------------------------------------------------------------- Windows

internal fun GameState.queueWindow(window: QueuedWindow): GameState =
    copy(windowQueue = windowQueue + window)

/** Offer order for reaction windows: all players starting at [from], current direction. */
internal fun GameState.offerOrder(from: PlayerId, include: (PlayerId) -> Boolean = { true }): List<PlayerId> =
    turnOrder(from).filter(include)

// ------------------------------------------------------------------ Chieftain

/**
 * Chieftain for game purposes: while a clash is pending (queued but unresolved) in a
 * territory, its instigator counts as that territory's chieftain (rulebook clarification).
 */
internal fun GameState.effectiveChieftain(id: TerritoryId): PlayerId? {
    pendingClashes.firstOrNull { it.territory == id }?.let { return it.instigator }
    return territory(id).chieftain
}

// -------------------------------------------------------------------- Victory

/** Public probe used by the UI and tests. */
fun victoryConditionsMetOf(state: GameState, p: PlayerId): Int = state.victoryConditionsMet(p)

/**
 * Number of victory conditions [p] currently meets, spending Deed tokens optimally
 * (each Deed adds 1 toward a single condition per check).
 */
internal fun GameState.victoryConditionsMet(p: PlayerId): Int {
    val presentIn = territories.filter { it.present(p) }
    val territoriesCount = presentIn.size
    val sanctuaries = presentIn.sumOf { it.sanctuaries }
    val opposingWhereChief = territories
        .filter { it.chieftain == p }
        .sumOf { t -> t.clans.filterKeys { it != p }.values.sum() }

    val deficits = listOf(territoriesCount, sanctuaries, opposingWhereChief)
        .map { maxOf(0, 6 - it) }
        .sorted()
    var deeds = player(p).deeds
    var met = 0
    for (d in deficits) {
        if (d == 0) {
            met++
        } else if (deeds >= d) {
            deeds -= d
            met++
        }
    }
    return met
}
