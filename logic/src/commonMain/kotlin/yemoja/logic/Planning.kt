package yemoja.logic

import yemoja.data.Element
import yemoja.data.Gas
import yemoja.data.ValueFormatException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * A dive planned apart from any dive: segments, settings and gases in, the way up and what it
 * costs out. Moved out of the window's own code, `LOGIC-43`, so that something other than the
 * window — a web page compiled from this module, among others — can ask for the same calculation.
 * Nothing here draws anything; the window's Calculations tab is the one place that still does,
 * calling into exactly what is declared below.
 *
 * See ../../../../../doc.md — `LOGIC-43`.
 */

/**
 * Segment is one line of a planned run as it is typed: a change of depth, or a stay at one.
 *
 * A line that changes depth is timed by its duration or by its rate, whichever was typed last, and
 * the other is worked out from it. Both blank takes the rate from the settings. A line that stays
 * has a duration and no rate.
 *
 * Immutable.
 */
data class Segment(
    val depth: String = "",
    /** Minutes and seconds, as `2:13`, or whole minutes, as `25`. */
    val duration: String = "",
    /** Metres a minute. */
    val rate: String = "",
    /**
     * The cylinder by its place in the list, [LOOP] for a rebreather's loop, or null to breathe what
     * the line above breathes.
     */
    val gas: Int? = null,
)

/** What a line names for breathing a rebreather's loop rather than a cylinder. `LOGIC-46`. */
const val LOOP = -1

/**
 * Role is what a cylinder is carried for, which decides the oxygen it is held to and whether the
 * way up may switch to it by itself.
 */
enum class Role(val label: String) {

    /** Held to *pO₂ max bottom*, and chosen by the ascent where it is the best mix allowed. */
    BOTTOM("Bottom"),

    /** Held to *pO₂ max deco*, and chosen by the ascent where it is the best mix allowed. */
    DECO("Deco"),

    /**
     * Held to *pO₂ max bottom*, and never chosen by the ascent: breathed only where a line names
     * it. Bottom rather than deco because a bailout is breathed in trouble, at the effort that
     * brought the trouble on.
     */
    BAILOUT("Bailout"),

    /**
     * A rebreather's diluent, which the loop breathes in the proportion of its inert gas. Never
     * named on a line: a line breathes it by choosing the loop. `LOGIC-46`.
     */
    DILUENT("Diluent"),

    /**
     * A rebreather's oxygen, which the loop draws on to hold its setpoint. Never named on a line.
     * What it gives up is not yet counted. `LOGIC-46`.
     */
    RICH("Rich"),
}

/** The roles a cylinder has on open circuit, which is all the window offers. `LOGIC-46`. */
val OPEN_CIRCUIT_ROLES: List<Role> = listOf(Role.BOTTOM, Role.DECO, Role.BAILOUT)

/**
 * Breathed is one cylinder as it is typed: what is in it, what it is carried for, what it holds,
 * and how fast it is breathed.
 *
 * Immutable.
 */
data class Breathed(
    val gas: String = Gas.AIR.toString(),
    val role: Role = Role.BOTTOM,
    /** Litres of water it holds. */
    val size: String = "",
    /** Bar it was filled to. */
    val fill: String = "",
    /** Litres a minute at the surface. */
    val sac: String = "",
)

/**
 * Planned is a dive plan as somebody wrote it down: the lines, the cylinders and the settings.
 *
 * **Text, not numbers.** Every field is held as it would be typed, so one description is read one
 * way however it arrived: a caller sending `soon` for a duration is refused in the words the form
 * refuses it in, rather than in whatever a second parser would have said. What a field may say is
 * `manual/planning-from-a-file.md`.
 *
 * Immutable.
 */
data class Planned(
    /** The lines of the runtime, in order, the first of them leaving the surface. */
    val segments: List<Segment> = listOf(Segment()),
    /** The cylinders, in the order they are listed, which is the order they are named in. */
    val gases: List<Breathed> = listOf(Breathed()),
    val gradientLow: String = "",
    val gradientHigh: String = "",
    val bottomOxygen: String = "",
    val decoOxygen: String = "",
    val leastOxygen: String = "",
    /** The deepest equivalent narcotic depth any gas is breathed at, in metres. */
    val narcoticDepth: String = "50",
    /** `oc` for open circuit or `ccr` for a closed-circuit rebreather. `LOGIC-46`. */
    val diveMode: String = "oc",
    /** The setpoint from the surface until [setpointSwitchDepth], in bar, on a rebreather. */
    val setpointLow: String = "0.7",
    /** The setpoint from [setpointSwitchDepth] on, the way up included, in bar. */
    val setpointHigh: String = "1.3",
    /** The depth the descent changes to [setpointHigh] at, in metres. */
    val setpointSwitchDepth: String = "6",
    /** Whether a rebreather plan's gas reserve tries a failed loop, bailing out. */
    val bailoutScenario: Boolean = true,
    /** Times their usual SAC a bailout is breathed at during a CO₂ hit, on a rebreather. */
    val co2HitFactor: String = "4",
    /** Minutes a CO₂ hit holds the bailout at the depth it happened, on a rebreather. */
    val co2HitMinutes: String = "10",
    /** Whether oxygen counts as narcotic in the equivalent narcotic depth. */
    val oxygenNarcotic: Boolean = true,
    val descentRate: String = "",
    val ascentRate: String = "",
    val safetyDepth: String = "",
    val safetyMinutes: String = "",
    val lastStop: String = "",
    /** Whether the way up stops to switch gas where no deco stop is owed. */
    val switchStops: Boolean = false,
    val stressFactor: String = "",
    /** Minutes the gas reserve spends at the depth trouble starts before the way up begins. */
    val problemMinutes: String = "",
    /** Whether the gas reserve tries losing a cylinder. */
    val lostGasScenario: Boolean = true,
    /** The cylinder lost, by its place in the list, or absent for the first deco cylinder. */
    val lostGas: Int? = null,
    /** Whether the gas reserve tries a buddy out of gas, sharing this diver's. */
    val sharedScenario: Boolean = true,
    /** In the words `water_type` uses. */
    val water: String = "salt",
    /** In bar, as `atmospheric_pressure` holds it. */
    val atmosphericPressure: String = SEA_LEVEL_SAID,
    /** When the plan begins: a date such as `2026-10-03`, and a time such as `14:30`. */
    val startDate: String = "",
    val startTime: String = "",
    /** The earlier run this one follows, or absent for a dive started clean. `GUI-43`. */
    val following: Following? = null,
)

/** What the cylinder at [index] is called, which is what a reader sees of a key. */
fun gasLabelOf(index: Int): String = "Gas ${index + 1}"

/**
 * What a line of the runtime calls the cylinder at [index]: its number in the list and what is in
 * it, so a reader choosing one need not look across at the gases.
 *
 * Example: `2: EAN50`, or `2` alone while its mix is still blank.
 */
