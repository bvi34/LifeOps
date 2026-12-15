package com.prep.app.logic

import java.time.LocalDate
import java.time.LocalDateTime

/** An NWS watch, warning or advisory, reduced to what Prep shows and acts on. */
data class AlertInfo(
    val event: String,
    /** 0 unknown … 4 extreme — LifeOps' `AlertSeverity.rank`. */
    val severityRank: Int,
    val headline: String?,
    val onset: LocalDateTime?,
    val expires: LocalDateTime?
)

/**
 * Which alerts matter for a day, and what they do to the outfit.
 *
 * An alert is shown when its span touches the day at all (a missing onset or expiry is open-ended),
 * worst first. Cold-type alerts — the ones whose whole message is "it is more dangerous out there
 * than the thermometer suggests" — dress everybody one step warmer, which is the only change an
 * alert makes to a card; everything else it has to say, it says in its own banner.
 */
object AlertImpact {

    /** Degrees a cold-weather alert adds to everybody's dress-for offset. */
    const val COLD_SHIFT_F = 5

    private val COLD_WORDS = listOf(
        "wind chill", "extreme cold", "cold weather", "winter storm", "winter weather",
        "blizzard", "ice storm", "freeze", "frost", "snow squall", "lake effect snow"
    )
    private val HEAT_WORDS = listOf("heat")

    fun forDay(alerts: List<AlertInfo>, date: LocalDate): List<AlertInfo> {
        val start = date.atStartOfDay()
        val end = date.plusDays(1).atStartOfDay()
        return alerts
            .filter { (it.onset == null || it.onset.isBefore(end)) && (it.expires == null || it.expires.isAfter(start)) }
            .sortedByDescending { it.severityRank }
    }

    fun isCold(alert: AlertInfo): Boolean = COLD_WORDS.any { it in alert.event.lowercase() }

    fun isHeat(alert: AlertInfo): Boolean = HEAT_WORDS.any { it in alert.event.lowercase() }

    /** The cold shift for a day's alerts, named after the worst cold one — or null if none is cold. */
    fun coldShift(dayAlerts: List<AlertInfo>): AlertShift? =
        dayAlerts.firstOrNull { isCold(it) }?.let { AlertShift(it.event, COLD_SHIFT_F) }
}
