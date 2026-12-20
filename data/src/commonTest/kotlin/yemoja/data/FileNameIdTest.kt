package yemoja.data

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FileNameIdTest {

    @Test
    fun `an id that is a lowercase file name passes`() {
        for (id in listOf("anna", "generic_0.5_kg_lead_weight", "2026-06-21#0", "blue_hole#12", "a")) {
            assertNull(ItemSet.fileNameRefusal(id), id)
        }
    }

    @Test
    fun `an id that would make a bad file name is refused`() {
        val refused = listOf(
            "Anna", "../x", "a/b", ".hidden", "trailing.", "_edge", "nul", "com1#2", "café",
            "anna#", "anna#x", "#3", "a".repeat(ItemSet.LONGEST_ID + 1),
        )
        for (id in refused) assertNotNull(ItemSet.fileNameRefusal(id), id)
    }
}
