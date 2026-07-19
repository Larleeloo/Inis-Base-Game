package com.larson.inis.core

import com.larson.inis.core.engine.BoardLayout
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.Targets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EngineFlowTest {

    @Test
    fun setupCreatesBoardAndCapital() {
        for (n in 2..4) {
            val st = TestDriver.started(n, seed = 7L)
            // Setup complete: the engine auto-advances into round 1's Assembly.
            assertEquals(Phase.ASSEMBLY, st.phase)
            assertEquals(1, st.round)
            assertEquals(n, st.territories.size, "one starting tile per player")
            assertEquals(16 - n, st.tileStack.size)
            assertNotNull(st.capital, "Capital placed")
            val capitalStarting = if (st.capital!!.tile.startsWithSanctuary) 1 else 0
            assertEquals(
                1 + capitalStarting, st.capital!!.sanctuaries,
                "Capital comes with a Sanctuary (plus the tile's own starting one)",
            )
            // Gates of Tír Na Nóg and the Stone Circle begin play with a Sanctuary.
            val startingSanctuaries = st.territories.count { it.tile.startsWithSanctuary }
            for (t in st.territories.filter { it.tile.startsWithSanctuary && !it.hasCapital }) {
                assertEquals(1, t.sanctuaries, "${t.tile} starts with a Sanctuary")
            }
            assertEquals(8 - startingSanctuaries, st.sanctuarySupply, "Sanctuary supply drawn down")
            // Everyone placed two clans.
            for (p in 0 until n) {
                assertEquals(10, st.player(p).reserve)
            }
            // Each starting territory is adjacent to at least one other; for 3-4 players
            // at least two others.
            for (t in st.territories) {
                assertTrue(t.adjacent.isNotEmpty())
                if (n >= 3) assertTrue(t.adjacent.size >= 2)
            }
        }
    }

    @Test
    fun draftDealsFourCardsEachFor3And4Players() {
        for (n in 3..4) {
            val st = TestDriver.atFirstSeason(n, seed = 11L)
            assertEquals(Phase.SEASON, st.phase, "Season begins after the draft")
            for (p in 0 until n) {
                assertEquals(4, st.player(p).actionHand.size, "player $p hand size in ${n}p")
            }
            assertNotNull(st.setAsideAction, "one card set aside")
            // Every dealt card is unique.
            val all = (0 until n).flatMap { st.player(it).actionHand } + st.setAsideAction!!
            assertEquals(all.size, all.toSet().size)
            assertEquals(if (n == 4) 17 else 13, all.size)
        }
    }

    @Test
    fun twoPlayerDraftDealsSixCardsEach() {
        val st = TestDriver.atFirstSeason(2, seed = 13L)
        assertEquals(Phase.SEASON, st.phase)
        assertEquals(6, st.player(0).actionHand.size)
        assertEquals(6, st.player(1).actionHand.size)
        assertNotNull(st.setAsideAction)
        val all = st.player(0).actionHand + st.player(1).actionHand + st.setAsideAction!!
        assertEquals(13, all.size)
        assertEquals(13, all.toSet().size)
    }

    @Test
    fun twoPlayerDraftPutsFirstDealIntoHandsBeforeSecondDeal() {
        var st = TestDriver.started(2, seed = 13L)
        st = TestDriver.declineWindows(st)

        // Batch 0: stage 0 (keep 1) then stage 1 (keep 2).
        var guard = 0
        while (st.draft?.batch == 0 && guard++ < 10) {
            val d = st.decisions.filterIsInstance<PendingDecision.DraftPick>().first()
            st = TestDriver.answer(st, d, Targets(cards = d.pack.take(d.picks)))
        }

        // The first deal's three cards sit in each hand while the second is drafted.
        assertEquals(1, st.draft?.batch)
        for (p in 0..1) assertEquals(3, st.player(p).actionHand.size, "player $p mid-draft hand")
        assertTrue(st.draft!!.banked.isEmpty(), "banked is no longer used")

        st = TestDriver.draftFirstCards(st)
        st = TestDriver.declineWindows(st)
        assertEquals(Phase.SEASON, st.phase)
        for (p in 0..1) assertEquals(6, st.player(p).actionHand.size)
    }

    @Test
    fun brennMustOpenTheSeason() {
        val st = TestDriver.atFirstSeason(3, seed = 11L)
        val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        assertEquals(st.brenn, turn.player)
        assertTrue(turn.mustPlaySeasonCard)
    }

    @Test
    fun passingAroundEndsSeasonAndStartsNewAssembly() {
        var st = TestDriver.atFirstSeason(3, seed = 11L)
        assertEquals(1, st.round)

        // Brenn must play a card first; find any Season-timing Action card.
        st = playAnySeasonCard(st)

        // Then everyone passes until the Season ends.
        var guard = 0
        while (st.phase == Phase.SEASON && guard++ < 50) {
            st = TestDriver.declineWindows(st)
            val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().firstOrNull()
            if (turn == null) {
                st = answerAnyCardDecision(st)
                continue
            }
            st = TestDriver.answer(st, turn, Targets.option("pass"))
        }
        assertEquals(Phase.ASSEMBLY, st.phase, "new Assembly after all pass")
        assertEquals(2, st.round)
        // Action hands were discarded and redealt via the new draft.
        st = TestDriver.draftFirstCards(TestDriver.declineWindows(st))
        st = TestDriver.declineWindows(st)
        assertEquals(Phase.SEASON, st.phase)
        for (p in 0 until 3) assertEquals(4, st.player(p).actionHand.size)
    }

    @Test
    fun stateSerializationRoundTrips() {
        var st = TestDriver.atFirstSeason(4, seed = 21L)
        val json = InisJson.encode(st)
        val back = InisJson.decode(json)
        assertEquals(st, back)

        st = playAnySeasonCard(st)
        val json2 = InisJson.encode(st)
        assertEquals(st, InisJson.decode(json2))
    }

    // ------------------------------------------------------------------ Helpers

    /** Plays the Brenn's (or current player's) first playable simple Season card. */
    private fun playAnySeasonCard(state: com.larson.inis.core.model.GameState): com.larson.inis.core.model.GameState {
        var st = state
        val turn = st.decisions.filterIsInstance<PendingDecision.SeasonTurn>().single()
        val p = turn.player
        val hand = st.player(p).actionHand

        // Prefer cards with trivial declarations.
        val (card, targets) = when {
            "bard" in hand -> "bard" to Targets(option = "play", card = "bard")
            "new_clans" in hand -> {
                val terr = st.territories.first { it.present(p) }.id
                "new_clans" to Targets(
                    option = "play", card = "new_clans",
                    placements = listOf(com.larson.inis.core.model.Placement(terr, 2)),
                )
            }
            "sanctuary" in hand -> {
                val terr = st.territories.first { it.present(p) }.id
                "sanctuary" to Targets(option = "play", card = "sanctuary", territory = terr)
            }
            "citadel" in hand -> {
                val terr = st.territories.first { it.present(p) && !it.tile.forbidsCitadels }.id
                "citadel" to Targets(option = "play", card = "citadel", territory = terr)
            }
            "festival" in hand && st.territories.any { it.present(p) && it.sanctuaries > 0 } -> {
                val terr = st.territories.first { it.present(p) && it.sanctuaries > 0 }.id
                "festival" to Targets(option = "play", card = "festival", territory = terr)
            }
            "craftsmen_peasants" in hand -> "craftsmen_peasants" to Targets(
                option = "play", card = "craftsmen_peasants", placements = emptyList(),
            )
            "exploration" in hand -> "exploration" to Targets(option = "play", card = "exploration")
            "druid" in hand && hand.size > 1 -> "druid" to Targets(option = "play", card = "druid")
            "warlord" in hand -> {
                val terr = st.territories.first { it.present(p) }.id
                "warlord" to Targets(option = "play", card = "warlord", territory = terr)
            }
            "new_alliance" in hand -> {
                val terr = st.territories.first { it.present(p) }.id
                "new_alliance" to Targets(
                    option = "play", card = "new_alliance",
                    territory = terr,
                )
            }
            else -> error("No simple season card in hand: $hand")
        }
        var targets2 = targets
        if (card == "new_alliance") targets2 = targets.copy(option = "play")

        st = TestDriver.answer(st, turn, targets2.copy(option = "play", card = card))
        st = TestDriver.declineWindows(st)
        st = answerAllCardDecisions(st)
        return TestDriver.declineWindows(st)
    }

    /** Answers any simple follow-up decision generically (first choice / minimal action). */
    private fun answerAnyCardDecision(state: com.larson.inis.core.model.GameState): com.larson.inis.core.model.GameState {
        val st = state
        val d = st.decisions.firstOrNull() ?: return st
        return when (d) {
            is PendingDecision.ChooseCard -> TestDriver.answer(st, d, Targets.card(d.cards.first()))
            is PendingDecision.ChooseTerritory ->
                TestDriver.answer(st, d, Targets.territory(d.choices.first()))
            is PendingDecision.ChoosePlayer ->
                TestDriver.answer(st, d, Targets.player(d.choices.first()))
            is PendingDecision.ChooseOption ->
                TestDriver.answer(st, d, Targets.option(d.options.first()))
            is PendingDecision.PlaceNewTerritory -> {
                val touched = BoardLayout.validPlacements(st).first().second
                TestDriver.answer(st, d, Targets(adjacency = touched.toList()))
            }
            is PendingDecision.Distribute ->
                TestDriver.answer(st, d, Targets(option = "decline"))
            else -> error("Unexpected decision $d")
        }
    }

    private fun answerAllCardDecisions(state: com.larson.inis.core.model.GameState): com.larson.inis.core.model.GameState {
        var st = state
        var guard = 0
        while (guard++ < 30) {
            st = TestDriver.declineWindows(st)
            val d = st.decisions.firstOrNull() ?: return st
            if (d is PendingDecision.SeasonTurn) return st
            st = answerAnyCardDecision(st)
        }
        return st
    }
}
