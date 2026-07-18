package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Placement
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.Removal
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TileType
import kotlin.random.Random

/**
 * Constructs legal answers for pending decisions. The UI uses it to know what can be
 * tapped; the test fuzzer uses [randomAnswer] to play thousands of random-but-legal games.
 */
object LegalActions {

    /** Season cards in [p]'s hands that have a constructible declaration right now. */
    fun playableSeasonCards(state: GameState, p: PlayerId): List<CardId> {
        val ps = state.player(p)
        return (ps.actionHand + ps.advantageHand + ps.epicHand)
            .filter { CardDefs[it].hasSeason }
            .filter { declarationFor(state, p, it, Random(1)) != null }
    }

    /**
     * Builds one valid declaration for a Season play of [card], or null if it cannot be
     * declared. With [rng], choices are randomized (used by the fuzzer).
     */
    fun declarationFor(state: GameState, p: PlayerId, card: CardId, rng: Random): Targets? {
        val st = state
        val present = st.territories.filter { it.present(p) }
        fun pick(list: List<Int>) = list.randomOrNull(rng)

        val base = when (card) {
            "bard", "adv_swamp", "epic_tuans_memory", "epic_champions_share",
            "epic_deirdres_beauty", "epic_maeves_wealth", "epic_stone_of_fal",
            -> Targets.NONE

            "exploration" -> if (st.tileStack.isEmpty()) Targets.NONE else Targets.NONE

            "druid" -> if (st.player(p).actionHand.size > 1) Targets.NONE else return null

            "citadel" -> {
                val choices = present.filter { !it.tile.forbidsCitadels }.map { it.id }
                Targets.territory(pick(choices) ?: return null)
            }

            "sanctuary" -> {
                val choices = present.map { it.id }
                Targets.territory(pick(choices) ?: return null)
            }

            "festival" -> {
                val choices = present.filter { it.sanctuaries > 0 }.map { it.id }
                Targets.territory(pick(choices) ?: return null)
            }

            "epic_kernunos_sanctuary" -> {
                val choices = present.filter { it.sanctuaries == 0 }.map { it.id }
                Targets.territory(pick(choices) ?: return null)
            }

            "new_clans" -> {
                val terr = pick(present.map { it.id }) ?: return null
                val n = minOf(2, st.player(p).reserve)
                Targets(placements = if (n > 0) listOf(Placement(terr, n)) else emptyList())
            }

            "craftsmen_peasants" -> {
                val placements = present
                    .filter { it.shelterSlots > 0 }
                    .map { Placement(it.id, minOf(it.shelterSlots, 1)) }
                Targets(placements = placements.take(maxOf(0, st.player(p).reserve)))
            }

            "new_alliance" -> {
                if (st.player(p).reserve == 0) return null
                val replaceable = present.filter { t ->
                    t.clans.any { (o, c) -> o != p && c >= 2 }
                }
                if (replaceable.isNotEmpty() && rng.nextBoolean()) {
                    val terr = replaceable.random(rng)
                    val opp = terr.clans.filter { (o, c) -> o != p && c >= 2 }.keys.random(rng)
                    Targets(mode = "replace", territory = terr.id, player = opp)
                } else {
                    val terr = pick(present.map { it.id }) ?: return null
                    Targets(mode = "place", territory = terr)
                }
            }

            "migration" -> {
                val from = present.filter { it.clansOf(p) > 0 && it.adjacent.isNotEmpty() }
                val terr = from.randomOrNull(rng) ?: return null
                val dest = terr.adjacent.random(rng)
                Targets(
                    territory = terr.id,
                    moves = listOf(ClanMove(terr.id, dest, 1)),
                )
            }

            "conquest" -> {
                // Choose a territory with adjacent own clans.
                val candidates = st.territories.filter { t ->
                    t.adjacent.any { st.territory(it).clansOf(p) > 0 }
                }
                val terr = candidates.randomOrNull(rng) ?: return null
                val sources = terr.adjacent.filter { st.territory(it).clansOf(p) > 0 }
                val moves = sources.take(2).map { ClanMove(it, terr.id, 1) }
                Targets(territory = terr.id, moves = moves)
            }

            "emissaries" -> {
                val from = present.filter { it.clansOf(p) > 0 && it.adjacent.isNotEmpty() }
                    .randomOrNull(rng) ?: return null
                Targets(moves = listOf(ClanMove(from.id, from.adjacent.random(rng), 1)))
            }

            "scouts_spies" -> {
                val opp = (0 until st.playerCount).filter { it != p }.randomOrNull(rng) ?: return null
                Targets(player = opp)
            }

            "warlord" -> {
                val terr = pick(present.map { it.id }) ?: return null
                Targets.territory(terr)
            }

            "adv_misty_lands" -> {
                val hand = st.player(p).actionHand
                if (hand.isEmpty()) return null
                Targets(cards = listOf(hand.random(rng)))
            }

            "adv_plains" -> {
                val plains = st.territories.firstOrNull { it.tile == TileType.PLAINS } ?: return null
                if (plains.clansOf(p) == 0 || plains.adjacent.isEmpty()) return null
                Targets(moves = listOf(ClanMove(plains.id, plains.adjacent.random(rng), 1)))
            }

            "epic_balors_eye" -> {
                val terr = st.territories.filter { it.totalClans > 0 }.randomOrNull(rng) ?: return null
                val victim = terr.clans.filterValues { it > 0 }.keys.random(rng)
                Targets(territory = terr.id, player = victim)
            }

            "epic_breas_tyranny" -> {
                val candidates = present.filter { t ->
                    t.adjacent.isNotEmpty() && t.clans.any { (o, c) -> o != p && c > 0 }
                }
                val terr = candidates.randomOrNull(rng) ?: return null
                val victim = terr.clans.filter { (o, c) -> o != p && c > 0 }.keys.random(rng)
                Targets(moves = listOf(ClanMove(terr.id, terr.adjacent.random(rng), 1, owner = victim)))
            }

            "epic_children_of_dana" -> {
                if (st.player(p).reserve == 0) return null
                Targets.territory(st.territories.random(rng).id)
            }

            "epic_dagdas_harp" -> Targets.territory(pick(present.map { it.id }) ?: return null)

            "epic_eriu" -> {
                val spots = present.filter { it.sanctuaries > 0 }.take(3)
                Targets(placements = spots.map { Placement(it.id, 1) })
            }

            "epic_manannans_horses" -> {
                val from = present.filter { it.clansOf(p) > 0 }.randomOrNull(rng) ?: return null
                val to = st.territories.filter { it.id != from.id }.randomOrNull(rng) ?: return null
                Targets(moves = listOf(ClanMove(from.id, to.id, minOf(from.clansOf(p), 3))))
            }

            "epic_morrigan" -> {
                if (rng.nextBoolean()) {
                    Targets(mode = "flip")
                } else {
                    val terr = st.territories.filter { it.totalClans > 0 }.randomOrNull(rng)
                    if (terr == null) {
                        Targets.NONE
                    } else {
                        val instigator = terr.clans.filterValues { it > 0 }.keys.random(rng)
                        Targets(territory = terr.id, player = instigator)
                    }
                }
            }

            "epic_nuada_silverhand" -> {
                val spots = st.territories.filter { it.chieftain == p }
                    .filter { t -> t.clans.any { (o, c) -> o != p && c > 0 } }
                Targets(
                    placements = spots.take(2).map { t ->
                        Placement(t.id, minOf(1, st.player(p).reserve))
                    }.filter { it.count > 0 },
                )
            }

            "epic_other_world" -> {
                val terr = present.filter { it.sanctuaries > 0 }.randomOrNull(rng) ?: return null
                val opposing = terr.clans.filter { (o, c) -> o != p && c > 0 }
                val budget = minOf(3, terr.sanctuaries)
                if (opposing.isNotEmpty() && rng.nextBoolean()) {
                    val victim = opposing.keys.random(rng)
                    Targets(
                        territory = terr.id,
                        removals = listOf(Removal(victim, minOf(budget, opposing.getValue(victim)))),
                    )
                } else {
                    Targets(
                        territory = terr.id,
                        placements = listOf(Placement(terr.id, minOf(budget, st.player(p).reserve)))
                            .filter { it.count > 0 },
                    )
                }
            }

            "epic_tailtus_land" -> if (st.tileStack.isEmpty()) Targets.NONE else Targets.NONE

            else -> return null
        }
        return base.copy(option = "play", card = card)
    }

