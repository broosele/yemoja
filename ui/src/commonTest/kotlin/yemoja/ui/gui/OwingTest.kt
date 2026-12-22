package yemoja.ui.gui

import yemoja.data.Date
import yemoja.data.ReferenceableItem
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * What the logbook owes. See ../../../../../../gui/doc.md — `GUI-34`.
 */
private val TODAY = Date(2026, 9, 15)

private fun set(vararg files: Pair<String, String>) =
    LogbookReader.read(MemoryFileStore(mapOf(*files)), Types.ALL)

/** A gear item owing one piece of work, due on [until]. */
private fun owing(until: String, type: String = "service", generic: String = "") = set(
    "gear.json" to """{"wing": {"name": "Wing blue", "category": "bcd"$generic,
        "maintenances": {"m1": {"type": "$type", "date": "2025-09-15",
        "valid_until": "$until"}}}}""",
)

class OwedGearTest {

    @Test
    fun `work falling due within the month is owed, and what is further off is not`() {
        assertEquals(1, owedIn(owing("2026-10-01"), null, TODAY).size)
        assertTrue(owedIn(owing("2026-11-01"), null, TODAY).isEmpty(), "six weeks off")
    }

    @Test
    fun `work due soon reads as due and work past its day reads as overdue`() {
        val soon = owedIn(owing("2026-09-27"), null, TODAY).single()
        assertFalse(soon.lapsed)
        assertEquals("Wing blue: service due in 12 days.", soon.said)
        val gone = owedIn(owing("2026-08-01"), null, TODAY).single()
        assertTrue(gone.lapsed)
        assertEquals("Wing blue: service 6 weeks overdue.", gone.said)
    }

    @Test
    fun `what lapsed long ago is still owed, however long ago it was`() {
        // A cylinder two years out of test is more of a problem than one due next week.
        val held = owedIn(owing("2021-01-01"), null, TODAY).single()
        assertTrue(held.lapsed)
        assertTrue("5 years" in held.said, held.said)
    }

    /** A regulator serviced a year ago for [limit] dives, taken on [dives] dives since. Against the real today, as `dives_left` is. */
    private fun serviced(limit: Int, dives: Int, until: String = ""): yemoja.data.ItemSet {
        val now = yemoja.logic.today()
        val made = (1..dives).associate { day ->
            val on = Date.ofEpochDay(now.epochDay - day)
            "dive/$on#0.json" to """{"start_date": "$on", "gear": {"items": ["@reg"]}}"""
        }
        return set(
            *(made.entries.map { it.key to it.value } + ("gear.json" to """{"reg": {"name": "Regulator",
                "maintenances": {"m1": {"type": "service", "date": "${Date.ofEpochDay(now.epochDay - 365)}",
                "valid_for_dives": $limit$until}}}}""")).toTypedArray(),
        )
    }

    @Test
    fun `work counted in dives is warned of ten dives ahead`() {
        val now = yemoja.logic.today()
        assertTrue(owedIn(serviced(100, 89), null, now).isEmpty(), "eleven left")
        val near = owedIn(serviced(100, 93), null, now).single()
        assertEquals("Regulator: service due in 7 dives.", near.said)
        assertTrue(!near.lapsed)
        val gone = owedIn(serviced(5, 8), null, now).single()
        assertEquals("Regulator: service 3 dives overdue.", gone.said)
        assertTrue(gone.lapsed)
    }

    @Test
    fun `a date and a dive count both near are both said`() {
        val now = yemoja.logic.today()
        val until = ""","valid_until": "${Date.ofEpochDay(now.epochDay + 3)}""""
        assertEquals("Regulator: service due in 3 days or in 1 dive.", owedIn(serviced(10, 9, until), null, now).single().said)
    }

    @Test
    fun `a warning knows what it is about`() {
        assertEquals("wing", owedIn(owing("2026-10-01"), null, TODAY).single().about)
    }

    @Test
    fun `what falls due is what the work sets the clock for, where it says`() {
        val held = set(
            "gear.json" to """{"tank": {"name": "Twelve", "category": "cylinder",
                "maintenances": {"m1": {"type": "repair", "date": "2026-09-01",
                "valid_until": "2026-09-20", "follow_up_type": "visual inspection"}}}}""",
        )
        assertEquals(
            "Twelve: visual inspection due in 5 days.",
            owedIn(held, null, TODAY).single().said,
            "a repair is something that happened, not something owed",
        )
    }

    @Test
    fun `work done again replaces the time before, which owes nothing any more`() {
        // Warning about both put the item on the home screen twice, once for work already redone.
        val held = set(
            "gear.json" to """{"reg": {"name": "Regulator", "category": "regulator",
                "maintenances": {
                "k1": {"type": "visual inspection", "date": "2024-09-01",
                       "valid_until": "2025-09-01"},
                "k2": {"type": "visual inspection", "date": "2025-09-20",
                       "valid_until": "2026-09-20"}}}}""",
        )
        assertEquals(
            listOf("Regulator: visual inspection due in 5 days."),
            owedIn(held, null, TODAY).map { it.said },
        )
    }

