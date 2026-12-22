package yemoja.logic

import yemoja.data.Result
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The gear sets of the populated fixture, read with the libraries it declares.
 *
 * What the fixture's `about.md` says they exercise: a library item named twice in one set.
 */
class FixtureGearSetTest {

    private val logbook = Universe.open("../fixtures/cousteau").logbook

    @Test
    fun `the fixture holds its four sets`() {
        assertEquals(4, logbook.allOf(Types.GEAR_SET).size)
    }

    @Test
    fun `a set holding sets takes their gear, and a light both name once`() {
        val trip = assertNotNull(logbook["photo_trip"])
        assertEquals(4.0, (trip.read("weight") as Result.Usable).value)
        val lights = gearIn(trip).count { idIn(it) == "backup_light" }
        assertEquals(1, lights)
    }

    @Test
    fun `a supplied lead block named twice counts twice towards a set's lead`() {
        val kit = assertNotNull(logbook["warm_water_kit"])
        assertEquals(4.0, (kit.read("weight") as Result.Usable).value)
    }

    @Test
    fun `a set's lead is its own lead and nothing else it holds`() {
        val kit = assertNotNull(logbook["drysuit_kit"])
        assertEquals(8.0, (kit.read("weight") as Result.Usable).value)
    }
}
