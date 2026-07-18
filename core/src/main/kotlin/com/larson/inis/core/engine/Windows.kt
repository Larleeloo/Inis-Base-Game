package com.larson.inis.core.engine

import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.TileType
import com.larson.inis.core.model.TriskelTrigger

/**
 * Triskel reaction windows. A [QueuedWindow] names a trigger and the players to offer it
 * to (in order); [playableReactions] decides — from the actual hidden hands — whether a
 * player has anything legal to play, so uninvolved players are never bothered.
 */
object Windows {

    /** Cards [p] could legally play right now in reaction to [w]. */
    fun playableReactions(state: GameState, p: PlayerId, w: QueuedWindow): List<CardId> {
        // Lug's Spear: no Triskel cards at all during this clash.
        if (state.clash?.noTriskels == true && w.trigger != TriskelTrigger.CLASH_START) return emptyList()

        val ps = state.player(p)
        val hand = ps.actionHand + ps.advantageHand + ps.epicHand
        fun has(vararg ids: CardId) = ids.filter { it in hand }

        return when (w.trigger) {
            TriskelTrigger.ACTION_DECLARED ->
                if (p != w.aboutPlayer) has("geis") else emptyList()

            TriskelTrigger.ACTION_RESOLVED -> has("epic_lug_samildanach")

            TriskelTrigger.AFTER_YOUR_SEASON_CARD ->
                if (p == w.aboutPlayer) {
                    has("adv_valley", "adv_salt_mine", "adv_cove", "adv_lost_vale").filter {
                        // Cove needs a set-aside card to take; Salt Mine an opponent with
                        // Action cards is not required (give-back may return the same card,
                        // but taking requires someone to hold one).
                        when (it) {
                            "adv_cove" -> state.setAsideAction != null
                            "adv_salt_mine" -> state.players.indices.any { o ->
                                o != p && state.player(o).actionHand.isNotEmpty()
                            }
                            "adv_lost_vale" -> lostValeMoveExists(state)
                            else -> true
                        }
                    }
                } else {
                    emptyList()
                }

            TriskelTrigger.AFTER_YOUR_EPIC_CARD ->
                if (p == w.aboutPlayer && w.aboutCard != "epic_the_dagda") {
                    // Stone Circle / Master Craftsman redirect the discard, so the card
                    // must actually be in the Epic discard (not e.g. an active Cauldron).
                    val inDiscard = w.aboutCard != null && w.aboutCard in state.epicDiscard
                    has("adv_forest", "adv_stone_circle", "master_craftsman").filter {
                        when (it) {
                            "adv_stone_circle" -> inDiscard && state.territories.any { t ->
                                t.tile == TileType.STONE_CIRCLE && t.present(p)
                            }
                            "master_craftsman" -> inDiscard
                            else -> true
                        }
                    }
                } else {
                    emptyList()
                }

            TriskelTrigger.EPIC_OR_ADVANTAGE_DECLARED ->
                if (p != w.aboutPlayer) has("epic_the_dagda") else emptyList()

            TriskelTrigger.ASSEMBLY_START -> has("epic_cathbads_word")

            TriskelTrigger.EPIC_DRAWN ->
                if (p == w.aboutPlayer) has("adv_meadows") else emptyList()

            TriskelTrigger.GATES_EFFECT ->
                if (p == w.aboutPlayer) has("adv_gates_of_tir_na_nog") else emptyList()

            TriskelTrigger.CLASH_START -> has("epic_lugs_spear")

            TriskelTrigger.CITADELS_END ->
                if ((state.clash?.sheltered?.values?.sum() ?: 0) > 0) has("epic_battle_frenzy")
                else emptyList()

            TriskelTrigger.CLASH_RESOLUTION_START_HIGHLANDS -> has("adv_highlands")

            TriskelTrigger.MANEUVER_PERFORMED -> {
                if (state.clash == null) return emptyList()
                if (exposed(state, p) > 0) has("warlord") else emptyList()
            }

            TriskelTrigger.YOU_DECLARED_ATTACK ->
                if (p == w.aboutPlayer) has("adv_iron_mine", "epic_dagdas_club") else emptyList()

            TriskelTrigger.ATTACKED_IN_HILLS ->
                if (p == w.aboutPlayer &&
                    state.clash?.let { state.territory(it.territory).tile == TileType.HILLS } == true
                ) {
                    has("adv_hills")
                } else {
                    emptyList()
                }

            TriskelTrigger.AFTER_YOUR_ATTACK ->
                if (p == w.aboutPlayer) {
                    has("raid", "epic_strengs_resolve") +
                        (if ((state.clash?.maneuverRemovals ?: 0) > 0) has("bard") else emptyList())
                } else {
                    emptyList()
                }

            TriskelTrigger.YOUR_CLAN_REMOVED ->
                if (p == w.aboutPlayer) {
                    val removal = state.pendingRemovals.firstOrNull()
                    val inClash = state.clash != null &&
                        state.clash.territory == removal?.territory
                    val cauldronActive = (state.clash?.cauldron?.containsKey(p) == true)
                    has("epic_dagdas_club") +
                        (if (canDiarmuid(state, p, removal?.territory)) has("epic_diarmuid_and_grainne") else emptyList()) +
                        (if (inClash && !cauldronActive) has("epic_dagdas_cauldron") else emptyList())
                } else {
                    emptyList()
                }

            TriskelTrigger.TURN_END -> has("epic_oengus_ploy")

            TriskelTrigger.MOVED_TO_MOUNTAINS ->
                if (p == w.aboutPlayer) has("adv_mountains") else emptyList()

            TriskelTrigger.MANEUVER_REMOVED_CLANS ->
                if (p == w.aboutPlayer) has("bard") else emptyList()
        }
    }

