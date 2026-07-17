package com.larson.inis.core.engine

import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Assigns stable positions to territories on an abstract plane. The board is a manually
 * managed adjacency graph (tiles physically touch 2..7 neighbors); positions only exist so
 * every client draws the same picture.
 *
 * Territories are laid out on a unit spacing of [SPACING]; a new tile is dropped at the
 * centroid of its chosen neighbors, then pushed outward from the board centroid until it
 * no longer overlaps an existing tile.
 */
object BoardLayout {

    const val SPACING = 100f
    private const val MIN_DIST = 0.95f * SPACING

    /** Positions for the initial setup: 2 = pair, 3 = triangle, 4 = ring. */
    fun initialPositions(count: Int): List<Pair<Float, Float>> = when (count) {
        2 -> listOf(0f to 0f, SPACING to 0f)
        3 -> listOf(0f to 0f, SPACING to 0f, SPACING / 2 to SPACING * 0.87f)
        4 -> listOf(0f to 0f, SPACING to 0f, SPACING to SPACING, 0f to SPACING)
        else -> error("Inis supports 2-4 players, got $count")
    }

    /** Initial adjacency: pair, full triangle, or a ring of four. */
    fun initialAdjacency(count: Int): List<Set<Int>> = when (count) {
        2 -> listOf(setOf(1), setOf(0))
        3 -> listOf(setOf(1, 2), setOf(0, 2), setOf(0, 1))
        4 -> listOf(setOf(1, 3), setOf(0, 2), setOf(1, 3), setOf(0, 2))
        else -> error("Inis supports 2-4 players, got $count")
    }

    /** Finds a position for a new tile adjacent to [adjacentTo], avoiding overlaps. */
    fun positionFor(state: GameState, adjacentTo: List<TerritoryId>): Pair<Float, Float> {
        val neighbors = adjacentTo.map { state.territory(it) }
        val cx = neighbors.map { it.x }.average().toFloat()
        val cy = neighbors.map { it.y }.average().toFloat()

        // Push away from the board centroid so growth is outward.
        val bx = state.territories.map { it.x }.average().toFloat()
        val by = state.territories.map { it.y }.average().toFloat()
        var dirX = cx - bx
        var dirY = cy - by
        val len = sqrt(dirX * dirX + dirY * dirY)
        if (len < 1e-3f) {
            dirX = 1f
            dirY = 0f
        } else {
            dirX /= len
            dirY /= len
        }

        // Try the centroid first, then step outward, then spiral if still crowded.
        var x = cx
        var y = cy
        var attempt = 0
        while (overlaps(state.territories, x, y) && attempt < 60) {
            attempt++
            val step = SPACING * 0.5f * attempt
            val angle = attempt * 0.9f
            x = cx + dirX * step + (cos(angle) * SPACING * 0.3f * (attempt / 10f))
            y = cy + dirY * step + (sin(angle) * SPACING * 0.3f * (attempt / 10f))
        }
        return x to y
    }

    private fun overlaps(territories: List<Territory>, x: Float, y: Float): Boolean =
        territories.any { t ->
            val dx = t.x - x
            val dy = t.y - y
            sqrt(dx * dx + dy * dy) < MIN_DIST
        }
}
