package com.h1161.driver.input

import com.h1161.driver.protocol.AuxiliaryReport
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyMapperAndScrollTest {

    @Test
    fun keyMapper_resolvesMultiplePressedKeys() {
        val mapper = KeyMapper()
        // K1 (bit 0), K3 (bit 2), K10 (bit 9) => 0x0205
        val report = AuxiliaryReport(pressedKeyMask = 0x0205)
        assertEquals(listOf(1, 3, 10), mapper.resolvePressedKeys(report))
        assertEquals("K1+K3+K10 (mask=0x0205)", mapper.formatActiveKeys(report))
    }

    @Test
    fun scrollEngine_computesIncrementalDeltasAndResetsOnLift() {
        val scroll = ScrollEngine()
        assertEquals(0, scroll.computeDelta(5))
        assertEquals(3, scroll.computeDelta(8))
        assertEquals(-2, scroll.computeDelta(6))
        assertEquals(0, scroll.computeDelta(null))
        assertEquals(0, scroll.computeDelta(2))
    }
}
