package yemoja.ui.gui

import yemoja.data.Cardinality
import yemoja.data.FieldDescription
import yemoja.data.ItemDescription
import yemoja.data.NumberDescription
import yemoja.data.OwnedItemDescription
import yemoja.data.Units
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * A number's box holds what its file holds, so touching it and saving changes nothing.
 *
 * Every number field of every type, nested ones included, is shown as its box shows it and read
 * back as the box is read. A screen rounds for reading, and a box that used the same rounding
 * wrote the rounded figure back. `GUI-16`.
 */
class RoundTripTest {

    /** Values with digits a screen would round away: tenths of a gram, seconds past a minute. */
    private val samples = listOf(0.135, 0.5, 52.4, 1234.567, 7213.0, 64_820.0, -7213.0)

    private fun numbersIn(description: ItemDescription, seen: MutableSet<String> = mutableSetOf()): List<NumberDescription> {
        if (!seen.add(description.name)) return emptyList()
        return description.fields.flatMap { field: FieldDescription ->
            when {
                field is OwnedItemDescription -> numbersIn(field.description, seen)
                field is NumberDescription && field.cardinality in EDITED && kindOf(field) != Kind.NONE -> listOf(field)
                else -> emptyList()
            }
        }
    }

    @Test
    fun `every number reads back from its box as the file holds it`() {
        val fields = Types.ALL.flatMap { numbersIn(it) }
        assertTrue(fields.size > 50, "every type's numbers, but found ${fields.size}")
        val wrong = ArrayList<String>()
        for (field in fields) {
            for (value in samples.filter { field.range?.contains(it) ?: true }) {
                val typed = textOf(field, value)
                val given = givenOf(kindOf(field), typed) as? String
                val back = given?.toDoubleOrNull()
                val kept = field.format(value, Units.DEFAULT)
                if (back == null || field.format(back, Units.DEFAULT) != kept) {
                    wrong += "${field.name}: $kept shown as $typed came back as $given"
                }
            }
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `a time in hours keeps its seconds, and shows none where it has none`() {
        assertEquals("18:00:20", hoursTypedOf(64_820.0, signed = false))
        assertEquals("1:45", hoursTypedOf(6300.0, signed = false))
        assertEquals("+2:00:13", hoursTypedOf(7213.0, signed = true))
        assertEquals("-1:59:47", hoursTypedOf(-7187.0, signed = true))
        assertEquals(-7187L, offsetSecondsOf("-1:59:47"))
        assertEquals(null, offsetSecondsOf("1:00:60"))
    }

    private companion object {
        val EDITED = setOf(Cardinality.SINGLE, Cardinality.LIST)
    }
}
