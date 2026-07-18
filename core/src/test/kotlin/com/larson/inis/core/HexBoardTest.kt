package com.larson.inis.core

import com.larson.inis.core.engine.BoardLayout
import com.larson.inis.core.engine.IllegalActionException
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Targets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The hex-grid board: territories occupy grid cells, adjacency mirrors the grid, and a
 * new tile lands in the free cell touching exactly the territories its placer chose.
 */
class HexBoardTest {

    @Test
    fun initialBoardsMatchTheGridGeometry() {
        for (n in 2..4) {
            val st = TestDriver.started(n, seed = 7L)
            val cells = st.territories.map { BoardLayout.cellOf(it) }
            assertEquals(cells.size, cells.toSet().size, "one territory per cell")
            for (t in st.territories) {
                val fromGrid = st.territories
                    .filter { o -> o.id != t.id && BoardLayout.cellOf(o) in BoardLayout.cellOf(t).neighbors }
                    .map { it.id }
                    .toSet()
                assertEquals(fromGrid, t.adjacent, "adjacency of ${t.tile} mirrors the grid")
            }
        }
    }

    /** Rigs the Brenn's hand to hold only Exploration and plays it. */
    private fun exploring(players: Int, seed: Long): com.larson.inis.core.model.GameState {
        var st = TestDriver.atFirstSeason(players, seed = seed)
        st = st.copy(
            playerStates = st.playerStates.mapIndexed { i, ps ->
                ps.copy(
                    actionHand = if (i == st.brenn) listOf("exploration") else emptyList(),
                    advantageHand = emptyList(),
                    epicHand = emptyList(),
                )
            },
        )
        val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        return TestDriver.answer(st, turn, Targets(option = "play", card = "exploration"))
    }

    @Test
    fun newTerritorySlotsIntoTheCellTouchingExactlyTheChosenSet() {
        var st = exploring(3, seed = 11L)
        val place = st.decisions.filterIsInstance<PendingDecision.PlaceNewTerritory>().single()
        val (cell, touched) = BoardLayout.validPlacements(st).first()
        st = TestDriver.answer(st, place, Targets(adjacency = touched.toList()))

        val discovered = st.territories.single { it.tile == place.tile }
        assertEquals(cell, BoardLayout.cellOf(discovered), "the tile landed in the matching cell")
        assertEquals(touched, discovered.adjacent, "it touches exactly the chosen territories")
        for (id in touched) {
            assertTrue(
                discovered.id in st.territory(id).adjacent,
                "adjacency is symmetric with territory $id",
            )
        }
    }

    @Test
    fun placementsThatFitNoGridCellAreRejected() {
        val st = exploring(3, seed = 11L)
        val place = st.decisions.filterIsInstance<PendingDecision.PlaceNewTerritory>().single()

        // The three starting tiles form a triangle: no fourth hex touches all three.
        assertFailsWith<IllegalActionException> {
            TestDriver.answer(st, place, Targets(adjacency = st.territories.map { it.id }))
        }
        // Fewer than two neighbors is never legal.
        assertFailsWith<IllegalActionException> {
            TestDriver.answer(st, place, Targets(adjacency = listOf(st.territories.first().id)))
        }
    }

    @Test
    fun aValidPlacementAlwaysExistsWhileTilesRemain() {
        // Fill the whole board through the engine's own placement enumeration: every
        // drawn tile must offer at least one legal spot until the stack is exhausted.
        var st = TestDriver.atFirstSeason(2, seed = 3L)
        var guard = 0
        while (guard++ < 40 && st.tileStack.isNotEmpty()) {
            // Whoever's turn it is holds (only) Exploration and plays it.
            st = st.copy(
                playerStates = st.playerStates.map {
                    it.copy(
                        actionHand = listOf("exploration"),
                        advantageHand = emptyList(),
                        epicHand = emptyList(),
                    )
                },
            )
            val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().firstOrNull()
                ?: break
            st = TestDriver.answer(st, turn, Targets(option = "play", card = "exploration"))
            st = TestDriver.declineWindows(st)

            val place = st.decisions.filterIsInstance<PendingDecision.PlaceNewTerritory>()
                .single()
            val options = BoardLayout.validPlacements(st)
            assertTrue(options.isNotEmpty(), "a legal placement exists for ${place.tile}")
            assertTrue(
                options.all { (_, touched) -> touched.size in 2..BoardLayout.MAX_NEIGHBORS },
                "every offered spot touches 2..6 territories",
            )
            st = TestDriver.answer(st, place, Targets(adjacency = options.last().second.toList()))
            st = TestDriver.declineWindows(st)
        }
        assertEquals(16, st.territories.size, "all 16 tiles made it onto the grid")
    }
}