fun gasChoiceOf(shaping: Planned, index: Int): String {
    val typed = shaping.gases.getOrNull(index)?.gas?.trim().orEmpty()
    val mix = gasOf(typed)?.toString() ?: typed
    return if (mix.isEmpty()) "${index + 1}" else "${index + 1}: $mix"
}

/**
 * [typed] as the application writes a gas where it says the same thing in another case, and as
 * typed otherwise.
 *
 * Only the case is changed, so the text under a reader's cursor never moves while they type:
 * `ean50` becomes `EAN50`, while `tmx 21/35`, which would lose its space, is left alone until a
 * line shows it.
 */
fun prettyGasOf(typed: String): String {
    val written = gasOf(typed)?.toString() ?: return typed
    return if (written.equals(typed, ignoreCase = true)) written else typed
}

/** The key the cylinder at [index] sits under, as a dive's own cylinders sit under keys. */
fun gasKeyOf(index: Int): String = "g${index + 1}"

/** Which cylinder [key] is, by its place in the list the keys were minted from. */
fun gasIndexOf(key: String): Int = (key.removePrefix("g").toIntOrNull() ?: 1) - 1

/** Direction is which way a line goes, which the arrow before it says. */
enum class Direction(val arrow: String) {
    DOWN("↓"),
    UP("↑"),
    STAY("→"),
}

/**
 * Leg is one line of a run once read: from where to where, from when and for how long, on what.
 *
 * A typed line is a leg at [index] in the list typed. A line of the worked-out ascent has no place
 * there, and its [index] is `-1`.
 *
 * Immutable.
 */
data class Leg(
    val index: Int,
    val from: Double,
    val to: Double,
    val begins: Int,
    val seconds: Int,
    val gas: Int,
    /** Whether the gas follows from the line above rather than being named on this one. */
    val inherited: Boolean,
    /**
     * The rate the line was timed by, typed or taken from the settings, or null where a duration
     * timed it. Kept because the seconds are counted up to a whole one, and the rate worked back
     * from them would read as *17.9* where the reader chose 18.
     */
    val timedBy: Double? = null,
) {
    val ends: Int get() = begins + seconds

    val direction: Direction
        get() = when {
            to > from -> Direction.DOWN
            to < from -> Direction.UP
            else -> Direction.STAY
        }

    /** Metres a minute, or null for a stay, which has none. */
    val rate: Double?
        get() = when {
            direction == Direction.STAY -> null
            timedBy != null -> timedBy
            else -> abs(to - from) / (seconds / SECONDS_IN_MINUTE)
        }
}

/**
 * Whether nothing that times or places [segment] is typed.
 *
 * A gas alone is not a line of the run, but the lines below it still follow it: a reader who
 * chooses the gas first and the depth after has already said what the next lines breathe.
 */
private fun isBlank(segment: Segment): Boolean =
    segment.depth.isBlank() && segment.duration.isBlank() && segment.rate.isBlank()

/**
 * Whether the line at [index] of [segments] stays at the depth of the line before it and gives no
 * duration, which [laidOf] refuses.
 *
 * Every such line answers, not only the first, so a form can mark each box that wants filling. A
 * line whose depth, or whose previous line's depth, will not read answers false: that line is
 * wrong for another reason.
 */
fun needsDuration(segments: List<Segment>, index: Int): Boolean {
    val segment = segments[index]
    if (isBlank(segment) || segment.duration.isNotBlank()) return false
    val to = segment.depth.trim().finiteOrNull() ?: return false
    val before = segments.subList(0, index).lastOrNull { !isBlank(it) }
    val from = if (before == null) 0.0 else before.depth.trim().finiteOrNull() ?: return false
    return to == from
}

/**
 * The legs [segments] lay out, and why the first that will not read does not, or null.
 *
 * A line that times itself by neither a duration nor a rate travels at [descentRate] or
 * [ascentRate]. Those are null where the settings will not read, and such a line is then untimed:
 * the settings say why, so the line need not.
 */
fun laidOf(
    segments: List<Segment>,
    gases: Int,
    descentRate: Double?,
    ascentRate: Double?,
    /** What the first line breathes where it names nothing: the first cylinder, or [LOOP]. */
    startOn: Int = 0,
): Pair<List<Leg>, String?> {
    val legs = ArrayList<Leg>()
    var from = 0.0
    var second = 0
    var gas = startOn
    for ((index, segment) in segments.withIndex()) {
        if (isBlank(segment)) {
            segment.gas?.takeIf { it == LOOP || it in 0..<gases }?.let { gas = it }
            continue
        }
        val line = "Line ${index + 1}"
        val to = segment.depth.trim().finiteOrNull()?.takeIf { it >= 0 }
            ?: return legs to if (segment.depth.isBlank()) {
                "$line needs a depth"
            } else {
                "$line depth should be 0 m or more, not ${said(segment.depth)}"
            }
        var timedBy: Double? = null
        val seconds = if (to == from) {
            if (segment.duration.isBlank()) return legs to "$line needs a duration, because it stays at ${plain(to)} m"
            durationOf(segment.duration) ?: return legs to durationWrong(line, segment.duration)
        } else if (segment.duration.isNotBlank()) {
            durationOf(segment.duration) ?: return legs to durationWrong(line, segment.duration)
        } else {
            val rate = if (segment.rate.isNotBlank()) {
                segment.rate.trim().finiteOrNull()?.takeIf { it > 0 }
                    ?: return legs to "$line rate should be more than 0 m/min, not ${said(segment.rate)}"
            } else {
                (if (to > from) descentRate else ascentRate) ?: return legs to null
            }
            timedBy = rate
            val travel = ceil(abs(to - from) / rate * SECONDS_IN_MINUTE)
            if (travel > LONGEST_LINE) {
                return legs to "$line should take at most $LONGEST_LINE_HOURS hours, and at ${plain(rate)} m/min it takes longer"
            }
            maxOf(travel.toInt(), 1)
        }
        val named = segment.gas?.takeIf { it == LOOP || it in 0..<gases }
        gas = named ?: if (gas == LOOP) LOOP else gas.coerceIn(0, gases - 1)
        legs += Leg(index, from, to, second, seconds, gas, inherited = named == null, timedBy = timedBy)
        second += seconds
        from = to
    }
    return legs to null
}

/**
 * Seconds a duration [typed] says, as `2:13` or as minutes, or null where it says none worth a
 * line. Read as every clock in the application is read.
 */
fun durationOf(typed: String): Int? = secondsOf(typed.trim())?.takeIf { it in 1..LONGEST_LINE }?.toInt()

private fun durationWrong(line: String, typed: String): String =
    if ((secondsOf(typed.trim()) ?: 0) > LONGEST_LINE) {
        "$line duration should be at most $LONGEST_LINE_HOURS hours, not ${said(typed)}"
    } else {
        "$line duration should be m:ss or minutes, such as 2:13 or 25, not ${said(typed)}"
    }

