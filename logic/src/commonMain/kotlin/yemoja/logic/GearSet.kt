package yemoja.logic

import yemoja.data.Cardinality
import yemoja.data.Dimension
import yemoja.data.ItemDescription
import yemoja.data.NumberDescription
import yemoja.data.Ordering
import yemoja.data.ReferenceDescription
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
