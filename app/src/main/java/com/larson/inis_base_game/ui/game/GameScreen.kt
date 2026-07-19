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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.engine.BoardLayout
import com.larson.inis.core.engine.LegalActions
import com.larson.inis.core.engine.Windows
import com.larson.inis.core.engine.victoryConditionsMetOf
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameAction
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.Placement
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.QueuedWindow
import com.larson.inis.core.model.Removal
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.Territory
import com.larson.inis.core.session.GameSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the anonymous Geis reaction window stays open before the game moves on. */
const val GEIS_WINDOW_MILLIS = 45_000L

/**
 * An action waiting for the player's explicit "Confirm" before it is submitted to the
 * engine, so a stray tap never commits a move by itself.
 */
class PendingConfirmation(
    val description: String,
    val onCancel: (() -> Unit)? = null,
    val onConfirm: () -> Unit,
)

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
    var pendingConfirmation by mutableStateOf<PendingConfirmation?>(null)

    fun requestConfirmation(
        description: String,
        onCancel: (() -> Unit)? = null,
        onConfirm: () -> Unit,
    ) {
        pendingConfirmation = PendingConfirmation(description, onCancel, onConfirm)
    }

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
        requestConfirmation(describeAnswer(targets)) { submitAnswer(seat, id, targets) }
    }

    fun submitWizard(targets: Targets) {
        val w = wizard ?: return
        val id = decisionId ?: return
        val seat = actingSeat
        // Peeking cards resolve reveals client-side (trust model); the reveal only
        // happens once the play is confirmed. Cancelling abandons the whole play:
        // READY-step wizards auto-submit, so there is no earlier step to return to.
        val peekTarget = if (w.card == "scouts_spies") targets.player else null
        requestConfirmation(describeAnswer(targets), onCancel = { clearSelections() }) {
            peekTarget?.let { revealActionHand(it) }
            submitAnswer(seat, id, targets)
        }
    }

    private fun submitAnswer(seat: PlayerId, id: Long, targets: Targets) {
        clearSelections()
        scope.launch { session.submit(seat, GameAction.Answer(id, targets)) }
    }

    fun cancelWizard() {
        clearSelections()
    }

    fun playMoor(opponent: PlayerId) {
        val seat = actingSeat
        val name = session.state.value?.players?.getOrNull(opponent)?.name ?: "that player"
        requestConfirmation("Play Moor and look at $name's Epic Tale cards.") {
            revealEpicHand(opponent)
            scope.launch { session.submit(seat, GameAction.PlayMoor(opponent)) }
        }
    }

    /** Human-readable summary of an answer, shown in the confirmation dialog. */
    private fun describeAnswer(targets: Targets): String {
        val st = session.state.value
        fun territoryName(id: Int) =
            st?.territories?.firstOrNull { it.id == id }?.tile?.displayName ?: "a territory"
        fun playerName(p: Int) = st?.players?.getOrNull(p)?.name ?: "a player"
        fun cardName(c: CardId) = runCatching { CardDefs[c].name }.getOrDefault(c)
        fun movesSummary(moves: List<ClanMove>) =
            if (moves.size == 1) {
                val m = moves.first()
                "move ${m.count} clan(s) from ${territoryName(m.from)} " +
                    "to ${territoryName(m.to)}"
            } else {
                "move ${moves.sumOf { it.count }} clan(s)"
            }
        fun placementsSummary(placements: List<Placement>) =
            "place ${placements.sumOf { it.count }} clan(s) in " +
                placements.joinToString { territoryName(it.territory) }

        val head = when (targets.option) {
            "play" -> "Play ${targets.card?.let { cardName(it) } ?: "a card"}"
            "pass" -> "Pass"
            "pretender" -> "Take the Pretender token"
            "decline" -> "Decline"
            "attack" -> "Attack ${targets.player?.let { playerName(it) } ?: "an opponent"}"
            "withdraw" -> "Withdraw"
            "epic" -> "Use ${targets.card?.let { cardName(it) } ?: "an Epic Tale"}"
            "propose_end" -> "Propose to end the clash"
            "agree" -> "Agree to end the clash"
            "refuse" -> "Refuse to end the clash"
            "discard" -> "Discard ${targets.card?.let { cardName(it) } ?: "an Action card"}"
            "remove" -> "Remove an exposed clan"
            "shelter" -> "Shelter a clan"
            null -> when {
                targets.territory != null -> "Choose ${territoryName(targets.territory!!)}"
                targets.player != null -> "Choose ${playerName(targets.player!!)}"
                targets.card != null -> "Choose ${cardName(targets.card!!)}"
                targets.cards != null ->
                    "Keep ${targets.cards!!.joinToString { cardName(it) }}"
                targets.adjacency != null -> "Place the new territory"
                targets.moves != null ->
                    movesSummary(targets.moves!!).replaceFirstChar { it.uppercase() }
                targets.placements != null ->
                    placementsSummary(targets.placements!!).replaceFirstChar { it.uppercase() }
                targets.count != null -> "Return ${targets.count} clan(s) to your reserve"
                else -> "Take this action"
            }
            else -> targets.option!!.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }

        val details = buildList {
            if (targets.option != null) {
                targets.territory?.let { add("in ${territoryName(it)}") }
                if (targets.option == "play") {
                    targets.player?.let { add("targeting ${playerName(it)}") }
                }
                targets.moves?.takeIf { it.isNotEmpty() }?.let { add(movesSummary(it)) }
                if (targets.option == "epic") {
                    targets.count?.takeIf { it > 0 }
                        ?.let { add("$it of them leaving the Citadels") }
                }
                targets.placements?.takeIf { it.isNotEmpty() }
                    ?.let { add(placementsSummary(it)) }
                targets.cards?.takeIf { it.isNotEmpty() }
                    ?.let { cs -> add("discarding ${cs.joinToString { cardName(it) }}") }
            }
            targets.removals?.takeIf { it.isNotEmpty() }?.let { rs ->
                add("removing ${rs.joinToString { "${it.count} of ${playerName(it.player)}" }}")
            }
            targets.adjacency?.let { adj ->
                add("touching ${adj.joinToString { territoryName(it) }}")
            }
        }
        val base = if (details.isEmpty()) "$head." else "$head, ${details.joinToString(", ")}."
        val warning = festivalClashWarning(st, targets)
        return if (warning == null) base else "$base\n\n$warning"
    }

    /**
     * Warns when the confirmed play would start a clash in the Festival territory:
     * the instigator immediately loses a clan there.
     */
    private fun festivalClashWarning(st: GameState?, targets: Targets): String? {
        if (st == null || targets.option != "play") return null
        val festivalId = st.festivalTerritory ?: return null
        val festival = st.territories.firstOrNull { it.id == festivalId } ?: return null
        val seat = actingSeat
        val startsClash = when (targets.card) {
            // Warlord and The Morrigan instigate a clash in the chosen territory outright.
            "warlord", "epic_morrigan" -> targets.territory == festivalId
            // Moving your own clans onto opposing clans triggers a clash there.
            else -> festival.clans.any { (p, c) -> p != seat && c > 0 } &&
                targets.moves.orEmpty().any { m ->
                    m.to == festivalId && (m.owner ?: seat) == seat
                }
        }
        if (!startsClash) return null
        return "⚠ ${festival.tile.displayName} holds the Festival: starting a clash " +
            "there immediately costs the instigator one clan."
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

    // Territory the user asked details for by tapping it outside any selection flow.
    var detailTerritory by remember { mutableStateOf<Int?>(null) }

    // Player whose public info (hand colors, reserve, tokens) is being inspected.
    var infoSeat by remember { mutableStateOf<Int?>(null) }

    // Card a tapped log entry is about.
    var logCard by remember { mutableStateOf<CardId?>(null) }

    val st = state ?: return

    // Whose decisions this device shows.
    val mySeat = session.mySeat

    // Anonymous Geis window: it is offered to every opponent at once, so the UI must
    // not single anyone out — no handoff naming a seat, no "Waiting for X…" line.
    val anonWindow = Windows.activeAnonymousWindow(st)

    val pendingForView: PendingDecision? = if (mySeat != null) {
        st.decisions.firstOrNull { it.player == mySeat }
    } else {
        st.decisions.minByOrNull { it.id }
    }
    val viewSeat = if (anonWindow != null && mySeat == null) {
        // Show the table from the acting player's (public) perspective.
        anonWindow.aboutPlayer ?: st.turnPlayer
    } else {
        pendingForView?.player ?: mySeat ?: st.turnPlayer
    }

    // Hot-seat privacy: require a tap when the acting player changes.
    val needHandoff = anonWindow == null && mySeat == null &&
        pendingForView != null && revealedSeat != viewSeat

    // Keep the controller pointed at the current decision.
    ui.decisionId = pendingForView?.id
    ui.actingSeat = viewSeat

    // 45-second countdown for the anonymous window. nextDecisionId identifies the window
    // (it is stable while the window is open — declines allocate nothing — and changes
    // when a new one opens); the decision count re-arms the effect after each decline
    // without resetting the shared deadline.
    val anonKey = if (anonWindow != null) st.nextDecisionId else null
    var geisDeadline by remember { mutableStateOf<Long?>(null) }
    var geisDeadlineKey by remember { mutableStateOf<Long?>(null) }
    var geisNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(anonKey, st.decisions.size) {
        if (anonKey == null) {
            geisDeadline = null
            geisDeadlineKey = null
            return@LaunchedEffect
        }
        val deadline = geisDeadline.takeIf { geisDeadlineKey == anonKey }
            ?: (System.currentTimeMillis() + GEIS_WINDOW_MILLIS).also {
                geisDeadline = it
                geisDeadlineKey = anonKey
            }
        while (true) {
            geisNow = System.currentTimeMillis()
            if (geisNow >= deadline) break
            delay(250)
        }
        // Time is up: the hot-seat device (or, online, the acting player's client)
        // closes the window for everyone. A stale timeout is a no-op in the engine.
        if (mySeat == null || mySeat == anonWindow?.aboutPlayer) {
            session.submit(anonWindow?.aboutPlayer ?: st.turnPlayer, GameAction.WindowTimeout)
        }
    }
    val geisRemaining = geisDeadline?.let { ((it - geisNow + 999) / 1000).coerceAtLeast(0) }

    Column(Modifier.fillMaxSize()) {
        StatusBar(
            st,
            viewSeat,
            onExit = {
                ui.requestConfirmation("Leave the game and return to the main menu.") {
                    onExit()
                }
            },
            onToggleLog = { showLog = !showLog },
            onPlayerTap = { infoSeat = it },
        )

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // While a new territory is being placed, ghost-preview the hex cell the
            // current selection maps to.
            val placing = pendingForView as? PendingDecision.PlaceNewTerritory
            val previewCell = if (placing != null && ui.pickedTerritories.size >= 2) {
                BoardLayout.placementCellFor(st, ui.pickedTerritories)?.let { it.q to it.r }
            } else {
                null
            }
            BoardCanvas(
                state = st,
                modifier = Modifier.fillMaxSize(),
                highlighted = boardHighlightsFor(st, pendingForView, ui),
                selected = ui.pickedTerritories.toSet(),
                previewCell = previewCell,
                previewLabel = placing?.tile?.displayName ?: "?",
                onTapTerritory = { id ->
                    // Taps not claimed by a selection flow always open territory details.
                    if (!onBoardTap(id, st, pendingForView, ui)) detailTerritory = id
                },
            )
            if (showLog) LogOverlay(st, Modifier.align(Alignment.TopStart)) { logCard = it }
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

        if (!needHandoff && st.phase != Phase.FINISHED && anonWindow != null) {
            GeisWindowPanel(
                st = st,
                window = anonWindow,
                mySeat = mySeat,
                remainingSeconds = geisRemaining ?: (GEIS_WINDOW_MILLIS / 1000),
                onAnswer = { seat, decisionId, targets ->
                    val desc = if (targets.option == "play") {
                        "Play Geis to cancel the Action card."
                    } else {
                        "Decline to respond."
                    }
                    ui.requestConfirmation(desc) {
                        scope.launch { session.submit(seat, GameAction.Answer(decisionId, targets)) }
                    }
                },
                onCloseNow = {
                    ui.requestConfirmation("Close the reaction window and continue the game.") {
                        scope.launch {
                            session.submit(anonWindow.aboutPlayer ?: st.turnPlayer, GameAction.WindowTimeout)
                        }
                    }
                },
            )
        } else if (!needHandoff && pendingForView != null && st.phase != Phase.FINISHED) {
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

        // The hand tray never shows during a hot-seat anonymous window: it would expose
        // whichever seat the decision list happens to start with.
        if (!needHandoff && st.phase != Phase.FINISHED && !(anonWindow != null && mySeat == null)) {
            HandTray(st, viewSeat, pendingForView, ui)
        }
    }

    detailTerritory?.let { id ->
        val territory = st.territories.firstOrNull { it.id == id }
        if (territory == null) {
            detailTerritory = null
        } else {
            TerritoryDetailsDialog(st, territory) { detailTerritory = null }
        }
    }

    infoSeat?.let { seat ->
        if (seat in st.players.indices) {
            PlayerHandDialog(st, seat) { infoSeat = null }
        } else {
            infoSeat = null
        }
    }

    logCard?.let { card ->
        CardDetailsDialog(card) { logCard = null }
    }

    ui.pendingConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = {
                ui.pendingConfirmation = null
                pending.onCancel?.invoke()
            },
            title = { Text("Confirm action") },
            text = { Text(pending.description) },
            confirmButton = {
                TextButton(onClick = {
                    ui.pendingConfirmation = null
                    pending.onConfirm()
                }) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = {
                    ui.pendingConfirmation = null
                    pending.onCancel?.invoke()
                }) { Text("Cancel") }
            },
        )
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
private fun StatusBar(
    st: GameState,
    viewSeat: Int,
    onExit: () -> Unit,
    onToggleLog: () -> Unit,
    onPlayerTap: (Int) -> Unit,
) {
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
                modifier = Modifier
                    .padding(end = 6.dp)
                    .clickable { onPlayerTap(i) },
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
private fun LogOverlay(st: GameState, modifier: Modifier, onCardTap: (CardId) -> Unit) {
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
                val card = entry.card
                Text(
                    "R${entry.round} · ${entry.text}" + if (card != null) "  ⓘ" else "",
                    color = if (card != null) Color(0xFF80DEEA) else Color(0xFFCFD8DC),
                    fontSize = 11.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (card != null) Modifier.clickable { onCardTap(card) } else Modifier)
                        .padding(vertical = 1.dp),
                )
            }
        }
    }
}

