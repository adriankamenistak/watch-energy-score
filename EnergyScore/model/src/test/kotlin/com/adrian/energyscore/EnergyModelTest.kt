package com.adrian.energyscore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnergyModelTest {
    private val min = 60_000L

    private fun run(start: EnergyState, hr: Double, minutes: Int): EnergyState {
        var s = start
        for (i in 1..minutes) s = EnergyModel.step(s, hr, s.lastSampleMs + min)
        return s
    }

    private val base = EnergyState(score = 20.0, lastSampleMs = 1_000_000L, restingHr = 55.0)

    @Test fun eightHoursOfGoodSleepCharges() {
        val s = run(base.copy(asleep = true), 54.0, 8 * 60)
        assertTrue(s.score > 80, "score ${s.score}")
    }

    @Test fun hardRunDrains() {
        val s = run(base.copy(score = 80.0), 160.0, 60)
        assertTrue(s.score < 50, "score ${s.score}")
    }

    @Test fun calmDayDrainsSlowly() {
        val s = run(base.copy(score = 80.0), 65.0, 12 * 60)
        assertTrue(s.score in 30.0..70.0, "score ${s.score}")
    }

    @Test fun deskDayDoesNotEmptyTheBattery() {
        val s = run(base.copy(score = 80.0), 75.0, 16 * 60) // resting + 20 bpm all day
        assertTrue(s.score in 20.0..55.0, "score ${s.score}")
    }

    @Test fun stillNightChargesEvenWithoutSleepState() {
        val s = run(base, 55.0, 8 * 60)
        assertTrue(s.score > 40, "score ${s.score}")
    }

    @Test fun stressDrainsAndRelaxCharges() {
        fun awake(stress: Double): Double {
            var s = base.copy(score = 60.0, stress = stress)
            repeat(120) { s = EnergyModel.step(s.copy(stressMs = s.lastSampleMs + min), 62.0, s.lastSampleMs + min) }
            return s.score
        }
        assertTrue(awake(5.0) > 60, "relaxed ${awake(5.0)}")
        assertTrue(awake(80.0) < 50, "stressed ${awake(80.0)}")
    }

    @Test fun stressLastsUntilADelayedSensorRun() {
        val s = base.copy(score = 60.0, stress = 90.0, stressMs = base.lastSampleMs - 29 * min)
        assertTrue(run(s, 62.0, 1).score < run(base.copy(score = 60.0), 62.0, 1).score)
    }

    @Test fun staleStressFallsBackToHeartRate() {
        val old = base.copy(score = 60.0, stress = 90.0, stressMs = base.lastSampleMs - 60 * min)
        assertEquals(run(base.copy(score = 60.0), 62.0, 60).score, run(old, 62.0, 60).score)
    }

    @Test fun offWristGapChangesNothing() {
        val s = EnergyModel.step(base, 150.0, base.lastSampleMs + 2 * 3_600_000L)
        assertEquals(base.score, s.score)
    }

    @Test fun staysInRange() {
        assertEquals(0.0, run(base, 185.0, 300).score)
        assertTrue(run(base.copy(asleep = true), 50.0, 48 * 60).score <= 100.0)
    }

    @Test fun learnsLowerRestingHr() {
        val s = run(base.copy(asleep = true), 45.0, 120)
        assertTrue(s.restingHr < 48, "rest ${s.restingHr}")
    }
}
