package com.adrian.energyscore

import kotlin.math.pow

data class Dose(val timeMs: Long, val mg: Int)

object Caffeine {
    // shortcut: average adult half-life (varies ~2–10 h between people), make it a setting if it feels off.
    private const val HALF_LIFE_H = 5.0

    /** Estimated mg still in the body at [nowMs]. Ignores the ~30–45 min absorption time. */
    fun activeMg(doses: List<Dose>, nowMs: Long): Double =
        doses.filter { it.timeMs <= nowMs }.sumOf { it.mg * 0.5.pow((nowMs - it.timeMs) / 3_600_000.0 / HALF_LIFE_H) }

    /**
     * How well the body recharges with [mg] active: 1 = normal, down to 0.75 at 200 mg or more.
     * Caffeine makes sleep shorter and lighter. Only charging is slowed: heart rate and stress already show its drain.
     * shortcut: the 25% is an estimate, not a measured value; tune it once there are nights with and without caffeine.
     */
    fun recovery(mg: Double) = 1 - 0.25 * (mg / 200).coerceIn(0.0, 1.0)

    fun encode(doses: List<Dose>) = doses.joinToString(",") { "${it.timeMs}:${it.mg}" }

    fun decode(s: String): List<Dose> = s.split(",").mapNotNull { e ->
        val p = e.split(":")
        Dose(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null)
    }
}
