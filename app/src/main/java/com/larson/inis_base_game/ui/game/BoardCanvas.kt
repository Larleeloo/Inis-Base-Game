package com.larson.inis_base_game.ui.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Corner radius of a hex cell in board units; adjacent centers sit √3× this apart. */
private const val HEX_SIZE = 58f

/** Visual gap between neighboring tiles (each tile is drawn this much smaller). */
private const val HEX_GAP = 2.5f

private const val SQRT3 = 1.7320508f

/** Center of an axial hex cell in board units (pointy-top orientation). */
private fun hexCenter(q: Int, r: Int): Offset =
    Offset(HEX_SIZE * SQRT3 * (q + r / 2f), HEX_SIZE * 1.5f * r)

/** The axial cell containing a board-units point (fractional coords + cube rounding). */
private fun hexCellAt(boardPos: Offset): Pair<Int, Int> {
    val qf = (SQRT3 / 3f * boardPos.x - boardPos.y / 3f) / HEX_SIZE
    val rf = (2f / 3f * boardPos.y) / HEX_SIZE
    val sf = -qf - rf
    var q = qf.roundToInt()
    var r = rf.roundToInt()
    val s = sf.roundToInt()
    val dq = abs(q - qf)
    val dr = abs(r - rf)
    val ds = abs(s - sf)
    if (dq > dr && dq > ds) q = -r - s else if (dr > ds) r = -q - s
    return q to r
}

/**
 * The island: territories as interlocking hexagons on a pannable/zoomable hex grid.
 * Adjacency is the grid itself — tiles that share an edge are adjacent territories.
 * Clans are drawn as colored discs with counts, buildings as glyphs.
 *
 * - Tap reports the territory under the finger (selection or details, the caller decides).
 * - [previewCell] (with [previewLabel]) draws a ghost tile in the free cell where a
 *   pending new-territory placement would land, so the player sees the fit before
 *   confirming.
 */
@Composable
fun BoardCanvas(
    state: GameState,
    modifier: Modifier = Modifier,
    highlighted: Set<TerritoryId> = emptySet(),
    selected: Set<TerritoryId> = emptySet(),
    previewCell: Pair<Int, Int>? = null,
    previewLabel: String = "?",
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
    val currentOnTap by rememberUpdatedState(onTapTerritory)

    fun territoryAt(screenPos: Offset): Territory? {
        val boardPos = Offset((screenPos.x - offset.x) / scale, (screenPos.y - offset.y) / scale)
        val (q, r) = hexCellAt(boardPos)
        return currentState.territories.firstOrNull { it.hexQ == q && it.hexR == r }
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
                    onTap = { pos -> territoryAt(pos)?.let { currentOnTap(it.id) } },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Center the board on first layout.
            if (!autoCentered && state.territories.isNotEmpty()) {
                val centers = state.territories.map { hexCenter(it.hexQ, it.hexR) }
                val xs = centers.map { it.x }
                val ys = centers.map { it.y }
                val cx = xs.average().toFloat()
                val cy = ys.average().toFloat()
                val spanX = (xs.max() - xs.min()) + 6 * HEX_SIZE
                val spanY = (ys.max() - ys.min()) + 6 * HEX_SIZE
                scale = min(size.width / spanX, size.height / spanY).coerceIn(0.3f, 1.6f)
                offset = Offset(size.width / 2f - cx * scale, size.height / 2f - cy * scale)
                autoCentered = true
            }

            translate(offset)
            scaleAll(scale)

            for (t in state.territories) {
                drawTerritory(t, state, highlighted, selected, measurer)
            }

            previewCell?.let { (q, r) -> drawPreview(q, r, previewLabel, measurer) }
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

/** Pointy-top hexagon outline around [center] (screen units). */
private fun hexPath(center: Offset, cornerRadius: Float): Path = Path().apply {
    for (i in 0 until 6) {
        val angle = Math.toRadians(60.0 * i - 90.0)
        val px = center.x + cornerRadius * cos(angle).toFloat()
        val py = center.y + cornerRadius * sin(angle).toFloat()
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}

private fun DrawScope.drawTerritory(
    t: Territory,
    state: GameState,
    highlighted: Set<TerritoryId>,
    selected: Set<TerritoryId>,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    val c = hexCenter(t.hexQ, t.hexR)
    val center = toScreen(c.x, c.y)
    val hex = hexPath(center, (HEX_SIZE - HEX_GAP) * currentScale)
    // Vertical anchor for the tile's contents (name / glyphs / clans).
    val radius = HEX_SIZE * 0.8f * currentScale

    drawPath(hex, tileColor(t.tile))
    when {
        t.id in selected -> drawPath(hex, Color.White, style = Stroke(width = 6f))
        t.id in highlighted -> drawPath(hex, Color(0xFFFFEB3B), style = Stroke(width = 5f))
        else -> drawPath(hex, Color(0x66000000), style = Stroke(width = 2f))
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

    // Clans: one disc per player with a count. During a clash here, clans sheltered in
    // Citadels are split off and drawn as squares, so hiding clans are visible at a
    // glance (square = inside a Citadel, disc = exposed).
    val present = t.clans.filterValues { it > 0 }.toList().sortedBy { it.first }
    val clash = state.clash
    val sheltered = if (clash != null && clash.territory == t.id) clash.sheltered else emptyMap()
    val chips = buildList {
        for ((p, count) in present) {
            val hiding = (sheltered[p] ?: 0).coerceIn(0, count)
            if (count - hiding > 0) add(Triple(p, count - hiding, false))
            if (hiding > 0) add(Triple(p, hiding, true))
        }
    }
    val discR = 11f * currentScale
    val totalW = chips.size * (discR * 2 + 4f) - 4f
    var x = center.x - totalW / 2f + discR
    val y = center.y + radius * 0.42f
    for ((p, count, hiding) in chips) {
        val pc = playerColor(state.players[p].color)
        if (hiding) {
            val half = discR * 0.92f
            val topLeft = Offset(x - half, y - half)
            val square = Size(half * 2, half * 2)
            val corner = CornerRadius(2.5f * currentScale)
            drawRoundRect(pc, topLeft = topLeft, size = square, cornerRadius = corner)
            drawRoundRect(
                Color(0xCC000000),
                topLeft = topLeft, size = square, cornerRadius = corner,
                style = Stroke(width = 2.5f),
            )
        } else {
            drawCircle(pc, discR, Offset(x, y))
            drawCircle(Color(0x66000000), discR, Offset(x, y), style = Stroke(width = 1.5f))
        }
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

/** Ghost tile shown where a pending new-territory placement would land. */
private fun DrawScope.drawPreview(
    q: Int,
    r: Int,
    label: String,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    val c = hexCenter(q, r)
    val center = toScreen(c.x, c.y)
    val hex = hexPath(center, (HEX_SIZE - HEX_GAP) * currentScale)
    drawPath(hex, Color(0x33FFFFFF))
    drawPath(
        hex,
        Color.White,
        style = Stroke(width = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
    )
    val layout = measurer.measure(
        label,
        TextStyle(
            fontSize = (11 * currentScale).coerceIn(7f, 14f).sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        ),
    )
    drawText(
        layout,
        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
    )
}
