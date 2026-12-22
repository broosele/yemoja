package yemoja.logic

import yemoja.data.Item
import yemoja.data.ItemSet
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * The lead a user still needs with a set of gear. `FEAT-10`.
 */
class WeightingTest {

    private val gear = """{
        "suit": {"name": "Wetsuit", "category": "exposure suit", "buoyancy": {"mass": 2.0, "displaced_volume": 8.0}},
        "two_kg": {"name": "2 kg block", "category": "weights", "generic": true, "buoyancy": {"mass": 2.0}},
        "steel": {"name": "Steel 12", "category": "cylinder", "capacity": 12.0,
            "buoyancy": {"mass": 14.5, "displaced_volume": 13.2}},
        "pony": {"name": "Pony", "category": "cylinder", "buoyancy": {"mass": 3.0, "displaced_volume": 3.0}},
        "hood": {"name": "Hood", "category": "exposure suit", "buoyancy": {"mass": 0.3}}
    }"""

    private val book: ItemSet = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear.json" to gear,
                "gear_set.json" to """{
                    "body_only": {"name": "Nothing", "items": ["@hood"]},
                    "warm": {"name": "Warm", "items": ["@suit", "@two_kg", "@two_kg"]},
                    "tank": {"name": "Tank", "items": ["@steel"]},
                    "small": {"name": "Small", "items": ["@pony"]},
                    "both": {"name": "Both", "items": ["@suit"], "sets": ["@warm"]}
                }""",
            ),
        ),
        Types.ALL,
    )

    private fun set(id: String): Item = book[id]!!

    @Test
    fun `a body that floats needs lead to sink it, more in salt water`() {
        val fresh = weightingOf(listOf(set("body_only")), 1000.0, 80.0, 2.0, 50.0)
        assertEquals(2.0, fresh.body, 1e-9)
        assertEquals(2.0 / (1 - 1000.0 / LEAD_DENSITY), fresh.lead, 1e-9)
        val salt = weightingOf(listOf(set("body_only")), 1030.0, 80.0, 2.0, 50.0)
        assertEquals(82 * 1.03 - 80, salt.body, 1e-9)
        assertEquals(salt.body / (1 - 1030.0 / LEAD_DENSITY), salt.lead, 1e-9)
    }

    @Test
    fun `gear lacking a mass or a volume is left out and named`() {
        val weighed = weightingOf(listOf(set("body_only")), 1000.0, 80.0, 0.0, 50.0)
        assertEquals(listOf("Hood"), weighed.excluded)
        assertEquals(0.0, weighed.gear, 1e-9)
    }

    @Test
    fun `lead with only a mass is given the volume lead has`() {
        val weighed = weightingOf(listOf(set("warm")), 1000.0, 80.0, 0.0, 50.0)
        val block = 2.0 / LEAD_DENSITY * 1000 - 2.0
        assertEquals(6.0 + 2 * block, weighed.gear, 1e-9)
        assertTrue(weighed.excluded.isEmpty())
        assertEquals(weighed.gear / (1 - 1000.0 / LEAD_DENSITY), weighed.lead, 1e-9)
    }

    @Test
    fun `the gas left in a cylinder pulls down`() {
        val weighed = weightingOf(listOf(set("tank")), 1000.0, 80.0, 0.0, 50.0)
        assertEquals(13.2 - 14.5, weighed.gear, 1e-9)
        assertTrue(weighed.gas in 0.70..0.73, "12 L of air at 50 bar weighs about 0.71 kg, not ${weighed.gas}")
        assertEquals(weighed.gear - weighed.gas, weighed.lead * (1 - 1000.0 / LEAD_DENSITY), 1e-9)
        val empty = weightingOf(listOf(set("tank")), 1000.0, 80.0, 0.0, 0.0)
        assertEquals(0.0, empty.gas, 1e-9)
    }

    @Test
    fun `a cylinder without a capacity is named, its gas not being known`() {
        val weighed = weightingOf(listOf(set("small")), 1000.0, 80.0, 0.0, 50.0)
        assertEquals(listOf("Pony"), weighed.excluded)
        assertEquals(0.0, weighed.gas, 1e-9)
    }

    @Test
    fun `too much lead already comes out below nought`() {
        val weighed = weightingOf(listOf(set("warm")), 1000.0, 80.0, -10.0, 50.0)
        assertTrue(weighed.lead < 0, "a body sinking by 10 kg needs lead taken off, not ${weighed.lead}")
    }

    @Test
    fun `sets taken together count a set they share once`() {
        val one = weightingOf(listOf(set("warm")), 1000.0, 80.0, 0.0, 50.0)
        val both = weightingOf(listOf(set("both"), set("warm")), 1000.0, 80.0, 0.0, 50.0)
        assertEquals(one.gear, both.gear, 1e-9, "the suit is one object, and the set holding the blocks counts once")
    }
}
