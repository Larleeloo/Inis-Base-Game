package com.larson.inis.core.engine

import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId

/**
 * The board is a hexagonal grid. Every territory occupies one cell (axial coordinates
 * [Territory.hexQ]/[Territory.hexR]) and is adjacent to exactly the territories in the up
 * to six surrounding cells, so tiles interlock like a real Inis board.
 *
 * A new tile is placed by choosing which 2..6 existing territories it touches: the engine
 * looks for a free cell whose occupied neighbors are exactly that set and drops the tile
 * there. The chosen set therefore fully determines both the tile's position and the
 * adjacency graph the rules run on.
 */
object BoardLayout {

    /** The most territories a hexagonal tile can physically touch. */
    const val MAX_NEIGHBORS = 6

    /** An axial-coordinate hex cell. */
    data class Hex(val q: Int, val r: Int) {
        val neighbors: List<Hex>
            get() = DIRECTIONS.map { (dq, dr) -> Hex(q + dq, r + dr) }
    }

    /** The six axial direction offsets. */
    private val DIRECTIONS = listOf(1 to 0, 1 to -1, 0 to -1, -1 to 0, -1 to 1, 0 to 1)

    /**
     * Cells for the initial setup (one tile per player): 2 = pair, 3 = triangle,
     * 4 = rhombus. A chordless ring of four does not exist on a hex grid, so the
     * four-player board starts as a rhombus (each tile touches at least two others).
     */
    fun initialCells(count: Int): List<Hex> = when (count) {
        2 -> listOf(Hex(0, 0), Hex(1, 0))
        3 -> listOf(Hex(0, 0), Hex(1, 0), Hex(0, 1))
        4 -> listOf(Hex(0, 0), Hex(1, 0), Hex(0, 1), Hex(1, 1))
        else -> error("Inis supports 2-4 players, got $count")
    }

    fun cellOf(t: Territory): Hex = Hex(t.hexQ, t.hexR)

    /**
     * Every legal placement on the current board: a free cell paired with the 2..6
     * territories a tile there would touch. Sorted by (q, r) so every client agrees on
     * the order (and thus on tie-breaks).
     */
    fun validPlacements(state: GameState): List<Pair<Hex, Set<TerritoryId>>> {
        val byCell = state.territories.associateBy { cellOf(it) }
        val freeRim = byCell.keys.flatMap { it.neighbors }.toSet() - byCell.keys
        return freeRim
            .map { cell -> cell to cell.neighbors.mapNotNull { byCell[it]?.id }.toSet() }
            .filter { (_, touched) -> touched.size >= 2 }
            .sortedWith(compareBy({ it.first.q }, { it.first.r }))
    }

    /**
     * The free cell where a new tile touches exactly [adjacentTo], or null when no cell
     * of the grid does. Deterministic (first match in (q, r) order), so every client
     * places the tile in the same cell.
     */
    fun placementCellFor(state: GameState, adjacentTo: Collection<TerritoryId>): Hex? {
        val wanted = adjacentTo.toSet()
        return validPlacements(state).firstOrNull { it.second == wanted }?.first
    }
}