    /** A random legal answer to [decision], for the fuzzer. */
    fun randomAnswer(state: GameState, decision: PendingDecision, rng: Random): Targets {
        val st = state
        return when (decision) {
            is PendingDecision.ChooseCapital -> Targets.territory(decision.choices.random(rng))

            is PendingDecision.PlaceInitialClan ->
                Targets.territory(st.territories.random(rng).id)

            is PendingDecision.DraftPick ->
                Targets(cards = decision.pack.shuffled(rng).take(decision.picks))

            is PendingDecision.SeasonTurn -> {
                val p = decision.player
                val cards = playableCardsShuffled(st, p, rng)
                for (card in cards) {
                    val declaration = declarationFor(st, p, card, rng) ?: continue
                    if (decision.mustPlaySeasonCard || rng.nextInt(3) != 0) {
                        return declaration.copy(option = "play", card = card)
                    }
                }
                if (decision.canTakePretender && rng.nextInt(2) == 0) {
                    Targets.option("pretender")
                } else if (decision.mustPlaySeasonCard) {
                    // Nothing declarable: rules fallback, pass.
                    Targets.option("pass")
                } else {
                    Targets.option("pass")
                }
            }

            is PendingDecision.PlaceTwoClans -> {
                val n = minOf(2, st.player(decision.player).reserve)
                Targets(placements = listOf(Placement(st.territories.random(rng).id, n)))
            }

            is PendingDecision.TriskelWindow ->
                if (decision.cards.isNotEmpty() && rng.nextInt(3) == 0) {
                    Targets(option = "play", card = decision.cards.random(rng))
                } else {
                    // Anonymous (Geis) windows offer a decision even to players with
                    // nothing to play; declining is always legal.
                    Targets.option("decline")
                }

            is PendingDecision.ChooseCard -> Targets.card(decision.cards.random(rng))
            is PendingDecision.ChooseTerritory -> Targets.territory(decision.choices.random(rng))
            is PendingDecision.ChoosePlayer -> Targets.player(decision.choices.random(rng))
            is PendingDecision.ChooseOption -> Targets.option(decision.options.random(rng))

            is PendingDecision.PlaceNewTerritory -> {
                val eligible = st.territories.filter { it.adjacent.size < 7 }
                val count = minOf(eligible.size, 2 + rng.nextInt(2))
                Targets(adjacency = eligible.shuffled(rng).take(count).map { it.id })
            }

            is PendingDecision.Distribute -> distributeAnswer(st, decision, rng)

            is PendingDecision.CitadelOption ->
                Targets.option(if (rng.nextBoolean()) "shelter" else "decline")

            is PendingDecision.Maneuver -> maneuverAnswer(st, decision, rng)

            is PendingDecision.AttackResponse -> {
                val hand = st.player(decision.player).actionHand
                if (decision.canDiscard && hand.isNotEmpty() &&
                    (!decision.canRemove || rng.nextBoolean())
                ) {
                    Targets(option = "discard", card = hand.random(rng))
                } else {
                    Targets.option("remove")
                }
            }

            is PendingDecision.EndClashVote ->
                Targets.option(if (rng.nextBoolean()) "agree" else "refuse")

            is PendingDecision.ChooseNextClash -> Targets.territory(decision.choices.random(rng))

            is PendingDecision.CauldronReturn -> Targets(count = rng.nextInt(decision.max + 1))
        }
    }

