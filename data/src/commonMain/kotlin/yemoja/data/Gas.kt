package yemoja.data

import kotlin.math.roundToInt

/**
 * Gas is a breathing mix, held as the parts of it that matter to decompression: oxygen and
 * helium, with nitrogen making up the rest.
 *
 * A value, not a label. `DATA-55`. `EAN32` is how a diver writes it and what [toString] gives back.
 * What is kept is the quantity, so a mix converts to and from any format that states its fractions.
 *
 * Held in **whole percentages**, because that is what our own format writes. Anything finer could
 * not be saved. A mix holding tenths would change on its first write, and [toString] would no
 * longer name one mix only. Integers also compare exactly, which fractions do not.
 *
 * Immutable.
 */
data class Gas(val percentO2: Int, val percentHe: Int) {

    init {
        require(percentO2 in 0..100) { "oxygen should be 0 to 100%, but was $percentO2%" }
        require(percentHe in 0..100) { "helium should be 0 to 100%, but was $percentHe%" }
        require(percentO2 + percentHe <= 100) {
            "oxygen and helium together should be at most 100%," +
                " but were ${percentO2 + percentHe}%"
        }
    }

    /** From fractions, as interchange formats state a mix. Rounded to whole percentages. */
    constructor(fractionO2: Double, fractionHe: Double) :
            this((fractionO2 * 100).roundToInt(), (fractionHe * 100).roundToInt())

    val fractionO2: Double get() = percentO2.toDouble() / 100

    val fractionHe: Double get() = percentHe.toDouble() / 100

    /** What is left when oxygen and helium are taken out. */
    val fractionN2: Double get() = percentN2.toDouble() / 100

    val percentN2: Int get() = 100 - percentO2 - percentHe

    /** As divers write it: `AIR`, `O2`, `EAN32`, `TMX18/35`. */
    override fun toString(): String = when {
        percentHe > 0 -> "TMX$percentO2/$percentHe"
        this == OXYGEN -> "O2"
        this == AIR -> "AIR"
        else -> "EAN$percentO2"
    }

    companion object {

        val AIR: Gas = Gas(21, 0)

        val OXYGEN: Gas = Gas(100, 0)

        // `[0-9]` and not `\d`, which on Android is every script's digits and on the desktop only
        // these, so one file read as a mix on a phone and as nothing on a computer.
        private val NITROX = Regex("""(?:EANX?|NX|NITROX)?([0-9]{1,3})%?""")
        private val TRIMIX = Regex("""(?:TMX|TX|TRIMIX)?([0-9]{1,3})/([0-9]{1,3})(?:/([0-9]{1,3}))?""")

        /**
         * Reads a mix as divers write it.
         *
         * Throws where the text is not one.
         *
         * The utility, not the parser: whatever reads a field catches this and answers
         * *unusable*.
         *
         * Deliberately forgiving, as `manual/data-format.md` promises: case and spaces are ignored,
         * and the marker before the numbers is optional wherever the numbers alone are unambiguous.
         * `EAN32`, `nx 32`, `32%` and `Nitrox32` are one mix; `TMX18/35`, `18/35` and `18/35/47`
         * are another.
         *
         * A bare `32` is refused: it could be a cylinder size. So is a mix naming a gas this model
         * does not hold. A three-part trimix must agree with itself.
         */
        fun parse(text: String): Gas {
            val written = text.filterNot { it.isWhitespace() }.uppercase()
            if (written == "AIR") return AIR
            if (written == "O2" || written == "OXYGEN") return OXYGEN

            TRIMIX.matchEntire(written)?.let { match ->
                val (oxygen, helium, nitrogen) = match.destructured
                val gas = mix(text, oxygen.toInt(), helium.toInt())
                if (nitrogen.isNotEmpty() && nitrogen.toInt() != gas.percentN2) {
                    throw ValueFormatException("$text: the nitrogen should be ${gas.percentN2} %")
                }
                return gas
            }
            // Bare digits fall through. No marker and no percent sign, so nothing says a
            // mix is meant.
            NITROX.matchEntire(written)?.let { match ->
                if (!written.all { it in '0'..'9' }) return mix(text, match.groupValues[1].toInt(), 0)
            }
            throw ValueFormatException("Gas should be a mix such as AIR, EAN32 or TMX18/45, not \"${text.trim()}\"")
        }

        /**
         * A mix from numbers that were written down, so numbers that cannot be one are a bad
         * value rather than a bad program.
         *
         * Only the constructor is caught. A fault anywhere else in [parse] stays a fault instead
         * of reaching a user as a misspelt mix.
         */
        private fun mix(text: String, percentO2: Int, percentHe: Int): Gas = try {
            Gas(percentO2, percentHe)
        } catch (impossible: IllegalArgumentException) {
            throw ValueFormatException("$text: ${impossible.message}")
        }
    }
}
