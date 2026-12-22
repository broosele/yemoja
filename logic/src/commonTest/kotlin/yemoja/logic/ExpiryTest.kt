package yemoja.logic

import yemoja.data.Date
import yemoja.data.Element
import yemoja.data.Item
import yemoja.data.ItemSet
import yemoja.data.OwnedItem
import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/*
 * The fields counted against today rather than against the logbook alone.
 *
 * **Stated against `today()` rather than against a written date.** These are the only fields
 * whose answer depends on when they are asked, so a test naming a day would pass until that day
 * arrived and then fail with no commit to blame. What is worth pinning is the arithmetic and the
 * two boundaries, and both are sayable as an offset from whatever day it is.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md.
 */

/** The day [days] from today, which is how every date here is stated. */
private fun away(days: Int): Date = Date.ofEpochDay(today().epochDay + days)

private fun person(cover: String): Item {
    val set: ItemSet = LogbookReader.read(
        MemoryFileStore(mapOf("person.json" to """{"anna": {"insurance": $cover}}""")),
        Types.ALL,
    )
    return (set["anna"]!!.single<OwnedItem>("insurance") as Result.Usable).value
}

private fun cover(ends: Date?): Item {
    val until = ends?.let { ""","end_date": "$it"""" } ?: ""
    return person("""{"name": "Cover"$until}""")
}

class InsuranceExpiryTest {

    @Test
    fun `days left counts from today`() {
        val read = assertIs<Result.Usable<*>>(cover(away(27)).read("days_left"))
        assertEquals(27, read.value)
        assertEquals(Result.Origin.DERIVED, read.origin)
        assertEquals(false, (cover(away(27)).read("expired") as Result.Usable).value)
    }

    @Test
    fun `the last day is not yet over`() {
        val today = cover(away(0))
        assertEquals(0, (today.read("days_left") as Result.Usable).value)
        assertEquals(false, (today.read("expired") as Result.Usable).value)
    }

    @Test
    fun `the day after is expired, and the count runs negative`() {
        val yesterday = cover(away(-1))
        assertEquals(-1, (yesterday.read("days_left") as Result.Usable).value)
        assertEquals(true, (yesterday.read("expired") as Result.Usable).value)
    }

    @Test
    fun `cover long run out is expired by however long`() {
        assertEquals(-400, (cover(away(-400)).read("days_left") as Result.Usable).value)
        assertEquals(true, (cover(away(-400)).read("expired") as Result.Usable).value)
    }

    @Test
    fun `cover with no end date says nothing either way`() {
        assertEquals(Result.Absent, cover(null).read("days_left"))
        assertEquals(Result.Absent, cover(null).read("expired"))
    }
}

class MaintenanceExpiryTest {

    private fun work(due: String): Item {
        val set = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "gear.json" to """{"steel_12": {"name": "Steel 12",
                        "maintenances": {"k1": {"type": "visual inspection"$due}}}}""",
                ),
            ),
            Types.ALL,
        )
        val held = assertIs<Result.Usable<*>>(set["steel_12"]!!.read("maintenances")).value
        @Suppress("UNCHECKED_CAST")
        val entries = held as Map<String, Element<Any>>
        return (entries["k1"] as Element.Usable).value as Item
    }

    @Test
    fun `it counts against valid_until rather than the date the work was done`() {
        val done = work(""","date": "2020-11-05", "valid_until": "${away(63)}"""")
        assertEquals(63, (done.read("days_left") as Result.Usable).value)
        assertEquals(false, (done.read("expired") as Result.Usable).value)
    }

    @Test
    fun `work that owes nothing has no clock, a cleaning being worth recording`() {
        val done = work(""","date": "2020-11-05"""")
        assertEquals(Result.Absent, done.read("days_left"))
        assertEquals(Result.Absent, done.read("expired"))
    }

    @Test
    fun `an inspection that fell due is expired`() {
        assertEquals(true, (work(""","valid_until": "${away(-2)}"""").read("expired") as
            Result.Usable).value)
    }

    @Test
    fun `an inspection done again owes nothing, and the later one carries the clock`() {
        val set = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "gear.json" to """{"steel_12": {"name": "Steel 12", "maintenances": {
                        "k1": {"type": "visual inspection", "date": "2024-01-10", "valid_until": "${away(-30)}"},
                        "k2": {"type": "visual inspection", "date": "2025-01-10", "valid_until": "${away(300)}"},
                        "k3": {"type": "hydrostatic test", "date": "2023-01-10", "valid_until": "${away(-5)}"}}}}""",
                ),
            ),
            Types.ALL,
        )
        val entries = (set["steel_12"]!!.keyed<OwnedItem>("maintenances") as Result.Usable).value
            .mapValues { (it.value as Element.Usable).value }
        assertEquals(Result.Absent, entries.getValue("k1").read("expired"), "redone, so not expired")
        assertEquals(Result.Absent, entries.getValue("k1").read("days_left"))
        assertEquals(false, (entries.getValue("k2").read("expired") as Result.Usable).value)
        assertEquals(true, (entries.getValue("k3").read("expired") as Result.Usable).value, "another thing owed")
    }

    private fun entriesOf(maintenances: String): Map<String, Item> {
        val set = LogbookReader.read(
            MemoryFileStore(mapOf("gear.json" to """{"reg": {"name": "Reg", "maintenances": {$maintenances}}}""")),
            Types.ALL,
        )
        return (set["reg"]!!.keyed<OwnedItem>("maintenances") as Result.Usable).value
            .mapValues { (it.value as Element.Usable).value }
    }

    @Test
    fun `a service owing an inspection owes nothing once the inspection is done`() {
        val entries = entriesOf(
            """"k1": {"type": "service", "date": "${away(-400)}", "valid_until": "${away(-35)}", "follow_up_type": "visual inspection"},
            "k2": {"type": "visual inspection", "date": "${away(-39)}", "valid_until": "${away(326)}", "follow_up_type": "service"}""",
        )
        assertEquals(Result.Absent, entries.getValue("k1").read("days_left"), "a dash, not -35")
        assertEquals(Result.Absent, entries.getValue("k1").read("expired"))
        assertEquals(326, (entries.getValue("k2").read("days_left") as Result.Usable).value, "the inspection carries the clock")
    }

    @Test
    fun `work done before the entry, or of another kind, pays nothing`() {
        val entries = entriesOf(
            """"k1": {"type": "service", "date": "${away(-400)}", "valid_until": "${away(-35)}", "follow_up_type": "visual inspection"},
            "k2": {"type": "visual inspection", "date": "${away(-500)}"},
            "k3": {"type": "cleaning", "date": "${away(-10)}"}""",
        )
        assertEquals(-35, (entries.getValue("k1").read("days_left") as Result.Usable).value)
    }

    /** A regulator serviced [daysAgo] days ago for [limit] dives, taken on a dive each of [diveDays] days from today. */
    private fun counted(limit: Int, daysAgo: Int, vararg diveDays: Int, until: String = ""): Item {
        val dives = diveDays.withIndex().associate { (index, day) ->
            "dive/${away(day)}#$index.json" to """{"start_date": "${away(day)}", "gear": {"items": ["@reg"]}}"""
        }
        val set = LogbookReader.read(
            MemoryFileStore(
                dives + ("gear.json" to """{"reg": {"name": "Reg", "maintenances": {"k1": {"type": "service",
                    "date": "${away(-daysAgo)}", "valid_for_dives": $limit$until}}}}"""),
            ),
            Types.ALL,
        )
        return ((set["reg"]!!.keyed<OwnedItem>("maintenances") as Result.Usable).value.getValue("k1") as Element.Usable).value
    }

    @Test
    fun `dives left are the limit less the dives since the work, and not those still to come`() {
        val work = counted(100, 30, -40, -30, -10, -1, 5)
        assertEquals(98, (work.read("dives_left") as Result.Usable).value, "one before, one on the day, one still to come")
        assertEquals(false, (work.read("expired") as Result.Usable).value)
    }

    @Test
    fun `a dive limit passed is expired, whatever the date says`() {
        val work = counted(1, 30, -10, -5, until = ""","valid_until": "${away(300)}"""")
        assertEquals(-1, (work.read("dives_left") as Result.Usable).value)
        assertEquals(true, (work.read("expired") as Result.Usable).value)
    }

    @Test
    fun `a dive limit alone sets a clock`() {
        val work = counted(50, 30)
        assertEquals(listOf(work), standingMaintenances((work as OwnedItem).parent))
        assertEquals(Result.Absent, work.read("days_left"))
    }
}
