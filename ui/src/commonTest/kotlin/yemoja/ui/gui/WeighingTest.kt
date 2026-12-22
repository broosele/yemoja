package yemoja.ui.gui

import yemoja.data.ItemSet
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/*
 * The Buoyancy form of the Calculations tab. `GUI-69`.
 */
class WeighingTest {

    private val book: ItemSet = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "gear.json" to """{
                    "suit": {"name": "Wetsuit", "category": "exposure suit", "buoyancy": {"mass": 2.0, "displaced_volume": 8.0}},
                    "hood": {"name": "Hood", "category": "exposure suit", "buoyancy": {"mass": 0.3}}
                }""",
                "gear_set.json" to """{"warm": {"name": "Warm", "items": ["@suit", "@hood"]}}""",
            ),
        ),
        Types.ALL,
    )

    private fun asked(
        ids: List<String> = listOf("warm"),
        water: String = "fresh",
        mass: String = "80",
        float: String = "0",
        end: String = "50",
    ): WeighAnswer = weighingAsked(book, ids, water, mass, float, end)

    private fun lines(answer: WeighAnswer): Map<String, String> =
        assertIs<WeighAnswer.Lines>(answer).lines.associate { it.label to it.text }

    @Test
    fun `the lead comes first, then what each part does, then what was left out`() {
        val answer = assertIs<WeighAnswer.Lines>(asked())
        assertEquals(listOf("Lead", "Body", "Gear", "Gas", "Excluding"), answer.lines.map { it.label })
        val said = lines(answer)
        assertEquals("6.6 kg to add", said["Lead"], "a suit floating by 6 kg in fresh water")
        assertEquals("neutral", said["Body"])
        assertEquals("floats 6 kg", said["Gear"])
        assertEquals("Hood", said["Excluding"])
    }

    @Test
    fun `a user who sinks with too much lead is told how much too much`() {
        assertEquals("4.4 kg too much", lines(asked(float = "-10"))["Lead"])
        assertEquals("sinks 10 kg", lines(asked(float = "-10"))["Body"])
    }

    @Test
    fun `no set ticked weighs the body alone`() {
        val said = lines(asked(ids = emptyList(), float = "2"))
        assertEquals("2.2 kg to add", said["Lead"])
        assertTrue("Excluding" !in said)
    }

    @Test
    fun `salt water needs more lead than fresh`() {
        val salt = lines(asked(ids = emptyList(), water = "salt", float = "2"))
        assertEquals("floats 4.5 kg", salt["Body"], "82 L of body in water of 1030 kg/m³")
        assertEquals("4.9 kg to add", salt["Lead"])
    }

    @Test
    fun `an empty box waits and a bad one says why`() {
        assertEquals(WeighAnswer.Waiting, asked(mass = ""))
        assertEquals(
            WeighAnswer.Wrong("Body weight should be more than 0 kg, not 0"),
            asked(mass = "0"),
        )
        assertEquals(
            WeighAnswer.Wrong("Floats in fresh water should be a number, not \"lots\""),
            asked(float = "lots"),
        )
        assertEquals(WeighAnswer.Wrong("End pressure should be 0 to 340 bar, not 400"), asked(end = "400"))
    }
}
