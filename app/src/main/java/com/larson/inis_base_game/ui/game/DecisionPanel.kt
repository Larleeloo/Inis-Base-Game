package com.larson.inis_base_game.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.engine.BoardLayout
import com.larson.inis.core.engine.ClashResolver
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Placement
import com.larson.inis.core.model.Removal
import com.larson.inis.core.model.Targets

/**
 * Renders the pending decision for the viewing seat and turns taps into [Targets]
 * answers. Card plays route through [PlayWizard]; everything else is answered inline.
 */
@Composable
fun DecisionPanel(
    state: GameState,
    decision: PendingDecision,
    wizard: PlayWizard?,
    ui: GameUiController,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
    ) {
        if (wizard != null) {
            WizardPanel(state, wizard, ui)
            return@Column
        }

        Text(
            decision.prompt,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )

        when (decision) {
            is PendingDecision.ChooseCapital ->
                TerritoryChips(state, decision.choices) { ui.answer(Targets.territory(it)) }

            is PendingDecision.PlaceInitialClan ->
                TerritoryChips(state, state.territories.map { it.id }) {
                    ui.answer(Targets.territory(it))
                }

            is PendingDecision.SeasonTurn -> SeasonTurnPanel(state, decision, ui)

            is PendingDecision.PlaceTwoClans -> PlaceClansPanel(state, decision, ui)

            is PendingDecision.DraftPick -> DraftPanel(decision, ui)

            is PendingDecision.TriskelWindow -> {
                CardRow(decision.cards, ui.pickedCards) { ui.togglePickedCard(it) }
                Row {
                    ActionButton(
                        "Play",
                        enabled = ui.pickedCards.size == 1,
                    ) { ui.answer(Targets(option = "play", card = ui.pickedCards.first())) }
                    ActionButton("Decline") { ui.answer(Targets.option("decline")) }
                }
            }

            is PendingDecision.ChooseCard -> {
                CardRow(decision.cards, ui.pickedCards) { ui.togglePickedCard(it) }
                Row {
                    ActionButton("Choose", enabled = ui.pickedCards.size == 1) {
                        ui.answer(Targets.card(ui.pickedCards.first()))
                    }
                    if (decision.optional) {
                        ActionButton("Decline") { ui.answer(Targets.option("decline")) }
                    }
                }
            }

            is PendingDecision.ChooseTerritory -> {
                TerritoryChips(state, decision.choices) { ui.answer(Targets.territory(it)) }
                if (decision.optional) {
                    ActionButton("Decline") { ui.answer(Targets.option("decline")) }
                }
            }

            is PendingDecision.ChoosePlayer ->
                PlayerChips(state, decision.choices) { ui.answer(Targets.player(it)) }

            is PendingDecision.ChooseOption ->
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (opt in decision.options) {
                        ActionButton(optionLabel(opt)) { ui.answer(Targets.option(opt)) }
                    }
                }

            is PendingDecision.PlaceNewTerritory -> {
                Text(
                    "Tap the 2-6 territories ${decision.tile.displayName} will touch. " +
                        "The tile slots into the hex grid cell matching your selection.",
                    fontSize = 12.sp,
                )
                val picked = ui.pickedTerritories
                val fits = picked.size >= 2 &&
                    BoardLayout.placementCellFor(state, picked) != null
                Text(
                    when {
                        picked.size < 2 -> "Selected: ${picked.size} (pick at least 2)"
                        fits -> "Selected: ${picked.size} — the tile fits (previewed on the board)."
                        else -> "Selected: ${picked.size} — no free hex touches exactly " +
                            "those territories."
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                ActionButton("Confirm placement", enabled = fits) {
                    ui.answer(Targets(adjacency = picked.toList()))
                }
            }

            is PendingDecision.Distribute -> DistributePanel(state, decision, ui)

            is PendingDecision.CitadelOption -> Row {
                ActionButton("Shelter a clan") { ui.answer(Targets.option("shelter")) }
                ActionButton("Decline") { ui.answer(Targets.option("decline")) }
            }

            is PendingDecision.Maneuver -> ManeuverPanel(state, decision, ui)

            is PendingDecision.AttackResponse -> {
                val hand = state.player(decision.player).actionHand
                if (decision.canDiscard && hand.isNotEmpty()) {
                    Text("Discard which Action card?", fontSize = 12.sp)
                    CardRow(hand, ui.pickedCards) { ui.togglePickedCard(it) }
                    ActionButton("Discard it", enabled = ui.pickedCards.size == 1) {
                        ui.answer(Targets(option = "discard", card = ui.pickedCards.first()))
                    }
                }
                if (decision.canRemove) {
                    ActionButton("Remove an exposed clan") { ui.answer(Targets.option("remove")) }
                }
            }

            is PendingDecision.EndClashVote -> Row {
                ActionButton("Agree to end") { ui.answer(Targets.option("agree")) }
                ActionButton("Refuse") { ui.answer(Targets.option("refuse")) }
            }

            is PendingDecision.ChooseNextClash ->
                TerritoryChips(state, decision.choices) { ui.answer(Targets.territory(it)) }

            is PendingDecision.CauldronReturn -> {
                Stepper(ui.count, 0, decision.max, { ui.count = it }, label = "Clans to return")
                ActionButton("Confirm") { ui.answer(Targets(count = ui.count)) }
            }
        }
    }
}