private const val LONGEST_LINE_HOURS = 24

/** The longest one line of a plan may take, in seconds. An ascent is refused past the same. */
private const val LONGEST_LINE = LONGEST_LINE_HOURS * 60 * 60

/**
 * Conditions are the plan's settings once read.
 *
 * Immutable.
 */
class Conditions(
    val gradientLow: Double,
    val gradientHigh: Double,
    val bottomOxygen: Double,
    val decoOxygen: Double,
    /** The least oxygen any cylinder is breathed at, in bar. */
    val leastOxygen: Double,
    /** The deepest equivalent narcotic depth any gas is breathed at, in metres. */
    val narcoticDepth: Double,
    val oxygenNarcotic: Boolean,
    /** The rebreather's setpoints and diluent, or null on open circuit. */
    val loop: Setpoints?,
    val descentRate: Double,
    val ascentRate: Double,
    val safetyDepth: Double,
    /** Nought where there is no safety stop. */
    val safetySeconds: Int,
    val lastStop: Double,
    /** Whether the way up stops to switch gas where no deco stop is owed. */
    val switchStops: Boolean,
    /** Kilograms a cubic metre. */
    val density: Double,
    /** Absolute, in bar. */
    val atmosphericPressure: Double,
)

/**
 * Setpoints are a rebreather plan's loop: the cylinder its diluent comes from by its place in the
 * list, the low and high setpoints in bar, and the depth the descent changes from one to the other.
 *
 * Immutable.
 */
class Setpoints(val diluent: Int, val low: Double, val high: Double, val switchDepth: Double)

/** A plan's [Planned.diveMode] on open circuit. */
const val OPEN_CIRCUIT = "oc"

/** A plan's [Planned.diveMode] on a closed-circuit rebreather. */
const val CLOSED_CIRCUIT = "ccr"

/** One standard atmosphere, as a plan's atmospheric pressure starts where nothing else says. */
const val SEA_LEVEL_SAID = "1.013"

/** The plan's settings, or why the first that will not read does not. */
fun conditionsOf(shaping: Planned): Pair<Conditions?, String?> {
    val low = percentageOf(shaping.gradientLow) ?: return null to factorWrong("low", shaping.gradientLow)
    val high = percentageOf(shaping.gradientHigh) ?: return null to factorWrong("high", shaping.gradientHigh)
    if (low > high) return null to "GF low should not be higher than GF high"
    val bottom = positiveOf(shaping.bottomOxygen)
        ?: return null to numberWrong("pO₂ max bottom", "more than 0 bar", shaping.bottomOxygen)
    val loop = when (shaping.diveMode.trim()) {
        OPEN_CIRCUIT -> null
        CLOSED_CIRCUIT -> {
            // A setpoint is held for the whole stretch it governs, so it answers to the bottom limit.
            val within = "more than 0 bar and at most the pO₂ max bottom, ${plain(bottom)} bar"
            val low = positiveOf(shaping.setpointLow)?.takeIf { it <= bottom }
                ?: return null to numberWrong("Setpoint low", within, shaping.setpointLow)
            val high = positiveOf(shaping.setpointHigh)?.takeIf { it <= bottom }
                ?: return null to numberWrong("Setpoint high", within, shaping.setpointHigh)
            val switchDepth = shaping.setpointSwitchDepth.trim().finiteOrNull()?.takeIf { it >= 0 }
                ?: return null to numberWrong("Setpoint switch depth", "0 m or more", shaping.setpointSwitchDepth)
            val diluents = shaping.gases.indices.filter { shaping.gases[it].role == Role.DILUENT }
            val diluent = diluents.singleOrNull() ?: return null to if (diluents.isEmpty()) {
                "A CCR plan needs a cylinder whose role is diluent"
            } else {
                "A CCR plan has one diluent, not ${diluents.size}"
            }
            Setpoints(diluent, low, high, switchDepth)
        }
        else -> return null to "Dive mode should be $OPEN_CIRCUIT or $CLOSED_CIRCUIT, not ${said(shaping.diveMode)}"
    }
    if (loop == null) {
        shaping.gases.withIndex().firstOrNull { it.value.role == Role.DILUENT || it.value.role == Role.RICH }?.let { (index, gas) ->
            return null to "${gasLabelOf(index)} is ${gas.role.label.lowercase()}, which only a CCR plan has"
        }
    }
    val deco = positiveOf(shaping.decoOxygen)
        ?: return null to numberWrong("pO₂ max deco", "more than 0 bar", shaping.decoOxygen)
    val least = positiveOf(shaping.leastOxygen)
        ?: return null to numberWrong("pO₂ min", "more than 0 bar", shaping.leastOxygen)
    val narcotic = positiveOf(shaping.narcoticDepth)
        ?: return null to numberWrong("END max", "more than 0 m", shaping.narcoticDepth)
    val descent = positiveOf(shaping.descentRate)
        ?: return null to numberWrong("Descent rate", "more than 0 m/min", shaping.descentRate)
    val ascent = positiveOf(shaping.ascentRate)
        ?: return null to numberWrong("Ascent rate", "more than 0 m/min", shaping.ascentRate)
    val minutes = shaping.safetyMinutes.trim().finiteOrNull()?.takeIf { it >= 0 }
        ?: return null to numberWrong("Safety stop duration", "0 min or more", shaping.safetyMinutes)
    val safety = if (minutes == 0.0) {
        0.0
    } else {
        positiveOf(shaping.safetyDepth)
            ?: return null to numberWrong("Safety stop depth", "more than 0 m", shaping.safetyDepth)
    }
    val last = shaping.lastStop.trim().finiteOrNull()?.takeIf { it >= 0 }
        ?: return null to numberWrong("Last stop", "0 m or more", shaping.lastStop)
    val density = densityOfWater(shaping.water)
        ?: return null to "Water should be salt or fresh"
    val within = Settings.DEFAULT_ATMOSPHERIC_PRESSURE.range
    val atmospheric = shaping.atmosphericPressure.trim().finiteOrNull()?.takeIf { it in within }
        ?: return null to numberWrong(
            "Atmospheric pressure",
            "${plain(within.start)} to ${plain(within.endInclusive)} bar",
            shaping.atmosphericPressure,
        )
    return Conditions(
        gradientLow = low,
        gradientHigh = high,
        bottomOxygen = bottom,
        decoOxygen = deco,
        leastOxygen = least,
        narcoticDepth = narcotic,
        oxygenNarcotic = shaping.oxygenNarcotic,
        loop = loop,
        descentRate = descent,
        ascentRate = ascent,
        safetyDepth = safety,
        safetySeconds = (minutes * SECONDS_IN_MINUTE).roundToInt(),
        lastStop = last,
        switchStops = shaping.switchStops,
        density = density,
        atmosphericPressure = atmospheric,
    ) to null
}