/**
 * Public information about a player, opened by tapping their name in the status bar:
 * clans in reserve, tokens, and the colors of the cards in their hand. Action and Epic
 * Tale cards show only their backs (the color is public, the face is not); Advantage
 * cards are public knowledge and shown face up.
 */
@Composable
private fun PlayerHandDialog(st: GameState, seat: Int, onClose: () -> Unit) {
    val info = st.players[seat]
    val ps = st.player(seat)
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(info.name) },
        text = {
            Column {
                val tokens = buildList {
                    if (seat == st.brenn) add("♛ Brenn")
                    if (ps.hasPretender) add("☆ Pretender")
                    if (ps.deeds > 0) add("✪ Deeds: ${ps.deeds}")
                }
                Text(
                    "Clans in reserve: ${ps.reserve}" +
                        if (tokens.isEmpty()) "" else "   ${tokens.joinToString("   ")}",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val total = ps.actionHand.size + ps.advantageHand.size + ps.epicHand.size
                Text(
                    if (total == 0) {
                        "Hand: no cards."
                    } else {
                        "Hand: $total card(s) — ${ps.actionHand.size} Action, " +
                            "${ps.advantageHand.size} Advantage, ${ps.epicHand.size} Epic Tale"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (total > 0) {
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 6.dp),
                    ) {
                        repeat(ps.actionHand.size) {
                            CardBackView(
                                CardType.ACTION,
                                Modifier
                                    .width(64.dp)
                                    .height(92.dp)
                                    .padding(end = 4.dp),
                            )
                        }
                        for (card in ps.advantageHand) {
                            CardView(
                                cardId = card,
                                compact = true,
                                modifier = Modifier
                                    .width(64.dp)
                                    .height(92.dp)
                                    .padding(end = 4.dp),
                            )
                        }
                        repeat(ps.epicHand.size) {
                            CardBackView(
                                CardType.EPIC,
                                Modifier
                                    .width(64.dp)
                                    .height(92.dp)
                                    .padding(end = 4.dp),
                            )
                        }
                    }
                    Text(
                        "Card backs show each card's color; the faces stay hidden. " +
                            "Advantage cards are public and shown face up.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        },
    )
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

/**
 * The anonymous Geis reaction window. Every opponent holds a simultaneous offer (some of
 * them empty cover offers), a shared 45-second timer runs, and nothing on screen betrays
 * who does or does not hold Geis.
 *
 * Hot-seat: one shared panel with a countdown; anyone may open the "Respond…" flow, pick
 * their own seat and play Geis privately. Online: each client sees only its own offer.
 */
@Composable
private fun GeisWindowPanel(
    st: GameState,
    window: QueuedWindow,
    mySeat: Int?,
    remainingSeconds: Long,
    onAnswer: (seat: Int, decisionId: Long, targets: Targets) -> Unit,
    onCloseNow: () -> Unit,
) {
    val actorName = window.aboutPlayer?.let { st.players[it].name } ?: "A player"
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
    ) {
        Text(
            "$actorName played an Action card — Geis may be played in response.",
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
        )
        Text(
            "The game continues in ${remainingSeconds}s.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )

        if (mySeat != null) {
            // Online: this client's own (private) offer, if any is still pending.
            val mine = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
                .firstOrNull { it.player == mySeat }
            when {
                mine == null -> Text(
                    "Waiting to see if anyone responds…",
                    fontSize = 12.sp,
                )
                mine.cards.isEmpty() -> {
                    Text(
                        "You have nothing to play here — this window is shown to every " +
                            "player so no one is singled out.",
                        fontSize = 12.sp,
                    )
                    ActionButton("Dismiss") {
                        onAnswer(mySeat, mine.id, Targets.option("decline"))
                    }
                }
                else -> Row {
                    ActionButton("Play Geis") {
                        onAnswer(mySeat, mine.id, Targets(option = "play", card = mine.cards.first()))
                    }
                    ActionButton("Decline") {
                        onAnswer(mySeat, mine.id, Targets.option("decline"))
                    }
                }
            }
        } else {
            // Hot-seat: a shared anonymous panel; the seat picker only appears once
            // someone chooses to respond.
            var respondStage by remember(st.nextDecisionId) { mutableStateOf<Int?>(null) }
            val stage = respondStage
            when {
                stage == null -> Row {
                    ActionButton("Respond…") { respondStage = -1 }
                    ActionButton("Continue now") { onCloseNow() }
                }
                stage == -1 -> {
                    Text("Who is responding?", fontSize = 12.sp)
                    val seats = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
                        .map { it.player }
                    PlayerChips(st, seats) { respondStage = it }
                    ActionButton("Back") { respondStage = null }
                }
                else -> {
                    val offer = st.decisions.filterIsInstance<PendingDecision.TriskelWindow>()
                        .firstOrNull { it.player == stage }
                    if (offer == null) {
                        Text("That offer is no longer open.", fontSize = 12.sp)
                        ActionButton("Back") { respondStage = null }
                    } else if (offer.cards.isEmpty()) {
                        Text("You have no card to play in this window.", fontSize = 12.sp)
                        ActionButton("Back") { respondStage = null }
                    } else {
                        Text(
                            "${st.players[stage].name}: play Geis to cancel the Action card?",
                            fontSize = 12.sp,
                        )
                        Row {
                            ActionButton("Play Geis") {
                                onAnswer(stage, offer.id, Targets(option = "play", card = offer.cards.first()))
                            }
                            ActionButton("Back") { respondStage = null }
                        }
                    }
                }
            }
        }
    }
}

/** Details for a tapped territory: printed effect, buildings, clans and connections. */
@Composable
private fun TerritoryDetailsDialog(st: GameState, territory: Territory, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(territory.tile.displayName) },
        text = {
            Column {
                Text(
                    territory.tile.effectText ?: "No printed effect.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 8.dp),
                )

                val buildings = buildList {
                    if (territory.hasCapital) add("★ Capital")
                    if (territory.sanctuaries > 0) add("▲ Sanctuaries: ${territory.sanctuaries}")
                    if (territory.citadels > 0) add("■ Citadels: ${territory.citadels}")
                    if (st.festivalTerritory == territory.id) add("✦ Festival")
                }
                Text(
                    if (buildings.isEmpty()) "No buildings." else buildings.joinToString("   "),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 8.dp),
                )

                val present = territory.clans.filterValues { it > 0 }.toList().sortedBy { it.first }
                if (present.isEmpty()) {
                    Text("No clans present.", fontSize = 13.sp)
                } else {
                    val clash = st.clash
                    val sheltered = if (clash != null && clash.territory == territory.id) {
                        clash.sheltered
                    } else {
                        emptyMap()
                    }
                    for ((p, count) in present) {
                        val chief = if (territory.chieftain == p) "  (chieftain)" else ""
                        val hiding = sheltered[p] ?: 0
                        val shelter = if (hiding > 0) "  — ■ $hiding sheltered in a Citadel" else ""
                        Text("${st.players[p].name}: $count clan(s)$chief$shelter", fontSize = 13.sp)
                    }
                    if (sheltered.values.sum() > 0) {
                        Text(
                            "Sheltered clans are drawn as squares on the board and cannot " +
                                "be attacked during this clash.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                val neighbors = territory.adjacent
                    .mapNotNull { id -> st.territories.firstOrNull { it.id == id } }
                    .joinToString { it.tile.displayName }
                Text(
                    "Connected to: ${neighbors.ifEmpty { "nothing" }}",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "Territories are hexes on a grid: tiles sharing an edge are adjacent.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
    )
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
        is PendingDecision.PlaceNewTerritory ->
            // Only tiles with a free neighboring hex cell can touch the new territory.
            st.territories
                .filter { it.adjacent.size < BoardLayout.MAX_NEIGHBORS }
                .map { it.id }
                .toSet()
        is PendingDecision.Maneuver -> setOf(decision.territory)
        is PendingDecision.CitadelOption -> setOf(decision.territory)
        else -> ui.boardHighlights
    }
}

/**
 * Routes board taps to whatever selection is in progress. Returns true when the tap was
 * consumed by a selection flow; unconsumed taps open the territory details dialog, so
 * territories are always inspectable.
 */
private fun onBoardTap(
    id: Int,
    st: GameState,
    decision: PendingDecision?,
    ui: GameUiController,
): Boolean {
    ui.wizard?.let { w ->
        return when (w.currentStep(st)) {
            PlayWizard.Step.TERRITORY ->
                if (id in w.territoryChoices(st)) {
                    w.territory = id
                    true
                } else {
                    false
                }
            PlayWizard.Step.DEST_TERRITORY ->
                if (id in w.territoryChoices(st)) {
                    w.destTerritory = id
                    true
                } else {
                    false
                }
            PlayWizard.Step.PLACEMENTS -> {
                ui.boardTapSink?.invoke(id)
                true
            }
            else -> false
        }
    }
    return when (decision) {
        is PendingDecision.ChooseCapital ->
            if (id in decision.choices) {
                ui.answer(Targets.territory(id))
                true
            } else {
                false
            }
        is PendingDecision.PlaceInitialClan -> {
            ui.answer(Targets.territory(id))
            true
        }
        is PendingDecision.ChooseTerritory ->
            if (id in decision.choices) {
                ui.answer(Targets.territory(id))
                true
            } else {
                false
            }
        is PendingDecision.ChooseNextClash ->
            if (id in decision.choices) {
                ui.answer(Targets.territory(id))
                true
            } else {
                false
            }
        is PendingDecision.PlaceNewTerritory -> {
            val hasFreeCell = st.territory(id).adjacent.size < BoardLayout.MAX_NEIGHBORS
            if (id in ui.pickedTerritories) {
                ui.pickedTerritories.remove(id)
            } else if (hasFreeCell && ui.pickedTerritories.size < BoardLayout.MAX_NEIGHBORS) {
                ui.pickedTerritories.add(id)
            }
            true
        }
        is PendingDecision.PlaceTwoClans -> {
            val needed = minOf(2, st.player(decision.player).reserve)
            val placed = ui.placements.sumOf { it.count }
            if (placed < needed) {
                val existing = ui.placements.firstOrNull { it.territory == id }
                if (existing != null) ui.placements.remove(existing)
                ui.placements.add(Placement(id, (existing?.count ?: 0) + 1))
            }
            true
        }
        else -> false
    }
}
