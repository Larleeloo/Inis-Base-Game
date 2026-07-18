package com.larson.inis_base_game.ui.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId
import kotlin.math.min

/** Radius of a territory disc in board units (positions come from BoardLayout). */
private const val TILE_RADIUS = 46f

/**
 * The island: territories as circular tiles on a pannable/zoomable plane, adjacency shown
 * as pale roads, clans as colored discs with counts, buildings as glyphs.
 *
 * - Tap reports the territory under the finger (selection or details, the caller decides).
 * - Long-press a tile and drag to rearrange the board for this device only: the move goes
 *   through [onMoveTerritory] into [positionOverrides] and is never synced or stored in
 *   the game state — roads (connections) simply follow the tile.
 */
@Composable
fun BoardCanvas(
    state: GameState,
    modifier: Modifier = Modifier,
    highlighted: Set<TerritoryId> = emptySet(),
    selected: Set<TerritoryId> = emptySet(),
    positionOverrides: Map<TerritoryId, Offset> = emptyMap(),
    onMoveTerritory: (TerritoryId, Offset) -> Unit = { _, _ -> },
    onTapTerritory: (TerritoryId) -> Unit = {},
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var autoCentered by remember { mutableStateOf(false) }
    val measurer = rememberTextMeasurer()

    // The pointerInput gesture coroutines below launch once and are NOT restarted when
    // this composable recomposes with new arguments. Every changing input must therefore
    // be read through rememberUpdatedState, otherwise the handlers act on a stale game
    // state / decision (this was the bug that made Exploration's adjacency picking dead
    // until the app was reopened).
    val currentState by rememberUpdatedState(state)
    val currentOverrides by rememberUpdatedState(positionOverrides)
    val currentOnTap by rememberUpdatedState(onTapTerritory)
    val currentOnMove by rememberUpdatedState(onMoveTerritory)

    fun boardPositionOf(t: Territory): Offset =
        currentOverrides[t.id] ?: Offset(t.x, t.y)

    fun territoryAt(screenPos: Offset): Territory? {
        val boardPos = Offset((screenPos.x - offset.x) / scale, (screenPos.y - offset.y) / scale)
        val hit = currentState.territories.minByOrNull { t ->
            val p = boardPositionOf(t)
            val dx = p.x - boardPos.x
            val dy = p.y - boardPos.y
            dx * dx + dy * dy
        } ?: return null
        val p = boardPositionOf(hit)
        val dx = p.x - boardPos.x
        val dy = p.y - boardPos.y
        val reach = TILE_RADIUS + 4f
        return if (dx * dx + dy * dy <= reach * reach) hit else null
    }

    Box(
        modifier
            .background(Color(0xFF16324A))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.3f, 4f)
                    offset += pan
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    // Registering a long-press handler keeps taps short-press only, so
                    // picking a tile up to drag never also fires the tap action.
                    onLongPress = {},
                    onTap = { pos -> territoryAt(pos)?.let { currentOnTap(it.id) } },
                )
            }
            .pointerInput(Unit) {
                // Long-press picks a tile up; the drag then moves it (board units).
                var dragging: TerritoryId? = null
                detectDragGesturesAfterLongPress(
                    onDragStart = { pos -> dragging = territoryAt(pos)?.id },
                    onDrag = { change, amount ->
                        val id = dragging ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        val t = currentState.territories.firstOrNull { it.id == id }
                            ?: return@detectDragGesturesAfterLongPress
                        currentOnMove(id, boardPositionOf(t) + amount / scale)
                    },
                    onDragEnd = { dragging = null },
                    onDragCancel = { dragging = null },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Center the board on first layout.
            if (!autoCentered && state.territories.isNotEmpty()) {
                val xs = state.territories.map { (positionOverrides[it.id] ?: Offset(it.x, it.y)).x }
                val ys = state.territories.map { (positionOverrides[it.id] ?: Offset(it.x, it.y)).y }
                val cx = xs.average().toFloat()
                val cy = ys.average().toFloat()
                val spanX = (xs.max() - xs.min()) + 200f
                val spanY = (ys.max() - ys.min()) + 200f
                scale = min(size.width / spanX, size.height / spanY).coerceIn(0.3f, 1.6f)
                offset = Offset(size.width / 2f - cx * scale, size.height / 2f - cy * scale)
                autoCentered = true
            }

            translate(offset)
            scaleAll(scale)

            fun posOf(t: Territory): Offset = positionOverrides[t.id] ?: Offset(t.x, t.y)

            // Adjacency roads — drawn to wherever the tiles currently sit, so
            // connections follow tiles the player has rearranged.
            for (t in state.territories) {
                for (n in t.adjacent) {
                    if (n < t.id) continue
                    val other = state.territories.firstOrNull { it.id == n } ?: continue
                    val a = posOf(t)
                    val b = posOf(other)
                    drawLine(
                        color = Color(0x4DFFFFFF),
                        start = toScreen(a.x, a.y),
                        end = toScreen(b.x, b.y),
                        strokeWidth = 5f,
                    )
                }
            }

            for (t in state.territories) {
                val p = posOf(t)
                drawTerritory(t, p.x, p.y, state, highlighted, selected, measurer)
            }
        }
    }
}

