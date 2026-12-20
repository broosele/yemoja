package yemoja.logic.uddf

import yemoja.data.Result
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * What an export writes, read back. See ../../../../../../uddf.md.
 *
 * The fixture's own round trip is in jvmTest, since it reads the fixture from disk. These are the
 * cases a fixture does not happen to hold.
 */
class WrittenTest {

    private fun exported(vararg files: Pair<String, String>): String =
        Uddf.write(LogbookReader.read(MemoryFileStore(mapOf(*files)), Types.ALL)).text

    private val tripped = arrayOf(
        "dive_trip.json" to """{"provence": {"name": "Provence", "start_date": "2025-05-29", "end_date": "2025-06-01"}}""",
        "dive/2025-05-30#0.json" to """{"dive_trip": "@provence", "start_date": "2025-05-30", "start_time": "10:00:00"}""",
    )

    @Test
    fun `a trip's dates are written as the two attributes another program reads`() {
        val text = exported(*tripped)
        assertTrue("""<dateoftrip startdate="2025-05-29" enddate="2025-06-01"/>""" in text, text)
        val trip = Uddf.read(text).allOf(Types.DIVE_TRIP).single()
        assertEquals("2025-05-29", (trip.read("start_date") as Result.Usable).value.toString())
        assertEquals("2025-06-01", (trip.read("end_date") as Result.Usable).value.toString())
    }

    @Test
    fun `a blank line in a remark comes back as one`() {
        val text = exported(
            "dive/2025-05-30#0.json" to
                """{"start_date": "2025-05-30", "start_time": "10:00:00", "remarks": "Cold.\n\nAnd grey."}""",
        )
        val dive = Uddf.read(text).allOf(Types.DIVE).single()
        assertEquals("Cold.\n\nAnd grey.", (dive.single<String>("remarks") as Result.Usable).value)
    }

    @Test
    fun `alarms raised together go out as an element each and come back joined`() {
        val text = exported(
            "dive/2025-05-30#0.json" to """{"primary_profile": "*p1", "profiles": {"p1": {
                "start_date": "2025-05-30", "start_time": "10:00:00",
                "depth": [[0, 0], [300, 20.0], [600, 0]], "alarms": [[300, "ascent, link"]]}}}""",
        )
        assertTrue("<alarm>ascent</alarm>" in text && "<alarm>link</alarm>" in text, text)
        val dive = Uddf.read(text).allOf(Types.DIVE).single()
        val profiles = (dive.keyed<yemoja.data.OwnedItem>("profiles") as Result.Usable).value
        val profile = (profiles.values.first() as yemoja.data.Element.Usable).value
        val alarms = (profile.series<String>("alarms") as Result.Usable).value
        assertEquals("ascent, link", (alarms.valueAt(0) as yemoja.data.Element.Usable).value)
    }

    @Test
    fun `CNS goes out as a fraction and comes back as the percentage it was`() {
        val text = exported(
            "dive/2025-05-30#0.json" to """{"primary_profile": "*p1", "profiles": {"p1": {
                "start_date": "2025-05-30", "start_time": "10:00:00",
                "depth": [[0, 0], [300, 20.0], [600, 0]], "cns": [[0, 0], [300, 12.5], [600, 65]]}}}""",
        )
        assertTrue("<cns>0.65</cns>" in text && "<cns>0.125</cns>" in text, text)
        val dive = Uddf.read(text).allOf(Types.DIVE).single()
        val profiles = (dive.keyed<yemoja.data.OwnedItem>("profiles") as Result.Usable).value
        val profile = (profiles.values.first() as yemoja.data.Element.Usable).value
        val series = (profile.series<Double>("cns") as Result.Usable).value
        val back = (0..<series.size).map { (series.valueAt(it) as yemoja.data.Element.Usable).value as Double }
        assertEquals(listOf(0.0, 12.5, 65.0), back.map { kotlin.math.round(it * 1e6) / 1e6 })
    }

    @Test
    fun `a CNS clock past one and a half times the limit comes back from our own export, to the hundredth`() {
        val text = exported(
            "dive/2025-05-30#0.json" to """{"primary_profile": "*p1", "profiles": {"p1": {
                "start_date": "2025-05-30", "start_time": "10:00:00",
                "depth": [[0, 0], [300, 60.0], [600, 0]], "cns": [[0, 12.34], [300, 160], [600, 170]]}}}""",
        )
        assertTrue("<cns>0.1234</cns>" in text && "<cns>1.6</cns>" in text, text)
        val dive = Uddf.read(text).allOf(Types.DIVE).single()
        val profiles = (dive.keyed<yemoja.data.OwnedItem>("profiles") as Result.Usable).value
        val profile = (profiles.values.first() as yemoja.data.Element.Usable).value
        val series = (profile.series<Double>("cns") as Result.Usable).value
        val back = (0..<series.size).map { (series.valueAt(it) as yemoja.data.Element.Usable).value as Double }
        assertEquals(listOf(12.34, 160.0, 170.0), back.map { kotlin.math.round(it * 1e6) / 1e6 })
    }
}
