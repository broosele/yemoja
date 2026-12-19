package yemoja.logic

import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.Reference
import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/*
 * A gear set, read from its own file, and what its items add up to.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

private val GEAR = """{
    "two_kg": {"name": "2 kg block", "category": "weights", "generic": true, "buoyancy": {"mass": 2.0}},
    "wing": {"name": "Wing", "category": "BCD", "buoyancy": {"mass": 3.0}},
    "torch": {"name": "Torch", "category": "lighting"}
}"""

private fun gearSet(fields: String): Item {
    val set = LogbookReader.read(
        MemoryFileStore(mapOf("gear.json" to GEAR, "gear_set.json" to """{"summer_kit": $fields}""")),
        Types.ALL,
    )
    return assertNotNull(set["summer_kit"])
}

private fun number(item: Item, name: String): Result<Any> = item.read(name)

private fun ids(references: List<Reference>): List<String> =
    references.map { (it as Reference.Identified).id }

private fun listed(vararg ids: String): List<Element<*>> =
    ids.map { Element.Usable(Reference.Identified(it)) }

class GearSetTest {

    @Test
    fun `a set is read from a file of its own and keeps its items in order`() {
        val kit = gearSet("""{"name": "Summer kit", "items": ["@wing", "@two_kg"]}""")
        assertEquals(Types.GEAR_SET, kit.description)
        val items = assertIs<Result.Usable<*>>(kit.read("items")).value as List<*>
        assertEquals(2, items.size)
    }

    @Test
    fun `the mass is everything listed, a generic block once for each time it is listed`() {
        val kit = gearSet("""{"items": ["@wing", "@two_kg", "@two_kg", "@two_kg"]}""")
        val read = assertIs<Result.Usable<*>>(number(kit, "mass"))
        assertEquals(9.0, read.value)
        assertEquals(Result.Origin.DERIVED, read.origin)
    }

    @Test
    fun `the weight is the lead alone, by the rule a dive uses`() {
        val kit = gearSet("""{"items": ["@wing", "@two_kg", "@two_kg"]}""")
        assertEquals(4.0, (number(kit, "weight") as Result.Usable).value)
    }

    @Test
    fun `an item with no mass adds nothing to the set`() {
        val kit = gearSet("""{"items": ["@torch", "@wing"]}""")
        assertEquals(3.0, (number(kit, "mass") as Result.Usable).value)
    }

    @Test
    fun `an item of the user's own named again is a duplicate, every time after the first`() {
        val kit = gearSet("""{"items": ["@wing", "@two_kg", "@wing", "@torch", "@wing"]}""")
        assertEquals(setOf(2, 4), duplicatesIn(kit))
    }

    @Test
    fun `a generic item named again is not a duplicate`() {
        val kit = gearSet("""{"items": ["@two_kg", "@two_kg", "@two_kg"]}""")
        assertEquals(emptySet(), duplicatesIn(kit))
    }

    @Test
    fun `gear the logbook does not hold is not judged`() {
        val kit = gearSet("""{"items": ["@borrowed", "@borrowed"]}""")
        assertEquals(emptySet(), duplicatesIn(kit))
    }

    @Test
    fun `a duplicate of the user's own counts once towards the mass`() {
        val kit = gearSet("""{"items": ["@wing", "@wing", "@two_kg", "@two_kg"]}""")
        assertEquals(7.0, (kit.read("mass") as Result.Usable).value)
    }

    @Test
    fun `a dive's gear is judged by the same rule`() {
        val set = LogbookReader.read(
            MemoryFileStore(
                mapOf("gear.json" to GEAR, "dive/d#0.json" to """{"gear": {"items": ["@wing", "@wing"]}}"""),
            ),
            Types.ALL,
        )
        val gear = (set["d#0"]!!.single<yemoja.data.OwnedItem>("gear") as Result.Usable).value
        assertEquals(setOf(1), duplicatesIn(gear))
    }

    @Test
    fun `applying a set to an empty list adds what it holds, in its order`() {
        val kit = gearSet("""{"items": ["@wing", "@two_kg", "@two_kg"]}""")
        assertEquals(listOf("wing", "two_kg", "two_kg"), ids(addedBy(kit, emptyList())))
    }

    @Test
    fun `an item of the user's own already listed is not added again, and generic items are`() {
        val kit = gearSet("""{"items": ["@wing", "@two_kg", "@torch"]}""")
        assertEquals(listOf("two_kg", "torch"), ids(addedBy(kit, listed("wing", "two_kg"))))
    }

    @Test
    fun `a set naming its own item twice adds it once`() {
        val kit = gearSet("""{"items": ["@wing", "@wing"]}""")
        assertEquals(listOf("wing"), ids(addedBy(kit, emptyList())))
    }

    @Test
    fun `gear the logbook does not hold is added as the set names it`() {
        val kit = gearSet("""{"items": ["@borrowed"]}""")
        assertEquals(listOf("borrowed"), ids(addedBy(kit, listed("borrowed"))))
    }

    @Test
    fun `a set listing nothing says nothing of its mass or its lead`() {
        val kit = gearSet("""{"name": "Empty"}""")
        assertEquals(Result.Absent, number(kit, "mass"))
        assertEquals(Result.Absent, number(kit, "weight"))
    }
}
