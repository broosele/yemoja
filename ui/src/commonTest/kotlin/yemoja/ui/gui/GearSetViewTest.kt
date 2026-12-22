package yemoja.ui.gui

import yemoja.data.Item
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.DUPLICATE_ITEM
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * A gear set's card lists its items under their categories, and its form moves them.
 * See ../../../../../../gui/doc.md — `GUI-66`.
 */
class GearSetViewTest {

    private val gear = """{
        "reg": {"name": "Regulator", "category": "regulator"},
        "fins": {"name": "Fins", "category": "Fins"},
        "spg": {"name": "SPG", "category": "Regulator"},
        "bag": {"name": "Bag"},
        "mask": {"name": "Mask", "category": "fins"}
    }"""

    private fun set(items: String, extra: String = ""): Item {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to gear,
                "gear_set.json" to """{"kit": {"name": "Kit", "items": $items $extra}}""",
            ),
        )
        return LogbookReader.read(store, Types.ALL)["kit"]!!
    }

    private fun groups(kit: Item): List<Pair<String?, List<String>>> =
        shownOf(Types.GEAR_SET["items"]!!, kit)!!.groups.map { group ->
            group.heading to group.lines.map { line -> line.joinToString("") { it.text } }
        }

    @Test
    fun `items sit under their categories, in the order the set names them`() {
        assertEquals(
            listOf(
                "regulator" to listOf("Regulator", "SPG"),
                "Fins" to listOf("Fins", "Mask"),
            ),
            groups(set("""["@reg", "@fins", "@spg", "@mask"]""")),
            "a category is matched without regard to case and headed as first written",
        )
    }

    @Test
    fun `items without a category come first, without a heading`() {
        assertEquals(
            listOf(null to listOf("Bag"), "Fins" to listOf("Fins")),
            groups(set("""["@fins", "@bag"]""")),
        )
    }

    @Test
    fun `each line leads to its item`() {
        val line = shownOf(Types.GEAR_SET["items"]!!, set("""["@reg"]"""))!!.groups.single().lines.single()
        assertEquals("reg", line.single().leadsTo)
    }

    @Test
    fun `an item named twice is said to be`() {
        assertEquals(
            listOf("regulator" to listOf("Regulator", "Regulator ($DUPLICATE_ITEM)")),
            groups(set("""["@reg", "@reg"]""")),
        )
    }

    @Test
    fun `a set's other sets are not grouped`() {
        val kit = set("""["@reg"]""", """, "sets": ["@kit"]""")
        assertEquals(emptyList(), shownOf(Types.GEAR_SET["sets"]!!, kit)!!.groups)
    }

    @Test
    fun `swapping two entries swaps what each was given`() {
        assertEquals(mapOf(0 to "b", 1 to "a", 2 to "c"), swappedEntries(mapOf(0 to "a", 1 to "b", 2 to "c"), 0, 1))
        assertEquals(mapOf(2 to "a"), swappedEntries(mapOf(1 to "a"), 1, 2), "and one given nothing stays so")
    }
}