// --------------------------------------------------------------- Sub-panels

@Composable
private fun SeasonTurnPanel(
    state: GameState,
    decision: PendingDecision.SeasonTurn,
    ui: GameUiController,
) {
    Row {
        if (!decision.mustPlaySeasonCard) {
            ActionButton("Pass") { ui.answer(Targets.option("pass")) }
        }
        if (decision.canTakePretender) {
            ActionButton("Take Pretender token") { ui.answer(Targets.option("pretender")) }
        }
    }
    Text(
        "Tap a card below to play it.",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PlaceClansPanel(
    state: GameState,
    decision: PendingDecision.PlaceTwoClans,
    ui: GameUiController,
) {
    val needed = minOf(2, state.player(decision.player).reserve)
    val placed = ui.placements.sumOf { it.count }
    Text("Tap territories on the board ($placed of $needed placed).", fontSize = 12.sp)
    ActionButton("Confirm", enabled = placed == needed) {
        ui.answer(Targets(placements = ui.placements.toList()))
    }
}

@Composable
private fun DraftPanel(decision: PendingDecision.DraftPick, ui: GameUiController) {
    CardRow(decision.pack, ui.pickedCards) { ui.togglePickedCard(it) }
    ActionButton(
        "Keep ${decision.picks}",
        enabled = ui.pickedCards.size == decision.picks,
    ) { ui.answer(Targets(cards = ui.pickedCards.toList())) }
}

@Composable
private fun ManeuverPanel(
    state: GameState,
    decision: PendingDecision.Maneuver,
    ui: GameUiController,
) {
    when (ui.maneuverStage) {
        "attack" -> {
            Text("Attack whom?", fontSize = 12.sp)
            PlayerChips(state, decision.attackTargets) {
                ui.answer(Targets(option = "attack", player = it))
            }
            ActionButton("Back") { ui.maneuverStage = null }
        }

        "withdraw" -> {
            val dests = ClashResolver.withdrawDestinations(state, decision.player)
            MoveBuilder(
                state = state,
                sources = listOf(decision.territory),
                destinations = { dests },
                maxTotal = exposedOf(state, decision.player),
                ui = ui,
            )
            Row {
                ActionButton("Withdraw", enabled = ui.moves.isNotEmpty()) {
                    ui.answer(Targets(option = "withdraw", moves = ui.moves.toList()))
                }
                ActionButton("Back") { ui.maneuverStage = null; ui.moves.clear() }
            }
        }

        "epic" -> {
            EpicManeuverPanel(state, decision, ui)
        }

        else -> Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (decision.attackTargets.isNotEmpty()) {
                ActionButton("Attack") { ui.maneuverStage = "attack" }
            }
            if (decision.canWithdraw) {
                ActionButton("Withdraw") { ui.maneuverStage = "withdraw" }
            }
            if (decision.epicManeuvers.isNotEmpty()) {
                ActionButton("Epic Tale") { ui.maneuverStage = "epic" }
            }
            if (decision.canProposeEnd) {
                ActionButton("Propose to end the clash") {
                    ui.answer(Targets.option("propose_end"))
                }
            }
        }
    }
}

@Composable
private fun EpicManeuverPanel(
    state: GameState,
    decision: PendingDecision.Maneuver,
    ui: GameUiController,
) {
    val chosen = ui.pickedCards.firstOrNull()
    if (chosen == null) {
        CardRow(decision.epicManeuvers, ui.pickedCards) { ui.togglePickedCard(it) }
        ActionButton("Back") { ui.maneuverStage = null }
        return
    }
    when (chosen) {
        "epic_ogmas_eloquence" -> {
            ActionButton("End the clash (Ogma's Eloquence)") {
                ui.answer(Targets(option = "epic", card = chosen))
            }
        }
        "epic_fianna" -> {
            val clash = state.clash ?: return
            val inTerritory = state.territory(clash.territory).clansOf(decision.player)
            val sheltered = clash.sheltered[decision.player] ?: 0
            MoveBuilder(
                state = state,
                sources = listOf(clash.territory),
                destinations = { state.territory(clash.territory).adjacent.toList() },
                maxTotal = inTerritory,
                singleDestination = true,
                ui = ui,
            )
            // "Either exposed or protected": the player picks how many of the moved
            // clans come out of their Citadels.
            val total = ui.moves.sumOf { it.count }
            val minShelter = maxOf(0, total - (inTerritory - sheltered))
            val maxShelter = minOf(sheltered, total)
            val fromShelter = ui.count.coerceIn(minShelter, maxShelter)
            if (sheltered > 0 && total > 0) {
                Text(
                    "Riding out: ${total - fromShelter} exposed, $fromShelter from the Citadels.",
                    fontSize = 12.sp,
                )
                Stepper(
                    fromShelter, minShelter, maxShelter,
                    { ui.count = it },
                    label = "From Citadels",
                )
            }
            ActionButton("Ride out (Fianna)", enabled = ui.moves.isNotEmpty()) {
                ui.answer(
                    Targets(
                        option = "epic", card = chosen, moves = ui.moves.toList(),
                        count = if (sheltered > 0) fromShelter else null,
                    ),
                )
            }
        }
        "epic_battle_of_moytura" -> {
            val clash = state.clash ?: return
            val sources = state.territory(clash.territory).adjacent
                .filter { state.territory(it).clansOf(decision.player) > 0 }
            MoveBuilder(
                state = state,
                sources = sources,
                destinations = { listOf(clash.territory) },
                maxTotal = 12,
                ui = ui,
            )
            ActionButton("Charge (Battle of Moytura)") {
                ui.answer(Targets(option = "epic", card = chosen, moves = ui.moves.toList()))
            }
        }
        "epic_tale_of_cuchulain" -> {
            val clash = state.clash ?: return
            Text("Remove up to 2 exposed clans:", fontSize = 12.sp)
            val exposedByPlayer = state.territory(clash.territory).clans
                .mapValues { (p, c) -> c - (clash.sheltered[p] ?: 0) }
                .filterValues { it > 0 }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for ((p, max) in exposedByPlayer) {
                    val current = ui.removals.firstOrNull { it.player == p }?.count ?: 0
                    ChoiceChip(
                        "${state.players[p].name}: $current",
                        color = playerColor(state.players[p].color),
                        textColor = playerTextColor(state.players[p].color),
                    ) {
                        val total = ui.removals.sumOf { it.count }
                        ui.removals.removeAll { it.player == p }
                        val next = if (current >= maxOf(max, 0) || total >= 2 && current == 0) {
                            0
                        } else if (total >= 2) {
                            0
                        } else {
                            current + 1
                        }
                        if (next > 0) ui.removals.add(Removal(p, next))
                    }
                }
            }
            ActionButton("Strike (Tale of Cuchulain)") {
                ui.answer(
                    Targets(option = "epic", card = chosen, removals = ui.removals.toList()),
                )
            }
        }
    }
    ActionButton("Back") {
        ui.pickedCards.clear()
        ui.moves.clear()
        ui.removals.clear()
    }
}

