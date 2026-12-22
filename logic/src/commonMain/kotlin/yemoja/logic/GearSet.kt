package yemoja.logic

import yemoja.data.BooleanDescription
import yemoja.data.Cardinality
import yemoja.data.Dimension
import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.ItemDescription
import yemoja.data.ItemSet
import yemoja.data.NumberDescription
import yemoja.data.OwnedItem
import yemoja.data.Ordering
import yemoja.data.Reference
import yemoja.data.ReferenceDescription
import yemoja.data.Result
import yemoja.data.Role
import yemoja.data.TextDescription

/*
 * What a gear set is, and what its items add up to.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

/**
 * GearSet is a named list of gear, given to a dive in one step.
 *
 * **A dive never names a set.** Applying one copies its items onto the dive, so a set can change
 * with the kit and no dive already made follows it. `FEAT-27`.
 *
 * **A set may hold other sets**, its `sets`, and holds their gear as well as its own: a
 * *travel* set naming *regulators, travel* and *camera* needs neither listed twice. What it comes to
 * is [gearIn]. `FEAT-27`.
 *
 * **An assembled set is one object**, its parts put together and carried as one: a regulator
 * setup, a camera rig. A packing list gives it a line of its own rather than spreading its parts
 * over the categories. Nothing else treats it differently. `GUI-70`.
 *
 * The lead still needed is not a field: [weightingOf] works it out and it is never stored.
 * `FEAT-10`.
 */
internal val GEAR_SET: ItemDescription = ItemDescription(
    "gear_set",
    listOf(
        TextDescription("name"),
        ReferenceDescription("items", targetType = "gear", cardinality = Cardinality.LIST),
        ReferenceDescription("sets", targetType = "gear_set", cardinality = Cardinality.LIST),
        BooleanDescription("assembled"),
        NumberDescription("mass", Dimension.MASS, role = Role.Derived(::setsMass)),
        // The lead among the items, by the rule a dive's gear uses.
        NumberDescription("weight", Dimension.MASS, role = Role.Derived(::setsLead)),
        REMARKS,
    ),
    orderedBy = listOf(Ordering("name")),
    proposedId = ::namedById,
)

/**
 * What applying [gearSet] adds to a list of gear that already holds [present].
 *
 * **Every generic item the set holds, and each of the user's own that is not there yet.** A
 * generic item is taken as often as the set lists it, so two sets of two blocks give four. One of
 * the user's own is one object, so it is added once however many sets hold it, and not at all
 * where the list already names it. Gear the logbook does not hold is added as the set names it,
 * since nothing says whether it is generic. `FEAT-27`.
 *
 * Applying the same set twice adds its generic items twice, as combining two sets would.
 */
fun addedBy(gearSet: Item, present: List<Element<*>>): List<Reference> {
    val items = gearIn(gearSet)
    val named = present.mapNotNullTo(HashSet()) { idIn(it) }
    val added = ArrayList<Reference>()
    for (element in items) {
        val reference = (element as? Element.Usable)?.value as? Reference.Identified ?: continue
        if (ownGearIn(gearSet.set, reference.id) && !named.add(reference.id)) continue
        added += reference
    }
    return added
}

/**
 * The gear [gearSet] holds, its own `items` first and then those of each set it holds, at any
 * depth.
 *
 * The sets are combined as [addedBy] combines them on a dive: every generic item each holds, and
 * each of the user's own once. **Each set counts once**, however many of the others name it, so a
 * set reached twice does not double its lead. A set that holds itself, directly or through
 * others, adds nothing the second time, so a loop written into a file ends rather than running on.
 * [repeatedSetsIn] marks those entries. `FEAT-27`.
 */
fun gearIn(gearSet: Item): List<Element<*>> = gearInAll(listOf(gearSet))

/**
 * [gearIn] for [sets] taken together, each set counting once whichever of them reaches it.
 *
 * Ticking *travel* and the *regulators* it holds packs the regulators' lead once, not twice, in
 * whichever order the two were ticked.
 */
fun gearInAll(sets: List<Item>): List<Element<*>> = walked(sets) { false }.first

/**
 * [gearInAll] for [sets], each set [stops] at kept apart: its gear is not taken, and it is
 * listed instead, in the order met.
 */
internal fun walked(sets: List<Item>, stops: (Item) -> Boolean): Pair<List<Element<*>>, List<Item>> {
    val logbook = sets.firstOrNull()?.set ?: return emptyList<Element<*>>() to emptyList()
    val gear = ArrayList<Element<*>>()
    val stopped = ArrayList<Item>()
    val owned = HashSet<String>()
    val seen = HashSet<Item>()
    fun take(one: Item) {
        if (!seen.add(one)) return
        if (stops(one)) {
            stopped += one
            return
        }
        for (item in listIn(one, "items")) {
            val id = idIn(item) ?: continue
            if (ownGearIn(logbook, id) && !owned.add(id)) continue
            gear += item
        }
        for (element in listIn(one, "sets")) {
            idIn(element)?.let { one.set[it] }?.takeIf { it.description == GEAR_SET }?.let(::take)
        }
    }
    sets.forEach(::take)
    return gear to stopped
}

