package yemoja.logic

import yemoja.data.BooleanDescription
import yemoja.data.Cardinality
import yemoja.data.Date
import yemoja.data.DateDescription
import yemoja.data.Dimension
import yemoja.data.Element
import yemoja.data.FieldDescription
import yemoja.data.Item
import yemoja.data.ItemDescription
import yemoja.data.ItemSet
import yemoja.data.NumberDescription
import yemoja.data.Ordering
import yemoja.data.OwnedItem
import yemoja.data.OwnedItemDescription
import yemoja.data.Reference
import yemoja.data.ReferenceDescription
import yemoja.data.Result
import yemoja.data.Role
import yemoja.data.TextDescription
import yemoja.data.WholeNumberDescription

/*
 * What a piece of gear is, with the buoyancy and the maintenances it owns.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

/** Buoyancy is what a piece of gear does in the water, so that weighting can be worked out. */
private val BUOYANCY = ItemDescription(
    "buoyancy",
    listOf(
        NumberDescription("mass", Dimension.MASS),
        // What it pushes aside: the item, and any gas sealed inside it. Not a cylinder's
        // capacity, which is what fits in rather than what it displaces.
        NumberDescription("displaced_volume", Dimension.VOLUME),
        // How much of that is gas rather than solid, so that a suit losing lift with depth is
        // accounted for. It is not the foam's real gas content, which is higher.
        NumberDescription("compressible_fraction", Dimension.DIMENSIONLESS, range = 0.0..1.0),
        NumberDescription("lift_volume", Dimension.VOLUME),
        REMARKS,
    ),
)

/** Anything is allowed; these are the ones the manual names. */
private val MAINTENANCE_TYPES =
    setOf("visual inspection", "repair", "service", "cleaning")

private val MAINTENANCE_TYPE = TextDescription("type", suggestedSet = MAINTENANCE_TYPES)

private val FOLLOW_UP_TYPE = TextDescription("follow_up_type", suggestedSet = MAINTENANCE_TYPES)

/**
 * The fields offering one another's words, by field: what is typed into one is suggested for all.
 *
 * Declared here rather than found by comparing presets, since two fields shipping the same words
 * is not a statement that they share them. A follow-up type is a type of maintenance. `DATA-25`.
 */
internal val SHARED_WORDS: Map<FieldDescription, List<FieldDescription>> =
    listOf(MAINTENANCE_TYPE, FOLLOW_UP_TYPE).let { pool -> pool.associateWith { pool } }

/**
 * Maintenance is one thing done to a piece of gear, under a key on that gear.
 *
 * Absent so far: nothing of its own.
 */
private val MAINTENANCE = ItemDescription(
    "maintenance",
    listOf(
        MAINTENANCE_TYPE,
        DateDescription("date"),
        DateDescription("valid_until"),
        // How many dives the work is good for, counted from its `date`. Due on whichever of this
        // and `valid_until` comes first. `FEAT-17`.
        WholeNumberDescription("valid_for_dives"),
        // Against `valid_until` rather than `end_date`, and otherwise [INSURANCE]'s question.
        WholeNumberDescription("days_left", role = Role.Derived(::maintenancesDaysLeft)),
        WholeNumberDescription("dives_left", role = Role.Derived(::maintenancesDivesLeft)),
        BooleanDescription("expired", role = Role.Derived(::maintenancesExpired)),
        FOLLOW_UP_TYPE,
        ReferenceDescription("operator", targetType = "operator"),
        REMARKS,
    ),
    proposedId = ::maintenancesProposedKey,
)

/** What an item nobody called generic is: one of the user's own. */
private val ownGear: Result<Any> = Result.Usable(false, Result.Origin.DERIVED)

private fun maintenancesDaysLeft(work: Item): Result<Any> =
    if (superseded(work)) Result.Absent else remaining(work, "valid_until")

private fun maintenancesExpired(work: Item): Result<Any> {
    if (superseded(work)) return Result.Absent
    val byDate = passed(work, "valid_until")
    val dives = maintenancesDivesLeft(work) as? Result.Usable ?: return byDate
    val byDives = (dives.value as Int) < 0
    val dated = (byDate as? Result.Usable)?.value as? Boolean ?: false
    return Result.Usable(byDives || dated, Result.Origin.DERIVED)
}

