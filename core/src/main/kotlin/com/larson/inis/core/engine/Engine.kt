package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.PlayStage
import com.larson.inis.core.model.PlayedCard
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TriskelTrigger

/**
 * The rules engine: a pure function from (state, actor, action) to a new state.
 *
 * After applying a player input, [advance] runs all automatic consequences until the game
 * either finishes or waits on the next player decision. Priorities, highest first:
 * decisions > reaction windows > pending removals > pending tolls > play stack >
 * clash machine > queued clashes > phase progression.
 */
object Engine {

    fun apply(state: GameState, actor: PlayerId, action: GameAction): GameState {
        val st = when (action) {
            is GameAction.Join -> Setup.join(state, action.name, action.deviceId)
            is GameAction.Leave -> {
                require2(state.phase == Phase.LOBBY) { "Game already started" }
                state.copy(players = state.players.filterIndexed { i, _ -> i != action.player })
            }
            is GameAction.SetColor -> Setup.setColor(state, actor, action.color)
            is GameAction.StartGame -> {
                require2(actor == 0) { "Only the host can start the game" }
                Setup.start(state)
            }
            is GameAction.PlayMoor -> playMoor(state, actor, action.opponent)
            is GameAction.Answer -> applyAnswer(state, actor, action)
            is GameAction.WindowTimeout -> applyWindowTimeout(state)
        }
        return advance(st)
    }

    /**
     * The 45-second anonymous reaction window (Geis) elapsed: decline every pending offer
     * at once. Any seat's client may submit this; a stale timeout (the window already
     * resolved) is a harmless no-op so racing clients never surface an error.
     */
    private fun applyWindowTimeout(state: GameState): GameState {
        Windows.activeAnonymousWindow(state) ?: return state
        return state.copy(
            decisions = emptyList(),
            windowQueue = state.windowQueue.drop(1),
        ).log("The reaction window closes.")
    }

    // ------------------------------------------------------------------ Answers

