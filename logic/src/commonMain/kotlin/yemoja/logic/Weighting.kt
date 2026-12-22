package yemoja.logic

import yemoja.data.Gas
import yemoja.data.Item
import yemoja.data.OwnedItem
import yemoja.data.Result

/*
 * The buoyancy calculator: how much lead a user still needs to be neutral with a set of gear.
 *
 * See ../../../../../doc.md — `FEAT-10`.
 */

/**
 * Weighting is what the buoyancy calculator came to: the lead still needed, and how it was reached.
 *
 * Every figure is in kilograms of lift, positive where it floats. The answer is worked out at the
 * surface, with every cylinder at the end pressure, which is when being neutral matters most for a
 * safety stop. **Never stored.** `FEAT-10`.
 *
 * Immutable.
 */
class Weighting(
    /** The lead to add, or to take off where it is less than nought. */
    val lead: Double,
    val body: Double,
    /** The gear's own lift, the lead already in the sets and every cylinder empty. */
    val gear: Double,
    /** What the gas left in the cylinders weighs, which pulls down. */
    val gas: Double,
    /**
     * The titles of the gear left out, because a mass, a displaced volume or a cylinder's capacity
     * is missing. Each once.
     */
    val excluded: List<String>,
)

/**
 * The lead a user needs with the gear in [sets] to be neutral at the surface in water of [density].
 *
 * [density] is in kg/m³, as `densityOfWater` gives it. [bodyMass] is what the user weighs and
 * [bodyFloat] how many kilograms they float in fresh water without gear, which together give the
 * body's volume. Every cylinder is taken to hold air at [endPressure] bar.
 *
 * Gear is taken as [gearInAll] combines [sets]. Its lift is its displaced volume less its mass, at
 * the surface, so a suit's compressible fraction and a wing's lift volume do not enter. A cylinder's
 * mass is its mass empty, and the gas in it is added from its capacity. Lead with a mass and no
 * displaced volume is given the volume [LEAD_DENSITY] implies. Anything else lacking either figure
 * is left out and named in [Weighting.excluded]. `FEAT-10`.
 */
fun weightingOf(
    sets: List<Item>,
    density: Double,
    bodyMass: Double,
    bodyFloat: Double,
    endPressure: Double,
): Weighting {
    val water = density / LITRES_IN_CUBIC_METRE
    val body = (bodyMass + bodyFloat) * water - bodyMass
    val logbook = sets.firstOrNull()?.set
    var gear = 0.0
    var gas = 0.0
    val excluded = LinkedHashSet<String>()
    val perLitre = if (endPressure > 0) massPerLitreOf(contentsOf(AIR, endPressure)) else 0.0
    for (element in gearInAll(sets)) {
        val id = idIn(element) ?: continue
        val piece = logbook?.get(id)?.takeIf { it.description == GEAR } ?: continue
        val buoyancy = (piece.single<OwnedItem>("buoyancy") as? Result.Usable)?.value
        val mass = (buoyancy?.single<Double>("mass") as? Result.Usable)?.value
        val displaced = (buoyancy?.single<Double>("displaced_volume") as? Result.Usable)?.value
            ?: mass?.takeIf { isLead(piece) }?.let { it / LEAD_DENSITY * LITRES_IN_CUBIC_METRE }
        if (mass == null || displaced == null) {
            excluded += titleOf(piece)
            continue
        }
        gear += displaced * water - mass
        if (isCylinder(piece)) {
            val capacity = (piece.single<Double>("capacity") as? Result.Usable)?.value
            if (capacity == null) excluded += titleOf(piece) else gas += capacity * perLitre
        }
    }
    val total = body + gear - gas
    return Weighting(total / (1 - density / LEAD_DENSITY), body, gear, gas, excluded.toList())
}

/** How dense lead is, in kg/m³: what a block of it displaces, where its gear does not say. */
const val LEAD_DENSITY = 11340.0

/** Kilograms in each litre of [contents], from the moles of each gas and what a mole of it weighs. */
private fun massPerLitreOf(contents: Contents): Double =
    (contents.oxygen * OXYGEN_MOLAR_MASS + contents.nitrogen * NITROGEN_MOLAR_MASS +
        contents.helium * HELIUM_MOLAR_MASS) / GRAMS_IN_KILOGRAM

private fun isCylinder(gear: Item): Boolean =
    (gear.single<String>("category") as? Result.Usable)?.value.equals(CYLINDER, ignoreCase = true)

private const val CYLINDER = "cylinder"

private val AIR = Gas(21, 0)

private const val LITRES_IN_CUBIC_METRE = 1000.0

private const val GRAMS_IN_KILOGRAM = 1000.0

/** Grams a mole. Air's argon is counted as nitrogen, as a mix of 21 % oxygen counts it. */
private const val OXYGEN_MOLAR_MASS = 31.998

private const val NITROGEN_MOLAR_MASS = 28.014

private const val HELIUM_MOLAR_MASS = 4.0026
