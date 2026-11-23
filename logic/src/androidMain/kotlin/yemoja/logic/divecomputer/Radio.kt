package yemoja.logic.divecomputer

/*
 * Whether Bluetooth is there to be listened on, which on Android the app asks before a download.
 *
 * See ../../../../../../divecomputer.md.
 */

/** Never said from here: the phone's front end asks, and offers to switch it on. `AND-2`. */
internal actual fun bluetoothOff(): Boolean = false
