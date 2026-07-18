package com.larson.inis.core.engine

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.AdvLoc
import com.larson.inis.core.model.AdvantageState
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.PendingDecision
import com.larson.inis.core.model.Phase
import com.larson.inis.core.model.PlayerColor
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.PlayerInfo
import com.larson.inis.core.model.PlayerState
import com.larson.inis.core.model.Territory
import com.larson.inis.core.model.TerritoryId
import com.larson.inis.core.model.TileType

object Setup {

    /** A fresh lobby. [seed] fixes all later shuffles/flips for reproducibility in tests. */
    fun newLobby(seed: Long = System.currentTimeMillis()): GameState =
        GameState(phase = Phase.LOBBY, rngState = seed)

    fun join(state: GameState, name: String, deviceId: String): GameState {
        require2(state.phase == Phase.LOBBY) { "Game already started" }
        require2(state.players.size < 4) { "Game is full" }
        require2(state.players.none { it.deviceId == deviceId && deviceId.isNotEmpty() }) {
            "This device already joined"
        }
        val used = state.players.map { it.color }.toSet()
        val color = PlayerColor.entries.first { it !in used }
        return state.copy(players = state.players + PlayerInfo(name, color, deviceId))
    }

    fun setColor(state: GameState, player: PlayerId, color: PlayerColor): GameState {
        require2(state.phase == Phase.LOBBY) { "Game already started" }
        require2(state.players.none { it.color == color }) { "Color already taken" }
        return state.copy(
            players = state.players.mapIndexed { i, p -> if (i == player) p.copy(color = color) else p },
        )
    }

    /**
     * Starts the game: shuffle tiles, lay out the initial board (one tile per player, each
     * adjacent to two others where possible), pick a random Brenn, flip the Flock of Crows,
     * then ask the Brenn to choose the Capital.
     */
    fun start(state: GameState): GameState {
        require2(state.phase == Phase.LOBBY) { "Game already started" }
        val n = state.players.size
        require2(n in 2..4) { "Inis needs 2-4 players" }

        var st = state.copy(
            phase = Phase.SETUP,
            playerStates = List(n) { PlayerState() },
            advantage = CardDefs.ADVANTAGE_CARDS.associate { it.id to AdvantageState(AdvLoc.NOT_IN_PLAY) },
            epicDiscard = emptyList(),
        )

        // Shuffle everything.
        val (tiles, st1) = st.withRandom { rng -> TileType.entries.shuffled(rng) }
        st = st1
        val (epic, st2) = st.withRandom { rng -> CardDefs.EPIC_CARDS.map { it.id }.shuffled(rng) }
        st = st2.copy(epicDeck = epic)

        // Initial board: one hex cell per tile, adjacency read off the grid.
        val startTiles = tiles.take(n)
        val cells = BoardLayout.initialCells(n)
        var sanctuarySupply = st.sanctuarySupply
        val territories = startTiles.mapIndexed { i, tile ->
            val startingSanctuary = tile.startsWithSanctuary && sanctuarySupply > 0
            if (startingSanctuary) sanctuarySupply--
            Territory(
                id = i + 1,
                tile = tile,
                adjacent = cells.indices
                    .filter { j -> j != i && cells[j] in cells[i].neighbors }
                    .map { it + 1 }
                    .toSet(),
                hexQ = cells[i].q,
                hexR = cells[i].r,
                sanctuaries = if (startingSanctuary) 1 else 0,
            )
        }
        var advantage = st.advantage
        for (t in territories) {
            advantage = advantage + (t.tile.advantageCardId to AdvantageState(AdvLoc.ON_TABLE))
        }
        st = st.copy(
            territories = territories,
            tileStack = tiles.drop(n),
            nextTerritoryId = n + 1,
            advantage = advantage,
            sanctuarySupply = sanctuarySupply,
        )
        for (t in territories.filter { it.sanctuaries > 0 }) {
            st = st.log("${t.tile.displayName} begins play with a Sanctuary.")
        }

        // Random Brenn, random initial turn direction.
        val (brenn, st3) = st.withRandom { rng -> rng.nextInt(n) }
        st = st3
        val (clockwise, st4) = st.withRandom { rng -> rng.nextBoolean() }
        st = st4.copy(brenn = brenn, clockwise = clockwise)
        st = st.log(
            "${st.playerName(brenn)} is the first Brenn. The Flock of Crows shows " +
                "${if (clockwise) "clockwise" else "counterclockwise"} turn order.",
        )

        // Brenn chooses the Capital territory (Citadels — and thus the Capital — cannot
        // be in the Swamp).
        val choices = st.territories.filter { !it.tile.forbidsCitadels }.map { it.id }
        val (id, st5) = st.allocDecisionId()
        return st5.copy(
            decisions = listOf(
                PendingDecision.ChooseCapital(
                    id = id, player = brenn,
                    prompt = "Choose the territory that will hold the Capital.",
                    choices = choices,
                ),
            ),
        )
    }

    /** Applies the Brenn's Capital choice and begins initial clan placement. */
    fun applyCapitalChoice(state: GameState, territory: TerritoryId): GameState {
        val tile = state.territory(territory)
        require2(!tile.tile.forbidsCitadels) { "The Capital cannot be placed in the Swamp" }
        var st = state
            .updateTerritory(territory) { it.copy(hasCapital = true, sanctuaries = it.sanctuaries + 1) }
            .copy(sanctuarySupply = state.sanctuarySupply - 1)
        st = st.log(
            "The Capital and a Sanctuary are built in ${tile.tile.displayName}.",
        )
        return nextInitialClanDecision(st)
    }

    /**
     * Issues the next "place one starting clan" decision. Starting with the Brenn and
     * following the crows' direction, each player in turn places one clan until everyone
     * has placed two.
     */
    fun nextInitialClanDecision(state: GameState): GameState {
        val n = state.playerCount
        val placedTotal = state.playerStates.sumOf { 12 - it.reserve }
        if (placedTotal >= 2 * n) {
            // Setup complete: begin round 1 with the Assembly.
            return AssemblyPhase.begin(state)
        }
        val order = state.turnOrder(state.brenn)
        val player = order[placedTotal % n]
        val (id, st) = state.allocDecisionId()
        return st.copy(
            decisions = listOf(
                PendingDecision.PlaceInitialClan(
                    id = id, player = player,
                    prompt = "Place one of your starting clans in any territory " +
                        "(${placedTotal / n + 1} of 2).",
                ),
            ),
        )
    }
}