@Composable
private fun DistributePanel(
    state: GameState,
    decision: PendingDecision.Distribute,
    ui: GameUiController,
) {
    val purpose = decision.purpose
    when (purpose) {
        PendingDecision.Purpose.LOST_VALE_MOVE -> {
            val vale = decision.territory!!
            val sources = state.territory(vale).adjacent
                .filter { state.territory(it).totalClans > 0 }
            Text("Move any one clan into the Lost Vale:", fontSize = 12.sp)
            for (src in sources) {
                val t = state.territory(src)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for ((p, c) in t.clans.filterValues { it > 0 }) {
                        ChoiceChip(
                            "${t.tile.displayName}: ${state.players[p].name}",
                            color = playerColor(state.players[p].color),
                            textColor = playerTextColor(state.players[p].color),
                        ) {
                            ui.answer(
                                Targets(moves = listOf(ClanMove(src, vale, 1, owner = p))),
                            )
                        }
                    }
                }
            }
        }

        PendingDecision.Purpose.TAILTU -> {
            val terr = decision.territory!!
            val sources = state.territory(terr).adjacent
                .filter { state.territory(it).clansOf(decision.player) > 0 }
            Text("Move one of your clans into the new territory?", fontSize = 12.sp)
            TerritoryChips(state, sources) { src ->
                ui.answer(Targets(moves = listOf(ClanMove(src, terr, 1))))
            }
        }

        else -> Text("Unsupported distribution: $purpose", fontSize = 12.sp)
    }
    if (decision.optional) {
        ActionButton("Decline") { ui.answer(Targets.option("decline")) }
    }
}

