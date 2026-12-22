package yemoja.logic

import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.ItemSet
import yemoja.data.Reference
import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * A gear set holding other sets, and what it comes to. `FEAT-27`.
 */
class NestedGearSetTest {

    private val gear = """{
        "two_kg": {"name": "2 kg block", "category": "weights", "generic": true, "buoyancy": {"mass": 2.0}},
        "wing": {"name": "Wing", "category": "BCD", "buoyancy": {"mass": 3.0}},
        "first": {"name": "First stage", "category": "regulator", "buoyancy": {"mass": 1.0}},
        "second": {"name": "Second stage", "category": "regulator", "buoyancy": {"mass": 0.25}}
    }"""

    private fun logbook(sets: String): ItemSet = LogbookReader.read(
        MemoryFileStore(mapOf("gear.json" to gear, "gear_set.json" to sets)),
        Types.ALL,
    )

    private fun ids(elements: List<Element<*>>): List<String> =
        elements.map { ((it as Element.Usable).value as Reference.Identified).id }

    private fun mass(set: Item): Any? = (set.read("mass") as Result.Usable).value

    private fun listed(vararg ids: String): List<Element<*>> = ids.map { Element.Usable(Reference.Identified(it)) }

    @Test
    fun `a piece of the user's own a held set has too is found, with the set`() {
        val book = logbook(
            """{"travel": {"name": "Travel", "items": ["@wing", "@first", "@two_kg"], "sets": ["@regs"]},
            "regs": {"name": "Regs", "items": ["@first", "@second", "@two_kg"]}}""",
        )
        val travel = book["travel"]!!
        val also = alsoHeldIn(travel, (travel.list<Reference>("items") as Result.Usable).value)
        assertEquals(mapOf(1 to book["regs"]!!), also, "a generic block is not the same block twice")
    }

    @Test
    fun `gear without a mass is named, a held set's included, each once`() {
        val book = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "gear.json" to """{"wing": {"name": "Wing", "buoyancy": {"mass": 3.0}},
                        "fins": {"name": "Fins"}, "hood": {"name": "Hood", "buoyancy": {}}}""",
                    "gear_set.json" to """{"kit": {"name": "Kit", "items": ["@wing", "@hood"], "sets": ["@feet"]},
                        "feet": {"name": "Feet", "items": ["@fins", "@hood", "@nowhere"]}}""",
                ),
            ),
            Types.ALL,
        )
        assertEquals(listOf("hood", "fins"), unweighedIn(book["kit"]!!), "gear the logbook lacks is not named")
        assertEquals(3.0, mass(book["kit"]!!))
    }

    @Test
    fun `a set holds its own gear and then its sets' gear, at any depth`() {
        val book = logbook(
            """{"travel": {"name": "Travel", "items": ["@wing"], "sets": ["@regs"]},
            "regs": {"name": "Regs", "items": ["@first"], "sets": ["@seconds"]},
            "seconds": {"name": "Seconds", "items": ["@second"]}}""",
        )
        val travel = book["travel"]!!
        assertEquals(listOf("wing", "first", "second"), ids(gearIn(travel)))
        assertEquals(4.25, mass(travel))
        assertEquals(listOf("wing", "first", "second"), addedBy(travel, emptyList()).map { (it as Reference.Identified).id })
    }

    @Test
    fun `an item of the user's own in two sets counts once, and generic lead in each adds up`() {
        val book = logbook(
            """{"all": {"name": "All", "items": ["@wing", "@two_kg"], "sets": ["@lead"]},
            "lead": {"name": "Lead", "items": ["@two_kg", "@wing"]}}""",
        )
        val all = book["all"]!!
        assertEquals(listOf("wing", "two_kg", "two_kg"), ids(gearIn(all)))
        assertEquals(4.0, (all.read("weight") as Result.Usable).value)
    }

    @Test
    fun `a set reached twice counts once, so its lead is not doubled`() {
        val book = logbook(
            """{"all": {"name": "All", "sets": ["@a", "@b"]},
            "a": {"name": "A", "sets": ["@lead"]}, "b": {"name": "B", "sets": ["@lead"]},
            "lead": {"name": "Lead", "items": ["@two_kg"]}}""",
        )
        assertEquals(2.0, mass(book["all"]!!))
        assertEquals(setOf(1), repeatedSetsIn(book["all"]!!, listed("a", "a")), "named twice")
        assertEquals(emptySet(), repeatedSetsIn(book["all"]!!, listed("a", "b")), "two that share one are not repeats")
    }

    @Test
    fun `a set holding itself ends, and the entry that loops is marked`() {
        val book = logbook(
            """{"a": {"name": "A", "items": ["@wing"], "sets": ["@b"]},
            "b": {"name": "B", "items": ["@first"], "sets": ["@a"]}}""",
        )
        val a = book["a"]!!
        val b = book["b"]!!
        assertEquals(listOf("wing", "first"), ids(gearIn(a)))
        assertEquals(setOf(0), repeatedSetsIn(b, listed("a")), "a holds b")
        assertEquals(setOf(0), repeatedSetsIn(a, listed("a")), "itself")
    }

    @Test
    fun `a set naming nothing still says nothing, and one naming only sets has a mass`() {
        val book = logbook(
            """{"empty": {"name": "Empty"}, "outer": {"name": "Outer", "sets": ["@inner"]},
            "inner": {"name": "Inner", "items": ["@wing"]}}""",
        )
        assertEquals(Result.Absent, book["empty"]!!.read("mass"))
        assertEquals(3.0, mass(book["outer"]!!))
    }

    @Test
    fun `a packing list of a set holds its sets' gear`() {
        val book = logbook(
            """{"travel": {"name": "Travel", "items": ["@wing"], "sets": ["@regs"]},
            "regs": {"name": "Regs", "items": ["@first", "@second"]}}""",
        )
        val list = packingListOf(listOf(book["travel"]!!))
        assertEquals(listOf("Wing", "First stage", "Second stage").sorted(), list.groups.flatMap { g -> g.lines.map { it.name } }.sorted())
        assertEquals(4.25, list.mass)
    }

    @Test
    fun `a set ticked beside one holding it is packed once, in either order`() {
        val book = logbook(
            """{"travel": {"name": "Travel", "items": ["@wing"], "sets": ["@lead"]},
            "lead": {"name": "Lead", "items": ["@two_kg", "@two_kg"]}}""",
        )
        val travel = book["travel"]!!
        val lead = book["lead"]!!
        assertEquals(4.0, packingListOf(listOf(travel, lead)).lead)
        assertEquals(4.0, packingListOf(listOf(lead, travel)).lead)
    }
}
