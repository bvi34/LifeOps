package com.prep.app.logic

import com.google.gson.Gson
import java.time.LocalDate

/** The three plant groups Google's Pollen API reports a Universal Pollen Index for. */
enum class PollenType(val code: String, val label: String) {
    GRASS("GRASS", "Grass"),
    TREE("TREE", "Tree"),
    WEED("WEED", "Weed");

    companion object {
        fun fromCode(code: String?): PollenType? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }

        /**
         * Which groups an allergy written in Health is about. "Grass" and "ragweed" are specific;
         * "pollen", "hay fever" and "seasonal" mean all three. Null when the allergy is not to
         * pollen at all — peanuts, penicillin, cats.
         */
        fun forAllergy(substance: String): Set<PollenType>? {
            val s = substance.lowercase()
            val found = buildSet {
                if (listOf("grass", "timothy", "bermuda", "rye").any { it in s }) add(GRASS)
                if (listOf("tree", "birch", "oak", "maple", "cedar", "pine", "olive", "alder", "elm", "juniper").any { it in s }) add(TREE)
                if (listOf("weed", "ragweed", "mugwort", "plantain", "nettle").any { it in s }) add(WEED)
            }
            if (found.isNotEmpty()) return found
            return if (listOf("pollen", "hay fever", "hayfever", "seasonal", "allergic rhinitis").any { it in s }) entries.toSet() else null
        }
    }
}

/**
 * One day's pollen: each plant group's Universal Pollen Index, 0 (none) to 5 (very high).
 * Groups missing from the response are simply absent — out of season, or not measured there.
 */
data class PollenDay(val date: LocalDate, val levels: Map<PollenType, Int>) {

    fun level(type: PollenType): Int = levels[type] ?: 0

    /** The highest level among [types], and which one it is. */
    fun worstOf(types: Set<PollenType>): Pair<PollenType, Int>? =
        types.map { it to level(it) }.maxByOrNull { it.second }?.takeIf { it.second > 0 }

    /** "Pollen: grass high · tree low", or null on a day with none to speak of. */
    fun summary(): String? {
        val parts = PollenType.entries
            .filter { level(it) >= 1 }
            .sortedByDescending { level(it) }
            .map { "${it.label.lowercase()} ${category(level(it)).lowercase()}" }
        return if (parts.isEmpty()) null else "Pollen: " + parts.joinToString(" · ")
    }

    companion object {
        /** The UPI's own words for each step. */
        fun category(level: Int): String = when (level) {
            0 -> "None"
            1 -> "Very low"
            2 -> "Low"
            3 -> "Moderate"
            4 -> "High"
            else -> "Very high"
        }

        /** Moderate and up is where people with the allergy start to notice. */
        const val ACT_LEVEL = 3
    }
}

/**
 * Google Pollen API `forecast:lookup` responses, parsed. Pure, and lenient: a day or a group it
 * cannot read is skipped, and a body it cannot read at all is no pollen rather than an exception.
 */
object PollenParser {

    private data class Response(val dailyInfo: List<DailyInfo>? = null)
    private data class DailyInfo(val date: DateParts? = null, val pollenTypeInfo: List<TypeInfo>? = null)
    private data class DateParts(val year: Int = 0, val month: Int = 0, val day: Int = 0)
    private data class TypeInfo(val code: String? = null, val indexInfo: IndexInfo? = null)
    private data class IndexInfo(val value: Int? = null)

    private val gson = Gson()

    fun parse(json: String): List<PollenDay> {
        val response = runCatching { gson.fromJson(json, Response::class.java) }.getOrNull() ?: return emptyList()
        return response.dailyInfo.orEmpty().mapNotNull { info ->
            val d = info.date ?: return@mapNotNull null
            val date = runCatching { LocalDate.of(d.year, d.month, d.day) }.getOrNull() ?: return@mapNotNull null
            val levels = info.pollenTypeInfo.orEmpty().mapNotNull { t ->
                val type = PollenType.fromCode(t.code) ?: return@mapNotNull null
                val value = t.indexInfo?.value ?: return@mapNotNull null
                type to value.coerceIn(0, 5)
            }.toMap()
            PollenDay(date, levels)
        }
    }
}
