package com.larson.inis_base_game.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.larson.inis.core.engine.LegalActions
import com.larson.inis.core.engine.victoryConditionsMetOf
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.Placement
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.Removal
import com.larson.inis.core.model.Targets
import com.larson.inis.core.session.GameSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Transient selection state shared between the board, hand and decision panel. */
class GameUiController(
    private val scope: CoroutineScope,
    private val session: GameSession,
) {
    var decisionId: Long? = null
    var actingSeat: PlayerId = 0

    val pickedCards = mutableStateListOf<CardId>()
    val pickedTerritories = mutableStateListOf<Int>()
    val placements = mutableStateListOf<Placement>()
    val moves = mutableStateListOf<ClanMove>()
    val removals = mutableStateListOf<Removal>()
    var moveFrom by mutableStateOf<Int?>(null)
    var count by mutableIntStateOf(0)
    var maneuverStage by mutableStateOf<String?>(null)
    var wizard by mutableStateOf<PlayWizard?>(null)
    var boardTapSink: ((Int) -> Unit)? = null
    var boardHighlights by mutableStateOf<Set<Int>>(emptySet())
    var reveal by mutableStateOf<Pair<String, List<CardId>>?>(null)

    fun togglePickedCard(card: CardId) {
        if (card in pickedCards) pickedCards.remove(card) else pickedCards.add(card)
    }

    fun clearSelections() {
        pickedCards.clear()
        pickedTerritories.clear()
        placements.clear()
        moves.clear()
        removals.clear()
        moveFrom = null
        count = 0
        maneuverStage = null
        wizard = null
        boardTapSink = null
        boardHighlights = emptySet()
    }

    fun answer(targets: Targets) {
        val id = decisionId ?: return
        val seat = actingSeat
        clearSelections()
        scope.launch { session.submit(seat, GameAction.Answer(id, targets)) }
    }

    fun submitWizard(targets: Targets) {
        val w = wizard ?: return
        // Peeking cards resolve reveals client-side (trust model).
        if (w.card == "scouts_spies") {
            targets.player?.let { revealActionHand(it) }
        }
        answer(targets)
    }

    fun cancelWizard() {
        clearSelections()
    }

    fun playMoor(opponent: PlayerId) {
        val seat = actingSeat
        revealEpicHand(opponent)
        scope.launch { session.submit(seat, GameAction.PlayMoor(opponent)) }
    }

    private fun revealActionHand(p: PlayerId) {
        val st = session.state.value ?: return
        reveal = "${st.players[p].name}'s Action cards" to st.player(p).actionHand.toList()
    }

    private fun revealEpicHand(p: PlayerId) {
        val st = session.state.value ?: return
        reveal = "${st.players[p].name}'s Epic Tale cards" to st.player(p).epicHand.toList()
    }
}

@Composable
fun GameScreen(session: GameSession, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state by session.state.collectAsState()
    val error by session.error.collectAsState()
    val ui = remember(session) { GameUiController(scope, session) }
    var revealedSeat by remember { mutableStateOf<Int?>(null) }
    var showLog by remember { mutableStateOf(false) }

    val st = state ?: return

    // Whose decisions this device shows.
    val mySeat = session.mySeat
    val pendingForView: PendingDecision? = if (mySeat != null) {
        st.decisions.firstOrNull { it.player == mySeat }
    } else {
        st.decisions.minByOrNull { it.id }
    }
    val viewSeat = pendingForView?.player ?: mySeat ?: st.turnPlayer

    // Hot-seat privacy: require a tap when the acting player changes.
    val needHandoff = mySeat == null && pendingForView != null && revealedSeat != viewSeat

    // Keep the controller pointed at the current decision.
    ui.decisionId = pendingForView?.id
    ui.actingSeat = viewSeat

    Column(Modifier.fillMaxSize()) {
        StatusBar(st, viewSeat, onExit, onToggleLog = { showLog = !showLog })

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            BoardCanvas(
                state = st,
                modifier = Modifier.fillMaxSize(),
                highlighted = boardHighlightsFor(st, pendingForView, ui),
                selected = ui.pickedTerritories.toSet(),
                onTapTerritory = { onBoardTap(it, st, pendingForView, ui) },
            )
            if (showLog) LogOverlay(st, Modifier.align(Alignment.TopStart))
            if (st.phase == Phase.FINISHED) WinnerOverlay(st, onExit)
            if (needHandoff) {
                HandoffOverlay(st.players[viewSeat].name) { revealedSeat = viewSeat }
            }
        }

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .clickable { session.clearError() }
                    .padding(6.dp),
            )
        }

        if (!needHandoff && pendingForView != null && st.phase != Phase.FINISHED) {
            DecisionPanel(st, pendingForView, ui.wizard, ui)
        } else if (pendingForView == null && st.phase != Phase.FINISHED) {
            val waitingOn = st.decisions.joinToString { st.players[it.player].name }
            Text(
                if (waitingOn.isEmpty()) "Waiting…" else "Waiting for $waitingOn…",
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(10.dp),
            )
        }

        if (!needHandoff && st.phase != Phase.FINISHED) {
            HandTray(st, viewSeat, pendingForView, ui)
        }
    }

    ui.reveal?.let { (title, cards) ->
        AlertDialog(
            onDismissRequest = { ui.reveal = null },
            confirmButton = { TextButton(onClick = { ui.reveal = null }) { Text("Close") } },
            title = { Text(title) },
            text = {
                if (cards.isEmpty()) {
                    Text("No cards.")
                } else {
                    CardRow(cards, emptyList()) {}
                }
            },
        )
    }
}