/** The source the cylinder [breathed] is, held to the limit its role gives it under [conditions]. */
fun sourceOf(breathed: Breathed, gas: Gas, conditions: Conditions): Source = Source(
    gas = gas,
    sac = breathed.sac.trim().finiteOrNull(),
    volume = breathed.size.trim().finiteOrNull(),
    fill = breathed.fill.trim().finiteOrNull(),
    mostOxygen = limitOf(breathed.role, conditions),
    ascentMayChoose = breathed.role == Role.BOTTOM || breathed.role == Role.DECO,
    leastOxygen = conditions.leastOxygen,
)

/** What a cylinder of [role] is for, in the words `usage` uses. */
fun usageOf(role: Role): String = role.name.lowercase()

/** The role a cylinder `usage` says, or bottom where it says something the planner has no role for. */
fun roleOf(usage: String?): Role = when (usage?.trim()?.lowercase()) {
    "deco" -> Role.DECO
    "bailout" -> Role.BAILOUT
    else -> Role.BOTTOM
}

/** The most oxygen a cylinder of [role] is breathed at under [conditions], in bar. */
fun limitOf(role: Role, conditions: Conditions): Double =
    if (role == Role.DECO) conditions.decoOxygen else conditions.bottomOxygen

/** Shaped is a run built from what was typed, or why there is none yet, with the lines read so far. */
sealed class Shaped {

    abstract val legs: List<Leg>

    /** A run to complete and evaluate, holding the typed lines alone. */
    class Ready(val run: Run, override val legs: List<Leg>, val conditions: Conditions) : Shaped()

    /** Nothing is typed, so the form waits rather than complains. */
    class Waiting(override val legs: List<Leg>) : Shaped()

    class Wrong(val reason: String, override val legs: List<Leg>) : Shaped()
}

/**
 * The run [shaping] describes, down to the end of its last typed line.
 *
 * **The switches are where the gas changes between lines**, and the first is always at nought:
 * a run that says nothing about what it went in on is refused, and rightly. `LOGIC-37`.
 *
 * The run carries nothing unless [residual] hands it something: a chained case of a plan file
 * starts from what its earlier case left. `LOGIC-43`.
 */
fun shapedOf(shaping: Planned, universe: Universe? = null, residual: Residual.Done? = null): Shaped {
    // The window and a plan file both keep one cylinder; a caller of the library may not.
    if (shaping.gases.isEmpty()) return Shaped.Wrong("a plan needs at least one cylinder", emptyList())
    val (conditions, unreadable) = conditionsOf(shaping)
    val (legs, wrong) = laidOf(
        shaping.segments,
        shaping.gases.size,
        conditions?.descentRate ?: positiveOf(shaping.descentRate),
        conditions?.ascentRate ?: positiveOf(shaping.ascentRate),
        startOn = if (shaping.diveMode.trim() == CLOSED_CIRCUIT) LOOP else 0,
    )
    if (wrong != null) return Shaped.Wrong(wrong, legs)
    if (unreadable != null || conditions == null) return Shaped.Wrong(unreadable ?: "", legs)
    if (legs.isEmpty()) return Shaped.Waiting(legs)
    val sources = LinkedHashMap<String, Source>()
    for ((index, breathed) in shaping.gases.withIndex()) {
        val gas = gasOf(breathed.gas) ?: return Shaped.Wrong(
            if (breathed.gas.isBlank()) {
                "${gasLabelOf(index)} is missing its mix"
            } else {
                "${gasLabelOf(index)} should be a mix such as AIR, EAN32 or TMX18/45, not ${said(breathed.gas)}"
            },
            legs,
        )
        // A cylinder that says nothing of itself is one nobody filled in. One that says less than
        // nothing is breathed backwards: the gauge rises and the reserve comes out as none needed.
        for ((what, rule, typed) in listOf(
            Triple("SAC", "more than 0 L/min", breathed.sac),
            Triple("volume", "more than 0 L", breathed.size),
            Triple("start pressure", "more than 0 bar", breathed.fill),
        )) {
            val given = typed.trim().toDoubleOrNull() ?: continue
            if (!given.isFinite() || given <= 0) {
                return Shaped.Wrong(numberWrong("${gasLabelOf(index)} $what", rule, typed), legs)
            }
        }
        sources[gasKeyOf(index)] = sourceOf(breathed, gas, conditions)
    }
    // A start that will not read, or a run followed that cannot be, is the plan's fault as a
    // setting that will not read is: the model cannot say what the dive starts from.
    val followed = followedOf(shaping, universe)
    if (followed is Followed.Wrong) return Shaped.Wrong(followed.reason, legs)
    (startOf(shaping) as? Start.Wrong)?.let { return Shaped.Wrong(it.reason, legs) }
    val left = (followed as? Followed.After)?.residual ?: residual
    val loop = conditions.loop
    // A line breathes the loop or an open-circuit cylinder, never the cylinders the loop draws on.
    for (leg in legs) {
        val line = "Line ${leg.index + 1}"
        if (leg.gas == LOOP && loop == null) return Shaped.Wrong("$line chooses the loop, which only a CCR plan has", legs)
        val role = shaping.gases.getOrNull(leg.gas)?.role
        if (role == Role.DILUENT || role == Role.RICH) {
            return Shaped.Wrong("$line breathes ${gasLabelOf(leg.gas)}, the ${role.label.lowercase()}; choose the loop", legs)
        }
    }
    val breathed = legs
    val points = listOf(0 to 0.0) + breathed.map { it.ends to it.to }
    val switches = ArrayList<Pair<Int, String>>()
    for (leg in breathed) {
        val key = gasKeyOf(if (leg.gas == LOOP) loop!!.diluent else leg.gas)
        if (switches.lastOrNull()?.second != key) switches += (if (switches.isEmpty()) 0 else leg.begins) to key
    }
    return Shaped.Ready(
        Run(
            depth = points,
            sources = sources,
            gradientFactorLow = conditions.gradientLow,
            gradientFactorHigh = conditions.gradientHigh,
            switches = switches,
            density = conditions.density,
            surface = conditions.atmosphericPressure,
            safetyStop = if (conditions.safetySeconds > 0) {
                SafetyStop(conditions.safetyDepth, conditions.safetySeconds)
            } else {
                null
            },
            ascentRate = conditions.ascentRate,
            lastStop = conditions.lastStop,
            mostNarcoticDepth = conditions.narcoticDepth,
            oxygenNarcotic = conditions.oxygenNarcotic,
            closedCircuit = loop?.let {
                ClosedCircuit(
                    gasKeyOf(it.diluent),
                    it.low,
                    it.high,
                    it.switchDepth,
                    rich = shaping.gases.indices.filter { index -> shaping.gases[index].role == Role.RICH }.map(::gasKeyOf).toSet(),
                )
            },
            carried = left?.tissues,
            oxygenCarried = left?.oxygen,
        ),
        breathed,
        conditions,
    )
}

