package com.larson.inis_base_game.ui.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.ClanMove
import com.larson.inis.core.model.GameState
import com.larson.inis.core.model.Placement
import com.larson.inis.core.model.PlayerId
import com.larson.inis.core.model.Removal
import com.larson.inis.core.model.Targets
import com.larson.inis.core.model.TerritoryId
import com.larson.inis.core.model.TileType

/**
 * Collects the full declaration of a Season card before it is submitted (Inis requires
 * declarations to be complete so Geis can react to them).
 *
 * The wizard is a small step machine: [currentStep] names what is still missing; the
 * DecisionPanel renders pickers for it and the board highlights [territoryChoices].
 */
class PlayWizard(
    val card: CardId,
    val seat: PlayerId,
) {
    var mode by mutableStateOf<String?>(null)
    var territory by mutableStateOf<TerritoryId?>(null)
    var destTerritory by mutableStateOf<TerritoryId?>(null)
    var player by mutableStateOf<Int?>(null)
    var count by mutableStateOf(1)
    val cards = mutableStateListOf<CardId>()
    val moves = mutableStateListOf<ClanMove>()
    val placements = mutableStateListOf<Placement>()
    val removals = mutableStateListOf<Removal>()

    /** What the wizard still needs. */
    enum class Step {
        MODE, TERRITORY, DEST_TERRITORY, PLAYER, CARDS, MOVES, PLACEMENTS, MIXED, READY
    }

    fun currentStep(state: GameState): Step = when (card) {
        "new_alliance" -> when {
            mode == null -> Step.MODE
            territory == null -> Step.TERRITORY
            mode == "replace" && player == null -> Step.PLAYER
            else -> Step.READY
        }

        "citadel", "sanctuary", "festival", "epic_kernunos_sanctuary",
        "epic_children_of_dana", "epic_dagdas_harp", "warlord",
        -> if (territory == null) Step.TERRITORY else Step.READY

        "epic_balors_eye" -> when {
            territory == null -> Step.TERRITORY
            player == null -> Step.PLAYER
            else -> Step.READY
        }

        "epic_breas_tyranny" -> when {
            territory == null -> Step.TERRITORY
            player == null -> Step.PLAYER
            destTerritory == null -> Step.DEST_TERRITORY
            else -> Step.READY
        }

        "migration" -> when {
            territory == null -> Step.TERRITORY
            else -> Step.MOVES
        }

        "conquest" -> when {
            territory == null -> Step.TERRITORY
            else -> Step.MOVES
        }

        "emissaries", "epic_manannans_horses", "adv_plains", "scouts_spies" -> when {
            card == "scouts_spies" && player == null -> Step.PLAYER
            else -> Step.MOVES
        }

        "new_clans", "craftsmen_peasants", "epic_eriu", "epic_nuada_silverhand" ->
            Step.PLACEMENTS

        "epic_other_world" -> if (territory == null) Step.TERRITORY else Step.MIXED

        "adv_misty_lands" -> Step.CARDS

        "epic_morrigan" -> when {
            mode == null -> Step.MODE
            (mode == "clash" || mode == "flip_clash") && territory == null -> Step.TERRITORY
            (mode == "clash" || mode == "flip_clash") && player == null -> Step.PLAYER
            else -> Step.READY
        }

        else -> Step.READY // cards with no up-front targets
    }

    /** Board highlight choices for the current step. */
    fun territoryChoices(state: GameState): List<TerritoryId> {
        val present = state.territories.filter { it.present(seat) }
        return when (card) {
            "citadel" -> present.filter { !it.tile.forbidsCitadels }.map { it.id }
            "sanctuary", "epic_dagdas_harp", "warlord" -> present.map { it.id }
            "festival" -> present.filter { it.sanctuaries > 0 }.map { it.id }
            "epic_kernunos_sanctuary" -> present.filter { it.sanctuaries == 0 }.map { it.id }
            "epic_children_of_dana" -> state.territories.map { it.id }
            "new_alliance" ->
                if (mode == "replace") {
                    state.territories.filter { t ->
                        t.present(seat) && t.clans.any { (o, c) -> o != seat && c >= 2 }
                    }.map { it.id }
                } else {
                    present.map { it.id }
                }
            "epic_balors_eye" -> state.territories.filter { it.totalClans > 0 }.map { it.id }
            "epic_breas_tyranny" ->
                if (destTerritory == null && player != null && territory != null) {
                    state.territory(territory!!).adjacent.toList()
                } else {
                    present.filter { t ->
                        t.adjacent.isNotEmpty() && t.clans.any { (o, c) -> o != seat && c > 0 }
                    }.map { it.id }
                }
            "migration" -> present.filter { it.clansOf(seat) > 0 && it.adjacent.isNotEmpty() }
                .map { it.id }
            "conquest" -> state.territories.filter { t ->
                t.adjacent.any { state.territory(it).clansOf(seat) > 0 }
            }.map { it.id }
            "epic_other_world" -> present.filter { it.sanctuaries > 0 }.map { it.id }
            "epic_morrigan" -> state.territories.filter { it.totalClans > 0 }.map { it.id }
            else -> emptyList()
        }
    }

    /** Player choices for the current step. */
    fun playerChoices(state: GameState): List<PlayerId> = when (card) {
        "scouts_spies" -> state.players.indices.filter { it != seat }
        "new_alliance" -> territory?.let { t ->
            state.territory(t).clans.filter { (o, c) -> o != seat && c >= 2 }.keys.toList()
        } ?: emptyList()
        "epic_balors_eye" -> territory?.let { t ->
            state.territory(t).clans.filterValues { it > 0 }.keys.toList()
        } ?: emptyList()
        "epic_breas_tyranny" -> territory?.let { t ->
            state.territory(t).clans.filter { (o, c) -> o != seat && c > 0 }.keys.toList()
        } ?: emptyList()
        "epic_morrigan" -> territory?.let { t ->
            state.territory(t).clans.filterValues { it > 0 }.keys.toList()
        } ?: emptyList()
        else -> emptyList()
    }

    /** Builds the final declaration for submission. */
    fun buildTargets(): Targets {
        var t = Targets(option = "play", card = card)
        when (card) {
            "new_alliance" -> t = t.copy(mode = mode, territory = territory, player = player)
            "epic_morrigan" -> {
                if (mode == "flip" || mode == "flip_clash") t = t.copy(mode = "flip")
                if (mode == "clash" || mode == "flip_clash") {
                    t = t.copy(territory = territory, player = player)
                }
            }
            "epic_breas_tyranny" -> t = t.copy(
                moves = listOf(ClanMove(territory!!, destTerritory!!, 1, owner = player)),
            )
            "epic_balors_eye" -> t = t.copy(territory = territory, player = player)
            "scouts_spies" -> t = t.copy(player = player, moves = moves.toList().ifEmpty { null })
            "migration", "conquest" -> t = t.copy(territory = territory, moves = moves.toList())
            "emissaries", "epic_manannans_horses", "adv_plains" -> t = t.copy(moves = moves.toList())
            "new_clans", "craftsmen_peasants", "epic_eriu", "epic_nuada_silverhand" ->
                t = t.copy(placements = placements.toList())
            "epic_other_world" -> t = t.copy(
                territory = territory,
                placements = placements.toList().ifEmpty { null },
                removals = removals.toList().ifEmpty { null },
            )
            "adv_misty_lands" -> t = t.copy(cards = cards.toList())
            else -> t = t.copy(territory = territory)
        }
        return t
    }

    companion object {
        /** Cards whose Season play needs no wizard at all. */
        fun needsWizard(card: CardId): Boolean = card !in setOf(
            "bard", "druid", "exploration", "adv_swamp", "epic_tuans_memory",
            "epic_champions_share", "epic_maeves_wealth", "epic_deirdres_beauty",
            "epic_stone_of_fal", "epic_tailtus_land", "master_craftsman",
        )

        /** Human labels for wizard modes. */
        fun modeOptions(card: CardId): List<Pair<String, String>> = when (card) {
            "new_alliance" -> listOf(
                "place" to "Place 1 clan",
                "replace" to "Replace an opposing clan",
            )
            "epic_morrigan" -> listOf(
                "flip" to "Flip the Flock of Crows",
                "clash" to "Initiate a clash",
                "flip_clash" to "Flip the crows AND initiate a clash",
                "none" to "Play with no effect",
            )
            else -> emptyList()
        }
    }
}

/** Move-source choices for the MOVES step (used by DecisionPanel's move builder). */
fun moveSources(state: GameState, wizard: PlayWizard): List<TerritoryId> = when (wizard.card) {
    "migration" -> listOfNotNull(wizard.territory)
    "conquest" -> wizard.territory?.let { target ->
        state.territory(target).adjacent.filter { state.territory(it).clansOf(wizard.seat) > 0 }
    } ?: emptyList()
    "adv_plains" -> state.territories.filter { it.tile == TileType.PLAINS }.map { it.id }
    "emissaries", "scouts_spies", "epic_manannans_horses" ->
        state.territories.filter { it.clansOf(wizard.seat) > 0 }.map { it.id }
    else -> emptyList()
}

/** Move-destination choices given a chosen source. */
fun moveDestinations(state: GameState, wizard: PlayWizard, from: TerritoryId): List<TerritoryId> =
    when (wizard.card) {
        "migration", "adv_plains", "emissaries", "scouts_spies" ->
            state.territory(from).adjacent.toList()
        "conquest" -> listOfNotNull(wizard.territory)
        "epic_manannans_horses" -> state.territories.map { it.id }.filter { it != from }
        else -> emptyList()
    }
