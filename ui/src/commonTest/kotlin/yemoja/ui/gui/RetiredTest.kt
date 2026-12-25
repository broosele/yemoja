package yemoja.ui.gui

import yemoja.data.Date
import yemoja.data.Item
import yemoja.data.OwnedItemDescription
import yemoja.data.Result
import yemoja.data.ReferenceDescription
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import yemoja.logic.isRetired
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Gear put away once it is out of use. `FEAT-24`.
 */
class RetiredTest {

    private val today = Date(2026, 9, 15)

    private val set = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear.json" to """{
                    "old": {"name": "Old fins", "category": "fins", "retired": true,
                        "maintenances": {"m": {"type": "service", "date": "2024-01-01", "valid_until": "2025-01-01"}}},
                    "new": {"name": "New fins", "category": "fins",
                        "maintenances": {"m": {"type": "service", "date": "2024-01-01", "valid_until": "2025-01-01"}}},
                    "kept": {"name": "Kept fins", "category": "fins", "retired": false}
                }""",
                "dive/2025-01-10#0.json" to """{"start_date": "2025-01-10", "gear": {"items": []}}""",
                "dive/2026-01-10#0.json" to """{"start_date": "2026-01-10", "gear": {"items": []}}""",
            ),
        ),
        Types.ALL,
    )

    @Test
    fun `gear is retired when it says so`() {
        assertTrue(isRetired(set["old"]!!))
        assertFalse(isRetired(set["kept"]!!), "said no")
        assertFalse(isRetired(set["new"]!!), "never said")
    }

    @Test
    fun `retired gear owes nothing`() {
        assertEquals(listOf("new"), owedIn(set, null, today).map { it.about })
    }

    @Test
    fun `the gear tree hides retired gear when asked`() {
        val (branches, _) = gearTreeOf(set, hideRetired = true)
        assertEquals(listOf("Kept fins", "New fins"), branches.single().held.map { it.title }.sorted())
        assertEquals(3, gearTreeOf(set).first.single().held.size, "and shows it otherwise")
    }

    @Test
    fun `no dive is offered retired gear, whatever its day`() {
        val items = (Types.DIVE["gear"] as OwnedItemDescription).description["items"] as ReferenceDescription
        fun offered(dive: String): List<String> {
            val gear = (set[dive]!!.read("gear") as Result.Usable).value as Item
            return candidatesOf(set, gear.description, items).map { it.id }.sorted()
        }
        assertEquals(listOf("kept", "new"), offered("2025-01-10#0"), "before the fins went")
        assertEquals(listOf("kept", "new"), offered("2026-01-10#0"))
    }
}
