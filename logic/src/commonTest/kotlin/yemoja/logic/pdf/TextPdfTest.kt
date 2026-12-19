package yemoja.logic.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Lines of text written as a PDF.
 *
 * See ../../../../../../doc.md — the layer's own document is logic/doc.md.
 */

class TextPdfTest {

    private val short = TextPdf.write(
        listOf(TextPdf.Line("Packing list", TextPdf.Style.TITLE), TextPdf.Line("Wing")),
    )

    @Test
    fun `a document opens as a PDF and ends as one`() {
        assertTrue(short.startsWith("%PDF-1.4\n"), short.take(20))
        assertTrue(short.endsWith("%%EOF\n"), short.takeLast(20))
    }

    @Test
    fun `every character of the file is ASCII, so it is written as text`() {
        val accented = TextPdf.write(listOf(TextPdf.Line("Combinaison étanche, 2 × 2 kg")))
        assertTrue(accented.all { it.code < 128 }, "a character past 127 was written as itself")
    }

    @Test
    fun `the cross reference table points at each object where it begins`() {
        val table = short.substringAfter("xref\n").substringBefore("trailer")
        val offsets = table.lines().drop(2).filter { it.isNotBlank() }.map { it.take(10).toInt() }
        for ((index, offset) in offsets.withIndex()) {
            val number = index + 1
            assertTrue(short.startsWith("$number 0 obj", offset), "object $number is not at $offset")
        }
        val start = short.substringAfter("startxref\n").substringBefore("\n").toInt()
        assertTrue(short.startsWith("xref", start), "startxref should point at the table")
    }

    @Test
    fun `a stream's length is the length of what it holds`() {
        val stream = Regex("<< /Length (\\d+) >>\nstream\n").find(short)!!
        val length = stream.groupValues[1].toInt()
        val body = short.substring(stream.range.last + 1)
        assertTrue(body.startsWith("\nendstream", length), "the stream should end at its length")
    }

    @Test
    fun `brackets and backslashes are escaped, and a letter past ASCII is written in octal`() {
        assertEquals("\\(a\\) \\\\", TextPdf.escaped("(a) \\"))
        assertEquals("\\351t\\351", TextPdf.escaped("été"))
        assertEquals("\\327 \\200", TextPdf.escaped("× €"))
    }

    @Test
    fun `a character the fonts cannot set prints as a question mark`() {
        assertEquals("??", TextPdf.escaped("Ωж"))
    }

    @Test
    fun `lines run onto a second page when the first is full`() {
        val many = TextPdf.write((1..120).map { TextPdf.Line("Item $it", ticked = true) })
        assertTrue("/Count 3" in many || "/Count 2" in many, many.substringAfter("/Pages").take(60))
        assertTrue("(Item 120)" in many)
    }

    @Test
    fun `a long line is broken at spaces, and a word too long for a line is cut`() {
        val broken = TextPdf.wrapped("one two three four", TextPdf.Style.BODY, 70.0)
        assertTrue(broken.size > 1, "should have wrapped: $broken")
        assertEquals("one two three four", broken.joinToString(" "))
        val cut = TextPdf.wrapped("x".repeat(40), TextPdf.Style.BODY, 70.0)
        assertEquals("x".repeat(40), cut.joinToString(""))
    }
}
