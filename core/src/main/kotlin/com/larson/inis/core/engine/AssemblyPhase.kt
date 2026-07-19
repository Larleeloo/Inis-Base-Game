package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AdvLoc
import com.larson.inis.core.model.AdvantageState
import com.larson.inis.core.model.DraftState
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.PendingRemoval
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.TriskelTrigger

object AssemblyPhase {

    /** Starts a new round's Assembly. */
    fun begin(state: GameState): GameState {
        // All Action cards are gathered back into the deck for the new round.
        var st = state.copy(
            phase = Phase.ASSEMBLY,
            round = state.round + 1,
            assemblyStep = 1,
            cathbadPlayer = null,
            draft = null,
            setAsideAction = null,
            actionDeck = CardDefs.actionDeck(state.playerCount),
            actionDiscard = emptyList(),
            turnEndStage = 0,
            nextTurnOverride = null,
            consecutivePasses = 0,
        )
        st = st.log("— Round ${st.round}: the Assembly gathers —")
        // CathBad's Word window ("at the start of the Assembly phase").
        return st.queueWindow(
            QueuedWindow(TriskelTrigger.ASSEMBLY_START, st.offerOrder(st.brenn)),
        )
    }

    /** Steps 1-4: Brenn, victory check, Advantage cards, Flock of Crows (+ Gates effect). */
    fun coreSteps(state: GameState): GameState {
        var st = state.copy(assemblyStep = 2)

        // 1. Assign Brenn: the Capital's chieftain (unchanged if the Capital has none).
        st.capital?.chieftain?.let { chief ->
            if (chief != st.brenn) {
                st = st.copy(brenn = chief).log("${st.playerName(chief)} becomes the Brenn.")
            }
        }

        // 2. Check for victory among Pretenders.
        val pretenders = st.players.indices.filter { st.player(it).hasPretender }
        if (pretenders.isNotEmpty()) {
            val met = pretenders.associateWith { st.victoryConditionsMet(it) }
            val best = met.values.max()
            val leaders = met.filterValues { it == best && it >= 1 }.keys
            when {
                leaders.size == 1 -> {
                    val w = leaders.first()
                    return st.copy(phase = Phase.FINISHED, winner = w, decisions = emptyList())
                        .log("${st.playerName(w)} fulfills $best victory condition(s) and is crowned Ard-Rí!")
                }
                leaders.size > 1 && st.brenn in leaders -> {
                    return st.copy(phase = Phase.FINISHED, winner = st.brenn, decisions = emptyList())
                        .log("Tie between ${leaders.joinToString { st.playerName(it) }} — the Brenn, ${st.playerName(st.brenn)}, is crowned Ard-Rí!")
                }
                leaders.size > 1 ->
                    st = st.log("Tie between ${leaders.joinToString { st.playerName(it) }} with no Brenn among them: no High King is elected.")
                else ->
                    st = st.log("No pretender fulfills a victory condition.")
            }
            // Return all Pretender tokens.
            for (p in pretenders) st = st.updatePlayer(p) { it.copy(hasPretender = false) }
            st = st.copy(pretenderSupply = 4)
        }

        // 3. Chieftains take Advantage cards. Played cards first return to the table.
        var advantage = st.advantage.mapValues { (_, a) ->
            if (a.loc == AdvLoc.PLAYED_THIS_ROUND) AdvantageState(AdvLoc.ON_TABLE) else a
        }
        st = st.copy(advantage = advantage)
        for (t in st.territories) {
            val cardId = t.tile.advantageCardId
            val a = st.advantage.getValue(cardId)
            val chief = t.chieftain
            when {
                chief != null && a.loc == AdvLoc.ON_TABLE -> {
                    st = st.copy(
                        advantage = st.advantage + (cardId to AdvantageState(AdvLoc.IN_HAND, chief)),
                    ).addToHand(chief, cardId)
                }
                // A holder who is no longer chieftain returns it (normally handled at
                // Season end; kept for safety).
                a.loc == AdvLoc.IN_HAND && a.holder != null && chief != a.holder -> {
                    st = st.takeFromHand(a.holder, cardId).copy(
                        advantage = st.advantage + (cardId to AdvantageState(AdvLoc.ON_TABLE)),
                    )
                    if (chief != null) {
                        st = st.copy(
                            advantage = st.advantage + (cardId to AdvantageState(AdvLoc.IN_HAND, chief)),
                        ).addToHand(chief, cardId)
                    }
                }
            }
        }

        // 4. Flip the Flock of Crows.
        val (face, st2) = st.withRandom { rng -> rng.nextBoolean() }
        st = st2
        val changed = face != st.clockwise
        st = st.copy(clockwise = face)
        st = st.log(
            "The Flock of Crows lands: turn order is ${if (face) "clockwise" else "counterclockwise"}" +
                if (changed) " — the direction changed!" else ".",
        )
        if (changed) st = gatesOfTirNaNog(st)

        return st
    }

