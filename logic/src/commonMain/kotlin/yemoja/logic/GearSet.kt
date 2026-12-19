package yemoja.logic

import yemoja.data.Cardinality
import yemoja.data.Dimension
import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.ItemDescription
import yemoja.data.NumberDescription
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
 * with the kit and no dive already made follows it. Sets do not hold sets either: a partial set is
 * an ordinary one, combined with others where it is used. `FEAT-27`.
 *
 * Absent so far: the lead still needed, which is the buoyancy calculator's and is never stored.
 * `FEAT-10`.
 */
internal val GEAR_SET: ItemDescription = ItemDescription(
    "gear_set",
    listOf(
        TextDescription("name"),
        ReferenceDescription("items", targetType = "gear", cardinality = Cardinality.LIST),
        NumberDescription("mass", Dimension.MASS, role = Role.Derived(::massCarried)),
        // The lead among the items, by the rule a dive's gear uses.
        NumberDescription("weight", Dimension.MASS, role = Role.Derived(::leadCarried)),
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
    val items = (gearSet.list<Reference>("items") as? Result.Usable)?.value.orEmpty()
    val named = present.mapNotNullTo(HashSet()) { idIn(it) }
    val added = ArrayList<Reference>()
    for (element in items) {
        val reference = (element as? Element.Usable)?.value as? Reference.Identified ?: continue
        if (ownGearIn(gearSet.set, reference.id) && !named.add(reference.id)) continue
        added += reference
    }
    return added
}
