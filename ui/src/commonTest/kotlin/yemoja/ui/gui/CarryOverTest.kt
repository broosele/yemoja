package yemoja.ui.gui

import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Change
import yemoja.logic.Operation
import yemoja.logic.Outcome
import yemoja.logic.Types
import yemoja.logic.Universe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/*
 * What was typed into one tab of a form survives another tab being added or taken out.
 */
class CarryOverTest {

    private fun opened(): Universe {
        val store = MemoryFileStore(
            mapOf("gear.json" to """{"reg": {"name": "Reg", "maintenances": {"k1": {"type": "service"}, "k2": {"type": "repair"}}}}"""),
        )
        return Universe(LogbookReader.read(store, Types.ALL), null, store)
    }

    private fun typeOf(universe: Universe, key: String): Any? {
        val entry = keyedEntriesOf(universe.logbook["reg"]!!, "maintenances").toMap()[key] ?: return null
        return (entry.read("type") as? Result.Usable)?.value
    }

    @Test
    fun `a maintenance typed in is saved after a second is added`() {
        val universe = opened()
        val gear = universe.logbook["reg"]!!
        val draft = Draft()
        val before = keyedEntriesOf(gear, "maintenances")
        draft.put(before.toMap().getValue("k1"), "type", "visual inspection")

        val (added, written) = withEntry(gear, "maintenances")
        assertIs<Outcome.Done>(universe.change(Operation.EDIT, Change.Write(gear, "maintenances", written)))
        draft.carryOver(before, keyedEntriesOf(gear, "maintenances"))
        assertIs<Outcome.Done>(universe.change(Operation.EDIT, *draft.writes().toTypedArray()))

        assertEquals("visual inspection", typeOf(universe, "k1"), "what was typed, not what was held")
        assertEquals("repair", typeOf(universe, "k2"))
        assertEquals(3, keyedEntriesOf(gear, "maintenances").size, "and the one added, $added")
    }

    @Test
    fun `what was typed into an entry taken out goes with it`() {
        val universe = opened()
        val gear = universe.logbook["reg"]!!
        val draft = Draft()
        val before = keyedEntriesOf(gear, "maintenances")
        draft.put(before.toMap().getValue("k1"), "type", "cleaning")
        draft.put(before.toMap().getValue("k2"), "type", "visual inspection")

        universe.change(Operation.EDIT, Change.Write(gear, "maintenances", withoutEntry(gear, "maintenances", "k1")))
        draft.carryOver(before, keyedEntriesOf(gear, "maintenances"))

        assertEquals(1, draft.writes().size)
        universe.change(Operation.EDIT, *draft.writes().toTypedArray())
        assertEquals("visual inspection", typeOf(universe, "k2"))
    }
}
