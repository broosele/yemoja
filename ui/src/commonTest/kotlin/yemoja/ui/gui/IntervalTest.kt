package yemoja.ui.gui

import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * A surface interval, read and typed in hours, and in days past two of them. `GUI-64`.
 */
class IntervalTest {

    private val field = Types.DIVE["surface_interval"]!!

    @Test
    fun `an interval is read in hours and minutes up to two days`() {
        assertEquals("1:45 h", numberOf(field, 6300.0))
        assertEquals("48:00 h", numberOf(field, 48 * 3600.0))
        assertEquals("0:00 h", numberOf(field, 20.0))
    }

    @Test
    fun `past two days it is read in days`() {
        assertEquals("56 days", numberOf(field, 4_827_360.0))
        assertEquals("2 days", numberOf(field, 48 * 3600.0 + 60))
    }

    @Test
    fun `it is edited as hours and minutes, whatever its length`() {
        assertEquals(Kind.HOURS, kindOf(field))
        assertEquals("1340:56", textOf(field, 4_827_360.0))
        assertEquals("6300", givenOf(Kind.HOURS, "1:45"))
        assertEquals("5400", givenOf(Kind.HOURS, "1.5"))
    }

    @Test
    fun `an offset's sign is not an interval`() {
        assertNull(hoursSecondsOf("+1:45"))
        assertNull(hoursSecondsOf("1:75"))
    }

    @Test
    fun `a profile's waits are hours and minutes, and never days`() {
        val profile = Types.DIVE["profiles"].let { it as yemoja.data.OwnedItemDescription }.description
        for (name in listOf("no_flight_time", "desaturation_time")) {
            val wait = profile[name]!!
            assertEquals(Kind.HOURS, kindOf(wait))
            assertEquals("18:00 h", numberOf(wait, 64_800.0))
            assertEquals("72:00 h", numberOf(wait, 259_200.0))
        }
    }

    @Test
    fun `a dive's duration is still minutes and seconds`() {
        assertEquals(Kind.CLOCK, kindOf(Types.DIVE["duration"]!!))
    }
}
