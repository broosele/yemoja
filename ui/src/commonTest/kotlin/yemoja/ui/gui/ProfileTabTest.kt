package yemoja.ui.gui

import yemoja.data.Item
import yemoja.data.OwnedItem
import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import yemoja.logic.Universe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * What a dive's form offers of its profiles. `GUI-61`.
 */
class ProfileTabTest {

    private fun profileOf(profile: String): Item {
        val store = MemoryFileStore(mapOf("dive/d#0.json" to """{"profiles": {"a": $profile}}"""))
        val dive = Universe(LogbookReader.read(store, Types.ALL), null, store).logbook["d#0"]!!
        return (dive.keyed<OwnedItem>(PROFILES) as Result.Usable).value.getValue("a").let {
            (it as yemoja.data.Element.Usable).value
        }
    }

    @Test
    fun `a plan is said in one line`() {
        val plan = profileOf(
            """{"planned": true, "gradient_factor_low": 0.3, "gradient_factor_high": 0.75,
            "depth": [[0, 0], [120, 40], [1200, 40], [2400, 0]],
            "gas_sources": {"Steel 12": {"gas_type": "EAN28"}}}""",
        )
        assertEquals("40 m · 40:00 · Steel 12 · GF 0.3/0.75", planSummaryOf(plan))
    }

    @Test
    fun `a plan with nothing in it says nothing`() {
        assertNull(planSummaryOf(profileOf("""{"planned": true}""")))
    }

    @Test
    fun `a recording offers fields it has, and none the machinery keeps or works out`() {
        val profile = profileOf("""{"depth": [[0, 0], [60, 10]]}""")
        for (name in RECORDING_FIELDS) {
            val field = assertNotNull(profile.description[name], "$name should be a profile's field")
            assertTrue(!field.housekeeping, "$name should be written by a user, but is housekeeping")
        }
    }
}
