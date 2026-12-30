package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.dj.DjGainStaging
import kotlin.math.abs

/**
 * Gain-staging maths for the 2026-12-31 bass-distortion fix. The old
 * chain turned a +6 dB bass macro into a ~+17.7 dB cascade peak with
 * 0 dB headroom at boost <= 100% and a discontinuous soft clipper.
 */
class DjGainStagingTest {

    @Test
    fun bassMacroPeakIsCompensatedToWhatUserAsked() {
        // Bass macro +6 dB on overlapping bands: stacked peak 15 dB,
        // highest single band +6 dB, real cascade peak ~17.7 dB.
        assertEquals(17.7f, DjGainStaging.estimatedCascadePeakDb(15f, 6f), 0.2f)
        val factor = DjGainStaging.overlapCompensationFactor(15f, 6f)
        assertTrue(factor in 0.3f..0.4f)
        assertEquals(6f, DjGainStaging.compensatedPeakDb(15f, 6f), 0.01f)
    }

    @Test
    fun loneFaderIsNotCompensated() {
        assertEquals(1f, DjGainStaging.overlapCompensationFactor(12f, 12f), 0.001f)
        assertEquals(12f, DjGainStaging.compensatedPeakDb(12f, 12f), 0.01f)
        assertEquals(1f, DjGainStaging.overlapCompensationFactor(0f, 0f), 0.001f)
    }

    @Test
    fun autoHeadroomRisesWithPeakAndWiden() {
        assertEquals(0f, DjGainStaging.headroomDb(0f), 0.01f)
        assertEquals(0f, DjGainStaging.headroomDb(3f), 0.01f)
        assertEquals(3f, DjGainStaging.headroomDb(6f), 0.01f)
        assertEquals(9f, DjGainStaging.headroomDb(12f), 0.01f)
        assertEquals(12f, DjGainStaging.headroomDb(30f), 0.01f)
        assertTrue(DjGainStaging.headroomDb(6f, 1.35f) > DjGainStaging.headroomDb(6f, 1f))
        // Preamp is exactly the negative of the headroom.
        assertEquals(-3f, DjGainStaging.preampGainDb(15f, 6f), 0.01f)
    }

    @Test
    fun flatAt100IsUnityAndMakeupIsCapped() {
        assertEquals(0f, DjGainStaging.broadbandGainDb(100f, 0f, 0f), 0.01f)
        assertEquals(100f, DjGainStaging.effectiveBoostPercent(100f, 0f, 0f), 0.5f)
        // Bass max at 100%: -3 dB headroom + 2.25 dB makeup = -0.75 dB
        // broadband, bass itself +6 dB relative, no clipping stack.
        assertEquals(-0.75f, DjGainStaging.broadbandGainDb(100f, 15f, 6f), 0.01f)
        assertTrue(DjGainStaging.makeupDb(12f, 100f) <= DjGainStaging.MAX_MAKEUP_DB)
        // Makeup fades out as boost itself provides the gain.
        assertEquals(0f, DjGainStaging.makeupDb(9f, 300f), 0.01f)
        assertTrue(DjGainStaging.makeupDb(9f, 150f) < DjGainStaging.makeupDb(9f, 100f))
    }

    @Test
    fun noDipOrJumpCrossingBoost100() {
        // Old chain subtracted headroom only above 100%: up to a 2 dB
        // dip in one step. Every 1% step must now be tiny and monotonic.
        var previous = DjGainStaging.broadbandGainDb(90f, 15f, 6f)
        for (boost in 91..130) {
            val current = DjGainStaging.broadbandGainDb(boost.toFloat(), 15f, 6f)
            assertTrue("step at $boost%", abs(current - previous) < 0.15f)
            assertTrue("monotonic at $boost%", current >= previous - 0.001f)
            previous = current
        }
    }

    @Test
    fun softClipIsContinuousMonotonicAndBounded() {
        assertEquals(0f, DjGainStaging.softClip(0f), 0.001f)
        assertEquals(0.5f, DjGainStaging.softClip(0.5f), 0.001f)
        assertEquals(-0.5f, DjGainStaging.softClip(-0.5f), 0.001f)
        // Continuity at the knee (old clipper jumped 0.846 -> 0.66).
        val atKnee = DjGainStaging.softClip(DjGainStaging.SOFT_KNEE)
        val aboveKnee = DjGainStaging.softClip(DjGainStaging.SOFT_KNEE + 0.001f)
        assertTrue(abs(aboveKnee - atKnee) < 0.002f)
        var previous = -1f
        var x = -4f
        while (x <= 4f) {
            val y = DjGainStaging.softClip(x)
            assertTrue("bounded at $x", abs(y) < DjGainStaging.CEILING)
            assertTrue("monotonic at $x", y >= previous)
            previous = y
            x += 0.01f
        }
        assertEquals(
            DjGainStaging.softClip(2f), -DjGainStaging.softClip(-2f), 0.0001f
        )
        assertEquals(0f, DjGainStaging.softClip(Float.NaN), 0.001f)
    }

    @Test
    fun limiterTargetHoldsCeiling() {
        assertEquals(1f, DjGainStaging.limiterTargetGain(0.5f), 0.001f)
        assertEquals(1f, DjGainStaging.limiterTargetGain(DjGainStaging.CEILING), 0.001f)
        assertEquals(0.445f, DjGainStaging.limiterTargetGain(2f), 0.001f)
        assertTrue(DjGainStaging.limiterTargetGain(100f) >= 0.05f)
    }

    @Test
    fun normalizationHasNoHardSwitches() {
        assertEquals(0f, DjGainStaging.normalizationDb(-16f, 100f), 0.01f)
        assertEquals(6f, DjGainStaging.normalizationDb(-30f, 100f), 0.01f)
        assertEquals(0f, DjGainStaging.normalizationDb(-60f, 100f), 0.01f)
        assertEquals(0f, DjGainStaging.normalizationDb(-30f, 50f), 0.01f)
        // Silence boundary: old code jumped 0 -> +6 dB at -50 dBFS.
        var previous = DjGainStaging.normalizationDb(-60f, 100f)
        var rms = -59f
        while (rms <= -30f) {
            val current = DjGainStaging.normalizationDb(rms, 100f)
            assertTrue("rms step at $rms", abs(current - previous) < 0.8f)
            previous = current
            rms += 1f
        }
        // Boost boundary: old code dropped the whole lift below 100%.
        previous = DjGainStaging.normalizationDb(-30f, 60f)
        for (boost in 61..140) {
            val current = DjGainStaging.normalizationDb(-30f, boost.toFloat())
            assertTrue("boost step at $boost%", abs(current - previous) < 0.35f)
            previous = current
        }
        // Hot EQ curve shrinks the lift instead of stacking into limiter.
        assertTrue(
            DjGainStaging.normalizationDb(-30f, 100f, headroomDb = 6f) <
                DjGainStaging.normalizationDb(-30f, 100f, headroomDb = 0f)
        )
    }
}
