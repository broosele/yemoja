package yemoja.logic

import kotlin.test.Test
import kotlin.test.assertTrue

class DistanceTest {

    @Test
    fun `a degree of latitude is about a hundred and eleven kilometres`() {
        val metres = metresApart(10.0, 20.0, 11.0, 20.0)
        assertTrue(metres in 111_000.0..111_500.0, "should be about 111 km, but was $metres m")
    }

    @Test
    fun `two places either side of the date line are near each other`() {
        val metres = metresApart(-16.8, 179.999, -16.8, -179.999)
        assertTrue(metres < 300.0, "should be about 210 m, but was $metres m")
    }
}
