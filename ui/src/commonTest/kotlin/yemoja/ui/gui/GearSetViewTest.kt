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
            group.heading to group.lines.map { line -> line.parts.joinToString("") { it.text } }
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
        assertEquals("reg", line.parts.single().leadsTo)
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
    fun `each piece of gear has its mass beside it, or a dash`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{"reg": {"name": "Regulator", "buoyancy": {"mass": 1.25}}, "fins": {"name": "Fins"}}""",
                "gear_set.json" to """{"kit": {"name": "Kit", "items": ["@reg", "@fins", ""]}}""",
            ),
        )
        val kit = LogbookReader.read(store, Types.ALL)["kit"]!!
        val lines = shownOf(Types.GEAR_SET["items"]!!, kit)!!.groups.single().lines
        assertEquals(listOf("1.25 kg", NO_VALUE, null), lines.map { it.aside }, "and nothing beside what is not gear")
    }

    @Test
    fun `a set's mass names the gear it could not weigh`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{
                    "reg": {"name": "Regulator", "buoyancy": {"mass": 1.25}},
                    "fins": {"name": "Fins"},
                    "mask": {"name": "Mask", "buoyancy": {"displaced_volume": 0.1}}
                }""",
                "gear_set.json" to """{
                    "kit": {"name": "Kit", "items": ["@reg", "@fins", "@mask", "@fins"]},
                    "weighed": {"name": "Weighed", "items": ["@reg"]}
                }""",
            ),
        )
        val set = LogbookReader.read(store, Types.ALL)
        val kit = card(set["kit"]!!).getValue("Items")
        assertEquals("1.25 kg", kit.total)
        assertEquals("excluding: Fins, Mask", kit.note.joinToString("") { it.text }, "each named once")
        assertEquals(listOf("fins", "mask"), kit.note.mapNotNull { it.leadsTo })
        assertEquals(emptyList(), card(set["weighed"]!!).getValue("Items").note)
        assertEquals("0 kg", card(set["kit"]!!).getValue("Weight").text, "the lead says nothing of it")
    }

    private fun card(gearSet: Item): Map<String, Shown> =
        shownAllOf(arrangedOf(Types.GEAR_SET).plain, gearSet).associateBy { it.label }

    @Test
    fun `a set's sets stand in the same column, and the mass is their sum beneath`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{"reg": {"name": "Regulator", "category": "regulator", "buoyancy": {"mass": 1.25}},
                    "fins": {"name": "Fins", "buoyancy": {"mass": 2.5}}}""",
                "gear_set.json" to """{"travel": {"name": "Travel", "items": ["@fins"], "sets": ["@regs"]},
                    "regs": {"name": "Regs", "items": ["@reg"]}}""",
            ),
        )
        val set = LogbookReader.read(store, Types.ALL)
        val shown = card(set["travel"]!!)
        assertEquals(setOf("Items", "Weight"), shown.keys, "the sets and the mass are not said again")
        val items = shown.getValue("Items")
        assertEquals(
            listOf(null to listOf("Fins" to "2.5 kg"), "Sets" to listOf("Regs" to "1.25 kg")),
            items.groups.map { group -> group.heading to group.lines.map { it.parts.joinToString("") { part -> part.text } to it.aside } },
        )
        assertEquals("3.75 kg", items.total)
    }

    @Test
    fun `a piece a held set has too says so, and leads to the set`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{"reg": {"name": "Regulator", "buoyancy": {"mass": 1.25}}}""",
                "gear_set.json" to """{"travel": {"name": "Travel", "items": ["@reg"], "sets": ["@regs"]},
                    "regs": {"name": "Regs", "items": ["@reg"]}}""",
            ),
        )
        val line = card(LogbookReader.read(store, Types.ALL)["travel"]!!).getValue("Items").groups.first().lines.single()
        assertEquals("Regulator (also in Regs)", line.parts.joinToString("") { it.text })
        assertEquals(listOf("reg", "regs"), line.parts.mapNotNull { it.leadsTo })
    }

    @Test
    fun `a set holding only sets still lists them`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{"fins": {"name": "Fins", "buoyancy": {"mass": 2.5}}}""",
                "gear_set.json" to """{"all": {"name": "All", "sets": ["@feet"]}, "feet": {"name": "Feet", "items": ["@fins"]}}""",
            ),
        )
        val items = card(LogbookReader.read(store, Types.ALL)["all"]!!).getValue("Items")
        assertEquals(listOf("Sets"), items.groups.map { it.heading })
        assertEquals("2.5 kg", items.total)
    }

    @Test
    fun `swapping two entries swaps what each was given`() {
        assertEquals(mapOf(0 to "b", 1 to "a", 2 to "c"), swappedEntries(mapOf(0 to "a", 1 to "b", 2 to "c"), 0, 1))
        assertEquals(mapOf(2 to "a"), swappedEntries(mapOf(1 to "a"), 1, 2), "and one given nothing stays so")
    }
}
