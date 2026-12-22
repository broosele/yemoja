package yemoja.ui.gui

import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import yemoja.logic.Universe
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * A maintenance's tab is called by its year and what was done.
 */
class MaintenanceLabelTest {

    private fun labels(maintenances: String): List<String> {
        val store = MemoryFileStore(mapOf("gear.json" to """{"reg": {"name": "Reg", "maintenances": $maintenances}}"""))
        val gear = Universe(LogbookReader.read(store, Types.ALL), null, store).logbook["reg"]!!
        return keyedEntriesOf(gear, "maintenances").map { (key, entry) -> entryLabelOf(key, entry) }
    }

    @Test
    fun `a maintenance is its year and what was done, not who did it`() {
        assertEquals(
            listOf("2025 (service)", "2026 (visual inspection)"),
            labels(
                """{"maintenance": {"type": "service", "date": "2025-08-20", "operator": "@shop"},
                "maintenance#1": {"type": "visual inspection", "date": "2026-08-16", "operator": "@shop"}}""",
            ),
        )
    }

    @Test
    fun `either half alone, and the key where it has neither`() {
        assertEquals(
            listOf("2026", "repair", "Maintenance"),
            labels("""{"a": {"date": "2026-01-02"}, "b": {"type": "repair"}, "maintenance": {}}"""),
        )
    }

    private fun shown(maintenances: String): List<String> {
        val store = MemoryFileStore(mapOf("gear.json" to """{"reg": {"name": "Reg", "maintenances": $maintenances}}"""))
        val gear = Universe(LogbookReader.read(store, Types.ALL), null, store).logbook["reg"]!!
        return shownEntriesOf(gear, "maintenances").map { it.first }
    }

    @Test
    fun `maintenance is shown from the most recent to the oldest`() {
        assertEquals(
            listOf("new", "mid", "old"),
            shown("""{"old": {"date": "2024-03-01"}, "new": {"date": "2026-08-16"},
                "mid": {"date": "2025-08-20"}}"""),
        )
    }

    @Test
    fun `an undated maintenance comes first, and a later written one before an earlier`() {
        assertEquals(
            listOf("blank", "second", "first", "old"),
            shown("""{"old": {"date": "2024-03-01"}, "first": {"date": "2026-08-16"},
                "second": {"date": "2026-08-16"}, "blank": {}}"""),
        )
    }
}
