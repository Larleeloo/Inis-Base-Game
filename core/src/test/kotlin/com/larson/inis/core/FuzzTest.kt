package com.larson.inis.core

import com.larson.inis.core.engine.Engine
import com.larson.inis.core.engine.IllegalActionException
import com.larson.inis.core.engine.LegalActions
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.Phase
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Plays complete random-but-legal games through the engine. Catches stuck states
 * (no pending decision while unfinished), crashes, illegal-action loops, and
 * serialization drift.
 */
class FuzzTest {

    @Test
    fun randomGamesTerminateCleanly() {
        for (seed in 1L..30L) {
            runRandomGame(seed, players = 2 + (seed % 3).toInt())
        }
    }

    @Test
    fun statesSurviveJsonRoundTripsMidGame() {
        // Serialize/deserialize after every step for a few games; the engine must behave
        // identically on the decoded state.
        for (seed in 100L..104L) {
            runRandomGame(seed, players = 3, roundTripEveryStep = true)
        }
    }

    private fun runRandomGame(seed: Long, players: Int, roundTripEveryStep: Boolean = false) {
        val rng = Random(seed)
        var st = TestDriver.lobby(players, seed)
        st = Engine.apply(st, 0, GameAction.StartGame)

        var steps = 0
        while (st.phase != Phase.FINISHED && st.round <= 12) {
            steps++
            assertTrue(steps < 8000, "seed=$seed: game did not terminate ($steps steps)")
            assertTrue(
                st.decisions.isNotEmpty(),
                "seed=$seed step=$steps: engine stalled with no pending decision " +
                    "(phase=${st.phase}, round=${st.round})",
            )

            val decision = st.decisions.random(rng)
            var applied = false
            var lastError: Exception? = null
            for (attempt in 0 until 8) {
                val answer = LegalActions.randomAnswer(st, decision, rng)
                try {
                    st = Engine.apply(st, decision.player, GameAction.Answer(decision.id, answer))
                    applied = true
                    break
                } catch (e: IllegalActionException) {
                    lastError = e
                }
            }
            if (!applied) {
                fail(
                    "seed=$seed step=$steps: no legal answer found for " +
                        "${decision::class.simpleName} (${decision.prompt}) — $lastError",
                )
            }

            if (roundTripEveryStep) {
                st = InisJson.decode(InisJson.encode(st))
            }

            // Invariants that must hold at every step.
            checkInvariants(st, seed, steps)
        }
    }

    private fun checkInvariants(st: com.larson.inis.core.model.GameState, seed: Long, step: Int) {
        val ctx = "seed=$seed step=$step"

        // Clan conservation: reserve + on board + cauldron == 12 per player.
        for (p in 0 until st.playerCount) {
            val onBoard = st.territories.sumOf { it.clansOf(p) }
            val inCauldron = st.clash?.cauldron?.get(p) ?: 0
            assertEquals(
                12, st.player(p).reserve + onBoard + inCauldron,
                "$ctx: clan conservation broken for player $p",
            )
        }

        // Card conservation: every Action/Epic card exists in exactly one zone.
        val zones = mutableListOf<String>()
        zones += st.actionDeck
        zones += st.actionDiscard
        st.setAsideAction?.let { zones += it }
        zones += st.epicDeck
        zones += st.epicDiscard
        for (p in 0 until st.playerCount) {
            zones += st.player(p).actionHand
            zones += st.player(p).advantageHand
            zones += st.player(p).epicHand
        }
        zones += st.playStack.map { it.card }
        st.draft?.let { d ->
            // `picked` cards stay inside `packs` until the stage completes, so packs
            // (plus banked) already cover everything in the draft.
            d.packs.values.forEach { zones += it }
            d.banked.values.forEach { zones += it }
        }
        // An active Cauldron sits faceup on the table, outside every other zone.
        if (st.clash?.cauldron?.isNotEmpty() == true && "epic_dagdas_cauldron" !in zones) {
            zones += "epic_dagdas_cauldron"
        }
        // Cards drawn "raw" for a pick-one flow live inside the pending decision.
        for (d in st.decisions) {
            if (d is com.larson.inis.core.model.PendingDecision.ChooseCard) {
                for (c in d.cards) if (c !in zones) zones += c
            }
        }

        val dupes = zones.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue(dupes.isEmpty(), "$ctx: duplicated cards: $dupes")

        // Full coverage once the game is running: every Action card of this player count
        // and every Epic Tale card is somewhere.
        if (st.phase == Phase.SEASON || st.phase == Phase.ASSEMBLY) {
            val zoneSet = zones.toSet()
            val expectedActions =
                com.larson.inis.core.data.CardDefs.actionDeck(st.playerCount).toSet()
            val missingActions = expectedActions - zoneSet
            assertTrue(missingActions.isEmpty(), "$ctx: Action cards vanished: $missingActions")
            val expectedEpics =
                com.larson.inis.core.data.CardDefs.EPIC_CARDS.map { it.id }.toSet()
            val missingEpics = expectedEpics - zoneSet
            assertTrue(missingEpics.isEmpty(), "$ctx: Epic cards vanished: $missingEpics")
        }

        // Picks are always a subset of the player's pack.
        st.draft?.let { d ->
            for ((p, kept) in d.picked) {
                assertTrue(
                    kept.all { it in (d.packs[p] ?: emptyList()) },
                    "$ctx: picked cards outside the pack",
                )
            }
        }

        // Building supplies never negative.
        assertTrue(st.sanctuarySupply >= 0 && st.citadelSupply >= 0, "$ctx: negative supply")
        assertTrue(st.deedSupply in 0..8 && st.pretenderSupply in 0..4, "$ctx: token supply")
    }
}
