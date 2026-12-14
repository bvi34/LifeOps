package com.prep.app.logic

/** One job for tonight. [key] is what its tick is stored against, for tomorrow's date. */
data class NightItem(
    val key: String,
    val label: String,
    val note: String? = null,
    /** Set for the household's own nightly items, so they can be removed. */
    val userItemId: String? = null
)

/**
 * The night-before checklist: everything that can be done tonight so tomorrow morning is only
 * getting dressed and out. Built from tomorrow's plan (outfits, what each person carries, their
 * packed lunch, whether it is raining when they leave), what the menu needs thawed, and the
 * household's own nightly items ("sign the reading log", "charge the tablet").
 */
object NightBefore {

    /** The owner id the household's own nightly items are stored under in the checklist file. */
    const val OWNER = "_night"

    fun build(plan: DayPlan, thaw: List<String> = emptyList(), own: List<BagEntry> = emptyList()): List<NightItem> {
        val items = mutableListOf<NightItem>()
        plan.people.forEach { p ->
            val name = p.input.name
            p.outfit?.let { o ->
                val extras = p.checklist.filter { it.kind == CheckKind.BRING && it.key.startsWith("extra:") }.map { it.label.lowercase() }
                items += NightItem(
                    "clothes:${p.input.id}", "Lay out $name's clothes",
                    (listOf(o.top.label, o.bottoms.label.lowercase()) + extras).joinToString(" · ")
                )
            }
            val pack = p.checklist.filter {
                it.kind == CheckKind.GEAR || it.kind == CheckKind.BAG ||
                    (it.kind == CheckKind.HEALTH && !it.key.startsWith("health:med:")) ||
                    (it.kind == CheckKind.BRING && !it.key.startsWith("extra:"))
            }.map { it.label }.distinct()
            if (pack.isNotEmpty()) items += NightItem("bag:${p.input.id}", "Pack $name's bag", pack.joinToString(", "))
            p.checklist.firstOrNull { it.kind == CheckKind.FOOD && it.key == "food:lunch" }?.let { lunch ->
                val what = lunch.label.substringAfter("Packed lunch: ", "").ifEmpty { null }
                items += NightItem("lunch:${p.input.id}", "Pack $name's lunch", what ?: "Nothing planned yet")
            }
            val meds = p.checklist.filter { it.key.startsWith("health:med:") }
            if (meds.isNotEmpty()) {
                items += NightItem("meds:${p.input.id}", "Set out $name's medicine", meds.joinToString(", ") { listOfNotNull(it.label, it.note).joinToString(" ") })
            }
        }
        val wetOut = plan.people.filter { p -> p.timing.any { it.startsWith("Rain likely at") } }
        if (wetOut.isNotEmpty()) {
            items += NightItem("rain", "Rain gear by the door", "Wet when ${wetOut.joinToString(", ") { it.input.name }} leave" + if (wetOut.size == 1) "s" else "")
        }
        thaw.forEach { items += NightItem("thaw:${it.lowercase()}", "Move $it to the fridge to thaw") }
        own.forEach { items += NightItem("own:${it.id}", it.label, if (it.recurring) null else "Just tonight", it.id) }
        return items
    }
}
