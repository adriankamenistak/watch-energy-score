package com.adrian.energyscore

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Body-Battery-style score, modelled on Firstbeat's published method (Garmin's exact formula is not public):
 * - Stress 0–100 from HRV vs the wearer's own range; below 25 = rest (charges), above drains faster the higher it is.
 * - Exercise is scored by heart-rate intensity instead of stress, like Firstbeat's "physical activity" state.
 * - Without fresh HRV it falls back to heart-rate-only rules.
 */
data class EnergyState(
    val score: Double = 50.0,
    val lastSampleMs: Long = 0L,
    val restingHr: Double = 60.0, // default until learned from the wearer's own data
    val asleep: Boolean = false,
    val stress: Double = -1.0,    // 0–100 like Garmin, -1 = none yet
    val stressMs: Long = 0L,
    val range: StressRange = StressRange(),
    val lastHrvMs: Long = 0L,
)

/** Personal low/high of the two raw stress indices (log units), learned as the 5th/95th percentile. */
data class StressRange(
    // Priors from typical adult values: sleep ≈ HR 60, RMSSD 50, HF 1000 ms²; stressed ≈ HR 85, RMSSD 20, HF 100 ms².
    val loSpectral: Double = -2.5, val hiSpectral: Double = -0.2,
    val loRmssd: Double = -3.7, val hiRmssd: Double = -1.5,
)

object EnergyModel {
    // shortcut: fixed max HR (no age setting), add an age input if drain feels off.
    const val MAX_HR = 190.0
    private const val MAX_GAP_MS = 30 * 60_000L      // longer gap = watch off wrist, change nothing
    private const val STRESS_FRESH_MS = 35 * 60_000L // older stress is ignored; Android delays the 15-min sensor cycle to ~25, at worst ~30 min
    const val ACTIVITY = 0.3                         // Firstbeat: >30% of max effort = physical activity, not stress

    /** Apply one heart-rate sample. Samples must be fed oldest first. [caffeineMg] = caffeine still in the body then. */
    fun step(s: EnergyState, hr: Double, timeMs: Long, caffeineMg: Double = 0.0): EnergyState {
        if (hr <= 0 || timeMs <= s.lastSampleMs) return s
        val gap = timeMs - s.lastSampleMs
        if (s.lastSampleMs == 0L || gap > MAX_GAP_MS) return s.copy(lastSampleMs = timeMs)

        val hours = gap / 3_600_000.0
        val rest = learnRestingHr(s.restingHr, hr, s.asleep, hours)
        val i = intensity(hr, rest)
        val stressFresh = s.stress >= 0 && abs(timeMs - s.stressMs) <= STRESS_FRESH_MS
        val recovery = Caffeine.recovery(caffeineMg)
        val score = when {
            i >= ACTIVITY -> s.score - activityDrain(i) * hours
            stressFresh -> {
                val relax = ((25 - s.stress) / 25).coerceIn(0.0, 1.0)
                val tension = ((s.stress - 25) / 75).coerceIn(0.0, 1.0)
                // Garmin: rest while awake charges far less than sleep ("sleep pressure").
                // Drain curve tuned so an ordinary day runs ~90 → 20–30, like typical Garmin days:
                // stress 40 ≈ 2/h, 75 ≈ 5/h, 100 = 9/h (Firstbeat's patent 2:1 recover:stress ratio is only illustrative).
                val charged = charge(s.score, (if (s.asleep) 0.25 else 0.06) * relax * recovery, hours)
                charged - (if (relax > 0) 0.0 else 1.0 + 8.0 * tension.pow(1.5)) * hours
            }
            // Heart-rate-only fallback.
            s.asleep -> charge(s.score, 0.25 * (1 - 3 * i).coerceIn(0.0, 1.0) * recovery, hours)
            i < 0.03 -> charge(s.score, 0.08 * recovery, hours)
            else -> s.score - activityDrain(i) * hours
        }
        return s.copy(score = score.coerceIn(0.0, 100.0), lastSampleMs = timeMs, restingHr = rest)
    }

