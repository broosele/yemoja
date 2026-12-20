package yemoja.logic.divecomputer

import yemoja.data.Date
import yemoja.data.Time

/*
 * What a dive computer hands over, and the door it hands it through.
 *
 * See ../../../../../../doc.md — the field-by-field mapping is logic/divecomputer.md, and
 * `LOGIC-2` is where this boundary comes from.
 */

/**
 * Recording is one dive as a device reports it, before any of it is a dive.
 *
 * **The port's whole vocabulary.** Reaching a device needs a native library and platform
 * Bluetooth, which the logic layer should not have, so what crosses the boundary is this: a set
 * of readings about the dive as a whole and a walk of what was recorded through it. That is what
 * a dive computer *is*, rather than what one library calls it, so the mapping above it is written
 * once and the half below it is only *get the bytes off the device*. The exception is two
 * translations that must be made in the library's own words. `LOGIC-2`.
 *
 * Values are in the model's default units: metres, bar, degrees Celsius, litres and seconds.
 * Converting into them is the implementation's, so that no arithmetic is written three times.
 *
 * A field nobody reported is absent, and absent is not zero. A computer that does not measure
 * gas says nothing about pressure rather than saying none.
 *
 * Immutable, and a data class so that a reading can be varied without writing the rest out again.
 */
data class Recording(
    /** The device by name, which is what a `profile` is filed under. */
    val computer: String? = null,
    /**
     * The device's serial, or absent where the device did not say.
     *
     * Written to the profile, which names its computer through it: the gear item carrying the
     * same serial. As the library gives it, a decimal number; what a maker prints is matched
     * either way. `LOGIC-23`.
     */
    val serial: String? = null,
    /**
     * What the device knows this recording by, as hexadecimal. One per stretch, in order.
     *
     * Handed back to the device before a later download, which then reports only what came
     * after it. `DATA-90` keeps it on the profile, being a fact about the recording rather than
     * a bookmark of the application's.
     *
     * A device reports one. More than one says the recording is a dive the device cut into
     * stretches and this application put back together, and the last is the one a later
     * download hands back. `LOGIC-25`.
     */
    val fingerprints: List<String> = emptyList(),
    val began: Date? = null,
    val at: Time? = null,
    /** Seconds east of UTC, or absent where the device reports no zone. `LOGIC-32`. */
    val offset: Int? = null,
    /** Seconds. Written as an override: a computer's own figure beats its recording. `LOGIC-19`. */
    val duration: Double? = null,
    val maxDepth: Double? = null,
    val averageDepth: Double? = null,
    val water: Water? = null,
    val atmospheric: Double? = null,
    /** The coldest water, which is a dive's bottom temperature here. */
    val coldest: Double? = null,
    /** The water at the surface, which is not the air and does not pretend to be. `LOGIC-19`. */
    val surface: Double? = null,
    val model: DecoModel? = null,
    val gases: List<GasSource> = emptyList(),
    val samples: List<Sample> = emptyList(),
    /**
     * Where the dive was made, as the device reported it, or absent where it reported none.
     *
     * The first fix of the dive and no track: a device that reports one reports it on the first
     * sample, and a second at the end where it reports two. It is not a dive's field and never
     * becomes one — a dive has no position, only a site does — so this is carried to be asked
     * about rather than to be written. `LOGIC-18`.
     */
    val position: Position? = null,
) {

    /** Position is where a device says a dive was, in degrees, and how high the water was. */
    data class Position(
        val latitude: Double,
        val longitude: Double,
        /** Metres above sea level, which is a site's `elevation`. Absent where unreported. */
        val altitude: Double? = null,
    )


    /** Water is the salinity a computer was set to: a type, and the density it turned pressure by. */
    data class Water(val type: String? = null, val density: Double? = null)

    /** DecoModel is what the computer worked its stops out with, kept as metadata about the stops. */
    data class DecoModel(
        val name: String? = null,
        val conservatism: Int? = null,
        val gradientFactorLow: Double? = null,
        val gradientFactorHigh: Double? = null,
    )

    /**
     * GasSource is one gas the dive was made on, and the cylinder it came out of.
     *
     * Two arrays there — mixes and tanks, the second indexing into the first — and one collection
     * here, because a gas and the cylinder it came from are one thing. A mix breathed without a
     * tank is still a source. `LOGIC-12`.
     */
    data class GasSource(
        /** As divers write one: `air`, `EAN32`, `Tx18/45`. */
        val gas: String? = null,
        val volume: Double? = null,
        val startPressure: Double? = null,
        val endPressure: Double? = null,
        /** `sidemount` and nothing else, that being the only usage this model has a word for. */
        val configuration: String? = null,
    )

    /**
     * Sample is what was read at one instant, which is a point of every series it has a value for.
     *
     * Theirs is one list carrying whatever was measured; ours is a series per quantity with its
     * own times. So a sample contributes to the series it answers for and to no others.
     */
    data class Sample(
        /** Seconds from the start of the recording, which is what a file holds. `DATA-58`. */
        val at: Int,
        val depth: Double? = null,
        val temperature: Double? = null,
        /** By which gas source, as an index into [Recording.gases]. */
        val pressures: Map<Int, Double> = emptyMap(),
        /** The gas switched to, as an index into [Recording.gases]. */
        val gas: Int? = null,
        /** The depth of a stop that must be made, which is not a safety stop. `LOGIC-13`. */
        val decostop: Double? = null,
        val noDecoTime: Double? = null,
        val cns: Double? = null,
        /** Five of the twenty-six a device reports, and beginnings only. `LOGIC-16`. */
        val alarms: List<String> = emptyList(),
    )
}

