package yemoja.logic.divecomputer

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

/*
 * Whether the desktop's Bluetooth is there to be listened on.
 *
 * See ../../../../../../divecomputer.md.
 */

/**
 * Whether this machine has no Bluetooth radio switched on.
 *
 * **Windows alone answers.** It lists the radios that are on, so none listed is Bluetooth switched
 * off or a machine that has none, which read the same to somebody waiting for a dive computer to
 * be found. Anywhere else the answer is no, which is to say nothing is known: a scan there that
 * hears nothing is reported as it always was.
 *
 * Any failure to ask is no as well. Saying Bluetooth is off where it is on would send a reader to
 * switch on what is already on.
 */
internal actual fun bluetoothOff(): Boolean {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return false
    return try {
        val radios = Native.load("BluetoothApis", Radios::class.java)
        val asked = FindRadio()
        asked.size = asked.size()
        val radio = PointerByReference()
        val finding = radios.BluetoothFindFirstRadio(asked, radio) ?: return true
        radios.BluetoothFindRadioClose(finding)
        radio.value?.let { Native.load("kernel32", Handles::class.java).CloseHandle(it) }
        false
    } catch (unasked: Throwable) {
        false
    }
}

/** The two calls of Windows' Bluetooth library that list its radios. The names are Windows' own. */
@Suppress("FunctionName")
private interface Radios : StdCallLibrary {

    fun BluetoothFindFirstRadio(asked: FindRadio, radio: PointerByReference): Pointer?

    fun BluetoothFindRadioClose(finding: Pointer): Boolean
}

@Suppress("FunctionName")
private interface Handles : StdCallLibrary {

    fun CloseHandle(handle: Pointer): Boolean
}

/** `BLUETOOTH_FIND_RADIO_PARAMS`, which holds its own size and nothing else. */
@Structure.FieldOrder("size")
internal class FindRadio : Structure() {
    @JvmField
    var size: Int = 0
}
