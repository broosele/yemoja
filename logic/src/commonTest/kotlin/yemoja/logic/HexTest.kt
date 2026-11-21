package yemoja.logic

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

/*
 * Bytes as hexadecimal text and back. See ../../../../../doc.md — `DATA-90`, `LOGIC-24`.
 */
class HexTest {

    @Test
    fun `bytes go to text and back`() {
        val bytes = byteArrayOf(0, 1, 15, 16, -1)
        assertContentEquals(bytes, bytesOf(hexOf(bytes)))
        assertContentEquals(byteArrayOf(-85, -51), bytesOf("ABcd"), "either case is read")
    }

    @Test
    fun `what is not hexadecimal throughout spells no bytes`() {
        assertNull(bytesOf(null))
        assertNull(bytesOf(""))
        assertNull(bytesOf("abc"), "half a byte")
        assertNull(bytesOf("zz"))
        assertNull(bytesOf("-1-1"), "a sign is not a digit")
        assertNull(bytesOf("+f"))
    }
}
