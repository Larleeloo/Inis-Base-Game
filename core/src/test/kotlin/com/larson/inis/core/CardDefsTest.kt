package com.larson.inis.core

import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.TileType
import com.larson.inis.core.model.Timing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CardDefsTest {

    @Test
    fun componentCountsMatchTheBox() {
        assertEquals(17, CardDefs.ACTION_CARDS.size)
        assertEquals(16, CardDefs.ADVANTAGE_CARDS.size)
        assertEquals(30, CardDefs.EPIC_CARDS.size)
        assertEquals(63, CardDefs.ALL.size)
        assertEquals(16, TileType.entries.size)
    }

    @Test
    fun uniqueIds() {
        assertEquals(CardDefs.ALL.size, CardDefs.ALL.map { it.id }.toSet().size)
    }

    @Test
    fun actionDeckSizesPerPlayerCount() {
        assertEquals(13, CardDefs.actionDeck(2).size)
        assertEquals(13, CardDefs.actionDeck(3).size)
        assertEquals(17, CardDefs.actionDeck(4).size)
        // The four 4-player-only cards.
        assertEquals(
            setOf("emissaries", "master_craftsman", "raid", "scouts_spies"),
            CardDefs.ACTION_CARDS.filter { it.fourPlayerOnly }.map { it.id }.toSet(),
        )
    }

    @Test
    fun everyTileHasExactlyOneAdvantageCard() {
        for (tile in TileType.entries) {
            val adv = CardDefs.advantageFor(tile)
            assertEquals(CardType.ADVANTAGE, adv.type)
            assertEquals(tile, adv.tile)
        }
        assertEquals(16, CardDefs.ADVANTAGE_CARDS.mapNotNull { it.tile }.toSet().size)
    }

    @Test
    fun timingTextConsistency() {
        for (card in CardDefs.ALL) {
            when (card.timing) {
                Timing.SEASON -> assertNotNull(card.seasonText, card.id)
                Timing.TRISKEL -> assertNotNull(card.triskelText, card.id)
                Timing.BOTH -> {
                    assertNotNull(card.seasonText, card.id)
                    assertNotNull(card.triskelText, card.id)
                }
            }
            if (card.triskelText != null) assertNotNull(card.triskelTrigger, card.id)
        }
    }

    @Test
    fun tileEffectFlags() {
        assertTrue(TileType.SWAMP.forbidsCitadels)
        assertTrue(TileType.MOUNTAINS.hasMoveToll)
        assertTrue(TileType.GATES_OF_TIR_NA_NOG.hasTurnDirectionEffect)
        assertEquals(3, TileType.entries.count { it.effectText != null })
    }
}