    private fun distributeAnswer(
        state: GameState,
        d: PendingDecision.Distribute,
        rng: Random,
    ): Targets {
        val p = d.player
        return when (d.purpose) {
            PendingDecision.Purpose.LOST_VALE_MOVE -> {
                val vale = d.territory ?: return Targets.option("decline")
                val sources = state.territory(vale).adjacent
                    .map { state.territory(it) }
                    .filter { it.totalClans > 0 }
                val from = sources.randomOrNull(rng) ?: return Targets.option("decline")
                val owner = from.clans.filterValues { it > 0 }.keys.random(rng)
                Targets(moves = listOf(ClanMove(from.id, vale, 1, owner = owner)))
            }
            PendingDecision.Purpose.TAILTU -> {
                val terr = d.territory ?: return Targets.option("decline")
                val from = state.territory(terr).adjacent
                    .filter { state.territory(it).clansOf(p) > 0 }
                    .randomOrNull(rng)
                if (from == null || rng.nextBoolean()) {
                    Targets.option("decline")
                } else {
                    Targets(moves = listOf(ClanMove(from, terr, 1)))
                }
            }
            else -> Targets.option("decline")
        }
    }

    private fun playableCardsShuffled(state: GameState, p: PlayerId, rng: Random): List<CardId> {
        val ps = state.player(p)
        return (ps.actionHand + ps.advantageHand + ps.epicHand)
            .filter { CardDefs[it].hasSeason }
            .shuffled(rng)
    }