    /**
     * Gates of Tír Na Nóg tile effect: "If the turn direction changes, each player present
     * in this territory loses 1 of his clans from this territory and draws 1 Epic Tale card."
     * Also fired by The Morrigan's flip during the Season.
     */
    fun gatesOfTirNaNog(state: GameState): GameState {
        var st = state
        val gates = st.territories.firstOrNull { it.tile.hasTurnDirectionEffect } ?: return st
        val present = st.turnOrder(st.brenn).filter { gates.present(it) }
        if (present.isEmpty()) return st
        st = st.log("The Gates of Tír Na Nóg stir as the crows change course.")
        for (p in present) {
            st = st.copy(pendingRemovals = st.pendingRemovals + PendingRemoval(p, gates.id, "gates"))
            val (drawn, st2) = st.drawEpic(p)
            st = st2
            // Gates Advantage: "when resolving the Gates' territory effect: draw 1 more…"
            st = st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.GATES_EFFECT, listOf(p),
                    aboutCard = drawn, aboutPlayer = p, territory = gates.id,
                ),
            )
        }
        return st
    }

    /** Step 5: shuffle Action cards, set one aside, deal, and open the draft. */
    fun dealAndDraft(state: GameState): GameState {
        var st = state.copy(assemblyStep = 3)

        // The pool is the deck as prepared at Assembly start (already missing the
        // set-aside if CathBad's Word chose one).
        var pool = st.actionDeck
        if (st.setAsideAction == null) {
            val (aside, st2) = st.withRandom { rng -> pool.random(rng) }
            st = st2.copy(setAsideAction = aside)
            pool = pool - aside
        }

        val (shuffled, st3) = st.withRandom { rng -> pool.shuffled(rng) }
        st = st3

        return if (st.playerCount == 2) {
            // 2p: deal 3 each now; the other 6 stay in the deck for the second batch.
            val packs = mapOf(0 to shuffled.take(3), 1 to shuffled.drop(3).take(3))
            st = st.copy(
                actionDeck = shuffled.drop(6),
                draft = DraftState(stage = 0, batch = 0, packs = packs),
            )
            issueDraftDecisions(st)
        } else {
            val n = st.playerCount
            val packs = (0 until n).associateWith { i -> shuffled.subList(i * 4, i * 4 + 4).toList() }
            st = st.copy(actionDeck = emptyList(), draft = DraftState(stage = 0, packs = packs))
            issueDraftDecisions(st)
        }
    }

    /** One simultaneous DraftPick decision per player still to pick this stage. */
    fun issueDraftDecisions(state: GameState): GameState {
        var st = state
        val draft = st.draft ?: return st
        val picks = draft.stage + 1
        val decisions = st.decisions.toMutableList()
        for ((p, pack) in draft.packs.entries.sortedBy { it.key }) {
            if (draft.picked.containsKey(p)) continue
            val (id, st2) = st.allocDecisionId()
            st = st2
            decisions += PendingDecision.DraftPick(
                id = id, player = p,
                prompt = "Draft: keep $picks card${if (picks > 1) "s" else ""} and pass the rest " +
                    "(${pack.size} in the pack)." +
                    if (draft.batch == 1) " Your first three drafted cards are in your hand below." else "",
                pack = pack, picks = picks,
            )
        }
        return st.copy(decisions = decisions)
    }

    /** Applies one player's draft picks; advances the draft when everyone has picked. */
    fun applyDraftPick(state: GameState, p: PlayerId, kept: List<String>): GameState {
        var st = state
        val draft = st.draft ?: throw IllegalActionException("No draft in progress")
        val pack = draft.packs[p] ?: throw IllegalActionException("No pack for player $p")
        val picks = draft.stage + 1
        require2(kept.size == picks) { "Must keep exactly $picks card(s)" }
        require2(kept.toSet().size == kept.size && kept.all { it in pack }) { "Invalid picks" }

        var d = draft.copy(picked = draft.picked + (p to kept))
        st = st.copy(
            draft = d,
            decisions = st.decisions.filterNot { it is PendingDecision.DraftPick && it.player == p },
        )
        if (d.picked.size < st.playerCount) return st

        // Everyone picked: pass the remainders along the crows' direction.
        val remainders = d.packs.mapValues { (pl, cards) -> cards - d.picked.getValue(pl).toSet() }
        val lastStage = if (st.playerCount == 2) 1 else 2

        if (d.stage == lastStage) {
            // Final stage: hand = kept cards + the pack passed to you. In the 2-player
            // double draft the first deal's three cards go straight to the hand, so they
            // stay visible while the second deal is drafted. (`banked` is only read here
            // for saves made before that change.)
            for (p2 in 0 until st.playerCount) {
                val passedFrom = passer(st, p2)
                val cards = (d.banked[p2] ?: emptyList()) +
                    d.picked.getValue(p2) + remainders.getValue(passedFrom)
                for (c in cards) st = st.addToHand(p2, c)
            }
            return if (st.playerCount == 2 && d.batch == 0) {
                // Second batch of three.
                val deck = st.actionDeck
                val packs = mapOf(0 to deck.take(3), 1 to deck.drop(3).take(3))
                st = st.copy(
                    actionDeck = emptyList(),
                    draft = DraftState(stage = 0, batch = 1, packs = packs),
                )
                issueDraftDecisions(st)
            } else {
                finishDraft(st)
            }
        }

        // Next stage: everyone considers their kept cards plus the pack they receive.
        val packs = (0 until st.playerCount).associateWith { p2 ->
            d.picked.getValue(p2) + remainders.getValue(passer(st, p2))
        }
        d = d.copy(stage = d.stage + 1, packs = packs, picked = emptyMap())
        st = st.copy(draft = d)
        return issueDraftDecisions(st)
    }

    /** The player who passes their remainder TO [p] (inverse of the crows' direction). */
    private fun passer(state: GameState, p: PlayerId): PlayerId {
        val n = state.playerCount
        return if (state.clockwise) (p - 1 + n) % n else (p + 1) % n
    }

    /** Draft over: CathBad's Word end-of-assembly swap, then the Season begins. */
    private fun finishDraft(state: GameState): GameState {
        var st = state.copy(draft = null, assemblyStep = 4)
        val cathbad = st.cathbadPlayer
        if (cathbad != null && st.setAsideAction != null) {
            val aside = st.setAsideAction!!
            st = st.addToHand(cathbad, aside).copy(setAsideAction = null)
            st = st.log("${st.playerName(cathbad)} claims the set-aside card (CathBad's Word).")
            val (id, st2) = st.allocDecisionId()
            return st2.copy(
                decisions = listOf(
                    PendingDecision.ChooseCard(
                        id = id, player = cathbad,
                        prompt = "CathBad's Word: choose an Action card from your hand to set aside.",
                        purpose = PendingDecision.Purpose.CATHBAD_SWAP,
                        cards = st2.player(cathbad).actionHand,
                    ),
                ),
            )
        }
        return SeasonPhase.begin(st)
    }
}