/**
 * How many of `valid_for_dives` are left: the limit less the dives that took the gear after the
 * work's `date` and by today. Absent where there is no limit, or no date to count from.
 *
 * A dive on the day of the work is taken to be before it, since a service is not done between two
 * dives of one day often enough to count the other way. A dive not yet made is not counted.
 * Negative once the limit is passed, as `days_left` is. `FEAT-17`.
 */
private fun maintenancesDivesLeft(work: Item): Result<Any> {
    if (superseded(work)) return Result.Absent
    val limit = (work.single<Int>("valid_for_dives") as? Result.Usable)?.value ?: return Result.Absent
    val done = dateIn(work, "date") ?: return Result.Absent
    val gear = (work as? OwnedItem)?.parent ?: return Result.Absent
    val now = today()
    val dives = ((gear.list<Reference>("dives") as? Result.Usable)?.value.orEmpty())
        .mapNotNull { idIn(it)?.let { id -> gear.set[id] } }
        .count { dive -> dateIn(dive, "start_date")?.let { it > done && it <= now } == true }
    return Result.Usable(limit - dives, Result.Origin.DERIVED)
}

/** Whether later work on the same gear owes what [work] owed, so that [work] owes nothing. */
private fun superseded(work: Item): Boolean {
    val gear = (work as? OwnedItem)?.parent ?: return false
    return standingMaintenances(gear).none { it === work }
}

/**
 * The maintenance entries of [gear] that set a clock, the latest for each thing owed, less those
 * whose owed work has since been done.
 *
 * **The latest work counts.** An inspection done again replaces the one before it, which no
 * longer owes anything: warning about both put an item on the home screen twice, once for work
 * already redone. What is owed is [owedBy], so a pressure test done does not make an inspection
 * look current. Latest is by `date`, and by `valid_until` between entries that give no date. An
 * entry with neither `valid_until` nor `valid_for_dives` starts no clock and is passed over.
 * `GUI-34`.
 *
 * **Work done pays what was owed for it.** A service owing a visual inspection is settled by a
 * later entry whose `type` is that inspection, though the inspection itself owes a service and so
 * sets a clock of its own: grouped by what each owes, the service stood on and ran into negative
 * days after the inspection was done. `GUI-34`.
 */
fun standingMaintenances(gear: Item): List<Item> {
    val entries = ((gear.keyed<OwnedItem>("maintenances") as? Result.Usable)?.value.orEmpty())
        .values.mapNotNull { (it as? Element.Usable)?.value }
    return entries
        .filter { dateIn(it, "valid_until") != null || it.single<Int>("valid_for_dives") is Result.Usable }
        .groupBy { owedBy(it)?.lowercase() }
        .values
        .map { owing -> owing.maxWith(LATEST) }
        .filterNot { standing -> entries.any { later -> paid(standing, later) } }
}

/** Whether [later] is work done after [owing] of the kind [owing] owed. */
private fun paid(owing: Item, later: Item): Boolean {
    val owed = owedBy(owing) ?: return false
    val done = textIn(later, "type") ?: return false
    return done.equals(owed, ignoreCase = true) && LATEST.compare(later, owing) > 0
}

/** What a piece of work sets the clock for: its `follow_up_type` where it names one, else its `type`. */
fun owedBy(work: Item): String? = textIn(work, "follow_up_type") ?: textIn(work, "type")

/** Later work first by the day it was done, and by when it runs out where no day is given. */
private val LATEST: Comparator<Item> =
    compareBy({ dateIn(it, "date") }, { dateIn(it, "valid_until") })

private fun dateIn(item: Item, name: String): Date? = (item.single<Date>(name) as? Result.Usable)?.value

private fun textIn(item: Item, name: String): String? =
    (item.single<String>(name) as? Result.Usable)?.value?.ifBlank { null }

/** Anything is allowed; these are the ones the manual names. */
private val GEAR_CATEGORIES = setOf(
    "ABC",
    "BCD",
    "regulator",
    "cylinder",
    "suit",
    "weights",
    "instruments",
    "lighting",
    "photography",
    "accessory",
)

/**
 * Gear is a piece of equipment. A dive computer is gear like anything else.
 *
 * Absent so far: nothing of their own.
 */
