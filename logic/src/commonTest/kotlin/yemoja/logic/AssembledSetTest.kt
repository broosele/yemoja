package yemoja.logic

import yemoja.data.Item
import yemoja.data.ItemSet
import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * An assembled gear set, packed as one. `GUI-70`.
 */
class AssembledSetTest {

    private val book: ItemSet = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear.json" to """{
                    "first": {"name": "First stage", "category": "regulator", "buoyancy": {"mass": 1.0}},
                    "second": {"name": "Second stage", "category": "regulator", "buoyancy": {"mass": 0.25}},
                    "hose": {"name": "Inflator hose", "category": "hose", "generic": true, "buoyancy": {"mass": 0.1}},
                    "spare": {"name": "Spare second stage", "category": "regulator", "buoyancy": {"mass": 0.25}},
                    "wing": {"name": "Wing", "category": "BCD", "buoyancy": {"mass": 3.0}},
                    "block": {"name": "2 kg block", "category": "weights", "generic": true, "buoyancy": {"mass": 2.0}},
                    "computer": {"name": "Computer", "category": "instruments", "buoyancy": {"mass": 0.2}}
                }""",
                "gear_set.json" to """{
                    "regs": {"name": "Regulators", "assembled": true, "items": ["@first", "@second", "@hose"], "sets": ["@gauge"]},
                    "gauge": {"name": "Console", "assembled": true, "items": ["@computer"]},
                    "travel": {"name": "Travel", "items": ["@wing", "@block", "@hose", "@second", "@spare"], "sets": ["@regs"]},
                    "kit": {"name": "Kit", "items": ["@block"], "sets": ["@regs"]}
                }""",
            ),
        ),
        Types.ALL,
    )

    private fun packed(vararg ids: String): PackingList = packingListOf(ids.map { book[it]!! as Item })

    private fun loose(list: PackingList): List<String> = list.groups.flatMap { group -> group.lines.map { it.said } }

    @Test
    fun `an assembled set held by another is packed as one, its parts beneath it`() {
        val list = packed("travel")
        assertEquals(listOf("Regulators"), list.assemblies.map { it.name })
        assertEquals(
            listOf("Inflator hose", "Computer", "First stage", "Second stage"),
            list.assemblies.single().parts.map { it.said },
            "by category as the groups are, the console inside it among its parts",
        )
        assertTrue("First stage" !in loose(list))
    }

    @Test
    fun `a piece of the user's own the assembly holds is packed there, and a generic item where it is listed`() {
        val loose = loose(packed("travel"))
        assertTrue("Second stage" !in loose, "the second stage is on the regulators")
        assertTrue("Spare second stage" in loose)
        assertTrue("Inflator hose" in loose, "the travel set lists a hose of its own")
    }

    @Test
    fun `the totals count the same gear as before`() {
        val list = packed("travel")
        assertEquals((gearSetMass("travel")), list.mass, 1e-9)
    }

    @Test
    fun `an assembled set exported alone lists what to put together`() {
        val list = packed("regs")
        assertEquals(listOf("Console"), list.assemblies.map { it.name }, "one held inside it is still one thing")
        assertEquals(listOf("Inflator hose", "First stage", "Second stage"), loose(list))
    }

    @Test
    fun `an assembled set ticked beside one holding it is packed once`() {
        val list = packed("kit", "regs", "travel")
        assertEquals(listOf("Regulators"), list.assemblies.map { it.name })
    }

    @Test
    fun `the PDF ticks the assembly and lists its parts without boxes`() {
        val pdf = packed("kit").pdf()
        assertTrue(pdf.contains("(Assemblies)"))
        assertTrue(pdf.contains("(Regulators)"))
        assertTrue(pdf.contains("(First stage)"))
    }

    private fun gearSetMass(id: String): Double = (book[id]!!.read("mass") as Result.Usable).value as Double
}
