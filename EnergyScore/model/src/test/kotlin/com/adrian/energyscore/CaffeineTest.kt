package com.adrian.energyscore

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

class CaffeineTest {
    private val h = 3_600_000L

    @Test fun halvesEveryFiveHoursAndAddsUp() {
        val doses = listOf(Dose(0, 80), Dose(5 * h, 100), Dose(20 * h, 500)) // the last one is still in the future
        assertEquals(80.0, Caffeine.activeMg(doses, 0))
        assert(abs(Caffeine.activeMg(doses, 10 * h) - (20 + 50)) < 1e-9)
    }

    @Test fun lateCaffeineMakesSleepChargeLessButNeverDrains() {
        fun night(doses: List<Dose>, stress: Double): Double {
            var s = EnergyState(score = 20.0, lastSampleMs = h, restingHr = 55.0, asleep = true)
            for (m in 1..480) {
                val t = h + m * 60_000L
                s = EnergyModel.step(s.copy(stress = stress, stressMs = t), 54.0, t, Caffeine.activeMg(doses, t))
            }
            return s.score
        }
        for (stress in listOf(5.0, -1.0)) { // with stress readings, and on heart rate alone
            val none = night(emptyList(), stress); val late = night(listOf(Dose(0, 200)), stress)
            println("night without caffeine ${none.toInt()}, with 200 mg an hour before bed ${late.toInt()}")
            assert(late < none - 1 && late > 20 + (none - 20) * 0.75)
        }
    }

    @Test fun caffeineDoesNotAddDrain() {
        val s = EnergyState(score = 80.0, lastSampleMs = h, restingHr = 55.0)
        assertEquals(EnergyModel.step(s, 160.0, h + 60_000), EnergyModel.step(s, 160.0, h + 60_000, 400.0))
    }

    @Test fun survivesSaveAndLoad() {
        val doses = listOf(Dose(1_796_335_544_707, 80), Dose(1_796_335_999_999, 120))
        assertEquals(doses, Caffeine.decode(Caffeine.encode(doses)))
        assertEquals(emptyList(), Caffeine.decode(""))
    }
}