/**
 * DiveComputer is one device, as much of one as this layer knows about.
 *
 * A download takes minutes, so what is read comes back as a sequence: an implementation *may*
 * hand dives over one at a time, and a caller *may* stop walking. Neither is promised. The JVM's
 * reads everything before it answers. What says how far it has got, and gives it up, is the
 * session's. `GUI-52`.
 */
interface DiveComputer {

    /** What to call it where a list of devices shows it, which may say how it is connected. */
    val name: String

    /**
     * The make and model alone, which is what a downloaded profile is filed under.
     *
     * [name] where a device has nothing more to say. A logbook's recordings are found again by
     * this, so a name carrying *over Bluetooth* or a serial port never matched one. `LOGIC-23`.
     */
    val model: String get() = name

    /**
     * Every dive it holds, oldest first, read as the sequence is walked.
     *
     * [session] answers what the download asks while it runs: where to stop, and the codes a
     * device that guards itself wants. Asked rather than told because each answer needs
     * something the device says only once opened. `DATA-90`, `LOGIC-23`, `LOGIC-24`.
     */
    fun recordings(session: Session = Session.NONE): Sequence<Recording>
}

/**
 * Session is what a download asks of the logbook while it runs.
 *
 * Where to stop needs the device's serial, which it says only once opened, and a code needs to
 * be typed while the device is showing it. So a download is handed something to ask rather than
 * the answers. Every answer has a default that means *nothing*, and a download given nothing
 * transfers everything and types no code.
 */
interface Session {

    /**
     * The fingerprint of the last dive already held, or absent where none is.
     *
     * [serial] is the device's, once it has said it, or absent where it never does. The device is
     * told where to stop and reports only what came after, so a second download transfers
     * nothing it has given before. `DATA-90`. The serial is what says whose chain this is.
     * `LOGIC-23`.
     */
    fun resume(serial: String?): String? = null

    /** The access code kept for the device advertising as [name], or absent where none is. */
    fun accessCode(name: String): ByteArray? = null

    /** The code the device called [name] is showing, as the user types it, or absent. */
    fun pin(name: String): String? = null

    /** An access code the device called [name] handed over, to be kept for next time. */
    fun keep(name: String, accessCode: ByteArray) {}

    /**
     * How far the transfer has got: [done] of [total], counted as the device counts.
     *
     * Bytes, for every device the library reads. [total] is zero where the device does not say.
     */
    fun progress(done: Long, total: Long) {}

    /**
     * Told why the read broke off, where it did after some dives had arrived. Those dives are
     * still handed over, a link that drops keeping what it got, as divecomputer.md records; a read
     * that got none fails instead.
     */
    fun stopped(reason: String) {}

    /**
     * Whether the user has given the download up.
     *
     * Asked from the thread doing the reading, between one block and the next, so it may be set
     * from any other. A download given up hands back nothing, not what had arrived so far.
     */
    val cancelled: Boolean get() = false

    companion object {
        /** A session that answers nothing. */
        val NONE: Session = object : Session {}
    }
}

/**
 * Devices is what can be reached, which only a platform can answer.
 *
 * The one thing implemented per target. Everything above it is written once.
 */
interface Devices {

    /** Every dive computer this machine can reach now. */
    fun found(): List<DiveComputer>

    /**
     * Whether a dive computer can be read here at all, whatever is within reach.
     *
     * False where what does the reading is not on this machine. That is a different thing from
     * finding nothing, and wants a different word said to the user: one is a computer to switch
     * on and the other is a library to install. `LOGIC-28`.
     *
     * True unless something says otherwise, because anything that can list dive computers can
     * read them. Only an implementation leaning on a library that may be absent cannot.
     */
    val readable: Boolean get() = true

    /**
     * Whether Bluetooth is known to be off here, so that nothing advertising could have been heard.
     *
     * A third thing finding nothing can mean, beside a computer that is off and a library that is
     * missing, and with a remedy of its own. False where nobody can say. `LOGIC-28`.
     */
    val unheard: Boolean get() = false
}
