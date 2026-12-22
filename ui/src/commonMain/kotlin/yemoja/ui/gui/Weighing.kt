package yemoja.ui.gui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import yemoja.data.ItemSet
import yemoja.data.ValueFormatException
import yemoja.logic.MOST_PRESSURE
import yemoja.logic.Types
import yemoja.logic.Universe
import yemoja.logic.densityOfWater
import yemoja.logic.weightingOf
import kotlin.math.abs

/*
 * The Buoyancy form of the Calculations tab: the lead still needed with one or more gear sets.
 *
 * See ../../../../../../gui/doc.md — `GUI-69`. The arithmetic is the logic layer's, `FEAT-10`.
 */

/**
 * Weighing is what the Buoyancy form holds while the tab is open: the sets ticked and what is typed
 * in each box. `GUI-27`.
 *
 * Not immutable.
 */
internal class Weighing {
    /** The ids of the gear sets ticked, in the order they were ticked. */
    val sets = mutableStateListOf<String>()

    var waterType: String by mutableStateOf("salt")

    /** In kilograms. */
    var bodyMass: String by mutableStateOf("")

    /** How many kilograms the user floats in fresh water without gear, less than nought where they sink. */
    var bodyFloat: String by mutableStateOf("")

    /** What every cylinder reads at the end of the dive, in bar. */
    var endPressure: String by mutableStateOf("50")
}

/** WeighAnswer is what the Buoyancy form came to: lines to show, or why there are none. */
internal sealed class WeighAnswer {
    /** Nothing to say yet, a box being empty. */
    object Waiting : WeighAnswer()

    data class Wrong(val reason: String) : WeighAnswer()

    data class Lines(val lines: List<AnswerLine>) : WeighAnswer()
}

/**
 * The lead needed with the sets [ids] names in [logbook], in water of [waterType], for a user of
 * [bodyMass] who floats by [bodyFloat], with every cylinder at [endPressure].
 *
 * The lead first, then what each part floats or sinks by, and last the gear left out. `GUI-69`.
 */
internal fun weighingAsked(
    logbook: ItemSet,
    ids: List<String>,
    waterType: String,
    bodyMass: String,
    bodyFloat: String,
    endPressure: String,
): WeighAnswer {
    if (bodyMass.isBlank() || bodyFloat.isBlank() || endPressure.isBlank()) return WeighAnswer.Waiting
    return try {
        val mass = numberRead("Body weight", bodyMass)
        if (mass <= 0) throw ValueFormatException("Body weight should be more than 0 kg, not ${bodyMass.trim()}")
        val float = numberRead("Floats in fresh water", bodyFloat)
        val bar = numberRead("End pressure", endPressure)
        if (bar < 0 || bar > MOST_PRESSURE) {
            throw ValueFormatException("End pressure should be 0 to ${plain(MOST_PRESSURE)} bar, not ${endPressure.trim()}")
        }
        val density = densityOfWater(waterType) ?: throw ValueFormatException("unknown water type")
        val sets = ids.mapNotNull { logbook[it] }.filter { it.description == Types.GEAR_SET }
        val weighting = weightingOf(sets, density, mass, float, bar)
        val lines = arrayListOf(
            AnswerLine("Lead", if (weighting.lead < 0) "${tenths(-weighting.lead)} too much" else "${tenths(weighting.lead)} to add"),
            AnswerLine("Body", liftSaid(weighting.body)),
            AnswerLine("Gear", liftSaid(weighting.gear)),
            AnswerLine("Gas", liftSaid(-weighting.gas)),
        )
        if (weighting.excluded.isNotEmpty()) lines += AnswerLine("Excluding", weighting.excluded.joinToString())
        WeighAnswer.Lines(lines)
    } catch (refused: ValueFormatException) {
        WeighAnswer.Wrong(refused.message ?: "This could not be read")
    }
}

/** The form, with the logbook's sets to tick where one is open. */
@Composable
internal fun WeighForm(weighing: Weighing, universe: Universe?) {
    Heading("Buoyancy")
    Aside("The lead still needed to be neutral at the surface at the end of the dive.")
    val sets = universe?.let { entriesOf(it.logbook, Types.GEAR_SET) }.orEmpty()
    if (universe == null) Aside("Open a logbook to choose its gear sets.")
    if (sets.isNotEmpty()) Aside("Gear sets")
    for (set in sets) {
        val ticked = set.id in weighing.sets
        val toggle = { if (ticked) weighing.sets.remove(set.id) else weighing.sets.add(set.id) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HALF)) {
            Checkbox(checked = ticked, onCheckedChange = { toggle() })
            Text(
                text = set.title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clickable { toggle() },
            )
        }
    }
    Aside("Water")
    for ((type, label) in WATERS) {
        Question(label, weighing.waterType == type) { weighing.waterType = type }
    }
    Typed("Body weight", weighing.bodyMass, "kg", number = true) { weighing.bodyMass = it }
    Typed("Floats in fresh water", weighing.bodyFloat, "kg", hint = "without gear", number = true) {
        weighing.bodyFloat = it
    }
    Typed("End pressure", weighing.endPressure, "bar", number = true) { weighing.endPressure = it }
    val answer = universe?.let {
        weighingAsked(it.logbook, weighing.sets, weighing.waterType, weighing.bodyMass, weighing.bodyFloat, weighing.endPressure)
    }
    when (answer) {
        is WeighAnswer.Lines -> for (line in answer.lines) Said(line)
        is WeighAnswer.Wrong -> Refused(answer.reason)
        WeighAnswer.Waiting, null -> Unit
    }
    Aside(
        "Floats in fresh water is less than nought for a user who sinks. Every cylinder is taken to hold air at " +
            "the end pressure. A suit's lift is taken at the surface, where it is greatest.",
    )
}

/** The water types offered, as `water_type` writes them and as the form names them. */
private val WATERS = listOf("fresh" to "Fresh water", "salt" to "Salt water", "en13319" to "EN 13319")

/** A number from a box, a comma being read as the decimal point a phone's number keys may give. */
private fun numberRead(label: String, typed: String): Double =
    typed.trim().replace(',', '.').toDoubleOrNull()
        ?: throw ValueFormatException("$label should be a number, not \"${typed.trim()}\"")

private fun liftSaid(kilograms: Double): String = when {
    abs(kilograms) < SHOWN -> "neutral"
    kilograms > 0 -> "floats ${tenths(kilograms)}"
    else -> "sinks ${tenths(-kilograms)}"
}

private fun tenths(kilograms: Double): String = "${plain(kilograms, 1)} kg"

/** The least lift said, in kilograms: less rounds to nothing at a tenth. */
private const val SHOWN = 0.05
