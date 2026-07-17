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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The island: territories as organic colored blobs on a pannable/zoomable plane,
 * adjacency shown as pale roads, clans as colored discs with counts, buildings as
 * glyphs. Tap reports the territory under the finger.
 */
@Composable
fun BoardCanvas(
    state: GameState,
    modifier: Modifier = Modifier,
    highlighted: Set<TerritoryId> = emptySet(),
    selected: Set<TerritoryId> = emptySet(),
    onTapTerritory: (TerritoryId) -> Unit = {},
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var autoCentered by remember { mutableStateOf(false) }
    val measurer = rememberTextMeasurer()

    Box(
        modifier
            .background(Color(0xFF16324A))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.3f, 4f)
                    offset += pan
                }
            }
            .pointerInput(state.territories.size) {
                detectTapGestures { pos ->
                    val boardPos = Offset((pos.x - offset.x) / scale, (pos.y - offset.y) / scale)
                    val hit = state.territories.minByOrNull { t ->
                        val dx = t.x - boardPos.x
                        val dy = t.y - boardPos.y
                        dx * dx + dy * dy
                    } ?: return@detectTapGestures
                    val dx = hit.x - boardPos.x
                    val dy = hit.y - boardPos.y
                    if (dx * dx + dy * dy <= 48f * 48f) onTapTerritory(hit.id)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Center the board on first layout.
            if (!autoCentered && state.territories.isNotEmpty()) {
                val cx = state.territories.map { it.x }.average().toFloat()
                val cy = state.territories.map { it.y }.average().toFloat()
                val spanX = (state.territories.maxOf { it.x } - state.territories.minOf { it.x }) + 200f
                val spanY = (state.territories.maxOf { it.y } - state.territories.minOf { it.y }) + 200f
                scale = min(size.width / spanX, size.height / spanY).coerceIn(0.3f, 1.6f)
                offset = Offset(size.width / 2f - cx * scale, size.height / 2f - cy * scale)
                autoCentered = true
            }

            translate(offset)
            scaleAll(scale)

            // Adjacency roads.
            for (t in state.territories) {
                for (n in t.adjacent) {
                    if (n < t.id) continue
                    val other = state.territories.firstOrNull { it.id == n } ?: continue
                    drawLine(
                        color = Color(0x4DFFFFFF),
                        start = toScreen(t.x, t.y),
                        end = toScreen(other.x, other.y),
                        strokeWidth = 5f,
                    )
                }
            }

            for (t in state.territories) {
                drawTerritory(t, state, highlighted, selected, measurer)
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
    state: GameState,
    highlighted: Set<TerritoryId>,
    selected: Set<TerritoryId>,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    val center = toScreen(t.x, t.y)
    val radius = 46f * currentScale
    val color = tileColor(t.tile)

    // Organic blob outline, seeded per territory so it is stable.
    val rng = Random(t.id * 7919L + t.tile.ordinal)
    val points = 9
    val path = Path()
    for (i in 0 until points) {
        val angle = i * (2.0 * Math.PI / points)
        val r = radius * (0.85f + rng.nextFloat() * 0.3f)
        val px = center.x + (cos(angle) * r).toFloat()
        val py = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()

    drawPath(path, color)
    when {
        t.id in selected -> drawPath(path, Color.White, style = Stroke(width = 6f))
        t.id in highlighted -> drawPath(path, Color(0xFFFFEB3B), style = Stroke(width = 5f))
        else -> drawPath(path, Color(0x66000000), style = Stroke(width = 2f))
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