// -------------------------------------------------------------- Wizard panel

@Composable
private fun WizardPanel(state: GameState, wizard: PlayWizard, ui: GameUiController) {
    val def = CardDefs[wizard.card]
    Text(
        "Playing: ${def.name}",
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
    )
    when (wizard.currentStep(state)) {
        PlayWizard.Step.MODE -> {
            for ((id, label) in PlayWizard.modeOptions(wizard.card)) {
                ActionButton(label) {
                    if (id == "none") {
                        // Playing Morrigan with no effect.
                        ui.submitWizard(Targets(option = "play", card = wizard.card))
                    } else {
                        wizard.mode = id
                    }
                }
            }
        }

        PlayWizard.Step.TERRITORY -> Text(
            "Tap a highlighted territory on the board.",
            fontSize = 12.sp,
        )

        PlayWizard.Step.DEST_TERRITORY -> Text(
            "Tap the destination territory (highlighted).",
            fontSize = 12.sp,
        )

        PlayWizard.Step.PLAYER -> {
            Text("Choose a player:", fontSize = 12.sp)
            PlayerChips(state, wizard.playerChoices(state)) { wizard.player = it }
        }

        PlayWizard.Step.CARDS -> {
            Text("Choose Action card(s) to discard:", fontSize = 12.sp)
            CardRow(
                state.player(wizard.seat).actionHand.filter { it != wizard.card },
                ui.pickedCards,
            ) { ui.togglePickedCard(it) }
            ActionButton("Confirm", enabled = ui.pickedCards.isNotEmpty()) {
                wizard.cards.clear()
                wizard.cards.addAll(ui.pickedCards)
                ui.submitWizard(wizard.buildTargets())
            }
        }

        PlayWizard.Step.MOVES -> {
            MoveBuilder(
                state = state,
                sources = moveSources(state, wizard),
                destinations = { from -> moveDestinations(state, wizard, from) },
                maxTotal = if (wizard.card == "epic_manannans_horses") 3 else 12,
                ui = ui,
            )
            val minMoves = if (wizard.card in setOf("conquest", "scouts_spies")) 0 else 1
            ActionButton("Confirm", enabled = ui.moves.sumOf { it.count } >= minMoves) {
                wizard.moves.clear()
                wizard.moves.addAll(ui.moves)
                ui.submitWizard(wizard.buildTargets())
            }
        }

        PlayWizard.Step.PLACEMENTS -> PlacementBuilder(state, wizard, ui)

        PlayWizard.Step.MIXED -> OtherworldBuilder(state, wizard, ui)

        PlayWizard.Step.READY ->
            androidx.compose.runtime.LaunchedEffect(wizard) {
                ui.submitWizard(wizard.buildTargets())
            }
    }
    ActionButton("Cancel") { ui.cancelWizard() }
}

