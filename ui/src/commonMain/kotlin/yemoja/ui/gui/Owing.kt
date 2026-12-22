package yemoja.ui.gui

import yemoja.data.Date
import yemoja.data.Item
import yemoja.data.ItemSet
import yemoja.data.OwnedItem
import yemoja.data.ReferenceableItem
import yemoja.data.Result
import yemoja.logic.Types
import yemoja.logic.owedBy
import yemoja.logic.retiredBy
import yemoja.logic.standingMaintenances
import yemoja.logic.titleOf

/*
 * What the logbook owes, worked out without a screen.
 *
 * See ../../../../../../gui/doc.md — `GUI-34`.
 */

/** How much notice an obligation is given before it falls due, in days. A month for all. `LOGIC-7`. */
internal const val NOTICE = 31

/** How long a medical is taken to run, in months. `GUI-34`. */
internal const val MEDICAL_MONTHS = 12

/**
 * Owed is one thing that has fallen due or is about to, and how pressing it is.
 *
 * [days] is how many are left, negative once the day has passed, so that one number both sorts
 * the list and says which of the two things happened. [about] is the id of the gear or the person
 * it is about, which a click on it opens.
 */
internal class Owed(
    val said: String,
    val days: Int,
    val about: String? = null,
    /** Whether the day, or the dives it was good for, have passed rather than merely being near. */
    val lapsed: Boolean = days < 0,
)

/**
 * Everything the logbook owes on [today], the most pressing first.
 *
 * Three things fall due: a piece of gear owing work, the user's medical, and their insurance.
 * Nothing else in the model carries a date it runs out on.
 *
 * **Only the user's own.** A logbook holds other people, and when their medicals run out is
 * their business rather than a banner on somebody else's home screen. Gear is not qualified
 * that way: a logbook's gear is the logbook's. Gear retired by [today] owes nothing.
 *
 * Anything falling due more than [NOTICE] days from now is left out, and so is anything the
 * logbook says nothing about. What lapsed is never left out however long ago it was: a cylinder
 * two years out of test is more of a problem than one due next week, not less.
 */
internal fun owedIn(set: ItemSet, user: Item?, today: Date, notice: Int = NOTICE): List<Owed> {
    val out = ArrayList<Owed>()
    for (gear in set.allOf(Types.GEAR)) {
        if (genericOf(gear) || retiredBy(gear, today)) continue
        for (work in standingMaintenances(gear)) {
            val days = dateOf(work, "valid_until")?.let { today.daysUntil(it).toInt() }?.takeIf { it <= notice }
            val dives = (work.single<Int>("dives_left") as? Result.Usable)?.value?.takeIf { it <= DIVES_NOTICE }
            if (days == null && dives == null) continue
            val lapsed = (days != null && days < 0) || (dives != null && dives < 0)
            // Sorted with the rest by days; a count of dives stands in where there is no day.
            out += Owed(workSaid(gear, work, days, dives), days ?: dives!!, idOf(set, gear), lapsed)
        }
    }
    if (user != null) {
        val you = idOf(set, user)
        ownedIn(user, "medical")?.let { medical ->
            dateOf(medical, "last_medical_check")?.let { checked ->
                val left = today.daysUntil(yearAfter(checked)).toInt()
                if (left <= notice) out += Owed(medicalSaid(left), left, you)
            }
        }
        ownedIn(user, "insurance")?.let { cover ->
            dateOf(cover, "end_date")?.let { ends ->
                val left = today.daysUntil(ends).toInt()
                if (left <= notice) out += Owed(insuranceSaid(cover, left), left, you)
            }
        }
    }
    return out.sortedBy { it.days }
}


/**
 * What a piece of gear owes, and when: *Twelve steel: pressure test due in 5 days.*
 *
 * The name, then what is owed, then when, rather than a sentence. What is owed is whatever the
 * reader typed — a service, a visual inspection, a cleaning — and no sentence takes all of those
 * without an article that is wrong for one of them.
 */
