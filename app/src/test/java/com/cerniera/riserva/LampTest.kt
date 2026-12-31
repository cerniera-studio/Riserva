package com.cerniera.riserva

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lamp as Solco hears it (Quiete, 31 Dec 2026). */
class LampTest {
    @Test fun anOldReadingSaysNothing() {
        val now = 1_800_000_000_000L
        assertTrue(Lamp.fresh(now - 5 * 60_000L, now))
        // A night with the screen off is still the same evening's lamp
        assertTrue(Lamp.fresh(now - 10 * 3600_000L, now))
        assertFalse(Lamp.fresh(now - 25 * 3600_000L, now))
        assertFalse(Lamp.fresh(null, now))
    }
}