// ----------------------------------------------------------------- Sections

@Composable
private fun StatusBar(st: GameState, viewSeat: Int, onExit: () -> Unit, onToggleLog: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF0E2233))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("✕", color = Color.White, fontSize = 16.sp, modifier = Modifier.clickable { onExit() })
        Spacer(Modifier.width(10.dp))
        Text(
            "R${st.round} ${phaseLabel(st.phase)} ${if (st.clockwise) "↻" else "↺"}",
            color = Color(0xFFB0BEC5),
            fontSize = 12.sp,
        )
        Spacer(Modifier.width(10.dp))
        for ((i, p) in st.players.withIndex()) {
            val ps = st.player(i)
            val marks = buildString {
                if (i == st.brenn) append("♛")
                if (ps.hasPretender) append("☆")
                if (ps.deeds > 0) append("✪${ps.deeds}")
            }
            val conditions = victoryConditionsMetOf(st, i)
            Surface(
                color = playerColor(p.color),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(end = 6.dp),
            ) {
                Text(
                    "${p.name}$marks ⛺${ps.reserve} ✋${ps.actionHand.size + ps.advantageHand.size + ps.epicHand.size}" +
                        if (conditions > 0) " ⚑$conditions" else "",
                    color = playerTextColor(p.color),
                    fontSize = 11.sp,
                    fontWeight = if (i == viewSeat) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            "Log",
            color = Color(0xFF80DEEA),
            fontSize = 12.sp,
            modifier = Modifier
                .padding(start = 4.dp)
                .clickable { onToggleLog() },
        )
    }
}

@Composable
private fun HandTray(
    st: GameState,
    viewSeat: Int,
    decision: PendingDecision?,
    ui: GameUiController,
) {
    val ps = st.player(viewSeat)
    val hand = ps.actionHand + ps.advantageHand + ps.epicHand
    if (hand.isEmpty()) return
    val isTurn = decision is PendingDecision.SeasonTurn
    val playable = if (isTurn) {
        LegalActions.playableSeasonCards(st, viewSeat).toSet()
    } else {
        emptySet()
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF1B3A52))
            .horizontalScroll(rememberScrollState())
            .padding(6.dp),
    ) {
        for (card in hand) {
            val canPlay = isTurn && card in playable && ui.wizard == null
            CardView(
                cardId = card,
                modifier = Modifier
                    .width(92.dp)
                    .height(132.dp)
                    .padding(end = 6.dp),
                selected = ui.wizard?.card == card,
                onClick = {
                    when {
                        card == "adv_moor" -> ui.reveal = null.also {
                            // Moor: pick an opponent via a lightweight chooser.
                            ui.maneuverStage = "moor"
                        }
                        canPlay -> {
                            if (PlayWizard.needsWizard(card)) {
                                ui.clearSelections()
                                ui.wizard = PlayWizard(card, viewSeat)
                            } else {
                                ui.answer(Targets(option = "play", card = card))
                            }
                        }
                    }
                },
            )
        }
    }
    if (ui.maneuverStage == "moor") {
        AlertDialog(
            onDismissRequest = { ui.maneuverStage = null },
            confirmButton = {},
            title = { Text("Moor: look at whose Epic Tales?") },
            text = {
                Column {
                    for (i in st.players.indices.filter { it != viewSeat }) {
                        TextButton(onClick = {
                            ui.maneuverStage = null
                            ui.playMoor(i)
                        }) { Text(st.players[i].name) }
                    }
                }
            },
        )
    }
}

