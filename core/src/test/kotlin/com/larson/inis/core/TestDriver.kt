package com.larson.inis.core

import com.larson.inis.core.engine.Engine
import com.larson.inis.core.engine.Setup
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Targets

/** Test helpers for driving games through the engine. */
object TestDriver {

    fun lobby(players: Int, seed: Long = 42L): GameState {
        var st = Setup.newLobby(seed)
        for (i in 0 until players) {
            st = Engine.apply(st, -1, GameAction.Join("P$i", "device-$i"))
        }
        return st
    }

    /** Starts the game and pushes through Capital choice + initial clan placement. */
    fun started(players: Int, seed: Long = 42L): GameState {
        var st = Engine.apply(lobby(players, seed), 0, GameAction.StartGame)

        val capital = st.decisions.filterIsInstance<PendingDecision.ChooseCapital>().single()
        st = answer(st, capital, Targets.territory(capital.choices.first()))

        // Initial clans: everyone drops both starting clans in the first territory they can.
        while (st.decisions.any { it is PendingDecision.PlaceInitialClan }) {
            val d = st.decisions.filterIsInstance<PendingDecision.PlaceInitialClan>().single()
            st = answer(st, d, Targets.territory(st.territories[d.player % st.territories.size].id))
        }
        return st
    }

    /** Answers a decision on behalf of its owner. */
    fun answer(state: GameState, decision: PendingDecision, targets: Targets): GameState =
        Engine.apply(state, decision.player, GameAction.Answer(decision.id, targets))

    /** Declines every open Triskel window until none is pending. */
    fun declineWindows(state: GameState): GameState {
        var st = state
        while (true) {
            val w = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>().firstOrNull()
                ?: return st
            st = answer(st, w, Targets.option("decline"))
        }
    }

    /** Resolves the draft by always keeping the first N cards of each pack. */
    fun draftFirstCards(state: GameState): GameState {
        var st = state
        while (true) {
            st = declineWindows(st)
            val d = st.decisions.filterIsInstance<PendingDecision.DraftPick>().firstOrNull()
                ?: return st
            st = answer(st, d, Targets(cards = d.pack.take(d.picks)))
        }
    }

    /** Runs setup + first Assembly to the start of the first Season. */
    fun atFirstSeason(players: Int, seed: Long = 42L): GameState {
        var st = started(players, seed)
        st = declineWindows(st)
        st = draftFirstCards(st)
        st = declineWindows(st)
        return st
    }
}
