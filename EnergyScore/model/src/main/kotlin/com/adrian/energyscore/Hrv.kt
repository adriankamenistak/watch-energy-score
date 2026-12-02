package com.adrian.energyscore

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** HRV features of one unbroken run of clean beats. Bands and 5 Hz resampling follow Firstbeat's 2014 white paper. */
data class HrvFeatures(
    val hr: Double,          // bpm
    val rmssd: Double,       // ms
    val hf: Double?,         // ms², 0.15–0.40 Hz (vagal), null if the run is too short for spectra
    val lf: Double?,         // ms², 0.04–0.15 Hz
    val respHz: Double?,     // breathing rate from the RSA peak, 0.12–0.50 Hz
    val seconds: Double,
)

object Hrv {
    const val MIN_SECONDS = 60.0       // enough for RMSSD
    const val SPECTRAL_SECONDS = 150.0 // LF needs several of its 7–25 s cycles
    private const val FS = 5.0

    /** Valid beat range: anything outside is a sensor artifact. */
    fun plausible(ibi: Int) = ibi in 300..2000

    fun features(rr: List<Int>): HrvFeatures? {
        val seconds = rr.sum() / 1000.0
        if (seconds < MIN_SECONDS || rr.size < 40) return null
        val diffs = rr.zipWithNext { a, b -> (b - a).toDouble() }
        val rmssd = sqrt(diffs.sumOf { it * it } / diffs.size)
        val hr = 60_000.0 / rr.average()
        if (seconds < SPECTRAL_SECONDS) return HrvFeatures(hr, rmssd, null, null, null, seconds)

        val x = resampleDetrended(rr)
        val n = x.size
        val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / (n - 1)) } // Hann
        val wPow = w.sumOf { it * it }
        val df = FS / n
        // Periodogram, one-sided, scaled so a sine of amplitude A gives band power A²/2.
        fun psd(k: Int): Double {
            var re = 0.0; var im = 0.0
            for (i in 0 until n) { val a = 2 * PI * k * i / n; re += x[i] * w[i] * cos(a); im -= x[i] * w[i] * sin(a) }
            return 2 * (re * re + im * im) / (FS * wPow)
        }
        fun band(lo: Double, hi: Double) = ((lo / df).toInt() + 1..(hi / df).toInt()).sumOf { psd(it) } * df
        val respK = ((0.12 / df).toInt() + 1..(0.50 / df).toInt()).maxByOrNull { psd(it) }
        return HrvFeatures(hr, rmssd, band(0.15, 0.40), band(0.04, 0.15), respK?.let { it * df }, seconds)
    }

    /** Beat series → evenly spaced 5 Hz series (linear interpolation), minus its linear trend. */
    private fun resampleDetrended(rr: List<Int>): DoubleArray {
        val t = DoubleArray(rr.size); var acc = 0.0
        for (i in rr.indices) { acc += rr[i] / 1000.0; t[i] = acc }
        val n = ((t.last() - t.first()) * FS).toInt()
        val y = DoubleArray(n); var j = 0
        for (i in 0 until n) {
            val ti = t.first() + i / FS
            while (j < rr.size - 2 && t[j + 1] < ti) j++
            val f = (ti - t[j]) / (t[j + 1] - t[j])
            y[i] = rr[j] + f * (rr[j + 1] - rr[j])
        }
        val mi = (n - 1) / 2.0; val my = y.average()
        var sxy = 0.0; var sxx = 0.0
        for (i in 0 until n) { sxy += (i - mi) * (y[i] - my); sxx += (i - mi) * (i - mi) }
        val slope = sxy / sxx
        return DoubleArray(n) { y[it] - my - slope * (it - mi) }
    }

    fun lnFloor(v: Double) = ln(max(v, 1.0))
}

/**
 * Cuts a beat stream into unbroken windows of clean beats (~3 min, like Garmin's stress cadence).
 * An invalid beat, an implausible value or a >20% jump ends the current run: spectra need continuous timing.
 */
class BeatWindows(private val windowMs: Int = 180_000, private val minMs: Int = 60_000) {
    private val run = ArrayList<Int>()

    fun reset() = run.clear()

    /** [beats] = (interval ms, sensor says valid), oldest first, the last one ending at [endMs]. Returns (window, its end time). */
    fun add(beats: List<Pair<Int, Boolean>>, endMs: Long): List<Pair<List<Int>, Long>> {
        val out = ArrayList<Pair<List<Int>, Long>>()
        var t = endMs - beats.sumOf { it.first.toLong() }
        fun flush(end: Long) { if (run.sum() >= minMs) out += run.toList() to end; run.clear() }
        for ((ibi, valid) in beats) {
            t += ibi
            val ok = valid && Hrv.plausible(ibi)
            if (!ok || (run.isNotEmpty() && kotlin.math.abs(ibi - run.last()) > 0.2 * run.last())) {
                flush(t - ibi) // the run ended before this beat
                if (ok) run += ibi
                continue
            }
            run += ibi
            if (run.sum() >= windowMs) flush(t)
        }
        return out
    }
}