@Composable
private fun LogOverlay(st: GameState, modifier: Modifier) {
    Surface(
        color = Color(0xE6102A3D),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .padding(8.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        LazyColumn(Modifier.padding(8.dp), reverseLayout = true) {
            items(st.log.reversed()) { entry ->
                Text(
                    "R${entry.round} · ${entry.text}",
                    color = Color(0xFFCFD8DC),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun WinnerOverlay(st: GameState, onExit: () -> Unit) {
    val w = st.winner ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("♛", fontSize = 48.sp, color = Color(0xFFFFD54F))
            Text(
                "${st.players[w].name} is crowned Ard-Rí!",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            ActionButton("Back to menu") { onExit() }
        }
    }
}

@Composable
private fun HandoffOverlay(name: String, onReady: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xF20E2233))
            .clickable { onReady() },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Pass the device to", color = Color(0xFFB0BEC5), fontSize = 16.sp)
            Text(name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Tap when ready", color = Color(0xFF80DEEA), fontSize = 13.sp)
        }
    }
}

// ------------------------------------------------------------------ Helpers

private fun phaseLabel(phase: Phase): String = when (phase) {
    Phase.LOBBY -> "Lobby"
    Phase.SETUP -> "Setup"
    Phase.ASSEMBLY -> "Assembly"
    Phase.SEASON -> "Season"
    Phase.FINISHED -> "Finished"
}

/** Board highlights for the current decision / wizard step. */
private fun boardHighlightsFor(
    st: GameState,
    decision: PendingDecision?,
    ui: GameUiController,
): Set<Int> {
    ui.wizard?.let { w ->
        return when (w.currentStep(st)) {
            PlayWizard.Step.TERRITORY, PlayWizard.Step.DEST_TERRITORY ->
                w.territoryChoices(st).toSet()
            PlayWizard.Step.PLACEMENTS, PlayWizard.Step.MOVES -> ui.boardHighlights
            else -> emptySet()
        }
    }
    return when (decision) {
        is PendingDecision.ChooseCapital -> decision.choices.toSet()
        is PendingDecision.PlaceInitialClan -> st.territories.map { it.id }.toSet()
        is PendingDecision.PlaceTwoClans -> st.territories.map { it.id }.toSet()
        is PendingDecision.ChooseTerritory -> decision.choices.toSet()
        is PendingDecision.ChooseNextClash -> decision.choices.toSet()
        is PendingDecision.PlaceNewTerritory -> st.territories.map { it.id }.toSet()
        is PendingDecision.Maneuver -> setOf(decision.territory)
        is PendingDecision.CitadelOption -> setOf(decision.territory)
        else -> ui.boardHighlights
    }
}

/** Routes board taps to whatever selection is in progress. */
private fun onBoardTap(
    id: Int,
    st: GameState,
    decision: PendingDecision?,
    ui: GameUiController,
) {
    ui.wizard?.let { w ->
        when (w.currentStep(st)) {
            PlayWizard.Step.TERRITORY ->
                if (id in w.territoryChoices(st)) w.territory = id
            PlayWizard.Step.DEST_TERRITORY ->
                if (id in w.territoryChoices(st)) w.destTerritory = id
            PlayWizard.Step.PLACEMENTS -> ui.boardTapSink?.invoke(id)
            else -> {}
        }
        return
    }
    when (decision) {
        is PendingDecision.ChooseCapital ->
            if (id in decision.choices) ui.answer(Targets.territory(id))
        is PendingDecision.PlaceInitialClan -> ui.answer(Targets.territory(id))
        is PendingDecision.ChooseTerritory ->
            if (id in decision.choices) ui.answer(Targets.territory(id))
        is PendingDecision.ChooseNextClash ->
            if (id in decision.choices) ui.answer(Targets.territory(id))
        is PendingDecision.PlaceNewTerritory -> {
            if (id in ui.pickedTerritories) {
                ui.pickedTerritories.remove(id)
            } else if (ui.pickedTerritories.size < 7) {
                ui.pickedTerritories.add(id)
            }
        }
        is PendingDecision.PlaceTwoClans -> {
            val needed = minOf(2, st.player(decision.player).reserve)
            val placed = ui.placements.sumOf { it.count }
            if (placed < needed) {
                val existing = ui.placements.firstOrNull { it.territory == id }
                if (existing != null) ui.placements.remove(existing)
                ui.placements.add(Placement(id, (existing?.count ?: 0) + 1))
            }
        }
        else -> {}
    }
}
