package yemoja.logic

import yemoja.data.Item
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
    fun `a set listing nothing says nothing of its mass or its lead`() {
        val kit = gearSet("""{"name": "Empty"}""")
        assertEquals(Result.Absent, number(kit, "mass"))
        assertEquals(Result.Absent, number(kit, "weight"))
    }
}
