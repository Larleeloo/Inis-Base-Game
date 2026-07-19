package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AttackContext
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.ClashState
import com.larson.inis.core.model.ClashStep
import com.larson.inis.core.model.EndProposal
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingClash
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.PendingRemoval
import com.larson.inis.core.model.PlayStage
import com.larson.inis.core.model.PlayedCard
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TileType
import com.larson.inis.core.model.TriskelTrigger

/**
 * The clash state machine. `advance` is called by the engine loop whenever a clash exists
 * and every higher-priority queue (decisions, windows, removals, tolls, play stack) has
 * drained; it inspects the [ClashState] and either issues the next decision or finishes
 * the clash.
 */
object ClashResolver {

    // ------------------------------------------------------------------- Start

    /** Starts the next queued clash (the engine already ensured exactly one candidate). */
    fun start(state: GameState, pending: PendingClash): GameState {
        var st = state.copy(
            pendingClashes = state.pendingClashes - pending,
            clash = ClashState(territory = pending.territory, instigator = pending.instigator),
        )
        val t = st.territory(pending.territory)
        st = st.log(
            "A clash breaks out in ${t.tile.displayName}! " +
                "${st.playerName(pending.instigator)} is the instigator.",
        )

        // Festival: the instigator immediately loses one clan (if possible).
        if (st.festivalTerritory == pending.territory && t.present(pending.instigator)) {
            st = st.log("The Festival is disturbed: the instigator loses a clan.")
            st = st.copy(
                pendingRemovals = st.pendingRemovals +
                    PendingRemoval(pending.instigator, pending.territory, "festival"),
            )
        }

        // Lug's Spear window ("at the start of a clash, before the Citadels step").
        st = st.queueWindow(
            QueuedWindow(
                TriskelTrigger.CLASH_START,
                st.offerOrder(pending.instigator),
                territory = pending.territory,
            ),
        )
        return st
    }

    // ----------------------------------------------------------------- Advance

    fun advance(state: GameState): GameState {
        var st = state
        val clash = st.clash ?: return st

        if (clash.ending) return advanceEnding(st)

        // Nobody exposed at all -> the clash ends (covers wipes and full withdrawals).
        if (clash.step == ClashStep.RESOLUTION && involved(st).isEmpty() && !clash.maneuverInProgress) {
            return beginEnding(st)
        }

        val attack = clash.attack
        if (attack != null) return advanceAttack(st, attack)

        if (clash.maneuverInProgress) return maneuverComplete(st)

        if (clash.endProposal != null) return advanceEndProposal(st)

        return when (clash.step) {
            ClashStep.CITADELS -> advanceCitadels(st)
            ClashStep.RESOLUTION -> advanceResolution(st)
        }
    }

    /** Players with at least one exposed clan. */
    fun involved(state: GameState): List<PlayerId> {
        val clash = state.clash ?: return emptyList()
        return state.turnOrder(clash.instigator).filter { Windows.exposed(state, it) > 0 }
    }

    // ---------------------------------------------------------------- Citadels

    private fun advanceCitadels(state: GameState): GameState {
        val clash = state.clash!!
        val t = state.territory(clash.territory)
        val free = t.shelterSlots - clash.sheltered.values.sum()

        val startFrom = clash.current ?: state.nextPlayer(clash.instigator)
        val candidate = if (free > 0) {
            state.turnOrder(startFrom).firstOrNull { p ->
                p != clash.instigator &&
                    p !in clash.citadelDeclined &&
                    Windows.exposed(state, p) > 0
            }
        } else {
            null
        }

        if (candidate == null) return citadelsEnd(state)

        val (id, st) = state.allocDecisionId()
        return st.copy(
            clash = clash.copy(current = candidate),
            decisions = listOf(
                PendingDecision.CitadelOption(
                    id = id, player = candidate,
                    prompt = "Citadels step in ${t.tile.displayName}: shelter one clan in a " +
                        "Citadel ($free free)?",
                    territory = t.id,
                    freeCitadels = free,
                ),
            ),
        )
    }

