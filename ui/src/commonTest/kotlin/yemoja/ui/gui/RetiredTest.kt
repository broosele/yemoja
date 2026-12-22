package yemoja.ui.gui

import yemoja.data.Date
import yemoja.data.ReferenceDescription
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import yemoja.logic.retiredBy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Gear put away by the day it went out of use. `FEAT-24`.
 */
class RetiredTest {

    private val today = Date(2026, 9, 15)

    private val set = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear.json" to """{
                    "old": {"name": "Old fins", "category": "fins", "retired": "2025-06-01",
                        "maintenances": {"m": {"type": "service", "date": "2024-01-01", "valid_until": "2025-01-01"}}},
                    "new": {"name": "New fins", "category": "fins",
                        "maintenances": {"m": {"type": "service", "date": "2024-01-01", "valid_until": "2025-01-01"}}},
                    "later": {"name": "Leaving fins", "category": "fins", "retired": "2027-01-01"}
                }""",
                "dive/2025-01-10#0.json" to """{"start_date": "2025-01-10", "gear": {"items": []}}""",
                "dive/2026-01-10#0.json" to """{"start_date": "2026-01-10", "gear": {"items": []}}""",
            ),
        ),
        Types.ALL,
    )

    @Test
    fun `gear is retired from its day on, and not before`() {
        val old = set["old"]!!
        assertTrue(retiredBy(old, Date(2025, 6, 1)), "on the day itself")
        assertFalse(retiredBy(old, Date(2025, 5, 31)))
        assertFalse(retiredBy(set["new"]!!, today), "never retired")
    }

    @Test
    fun `retired gear owes nothing`() {
        assertEquals(listOf("new"), owedIn(set, null, today).map { it.about })
    }

    @Test
    fun `the gear tree hides retired gear when asked`() {
        val (branches, _) = gearTreeOf(set, hideRetiredBy = today)
        assertEquals(listOf("Leaving fins", "New fins"), branches.single().held.map { it.title }.sorted())
        assertEquals(3, gearTreeOf(set).first.single().held.size, "and shows it otherwise")
    }

    @Test
    fun `a dive is offered the gear that was still in use on its day`() {
        val items = Types.DIVE["gear"]!!.let { (it as yemoja.data.OwnedItemDescription).description }["items"] as ReferenceDescription
        fun offered(dive: String): List<String> {
            val gear = (set[dive]!!.read("gear") as yemoja.data.Result.Usable).value as yemoja.data.Item
            return candidatesOf(set, gear.description, items, diveDayOf(gear)).map { it.id }.sorted()
        }
        assertEquals(listOf("later", "new", "old"), offered("2025-01-10#0"), "before the fins went")
        assertEquals(listOf("later", "new"), offered("2026-01-10#0"))
    }
}
