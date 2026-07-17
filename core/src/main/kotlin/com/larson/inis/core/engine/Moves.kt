package com.larson.inis.core.engine

import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingClash
import com.larson.inis.core.model.PendingToll
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.TriskelTrigger

/**
 * Applies clan movements with all board-wide consequences:
 *  - queues a clash for each destination holding opposing clans (unless [mayClash] is false);
 *  - owes a Mountains toll per (owner, move event) that enters the Mountains, opening the
 *    Mountains Advantage window first.
 *
 * Placement (from reserve) never clashes; use [GameState.placeClans] for that.
 */
internal fun GameState.applyMoves(
    actor: PlayerId,
    moves: List<ClanMove>,
    mayClash: Boolean,
): GameState {
    var st = this
    val tollOwed = mutableSetOf<Pair<PlayerId, Int>>() // owner to territoryId

    for (m in moves) {
        val owner = m.owner ?: actor
        require2(m.from != m.to) { "Move must change territory" }
        st = st.shiftClans(owner, m.from, m.to, m.count)
        val dest = st.territory(m.to)

        if (dest.tile.hasMoveToll) tollOwed += owner to m.to

        if (mayClash && owner == actor) {
            val opposing = dest.clans.any { (p, c) -> p != owner && c > 0 }
            val alreadyQueued = st.pendingClashes.any { it.territory == m.to } ||
                st.clash?.territory == m.to
            if (opposing && !alreadyQueued) {
                st = st.copy(pendingClashes = st.pendingClashes + PendingClash(m.to, owner))
            }
        }
    }

    for ((owner, tid) in tollOwed) {
        st = st.queueWindow(
            QueuedWindow(TriskelTrigger.MOVED_TO_MOUNTAINS, listOf(owner), aboutPlayer = owner, territory = tid),
        )
        st = st.copy(pendingTolls = st.pendingTolls + PendingToll(owner, tid))
    }
    return st
}

/** Validates that every move goes between adjacent territories. */
internal fun GameState.requireAdjacentMoves(moves: List<ClanMove>) {
    for (m in moves) {
        require2(m.to in territory(m.from).adjacent) {
            "${territory(m.from).tile.displayName} is not adjacent to ${territory(m.to).tile.displayName}"
        }
    }
}