    @Test
    fun `the latest is by the day the work was done, whatever it set the clock to`() {
        val held = set(
            "gear.json" to """{"reg": {"name": "Regulator", "category": "regulator",
                "maintenances": {
                "k1": {"type": "service", "date": "2025-01-01", "valid_until": "2027-01-01"},
                "k2": {"type": "repair", "date": "2026-06-01", "valid_until": "2026-09-20",
                       "follow_up_type": "service"}}}}""",
        )
        assertEquals(
            listOf("Regulator: service due in 5 days."),
            owedIn(held, null, TODAY).map { it.said },
            "the repair came later and set the service for sooner",
        )
    }

    @Test
    fun `one thing done does not answer for another owed beside it`() {
        // A pressure test done does not make the inspection look current.
        val held = set(
            "gear.json" to """{"tank": {"name": "Twelve", "category": "cylinder",
                "maintenances": {
                "k1": {"type": "visual inspection", "date": "2025-08-01",
                       "valid_until": "2026-08-01"},
                "k2": {"type": "pressure test", "date": "2026-09-01",
                       "valid_until": "2031-09-01"}}}}""",
        )
        assertEquals(
            listOf("Twelve: visual inspection 6 weeks overdue."),
            owedIn(held, null, TODAY).map { it.said },
        )
    }

    @Test
    fun `a generic item owes nothing, describing a kind rather than one that is owned`() {
        assertTrue(owedIn(owing("2026-09-20", generic = """, "generic": true"""), null, TODAY)
            .isEmpty())
    }

    @Test
    fun `an entry with no date owes nothing and starts no clock`() {
        val held = set(
            "gear.json" to """{"wing": {"name": "Wing blue", "category": "bcd",
                "maintenances": {"m1": {"type": "cleaning", "date": "2026-09-14"}}}}""",
        )
        assertTrue(owedIn(held, null, TODAY).isEmpty())
    }
}

class OwedPersonTest {

    private fun person(medical: String = "", insurance: String = ""): Pair<yemoja.data.ItemSet,
        ReferenceableItem> {
        val held = set(
            "person.json" to """{"anna": {"first_name": "Anna", "last_name": "Devries"$medical
                $insurance}}""",
        )
        return held to (held["anna"] as ReferenceableItem)
    }

    @Test
    fun `a medical is taken to run a year from the check`() {
        val (held, anna) = person(""", "medical": {"last_medical_check": "2025-09-20"}""")
        val owed = owedIn(held, anna, TODAY).single()
        assertFalse(owed.lapsed)
        assertEquals("Your medical check is due in 5 days.", owed.said)
    }

    @Test
    fun `a medical a year and more past its check has fallen due`() {
        val (held, anna) = person(""", "medical": {"last_medical_check": "2024-06-11"}""")
        val owed = owedIn(held, anna, TODAY).single()
        assertTrue(owed.lapsed)
        assertTrue(owed.said.endsWith("overdue."), owed.said)
    }

    @Test
    fun `insurance runs out rather than falling overdue, a lapsed one having simply gone`() {
        val (held, anna) = person(
            insurance = """, "insurance": {"name": "DAN Silver", "start_date": "2024-10-01",
                "end_date": "2026-09-01"}""",
        )
        assertEquals(
            "Your insurance (DAN Silver) ran out 2 weeks ago.",
            owedIn(held, anna, TODAY).single().said,
        )
    }

    @Test
    fun `the twenty-ninth of February falls due on the twenty-eighth`() {
        assertEquals(Date(2025, 2, 28), yearAfter(Date(2024, 2, 29)))
        assertEquals(Date(2026, 6, 11), yearAfter(Date(2025, 6, 11)))
    }

    @Test
    fun `insurance running out is owed, and its name is said`() {
        val (held, anna) = person(
            insurance = """, "insurance": {"name": "DAN Silver", "start_date": "2025-10-01",
                "end_date": "2026-10-01"}""",
        )
        assertEquals(
            "Your insurance (DAN Silver) runs out in 2 weeks.",
            owedIn(held, anna, TODAY).single().said,
        )
    }

    @Test
    fun `nobody else's medical is the reader's business`() {
        val (held, _) = person(""", "medical": {"last_medical_check": "2020-01-01"}""")
        assertTrue(owedIn(held, null, TODAY).isEmpty(), "with no user named, nothing is owed")
    }

    @Test
    fun `the most pressing comes first, whatever kind of thing it is`() {
        val held = set(
            "gear.json" to """{"wing": {"name": "Wing blue", "category": "bcd",
                "maintenances": {"m1": {"type": "service", "valid_until": "2026-09-25"}}}}""",
            "person.json" to """{"anna": {"first_name": "Anna", "last_name": "Devries",
                "medical": {"last_medical_check": "2025-01-01"}}}""",
        )
        val owed = owedIn(held, held["anna"] as ReferenceableItem, TODAY)
        assertEquals(2, owed.size)
        assertTrue(owed.first().lapsed, "the medical went months ago")
        assertTrue(owed.first().said.startsWith("Your medical"), owed.first().said)
    }
}
