package yemoja.ui.gui

import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.OwnedItem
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
 * A dive's cylinders on its form: read from the primary profile, or the dive's own and able to go
 * back. `GUI-62`.
 */
class CylindersRevertTest {

    private fun opened(dive: String): Pair<Universe, Item> {
        val store = MemoryFileStore(mapOf("dive/d#0.json" to dive))
        val universe = Universe(LogbookReader.read(store, Types.ALL), null, store)
        return universe to universe.logbook["d#0"]!!
    }

    private val recorded = """{"profiles": {"p1": {"depth": [[0, 0], [600, 20]],
        "gas_sources": {"s1": {"gas_type": "EAN32", "start_pressure": 200}}}}}"""

    private fun cylinderOf(dive: Item): OwnedItem {
        val sources = (dive.keyed<OwnedItem>(SOURCES) as Result.Usable).value
        return (sources.getValue("s1") as Element.Usable).value
    }

    @Test
    fun `cylinders read from the recording are said to be`() {
        val (_, dive) = opened(recorded)
        assertEquals(CollectionOrigin.DERIVED, collectionOriginOf(dive, SOURCES))
    }

    @Test
    fun `an edited set offers revert, which goes back to the recording`() {
        val (universe, dive) = opened(recorded)
        assertIs<Outcome.Done>(universe.change(Operation.EDIT, Change.Write(cylinderOf(dive), "start_pressure", "210")))
        assertEquals(CollectionOrigin.REVERTIBLE, collectionOriginOf(dive, SOURCES))

        assertIs<Outcome.Done>(universe.change(Operation.EDIT, Change.Write(dive, SOURCES, null)))

        assertEquals(CollectionOrigin.DERIVED, collectionOriginOf(dive, SOURCES))
        assertEquals(200.0, (cylinderOf(dive).single<Double>("start_pressure") as Result.Usable).value, 1e-9)
    }

    @Test
    fun `a dive whose recording keeps no cylinders has nothing to go back to`() {
        val (_, dive) = opened(
            """{"profiles": {"p1": {"depth": [[0, 0], [600, 20]]}},
            "gas_sources": {"s1": {"gas_type": "air"}}}""",
        )
        assertEquals(CollectionOrigin.WRITTEN, collectionOriginOf(dive, SOURCES))
    }

    @Test
    fun `a collection the model never works out is written`() {
        val (_, dive) = opened(recorded)
        assertEquals(CollectionOrigin.WRITTEN, collectionOriginOf(dive, PROFILES))
    }

    private companion object {
        const val SOURCES = "gas_sources"
    }
}
