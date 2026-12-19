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
    fun `ticked sets are packed in the order the logbook lists them, whatever the order of the ticks`() {
        assertEquals(listOf("camera", "warm"), packedOf(set, linkedSetOf("warm", "camera")))
    }

    @Test
    fun `a ticked set the logbook no longer holds is dropped`() {
        assertEquals(listOf("cold"), packedOf(set, setOf("gone", "cold")))
    }

    @Test
    fun `the gear tab's last subtab is the packing list, after its two types`() {
        val gear = TABS.first { it.name == "Gear" }
        assertEquals(listOf(Types.GEAR, Types.GEAR_SET), gear.types)
        assertEquals("Packing", PACKING)
        assertEquals("Packing list", PACKING_LIST)
    }
}
