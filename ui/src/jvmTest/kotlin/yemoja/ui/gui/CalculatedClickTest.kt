package yemoja.ui.gui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Types
import yemoja.logic.Universe
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * A calculated value on a form, clicked to correct it. `GUI-63`.
 */
@OptIn(ExperimentalComposeUiApi::class)
class CalculatedClickTest {

    private fun clicks(correctable: Boolean): Int {
        val store = MemoryFileStore(mapOf("dive/d#0.json" to """{"profiles": {"p1": {"depth": [[0, 0], [600, 20]]}}}"""))
        val dive = Universe(LogbookReader.read(store, Types.ALL), null, store).logbook["d#0"]!!
        val field = dive.description["max_depth"]!!
        var clicked = 0
        val scene = ImageComposeScene(400, 60, Density(1f)) {
            MaterialTheme {
                Calculated(field, dive.read("max_depth"), dive, onCorrect = if (correctable) ({ clicked++ }) else null)
            }
        }
        try {
            var ms = 0L
            fun frame() { ms += 20; scene.render(ms * 1_000_000) }
            frame()
            val at = Offset(30f, 12f)
            scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = ms)
            frame()
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = ms, buttons = PointerButtons(isPrimaryPressed = true))
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = ms, buttons = PointerButtons())
            repeat(5) { frame() }
        } finally {
            scene.close()
        }
        return clicked
    }

    @Test
    fun `a click on a calculated value opens it for writing`() {
        assertEquals(1, clicks(correctable = true))
    }

    @Test
    fun `one nobody may write does not open`() {
        assertEquals(0, clicks(correctable = false))
    }
}