    fun applyCitadelChoice(state: GameState, p: PlayerId, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")
        when (targets.option) {
            "shelter" -> {
                require2(Windows.exposed(st, p) > 0) { "No exposed clan to shelter" }
                val t = st.territory(clash.territory)
                require2(t.shelterSlots - clash.sheltered.values.sum() > 0) { "No free Citadel" }
                st = st.copy(
                    clash = clash.copy(
                        sheltered = clash.sheltered + (p to (clash.sheltered[p] ?: 0) + 1),
                        citadelDeclined = emptyList(), // everyone may reconsider
                        current = st.nextPlayer(p),
                    ),
                )
                st = st.log("${st.playerName(p)} shelters a clan in a Citadel.")
            }
            "decline" -> {
                st = st.copy(
                    clash = clash.copy(
                        citadelDeclined = clash.citadelDeclined + p,
                        current = st.nextPlayer(p),
                    ),
                )
            }
            else -> throw IllegalActionException("Unknown citadel option")
        }
        return st
    }

    private fun citadelsEnd(state: GameState): GameState {
        val clash = state.clash!!
        var st = state.copy(
            clash = clash.copy(step = ClashStep.RESOLUTION, current = null, resolutionStarted = false),
        )
        // Battle Frenzy window ("at the end of the Citadels step").
        st = st.queueWindow(
            QueuedWindow(
                TriskelTrigger.CITADELS_END,
                st.offerOrder(clash.instigator),
                territory = clash.territory,
            ),
        )
        // Highlands advantage window ("when starting the resolution of a clash in the Highlands").
        if (st.territory(clash.territory).tile == TileType.HIGHLANDS) {
            st = st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.CLASH_RESOLUTION_START_HIGHLANDS,
                    st.offerOrder(clash.instigator),
                    territory = clash.territory,
                ),
            )
        }
        return st
    }

    // -------------------------------------------------------------- Resolution

    private fun advanceResolution(state: GameState): GameState {
        var st = state
        var clash = st.clash!!

        if (!clash.resolutionStarted) {
            val first = clash.nextChooser
                ?: st.turnOrder(clash.instigator).first { Windows.exposed(st, it) > 0 }
            clash = clash.copy(resolutionStarted = true, current = first, nextChooser = null)
            st = st.copy(clash = clash)
        }

        // Warlord (b): the post-maneuver window resolves after maneuverComplete already
        // lined up the natural next player, so the choice (which may be the Warlord
        // player themselves) must override `current` here.
        clash.nextChooser?.let { chosen ->
            clash = clash.copy(current = chosen, nextChooser = null)
            st = st.copy(clash = clash)
        }

        var chooser = clash.current
        if (chooser == null || Windows.exposed(st, chooser) == 0) {
            chooser = st.turnOrder(st.nextPlayer(chooser ?: clash.instigator))
                .firstOrNull { Windows.exposed(st, it) > 0 }
                ?: return beginEnding(st)
            clash = clash.copy(current = chooser)
            st = st.copy(clash = clash)
        }

        return issueManeuver(st, chooser)
    }

    private fun issueManeuver(state: GameState, chooser: PlayerId): GameState {
        val clash = state.clash!!
        val t = state.territory(clash.territory)
        val attackTargets = involved(state).filter { it != chooser }
        val canWithdraw = withdrawDestinations(state, chooser).isNotEmpty()
        val epics = if (clash.noTriskels) {
            emptyList()
        } else {
            state.player(chooser).epicHand.filter { epicManeuverLegal(state, chooser, it) }
        }
        val (id, st) = state.allocDecisionId()
        return st.copy(
            clash = clash.copy(current = chooser, maneuverRemovals = 0),
            decisions = listOf(
                PendingDecision.Maneuver(
                    id = id, player = chooser,
                    prompt = "Clash in ${t.tile.displayName}: perform a maneuver.",
                    territory = t.id,
                    attackTargets = attackTargets,
                    canWithdraw = canWithdraw,
                    epicManeuvers = epics,
                    canProposeEnd = true,
                ),
            ),
        )
    }

    fun withdrawDestinations(state: GameState, p: PlayerId): List<Int> {
        val clash = state.clash ?: return emptyList()
        return state.territory(clash.territory).adjacent.filter {
            state.effectiveChieftain(it) == p
        }
    }

    private fun epicManeuverLegal(state: GameState, p: PlayerId, card: String): Boolean {
        val clash = state.clash!!
        return when (card) {
            "epic_ogmas_eloquence" -> true
            "epic_fianna" -> state.territory(clash.territory).clansOf(p) > 0
            "epic_battle_of_moytura" -> true // partial effect allowed (clarification #2)
            "epic_tale_of_cuchulain" -> Windows.exposed(state, p) == 1
            else -> false
        }
    }

    /** Applies a Maneuver decision answer. */
    fun applyManeuver(state: GameState, p: PlayerId, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")

        return when (targets.option) {
            "propose_end" -> {
                val others = involved(st).filter { it != p }
                if (others.isEmpty()) return endNow(st)
                st = st.log("${st.playerName(p)} proposes to end the clash.")
                st = st.copy(clash = clash.copy(endProposal = EndProposal(p, others)))
                st
            }

            "attack" -> {
                val target = targets.player ?: throw IllegalActionException("No attack target")
                require2(target != p && Windows.exposed(st, target) > 0) { "Invalid attack target" }
                st = st.log("${st.playerName(p)} attacks ${st.playerName(target)}.")
                st = st.copy(
                    clash = clash.copy(
                        attack = AttackContext(attacker = p, target = target),
                        maneuverInProgress = true,
                        maneuverRemovals = 0,
                    ),
                )
                // Attacker's own boosts, then the Hills defensive window.
                st = st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.YOU_DECLARED_ATTACK, listOf(p),
                        aboutPlayer = p, territory = clash.territory,
                    ),
                )
                st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.ATTACKED_IN_HILLS, listOf(target),
                        aboutPlayer = target, territory = clash.territory,
                    ),
                )
            }

            "withdraw" -> {
                val moves = targets.moves ?: throw IllegalActionException("No withdraw moves")
                require2(moves.isNotEmpty()) { "Withdraw at least one clan" }
                val destinations = withdrawDestinations(st, p)
                for (m in moves) {
                    require2(m.owner == null || m.owner == p) { "You may only withdraw your own clans" }
                    require2(m.from == clash.territory) { "Withdraw from the clashing territory" }
                    require2(m.to in destinations) { "You must withdraw to an adjacent territory you chieftain" }
                }
                val total = moves.sumOf { it.count }
                require2(total in 1..Windows.exposed(st, p)) { "Withdraw only exposed clans" }
                st = st.log("${st.playerName(p)} withdraws $total clan(s).")
                st = st.applyMoves(p, moves.map { it.copy(owner = p) }, mayClash = false)
                st.copy(clash = st.clash!!.copy(maneuverInProgress = true, maneuverRemovals = 0))
            }

            "epic" -> {
                val card = targets.card ?: throw IllegalActionException("No card")
                require2(card in st.player(p).epicHand) { "Card not in hand" }
                require2(!clash.noTriskels) { "Lug's Spear forbids Triskel cards" }
                require2(epicManeuverLegal(st, p, card)) { "That card cannot be played now" }
                CardEffects.validateDeclaration(st, p, card, targets)
                st = st.takeFromHand(p, card)
                st = st.log(
                    "${st.playerName(p)} performs an Epic Tale maneuver: ${CardDefs[card].name}.",
                    card,
                )
                st = st.copy(
                    clash = clash.copy(maneuverInProgress = true, maneuverRemovals = 0),
                    playStack = st.playStack + PlayedCard(
                        card = card, player = p, targets = targets,
                        stage = PlayStage.DECLARED,
                        triskelTrigger = null,
                        aboutTerritory = clash.territory,
                    ),
                )
                // The Dagda may cancel any played Epic Tale card.
                st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.EPIC_OR_ADVANTAGE_DECLARED,
                        st.offerOrder(st.nextPlayer(p)) { it != p },
                        aboutCard = card, aboutPlayer = p,
                    ),
                )
            }

            else -> throw IllegalActionException("Unknown maneuver '${targets.option}'")
        }
    }

    // -------------------------------------------------------------- End votes

    private fun advanceEndProposal(state: GameState): GameState {
        val clash = state.clash!!
        val proposal = clash.endProposal!!
        val next = proposal.awaiting.firstOrNull { Windows.exposed(state, it) > 0 }
            ?: return endNow(state.copy(clash = clash.copy(endProposal = null)))
        val (id, st) = state.allocDecisionId()
        return st.copy(
            decisions = listOf(
                PendingDecision.EndClashVote(
                    id = id, player = next,
                    prompt = "${st.playerName(proposal.proposer)} proposes to end the clash. Agree?",
                    proposer = proposal.proposer,
                ),
            ),
        )
    }

    fun applyEndVote(state: GameState, p: PlayerId, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")
        val proposal = clash.endProposal ?: throw IllegalActionException("No proposal")
        return when (targets.option) {
            "agree" -> {
                val remaining = proposal.awaiting - p
                if (remaining.none { Windows.exposed(st, it) > 0 }) {
                    endNow(st.copy(clash = clash.copy(endProposal = null)))
                } else {
                    st.copy(clash = clash.copy(endProposal = proposal.copy(awaiting = remaining)))
                }
            }
            "refuse" -> {
                st = st.log("${st.playerName(p)} refuses to end the clash.")
                st = st.copy(clash = clash.copy(endProposal = null))
                // The proposer must now perform an actual maneuver.
                issueManeuverWithoutProposal(st, proposal.proposer)
            }
            else -> throw IllegalActionException("Vote 'agree' or 'refuse'")
        }
    }

    private fun issueManeuverWithoutProposal(state: GameState, chooser: PlayerId): GameState {
        val st = issueManeuver(state, chooser)
        val d = st.decisions.filterIsInstance<PendingDecision.Maneuver>().first()
        return st.copy(decisions = listOf(d.copy(canProposeEnd = false)))
    }

    // ----------------------------------------------------------------- Attack

    private fun advanceAttack(state: GameState, attack: AttackContext): GameState {
        var st = state
        val clash = st.clash!!
        when (attack.stage) {
            0 -> {
                // Reaction windows have drained; collect the response.
                if (attack.ignored) {
                    st = st.copy(clash = clash.copy(attack = attack.copy(stage = 2)))
                    return st
                }
                val targetActions = st.player(attack.target).actionHand
                return when {
                    attack.ironMine && targetActions.isNotEmpty() -> {
                        // Both: remove one exposed clan AND discard an Action card.
                        st = st.copy(
                            pendingRemovals = st.pendingRemovals +
                                PendingRemoval(attack.target, clash.territory, "attack"),
                        )
                        val (id, st2) = st.copy(
                            clash = clash.copy(attack = attack.copy(stage = 1)),
                        ).allocDecisionId()
                        st2.copy(
                            decisions = listOf(
                                PendingDecision.AttackResponse(
                                    id = id, player = attack.target,
                                    prompt = "Iron Mine! You lose a clan AND must discard an " +
                                        "Action card. Choose the card.",
                                    attacker = attack.attacker,
                                    canDiscard = true, canRemove = false,
                                ),
                            ),
                        )
                    }

                    targetActions.isEmpty() -> {
                        // Forced removal.
                        st.copy(
                            clash = clash.copy(attack = attack.copy(stage = 2)),
                            pendingRemovals = st.pendingRemovals +
                                PendingRemoval(attack.target, clash.territory, "attack"),
                        )
                    }

                    attack.attackerChooses -> {
                        val (id, st2) = st.copy(
                            clash = clash.copy(attack = attack.copy(stage = 1)),
                        ).allocDecisionId()
                        st2.copy(
                            decisions = listOf(
                                PendingDecision.ChooseOption(
                                    id = id, player = attack.attacker,
                                    prompt = "The Dagda's Club: choose the attacked player's fate.",
                                    purpose = PendingDecision.Purpose.DAGDAS_CLUB_ATTACK,
                                    options = listOf("remove", "discard"),
                                ),
                            ),
                        )
                    }

                    else -> {
                        val (id, st2) = st.copy(
                            clash = clash.copy(attack = attack.copy(stage = 1)),
                        ).allocDecisionId()
                        st2.copy(
                            decisions = listOf(
                                PendingDecision.AttackResponse(
                                    id = id, player = attack.target,
                                    prompt = "You are attacked: discard an Action card or remove " +
                                        "an exposed clan.",
                                    attacker = attack.attacker,
                                    canDiscard = true, canRemove = true,
                                ),
                            ),
                        )
                    }
                }
            }

            1 -> return st // waiting on a decision; nothing to advance

            2 -> {
                // Response applied and its removals drained: post-attack windows.
                st = st.copy(clash = clash.copy(attack = attack.copy(stage = 3)))
                return st.queueWindow(
                    QueuedWindow(
                        TriskelTrigger.AFTER_YOUR_ATTACK, listOf(attack.attacker),
                        aboutPlayer = attack.attacker, territory = clash.territory,
                    ),
                )
            }

            else -> {
                // Attack complete.
                st = st.copy(clash = clash.copy(attack = null))
                return maneuverComplete(st)
            }
        }
    }

    /** Attacked player's answer (or Iron Mine forced discard pick). */
    fun applyAttackResponse(state: GameState, p: PlayerId, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")
        val attack = clash.attack ?: throw IllegalActionException("No attack")
        require2(p == attack.target) { "Not the attacked player" }

        when (targets.option) {
            "discard" -> {
                val card = targets.card ?: throw IllegalActionException("Choose a card to discard")
                require2(card in st.player(p).actionHand) { "Card not in your Action hand" }
                st = st.discardFromHand(p, card)
                st = st.log("${st.playerName(p)} discards an Action card.")
            }
            "remove" -> {
                require2(!attack.ironMine) { "Iron Mine forces the discard" }
                st = st.copy(
                    pendingRemovals = st.pendingRemovals +
                        PendingRemoval(p, clash.territory, "attack"),
                )
            }
            else -> throw IllegalActionException("Respond 'discard' or 'remove'")
        }
        return st.copy(clash = st.clash!!.copy(attack = attack.copy(stage = 2)))
    }

    /** Dagda's Club (b): the attacker chose the target's fate. */
    fun applyClubChoice(state: GameState, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")
        val attack = clash.attack ?: throw IllegalActionException("No attack")
        return when (targets.option) {
            "remove" -> st.copy(
                clash = clash.copy(attack = attack.copy(stage = 2)),
                pendingRemovals = st.pendingRemovals +
                    PendingRemoval(attack.target, clash.territory, "attack"),
            )
            "discard" -> {
                val (id, st2) = st.copy(
                    clash = clash.copy(attack = attack.copy(stage = 1)),
                ).allocDecisionId()
                st2.copy(
                    decisions = listOf(
                        PendingDecision.AttackResponse(
                            id = id, player = attack.target,
                            prompt = "The Dagda's Club: you must discard an Action card. Choose it.",
                            attacker = attack.attacker,
                            canDiscard = true, canRemove = false,
                        ),
                    ),
                )
            }
            else -> throw IllegalActionException("Choose 'remove' or 'discard'")
        }
    }

    // ------------------------------------------------------- Maneuver wrap-up

    /** Called when the current maneuver has fully drained (attack done / card resolved). */
    private fun maneuverComplete(state: GameState): GameState {
        var st = state
        var clash = st.clash ?: return st
        val actor = clash.current

        clash = clash.copy(maneuverInProgress = false)
        st = st.copy(clash = clash)

        // Bard (b): "after 1 of your maneuvers removes 1 or more opposing clans".
        if (clash.maneuverRemovals > 0 && actor != null) {
            st = st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.MANEUVER_REMOVED_CLANS, listOf(actor),
                    aboutPlayer = actor, territory = clash.territory,
                    amount = clash.maneuverRemovals,
                ),
            )
        }

        // Warlord (b) window for all involved players.
        if (st.clash != null && !st.clash!!.ending) {
            st = st.queueWindow(
                QueuedWindow(
                    TriskelTrigger.MANEUVER_PERFORMED,
                    st.offerOrder(st.nextPlayer(actor ?: clash.instigator)),
                    territory = clash.territory,
                ),
            )
        }

        // Move to the next maneuver-taker (Warlord's choice wins).
        val next = st.clash!!.nextChooser
            ?: st.turnOrder(st.nextPlayer(actor ?: clash.instigator))
                .firstOrNull { Windows.exposed(st, it) > 0 }
        st = st.copy(clash = st.clash!!.copy(current = next, nextChooser = null))
        return st
    }

    // ---------------------------------------------------------------- Ending

    /** The clash is over; handle Dagda's Cauldron returns, then clean up. */
    fun beginEnding(state: GameState): GameState {
        val clash = state.clash!!
        return state.copy(
            clash = clash.copy(
                ending = true,
                attack = null,
                endProposal = null,
                maneuverInProgress = false,
                sheltered = emptyMap(),
            ),
        )
    }

    private fun endNow(state: GameState): GameState = beginEnding(state)

    private fun advanceEnding(state: GameState): GameState {
        var st = state
        val clash = st.clash!!
        val holder = st.turnOrder(clash.instigator).firstOrNull { (clash.cauldron[it] ?: 0) > 0 }
        if (holder != null) {
            val saved = clash.cauldron.getValue(holder)
            val (id, st2) = st.allocDecisionId()
            return st2.copy(
                decisions = listOf(
                    PendingDecision.CauldronReturn(
                        id = id, player = holder,
                        prompt = "Dagda's Cauldron: return up to ${minOf(3, saved)} of your " +
                            "$saved saved clan(s) to the territory.",
                        territory = clash.territory,
                        max = minOf(3, saved),
                    ),
                ),
            )
        }
        val t = st.territory(clash.territory)
        st = st.log("The clash in ${t.tile.displayName} ends.")
        return st.copy(clash = null)
    }

    fun applyCauldronReturn(state: GameState, p: PlayerId, targets: Targets): GameState {
        var st = state.copy(decisions = emptyList())
        val clash = st.clash ?: throw IllegalActionException("No clash")
        val saved = clash.cauldron[p] ?: 0
        val k = targets.count ?: 0
        require2(k in 0..minOf(3, saved)) { "Return between 0 and ${minOf(3, saved)} clans" }

        // Returned clans go back to the territory; the rest go to the reserve.
        if (k > 0) {
            st = st.updateTerritory(clash.territory) {
                it.copy(clans = it.clans + (p to it.clansOf(p) + k))
            }
        }
        if (saved - k > 0) {
            st = st.updatePlayer(p) { it.copy(reserve = it.reserve + (saved - k)) }
        }
        st = st.log("${st.playerName(p)} recovers $k clan(s) from Dagda's Cauldron.")
        st = st.discardCard("epic_dagdas_cauldron")
        return st.copy(clash = st.clash!!.copy(cauldron = st.clash!!.cauldron - p))
    }

    // ------------------------------------------------------------ Next clash

    /** Engine hook: exactly one queued clash starts; several ask the instigator to order them. */
    fun startNext(state: GameState): GameState {
        val queue = state.pendingClashes
        return when {
            queue.isEmpty() -> state
            queue.size == 1 -> start(state, queue.first())
            else -> {
                val instigator = queue.first().instigator
                val (id, st) = state.allocDecisionId()
                st.copy(
                    decisions = listOf(
                        PendingDecision.ChooseNextClash(
                            id = id, player = instigator,
                            prompt = "Several clashes await: choose which to resolve next.",
                            choices = queue.map { it.territory },
                        ),
                    ),
                )
            }
        }
    }

    fun applyChooseNextClash(state: GameState, targets: Targets): GameState {
        val t = targets.territory ?: throw IllegalActionException("Choose a territory")
        val chosen = state.pendingClashes.firstOrNull { it.territory == t }
            ?: throw IllegalActionException("No pending clash there")
        return start(state.copy(decisions = emptyList()), chosen)
    }
}