internal val GEAR: ItemDescription = ItemDescription(
    "gear",
    listOf(
        TextDescription("name"),
        TextDescription("brand"),
        TextDescription("model"),
        TextDescription("serial"),
        // For a dive computer that asks for a code before it talks: the key it hands back once
        // the code is typed, kept so it is not asked again. Put there by a download. `LOGIC-24`.
        TextDescription("access_code", housekeeping = true),
        // Whether this describes a kind of item rather than one the user owns. Your own gear is
        // your own, so nothing written works out false. A default is a constant computation
        // rather than a field of its own. `DATA-56`.
        BooleanDescription("generic", role = Role.Overrideable { ownGear }),
        TextDescription("category", suggestedSet = GEAR_CATEGORIES),
        // What the item is, more finely than its category: a wing within BCD, gloves within
        // suit. No vocabulary is suggested, because the manual gives examples rather than a
        // list and inventing one here would make it the list.
        TextDescription("kind"),
        TextDescription("description"),
        // For a cylinder, how much water it would hold. A twelve-litre has a capacity of 12.
        // An American cylinder named for the gas it delivers is not named by this.
        NumberDescription("capacity", Dimension.VOLUME),
        // For a cylinder, the pressure it may be filled to: 232 or 300 bar.
        NumberDescription("working_pressure", Dimension.PRESSURE),
        // For a dive computer, what it takes salt water to weigh. A computer measures
        // pressure and divides by this to show a depth, so the maker's figure is baked
        // into every depth it wrote.
        NumberDescription("salt_density", Dimension.DENSITY),
        OwnedItemDescription("buoyancy", BUOYANCY),
        OwnedItemDescription("maintenances", MAINTENANCE, cardinality = Cardinality.KEYED),
        // The day it went out of use. Gear a dive names cannot be deleted, so this is how a kit
        // list is shortened. `FEAT-24`.
        DateDescription("retired"),
        // Every dive that took this item, named on the dive's gear or, for a dive computer, by
        // a profile recorded on it. Never written: each dive says what it took. For a generic
        // item this is every dive that listed the kind.
        ReferenceDescription(
            "dives",
            targetType = "dive",
            cardinality = Cardinality.LIST,
            role = Role.Derived(::gearsDives),
        ),
        REMARKS,
    ),
    orderedBy = listOf(Ordering("name")),
    proposedId = ::namedById,
)

/** Whether [gear] is out of use on [day]: its `retired` date is that day or earlier. `FEAT-24`. */
fun retiredBy(gear: Item, day: Date): Boolean {
    val retired = (gear.single<Date>("retired") as? Result.Usable)?.value ?: return false
    return retired <= day
}

/**
 * The entries among the `items` of [holder], a dive's gear or a gear set, that are duplicates.
 *
 * **One of the user's own is one object**, so naming it again is a fault, and every mention after
 * the first is one. A generic item may be listed as often as it was taken. An entry naming gear
 * this logbook does not hold is not judged, since nothing says whether it is generic. Positions
 * in the list, counted from 0. `FEAT-27`.
 *
 * Nothing is refused or rewritten: the file keeps what it says, and a reader is shown the fault.
 */
fun duplicatesIn(holder: Item): Set<Int> =
    (holder.list<Reference>("items") as? Result.Usable)?.value?.let { duplicatesAmong(it, holder.set) }
        .orEmpty()

/** [duplicatesIn] for a list in hand, such as one a form holds before it is saved. */
fun duplicatesAmong(items: List<Element<*>>, set: ItemSet): Set<Int> {
    val seen = HashSet<String>()
    val duplicates = HashSet<Int>()
    for ((index, element) in items.withIndex()) {
        val id = idIn(element)?.takeIf { ownGearIn(set, it) } ?: continue
        if (!seen.add(id)) duplicates += index
    }
    return duplicates
}

/** The id [element] names, where it is a reference that reads. */
internal fun idIn(element: Element<*>): String? =
    ((element as? Element.Usable)?.value as? Reference.Identified)?.id

/** Whether [id] is a piece of gear [set] holds and the user owns, which is one object. */
internal fun ownGearIn(set: ItemSet, id: String): Boolean {
    val gear = set[id]?.takeIf { it.description == GEAR } ?: return false
    return (gear.single<Boolean>("generic") as? Result.Usable)?.value == false
}

/** What a reader is shown beside an entry [duplicatesIn] names. */
const val DUPLICATE_ITEM: String = "duplicate item"

/** The dives whose gear names [gear] among its items, or a profile of which names it. */
private fun gearsDives(gear: Item): Result<Any> = divesPointingAt(
    gear,
    Naming("items", inside = "gear"),
    Naming("dive_computer", inside = "profiles"),
)