/** Worked is what the model makes of a ready run: the way up it adds, and the whole dive evaluated. */
sealed class Worked {

    class Done(val tail: List<Leg>, val whole: Run, val evaluated: Evaluated.Done) : Worked()

    class Refused(val reason: String) : Worked()
}

/** The ascent [ready] is completed with, and what the model makes of the dive with it on the end. */
fun workedOf(ready: Shaped.Ready): Worked {
    val conditions = ready.conditions
    val ascended = when (val ascent = completeAscent(ready.run, conditions.ascentRate, conditions.lastStop, conditions.switchStops)) {
        is Ascended.Refused -> return Worked.Refused(ascent.reason)
        is Ascended.Done -> ascent
    }
    val whole = withAscent(ready.run, ascended)
    return when (val evaluated = evaluate(whole)) {
        is Evaluated.Refused -> Worked.Refused(evaluated.reason)
        is Evaluated.Done -> Worked.Done(tailOf(ready.run, ascended), whole, evaluated)
    }
}

/**
 * The cylinder the lost-gas scenario loses: the one chosen, or the first deco cylinder where none
 * is, or null where there is neither.
 */
fun Planned.lostIndex(): Int? =
    lostGas?.takeIf { it in gases.indices } ?: gases.indexOfFirst { it.role == Role.DECO }.takeIf { it >= 0 }

/**
 * Whether the lost-gas scenario is tried: a cylinder is lost, and *None* was not chosen. A plan with
 * no deco gas and nothing chosen loses none, so its reserve has no lost-gas scenario to try.
 */
fun Planned.lostGasTried(): Boolean = lostGasScenario && lostIndex() != null

/**
 * Scenario is one way a dive can go wrong that the gas reserve is kept back for. `LOGIC-40`.
 *
 * The longer explanation shown beside each in the window is the window's own copy, not carried
 * here: this is the one place `logic` would otherwise reach for display text, and a plan asked for
 * from outside the window has no use for it.
 */
enum class Scenario(val label: String) {

    /** The cylinders ticked *Lost* are gone, and the way up is to the surface at the usual rate. */
    LOST_GAS("Lost"),

    /** A buddy has lost their bottom gas, and the two share this diver's up to a deco gas. */
    SHARED("Buddy out of gas"),

    /** A rebreather's loop has failed, and the way up is on its bailout cylinders. `LOGIC-46`. */
    BAILOUT("Bailout"),
}

/** Reckoning is what one scenario of the gas reserve came to, or why it came to nothing. */
sealed class Reckoning {

    class Done(val reserve: Reserve.Done) : Reckoning()

    class Wrong(
        val reason: String,
        /** The way up the scenario would be costed on, where it could be worked out, and empty otherwise. */
        val escape: List<Pair<Int, Double>> = emptyList(),
    ) : Reckoning()
}

/**
 * Reckoned is what each scenario of the gas reserve came to, with null for one switched off.
 *
 * Immutable.
 */
class Reckoned(val scenarios: Map<Scenario, Reckoning?>) {

    /** The scenarios that were worked out, each with its reserve. */
    val done: Map<Scenario, Reserve.Done>
        get() = scenarios.mapNotNull { (scenario, it) -> (it as? Reckoning.Done)?.let { scenario to it.reserve } }
            .toMap()
}

/**
 * The gas [done] must keep back in each scenario [shaping] has switched on.
 *
 * The stress factor is read apart from the other settings, so one typed wrong leaves the shared
 * scenario unsaid and everything else answered. `LOGIC-40`.
 */
fun reckonedOf(shaping: Planned, done: Worked.Done, conditions: Conditions): Reckoned {
    fun reckoning(reserve: Reserve): Reckoning = when (reserve) {
        is Reserve.Done -> Reckoning.Done(reserve)
        // A cylinder named is one whose rate is missing: said with everything else it lacks, and
        // for every cylinder lacking a rate, so one fix is not followed by the next complaint.
        is Reserve.Refused -> Reckoning.Wrong(
            if (reserve.source == null) reserve.reason else missingSaid(shaping) ?: reserve.reason,
            reserve.escape,
        )
    }

    val keys = shaping.gases.indices
    // Every scenario begins with it, so one typed wrong leaves them all unsaid.
    val problem = problemSecondsOf(shaping)
    // A rebreather's one scenario is its bailout, on the bailout cylinders alone.
    if (conditions.loop != null) {
        if (!shaping.bailoutScenario) return Reckoned(mapOf(Scenario.BAILOUT to null))
        // On a loop the CO₂ hit stands where the stress factor and the problem-solving time stand on open circuit.
        val hit = co2HitSecondsOf(shaping) ?: return Reckoned(
            mapOf(Scenario.BAILOUT to Reckoning.Wrong(numberWrong("CO₂ hit time", "0 minutes or more", shaping.co2HitMinutes))),
        )
        val factor = shaping.co2HitFactor.trim().finiteOrNull()?.takeIf { it >= 1 } ?: return Reckoned(
            mapOf(Scenario.BAILOUT to Reckoning.Wrong(numberWrong("CO₂ hit factor", "1 or more", shaping.co2HitFactor))),
        )
        val bailout = when (
            val reserve = bailoutReserve(done.whole, conditions.ascentRate, conditions.lastStop, hit, factor, conditions.switchStops)
        ) {
            is Reserve.Done -> Reckoning.Done(reserve)
            // A bailout lacking a rate is named with everything each bailout lacks, and no other cylinder.
            is Reserve.Refused -> Reckoning.Wrong(
                if (reserve.source == null) reserve.reason else missingSaid(shaping, only = Role.BAILOUT) ?: reserve.reason,
                reserve.escape,
            )
        }
        return Reckoned(mapOf(Scenario.BAILOUT to bailout))
    }
    if (problem == null) {
        val wrong = Reckoning.Wrong(numberWrong("Problem solving time", "0 minutes or more", shaping.problemMinutes))
        return Reckoned(
            mapOf(
                Scenario.LOST_GAS to wrong.takeIf { shaping.lostGasTried() },
                Scenario.SHARED to wrong.takeIf { shaping.sharedScenario },
            ),
        )
    }
    val lost = shaping.lostIndex()?.takeIf { shaping.lostGasTried() }
    val lostGas = lost?.let {
        reckoning(
            lostGasReserve(
                done.whole,
                setOf(gasKeyOf(it)),
                conditions.ascentRate,
                conditions.lastStop,
                problem,
                conditions.switchStops,
            ),
        )
    }
    val shared = if (shaping.sharedScenario) {
        val factor = shaping.stressFactor.trim().finiteOrNull()?.takeIf { it >= 1 }
        if (factor == null) {
            Reckoning.Wrong(numberWrong("Stress factor", "1 or more", shaping.stressFactor))
        } else {
            val deco = keys.filter { shaping.gases[it].role == Role.DECO }.map { gasKeyOf(it) }.toSet()
            reckoning(
                sharedGasReserve(
                    done.whole,
                    deco,
                    factor,
                    conditions.ascentRate,
                    conditions.lastStop,
                    problem,
                    conditions.switchStops,
                ),
            )
        }
    } else {
        null
    }
    return Reckoned(mapOf(Scenario.LOST_GAS to lostGas, Scenario.SHARED to shared))
}

