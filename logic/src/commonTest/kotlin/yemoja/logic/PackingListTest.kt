package yemoja.logic

import yemoja.data.Item
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * One or more gear sets packed together.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

private val GEAR = """{
    "wing": {"name": "Wing", "category": "BCD", "buoyancy": {"mass": 3.0}},
    "jacket": {"name": "Jacket", "category": "BCD"},
    "block": {"name": "2 kg block", "category": "weights", "generic": true, "buoyancy": {"mass": 2.0}},
    "housing": {"name": "Housing", "category": "photography", "buoyancy": {"mass": 1.45}},
    "towel": {"name": "Towel"}
}"""

private val SETS = """{
    "warm": {"name": "Warm water kit", "items": ["@wing", "@block", "@block", "@towel"]},
    "cold": {"name": "Cold water kit", "items": ["@wing", "@jacket", "@block"]},
    "camera": {"name": "Camera", "items": ["@housing"]}
}"""

private val logbook = LogbookReader.read(
    MemoryFileStore(mapOf("gear.json" to GEAR, "gear_set.json" to SETS)),
    Types.ALL,
)

private fun packed(vararg ids: String): PackingList = packingListOf(ids.map { logbook[it]!! as Item })

class PackingListTest {

    @Test
    fun `gear with no category comes first, then each category by name`() {
        val categories = packed("warm", "camera", "cold").groups.map { it.category }
        assertEquals(listOf(null, "BCD", "photography", "weights"), categories)
    }

    @Test
    fun `a generic item is counted as often as the sets hold it, and the user's own once`() {
        val list = packed("warm", "cold")
        val lines = list.groups.flatMap { it.lines }.associate { it.name to it.count }
        assertEquals(1, lines["Wing"])
        assertEquals(3, lines["2 kg block"])
    }

    @Test
    fun `a set naming something other than gear lists it without a category`() {
        val held = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "person.json" to """{"anna": {"name": "Anna"}}""",
                    "gear_set.json" to """{"odd": {"name": "Odd", "items": ["@anna"]}}""",
                ),
            ),
            Types.ALL,
        )
        val list = packingListOf(listOf(held["odd"]!! as Item))
        assertEquals(listOf(null), list.groups.map { it.category })
        assertEquals(0.0, list.mass)
    }

    @Test
    fun `a category written in two cases is one group, and lead in either is lead`() {
        val held = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "gear.json" to """{
                        "small": {"name": "Small", "category": "Weights", "buoyancy": {"mass": 1.0}},
                        "large": {"name": "Large", "category": "weights", "buoyancy": {"mass": 2.0}}
                    }""",
                    "gear_set.json" to """{"lead": {"name": "Lead", "items": ["@small", "@large"]}}""",
                ),
            ),
            Types.ALL,
        )
        val list = packingListOf(listOf(held["lead"]!! as Item))
        assertEquals(listOf("Weights"), list.groups.map { it.category }, "headed as first written")
        assertEquals(3.0, list.lead)
    }

    @Test
    fun `a line of several says how many`() {
        assertEquals("3 × 2 kg block", PackedLine("2 kg block", 3).said)
        assertEquals("Wing", PackedLine("Wing", 1).said)
    }

    @Test
    fun `the totals are the mass and the lead of what is packed`() {
        val list = packed("warm", "camera")
        assertEquals(3.0 + 4.0 + 1.45, list.mass)
        assertEquals(4.0, list.lead)
        assertEquals("Mass 8.45 kg, of which lead 4 kg", list.totals)
        assertEquals("excluding: Towel", list.excluding, "gear with no mass is named")
        assertEquals(null, packed("camera").excluding)
    }

    @Test
    fun `the sets are named in the order given`() {
        assertEquals(listOf("Camera", "Warm water kit"), packed("camera", "warm").sets)
    }

    @Test
    fun `nothing chosen is an empty list weighing nothing`() {
        val list = packingListOf(emptyList())
        assertEquals(emptyList(), list.groups)
        assertEquals(0.0, list.mass)
    }

    @Test
    fun `the document holds every line with its count, and the totals`() {
        val pdf = packed("warm", "cold").pdf()
        assertTrue("(Packing list)" in pdf)
        assertTrue("(3 \\327 2 kg block)" in pdf, "the count should be in the document")
        assertTrue("(Mass 9 kg, of which lead 6 kg)" in pdf, pdf.substringAfter("Mass").take(40))
        assertTrue("(excluding: Towel, Jacket)" in pdf, "and what it leaves out")
    }
}
