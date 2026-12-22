package yemoja.ui.gui

import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * The Gear tab's packing list, worked out without a screen. See ../../../../../../gui/doc.md.
 */

class PackingTest {

    private val set = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear_set.json" to
                    """{"warm": {"name": "Warm"}, "camera": {"name": "Camera"}, "cold": {"name": "Cold"}}""",
            ),
        ),
        Types.ALL,
    )

    @Test
    fun `chosen sets are packed in the order the logbook lists them, whatever the order of the clicks`() {
        assertEquals(listOf("camera", "warm"), packedOf(set, linkedSetOf("warm", "camera")))
    }

    @Test
    fun `a chosen set the logbook no longer holds is dropped`() {
        assertEquals(listOf("cold"), packedOf(set, setOf("gone", "cold")))
    }

    @Test
    fun `the gear tab has its two types and no packing subtab`() {
        val gear = TABS.first { it.name == "Gear" }
        assertEquals(listOf(Types.GEAR, Types.GEAR_SET), gear.types)
        assertEquals("Packing list", PACKING_LIST)
    }

    private val order = listOf("a", "b", "c", "d")

    private fun click(anchor: String?, many: Set<String>, clicked: String, shift: Boolean = false, control: Boolean = false): Pair<String, Set<String>>? =
        selectionOf(order, anchor, many, clicked, shift, control)?.let { it.chosen to it.many }

    @Test
    fun `a plain click chooses one alone`() {
        assertEquals("c" to emptySet<String>(), click("a", setOf("a", "b"), "c"))
    }

    @Test
    fun `shift reaches from the one chosen, which stays chosen`() {
        assertEquals("b" to setOf("b", "c", "d"), click("b", emptySet(), "d", shift = true))
        assertEquals("b" to setOf("a", "b"), click("b", setOf("b", "c", "d"), "a", shift = true), "and reaches again from the same place")
    }

    @Test
    fun `shift with nothing chosen chooses one`() {
        assertEquals("c" to emptySet<String>(), click(null, emptySet(), "c", shift = true))
    }

    @Test
    fun `control adds one and takes one away`() {
        assertEquals("c" to setOf("a", "c"), click("a", emptySet(), "c", control = true))
        assertEquals("a" to setOf("a"), click("c", setOf("a", "c"), "c", control = true), "the card moves to one still chosen")
    }
}
