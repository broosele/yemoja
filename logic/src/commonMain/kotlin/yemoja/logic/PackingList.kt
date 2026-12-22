package yemoja.logic

import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.Result
import yemoja.logic.pdf.TextPdf
import kotlin.math.roundToLong

/*
 * What one or more gear sets come to when they are packed together.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

/**
 * PackingList is the gear of one or more sets taken together, by category, with its totals.
 *
 * The sets are combined by [gearInAll], so a piece of the user's own that two sets hold is packed
 * once, generic items add up, and a set held by another that is also ticked is packed once.
 * `FEAT-27`. Immutable.
 */
class PackingList(
    /** The names of the sets, in the order they were given. */
    val sets: List<String>,
    /** Gear with no category first, then each category in alphabetical order. */
    val groups: List<PackedGroup>,
    /** What everything weighs, as a gear set's `mass` counts it. */
    val mass: Double,
    /** How much of that is lead, as a gear set's `weight` counts it. */
    val lead: Double,
    /** The names of the gear with no mass, which [mass] leaves out, each once. */
    val unweighed: List<String> = emptyList(),
) {

    /** The list as a PDF, with a box to tick before each line. */
    fun pdf(): String {
        val lines = ArrayList<TextPdf.Line>()
        lines += TextPdf.Line(TITLE, TextPdf.Style.TITLE)
        lines += TextPdf.Line(sets.joinToString(", "), TextPdf.Style.NOTE)
        for (group in groups) {
            group.category?.let { lines += TextPdf.Line(it, TextPdf.Style.HEADING) }
            for (line in group.lines) lines += TextPdf.Line(line.said, ticked = true)
        }
        lines += TextPdf.Line(totals, TextPdf.Style.HEADING)
        excluding?.let { lines += TextPdf.Line(it, TextPdf.Style.NOTE) }
        return TextPdf.write(lines)
    }

    /** The totals as one line: `Mass 9 kg, of which lead 6 kg`. */
    val totals: String get() = "Mass ${kilograms(mass)}, of which lead ${kilograms(lead)}"

    /** What the totals leave out, as a gear set's card says it, or absent where nothing is. */
    val excluding: String? get() = if (unweighed.isEmpty()) null else "excluding: ${unweighed.joinToString(", ")}"

    companion object {
        /** What the document is headed. */
        const val TITLE: String = "Packing list"
    }
}

/** PackedGroup is the gear of one category on a packing list. Immutable. */
class PackedGroup(
    /** As the gear writes it, or absent for gear filed under none. */
    val category: String?,
    /** By name. */
    val lines: List<PackedLine>,
)

/** PackedLine is one piece of gear on a packing list, and how many of it. Immutable. */
class PackedLine(val name: String, val count: Int) {
    /** As the list says it: `2 × 2 kg lead weight`, or the name alone for one. */
    val said: String get() = if (count == 1) name else "$count × $name"
}

/** What [sets] come to packed together, in the order given. */
fun packingListOf(sets: List<Item>): PackingList {
    val logbook = sets.firstOrNull()?.set
    val packed = gearInAll(sets)
    val counts = LinkedHashMap<String, Int>()
    for (element in packed) idIn(element)?.let { counts[it] = (counts[it] ?: 0) + 1 }
    val categories = counts.keys.associateWith { logbook?.get(it)?.let(::categoryOf) }
    // `Weights` and `weights` are one group, headed as the first of them was written.
    val byCategory = counts.entries.groupBy { (id, _) -> categories[id]?.lowercase() }
    val groups = byCategory.entries
        .sortedWith(compareBy({ it.key != null }, { it.key }))
        .map { (_, entries) ->
            PackedGroup(
                categories[entries.first().key],
                entries.map { (id, count) -> PackedLine(nameOf(logbook?.get(id), id), count) }
                    .sortedBy { it.name.lowercase() },
            )
        }
    return PackingList(
        sets = sets.map { titleOf(it) },
        groups = groups,
        mass = logbook?.let { massAmong(packed, it) } ?: 0.0,
        lead = logbook?.let { massAmong(packed, it, ::isLead) } ?: 0.0,
        unweighed = logbook?.let { book -> unweighedAmong(packed, book).map { nameOf(book[it], it) } }.orEmpty(),
    )
}

// Only gear has a category, and a gear set may name any item.
private fun categoryOf(item: Item): String? =
    if (item.description != GEAR) null else (item.single<String>("category") as? Result.Usable)?.value?.ifBlank { null }

/** An item's title, or the id it was named by where the logbook does not hold it. */
private fun nameOf(item: Item?, id: String): String = item?.let { titleOf(it) } ?: id

/** A mass as the list prints it: to a hundredth, as a card shows one, without a trailing zero, in kilograms. */
private fun kilograms(value: Double): String = "${plain((value * 100).roundToLong() / 100.0)} kg"