    private fun maneuverAnswer(
        state: GameState,
        d: PendingDecision.Maneuver,
        rng: Random,
    ): Targets {
        val p = d.player
        val choice = buildList {
            if (d.attackTargets.isNotEmpty()) add("attack")
            if (d.canWithdraw) add("withdraw")
            if (d.canProposeEnd) add("propose_end")
            if (d.epicManeuvers.isNotEmpty()) add("epic")
        }.random(rng)

        return when (choice) {
            "attack" -> Targets(option = "attack", player = d.attackTargets.random(rng))
            "propose_end" -> Targets.option("propose_end")
            "withdraw" -> {
                val dest = ClashResolver.withdrawDestinations(state, p).random(rng)
                Targets(
                    option = "withdraw",
                    moves = listOf(ClanMove(d.territory, dest, 1)),
                )
            }
            else -> {
                val card = d.epicManeuvers.random(rng)
                val extra = epicManeuverTargets(state, p, card, d.territory, rng)
                extra.copy(option = "epic", card = card)
            }
        }
    }

    private fun epicManeuverTargets(
        state: GameState,
        p: PlayerId,
        card: CardId,
        territory: Int,
        rng: Random,
    ): Targets = when (card) {
        "epic_ogmas_eloquence" -> Targets.NONE
        "epic_fianna" -> {
            val dest = state.territory(territory).adjacent.random(rng)
            Targets(moves = listOf(ClanMove(territory, dest, 1)))
        }
        "epic_battle_of_moytura" -> {
            val sources = state.territory(territory).adjacent
                .filter { state.territory(it).clansOf(p) > 0 }
            Targets(moves = sources.take(1).map { ClanMove(it, territory, 1) })
        }
        "epic_tale_of_cuchulain" -> {
            val clash = state.clash!!
            val victims = state.territory(territory).clans
                .filter { (o, c) -> c - (clash.sheltered[o] ?: 0) > 0 }
                .keys.toList()
            Targets(removals = victims.shuffled(rng).take(2).map { Removal(it, 1) })
        }
        else -> Targets.NONE
    }
}
