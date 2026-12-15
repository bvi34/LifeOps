package com.prep.app.logic

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The outer layer: the one decision a morning actually turns on. Ordered lightest to heaviest. */
enum class Layer(val label: String) {
    T_SHIRT("T-shirt"),
    LONG_SLEEVE("Long sleeves"),
    SWEATER("Sweater or hoodie"),
    LIGHT_JACKET("Light jacket"),
    JACKET("Jacket"),
    WINTER_COAT("Winter coat"),
    HEAVY_COAT("Heavy coat, layered");

    companion object {
        /**
         * The ladder, on the temperature a person should dress for. The steps are the ones a household
         * argues about at the door — the hoodie/light-jacket line and the jacket/coat line — rather
         * than an even spacing.
         */
        fun forDressF(f: Int): Layer = when {
            f >= 72 -> T_SHIRT
            f >= 62 -> LONG_SLEEVE
            f >= 54 -> SWEATER
            f >= 45 -> LIGHT_JACKET
            f >= 33 -> JACKET
            f >= 15 -> WINTER_COAT
            else -> HEAVY_COAT
        }
    }
}

enum class Bottoms(val label: String) {
    SHORTS("Shorts"),
    PANTS("Pants"),
    WARM_PANTS("Lined or layered pants"),
    SNOW_PANTS("Snow pants")
}

/** Everything beyond the top and the bottoms, in the order a card lists them. */
enum class Extra(val label: String) {
    THERMALS("Base layer"),
    HAT_GLOVES("Hat & gloves"),
    SCARF("Scarf"),
    SNOW_BOOTS("Snow boots"),
    GRIPPY_SHOES("Grippy shoes"),
    RAIN_JACKET("Rain jacket"),
    RAIN_BOOTS("Rain boots"),
    RAIN_COVER("Stroller rain cover"),
    UMBRELLA("Umbrella"),
    LAYERS("Dress in layers"),
    BLANKET("Blanket"),
    CAR_SEAT("No puffy coat in the car seat"),
    SUN_HAT("Sun hat"),
    SUNSCREEN("Sunscreen"),
    SUNGLASSES("Sunglasses"),
    SHADE("Keep in the shade"),
    WATER("Water bottle")
}

/** An active cold-weather alert, as the outfit sees it: a name for the reason, and how far to err. */
data class AlertShift(val event: String, val degreesF: Int)

data class Outfit(
    val top: Layer,
    val bottoms: Bottoms,
    val extras: List<Extra>,
    /** The temperature this person was dressed for: the coldest it feels, less their offset. */
    val dressForF: Int,
    /** Short, plain sentences saying why — the card's last line. */
    val reasons: List<String>
)

/**
 * Weather plus a person in, an outfit out.
 *
 * The rules are deliberately few and legible, because the household has to trust them at 7 AM
 * without opening anything: the coldest moment of the day picks the outer layer, the age band and
 * the person's own "runs cold / runs warm" shift that moment, and everything else is an extra with a
 * reason. A rule that cannot be said in one short sentence on the card does not belong here.
 */
object OutfitAdvisor {