@Composable
private fun PlacementBuilder(state: GameState, wizard: PlayWizard, ui: GameUiController) {
    val seat = wizard.seat
    val reserve = state.player(seat).reserve
    val (spots, capPer, capTotal) = when (wizard.card) {
        "new_clans" -> Triple(
            state.territories.filter { it.present(seat) }.map { it.id }, 2, 2,
        )
        "craftsmen_peasants" -> Triple(
            state.territories.filter { it.present(seat) && it.shelterSlots > 0 }.map { it.id },
            7, 99,
        )
        "epic_eriu" -> Triple(
            state.territories.filter { it.present(seat) && it.sanctuaries > 0 }.map { it.id },
            1, 3,
        )
        "epic_nuada_silverhand" -> Triple(
            state.territories.filter { it.chieftain == seat }
                .filter { t -> t.clans.any { (o, c) -> o != seat && c > 0 } }
                .map { it.id },
            4, 99,
        )
        else -> Triple(emptyList<Int>(), 0, 0)
    }
    val placed = ui.placements.sumOf { it.count }
    Text(
        "Tap highlighted territories to add clans ($placed placed, reserve $reserve).",
        fontSize = 12.sp,
    )
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        for (pl in ui.placements) {
            ChoiceChip("${state.territory(pl.territory).tile.displayName} ×${pl.count}") {
                ui.placements.remove(pl)
            }
        }
    }
    ActionButton("Confirm") {
        wizard.placements.clear()
        wizard.placements.addAll(ui.placements)
        ui.submitWizard(wizard.buildTargets())
    }
    // Feed board taps into the placements list.
    ui.boardTapSink = { tapped ->
        if (tapped in spots) {
            val current = ui.placements.firstOrNull { it.territory == tapped }
            val perCap = when (wizard.card) {
                "craftsmen_peasants" -> state.territory(tapped).shelterSlots
                "epic_nuada_silverhand" ->
                    state.territory(tapped).clans.count { (o, c) -> o != seat && c > 0 }
                else -> capPer
            }
            if (placed < minOf(capTotal, reserve) && (current?.count ?: 0) < perCap) {
                if (current != null) ui.placements.remove(current)
                ui.placements.add(Placement(tapped, (current?.count ?: 0) + 1))
            }
        }
    }
    ui.boardHighlights = spots.toSet()
}

@Composable
private fun OtherworldBuilder(state: GameState, wizard: PlayWizard, ui: GameUiController) {
    val terr = state.territory(wizard.territory!!)
    val budget = minOf(3, terr.sanctuaries)
    val used = ui.placements.sumOf { it.count } + ui.removals.sumOf { it.count }
    Text("The Otherworld: up to $budget actions ($used used).", fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        val placedHere = ui.placements.firstOrNull()?.count ?: 0
        ActionButton(
            "Place clan ($placedHere)",
            enabled = used < budget && state.player(wizard.seat).reserve > placedHere,
        ) {
            ui.placements.clear()
            ui.placements.add(Placement(terr.id, placedHere + 1))
        }
        for ((p, c) in terr.clans.filter { (o, c) -> o != wizard.seat && c > 0 }) {
            val current = ui.removals.firstOrNull { it.player == p }?.count ?: 0
            ActionButton(
                "Remove ${state.players[p].name} ($current)",
                enabled = used < budget && current < c,
            ) {
                ui.removals.removeAll { it.player == p }
                ui.removals.add(Removal(p, current + 1))
            }
        }
    }
    ActionButton("Confirm") {
        wizard.placements.clear()
        wizard.placements.addAll(ui.placements)
        wizard.removals.clear()
        wizard.removals.addAll(ui.removals)
        ui.submitWizard(wizard.buildTargets())
    }
}

