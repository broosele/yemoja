package yemoja.logic.divecomputer

import kotlin.test.Test

/*
 * Asking the machine whether its Bluetooth is on. See ../../../../../../divecomputer.md.
 */
class RadioTest {

    @Test
    fun `the machine is asked without anything being thrown, whatever it answers`() {
        // What it answers is this machine's own business; that asking is safe is the code's.
        println("bluetooth off here: ${bluetoothOff()}")
    }
}