/** Whether [gearSet] is put together and carried as one. */
internal fun isAssembled(gearSet: Item): Boolean =
    (gearSet.single<Boolean>("assembled") as? Result.Usable)?.value == true

/**
 * Which of [entries], the `sets` of [holder], name a set already named, [holder] itself, or one
 * that holds [holder].
 *
 * Each of these adds nothing to [gearIn], and a reader is told so beside it, as a piece of their
 * own named twice is. Nothing is refused: the file keeps what it says.
 */
fun repeatedSetsIn(holder: Item, entries: List<Element<*>>): Set<Int> {
    val seen = HashSet<String>()
    val repeated = HashSet<Int>()
    for ((index, element) in entries.withIndex()) {
        val id = idIn(element) ?: continue
        val held = holder.set[id]
        if (!seen.add(id) || held === holder || (held != null && holds(held, holder))) repeated += index
    }
    return repeated
}

/**
 * Which of [entries], the `items` of [holder], are pieces of the user's own that a set [holder]
 * holds has as well, each with the first such set.
 *
 * [gearIn] counts such a piece once, so a set's mass is less than its own items and its sets'
 * masses added up, and a reader is told why beside the entry. A set [repeatedSetsIn] marks is
 * passed over, since it adds nothing.
 */
fun alsoHeldIn(holder: Item, entries: List<Element<*>>): Map<Int, Item> {
    val sets = listIn(holder, "sets")
    val repeated = repeatedSetsIn(holder, sets)
    val held = sets.filterIndexed { index, _ -> index !in repeated }
        .mapNotNull { element -> idIn(element)?.let { holder.set[it] } }
        .filter { it.description == GEAR_SET }
    if (held.isEmpty()) return emptyMap()
    val reached = held.associateWith { set -> gearIn(set).mapNotNullTo(HashSet()) { idIn(it) } }
    val also = LinkedHashMap<Int, Item>()
    for ((index, element) in entries.withIndex()) {
        val id = idIn(element)?.takeIf { ownGearIn(holder.set, it) } ?: continue
        held.firstOrNull { id in reached.getValue(it) }?.let { also[index] = it }
    }
    return also
}

/** Whether [outer] holds [inner] among its sets, at any depth. */
internal fun holds(outer: Item, inner: Item, seen: MutableSet<Item> = HashSet()): Boolean {
    if (!seen.add(outer)) return false
    return listIn(outer, "sets").any { element ->
        val held = idIn(element)?.let { outer.set[it] } ?: return@any false
        held === inner || holds(held, inner, seen)
    }
}

/** What a set's gear weighs, its sets' included. Absent where it names neither gear nor sets. */
private fun setsMass(gearSet: Item): Result<Any> = setsSum(gearSet) { true }

/**
 * The ids of the gear in [gearSet], its sets' included, that has no mass and so adds nothing to
 * its `mass`.
 *
 * Each once, in the order [gearIn] meets them. Gear the logbook does not hold is left out, since
 * there is nothing there to give a mass to.
 */
fun unweighedIn(gearSet: Item): List<String> = unweighedAmong(gearIn(gearSet), gearSet.set)

/** As [unweighedIn], for gear in hand that [set] holds. */
internal fun unweighedAmong(gear: List<Element<*>>, set: ItemSet): List<String> =
    gear.mapNotNull { idIn(it) }.distinct().filter { id ->
        val gear = set[id]?.takeIf { it.description == GEAR } ?: return@filter false
        val buoyancy = (gear.single<OwnedItem>("buoyancy") as? Result.Usable)?.value
        buoyancy?.single<Double>("mass") !is Result.Usable
    }

/** How much of a set's gear is lead, by the rule a dive's gear uses. */
private fun setsLead(gearSet: Item): Result<Any> = setsSum(gearSet, ::isLead)

private fun setsSum(gearSet: Item, counted: (Item) -> Boolean): Result<Any> {
    if (gearSet.list<Reference>("items") !is Result.Usable && gearSet.list<Reference>("sets") !is Result.Usable) {
        return Result.Absent
    }
    return Result.Usable(massAmong(gearIn(gearSet), gearSet.set, counted), Result.Origin.DERIVED)
}

private fun listIn(item: Item, name: String): List<Element<*>> =
    (item.list<Reference>(name) as? Result.Usable)?.value.orEmpty()