/**
 * What the cylinder under [key] must still hold at the end of the dive: the most any scenario
 * switched on asks of it, since the cylinder has to meet each of them.
 *
 * In bar, rounded up, or in litres where nobody said how big it is. Nothing for a cylinder no
 * scenario needs anything from.
 */
fun keptSaid(reckoned: Reckoned, key: String): String {
    val kept = reckoned.done.values.mapNotNull { it.kept[key] }
    kept.mapNotNull { it.bar }.maxOrNull()?.let { return "${ceil(it).toInt()} bar" }
    return kept.maxOfOrNull { it.litres }?.let { "${ceil(it).toInt()} L" }.orEmpty()
}

/** Whether the cylinder under [key] ends the dive with less than any scenario switched on keeps. */
fun isShort(reckoned: Reckoned, key: String): Boolean =
    reckoned.done.values.any { it.kept[key]?.short == true }

/** When the moment that sets a reserve is, and how deep. */
fun worstSaid(kept: Kept): String =
    "${clockOf(kept.second)} (${plain(kept.metres)} m)"

/**
 * Why no reserve can be worked out: every cylinder the reserve may breathe that has no rate, each
 * with everything it lacks, or only those of [only]'s role where given. Null where none lacks a rate.
 *
 * Example: `Cannot be calculated (missing for Gas 1: SAC, volume, start pressure)`.
 */
fun missingSaid(shaping: Planned, only: Role? = null): String? {
    // Only the lost-gas scenario loses a cylinder, so one asked about by role loses none.
    val lost = shaping.lostIndex()?.takeIf { shaping.lostGasTried() && only == null }
    val missing = shaping.gases.withIndex().filter { (index, breathed) ->
        index != lost && (only == null || breathed.role == only) && breathed.sac.trim().finiteOrNull() == null
    }.map { (index, breathed) -> "${gasLabelOf(index)}: ${lackedBy(breathed).joinToString(", ")}" }
    if (missing.isEmpty()) return null
    return "Cannot be calculated (missing for ${missing.joinToString("; ")})"
}

/** What of its rate, its volume and its start pressure [breathed] does not say. */
private fun lackedBy(breathed: Breathed): List<String> = listOfNotNull(
    "SAC".takeIf { breathed.sac.trim().finiteOrNull() == null },
    "volume".takeIf { breathed.size.trim().finiteOrNull() == null },
    "start pressure".takeIf { breathed.fill.trim().finiteOrNull() == null },
)

/**
 * What one scenario came to, in a sentence: what each cylinder's reserve needs to be, what the
 * scenario assumes, and the moment that sets it.
 *
 * A scenario that needs nothing says so, and why where the reason is a deco gas the buddy can go
 * to at once, rather than a worst moment at the surface that means nothing. The worst moment is
 * said once where every cylinder's is the same, and beside each where they differ.
 *
 * Example: `Gas 1 reserve needs to be 54 bar for 2:00 at depth, then surfacing without Gas 2 at
 * normal SAC, worst at 25:00 (40 m)`.
 */
fun scenarioSaid(scenario: Scenario, reserve: Reserve.Done, shaping: Planned): String {
    val kept = reserve.kept.entries.sortedBy { gasIndexOf(it.key) }
    if (kept.isEmpty()) {
        return when (scenario) {
            Scenario.LOST_GAS, Scenario.BAILOUT -> "No reserve needed"
            Scenario.SHARED -> decoReachedSaid(shaping)
                ?.let { "No sharing needed: each diver switches to $it at once" } ?: "No sharing needed"
        }
    }
    val worsts = kept.map { worstSaid(it.value) }.distinct()
    val needs = kept.mapIndexed { index, (key, it) ->
        val held = it.bar?.let { bar -> "${ceil(bar).toInt()} bar" } ?: "${ceil(it.litres).toInt()} L"
        "${gasLabelOf(gasIndexOf(key))} reserve" + (if (index == 0) " needs to be" else "") + " $held" +
            (if (worsts.size > 1) ", worst at ${worstSaid(it)}" else "")
    }
    val held = problemSecondsOf(shaping)?.takeIf { it > 0 }?.let { clockOf(it) }
    val assumed = when (scenario) {
        Scenario.LOST_GAS -> {
            val lost = shaping.lostIndex()?.let { gasLabelOf(it) } ?: "the lost gas"
            (held?.let { "$it at depth, then " } ?: "") + "surfacing without $lost at normal SAC"
        }

        Scenario.SHARED -> "two divers sharing " + (held?.let { "$it at depth, then " } ?: "") +
                "${upToSaid(kept.maxOf { it.value.upTo })}, each at ${shaping.stressFactor.trim()} × SAC"

        Scenario.BAILOUT -> (
            co2HitSecondsOf(shaping)?.takeIf { it > 0 }
                ?.let { "a CO₂ hit of ${clockOf(it)} at depth at ${shaping.co2HitFactor.trim()} × SAC, then " } ?: ""
            ) + "bailing out to the surface at normal SAC"
    }
    return "${needs.joinToString(" and ")} for $assumed" + worsts.singleOrNull()?.let { ", worst at $it" }.orEmpty()
}

/** The CO₂ hit time [shaping] asks for, in whole seconds, or null where it will not read. */
fun co2HitSecondsOf(shaping: Planned): Int? =
    shaping.co2HitMinutes.trim().finiteOrNull()?.takeIf { it >= 0 }?.let { (it * SECONDS_IN_MINUTE).roundToInt() }

/** The problem-solving time [shaping] asks for, in whole seconds, or null where it will not read. */
fun problemSecondsOf(shaping: Planned): Int? =
    shaping.problemMinutes.trim().finiteOrNull()?.takeIf { it >= 0 }?.let { (it * SECONDS_IN_MINUTE).roundToInt() }

/** The deco cylinder a buddy goes to first, being the one breathable deepest, as its line names it. */
private fun decoReachedSaid(shaping: Planned): String? {
    val conditions = conditionsOf(shaping).first ?: return null
    return shaping.gases.withIndex().filter { it.value.role == Role.DECO }
        .maxByOrNull { (_, breathed) ->
            gasOf(breathed.gas)?.let {
                maximumOperatingDepth(it, most = conditions.decoOxygen, density = conditions.density, surface = conditions.atmosphericPressure)
            } ?: -1.0
        }?.let { gasChoiceOf(shaping, it.index) }
}