// ------------------------------------------------------------ Shared widgets

@Composable
fun MoveBuilder(
    state: GameState,
    sources: List<Int>,
    destinations: (Int) -> List<Int>,
    maxTotal: Int,
    ui: GameUiController,
    singleDestination: Boolean = false,
) {
    Text("Moves:", fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        for (m in ui.moves) {
            ChoiceChip(
                "${state.territory(m.from).tile.displayName} → " +
                    "${state.territory(m.to).tile.displayName} ×${m.count}",
            ) { ui.moves.remove(m) }
        }
    }
    val from = ui.moveFrom
    if (from == null) {
        Text("Choose the origin:", fontSize = 12.sp)
        TerritoryChips(state, sources) { ui.moveFrom = it }
    } else {
        val fixedDest = if (singleDestination) ui.moves.firstOrNull()?.to else null
        val dests = fixedDest?.let { listOf(it) } ?: destinations(from)
        Text("From ${state.territory(from).tile.displayName}: choose the destination.", fontSize = 12.sp)
        TerritoryChips(state, dests) { dest ->
            val moved = ui.moves.sumOf { it.count }
            if (moved < maxTotal) {
                val existing = ui.moves.firstOrNull { it.from == from && it.to == dest }
                if (existing != null) ui.moves.remove(existing)
                ui.moves.add(ClanMove(from, dest, (existing?.count ?: 0) + 1))
            }
            ui.moveFrom = null
        }
        ActionButton("Back") { ui.moveFrom = null }
    }
}

@Composable
fun TerritoryChips(state: GameState, choices: List<Int>, onPick: (Int) -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (id in choices) {
            val t = state.territories.firstOrNull { it.id == id } ?: continue
            ChoiceChip(
                t.tile.displayName,
                color = tileColor(t.tile),
                textColor = Color.White,
            ) { onPick(id) }
        }
    }
}

@Composable
fun PlayerChips(state: GameState, choices: List<Int>, onPick: (Int) -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (p in choices) {
            val info = state.players[p]
            ChoiceChip(
                info.name,
                color = playerColor(info.color),
                textColor = playerTextColor(info.color),
            ) { onPick(p) }
        }
    }
}

@Composable
fun CardRow(cards: List<String>, picked: List<String>, onToggle: (String) -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (c in cards) {
            CardView(
                cardId = c,
                modifier = Modifier
                    .width(96.dp)
                    .height(140.dp),
                selected = c in picked,
                onClick = { onToggle(c) },
            )
        }
    }
}

@Composable
fun ActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    ChoiceChip(
        label,
        modifier = Modifier.padding(end = 6.dp, top = 4.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        textColor = if (enabled) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
        },
        enabled = enabled,
        onClick = onClick,
    )
}

private fun optionLabel(opt: String): String = when (opt) {
    "discard" -> "Discard an Action card"
    "lose_clan" -> "Lose a clan"
    "remove" -> "Remove a clan"
    "shelter" -> "Shelter"
    "decline" -> "Decline"
    "agree" -> "Agree"
    "refuse" -> "Refuse"
    else -> opt.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun exposedOf(state: GameState, p: Int): Int {
    val clash = state.clash ?: return 0
    return maxOf(
        0,
        state.territory(clash.territory).clansOf(p) - (clash.sheltered[p] ?: 0),
    )
}