private fun workSaid(gear: Item, work: Item, days: Int?, dives: Int?): String {
    val what = owedBy(work) ?: "work"
    val byDate = days?.let(::dueSaid)
    // Both near reads as one: due in 3 days or in 1 dive.
    val byDives = dives?.let(::divesSaid)?.let { if (byDate != null && byDate.startsWith(DUE) && it.startsWith(DUE)) it.removePrefix(DUE) else it }
    val due = listOfNotNull(byDate, byDives).joinToString(" or ")
    return "${titleOf(gear)}: $what $due."
}

/** When work counted in dives falls due, or how far past it the dives have gone. `FEAT-17`. */
private fun divesSaid(left: Int): String = when {
    left < 0 -> "${counted(-left, "dive")} overdue"
    left == 0 -> "due now"
    else -> "due in ${counted(left, "dive")}"
}

private const val DUE = "due "

/** How many dives ahead work counted in dives is warned of. `FEAT-17`. */
internal const val DIVES_NOTICE = 10

private fun medicalSaid(left: Int): String = "Your medical check is ${dueSaid(left)}."

private fun insuranceSaid(cover: Item, left: Int): String {
    val name = textOf(cover, "name")?.let { " ($it)" } ?: ""
    return if (left < 0) {
        "Your insurance$name ran out ${agoOf(-left)}."
    } else {
        "Your insurance$name runs out ${withinOf(left)}."
    }
}

/** When something falls due, or how long it has been overdue. */
private fun dueSaid(left: Int): String =
    if (left < 0) "${spanOf(-left)} overdue" else "due ${withinOf(left)}"

/** How long there is left, as a reader says it. */
private fun withinOf(left: Int): String = when (left) {
    0 -> "today"
    1 -> "tomorrow"
    else -> "in ${spanOf(left)}"
}

/** How long ago a day was, as a reader says it. */
private fun agoOf(days: Int): String = if (days == 0) "today" else "${spanOf(days)} ago"

/**
 * A run of days as a reader counts it.
 *
 * Coarser the further off it is, because that is how far off it is worth knowing: five days
 * matters to the day and five years does not.
 */
private fun spanOf(days: Int): String = when {
    days == 1 -> "a day"
    days < 14 -> "$days days"
    days < 60 -> "${days / 7} weeks"
    days < 365 -> "${days / 30} months"
    days < 730 -> "a year"
    else -> "${days / 365} years"
}

/**
 * A year after [checked], which is how long a medical is taken to run.
 *
 * **Yemoja is guessing.** Nothing in a logbook says how long a certificate runs, and the answer
 * is not the same everywhere: age, the authority and an employer all change it. A year is the
 * common one and is what the warning leans on, which is why the warning says *falls due* rather
 * than claiming the certificate expired. `GUI-34`.
 *
 * The twenty-ninth of February has no answer a year later, and takes the twenty-eighth.
 */
internal fun yearAfter(checked: Date): Date {
    val year = checked.year + MEDICAL_MONTHS / Date.MONTHS_IN_YEAR
    val day = minOf(checked.day, Date.lengthOfMonth(year, checked.month))
    return Date(year, checked.month, day)
}

internal fun genericOf(item: Item): Boolean =
    (item.single<Boolean>("generic") as? Result.Usable)?.value == true

/** [item]'s id in [set], or absent where it has none there. */
private fun idOf(set: ItemSet, item: Item): String? = (item as? ReferenceableItem)?.let { set.idOf(it) }

private fun ownedIn(item: Item, name: String): OwnedItem? =
    (item.read(name) as? Result.Usable)?.value as? OwnedItem

private fun dateOf(item: Item, name: String): Date? =
    (item.single<Date>(name) as? Result.Usable)?.value

private fun textOf(item: Item, name: String): String? =
    (item.single<String>(name) as? Result.Usable)?.value?.ifBlank { null }
