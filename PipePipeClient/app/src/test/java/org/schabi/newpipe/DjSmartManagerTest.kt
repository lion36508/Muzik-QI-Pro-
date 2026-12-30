package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.dj.DjSmartManager

/**
 * Loudness-first gain staging (2026-12-28): 100% = unity (same loudness
 * as the phone / no DSP), boost only adds on top, Smart never pulls the
 * requested boost down.
 */
class DjSmartManagerTest {

    @Test
    fun flatBoostIsExactUnityPlus() {
        assertEquals(0f, DjSmartManager.outputGainDb(100f, 0f), 0.01f)
        assertEquals(6.02f, DjSmartManager.outputGainDb(200f, 0f), 0.01f)
        assertEquals(9.54f, DjSmartManager.outputGainDb(300f, 0f), 0.01f)
        assertEquals(100f, DjSmartManager.effectiveBoostPercent(100f, 0f), 0.5f)
        assertEquals(300f, DjSmartManager.effectiveBoostPercent(300f, 0f), 0.5f)
    }

    @Test
    fun presetAt100IsNotQuieterThanPhone() {
        // Party-like stacked peak: old chain netted -6.5 dB at 100%.
        assertEquals(0f, DjSmartManager.outputGainDb(100f, 6.5f), 0.01f)
        assertTrue(DjSmartManager.outputGainDb(300f, 6.5f) > 9f)
    }

    @Test
    fun smartNeverPullsBoostDown() {
        assertEquals(300f, DjSmartManager.managedBoostPercent(300f, 14f, true), 0.01f)
        assertEquals(200f, DjSmartManager.managedBoostPercent(200f, 8.7f, true), 0.01f)
    }

    @Test
    fun partialHeadroomOnlyForExtremeCurves() {
        assertEquals(0f, DjSmartManager.partialHeadroomDb(6f), 0.01f)
        assertEquals(0.675f, DjSmartManager.partialHeadroomDb(8.7f), 0.01f)
        assertEquals(2f, DjSmartManager.partialHeadroomDb(20f), 0.01f)
    }

    @Test
    fun normalizationLiftsQuietAndLeavesNormalAlone() {
        assertEquals(0f, DjSmartManager.normalizationDb(-16f, 100f), 0.01f)
        assertEquals(6f, DjSmartManager.normalizationDb(-30f, 100f), 0.01f)
        assertTrue(DjSmartManager.normalizationDb(-30f, 300f) < 2f)
        assertEquals(0f, DjSmartManager.normalizationDb(-60f, 100f), 0.01f)
        assertEquals(0f, DjSmartManager.normalizationDb(-30f, 50f), 0.01f)
    }
}