    private fun canDiarmuid(state: GameState, p: PlayerId, from: Int?): Boolean =
        state.territories.any { it.id != from && it.present(p) }

    private fun lostValeMoveExists(state: GameState): Boolean {
        val vale = state.territories.firstOrNull { it.tile == TileType.LOST_VALE } ?: return false
        return vale.adjacent.any { state.territory(it).totalClans > 0 }
    }

    internal fun exposed(state: GameState, p: PlayerId): Int {
        val clash = state.clash ?: return 0
        val t = state.territory(clash.territory)
        return maxOf(0, t.clansOf(p) - (clash.sheltered[p] ?: 0))
    }

    /**
     * True for windows that must not reveal which player is being offered a reaction:
     * the Geis window after an Action card is declared. These are offered to every
     * listed player at once (with a client-side 45s timer) instead of one at a time.
     */
    fun isAnonymous(w: QueuedWindow): Boolean = w.trigger == TriskelTrigger.ACTION_DECLARED

    /** The head window, if it is an anonymous one currently offered as decisions. */
    fun activeAnonymousWindow(state: GameState): QueuedWindow? {
        val w = state.windowQueue.firstOrNull() ?: return null
        if (!isAnonymous(w)) return null
        if (state.decisions.isEmpty()) return null
        if (state.decisions.any { it !is PendingDecision.TriskelWindow }) return null
        return w
    }

    /**
     * Offers the head window: finds the first player in its offer list with a legal
     * reaction and issues a TriskelWindow decision for them; drops entries nobody can
     * use. Returns the updated state (either a decision was issued or the queue drained).
     *
     * Anonymous windows (Geis) are offered to every player in the offer list at the same
     * time — including players with nothing to play — so observers cannot tell who holds
     * the reaction card. If nobody can react at all, the window is skipped silently.
     */
    fun offerNext(state: GameState): GameState {
        var st = state
        while (st.windowQueue.isNotEmpty()) {
            val w = st.windowQueue.first()

            if (isAnonymous(w)) {
                val anyoneCanReact = w.offer.any { playableReactions(st, it, w).isNotEmpty() }
                if (!anyoneCanReact) {
                    st = st.copy(windowQueue = st.windowQueue.drop(1))
                    continue
                }
                var st2 = st
                val decisions = w.offer.map { p ->
                    val (id, next) = st2.allocDecisionId()
                    st2 = next
                    PendingDecision.TriskelWindow(
                        id = id, player = p,
                        prompt = windowPrompt(st2, w),
                        trigger = w.trigger,
                        cards = playableReactions(st2, p, w),
                    )
                }
                return st2.copy(decisions = decisions)
            }

            var offer = w.offer
            while (offer.isNotEmpty()) {
                val p = offer.first()
                val cards = playableReactions(st, p, w)
                if (cards.isNotEmpty()) {
                    val (id, st2) = st.allocDecisionId()
                    return st2.copy(
                        windowQueue = listOf(w.copy(offer = offer)) + st.windowQueue.drop(1),
                        decisions = listOf(
                            PendingDecision.TriskelWindow(
                                id = id, player = p,
                                prompt = windowPrompt(st2, w),
                                trigger = w.trigger,
                                cards = cards,
                            ),
                        ),
                    )
                }
                offer = offer.drop(1)
            }
            st = st.copy(windowQueue = st.windowQueue.drop(1))
        }
        return st
    }

    private fun windowPrompt(state: GameState, w: QueuedWindow): String = when (w.trigger) {
        TriskelTrigger.ACTION_DECLARED ->
            "${state.playerName(w.aboutPlayer ?: 0)} plays an Action card. " +
                "Anyone may respond with Geis before the window closes."
        TriskelTrigger.ACTION_RESOLVED -> "An Action card was resolved. React?"
        TriskelTrigger.AFTER_YOUR_SEASON_CARD -> "You played a Season card. React?"
        TriskelTrigger.AFTER_YOUR_EPIC_CARD -> "You played an Epic Tale card. React?"
        TriskelTrigger.EPIC_OR_ADVANTAGE_DECLARED -> "A card is being played. Cancel it?"
        TriskelTrigger.ASSEMBLY_START -> "The Assembly gathers. React?"
        TriskelTrigger.EPIC_DRAWN -> "You drew an Epic Tale card. React?"
        TriskelTrigger.GATES_EFFECT -> "The Gates of Tír Na Nóg open for you. React?"
        TriskelTrigger.CLASH_START -> "A clash begins. React?"
        TriskelTrigger.CITADELS_END -> "The Citadels step ends. React?"
        TriskelTrigger.CLASH_RESOLUTION_START_HIGHLANDS -> "A clash in the Highlands. React?"
        TriskelTrigger.MANEUVER_PERFORMED -> "A maneuver was performed. React?"
        TriskelTrigger.YOU_DECLARED_ATTACK -> "You attack. Strengthen the blow?"
        TriskelTrigger.ATTACKED_IN_HILLS -> "You are attacked in the Hills. React?"
        TriskelTrigger.AFTER_YOUR_ATTACK -> "Your attack is resolved. React?"
        TriskelTrigger.YOUR_CLAN_REMOVED -> "One of your clans is being removed. React?"
        TriskelTrigger.TURN_END -> "The turn ends. Seize the next one?"
        TriskelTrigger.MOVED_TO_MOUNTAINS -> "Your clans enter the Mountains. React?"
        TriskelTrigger.MANEUVER_REMOVED_CLANS -> "Your maneuver removed opposing clans. React?"
    }
}
