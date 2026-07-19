package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AdvLoc
import com.larson.inis.core.model.AdvantageState
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.PlayStage
import com.larson.inis.core.model.PlayedCard
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TriskelTrigger

object SeasonPhase {

    fun begin(state: GameState): GameState {
        var st = state.copy(
            phase = Phase.SEASON,
            assemblyStep = 0,
            turnPlayer = state.brenn,
            consecutivePasses = 0,
            awaitingFirstSeasonCard = true,
            turnEndStage = 0,
            nextTurnOverride = null,
        )
        st = st.log("The Season begins. ${st.playerName(st.brenn)} (Brenn) opens.")
        return issueTurnDecision(st)
    }

    /** Issues the SeasonTurn decision for the current player (handling the no-clans rule). */
    fun issueTurnDecision(state: GameState): GameState {
        var st = state
        val p = st.turnPlayer

        // "No clans in any territories": discard a Deed if held, then place two clans.
        if (st.territories.none { it.present(p) }) {
            if (st.player(p).deeds > 0) {
                st = st.updatePlayer(p) { it.copy(deeds = it.deeds - 1) }
                    .copy(deedSupply = st.deedSupply + 1)
                    .log("${st.playerName(p)} has no clans left and forfeits a Deed.")
            }
            val (id, st2) = st.allocDecisionId()
            return st2.copy(
                decisions = listOf(
                    PendingDecision.PlaceTwoClans(
                        id = id, player = p,
                        prompt = "You have no clans on the island: place two clans in any territories.",
                    ),
                ),
            )
        }
        return issueMainTurn(st)
    }

    private fun issueMainTurn(state: GameState): GameState {
        val p = state.turnPlayer
        val mustPlay = state.awaitingFirstSeasonCard && p == state.brenn &&
            hasPlayableSeasonCard(state, p)
        val canPretender = !state.player(p).hasPretender &&
            state.pretenderSupply > 0 &&
            state.victoryConditionsMet(p) >= 1
        val (id, st) = state.allocDecisionId()
        return st.copy(
            decisions = listOf(
                PendingDecision.SeasonTurn(
                    id = id, player = p,
                    prompt = if (mustPlay) {
                        "As Brenn you must open the Season by playing a Season card."
                    } else {
                        "Your turn: play a Season card, pass, or take a Pretender token."
                    },
                    canTakePretender = canPretender,
                    mustPlaySeasonCard = mustPlay,
                ),
            ),
        )
    }

    private fun hasPlayableSeasonCard(state: GameState, p: PlayerId): Boolean {
        val ps = state.player(p)
        return (ps.actionHand + ps.advantageHand + ps.epicHand).any { CardDefs[it].hasSeason }
    }

    /** Applies the PlaceTwoClans answer, then gives the player their normal turn. */
    fun applyPlaceTwoClans(state: GameState, p: PlayerId, targets: Targets): GameState {
        val placements = targets.placements ?: emptyList()
        val total = placements.sumOf { it.count }
        val expected = minOf(2, state.player(p).reserve)
        require2(total == expected) { "Place exactly $expected clan(s)" }
        var st = state
        for (pl in placements) st = st.placeClans(p, pl.territory, pl.count)
        st = st.log("${st.playerName(p)} returns to the island with $total clan(s).")
        return issueMainTurn(st.copy(decisions = emptyList()))
    }

    /** Applies the SeasonTurn answer: option "pass", "pretender" or "play". */
    fun applyTurn(state: GameState, p: PlayerId, targets: Targets, mustPlay: Boolean): GameState {
        var st = state.copy(decisions = emptyList())
        return when (targets.option) {
            "pass" -> {
                require2(!mustPlay) { "The Brenn must play a Season card first" }
                st = st.copy(consecutivePasses = st.consecutivePasses + 1, turnEndStage = 1)
                st.log("${st.playerName(p)} passes.")
            }

            "pretender" -> {
                require2(!st.player(p).hasPretender) { "Already a pretender" }
                require2(st.pretenderSupply > 0) { "No Pretender tokens left" }
                require2(st.victoryConditionsMet(p) >= 1) { "You meet no victory condition" }
                st = st.updatePlayer(p) { it.copy(hasPretender = true) }
                    .copy(
                        pretenderSupply = st.pretenderSupply - 1,
                        consecutivePasses = 0,
                        turnEndStage = 1,
                    )
                st.log("${st.playerName(p)} takes a Pretender token!")
            }

            "play" -> {
                val card = targets.card ?: throw IllegalActionException("No card given")
                playSeasonCard(st, p, card, targets)
            }

            else -> throw IllegalActionException("Unknown turn option '${targets.option}'")
        }
    }

