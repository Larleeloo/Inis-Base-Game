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

    // ---------------------------------------------------------------- Warlord

    @Test
    fun warlordReactionMayChooseSelfForNextManeuver() {
        // Player 0 attacks; player 0 then reacts with Warlord and chooses THEMSELVES to
        // perform the next maneuver (natural order would hand it to player 1).
        var st = rigged { s ->
            s.copy(
                territories = listOf(
                    Territory(1, TileType.VALLEY, emptySet(), clans = mapOf(0 to 3, 1 to 3)),
                ),
                playerStates = s.playerStates.mapIndexed { i, ps ->
                    ps.copy(
                        actionHand = if (i == 0) listOf("warlord") else emptyList(),
                        advantageHand = emptyList(),
                        epicHand = emptyList(),
                        reserve = 5,
                    )
                },
                decisions = emptyList(),
                pendingClashes = listOf(com.larson.inis.core.model.PendingClash(1, 0)),
                clockwise = true,
            )
        }
        st = com.larson.inis.core.engine.Engine.advance(st)

        val m0 = st.decisions.filterIsInstance<PendingDecision.Maneuver>().single()
        assertEquals(0, m0.player)
        st = TestDriver.answer(st, m0, Targets(option = "attack", player = 1))

        // Player 1 has no Action cards, so the attack removes a clan outright; the
        // post-maneuver Warlord window then reaches player 0.
        val w = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>().single()
        assertEquals(0, w.player)
        assertEquals(listOf("warlord"), w.cards)
        st = TestDriver.answer(st, w, Targets(option = "play", card = "warlord"))

        val choose = st.decisions.filterIsInstance<PendingDecision.ChoosePlayer>().single()
        assertEquals(0, choose.player)
        assertTrue(0 in choose.choices, "the Warlord player may choose themselves")
        st = TestDriver.answer(st, choose, Targets.player(0))

        val m1 = st.decisions.filterIsInstance<PendingDecision.Maneuver>().single()
        assertEquals(0, m1.player, "Warlord's choice (self) performs the next maneuver")
    }

    // ------------------------------------------------------------- The Fianna

    @Test
    fun fiannaMayMoveShelteredClansByChoice() {
        // Player 1 has 1 exposed + 1 sheltered clan and rides out with both, explicitly
        // taking the protected one out of its Citadel (t.count = 1).
        var st = rigged { s ->
            s.copy(
                territories = listOf(
                    Territory(1, TileType.VALLEY, setOf(2), clans = mapOf(0 to 3, 1 to 2), citadels = 1),
                    Territory(2, TileType.COVE, setOf(1), clans = mapOf(0 to 1)),
                ),
                playerStates = s.playerStates.mapIndexed { i, ps ->
                    ps.copy(
                        actionHand = emptyList(),
                        advantageHand = emptyList(),
                        epicHand = if (i == 1) listOf("epic_fianna") else emptyList(),
                        reserve = 5,
                    )
                },
                decisions = emptyList(),
                clash = com.larson.inis.core.model.ClashState(
                    territory = 1, instigator = 0,
                    step = com.larson.inis.core.model.ClashStep.RESOLUTION,
                    sheltered = mapOf(1 to 1),
                    nextChooser = 1,
                ),
            )
        }
        st = com.larson.inis.core.engine.Engine.advance(st)

        val m = st.decisions.filterIsInstance<PendingDecision.Maneuver>().single()
        assertEquals(1, m.player)
        assertTrue("epic_fianna" in m.epicManeuvers)

        // Claiming both moved clans are exposed is impossible (only one is).
        assertFailsWith<com.larson.inis.core.engine.IllegalActionException> {
            TestDriver.answer(
                st, m,
                Targets(
                    option = "epic", card = "epic_fianna",
                    moves = listOf(com.larson.inis.core.model.ClanMove(1, 2, 2)),
                    count = 0,
                ),
            )
        }

        st = TestDriver.answer(
            st, m,
            Targets(
                option = "epic", card = "epic_fianna",
                moves = listOf(com.larson.inis.core.model.ClanMove(1, 2, 2)),
                count = 1,
            ),
        )
        assertEquals(0, st.territory(1).clansOf(1))
        assertEquals(2, st.territory(2).clansOf(1))
        assertEquals(0, (st.clash?.sheltered?.get(1) ?: 0), "the Citadel was vacated")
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
