package com.larson.inis.core

import com.larson.inis.core.engine.BoardLayout
import com.larson.inis.core.engine.Engine
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TileType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The anonymous Geis reaction window: after an Action card is declared, every opponent is
 * offered the window at the same time (so nobody can tell who holds Geis), and a timeout
 * action closes the whole window at once.
 */
class GeisWindowTest {

    /**
     * A 3-player game at the first Season with rigged hands: the Brenn holds only the
     * Bard, [geisHolder] (an opponent offset, 1 or 2, in turn order from the Brenn)
     * holds Geis, everyone else holds nothing.
     */
    private fun rigged(geisHolder: Int? = 1): GameState {
        var st = TestDriver.atFirstSeason(3, seed = 11L)
        val order = st.turnOrder(st.brenn)
        st = st.copy(
            playerStates = st.playerStates.mapIndexed { i, ps ->
                ps.copy(
                    actionHand = when (i) {
                        order[0] -> listOf("bard")
                        geisHolder?.let { order[it] } -> listOf("geis")
                        else -> emptyList()
                    },
                    advantageHand = emptyList(),
                    epicHand = emptyList(),
                )
            },
        )
        return st
    }

    private fun playBard(state: GameState): GameState {
        val turn = state.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        return TestDriver.answer(state, turn, Targets(option = "play", card = "bard"))
    }

    @Test
    fun actionDeclarationOffersWindowToEveryOpponentAtOnce() {
        val st = playBard(rigged(geisHolder = 1))
        val windows = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
        assertEquals(2, windows.size, "both opponents get the window simultaneously")
        assertEquals(
            st.players.indices.filter { it != st.brenn }.toSet(),
            windows.map { it.player }.toSet(),
        )
        // The holder can play Geis; the non-holder gets an empty (cover) offer.
        val cards = windows.associate { it.player to it.cards }
        assertTrue(cards.values.any { it == listOf("geis") }, "holder offered Geis")
        assertTrue(cards.values.any { it.isEmpty() }, "non-holder offered a cover window")
    }

    @Test
    fun noWindowOpensWhenNobodyHoldsGeis() {
        val st = playBard(rigged(geisHolder = null))
        assertTrue(
            st.decisions.filterIsInstance<PendingDecision.TriskelWindow>().isEmpty(),
            "no reaction pause when no opponent could react",
        )
        assertTrue("bard" in st.actionDiscard, "the Bard resolved without a pause")
    }

    @Test
    fun decliningOneByOneResolvesTheCard() {
        var st = playBard(rigged(geisHolder = 1))
        val windows = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()

        // First opponent declines: the window must stay open for the other.
        st = TestDriver.answer(st, windows[0], Targets.option("decline"))
        val left = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
        assertEquals(1, left.size, "window still open for the remaining opponent")
        assertEquals(windows[1].player, left.single().player)

        // Last opponent declines: the Bard resolves.
        st = TestDriver.answer(st, left.single(), Targets.option("decline"))
        st = TestDriver.declineWindows(st)
        assertTrue("bard" in st.actionDiscard)
    }

    @Test
    fun timeoutClosesTheWholeWindowAndResolvesTheCard() {
        var st = playBard(rigged(geisHolder = 1))
        assertTrue(st.decisions.isNotEmpty())

        st = Engine.apply(st, st.brenn, GameAction.WindowTimeout)
        assertTrue(
            st.decisions.none { it is PendingDecision.TriskelWindow && it.trigger.name == "ACTION_DECLARED" },
            "anonymous window cleared by the timeout",
        )
        st = TestDriver.declineWindows(st)
        assertTrue("bard" in st.actionDiscard, "the Bard resolved after the timeout")
    }

    @Test
    fun timeoutIsANoOpWhenNoAnonymousWindowIsActive() {
        val st = rigged(geisHolder = 1)
        val after = Engine.apply(st, 0, GameAction.WindowTimeout)
        assertEquals(st, after, "stale timeout must not disturb the game")
    }

    @Test
    fun geisPlayedFromTheWindowCancelsTheAction() {
        var st = playBard(rigged(geisHolder = 1))
        val holderWindow = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
            .single { it.cards.isNotEmpty() }

        st = TestDriver.answer(st, holderWindow, Targets(option = "play", card = "geis"))
        st = TestDriver.declineWindows(st)

        assertTrue("geis" in st.actionDiscard, "Geis was played and discarded")
        assertTrue("bard" in st.actionDiscard, "the canceled Bard is discarded")
        assertTrue(
            st.log.any { "Geis!" in it.text },
            "the cancellation is logged",
        )
    }

    @Test
    fun discoveredSpecialTilesStartWithASanctuary() {
        var st = TestDriver.atFirstSeason(3, seed = 11L)
        st = st.copy(
            tileStack = listOf(TileType.STONE_CIRCLE) +
                st.tileStack.filter { it != TileType.STONE_CIRCLE },
            playerStates = st.playerStates.mapIndexed { i, ps ->
                ps.copy(
                    actionHand = if (i == st.brenn) listOf("exploration") else emptyList(),
                    advantageHand = emptyList(),
                    epicHand = emptyList(),
                )
            },
        )
        val supplyBefore = st.sanctuarySupply

        val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        st = TestDriver.answer(st, turn, Targets(option = "play", card = "exploration"))
        val place = st.decisions.filterIsInstance<PendingDecision.PlaceNewTerritory>().single()
        st = TestDriver.answer(
            st, place,
            Targets(adjacency = BoardLayout.validPlacements(st).first().second.toList()),
        )

        val discovered = st.territories.single { it.tile == TileType.STONE_CIRCLE }
        assertEquals(1, discovered.sanctuaries, "Stone Circle enters play with a Sanctuary")
        assertEquals(supplyBefore - 1, st.sanctuarySupply, "the Sanctuary came from the supply")
    }
}