    /**
     * Declares a Season-timing card with its full targets. Cancel windows (Geis for Action
     * cards, The Dagda for Epic/Advantage cards) open before anything resolves.
     */
    private fun playSeasonCard(state: GameState, p: PlayerId, card: String, targets: Targets): GameState {
        val def = CardDefs[card]
        val ps = state.player(p)
        require2(card in ps.hand(def.type)) { "Card not in hand" }
        require2(def.hasSeason) { "${def.name} has no Season effect" }
        if (card == "druid") {
            require2(ps.actionHand.size > 1) { "The Druid cannot be your last Action card" }
        }
        CardEffects.validateDeclaration(state, p, card, targets)

        var st = state.takeFromHand(p, card).copy(
            consecutivePasses = 0,
            awaitingFirstSeasonCard = false,
        )
        st = st.log("${st.playerName(p)} plays ${def.name}.", card)
        st = st.copy(
            playStack = st.playStack + PlayedCard(
                card = card, player = p, targets = targets,
                stage = PlayStage.DECLARED, isSeasonPlay = true,
            ),
        )
        return when (def.type) {
            CardType.ACTION -> st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.ACTION_DECLARED,
                    st.offerOrder(st.nextPlayer(p)) { it != p },
                    aboutCard = card, aboutPlayer = p,
                ),
            )
            else -> st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.EPIC_OR_ADVANTAGE_DECLARED,
                    st.offerOrder(st.nextPlayer(p)) { it != p },
                    aboutCard = card, aboutPlayer = p,
                ),
            )
        }
    }

    /**
     * Turn teardown, called from the advance loop once every stack has drained:
     * stage 1 → queue Oengus's Ploy windows; stage 2 → move to the next turn or end the
     * Season.
     */
    fun processTurnEnd(state: GameState): GameState {
        var st = state
        when (st.turnEndStage) {
            1 -> {
                st = st.copy(turnEndStage = 2)
                return st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.TURN_END,
                        st.offerOrder(st.nextPlayer(st.turnPlayer)),
                        aboutPlayer = st.turnPlayer,
                    ),
                )
            }
            2 -> {
                st = st.copy(turnEndStage = 0)
                val override = st.nextTurnOverride
                if (override != null) {
                    st = st.copy(
                        nextTurnOverride = null,
                        turnPlayer = override,
                        consecutivePasses = minOf(st.consecutivePasses, st.playerCount - 1),
                    )
                    return issueTurnDecision(st)
                }
                if (st.consecutivePasses >= st.playerCount) return endSeason(st)
                st = st.copy(turnPlayer = st.nextPlayer(st.turnPlayer))
                return issueTurnDecision(st)
            }
        }
        return st
    }

    /** All players passed consecutively: clean up and open the next round's Assembly. */
    private fun endSeason(state: GameState): GameState {
        var st = state.log("All players pass — the Season ends.")

        // Discard every Action card from hands.
        for (p in st.players.indices) {
            for (card in st.player(p).actionHand.toList()) {
                st = st.discardFromHand(p, card)
            }
        }

        // Advantage cards return to the table if the holder is no longer that
        // territory's chieftain (kept otherwise).
        for (p in st.players.indices) {
            for (card in st.player(p).advantageHand.toList()) {
                val def = CardDefs[card]
                val territory = st.territories.firstOrNull { it.tile == def.tile }
                if (territory == null || territory.chieftain != p) {
                    st = st.takeFromHand(p, card).copy(
                        advantage = st.advantage + (card to AdvantageState(AdvLoc.ON_TABLE)),
                    )
                }
            }
        }

        // Festival marker comes off.
        if (st.festivalTerritory != null) st = st.copy(festivalTerritory = null)

        return AssemblyPhase.begin(st)
    }
}
