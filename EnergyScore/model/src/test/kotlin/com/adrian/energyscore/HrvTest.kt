package com.adrian.energyscore

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic beats: RR(t) = mean + breathing wave (HF) + slow wave (LF), sampled beat by beat. */
fun synthBeats(meanMs: Double, hfAmp: Double, lfAmp: Double, seconds: Int, respHz: Double = 0.25, t0: Double = 0.0): List<Int> {
    val out = ArrayList<Int>(); var t = t0
    while (t - t0 < seconds) {
        val rr = meanMs + hfAmp * sin(2 * PI * respHz * t) + lfAmp * sin(2 * PI * 0.1 * t)
        out += rr.toInt(); t += rr / 1000
    }
    return out
}

class HrvTest {
    private val t = 1_000_000_000L

    @Test fun recoversHfPowerAndBreathingRate() {
        val f = Hrv.features(synthBeats(1000.0, 40.0, 0.0, 300))!!
        // A sine of amplitude A has power A²/2 = 800, but linear interpolation between ~4 beats per breath
        // attenuates it by sinc⁴(0.25) ≈ 0.66 (standard in RR analysis), so expect ≈ 525.
        assertTrue(abs(f.hf!! - 525) < 80, "hf ${f.hf}")
        assertTrue(abs(f.respHz!! - 0.25) < 0.02, "resp ${f.respHz}")
        assertTrue(f.lf!! < 80, "lf ${f.lf}")
    }

    @Test fun recoversLfPower() {
        val f = Hrv.features(synthBeats(1000.0, 0.0, 40.0, 300))!!
        assertTrue(abs(f.lf!! - 750) < 120, "lf ${f.lf}") // sinc⁴(0.1) ≈ 0.94 of 800
    }

    @Test fun shortRunsUseRmssdOnly() {
        val f = Hrv.features(synthBeats(1000.0, 40.0, 40.0, 90))!!
        assertNull(f.hf)
        assertNull(Hrv.features(synthBeats(1000.0, 40.0, 40.0, 30)))
    }

    @Test fun windowsBreakOnBadBeatsAndCutEvery3Minutes() {
        val w = BeatWindows()
        val good = List(400) { 1000 to true }               // 400 s of clean beats
        val bad = listOf(2300 to false, 456 to false)
        val out = w.add(good + bad + List(70) { 1000 to true } + listOf(1500 to true), 10_000_000L)
        // 400 s → two 3-min windows, the 40 s left is too short when bad beats cut it; 70 s cut by the 50% jump.
        assertEquals(listOf(180, 180, 70), out.map { it.first.size })
        assertEquals(out[0].second + 180_000, out[1].second)
    }

    private fun stressOf(meanMs: Double, hf: Double, lf: Double, seconds: Int, resp: Double = 0.25) =
        EnergyModel.hrv(EnergyState(restingHr = 55.0), synthBeats(meanMs, hf, lf, seconds, resp), t).stress

    @Test fun highHrLowHrvMeansStressInBothTiers() {
        for (sec in listOf(90, 300)) {
            val calm = stressOf(1050.0, 45.0, 45.0, sec)
            val tense = stressOf(720.0, 8.0, 12.0, sec, 0.3)
            assertTrue(calm < 25, "calm $calm ($sec s)")
            assertTrue(tense > 70, "tense $tense ($sec s)")
        }
    }

    @Test fun tiersAgreeOnTheSameSignal() {
        for ((mean, hf, lf) in listOf(Triple(1050.0, 45.0, 45.0), Triple(850.0, 20.0, 30.0), Triple(720.0, 8.0, 12.0))) {
            val short = stressOf(mean, hf, lf, 90); val long = stressOf(mean, hf, lf, 300)
            assertTrue(abs(short - long) <= 20, "short $short long $long for $mean/$hf/$lf")
        }
    }

    @Test fun exerciseGetsNoStressScore() {
        assertEquals(-1.0, stressOf(400.0, 3.0, 3.0, 120))
    }

    /** One simulated ordinary day, starting at bedtime: the battery should refill overnight and come back down. */
    @Test fun ordinaryDayCycles() {
        var s = EnergyState(score = 30.0, lastSampleMs = t, restingHr = 55.0, asleep = true)
        var clock = 0.0
        fun block(minutes: Int, mean: Double, hf: Double, lf: Double, resp: Double = 0.25) {
            repeat(minutes / 3) {
                val beats = synthBeats(mean, hf, lf, 180, resp, clock); clock += 180
                s = EnergyModel.hrv(s, beats, s.lastSampleMs + 180_000)
                if (it % 40 == 0) println("block mean=$mean stress=${"%.0f".format(s.stress)} score=${"%.1f".format(s.score)}")
                for (m in 1..3) s = EnergyModel.step(s, 60_000 / mean, s.lastSampleMs + 60_000)
            }
        }
        block(8 * 60, 1090.0, 50.0, 50.0)                    // sleep
        val morning = s.score
        s = s.copy(asleep = false)
        block(10 * 60, 860.0, 32.0, 40.0, 0.27)              // ordinary desk/house day (RMSSD ≈ 30 ms)
        block(60, 400.0, 3.0, 3.0)                           // workout (HR 150)
        block(2 * 60, 720.0, 10.0, 15.0, 0.3)                // stressful stretch
        block(3 * 60, 920.0, 30.0, 35.0)                     // calm evening
        println("morning $morning evening ${s.score} range ${s.range}")
        assertTrue(morning > 75, "morning $morning")
        assertTrue(s.score in 15.0..45.0, "evening ${s.score}")
    }
}
