package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AdvLoc
import com.larson.inis.core.model.AdvantageState
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingClash
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.PendingDecision.Purpose
import com.larson.inis.core.model.PendingRemoval
import com.larson.inis.core.model.PlayedCard
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId
import com.larson.inis.core.model.TileType
import com.larson.inis.core.model.TriskelTrigger

/**
 * Effect implementations for all 63 cards.
 *
 * A card is declared with its complete [Targets] (so Geis can react to the full
 * declaration), then [resolve]d after cancel windows pass. Effects that are inherently
 * sequential (Druid's discard pick, Tailtu's placement, Maeve's exchanges, …) issue
 * follow-up decisions handled by [applyCardDecision].
 *
 * Designer clarifications baked in: cards may be played for partial or no effect
 * (clarification #2); "replace" is not "remove" (#3); Tale of Cuchulain removes *up to*
 * 2 (#8); Master Craftsman draws even with nothing to discard (#10); Salt Mine / Cove
 * may give back the card just taken (#11).
 */
object CardEffects {

    // ------------------------------------------------------------- Declaration

    /** Validates the target bag of a declaration (lenient where partial play is legal). */
    fun validateDeclaration(state: GameState, p: PlayerId, card: CardId, t: Targets) {
        when (card) {
            "citadel", "festival", "sanctuary", "kernunos_sanctuary", "epic_kernunos_sanctuary" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                require2(state.territory(terr).present(p)) { "You are not present there" }
                when (card) {
                    "citadel" -> require2(!state.territory(terr).tile.forbidsCitadels) {
                        "Citadels cannot be placed in the Swamp"
                    }
                    "festival" -> require2(state.territory(terr).sanctuaries > 0) {
                        "Festival needs a territory with a Sanctuary"
                    }
                    "epic_kernunos_sanctuary" -> require2(state.territory(terr).sanctuaries == 0) {
                        "Kernunos wants a territory without Sanctuaries"
                    }
                }
            }

            "conquest" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                val moves = t.moves ?: emptyList()
                for (m in moves) {
                    require2(m.to == terr) { "Conquest moves into the chosen territory" }
                    require2(terr in state.territory(m.from).adjacent) { "Move from adjacent territories" }
                    require2((m.owner ?: p) == p) { "Move your own clans" }
                    require2(state.territory(m.from).clansOf(p) >= m.count) { "Not enough clans" }
                }
            }

            "migration", "adv_plains" -> {
                val from = if (card == "adv_plains") {
                    state.territories.firstOrNull { it.tile == TileType.PLAINS }?.id
                        ?: throw IllegalActionException("The Plains are not in play")
                } else {
                    t.territory ?: throw IllegalActionException("Choose a territory")
                }
                val moves = t.moves ?: throw IllegalActionException("Choose clans to move")
                require2(moves.isNotEmpty()) { "Move at least one clan" }
                var total = 0
                for (m in moves) {
                    require2(m.from == from) { "Move from the chosen territory" }
                    require2(m.to in state.territory(from).adjacent) { "Destinations must be adjacent" }
                    require2((m.owner ?: p) == p) { "Move your own clans" }
                    total += m.count
                }
                require2(total <= state.territory(from).clansOf(p)) { "Not enough clans there" }
            }

            "emissaries" -> {
                val m = t.moves?.singleOrNull() ?: throw IllegalActionException("Choose one clan move")
                require2(m.count == 1 && (m.owner ?: p) == p) { "Move one of your clans" }
                require2(state.territory(m.from).clansOf(p) >= 1) { "No clan there" }
                require2(m.to in state.territory(m.from).adjacent) { "Destination must be adjacent" }
            }