// Helpers to keep transforms explicit inside DrawScope.
private var currentOffset = Offset.Zero
private var currentScale = 1f

private fun DrawScope.translate(o: Offset) {
    currentOffset = o
}

private fun DrawScope.scaleAll(s: Float) {
    currentScale = s
}

private fun DrawScope.toScreen(x: Float, y: Float): Offset =
    Offset(x * currentScale + currentOffset.x, y * currentScale + currentOffset.y)

private fun DrawScope.drawTerritory(
    t: Territory,
    boardX: Float,
    boardY: Float,
    state: GameState,
    highlighted: Set<TerritoryId>,
    selected: Set<TerritoryId>,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    val center = toScreen(boardX, boardY)
    val radius = TILE_RADIUS * currentScale
    val color = tileColor(t.tile)

    drawCircle(color, radius, center)
    when {
        t.id in selected -> drawCircle(Color.White, radius, center, style = Stroke(width = 6f))
        t.id in highlighted -> drawCircle(Color(0xFFFFEB3B), radius, center, style = Stroke(width = 5f))
        else -> drawCircle(Color(0x66000000), radius, center, style = Stroke(width = 2f))
    }

    // Name.
    val label = t.tile.displayName
    val nameLayout = measurer.measure(
        label,
        TextStyle(
            fontSize = (11 * currentScale).coerceIn(7f, 14f).sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        ),
    )
    drawText(
        nameLayout,
        topLeft = Offset(center.x - nameLayout.size.width / 2f, center.y - radius * 0.55f),
    )

    // Buildings row: capital, sanctuaries, citadels, festival.
    val glyphs = buildString {
        if (t.hasCapital) append("★ ")
        if (t.sanctuaries > 0) append("▲${t.sanctuaries} ")
        if (t.citadels > 0) append("■${t.citadels} ")
        if (state.festivalTerritory == t.id) append("✦")
    }.trim()
    if (glyphs.isNotEmpty()) {
        val gl = measurer.measure(
            glyphs,
            TextStyle(fontSize = (10 * currentScale).coerceIn(7f, 13f).sp, color = Color(0xF2FFF8E1)),
        )
        drawText(gl, topLeft = Offset(center.x - gl.size.width / 2f, center.y - radius * 0.18f))
    }

    // Clans: one disc per player with a count.
    val present = t.clans.filterValues { it > 0 }.toList().sortedBy { it.first }
    val discR = 11f * currentScale
    val totalW = present.size * (discR * 2 + 4f) - 4f
    var x = center.x - totalW / 2f + discR
    val y = center.y + radius * 0.42f
    for ((p, count) in present) {
        val pc = playerColor(state.players[p].color)
        drawCircle(pc, discR, Offset(x, y))
        drawCircle(Color(0x66000000), discR, Offset(x, y), style = Stroke(width = 1.5f))
        val cl = measurer.measure(
            "$count",
            TextStyle(
                fontSize = (10 * currentScale).coerceIn(7f, 13f).sp,
                fontWeight = FontWeight.Bold,
                color = playerTextColor(state.players[p].color),
            ),
        )
        drawText(
            cl,
            topLeft = Offset(x - cl.size.width / 2f, y - cl.size.height / 2f),
        )
        x += discR * 2 + 4f
    }
}
