package com.larson.inis.core

import com.larson.inis.core.model.PlayerColor
import kotlin.test.Test
import kotlin.test.assertEquals

class SmokeTest {
    @Test
    fun colorsRoundTrip() {
        assertEquals(4, PlayerColor.entries.size)
    }
}