// The same tenth the MOD beside the deco gas shows, so the two read as the same depth.
private fun upToSaid(metres: Double?): String =
    if (metres == null || metres <= 0) "to the surface" else "to ${limitSaid(metres)} m"

/**
 * Where [scenario]'s way up has no gas left within its oxygen limit, the deepest such moment in a
 * sentence, as a warning says it, or null where every moment has one.
 *
 * Example: `Gas 3 pO₂ too high bailing out: 1.48 bar against the 1.40 bar allowed, no bailout being
 * breathable at 60 m at 22:14`.
 */
fun beyondSaid(scenario: Scenario, reserve: Reserve.Done): String? {
    val beyond = reserve.beyond ?: return null
    val (doing, left) = when (scenario) {
        Scenario.BAILOUT -> "bailing out" to "no bailout"
        Scenario.LOST_GAS -> "surfacing without the lost gas" to "no gas left"
        Scenario.SHARED -> "sharing" to "no gas"
    }
    return "${gasLabelOf(gasIndexOf(beyond.source))} pO₂ too high $doing: ${bar(beyond.oxygen)} against the " +
        "${bar(beyond.most)} allowed, $left being breathable at ${plain(beyond.metres, 1)} m at ${clockOf(beyond.second)}"
}

/**
 * The cylinders that end the dive with less than [scenario] keeps, and what they end with, or null
 * where none does.
 *
 * Example: `Gas 1 reserve violation: needs to be 60 bar, but 40 bar is left (surfacing without
 * the lost gas)`.
 */
fun shortfallSaid(scenario: Scenario, reserve: Reserve.Done): String? {
    val short = reserve.kept.entries.filter { it.value.short }.sortedBy { gasIndexOf(it.key) }
    if (short.isEmpty()) return null
    val why = when (scenario) {
        Scenario.LOST_GAS -> "surfacing without the lost gas"
        Scenario.SHARED -> "two divers sharing ${upToSaid(short.maxOf { it.value.upTo })}"
        Scenario.BAILOUT -> "bailing out to the surface"
    }
    return short.joinToString("; ") { (key, kept) ->
        // A gauge the plan has already run below nought is empty, not a negative pressure.
        val left = floor(kept.end ?: 0.0).toInt().coerceAtLeast(0)
        "${gasLabelOf(gasIndexOf(key))} reserve violation: needs to be ${ceil(kept.bar ?: 0.0).toInt()} bar, " +
            "but $left bar is left"
    } + " ($why)"
}

/** The cylinders a reserve breathes that have no size or no start pressure, so cannot be checked. */
fun uncheckedSaid(reckoned: Reckoned, shaping: Planned): String? {
    val unchecked = reckoned.done.values.filter { !it.judged }.flatMap { it.kept.keys }
        .map { gasIndexOf(it) }.distinct().sorted().filter {
            val breathed = shaping.gases[it]
            breathed.size.trim().finiteOrNull() == null || breathed.fill.trim().finiteOrNull() == null
        }
    if (unchecked.isEmpty()) return null
    return unchecked.joinToString("; ") { index ->
        val lacked = lackedBy(shaping.gases[index]).filter { it != "SAC" }
        "${gasLabelOf(index)}: reserve in litres only (missing: ${lacked.joinToString(", ")})"
    }
}

/** [run] with [ascent] on the end of it, and nothing else about it changed. */
fun withAscent(run: Run, ascent: Ascended.Done): Run = Run(
    depth = run.depth + ascent.depth,
    sources = run.sources,
    gradientFactorLow = run.gradientFactorLow,
    gradientFactorHigh = run.gradientFactorHigh,
    switches = run.switches + ascent.switches,
    density = run.density,
    surface = run.surface,
    carried = run.carried,
    oxygenCarried = run.oxygenCarried,
    safetyStop = run.safetyStop,
    ascentRate = run.ascentRate,
    lastStop = run.lastStop,
    mostNarcoticDepth = run.mostNarcoticDepth,
    oxygenNarcotic = run.oxygenNarcotic,
    closedCircuit = run.closedCircuit,
)

/**
 * The lines the worked-out [ascent] is shown as, below the typed ones.
 *
 * **The ascent does not repeat the point it leaves from**, so the run's own last point begins the
 * first line. The model writes a point a minute while it holds a stop, and those minutes are one
 * line. A rise through several depths is one line too, unless a gas is switched on the way, since
 * a switch is what a reader has to see.
 */
fun tailOf(run: Run, ascent: Ascended.Done): List<Leg> {
    val start = run.depth.lastOrNull() ?: return emptyList()
    val points = listOf(start) + ascent.depth
    val switches = run.switches + ascent.switches
    val legs = ArrayList<Leg>()
    for (at in 1..<points.size) {
        val (began, from) = points[at - 1]
        val (ends, to) = points[at]
        if (ends <= began) continue
        val key = switches.lastOrNull { it.first <= began }?.second ?: continue
        val gas = if (key == run.closedCircuit?.diluent) LOOP else gasIndexOf(key)
        val leg = Leg(-1, from, to, began, ends - began, gas, inherited = true)
        val last = legs.lastOrNull()
        val switched = ascent.switches.any { it.first == began }
        if (last != null && !switched && last.gas == leg.gas && last.direction == leg.direction) {
            legs[legs.lastIndex] = last.copy(to = to, seconds = last.seconds + leg.seconds)
        } else {
            legs += leg
        }
    }
    return legs
}

/**
 * Whether [leg] goes deeper than its cylinder may be breathed, at the limit its role gives under
 * [conditions]. A mix with no oxygen may be breathed nowhere, so any line on one is too deep.
 */
fun tooDeepFor(leg: Leg, shaping: Planned, conditions: Conditions?): Boolean {
    if (conditions == null) return false
    val breathed = shaping.gases.getOrNull(leg.gas) ?: return false
    val gas = gasOf(breathed.gas) ?: return false
    val deepest = maximumOperatingDepth(
        gas,
        most = limitOf(breathed.role, conditions),
        density = conditions.density,
        surface = conditions.atmosphericPressure,
    )
        ?: return true
    return maxOf(leg.from, leg.to) > deepest
}

/**
 * Whether [leg] comes shallower than its cylinder may be breathed, where the mix is hypoxic and its
 * oxygen falls below the plan's *pO₂ min*. A mix with no oxygen is caught by [tooDeepFor] already.
 */
fun tooShallowFor(leg: Leg, shaping: Planned, conditions: Conditions?): Boolean {
    if (conditions == null) return false
    val breathed = shaping.gases.getOrNull(leg.gas) ?: return false
    val gas = gasOf(breathed.gas) ?: return false
    val shallowest =
        minimumOperatingDepth(gas, least = conditions.leastOxygen, density = conditions.density, surface = conditions.atmosphericPressure)
            ?: return false
    return minOf(leg.from, leg.to) < shallowest
}