    /** Apply one window of clean beat segments ending at [endMs] to update stress (0–100). */
    fun hrv(s: EnergyState, segments: List<List<Int>>, endMs: Long): EnergyState {
        val f = Hrv.windowFeatures(segments) ?: return s
        if (intensity(f.hr, s.restingHr) >= ACTIVITY) return s.copy(stress = -1.0) // exercising: no stress score

        // Learn the personal range by time, so it adapts at the same speed whatever the window length.
        val hours = if (s.lastHrvMs == 0L) 0.1 else ((endMs - s.lastHrvMs) / 3_600_000.0).coerceIn(0.0, 1.0)
        val r = s.range
        val (n, range) = if (f.hf != null && f.lf != null && f.respHz != null) {
            // Firstbeat patent: stress ∝ HR / (HF·LF); plus their note that breathing is slow relative to HR under stress.
            val x = ln(f.hr) - 0.5 * (Hrv.lnFloor(f.hf) + Hrv.lnFloor(f.lf)) + 0.25 * ln(f.hr / (f.respHz * 60))
            val lo = quantile(r.loSpectral, x, 0.05, hours); val hi = quantile(r.hiSpectral, x, 0.95, hours)
            norm(x, lo, hi) to r.copy(loSpectral = lo, hiSpectral = maxOf(hi, lo + 0.5))
        } else {
            // Short run: same idea with RMSSD (power ∝ amplitude², hence ×2), scaled to its own range so tiers agree.
            val x = ln(f.hr) - 2 * Hrv.lnFloor(f.rmssd)
            val lo = quantile(r.loRmssd, x, 0.05, hours); val hi = quantile(r.hiRmssd, x, 0.95, hours)
            norm(x, lo, hi) to r.copy(loRmssd = lo, hiRmssd = maxOf(hi, lo + 0.5))
        }
        val raw = 100 * n
        // Smooth like Garmin's 3-minute values: blend with the last reading by how much time passed (τ ≈ 5 min).
        val prevFresh = s.stress >= 0 && abs(endMs - s.stressMs) <= STRESS_FRESH_MS
        val a = if (prevFresh) 1 - exp(-abs(endMs - s.stressMs) / 300_000.0) else 1.0
        val stress = if (prevFresh) s.stress + a * (raw - s.stress) else raw
        return s.copy(stress = stress, stressMs = endMs, range = range, lastHrvMs = endMs)
    }

    // Streaming percentile (Robbins–Monro), 0.02 log-units per hour: a wrong prior is fixed in 2–3 days, then it drifts over weeks.
    private fun quantile(q: Double, x: Double, tau: Double, hours: Double) =
        q + 0.02 * hours * (tau - if (x < q) 1.0 else 0.0)

    private fun norm(x: Double, lo: Double, hi: Double) = ((x - lo) / (hi - lo)).coerceIn(0.0, 1.0)

    fun intensity(hr: Double, rest: Double) = ((hr - rest) / (MAX_HR - rest)).coerceIn(0.0, 1.0)

    private fun activityDrain(i: Double) = 1.5 + 60.0 * (i - 0.1).coerceAtLeast(0.0).pow(1.5)

    private fun charge(score: Double, ratePerHour: Double, hours: Double) =
        100 - (100 - score) * exp(-ratePerHour * hours)

    // Time-based, so it learns at the same speed whatever the sample rate is.
    private fun learnRestingHr(rest: Double, hr: Double, asleep: Boolean, hours: Double): Double {
        val tauHours = when {
            hr < rest -> 1.0  // new low: follow within about an hour
            asleep -> 20.0    // sleep HR slowly drifts the baseline up
            else -> return rest
        }
        return (rest + (hr - rest) * (1 - exp(-hours / tauHours))).coerceIn(35.0, 90.0)
    }
}