    private fun applyAnswer(state: GameState, actor: PlayerId, action: GameAction.Answer): GameState {
        val decision = state.decision(action.decisionId)
            ?: throw IllegalActionException("That decision is no longer pending")
        require2(decision.player == actor) { "Not your decision" }
        val t = action.targets

        return when (decision) {
            is PendingDecision.ChooseCapital -> {
                require2(t.territory in decision.choices) { "Invalid Capital choice" }
                Setup.applyCapitalChoice(state.copy(decisions = emptyList()), t.territory!!)
            }

            is PendingDecision.PlaceInitialClan -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                var st = state.copy(decisions = emptyList()).placeClans(actor, terr, 1)
                st = st.log(
                    "${st.playerName(actor)} settles a clan in ${st.territory(terr).tile.displayName}.",
                )
                Setup.nextInitialClanDecision(st)
            }

            is PendingDecision.DraftPick ->
                AssemblyPhase.applyDraftPick(state, actor, t.cards ?: emptyList())

            is PendingDecision.SeasonTurn ->
                SeasonPhase.applyTurn(state, actor, t, decision.mustPlaySeasonCard)

            is PendingDecision.PlaceTwoClans ->
                SeasonPhase.applyPlaceTwoClans(state, actor, t)

            is PendingDecision.TriskelWindow -> applyTriskelAnswer(state, actor, decision, t)

            is PendingDecision.CitadelOption -> ClashResolver.applyCitadelChoice(state, actor, t)
            is PendingDecision.Maneuver -> {
                if (t.option == "propose_end") {
                    require2(decision.canProposeEnd) { "You must perform a maneuver" }
                }
                ClashResolver.applyManeuver(state, actor, t)
            }
            is PendingDecision.AttackResponse -> ClashResolver.applyAttackResponse(state, actor, t)
            is PendingDecision.EndClashVote -> ClashResolver.applyEndVote(state, actor, t)
            is PendingDecision.ChooseNextClash ->
                ClashResolver.applyChooseNextClash(state, t)
            is PendingDecision.CauldronReturn -> ClashResolver.applyCauldronReturn(state, actor, t)

            is PendingDecision.ChooseOption ->
                if (decision.purpose == PendingDecision.Purpose.DAGDAS_CLUB_ATTACK) {
                    ClashResolver.applyClubChoice(state.copy(decisions = emptyList()), t)
                } else {
                    CardEffects.applyCardDecision(state, decision, actor, t)
                }

            is PendingDecision.ChooseCard,
            is PendingDecision.ChooseTerritory,
            is PendingDecision.ChoosePlayer,
            is PendingDecision.Distribute,
            is PendingDecision.PlaceNewTerritory,
            -> CardEffects.applyCardDecision(state, decision, actor, t)
        }
    }

    // ----------------------------------------------------------------- Triskel

    private fun applyTriskelAnswer(
        state: GameState,
        p: PlayerId,
        decision: PendingDecision.TriskelWindow,
        t: Targets,
    ): GameState {
        val window = state.windowQueue.firstOrNull()
            ?: throw IllegalActionException("Reaction window is gone")

        if (t.option == "decline") {
            if (Windows.isAnonymous(window)) {
                // Anonymous window: only this player's simultaneous offer is withdrawn;
                // the window stays open for everyone else until they answer or time out.
                val remaining = state.decisions.filter { it.id != decision.id }
                return if (remaining.isEmpty()) {
                    state.copy(decisions = emptyList(), windowQueue = state.windowQueue.drop(1))
                } else {
                    state.copy(
                        decisions = remaining,
                        windowQueue = listOf(window.copy(offer = window.offer.filter { it != p })) +
                            state.windowQueue.drop(1),
                    )
                }
            }
            // Move past this player in the head window's offer list.
            return state.copy(
                decisions = emptyList(),
                windowQueue = listOf(window.copy(offer = window.offer.drop(1))) +
                    state.windowQueue.drop(1),
            )
        }

        var st = state.copy(decisions = emptyList())

        require2(t.option == "play") { "Answer 'play' or 'decline'" }
        val card = t.card ?: throw IllegalActionException("Choose a card to play")
        require2(card in Windows.playableReactions(st, p, window)) { "Cannot play that now" }

        // Triskel effects gather their targets through follow-up decisions.
        st = st.takeFromHand(p, card)
        st = st.log("${st.playerName(p)} reacts with ${CardDefs[card].name}.", card)

        // The played reaction replaces the head window; the window is re-offered after
        // the card resolves ("one or more Triskel cards can respond to the same action").
        st = st.copy(
            windowQueue = st.windowQueue.drop(1),
            playStack = st.playStack + PlayedCard(
                card = card, player = p, targets = t,
                stage = PlayStage.DECLARED,
                triskelTrigger = window.trigger,
                aboutCard = window.aboutCard,
                aboutPlayer = window.aboutPlayer,
                aboutTerritory = window.territory,
                fromWindow = window,
            ),
        )

        // Cancel windows for the reaction itself.
        val cancelTrigger = if (CardDefs[card].type == CardType.ACTION) {
            TriskelTrigger.ACTION_DECLARED
        } else {
            TriskelTrigger.EPIC_OR_ADVANTAGE_DECLARED
        }
        return st.copy(
            windowQueue = listOf(
                QueuedWindow(
                    cancelTrigger,
                    st.offerOrder(st.nextPlayer(p)) { it != p },
                    aboutCard = card, aboutPlayer = p,
                ),
            ) + st.windowQueue,
        )
    }

    // -------------------------------------------------------------------- Moor

    /** Moor advantage: "At any time: look at the Epic Tale cards in 1 opponent's hand." */
    private fun playMoor(state: GameState, p: PlayerId, opponent: PlayerId): GameState {
        require2(state.phase == Phase.SEASON || state.phase == Phase.ASSEMBLY) {
            "The Moor can only be used during play"
        }
        require2("adv_moor" in state.player(p).advantageHand) { "You do not hold the Moor" }
        require2(opponent != p && opponent < state.playerCount) { "Choose an opponent" }
        // Resolved instantly (kept out of the reaction stack for simplicity); the client
        // shows the opponent's Epic Tale hand to this player only.
        var st = state.takeFromHand(p, "adv_moor").discardCard("adv_moor")
        return st.log("${st.playerName(p)} peers into ${st.playerName(opponent)}'s Epic Tales (Moor).", "adv_moor")
    }

    // ----------------------------------------------------------------- Advance

    fun advance(start: GameState): GameState {
        var st = start
        var guard = 0
        while (true) {
            require(guard++ < 10_000) { "Engine advance loop did not settle" }

            if (st.winner != null || st.phase == Phase.LOBBY || st.phase == Phase.FINISHED) return st
            if (st.decisions.isNotEmpty()) return st

            if (st.windowQueue.isNotEmpty()) {
                st = Windows.offerNext(st)
                continue
            }

            // The play stack outranks removals: a reaction card played against a pending
            // removal (Diarmuid, Dagda's Club/Cauldron) must resolve before the removal
            // finalizes. Wrap-ups in turn wait for removals/tolls/clashes (fall-through).
            if (st.playStack.isNotEmpty()) {
                val next = processStack(st)
                if (next != null) {
                    st = next
                    continue
                }
            }

            if (st.pendingRemovals.isNotEmpty()) {
                st = processRemovalHead(st)
                continue
            }

            if (st.pendingTolls.isNotEmpty()) {
                st = processTollHead(st)
                continue
            }

            if (st.clash != null) {
                val before = st
                st = ClashResolver.advance(st)
                if (st === before && st.decisions.isEmpty()) {
                    // Clash machine settled without output; avoid a livelock.
                    return st
                }
                continue
            }

            if (st.pendingClashes.isNotEmpty()) {
                st = ClashResolver.startNext(st)
                continue
            }

            if (st.phase == Phase.ASSEMBLY) {
                when (st.assemblyStep) {
                    1 -> {
                        st = AssemblyPhase.coreSteps(st)
                        continue
                    }
                    2 -> {
                        st = AssemblyPhase.dealAndDraft(st)
                        continue
                    }
                    else -> return st
                }
            }

            if (st.phase == Phase.SEASON && st.turnEndStage > 0) {
                st = SeasonPhase.processTurnEnd(st)
                continue
            }

            return st
        }
    }

    // -------------------------------------------------------------- Removals

    /**
     * Removal head: first offer the owner's reaction window once, then finalize (the clan
     * goes to the reserve, or onto an active Dagda's Cauldron during a clash).
     */
    private fun processRemovalHead(state: GameState): GameState {
        var st = state
        val removal = st.pendingRemovals.first()

        // Nothing left to remove (e.g. the clan already moved away).
        if (st.territory(removal.territory).clansOf(removal.player) == 0) {
            return st.copy(pendingRemovals = st.pendingRemovals.drop(1))
        }

        // Auto-route to an active Cauldron (no window needed: it catches all further
        // removals in this clash).
        val clash = st.clash
        val cauldronActive = clash != null && clash.territory == removal.territory &&
            (clash.cauldron[removal.player] ?: 0) > 0

        if (!cauldronActive) {
            val window = QueuedWindow(
                TriskelTrigger.YOUR_CLAN_REMOVED,
                listOf(removal.player),
                aboutPlayer = removal.player,
                territory = removal.territory,
            )
            if (Windows.playableReactions(st, removal.player, window).isNotEmpty()) {
                // Offer exactly once per removal: mark by checking a sentinel — the window
                // system re-runs this head after the window drains, so only queue if no
                // window for this removal is in flight.
                val alreadyOffered = st.windowQueue.any {
                    it.trigger == TriskelTrigger.YOUR_CLAN_REMOVED &&
                        it.aboutPlayer == removal.player && it.territory == removal.territory
                }
                if (!alreadyOffered && !removalOffered(st, removal)) {
                    return markRemovalOffered(st, removal).queueWindow(window)
                }
            }
        }

        return finalizeRemoval(st)
    }

    /**
     * "Offered" bookkeeping: we tag the head removal by flipping its cause to
     * "cause*" once its reaction window has been queued.
     */
    private fun removalOffered(state: GameState, removal: com.larson.inis.core.model.PendingRemoval) =
        removal.cause.endsWith("*")

    private fun markRemovalOffered(
        state: GameState,
        removal: com.larson.inis.core.model.PendingRemoval,
    ): GameState = state.copy(
        pendingRemovals = listOf(removal.copy(cause = removal.cause + "*")) +
            state.pendingRemovals.drop(1),
    )

    private fun finalizeRemoval(state: GameState): GameState {
        var st = state
        val removal = st.pendingRemovals.first()
        val cause = removal.cause.removeSuffix("*")
        st = st.copy(pendingRemovals = st.pendingRemovals.drop(1))

        val p = removal.player
        val clash = st.clash
        val toCauldron = clash != null && clash.territory == removal.territory &&
            (clash.cauldron[p] ?: 0) > 0

        st = st.updateTerritory(removal.territory) {
            it.copy(clans = (it.clans + (p to it.clansOf(p) - 1)).filterValues { v -> v > 0 })
        }
        st = if (toCauldron) {
            st.copy(
                clash = clash!!.copy(cauldron = clash.cauldron + (p to clash.cauldron.getValue(p) + 1)),
            ).log("Dagda's Cauldron catches another of ${st.playerName(p)}'s clans.")
        } else {
            st.updatePlayer(p) { it.copy(reserve = it.reserve + 1) }
                .log("${st.playerName(p)} loses a clan in ${st.territory(removal.territory).tile.displayName}.")
        }

        // Track opposing removals for Bard's "after your maneuver removes clans" window.
        if (clash != null && (cause == "attack" || cause == "maneuver") &&
            clash.current != null && p != clash.current
        ) {
            st = st.copy(
                clash = st.clash?.copy(maneuverRemovals = (st.clash?.maneuverRemovals ?: 0) + 1),
            )
        }
        return st
    }

    // ------------------------------------------------------------------ Tolls

    private fun processTollHead(state: GameState): GameState {
        var st = state
        val toll = st.pendingTolls.first()
        val hasClans = st.territory(toll.territory).clansOf(toll.player) > 0
        val hand = st.player(toll.player).actionHand

        if (!hasClans && hand.isEmpty()) {
            return st.copy(pendingTolls = st.pendingTolls.drop(1))
        }
        if (hand.isEmpty()) {
            // No Action cards: the clan is lost.
            return st.copy(
                pendingTolls = st.pendingTolls.drop(1),
                pendingRemovals = st.pendingRemovals +
                    com.larson.inis.core.model.PendingRemoval(toll.player, toll.territory, "toll"),
            )
        }
        if (!hasClans) {
            // Only the discard option remains.
            val (id, st2) = st.copy(pendingTolls = st.pendingTolls.drop(1)).allocDecisionId()
            return st2.copy(
                decisions = listOf(
                    PendingDecision.ChooseCard(
                        id = id, player = toll.player,
                        prompt = "Mountains: choose the Action card to discard as toll.",
                        purpose = PendingDecision.Purpose.MOUNTAINS_TOLL_DISCARD,
                        cards = hand,
                    ),
                ),
            )
        }
        val (id, st2) = st.allocDecisionId()
        return st2.copy(
            decisions = listOf(
                PendingDecision.ChooseOption(
                    id = id, player = toll.player,
                    prompt = "The Mountains demand a toll: discard an Action card or lose one " +
                        "of the clans there.",
                    purpose = PendingDecision.Purpose.MOUNTAINS_TOLL,
                    options = listOf("discard", "lose_clan"),
                ),
            ),
        )
    }

    // ------------------------------------------------------------- Play stack

    /** Processes the top of the play stack; null = blocked (season card awaiting clashes). */
    private fun processStack(state: GameState): GameState? {
        var st = state
        val top = st.playStack.last()

        if (top.stage == PlayStage.DECLARED) {
            if (top.canceled) return finalizeCard(st, top)
            // Resolve now.
            st = st.copy(
                playStack = st.playStack.dropLast(1) + top.copy(stage = PlayStage.RESOLVED),
            )
            return CardEffects.resolve(st, top)
        }

        // RESOLVED: wrap-up waits until the card's own consequences have drained —
        // removals/tolls for any card, plus clashes for Season plays ("after you play a
        // Season card" fires only once its clashes are fully resolved).
        if (st.pendingRemovals.isNotEmpty() || st.pendingTolls.isNotEmpty()) return null
        if (top.isSeasonPlay && (st.clash != null || st.pendingClashes.isNotEmpty())) return null
        return finalizeCard(st, top)
    }

    private fun finalizeCard(state: GameState, top: PlayedCard): GameState {
        var st = state.copy(playStack = state.playStack.dropLast(1))
        val def = CardDefs[top.card]

        // Post windows (only for cards that actually resolved).
        if (!top.canceled) {
            when (def.type) {
                CardType.ACTION -> st = st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.ACTION_RESOLVED,
                        st.offerOrder(st.nextPlayer(top.player)),
                        aboutCard = top.card, aboutPlayer = top.player,
                    ),
                )
                CardType.EPIC -> st = st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.AFTER_YOUR_EPIC_CARD,
                        listOf(top.player),
                        aboutCard = top.card, aboutPlayer = top.player,
                    ),
                )
                CardType.ADVANTAGE -> Unit
            }
        }

        // Discard (unless redirected somewhere else by an effect).
        if (!top.redirected) st = st.discardCard(top.card)

        // Re-offer the window this reaction came from — except removal windows, which
        // are per-removal (one reaction per removed clan).
        top.fromWindow?.let {
            if (it.trigger != TriskelTrigger.YOUR_CLAN_REMOVED) st = st.queueWindow(it)
        }

        // Season-turn wrap-up.
        if (top.isSeasonPlay) {
            if (!top.canceled) {
                st = st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.AFTER_YOUR_SEASON_CARD,
                        listOf(top.player),
                        aboutCard = top.card, aboutPlayer = top.player,
                    ),
                )
            }
            st = st.copy(turnEndStage = 1)
        }
        return st
    }
}