/**
 * Whether [leg] takes its cylinder deeper than the plan's *END max* allows, oxygen counted as
 * narcotic where the plan says so.
 */
fun tooNarcoticFor(leg: Leg, shaping: Planned, conditions: Conditions?): Boolean {
    if (conditions == null) return false
    val breathed = shaping.gases.getOrNull(leg.gas) ?: return false
    val gas = gasOf(breathed.gas) ?: return false
    val equivalent = equivalentNarcoticDepth(
        maxOf(leg.from, leg.to),
        gas,
        conditions.oxygenNarcotic,
        conditions.density,
        conditions.atmosphericPressure,
    )
    return equivalent > conditions.narcoticDepth + NARCOTIC_TOLERANCE
}

/**
 * Whether [leg] breathes its cylinder anywhere it may not be breathed: too deep for its oxygen or
 * its END, or too shallow.
 */
fun gasWrongFor(leg: Leg, shaping: Planned, conditions: Conditions?): Boolean =
    tooDeepFor(leg, shaping, conditions) || tooShallowFor(leg, shaping, conditions) ||
        tooNarcoticFor(leg, shaping, conditions)

/**
 * The seconds at which [run] is above the ceiling [evaluated] worked out for it.
 *
 * Compared at the run's own points, as the model compares them when it warns, so a line shown in
 * red and the warning under the plan are one judgement. `LOGIC-37`.
 */
fun aboveCeilingAt(run: Run, evaluated: Evaluated.Done): Set<Int> {
    val ceilings = HashMap<Int, Double>()
    for (at in 0..<evaluated.ceiling.size) {
        val value = (evaluated.ceiling.valueAt(at) as? Element.Usable)?.value as? Number ?: continue
        ceilings[evaluated.ceiling.secondAt(at)] = value.toDouble()
    }
    return run.depth.filter { (second, metres) -> metres < (ceilings[second] ?: 0.0) }.map { it.first }.toSet()
}

/**
 * Whether [leg] is above the ceiling at any of [above]: at a point it reaches, or for a stay at the
 * point it begins from too. A rise begun from a point above the ceiling leaves the fault with the
 * line that reached it.
 */
fun breaksCeiling(leg: Leg, above: Set<Int>): Boolean = above.any {
    it in (leg.begins + 1)..leg.ends || (leg.direction == Direction.STAY && it == leg.begins)
}

/** The runtime a line is shown with: the whole minute it ends in, counted up. */
fun runtimeSaid(leg: Leg): String = "${ceil(leg.ends / SECONDS_IN_MINUTE).toInt()}:"

/** A rate to a tenth of a metre a minute. */
fun rateSaid(rate: Double): String = plain((rate * 10).roundToInt() / 10.0)

/**
 * A depth limit to a tenth of a metre, rounded towards the surface.
 *
 * Rounded to the nearest, EAN50's 21.65 m at 1.6 bar would read 21.7 m, and a plan to that depth
 * would break the limit it was shown.
 */
fun limitSaid(metres: Double): String = plain(floor(metres * 10 + ROUNDING) / 10.0)

/** How deep [breathed] may be breathed under [conditions], as the table says it, or nothing. */
fun deepestSaid(breathed: Breathed, conditions: Conditions?): String {
    val gas = gasOf(breathed.gas) ?: return ""
    if (conditions == null) return ""
    val most = limitOf(breathed.role, conditions)
    val deepest = maximumOperatingDepth(gas, most = most, density = conditions.density, surface = conditions.atmosphericPressure)
        ?: return ""
    return "${limitSaid(deepest)} m"
}

/** The cylinder [typed] names, or null where it names none. */
private fun gasOf(typed: String): Gas? = try {
    Gas.parse(typed)
} catch (refused: ValueFormatException) {
    null
} catch (refused: IllegalArgumentException) {
    null
}

// --- Reading a setting.

/** A percentage from 1 to 100 as a proportion, or absent where [typed] is not one. `GUI-41`. */
private fun percentageOf(typed: String): Double? =
    typed.trim().removeSuffix("%").trim().finiteOrNull()?.takeIf { it in 1.0..PERCENT }
        ?.let { it / PERCENT }

/** The number this says, where it is one somebody could have measured. `Infinity` and `NaN` parse and are neither. */
private fun String.finiteOrNull(): Double? = toDoubleOrNull()?.takeIf { it.isFinite() }

private fun positiveOf(typed: String): Double? = typed.trim().finiteOrNull()?.takeIf { it > 0 }

/** What to say of a gradient factor that will not do. */
private fun factorWrong(which: String, typed: String): String = numberWrong("GF $which", "1 to 100 %", typed)

/** What to say of a setting that will not do: that it is missing, or what it should be instead. */
private fun numberWrong(what: String, rule: String, typed: String): String =
    if (typed.isBlank()) "$what is missing" else "$what should be $rule, not ${said(typed)}"

/** Something typed, quoted, or *nothing* where nothing was. */
internal fun said(typed: String): String = if (typed.isBlank()) "nothing" else "\"${typed.trim()}\""

/**
 * A number as a person writes it: `18`, not `18.0`, and `9.5` where there is a fraction.
 *
 * Not internal: the window's own display code, in `ui`, formats a figure the same way, `GUI-43`.
 */
fun plain(value: Double, decimals: Int = 3): String {
    val scale = 10.0.pow(decimals)
    val rounded = (value * scale).roundToLong() / scale
    return if (rounded == rounded.roundToLong().toDouble()) {
        rounded.roundToLong().toString()
    } else {
        rounded.toString()
    }
}

/** Seconds from `m:ss`, or from a bare number of minutes; absent where it is neither. */
internal fun secondsOf(clock: String): Long? {
    val sign = if (clock.startsWith("-")) -1 else 1
    val parts = clock.removePrefix("-").split(':')
    // One sign, taken above. A second would be multiplied away, and `--5` read as five minutes.
    if (parts[0].startsWith("-") || parts[0].startsWith("+")) return null
    return when (parts.size) {
        1 -> parts[0].toDoubleOrNull()?.takeIf { it.isFinite() }?.let { kotlin.math.round(it * 60).toLong() * sign }
        2 -> {
            val minutes = parts[0].toLongOrNull() ?: return null
            val seconds = parts[1].toLongOrNull() ?: return null
            if (seconds !in 0..59) return null
            (minutes * 60 + seconds) * sign
        }

        else -> null
    }
}

private const val SECONDS_IN_MINUTE = 60.0

private const val PERCENT = 100.0

// What a tenth of a metre computed as 17.999… is allowed to miss by and still be 18.0.
private const val ROUNDING = 1e-9