    /**
     * [alert] is an active cold-weather warning (wind chill, winter storm…): the forecast's own
     * numbers already say it is cold, and the warning is a reason to err a step further.
     */
    fun dress(day: DayConditions, who: Wearer, alert: AlertShift? = null): Outfit {
        val band = who.band
        val dressFor = day.lowFeelsF - who.offsetF - (alert?.degreesF ?: 0)
        val dressHigh = day.highFeelsF - who.offsetF
        val top = Layer.forDressF(dressFor)
        val snowy = day.precip == Precip.SNOW || day.precip == Precip.MIX
        val wet = day.maxPrecipPct >= DayConditions.WET_PCT
        val maybeWet = day.maxPrecipPct >= DayConditions.MAYBE_PCT

        val bottoms = when {
            snowy && wet && band.isYoungChild && dressFor <= 34 -> Bottoms.SNOW_PANTS
            dressFor < 20 -> Bottoms.WARM_PANTS
            band == AgeBand.INFANT -> Bottoms.PANTS
            dressFor >= 70 || (dressFor >= 62 && dressHigh >= 78) -> Bottoms.SHORTS
            else -> Bottoms.PANTS
        }

        val extras = linkedSetOf<Extra>()
        val reasons = mutableListOf<String>()

        reasons += "Feels like ${day.lowFeelsF}° at ${clock(day.lowAt)}"
        when {
            band.offsetF > 0 && band != AgeBand.SENIOR ->
                reasons += "Dressed ${band.offsetF}° warmer — little ones lose heat faster"
            band == AgeBand.SENIOR -> reasons += "Dressed ${band.offsetF}° warmer"
            band == AgeBand.UNKNOWN -> reasons += "No birth date in People — dressed as an adult"
            else -> Unit
        }
        if (who.tolerance != Tolerance.NORMAL) reasons += who.tolerance.label
        if (alert != null) reasons += "Dressed ${alert.degreesF}° warmer for the ${alert.event.lowercase()}"

        // Cold.
        if (dressFor <= 10) extras += Extra.THERMALS
        if (dressFor <= 40) extras += Extra.HAT_GLOVES
        if (dressFor <= 25) extras += Extra.SCARF

        // Snow and ice.
        if (snowy && day.maxPrecipPct >= 30) {
            if (band != AgeBand.INFANT) extras += Extra.SNOW_BOOTS
            if (day.precip == Precip.MIX && band == AgeBand.SENIOR) extras += Extra.GRIPPY_SHOES
            reasons += if (day.precip == Precip.MIX) "Ice or a wintry mix" else "Snow expected"
        }

        // Rain.
        if (day.precip == Precip.RAIN || day.precip == Precip.MIX) {
            if (wet) {
                when (band) {
                    AgeBand.INFANT -> extras += Extra.RAIN_COVER
                    AgeBand.TODDLER, AgeBand.CHILD -> {
                        if (top <= Layer.JACKET) extras += Extra.RAIN_JACKET
                        if (!snowy) extras += Extra.RAIN_BOOTS
                    }
                    else -> {
                        if (top <= Layer.LIGHT_JACKET) extras += Extra.RAIN_JACKET
                        extras += Extra.UMBRELLA
                    }
                }
                reasons += "${day.maxPrecipPct}% chance of rain" + (day.wetFrom?.let { " from ${clock(it)}" } ?: "")
            } else if (maybeWet && band != AgeBand.INFANT) {
                extras += Extra.UMBRELLA
                reasons += "${day.maxPrecipPct}% chance of rain — just in case"
            }
        }

        // A morning coat that is too warm by afternoon.
        if (day.swingF >= 18 && top >= Layer.SWEATER) {
            extras += Extra.LAYERS
            reasons += "Warms to ${day.highFeelsF}° by ${clock(day.highAt)}"
        }

        // Babies and car seats: a puffy coat compresses in a crash and leaves the harness loose, so
        // the advice is coat off in the seat and a blanket over the buckled straps.
        if ((band == AgeBand.INFANT || band == AgeBand.TODDLER) && top >= Layer.WINTER_COAT) {
            extras += Extra.CAR_SEAT
        }
        if (band == AgeBand.INFANT && dressFor <= 45) extras += Extra.BLANKET

        // Sun and heat. The UV index decides when the forecast carries one; the old "sunny and
        // warm" guess stands in only when it does not.
        val under6mo = band == AgeBand.INFANT && (who.months ?: 0) < 6
        val uv = day.maxUv
        if (uv != null) {
            val threshold = if (who.sunSensitive) 2 else 3
            if (uv >= threshold) {
                if (under6mo) {
                    // Sunscreen is not advised under six months; shade and covering are.
                    extras += Extra.SHADE
                    extras += Extra.SUN_HAT
                } else {
                    extras += Extra.SUNSCREEN
                    if (band.isYoungChild || uv >= 6 || who.sunSensitive) extras += Extra.SUN_HAT
                    if (uv >= 6 && band != AgeBand.INFANT) extras += Extra.SUNGLASSES
                }
                reasons += "UV $uv" + (day.maxUvAt?.let { " at ${clock(it)}" } ?: "") +
                    if (who.sunSensitive) " — burns easily" else ""
            }
        } else if (day.sunny && day.highAirF >= 75) {
            if (under6mo) {
                // Sunscreen is not advised under six months; shade and covering are.
                extras += Extra.SHADE
                extras += Extra.SUN_HAT
            } else {
                extras += Extra.SUNSCREEN
                if (band.isYoungChild) extras += Extra.SUN_HAT
            }
        }
        if (day.highFeelsF >= 88) {
            extras += Extra.WATER
            reasons += "Feels like ${day.highFeelsF}° at the peak"
        }

        return Outfit(
            top = top,
            bottoms = bottoms,
            extras = Extra.entries.filter { it in extras },
            dressForF = dressFor,
            reasons = reasons
        )
    }

    private val CLOCK = DateTimeFormatter.ofPattern("h a", Locale.US)

    fun clock(t: LocalTime): String = t.format(CLOCK)
}
