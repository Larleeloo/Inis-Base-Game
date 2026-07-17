package com.larson.inis.core

import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.PlayerState
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TileType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Directed tests for specific rules and designer clarifications. */
class RulesTest {

    /** Builds a running 2-player state on top of a real game, then rigs the board. */
    private fun rigged(
        seed: Long = 5L,
        rig: (GameState) -> GameState,
    ): GameState = rig(TestDriver.atFirstSeason(2, seed))

    // ------------------------------------------------------------ Victory math

    @Test
    fun victoryConditionsCountDeedsAsWilds() {
        val st = rigged { s ->
            // Player 0: present in 4 territories with 5 total sanctuaries, 2 deeds.
            s.copy(
                territories = listOf(
                    Territory(1, TileType.VALLEY, setOf(2), clans = mapOf(0 to 1), sanctuaries = 3),
                    Territory(2, TileType.COVE, setOf(1), clans = mapOf(0 to 1), sanctuaries = 2),
                    Territory(3, TileType.FOREST, setOf(2), clans = mapOf(0 to 1)),
                    Territory(4, TileType.MOOR, setOf(3), clans = mapOf(0 to 1)),
                ),
                playerStates = s.playerStates.mapIndexed { i, ps ->
                    if (i == 0) ps.copy(deeds = 2, reserve = 8) else ps
                },
            )
        }
        // Conditions: territories 4 (+2 deeds = 6 OK), sanctuaries 5 (+1 deed = 6 OK),
        // opposing clans 0. Deeds can satisfy only one of the two deficits (2 vs 1): the
        // optimal allocation spends 1 on sanctuaries and cannot also cover territories.
        val met = com.larson.inis.core.engine.victoryConditionsMetOf(st, 0)
        assertEquals(1, met)

        // With three deeds both are satisfied.
        val st3 = st.copy(
            playerStates = st.playerStates.mapIndexed { i, ps: PlayerState ->
                if (i == 0) ps.copy(deeds = 3) else ps
            },
        )
        assertEquals(2, com.larson.inis.core.engine.victoryConditionsMetOf(st3, 0))
    }

    @Test
    fun chieftainOverSixOpposingClans() {
        val st = rigged { s ->
            s.copy(
                territories = listOf(
                    Territory(1, TileType.VALLEY, setOf(2), clans = mapOf(0 to 4, 1 to 3)),
                    Territory(2, TileType.COVE, setOf(1), clans = mapOf(0 to 4, 1 to 3)),
                ),
            )
        }
        // Chieftain of both (4 > 3), opposing clans 3 + 3 = 6.
        assertEquals(1, com.larson.inis.core.engine.victoryConditionsMetOf(st, 0))
        // Ties give no chieftain: bump player 1 to 4 in one territory.
        val tied = st.updateTerr(1) { it.copy(clans = mapOf(0 to 4, 1 to 4)) }
        assertEquals(0, com.larson.inis.core.engine.victoryConditionsMetOf(tied, 0))
    }

    // -------------------------------------------------------------- Placement

    @Test
    fun capitalCannotBePlacedInSwamp() {
        // Force a start where the Swamp is among the initial tiles by re-rolling seeds.
        for (seed in 1L..60L) {
            var st = TestDriver.lobby(3, seed)
            st = com.larson.inis.core.engine.Engine.apply(
                st, 0, com.larson.inis.core.model.GameAction.StartGame,
            )
            val capital = st.decisions.filterIsInstance<PendingDecision.ChooseCapital>().single()
            val swamp = st.territories.firstOrNull { it.tile == TileType.SWAMP } ?: continue
            assertTrue(swamp.id !in capital.choices, "seed=$seed: Swamp offered for the Capital")
            return
        }
    }

    @Test
    fun newAllianceReplaceNeedsReserveClan() {
        val st = rigged { s ->
            s.copy(
                territories = listOf(
                    Territory(1, TileType.VALLEY, setOf(2), clans = mapOf(0 to 1, 1 to 2)),
                    Territory(2, TileType.COVE, setOf(1), clans = mapOf(1 to 1)),
                ),
                // Player 0 has every clan on the board or "lost": no reserve.
                playerStates = s.playerStates.mapIndexed { i, ps ->
                    if (i == 0) {
                        ps.copy(reserve = 0, actionHand = listOf("new_alliance"))
                    } else {
                        ps
                    }
                },
                turnPlayer = 0,
                awaitingFirstSeasonCard = false,
            )
        }
        val turn = issueTurn(st, 0)
        val d = turn.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        assertFailsWith<com.larson.inis.core.engine.IllegalActionException> {
            TestDriver.answer(
                turn, d,
                Targets(
                    option = "play", card = "new_alliance", mode = "replace",
                    territory = 1, player = 1,
                ),
            )
        }
    }

    // ---------------------------------------------------------------- Helpers

    private fun issueTurn(state: GameState, player: Int): GameState {
        // Rebuild a clean SeasonTurn decision for the rigged state.
        return com.larson.inis.core.engine.SeasonPhase.issueTurnDecision(
            state.copy(decisions = emptyList(), turnPlayer = player),
        )
    }

    private fun GameState.updateTerr(id: Int, f: (Territory) -> Territory): GameState =
        copy(territories = territories.map { if (it.id == id) f(it) else it })
}