            "new_alliance" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                require2(state.territory(terr).present(p)) { "You are not present there" }
                when (t.mode) {
                    "place" -> require2(state.player(p).reserve > 0) { "No clans in reserve" }
                    "replace" -> {
                        require2(state.player(p).reserve > 0) {
                            "Replace needs a clan in reserve (it is not a removal)"
                        }
                        val opp = t.player ?: throw IllegalActionException("Choose an opponent")
                        require2(opp != p && state.territory(terr).clansOf(opp) >= 2) {
                            "Opponent needs 2+ clans there"
                        }
                    }
                    else -> throw IllegalActionException("Choose 'place' or 'replace'")
                }
            }

            "new_clans" -> {
                val placements = t.placements ?: emptyList()
                require2(placements.sumOf { it.count } <= 2) { "Place at most two clans" }
                for (pl in placements) {
                    require2(state.territory(pl.territory).present(p)) {
                        "Place where you are present"
                    }
                }
            }

            "craftsmen_peasants" -> {
                for (pl in t.placements ?: emptyList()) {
                    val terr = state.territory(pl.territory)
                    require2(terr.present(p)) { "Place where you are present" }
                    require2(pl.count <= terr.shelterSlots) { "One clan per Citadel there" }
                }
            }

            "scouts_spies" -> {
                val opp = t.player ?: throw IllegalActionException("Choose an opponent")
                require2(opp != p) { "Choose an opponent" }
                val moves = t.moves ?: emptyList()
                if (moves.isNotEmpty()) {
                    val from = moves.first().from
                    for (m in moves) {
                        require2(m.from == from) { "Move from a single territory" }
                        require2(m.to == moves.first().to) { "Move to a single territory" }
                        require2((m.owner ?: p) == p) { "Move your own clans" }
                        require2(m.to in state.territory(from).adjacent) { "Destination must be adjacent" }
                    }
                }
            }

            "warlord" -> {
                if (t.option != "triskel") {
                    val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                    require2(state.territory(terr).present(p)) { "You are not present there" }
                }
            }

            "adv_misty_lands" -> {
                val cards = t.cards ?: throw IllegalActionException("Choose Action cards to discard")
                require2(cards.isNotEmpty()) { "Discard at least one Action card" }
                require2(cards.all { it in state.player(p).actionHand }) { "Cards not in hand" }
            }

            "epic_balors_eye" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                val victim = t.player ?: throw IllegalActionException("Choose whose clan")
                require2(state.territory(terr).clansOf(victim) > 0) { "No such clan there" }
            }

            "epic_breas_tyranny" -> {
                val m = t.moves?.singleOrNull() ?: throw IllegalActionException("Choose the clan move")
                val victim = m.owner ?: throw IllegalActionException("Choose an opposing clan")
                require2(victim != p) { "Move an opposing clan" }
                require2(state.territory(m.from).present(p)) { "You must be present there" }
                require2(state.territory(m.from).clansOf(victim) >= 1 && m.count == 1) { "Invalid move" }
                require2(m.to in state.territory(m.from).adjacent) { "Destination must be adjacent" }
            }

            "epic_children_of_dana" -> {
                t.territory ?: throw IllegalActionException("Choose a territory")
            }

            "epic_dagdas_harp", "epic_eriu", "epic_other_world", "epic_nuada_silverhand" ->
                validatePlacementCard(state, p, card, t)

            "epic_deirdres_beauty" -> {
                require2(state.territories.any { it.present(p) }) {
                    "You need a clan on the island to play Deirdre's Beauty"
                }
            }

            "epic_manannans_horses" -> {
                val moves = t.moves ?: emptyList()
                if (moves.isNotEmpty()) {
                    val from = moves.first().from
                    val to = moves.first().to
                    var total = 0
                    for (m in moves) {
                        require2(m.from == from && m.to == to) { "One origin, one destination" }
                        require2((m.owner ?: p) == p) { "Move your own clans" }
                        total += m.count
                    }
                    require2(total in 1..3) { "Move up to three clans" }
                    require2(state.territory(from).clansOf(p) >= total) { "Not enough clans" }
                }
            }

            "epic_morrigan" -> {
                val terr = t.territory
                if (terr != null) {
                    val instigator = t.player ?: throw IllegalActionException("Choose the instigator")
                    require2(state.territory(terr).present(instigator)) {
                        "The instigator must be present there"
                    }
                }
            }

            "epic_fianna" -> {
                val moves = t.moves ?: throw IllegalActionException("Choose clans to move")
                require2(moves.isNotEmpty()) { "Move at least one clan" }
                val dest = moves.first().to
                val clashTerritory = state.clash?.territory
                    ?: throw IllegalActionException("The Fianna ride only during a clash")
                var total = 0
                for (m in moves) {
                    require2(m.from == clashTerritory && m.to == dest) {
                        "Move from the clash to one adjacent territory"
                    }
                    require2((m.owner ?: p) == p) { "Move your own clans" }
                    total += m.count
                }
                require2(dest in state.territory(clashTerritory).adjacent) { "Destination must be adjacent" }
                require2(total <= state.territory(clashTerritory).clansOf(p)) { "Not enough clans" }
                // Optional t.count: how many of the moved clans leave their Citadels
                // ("either exposed or protected" — the player chooses which).
                val sheltered = state.clash!!.sheltered[p] ?: 0
                val exposedCount = state.territory(clashTerritory).clansOf(p) - sheltered
                t.count?.let { fromShelter ->
                    require2(fromShelter in 0..minOf(total, sheltered)) {
                        "You have only $sheltered protected clan(s)"
                    }
                    require2(total - fromShelter <= exposedCount) {
                        "You have only $exposedCount exposed clan(s)"
                    }
                }
            }

            "epic_battle_of_moytura" -> {
                val clashTerritory = state.clash?.territory
                    ?: throw IllegalActionException("Only during a clash")
                for (m in t.moves ?: emptyList()) {
                    require2(m.to == clashTerritory) { "Move into the clashing territory" }
                    require2(m.from in state.territory(clashTerritory).adjacent) {
                        "Move from adjacent territories"
                    }
                    require2((m.owner ?: p) == p) { "Move your own clans" }
                    require2(state.territory(m.from).clansOf(p) >= m.count) { "Not enough clans" }
                }
            }

            "epic_tale_of_cuchulain" -> {
                val clash = state.clash ?: throw IllegalActionException("Only during a clash")
                val removals = t.removals ?: emptyList()
                require2(removals.sumOf { it.count } <= 2) { "Remove up to two exposed clans" }
                for (r in removals) {
                    val exposedCount = state.territory(clash.territory).clansOf(r.player) -
                        (clash.sheltered[r.player] ?: 0)
                    require2(r.count <= exposedCount) { "Only exposed clans can be removed" }
                }
            }

            else -> Unit // no up-front targets needed
        }
    }

    private fun validatePlacementCard(state: GameState, p: PlayerId, card: CardId, t: Targets) {
        when (card) {
            "epic_dagdas_harp" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                require2(state.territory(terr).present(p)) { "You are not present there" }
            }
            "epic_eriu" -> {
                for (pl in t.placements ?: emptyList()) {
                    val terr = state.territory(pl.territory)
                    require2(terr.present(p) && terr.sanctuaries > 0 && pl.count == 1) {
                        "Eriu: one clan per territory with a Sanctuary where you are present"
                    }
                }
                require2((t.placements ?: emptyList()).sumOf { it.count } <= 3) { "At most 3 clans" }
            }
            "epic_other_world" -> {
                val terr = t.territory ?: throw IllegalActionException("Choose a territory")
                val territory = state.territory(terr)
                require2(territory.present(p)) { "You are not present there" }
                val places = t.placements?.sumOf { it.count } ?: 0
                val removes = t.removals?.sumOf { it.count } ?: 0
                require2(places + removes <= minOf(3, territory.sanctuaries)) {
                    "One clan per Sanctuary, at most 3 in total"
                }
                for (r in t.removals ?: emptyList()) {
                    require2(r.player != p && territory.clansOf(r.player) >= r.count) {
                        "Remove opposing clans present there"
                    }
                }
                for (pl in t.placements ?: emptyList()) {
                    require2(pl.territory == terr) { "The Otherworld works in one territory" }
                }
            }
            "epic_nuada_silverhand" -> {
                for (pl in t.placements ?: emptyList()) {
                    val terr = state.territory(pl.territory)
                    require2(terr.chieftain == p) { "You must be chieftain there" }
                    val opponents = terr.clans.count { (o, c) -> o != p && c > 0 }
                    require2(pl.count <= opponents) { "One clan per opponent present" }
                }
            }
        }
    }

    // -------------------------------------------------------------- Resolution

    /** Applies the effect of a declared card (cancel windows already passed). */
    fun resolve(state: GameState, played: PlayedCard): GameState {
        val p = played.player
        val t = played.targets
        var st = state

        return when (played.card) {
            // ---------------------------------------------------- Action cards
            "bard" -> when (played.triskelTrigger) {
                TriskelTrigger.MANEUVER_REMOVED_CLANS -> st.gainDeed(p)
                else -> st.drawEpic(p).second
            }

            "citadel" -> {
                val terr = t.territory!!
                if (st.citadelSupply > 0) {
                    st = st.updateTerritory(terr) { it.copy(citadels = it.citadels + 1) }
                        .copy(citadelSupply = st.citadelSupply - 1)
                    st = st.log("A Citadel rises in ${st.territory(terr).tile.displayName}.")
                }
                val advId = st.territory(terr).tile.advantageCardId
                val adv = st.advantage.getValue(advId)
                if (adv.loc == AdvLoc.ON_TABLE) {
                    st.copy(advantage = st.advantage + (advId to AdvantageState(AdvLoc.IN_HAND, p)))
                        .addToHand(p, advId)
                } else if (adv.loc == AdvLoc.IN_HAND && adv.holder != p) {
                    st.takeFromHand(adv.holder!!, advId)
                        .copy(advantage = st.advantage + (advId to AdvantageState(AdvLoc.IN_HAND, p)))
                        .addToHand(p, advId)
                } else {
                    st
                }
            }

            "conquest" -> st.applyMoves(p, t.moves ?: emptyList(), mayClash = true)

            "craftsmen_peasants" -> {
                for (pl in t.placements ?: emptyList()) st = st.placeClans(p, pl.territory, pl.count)
                st
            }

            "druid" -> {
                if (st.actionDiscard.isEmpty()) {
                    st
                } else {
                    st.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Druid: take one discarded Action card into your hand.",
                            purpose = Purpose.DRUID_TAKE,
                            cards = st.actionDiscard,
                        )
                    }
                }
            }

            "emissaries" -> st.applyMoves(p, t.moves!!, mayClash = false)

            "exploration" -> {
                if (st.tileStack.isEmpty()) {
                    st.log("The island holds no more unexplored lands.")
                } else {
                    val tile = st.tileStack.first()
                    st.issueDecision { id ->
                        PendingDecision.PlaceNewTerritory(
                            id = id, player = st.brenn,
                            prompt = "Exploration: the Brenn chooses where " +
                                "${tile.displayName} is discovered (pick the 2-6 territories it touches).",
                            purpose = Purpose.EXPLORATION,
                            tile = tile,
                        )
                    }
                }
            }

            "festival" -> {
                val terr = t.territory!!
                st = st.placeClans(p, terr, 1)
                st = st.copy(festivalTerritory = terr)
                st.log("A Festival is held in ${st.territory(terr).tile.displayName}.")
            }

            "geis" -> {
                val about = played.aboutCard
                st = st.copy(
                    playStack = st.playStack.map {
                        if (it.card == about && it.stage == com.larson.inis.core.model.PlayStage.DECLARED) {
                            it.copy(canceled = true)
                        } else {
                            it
                        }
                    },
                )
                st.log("Geis! The ${CardDefs[about ?: ""].name} is ignored.", about)
            }

            "master_craftsman" -> when (played.triskelTrigger) {
                TriskelTrigger.AFTER_YOUR_EPIC_CARD -> {
                    st.issueDecision { id ->
                        PendingDecision.ChoosePlayer(
                            id = id, player = p,
                            prompt = "Master Craftsman: give the Epic Tale card to another player " +
                                "and gain a Deed.",
                            purpose = Purpose.MASTER_CRAFTSMAN_GIVE,
                            choices = st.players.indices.filter { it != p },
                            aboutCard = played.aboutCard,
                        )
                    }
                }
                else -> {
                    val hand = st.player(p).let { it.actionHand + it.advantageHand + it.epicHand }
                    if (hand.isEmpty()) {
                        st.drawEpic(p).second // clarification #10
                    } else {
                        st.issueDecision { id ->
                            PendingDecision.ChooseCard(
                                id = id, player = p,
                                prompt = "Master Craftsman: discard one card, then draw an Epic Tale card.",
                                purpose = Purpose.MASTER_CRAFTSMAN_DISCARD,
                                cards = hand,
                            )
                        }
                    }
                }
            }

            "migration" -> st.applyMoves(p, t.moves!!, mayClash = true)

            "new_alliance" -> {
                val terr = t.territory!!
                if (t.mode == "place") {
                    st.placeClans(p, terr, 1)
                } else {
                    val opp = t.player!!
                    // Replace is not a removal (clarification #3): no reaction windows.
                    st = st.removeClansToReserve(opp, terr, 1).placeClans(p, terr, 1)
                    st.log(
                        "${st.playerName(p)} replaces a ${st.playerName(opp)} clan in " +
                            st.territory(terr).tile.displayName + ".",
                    )
                }
            }

            "new_clans" -> {
                for (pl in t.placements ?: emptyList()) st = st.placeClans(p, pl.territory, pl.count)
                st
            }

            "raid" -> {
                val target = st.clash?.attack?.target
                if (target == null) {
                    st
                } else if (st.player(target).actionHand.isEmpty()) {
                    st.copy(
                        pendingRemovals = st.pendingRemovals +
                            PendingRemoval(target, st.clash!!.territory, "attack"),
                    )
                } else {
                    val (card, st2) = st.withRandom { rng -> st.player(target).actionHand.random(rng) }
                    st2.takeFromHand(target, card).addToHand(p, card)
                        .log("${st2.playerName(p)} raids an Action card from ${st2.playerName(target)}.")
                }
            }

            "sanctuary" -> {
                val terr = t.territory!!
                if (st.sanctuarySupply > 0) {
                    st = st.updateTerritory(terr) { it.copy(sanctuaries = it.sanctuaries + 1) }
                        .copy(sanctuarySupply = st.sanctuarySupply - 1)
                    st = st.log("A Sanctuary is built in ${st.territory(terr).tile.displayName}.")
                }
                st.drawEpic(p).second
            }

            "scouts_spies" -> {
                val opp = t.player!!
                st = st.log(
                    "${st.playerName(p)} scouts ${st.playerName(opp)}'s Action cards.",
                )
                st.applyMoves(p, t.moves ?: emptyList(), mayClash = true)
            }

            "warlord" -> when (played.triskelTrigger) {
                TriskelTrigger.MANEUVER_PERFORMED -> {
                    st = st.placeClans(p, st.clash!!.territory, 1)
                    val exposedPlayers = ClashResolver.involved(st)
                    if (exposedPlayers.isEmpty()) {
                        st
                    } else {
                        st.issueDecision { id ->
                            PendingDecision.ChoosePlayer(
                                id = id, player = p,
                                prompt = "Warlord: choose who performs the next maneuver.",
                                purpose = Purpose.WARLORD_NEXT_MANEUVER,
                                choices = exposedPlayers,
                            )
                        }
                    }
                }
                else -> st.copy(
                    pendingClashes = st.pendingClashes + PendingClash(t.territory!!, p),
                )
            }

            // ------------------------------------------------- Advantage cards
            "adv_misty_lands" -> {
                var st2 = st
                for (c in t.cards!!) st2 = st2.discardFromHand(p, c)
                val (drawn, st3) = st2.drawEpicRaw(t.cards!!.size)
                st2 = st3
                when {
                    drawn.isEmpty() -> st2
                    drawn.size == 1 -> st2.addToHand(p, drawn.first())
                    else -> st2.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Misty Lands: keep one Epic Tale card.",
                            purpose = Purpose.KEEP_ONE_DRAWN,
                            cards = drawn,
                        )
                    }
                }
            }

            "adv_plains" -> {
                st.applyMoves(p, t.moves!!, mayClash = true)
            }

            "adv_swamp" -> st.log("${st.playerName(p)} bides their time in the Swamp.")

            "adv_valley" -> {
                val choices = st.territories.filter { it.present(p) }.map { it.id }
                if (choices.isEmpty() || st.player(p).reserve == 0) {
                    st
                } else {
                    st.issueDecision { id ->
                        PendingDecision.ChooseTerritory(
                            id = id, player = p,
                            prompt = "Valley: place one clan where you are present.",
                            purpose = Purpose.VALLEY_PLACE,
                            choices = choices,
                        )
                    }
                }
            }

            "adv_salt_mine" -> {
                val victims = st.players.indices.filter {
                    it != p && st.player(it).actionHand.isNotEmpty()
                }
                if (victims.isEmpty()) {
                    st
                } else {
                    st.issueDecision { id ->
                        PendingDecision.ChoosePlayer(
                            id = id, player = p,
                            prompt = "Salt Mine: take a random Action card from which opponent?",
                            purpose = Purpose.SALT_MINE_TARGET,
                            choices = victims,
                        )
                    }
                }
            }

            "adv_cove" -> {
                val aside = st.setAsideAction
                if (aside == null) {
                    st
                } else {
                    st = st.addToHand(p, aside).copy(setAsideAction = null)
                    st = st.log("${st.playerName(p)} claims the set-aside Action card (Cove).")
                    st.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Cove: set aside one Action card from your hand.",
                            purpose = Purpose.COVE_SET_ASIDE,
                            cards = st.player(p).actionHand,
                        )
                    }
                }
            }

            "adv_lost_vale" -> {
                val vale = st.territories.first { it.tile == TileType.LOST_VALE }
                st.issueDecision { id ->
                    PendingDecision.Distribute(
                        id = id, player = p,
                        prompt = "Lost Vale: move any one clan from an adjacent territory into it.",
                        purpose = Purpose.LOST_VALE_MOVE,
                        territory = vale.id,
                        optional = true,
                    )
                }
            }

            "adv_meadows", "adv_gates_of_tir_na_nog" -> {
                // "Draw 1 more Epic Tale card, choose 1 to keep, and discard the rest."
                val justDrawn = played.aboutCard
                val (extra, st2) = st.drawEpicRaw(1)
                st = st2
                when {
                    extra.isEmpty() -> st
                    justDrawn == null ->
                        // No tracked original (deck was empty then): keep the new card.
                        st.addToHand(p, extra.first())
                    else -> st.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "${CardDefs[played.card].name}: keep one of the two cards.",
                            purpose = Purpose.KEEP_ONE_DRAWN,
                            cards = listOf(justDrawn, extra.first()),
                            aboutPlayer = p,
                        )
                    }
                }
            }

            "adv_highlands" -> {
                val exposedPlayers = ClashResolver.involved(st)
                if (exposedPlayers.isEmpty()) {
                    st
                } else {
                    st.issueDecision { id ->
                        PendingDecision.ChoosePlayer(
                            id = id, player = p,
                            prompt = "Highlands: choose who begins the clash resolution.",
                            purpose = Purpose.HIGHLANDS_STARTER,
                            choices = exposedPlayers,
                        )
                    }
                }
            }

            "adv_hills" -> {
                val clash = st.clash!!
                st = st.copy(clash = clash.copy(attack = clash.attack!!.copy(ignored = true)))
                st.log("The Hills shield ${st.playerName(p)}: the attack is ignored.")
            }

            "adv_iron_mine" -> {
                val clash = st.clash!!
                st = st.copy(clash = clash.copy(attack = clash.attack!!.copy(ironMine = true)))
                st.log("Iron Mine! The attack strikes twice as hard.")
            }

            "adv_mountains" -> {
                val tid = played.aboutTerritory
                st = st.copy(pendingTolls = st.pendingTolls.filterNot {
                    it.player == p && it.territory == tid
                })
                st.log("${st.playerName(p)} knows the mountain passes: no toll is paid.")
            }

            "adv_stone_circle" -> {
                val about = played.aboutCard!!
                if (about !in st.epicDiscard) {
                    st // the card never reached the discard (defensive)
                } else {
                    val circle = st.territories.first { it.tile == TileType.STONE_CIRCLE }
                    st = st.removeClansToReserve(p, circle.id, 1)
                    st = st.copy(epicDiscard = st.epicDiscard - about).addToHand(p, about)
                    st.log("${st.playerName(p)} reclaims an Epic Tale at the Stone Circle.")
                }
            }

            "adv_forest" -> st.drawEpic(p).second

            "adv_moor" -> st // handled by GameAction.PlayMoor

            // ------------------------------------------------- Epic Tale cards
            "epic_balors_eye" -> st.copy(
                pendingRemovals = st.pendingRemovals +
                    PendingRemoval(t.player!!, t.territory!!, "effect"),
            )

            "epic_battle_frenzy" -> {
                val clash = st.clash!!
                st = st.copy(clash = clash.copy(sheltered = emptyMap()))
                st.log("Battle Frenzy! All clans leave the Citadels, exposed.")
            }

            "epic_battle_of_moytura" -> {
                st = st.applyMoves(p, t.moves ?: emptyList(), mayClash = false)
                st.placeClans(p, st.clash!!.territory, 1)
            }

            "epic_breas_tyranny" -> st.applyMoves(p, t.moves!!, mayClash = false)

            "epic_cathbads_word" -> {
                st = st.copy(cathbadPlayer = p)
                st.issueDecision { id ->
                    PendingDecision.ChooseCard(
                        id = id, player = p,
                        prompt = "CathBad's Word: choose the Action card to set aside this Assembly.",
                        purpose = Purpose.CATHBAD_SET_ASIDE,
                        cards = CardDefs.actionDeck(st.playerCount),
                    )
                }
            }

            "epic_champions_share" -> {
                val aside = st.setAsideAction
                if (aside == null) {
                    st
                } else {
                    st.addToHand(p, aside).copy(setAsideAction = null)
                        .log("${st.playerName(p)} claims the set-aside Action card.")
                }
            }

            "epic_children_of_dana" -> st.placeClans(p, t.territory!!, 1)

            "epic_the_dagda" -> {
                val about = played.aboutCard
                st = st.copy(
                    playStack = st.playStack.map {
                        if (it.card == about && it.stage == com.larson.inis.core.model.PlayStage.DECLARED) {
                            it.copy(canceled = true)
                        } else {
                            it
                        }
                    },
                )
                st.log("The Dagda intervenes! The ${CardDefs[about ?: ""].name} is ignored.", about)
            }

            "epic_dagdas_cauldron" -> {
                val clash = st.clash!!
                val removal = st.pendingRemovals.firstOrNull()
                if (removal != null && removal.player == p) {
                    st = st.copy(pendingRemovals = st.pendingRemovals.drop(1))
                    st = st.updateTerritory(removal.territory) {
                        it.copy(
                            clans = (it.clans + (p to it.clansOf(p) - 1)).filterValues { v -> v > 0 },
                        )
                    }
                }
                st = st.copy(
                    clash = st.clash!!.copy(
                        cauldron = clash.cauldron + (p to (clash.cauldron[p] ?: 0) + 1),
                    ),
                )
                st = markRedirected(st, "epic_dagdas_cauldron")
                st.log("Dagda's Cauldron catches the fallen clan.")
            }

            "epic_dagdas_club" -> when (played.triskelTrigger) {
                TriskelTrigger.YOU_DECLARED_ATTACK -> {
                    val clash = st.clash!!
                    st = st.copy(
                        clash = clash.copy(attack = clash.attack!!.copy(attackerChooses = true)),
                    )
                    st.log("The Dagda's Club: the attacker chooses the outcome.")
                }
                else -> {
                    // "The clan is not removed."
                    st = st.copy(pendingRemovals = st.pendingRemovals.drop(1))
                    st.log("The Dagda's Club protects the clan: it is not removed.")
                }
            }

            "epic_dagdas_harp" -> {
                val others = st.player(p).epicHand.size // this card already left the hand
                st.placeClans(p, t.territory!!, minOf(3, others))
            }

            "epic_deirdres_beauty" -> {
                var st2 = st
                val revealed = mutableListOf<CardId>()
                for (opp in st.turnOrder(st.nextPlayer(p)).filter { it != p }) {
                    val hand = st2.player(opp).epicHand
                    if (hand.isEmpty()) continue
                    val (card, st3) = st2.withRandom { rng -> hand.random(rng) }
                    st2 = st3.log("${st2.playerName(opp)} reveals an Epic Tale card.")
                    revealed += card
                }
                if (revealed.isEmpty()) {
                    deirdreRemoveOwnClan(st2, p)
                } else {
                    st2.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Deirdre's Beauty: take one revealed card (the others are discarded).",
                            purpose = Purpose.DEIRDRE_PICK,
                            cards = revealed,
                        )
                    }
                }
            }

            "epic_diarmuid_and_grainne" -> {
                val removal = st.pendingRemovals.firstOrNull()
                    ?: return st // defensive: the removal disappeared
                st = st.copy(pendingRemovals = st.pendingRemovals.drop(1))
                val choices = st.territories
                    .filter { it.id != removal.territory && it.present(p) }
                    .map { it.id }
                if (choices.isEmpty()) {
                    // Nowhere to flee: the clan is removed after all.
                    st.updateTerritory(removal.territory) {
                        it.copy(clans = (it.clans + (p to it.clansOf(p) - 1)).filterValues { v -> v > 0 })
                    }.updatePlayer(p) { it.copy(reserve = it.reserve + 1) }
                } else {
                    // The clan stays on the board until its destination is chosen.
                    st.issueDecision { id ->
                        PendingDecision.ChooseTerritory(
                            id = id, player = p,
                            prompt = "Diarmuid and Grainne: the clan escapes to a territory where " +
                                "you are present.",
                            purpose = Purpose.DIARMUID_PLACE,
                            choices = choices,
                            about = removal.territory,
                        )
                    }
                }
            }

            "epic_eriu" -> {
                for (pl in t.placements ?: emptyList()) st = st.placeClans(p, pl.territory, pl.count)
                st
            }

            "epic_fianna" -> st.applyFiannaMove(p, t)

            "epic_kernunos_sanctuary" -> {
                val terr = t.territory!!
                st = st.placeClans(p, terr, 1)
                if (st.sanctuarySupply > 0) {
                    st = st.updateTerritory(terr) { it.copy(sanctuaries = it.sanctuaries + 1) }
                        .copy(sanctuarySupply = st.sanctuarySupply - 1)
                    st = st.log("Kernunos' Sanctuary rises in ${st.territory(terr).tile.displayName}.")
                }
                st
            }

            "epic_lug_samildanach" -> {
                val about = played.aboutCard
                if (about != null && about in st.actionDiscard) {
                    st.copy(actionDiscard = st.actionDiscard - about).addToHand(p, about)
                        .log("Lug Samildanach reclaims the ${CardDefs[about].name}.", about)
                } else {
                    st
                }
            }

            "epic_lugs_spear" -> {
                st = st.copy(clash = st.clash!!.copy(noTriskels = true))
                st.log("Lug's Spear gleams: no Triskel cards during this clash.")
            }

            "epic_maeves_wealth" -> {
                val givers = st.turnOrder(st.nextPlayer(p)).filter {
                    it != p && st.player(it).actionHand.isNotEmpty()
                }
                if (givers.isEmpty()) {
                    st
                } else {
                    // effectScratch = pending givers + [-1] + givers owed a card back.
                    st = st.copy(effectScratch = givers + listOf(-1))
                    nextMaeveGive(st, p)
                }
            }

            "epic_manannans_horses" -> st.applyMoves(p, t.moves ?: emptyList(), mayClash = true)

            "epic_morrigan" -> {
                if (t.mode == "flip") {
                    st = st.copy(clockwise = !st.clockwise)
                    st = st.log("The Morrigan flips the Flock of Crows.")
                    st = AssemblyPhase.gatesOfTirNaNog(st)
                }
                if (t.territory != null) {
                    st = st.copy(
                        pendingClashes = st.pendingClashes + PendingClash(t.territory, t.player!!),
                    )
                }
                st
            }

            "epic_nuada_silverhand" -> {
                for (pl in t.placements ?: emptyList()) st = st.placeClans(p, pl.territory, pl.count)
                st
            }

            "epic_oengus_ploy" -> {
                st = st.copy(nextTurnOverride = p)
                st.log("Oengus's Ploy: ${st.playerName(p)} seizes the next turn.")
            }

            "epic_ogmas_eloquence" -> {
                st = st.log("Ogma's Eloquence: the clash ends at once.")
                ClashResolver.beginEnding(st)
            }

            "epic_other_world" -> {
                for (pl in t.placements ?: emptyList()) st = st.placeClans(p, pl.territory, pl.count)
                for (r in t.removals ?: emptyList()) {
                    repeat(r.count) {
                        st = st.copy(
                            pendingRemovals = st.pendingRemovals +
                                PendingRemoval(r.player, t.territory!!, "effect"),
                        )
                    }
                }
                st
            }

            "epic_stone_of_fal" -> {
                val capital = st.capital
                if (capital == null) st else st.placeClans(p, capital.id, 2)
            }

            "epic_strengs_resolve" -> st.gainDeed(p)

            "epic_tailtus_land" -> {
                val drawn = st.tileStack.take(3)
                if (drawn.isEmpty()) {
                    st.log("No lands remain to be found.")
                } else {
                    st = st.copy(tileStack = st.tileStack.drop(3), effectTiles = drawn)
                    st.issueDecision { id ->
                        PendingDecision.ChooseOption(
                            id = id, player = p,
                            prompt = "Tailtu's Land: choose which territory to bring into play.",
                            purpose = "tailtu_pick",
                            options = drawn.map { it.assetId },
                        )
                    }
                }
            }

            "epic_tale_of_cuchulain" -> {
                val clash = st.clash!!
                for (r in t.removals ?: emptyList()) {
                    repeat(r.count) {
                        st = st.copy(
                            pendingRemovals = st.pendingRemovals +
                                PendingRemoval(r.player, clash.territory, "maneuver"),
                        )
                    }
                }
                st
            }

            "epic_tuans_memory" -> {
                val (drawn, st2) = st.drawEpicRaw(3)
                st = st2
                when {
                    drawn.isEmpty() -> st
                    drawn.size == 1 -> st.addToHand(p, drawn.first())
                    else -> st.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Tuan's Memory: keep one Epic Tale card.",
                            purpose = Purpose.TUAN_KEEP,
                            cards = drawn,
                        )
                    }
                }
            }

            else -> throw IllegalActionException("No effect implemented for ${played.card}")
        }
    }

    // ------------------------------------------------- Card follow-up decisions

    /** Handles ChooseCard / ChooseTerritory / ChoosePlayer / ChooseOption / Distribute /
     *  PlaceNewTerritory answers that belong to card effects. */
    fun applyCardDecision(
        state: GameState,
        decision: PendingDecision,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state.copy(decisions = emptyList())
        return when (decision) {
            is PendingDecision.ChooseCard -> applyChooseCard(st, decision, p, t)
            is PendingDecision.ChooseTerritory -> applyChooseTerritory(st, decision, p, t)
            is PendingDecision.ChoosePlayer -> applyChoosePlayer(st, decision, p, t)
            is PendingDecision.ChooseOption -> applyChooseOption(st, decision, p, t)
            is PendingDecision.Distribute -> applyDistribute(st, decision, p, t)
            is PendingDecision.PlaceNewTerritory -> applyPlaceNewTerritory(st, decision, p, t)
            else -> throw IllegalActionException("Unhandled decision ${decision::class.simpleName}")
        }
    }

    private fun applyChooseCard(
        state: GameState,
        d: PendingDecision.ChooseCard,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        if (d.optional && t.option == "decline") return st
        val card = t.card ?: throw IllegalActionException("Choose a card")
        require2(card in d.cards) { "Card not among the choices" }

        return when (d.purpose) {
            Purpose.DRUID_TAKE ->
                st.copy(actionDiscard = st.actionDiscard - card).addToHand(p, card)
                    .log("${st.playerName(p)} retrieves an Action card (Druid).")

            Purpose.TUAN_KEEP, Purpose.KEEP_ONE_DRAWN -> {
                // Chosen card to hand (if not already there); the rest to the discard.
                val inHand = card in st.player(p).epicHand
                if (!inHand) st = st.addToHand(p, card)
                for (other in d.cards.filter { it != card }) {
                    st = if (other in st.player(p).epicHand) {
                        st.takeFromHand(p, other).copy(epicDiscard = st.epicDiscard + other)
                    } else {
                        st.copy(epicDiscard = st.epicDiscard + other)
                    }
                }
                st
            }

            Purpose.DEIRDRE_PICK -> {
                // The chosen card moves from its owner's hand to p; others are discarded.
                for (revealed in d.cards) {
                    val owner = st.players.indices.firstOrNull { o ->
                        revealed in st.player(o).epicHand
                    }
                    if (owner != null) {
                        st = st.takeFromHand(owner, revealed)
                        st = if (revealed == card) {
                            st.addToHand(p, revealed)
                        } else {
                            st.copy(epicDiscard = st.epicDiscard + revealed)
                        }
                    }
                }
                deirdreRemoveOwnClan(st, p)
            }

            Purpose.SALT_MINE_GIVE -> {
                val opp = d.aboutPlayer!!
                st.takeFromHand(p, card).addToHand(opp, card)
                    .log("${st.playerName(p)} hands an Action card back to ${st.playerName(opp)}.")
            }

            Purpose.MAEVE_GIVE -> {
                // Giver p hands the chosen card to the Maeve player, then moves behind
                // the sentinel (owed a give-back).
                val maeve = d.aboutPlayer!!
                st = st.takeFromHand(p, card).addToHand(maeve, card)
                st = st.log("${st.playerName(p)} gives an Action card to ${st.playerName(maeve)}.")
                st = st.copy(effectScratch = st.effectScratch - p + p)
                nextMaeveGive(st, maeve)
            }

            Purpose.MAEVE_GIVE_BACK -> {
                val giver = d.aboutPlayer!!
                st = st.takeFromHand(p, card).addToHand(giver, card)
                st = st.log("${st.playerName(p)} returns an Action card to ${st.playerName(giver)}.")
                nextMaeveGiveBack(st, p)
            }

            Purpose.COVE_SET_ASIDE, Purpose.CATHBAD_SWAP ->
                st.takeFromHand(p, card).copy(setAsideAction = card)
                    .let {
                        if (d.purpose == Purpose.CATHBAD_SWAP) SeasonPhase.begin(it.copy(assemblyStep = 0))
                        else it
                    }

            Purpose.CATHBAD_SET_ASIDE ->
                st.copy(setAsideAction = card, actionDeck = st.actionDeck - card)
                    .log("An Action card is quietly set aside (CathBad's Word).")

            Purpose.MASTER_CRAFTSMAN_DISCARD -> {
                st = st.discardFromHand(p, card)
                st.drawEpic(p).second
            }

            Purpose.MOUNTAINS_TOLL_DISCARD -> {
                st = st.discardFromHand(p, card)
                st.log("${st.playerName(p)} pays the Mountains' toll with an Action card.")
            }

            else -> throw IllegalActionException("Unknown card choice ${d.purpose}")
        }
    }

    private fun applyChooseTerritory(
        state: GameState,
        d: PendingDecision.ChooseTerritory,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        if (d.optional && t.option == "decline") return st
        val terr = t.territory ?: throw IllegalActionException("Choose a territory")
        require2(terr in d.choices) { "Territory not among the choices" }

        return when (d.purpose) {
            Purpose.VALLEY_PLACE -> st.placeClans(p, terr, 1)

            Purpose.DIARMUID_PLACE -> {
                // Move the rescued clan directly (no clash, no toll — it is "placed").
                val source = d.about!!
                st.updateTerritory(source) {
                    it.copy(clans = (it.clans + (p to it.clansOf(p) - 1)).filterValues { v -> v > 0 })
                }.updateTerritory(terr) { it.copy(clans = it.clans + (p to it.clansOf(p) + 1)) }
                    .log("The clan escapes to ${st.territory(terr).tile.displayName}.")
            }

            Purpose.DEIRDRE_REMOVE -> st.copy(
                pendingRemovals = st.pendingRemovals + PendingRemoval(p, terr, "effect"),
            )

            else -> throw IllegalActionException("Unknown territory choice ${d.purpose}")
        }
    }

    private fun applyChoosePlayer(
        state: GameState,
        d: PendingDecision.ChoosePlayer,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        val chosen = t.player ?: throw IllegalActionException("Choose a player")
        require2(chosen in d.choices) { "Player not among the choices" }

        return when (d.purpose) {
            Purpose.WARLORD_NEXT_MANEUVER, Purpose.HIGHLANDS_STARTER ->
                st.copy(clash = st.clash!!.copy(nextChooser = chosen))

            Purpose.SALT_MINE_TARGET -> {
                val (card, st2) = st.withRandom { rng -> st.player(chosen).actionHand.random(rng) }
                st = st2.takeFromHand(chosen, card).addToHand(p, card)
                st = st.log("${st.playerName(p)} snatches an Action card from ${st.playerName(chosen)}.")
                st.issueDecision { id ->
                    PendingDecision.ChooseCard(
                        id = id, player = p,
                        prompt = "Salt Mine: give one of your Action cards back " +
                            "(the taken card is allowed).",
                        purpose = Purpose.SALT_MINE_GIVE,
                        cards = st.player(p).actionHand,
                        aboutPlayer = chosen,
                    )
                }
            }

            Purpose.MASTER_CRAFTSMAN_GIVE -> {
                // The epic card was already discarded when this window fired.
                val epicCard = d.aboutCard
                if (epicCard != null && epicCard in st.epicDiscard) {
                    st = st.copy(epicDiscard = st.epicDiscard - epicCard).addToHand(chosen, epicCard)
                    st = st.gainDeed(p)
                    st = st.log(
                        "${st.playerName(p)} gifts ${CardDefs[epicCard].name} to " +
                            "${st.playerName(chosen)} and gains a Deed.",
                        epicCard,
                    )
                }
                st
            }

            else -> throw IllegalActionException("Unknown player choice ${d.purpose}")
        }
    }

    private fun applyChooseOption(
        state: GameState,
        d: PendingDecision.ChooseOption,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        val option = t.option ?: throw IllegalActionException("Choose an option")
        require2(option in d.options) { "Unknown option" }

        return when (d.purpose) {
            Purpose.MOUNTAINS_TOLL -> {
                val toll = st.pendingTolls.first()
                st = st.copy(pendingTolls = st.pendingTolls.drop(1))
                if (option == "discard") {
                    st.issueDecision { id ->
                        PendingDecision.ChooseCard(
                            id = id, player = p,
                            prompt = "Mountains: choose the Action card to discard as toll.",
                            purpose = Purpose.MOUNTAINS_TOLL_DISCARD,
                            cards = st.player(p).actionHand,
                        )
                    }
                } else {
                    st.copy(
                        pendingRemovals = st.pendingRemovals +
                            PendingRemoval(toll.player, toll.territory, "toll"),
                    )
                }
            }

            Purpose.DAGDAS_CLUB_ATTACK -> ClashResolver.applyClubChoice(st, t)

            "tailtu_pick" -> {
                val tile = st.effectTiles.first { it.assetId == option }
                val rest = st.effectTiles.filter { it != tile }
                st = st.copy(effectTiles = emptyList(), tileStack = st.tileStack + rest)
                st.issueDecision { id ->
                    PendingDecision.PlaceNewTerritory(
                        id = id, player = p,
                        prompt = "Tailtu's Land: choose where ${tile.displayName} enters play " +
                            "(pick the 2-6 territories it touches).",
                        purpose = Purpose.TAILTU,
                        tile = tile,
                    )
                }
            }

            else -> throw IllegalActionException("Unknown option choice ${d.purpose}")
        }
    }

    private fun applyDistribute(
        state: GameState,
        d: PendingDecision.Distribute,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        if (d.optional && t.option == "decline") return st

        return when (d.purpose) {
            Purpose.LOST_VALE_MOVE -> {
                val vale = d.territory!!
                val m = t.moves?.singleOrNull() ?: throw IllegalActionException("Choose one clan")
                require2(m.to == vale && m.count == 1) { "Move one clan into the Lost Vale" }
                require2(m.from in st.territory(vale).adjacent) { "From an adjacent territory" }
                val owner = m.owner ?: p
                require2(st.territory(m.from).clansOf(owner) >= 1) { "No such clan" }
                st.applyMoves(p, listOf(m.copy(owner = owner)), mayClash = false)
            }

            Purpose.TAILTU -> {
                val m = t.moves?.singleOrNull()
                if (m == null) {
                    st
                } else {
                    require2(m.to == d.territory && m.count == 1 && (m.owner ?: p) == p) {
                        "Move one of your clans into the new territory"
                    }
                    require2(m.from in st.territory(d.territory!!).adjacent) { "From an adjacent territory" }
                    st.applyMoves(p, listOf(m.copy(owner = p)), mayClash = false)
                }
            }

            else -> throw IllegalActionException("Unknown distribution ${d.purpose}")
        }
    }

    private fun applyPlaceNewTerritory(
        state: GameState,
        d: PendingDecision.PlaceNewTerritory,
        p: PlayerId,
        t: Targets,
    ): GameState {
        var st = state
        val adjacency = t.adjacency ?: throw IllegalActionException("Choose adjacent territories")
        require2(adjacency.size in 2..BoardLayout.MAX_NEIGHBORS) {
            "A new territory touches 2 to ${BoardLayout.MAX_NEIGHBORS} territories"
        }
        require2(adjacency.toSet().size == adjacency.size) { "Duplicate adjacency" }
        for (a in adjacency) {
            require2(st.territories.any { it.id == a }) { "Unknown territory $a" }
        }
        val cell = BoardLayout.placementCellFor(st, adjacency)
            ?: throw IllegalActionException(
                "No free space of the hex grid touches exactly those territories",
            )

        val tile = d.tile
        val newId = st.nextTerritoryId
        val startingSanctuary = tile.startsWithSanctuary && st.sanctuarySupply > 0
        var territory = Territory(
            id = newId, tile = tile, adjacent = adjacency.toSet(), hexQ = cell.q, hexR = cell.r,
            sanctuaries = if (startingSanctuary) 1 else 0,
        )
        st = st.copy(
            territories = st.territories.map {
                if (it.id in adjacency) it.copy(adjacent = it.adjacent + newId) else it
            } + territory,
            nextTerritoryId = newId + 1,
            tileStack = if (d.purpose == Purpose.EXPLORATION) st.tileStack.drop(1) else st.tileStack,
            advantage = st.advantage + (tile.advantageCardId to AdvantageState(AdvLoc.ON_TABLE)),
            sanctuarySupply = st.sanctuarySupply - if (startingSanctuary) 1 else 0,
        )
        st = st.log("${tile.displayName} is discovered!")
        if (startingSanctuary) {
            st = st.log("${tile.displayName} begins play with a Sanctuary.")
        }

        return when (d.purpose) {
            Purpose.EXPLORATION -> {
                // The card's player (not necessarily the Brenn) places one clan there.
                val owner = st.playStack.lastOrNull { it.card == "exploration" }?.player ?: p
                st.placeClans(owner, newId, 1)
            }
            Purpose.TAILTU -> {
                val owner = st.playStack.lastOrNull { it.card == "epic_tailtus_land" }?.player ?: p
                val hasAdjacentClan = st.territory(newId).adjacent.any {
                    st.territory(it).clansOf(owner) > 0
                }
                if (!hasAdjacentClan) {
                    st
                } else {
                    st.issueDecision { id ->
                        PendingDecision.Distribute(
                            id = id, player = owner,
                            prompt = "Tailtu's Land: you may move one of your clans from an " +
                                "adjacent territory into ${tile.displayName}.",
                            purpose = Purpose.TAILTU,
                            territory = newId,
                            optional = true,
                        )
                    }
                }
            }
            else -> st
        }
    }

    // ---------------------------------------------------------------- Helpers

    internal fun GameState.gainDeed(p: PlayerId): GameState =
        if (deedSupply <= 0) {
            this
        } else {
            updatePlayer(p) { it.copy(deeds = it.deeds + 1) }
                .copy(deedSupply = deedSupply - 1)
                .log("${playerName(p)} gains a Deed.")
        }

    /** Draws up to [n] Epic Tale cards without putting them in a hand (pick-one flows). */
    internal fun GameState.drawEpicRaw(n: Int): Pair<List<CardId>, GameState> {
        var st = this
        val drawn = mutableListOf<CardId>()
        repeat(n) {
            if (st.epicDeck.isEmpty() && st.epicDiscard.isNotEmpty()) {
                val (shuffled, st2) = st.withRandom { rng -> st.epicDiscard.shuffled(rng) }
                st = st2.copy(epicDeck = shuffled, epicDiscard = emptyList())
            }
            st.epicDeck.firstOrNull()?.let {
                drawn += it
                st = st.copy(epicDeck = st.epicDeck.drop(1))
            }
        }
        return drawn to st
    }

    private fun GameState.issueDecision(build: (Long) -> PendingDecision): GameState {
        val (id, st) = allocDecisionId()
        return st.copy(decisions = st.decisions + build(id))
    }

    /** Marks the play-stack entry for [card] as redirected so it is not discarded. */
    private fun markRedirected(state: GameState, card: CardId): GameState = state.copy(
        playStack = state.playStack.map {
            if (it.card == card) it.copy(redirected = true) else it
        },
    )

    private fun deirdreRemoveOwnClan(state: GameState, p: PlayerId): GameState {
        val choices = state.territories.filter { it.present(p) }.map { it.id }
        if (choices.isEmpty()) return state
        return state.issueDecision { id ->
            PendingDecision.ChooseTerritory(
                id = id, player = p,
                prompt = "Deirdre's Beauty: remove one of your clans from any territory.",
                purpose = Purpose.DEIRDRE_REMOVE,
                choices = choices,
            )
        }
    }

    /** effectScratch = [pending givers…, -1, givers owed a give-back…]. */
    private fun nextMaeveGive(state: GameState, maeve: PlayerId): GameState {
        var st = state
        val sep = st.effectScratch.indexOf(-1)
        var pending = st.effectScratch.take(sep)

        // Skip anyone whose hand emptied in the meantime ("each player who can").
        while (pending.isNotEmpty() && st.player(pending.first()).actionHand.isEmpty()) {
            pending = pending.drop(1)
        }
        st = st.copy(effectScratch = pending + st.effectScratch.drop(sep))

        val giver = pending.firstOrNull()
            ?: return nextMaeveGiveBack(st.copy(effectScratch = st.effectScratch.drop(1)), maeve)
        return st.issueDecision { id ->
            PendingDecision.ChooseCard(
                id = id, player = giver,
                prompt = "Maeve's Wealth: give one Action card to ${st.playerName(maeve)}.",
                purpose = Purpose.MAEVE_GIVE,
                cards = st.player(giver).actionHand,
                aboutPlayer = maeve,
            )
        }
    }

    private fun nextMaeveGiveBack(state: GameState, maeve: PlayerId): GameState {
        var st = state
        val giver = st.effectScratch.firstOrNull() ?: return st
        st = st.copy(effectScratch = st.effectScratch.drop(1))
        if (st.player(maeve).actionHand.isEmpty()) return st.copy(effectScratch = emptyList())
        return st.issueDecision { id ->
            PendingDecision.ChooseCard(
                id = id, player = maeve,
                prompt = "Maeve's Wealth: return one Action card to ${st.playerName(giver)}.",
                purpose = Purpose.MAEVE_GIVE_BACK,
                cards = st.player(maeve).actionHand,
                aboutPlayer = giver,
            )
        }
    }

    private fun GameState.applyFiannaMove(p: PlayerId, t: Targets): GameState {
        var st = this
        val clash = st.clash!!
        val moves = t.moves!!
        val total = moves.sumOf { it.count }
        val inTerritory = st.territory(clash.territory).clansOf(p)
        require2(total in 1..inTerritory) { "Not enough clans" }

        // Moving sheltered clans vacates their Citadels. The player picks how many of the
        // moved clans come out of shelter (t.count); without a choice, exposed leave first.
        val sheltered = clash.sheltered[p] ?: 0
        val exposedCount = inTerritory - sheltered
        val fromShelter = t.count ?: maxOf(0, total - exposedCount)
        require2(fromShelter in 0..minOf(total, sheltered) && total - fromShelter <= exposedCount) {
            "Invalid split between exposed and protected clans"
        }
        if (fromShelter > 0) {
            st = st.copy(
                clash = clash.copy(
                    sheltered = clash.sheltered + (p to (clash.sheltered[p] ?: 0) - fromShelter),
                ),
            )
        }
        return st.applyMoves(p, moves.map { it.copy(owner = p) }, mayClash = false)
    }
}
