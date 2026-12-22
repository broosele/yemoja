package yemoja.ui.gui

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import yemoja.data.BooleanDescription
import yemoja.data.Cardinality
import yemoja.data.DateDescription
import yemoja.data.Dimension
import yemoja.data.Element
import yemoja.data.FieldDescription
import yemoja.data.GasDescription
import yemoja.data.Item
import yemoja.data.ItemReader
import yemoja.data.ItemWriter
import yemoja.data.KeyReference
import yemoja.data.KeyReferenceDescription
import yemoja.data.MultilineTextDescription
import yemoja.data.NumberDescription
import yemoja.data.OwnedItem
import yemoja.data.OwnedItemDescription
import yemoja.data.Reference
import yemoja.data.ReferenceableItem
import yemoja.data.ReferenceDescription
import yemoja.data.Result
import yemoja.data.Role
import yemoja.data.Stored
import yemoja.data.TextDescription
import yemoja.data.TimeDescription
import yemoja.data.Units
import yemoja.data.WholeNumberDescription
import yemoja.logic.Change
import yemoja.logic.freeName
import kotlin.math.abs
import kotlin.math.roundToLong

/*
 * What an edit form holds and hands to the model: the draft of every field changed, and the
 * text each kind of field is edited as. Nothing here draws; the form in Form.kt does.
 *
 * Every value travels as the text a file would hold it as, which is what the model reads and
 * what the terminal front end already writes, so the two front ends cannot disagree about what
 * `12.3` or `@anna` means. A yes-or-no travels as itself, and a list as its entries.
 *
 * See ../../../../../../gui/doc.md — `GUI-29`.
 */

/** Slot is one field of one item in a form, the item by identity: an owned item has no id. */
internal class Slot(val item: Item, val field: String) {
    override fun equals(other: Any?): Boolean =
        other is Slot && other.item === item && other.field == field

    override fun hashCode(): Int = System.identityHashCode(item) * 31 + field.hashCode()
}

/**
 * Drafted is one field as changed in a form: what the form shows for it, and what the model is
 * given for it, which differ where the form's text is not the file's — a clock for a time.
 */
internal class Drafted(val shown: Any?, val given: Any?)

/**
 * Draft is what an edit form holds before it is saved: for each field changed, on the item or
 * on anything it owns, what it was changed to, an absent being a field cleared.
 *
 * Not immutable: the form writes into it as the user types, and reads from it to draw.
 */
internal class Draft {
    private val held: SnapshotStateMap<Slot, Drafted> = mutableStateMapOf()

    /**
     * Which tab of each keyed collection the form has open, by the type and the collection.
     *
     * Here rather than in the editor because adding or taking out an entry saves at once, and the
     * form is drawn afresh after every save: held in the editor, the tab went back to the first,
     * and the entry just added was not the one shown.
     */
    val tabs: SnapshotStateMap<String, Int> = mutableStateMapOf()

    /**
     * Which blocks of the form are unfolded, by the type and the block.
     *
     * A block is shut until it is opened, a line saying what it holds, so a form is the item's
     * own fields and a list of what else there is. Here for the reason [tabs] is. `GUI-57`.
     */
    val unfolded: SnapshotStateMap<String, Boolean> = mutableStateMapOf()

    /** The blocks this form began, which the item has none of until something is typed in. */
    private val begun: MutableList<Begun> = ArrayList()

    /** Begun is an owned item drawn for an item that has none: what it is, and whose it is. */
    private class Begun(val block: Item, val owner: Item, val name: String)

    /**
     * A block to draw the fields of [inset] into, which [owner] may not have yet.
     *
     * **Detached until something is typed.** The form offers an absent block's fields the same
     * way it offers a present one's, so a gear item with no buoyancy can be given a mass by
     * typing one; what it must not do is write an empty block into the logbook on the way past.
     * So the block lives here until Save, and lands only if it has anything in it. `GUI-29`.
     */
    fun begin(owner: Item, inset: OwnedItemDescription): Item {
        begun.firstOrNull { it.owner === owner && it.name == inset.name }?.let { return it.block }
        // Owned by [owner], as the block it stands for would be. A field worked out from the item
        // above it, a recording's bottom temperature on a dive, then reads here as it does on the
        // card, and a key reference inside finds what it names.
        val block = OwnedItem(inset.description, emptyMap(), owner)
        begun += Begun(block, owner, inset.name)
        return block
    }

    /** Every change held, as the item, the field and what it was changed to. */
    fun drafted(): List<Triple<Item, String, Any?>> =
        held.map { (slot, drafted) -> Triple(slot.item, slot.field, drafted.given) }

    /** The block this form began for [name] of [owner], or absent where it began none. */
    fun begunFor(owner: Item, name: String): Item? =
        begun.firstOrNull { it.owner === owner && it.name == name }?.block

    /** Whether [field] of [item] has been changed in this form. */
    fun changed(item: Item, field: String): Boolean = Slot(item, field) in held

    /** What the form shows for [field] of [item], where it has been changed; absent otherwise. */
    fun shownOf(item: Item, field: String): Any? = held[Slot(item, field)]?.shown

    /** Changes [field] of [item] to [given], the form showing [shown] for it. */
    fun put(item: Item, field: String, shown: Any?, given: Any? = shown) {
        held[Slot(item, field)] = Drafted(shown, given)
    }

    /** Forgets the change to [field] of [item], leaving what was stored. */
    fun drop(item: Item, field: String) {
        held.remove(Slot(item, field))
    }

    /** Forgets every change to [item], for an entry that is no longer the one in the logbook. */
    fun dropAll(item: Item) {
        held.keys.filter { it.item === item }.forEach { held.remove(it) }
    }

    /**
     * Moves the changes held on each entry of [before] to the entry under the same key in
     * [after], and forgets those of an entry no longer there.
     *
     * A keyed collection is rewritten whole when a tab is added or taken out, so every entry in it
     * is a new object afterwards. Forgetting what was typed into the others lost it: a maintenance
     * typed in and not yet saved was gone the moment a second one was added.
     */
    fun carryOver(before: List<Pair<String, Item>>, after: List<Pair<String, Item>>) {
        val now = after.toMap()
        for ((key, was) in before) {
            val entry = now[key]
            if (entry === was) continue
            val moving = held.filterKeys { it.item === was }
            moving.keys.forEach { held.remove(it) }
            if (entry != null) for ((slot, drafted) in moving) held[Slot(entry, slot.field)] = drafted
        }
    }

    /**
     * Forgets every change and every block begun, which is what closing the form does.
     *
     * Cancel and a Save that went through both close it. Without this the form reopened on the
     * same item with what had been cancelled still typed in it, and Save offered to write it.
     */
    fun clear() {
        held.clear()
        begun.clear()
    }

    val isEmpty: Boolean get() = held.isEmpty()

    /**
     * Every change as the model takes it; the model judges them whole.
     *
     * One per field changed, bar the fields of a block the form began: those become one write of
     * the whole block onto its owner, and no write at all where nothing was typed into it. An
     * empty block says exactly what no block says. `DATA-116`.
     */
    fun writes(): List<Change> {
        val out = ArrayList<Change>()
        for ((slot, drafted) in held) {
            if (begun.any { it.block === slot.item }) continue
            out += Change.Write(slot.item, slot.field, storedOf(drafted.given))
        }
        for (one in begun) {
            val members = LinkedHashMap<String, Stored>()
            for ((slot, drafted) in held) {
                if (slot.item !== one.block) continue
                storedOf(drafted.given)?.let { members[slot.field] = it }
            }
            if (members.isNotEmpty()) {
                out += Change.Write(one.owner, one.name, Stored.Members(members))
            }
        }
        return out
    }

    /**
     * What was typed into [item], as the change that makes it would take it.
     *
     * For an item being made, which is not in the logbook and has no id: the fields it was given
     * go into `Change.Add`, and the id is minted from them. Blocks begun inside it fold in as
     * their own members, there being no owner yet to write them onto. `GUI-35`.
     *
     * So do the entries added to its keyed collections, a course on a person or a cylinder on a
     * dive. Adding one is written to the item at once, as it is on an item already held, and an
     * item being made has no file for that to reach: left out here, the entry and everything
     * typed into it went with the form.
     */
    fun fieldsOf(item: Item): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(entriesIn(item))
        for ((slot, drafted) in held) {
            if (slot.item === item) out[slot.field] = storedOf(drafted.given)
        }
        for (one in begun) {
            if (one.owner !== item) continue
            val members = LinkedHashMap<String, Stored>()
            for ((slot, drafted) in held) {
                if (slot.item !== one.block) continue
                storedOf(drafted.given)?.let { members[slot.field] = it }
            }
            if (members.isNotEmpty()) out[one.name] = Stored.Members(members)
        }
        return out
    }

    /** Every keyed collection of [item] as it stands, each entry with what was typed into it. */
    private fun entriesIn(item: Item): Map<String, Stored> {
        val out = LinkedHashMap<String, Stored>()
        for (field in item.description.fields) {
            if (field !is OwnedItemDescription || field.cardinality != Cardinality.KEYED) continue
            val written = writtenEntriesOf(item, field.name)
            for ((key, entry) in keyedEntriesOf(item, field.name)) {
                val members = LinkedHashMap((written[key] as? Stored.Members)?.members.orEmpty())
                members.putAll(entriesIn(entry))
                for ((slot, drafted) in held) {
                    if (slot.item !== entry) continue
                    val given = storedOf(drafted.given)
                    if (given == null) members.remove(slot.field) else members[slot.field] = given
                }
                written[key] = Stored.Members(members)
            }
            if (written.isNotEmpty()) out[field.name] = Stored.Members(written)
        }
        return out
    }

    /**
     * What the model would refuse [field] of [item] for as drafted, which is found before
     * anything is saved; absent where the field is not drafted or the model takes it.
     */
    fun refusalOf(item: Item, field: String): String? {
        val drafted = held[Slot(item, field)] ?: return null
        val made = item.prepared(field, storedOf(drafted.given), Units.DEFAULT)
        return (made as? Result.Unusable)?.reason
    }
}

/**
 * A drafted value as the model takes it: nothing for a clearing, a list as its entries.
 *
 * An entry left blank is dropped. **Add** puts an empty box in a list, and saving it untouched wrote
 * an empty text into the file.
 */
internal fun storedOf(value: Any?): Stored? = when (value) {
    null -> null
    is Stored -> value
    is List<*> -> Stored.Elements(value.filterNotNull().map { Stored.Leaf(it) })
    else -> Stored.Leaf(value)
}

/**
 * The lists of [item], and of each block it holds, that hold an empty entry, each written again
 * without it.
 *
 * Saving a form adds these to what was typed, so an empty entry an earlier version wrote into the
 * file goes the next time the item is saved, whether or not its list was touched.
 */
internal fun blankEntriesOf(item: Item): List<Change.Write> {
    val out = ArrayList<Change.Write>()
    val written = ItemWriter.write(item, Units.DEFAULT).members
    for (field in item.description.fields) {
        when {
            field.cardinality == Cardinality.LIST -> {
                val elements = (written[field.name] as? Stored.Elements)?.elements ?: continue
                val kept = elements.filterNot { ((it as? Stored.Leaf)?.value as? String)?.isBlank() == true }
                if (kept.size < elements.size) out += Change.Write(item, field.name, Stored.Elements(kept))
            }
            field is OwnedItemDescription && field.cardinality == Cardinality.SINGLE -> {
                val owned = (item.read(field.name) as? Result.Usable)?.value as? OwnedItem ?: continue
                out += blankEntriesOf(owned)
            }
        }
    }
    return out
}

/**
 * The keyed collection [name] of [item] as it would be written without the entry under [key]:
 * every other entry as its stored form, which is how a collection is changed at all.
 */
internal fun withoutEntry(item: Item, name: String, key: String): Stored.Members {
    return Stored.Members(writtenEntriesOf(item, name) - key)
}

/**
 * The keyed collection [name] of [item] with an empty entry added, and the key it was added
 * under: the key its type proposes for an entry holding nothing, the first free one taken, which
 * is the rule an id follows one level up.
 */
internal fun withEntry(item: Item, name: String): Pair<String, Stored.Members> {
    val within = (item.description[name] as OwnedItemDescription).description
    val written = writtenEntriesOf(item, name)
    val empty = ItemReader.read(within, Stored.Members(emptyMap()), item.set, Units.DEFAULT)
    val key = freeName(within.proposedId?.invoke(empty) ?: within.name) { it in written }
    written[key] = Stored.Members(emptyMap())
    return key to Stored.Members(written)
}

/**
 * Every entry of the keyed collection [name] of [item] as it is written, in the order held.
 *
 * **One that will not read is kept as it was written.** A collection is changed by writing it
 * whole, so an entry left out here is an entry deleted from the file by an edit to another. `DATA-77`.
 */
@Suppress("UNCHECKED_CAST")
internal fun writtenEntriesOf(item: Item, name: String): LinkedHashMap<String, Stored> {
    val written = LinkedHashMap<String, Stored>()
    val held = ((item.read(name) as? Result.Usable)?.value as? Map<String, Element<Any>>).orEmpty()
    for ((key, element) in held) {
        when (element) {
            is Element.Usable -> (element.value as? OwnedItem)?.let { written[key] = ItemWriter.write(it, Units.DEFAULT) }
            is Element.Unusable -> written[key] = element.raw
        }
    }
    return written
}

/** The entries of the keyed collection [name] of [item] that read, in the order held. */
@Suppress("UNCHECKED_CAST")
internal fun keyedEntriesOf(item: Item, name: String): List<Pair<String, OwnedItem>> =
    ((item.read(name) as? Result.Usable)?.value as? Map<String, Element<Any>>).orEmpty()
        .mapNotNull { (key, element) ->
            ((element as? Element.Usable)?.value as? OwnedItem)?.let { key to it }
        }

/** Kind is how a field is edited, decided from its description. */
internal enum class Kind {
    TEXT, LONG_TEXT, CHOICE, SUGGESTED, NUMBER, CLOCK, WHOLE, RATING, DATE, TIME, YES_NO, REFERENCE,
    KEY, GAS,
    /** How far one clock is ahead of another, typed as hours and minutes: `+2:00`. */
    OFFSET,
    /** A time long enough to be counted in hours, typed as hours and minutes: `1:45`. */
    HOURS,
    /** Not as a field: a series is read on the graph. */
    NONE,
}

/** How [field] is edited. */
internal fun kindOf(field: FieldDescription): Kind = when {
    field.cardinality == Cardinality.SERIES -> Kind.NONE
    field.cardinality == Cardinality.KEYED_SERIES -> Kind.NONE
    field is MultilineTextDescription -> Kind.LONG_TEXT
    field is TextDescription -> when {
        field.fixedSet != null -> Kind.CHOICE
        field.suggestedSet != null -> Kind.SUGGESTED
        else -> Kind.TEXT
    }
    field is NumberDescription -> when {
        field.name in OFFSETS -> Kind.OFFSET
        field.name in IN_HOURS -> Kind.HOURS
        field.dimension == Dimension.TIME -> Kind.CLOCK
        else -> Kind.NUMBER
    }
    field is WholeNumberDescription -> if (field.name == "rating") Kind.RATING else Kind.WHOLE
    field is DateDescription -> Kind.DATE
    field is TimeDescription -> Kind.TIME
    field is BooleanDescription -> Kind.YES_NO
    field is ReferenceDescription -> Kind.REFERENCE
    // Its own entries can be offered in a list; another item's cannot, there being no item
    // chosen to take them from, so those are typed as `@2026-09-20#0*b`.
    field is KeyReferenceDescription ->
        if (field.targetType == null) Kind.KEY else Kind.TEXT
    field is GasDescription -> Kind.GAS
    else -> Kind.NONE
}

/** Whether [field] can be written at all: not one the model works out with no say for a user. */
internal fun editable(field: FieldDescription): Boolean = field.role !is Role.Derived

/** Whether [field] is one the model works out unless told otherwise. */
internal fun overrideable(field: FieldDescription): Boolean = field.role is Role.Overrideable

/**
 * Offered is what a form offers for a field: whether its box is locked, and what it says.
 *
 * Immutable.
 */
internal class Offered(
    /** Whether the box is the model's to fill in rather than the reader's to type into. */
    val locked: Boolean,
    /** What the box says, which for a locked one is the value it shows. */
    val held: Result<Any>,
    /** Whether the logbook holds a correction on this field, which Save would have to clear. */
    val overridden: Boolean,
)

/**
 * What the row for [field] of [item] looks like, given what [draft] has been told.
 *
 * A calculated field is locked and a written one is not, and the form decides that from the draft
 * rather than from the logbook: a correction typed here has not landed yet, and one reverted here
 * has not gone yet.
 *
 * **Reverted, a field locks again and shows the calculation.** The logbook still holds the
 * correction until Save, so reading the item would give the correction back and the box would say
 * the very thing the reader had just dropped. It is the computation that is shown instead.
 * `GUI-29`.
 */
internal fun offeredOf(field: FieldDescription, item: Item, draft: Draft): Offered {
    val stored = item.read(field.name)
    val overridden = stored is Result.Usable && stored.origin == Result.Origin.OVERRIDDEN
    val drafted = draft.changed(item, field.name)
    val reverted = drafted && draft.shownOf(item, field.name) == null
    val written = if (drafted) !reverted else overridden
    val role = field.role
    return Offered(
        locked = !editable(field) || (overrideable(field) && !written),
        held = if (reverted && role is Role.Overrideable) role.compute(item) else stored,
        overridden = overridden,
    )
}

/**
 * A stored value as the text a field is edited as: a time as a clock, a reference as it is
 * written, and the rest as the file holds it.
 */
internal fun textOf(field: FieldDescription, value: Any?): String = when (value) {
    null -> ""
    is Reference.Identified -> "@" + value.id
    is Reference.OneOff -> value.name
    is KeyReference -> "*" + value.key
    is Number -> {
        when (kindOf(field)) {
            Kind.CLOCK -> clockOf(value.toDouble())
            Kind.OFFSET -> hoursTypedOf(value.toDouble(), signed = true)
            Kind.HOURS -> hoursTypedOf(value.toDouble(), signed = false)
            // As the file holds it rather than as a screen rounds it: a box that showed a 0.14 kg
            // mask as 0.1 wrote 0.1 back the moment it was touched.
            else -> field.format(value, Units.DEFAULT)
        }
    }
    else -> field.format(value, Units.DEFAULT)
}

/** What a field of [kind] is given from the text typed for it, which for a clock is seconds. */
internal fun givenOf(kind: Kind, text: String): Any? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    return when (kind) {
        Kind.CLOCK -> secondsOf(trimmed)?.toString() ?: trimmed
        Kind.OFFSET -> offsetSecondsOf(trimmed)?.toString() ?: trimmed
        Kind.HOURS -> hoursSecondsOf(trimmed)?.toString() ?: trimmed
        else -> trimmed
    }
}

/**
 * Seconds as a box holds a time typed in hours: hours and minutes, and the seconds after them
 * where there are any.
 *
 * A box holds what the file holds, and the file holds seconds: a computer's clock thirteen seconds
 * out, shown as `+2:00`, was saved as two hours flat once its box was touched. A time in whole
 * minutes is shown without them, as it is typed. [signed] puts a sign in front of every value,
 * as an offset between clocks is written, rather than only a negative one.
 *
 * Examples: `+2:00:13`, `18:00:20`, `1:45`.
 */
internal fun hoursTypedOf(seconds: Double, signed: Boolean): String {
    val whole = seconds.roundToLong()
    val sign = if (whole < 0) "-" else if (signed) "+" else ""
    val total = abs(whole)
    val minutes = (total % 3600 / 60).toString().padStart(2, '0')
    val rest = total % 60
    val after = if (rest == 0L) "" else ":" + rest.toString().padStart(2, '0')
    return sign + (total / 3600) + ":" + minutes + after
}

/**
 * Seconds from an offset as typed: `+2:00`, `-3:30`, `5:45`, `+2:00:13`, or a bare number of
 * hours, `2` or `-1.5`; absent where it is none of those.
 */
internal fun offsetSecondsOf(typed: String): Long? {
    val sign = if (typed.startsWith("-")) -1 else 1
    val parts = typed.removePrefix("-").removePrefix("+").split(':')
    if (parts.size == 1) return parts[0].toDoubleOrNull()?.let { (it * 3600).roundToLong() * sign }
    if (parts.size > 3) return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = if (parts.size == 3) parts[2].toLongOrNull() ?: return null else 0
    if (minutes !in 0..<60 || seconds !in 0..<60) return null
    return (hours * 3600 + minutes * 60 + seconds) * sign
}

/** Seconds from `h:mm` or `h:mm:ss`, or from a bare number of hours; absent where it is none of those. */
internal fun hoursSecondsOf(typed: String): Long? =
    if (typed.startsWith("+")) null else offsetSecondsOf(typed)

/** Seconds from `m:ss`, or from a bare number of minutes; absent where it is neither. */
internal fun secondsOf(clock: String): Long? {
    val sign = if (clock.startsWith("-")) -1 else 1
    val parts = clock.removePrefix("-").split(':')
    return when (parts.size) {
        1 -> parts[0].toDoubleOrNull()?.let { kotlin.math.round(it * 60).toLong() * sign }
        2 -> {
            val minutes = parts[0].toLongOrNull() ?: return null
            val seconds = parts[1].toLongOrNull() ?: return null
            if (seconds !in 0..59) return null
            (minutes * 60 + seconds) * sign
        }
        else -> null
    }
}

/** The entries of a stored list as the texts they are edited as. */
@Suppress("UNCHECKED_CAST")
internal fun entriesOf(field: FieldDescription, value: Any?): List<String> =
    (value as? List<Element<Any>>).orEmpty().map {
        when (it) {
            is Element.Usable -> textOf(field, it.value)
            is Element.Unusable -> (it.raw as? Stored.Leaf)?.value?.toString().orEmpty()
        }
    }

/**
 * What a block of [item] holds, in a line, for the form to say while the block is shut.
 *
 * The first few of its fields that hold anything, each as a card would say it, and nothing where
 * none does. Fields kept for the machinery are passed over, as the form passes over them.
 * `GUI-57`.
 */
internal fun summaryOf(item: Item): String? {
    val said = ArrayList<String>()
    for (field in item.description.fields) {
        if (said.size == SUMMARISED) break
        if (field.housekeeping || field is OwnedItemDescription) continue
        val read = item.read(field.name)
        val shown = shownOf(field, read, item)?.takeIf { !it.wrong }?.text ?: continue
        if (shown.isBlank()) continue
        val cut = if (shown.length > SUMMARY_VALUE) shown.take(SUMMARY_VALUE - 1).trimEnd() + "…" else shown
        said += "${labelOf(field, read)} ${cut.replace('\n', ' ')}"
    }
    return said.ifEmpty { null }?.joinToString(" · ")
}

/** How many fields a shut block names. */
private const val SUMMARISED = 4

/** How long one value in a shut block's line may be before it is cut. */
private const val SUMMARY_VALUE = 28

/**
 * Preview is what the model works out for an item as the form has it, before anything is saved.
 *
 * A calculated box shows what follows from the logbook, and what is typed in a form has not
 * reached the logbook: a cylinder's end pressure changed, and its SAC stood as it was until Save.
 * So the item is read again from what it holds with the draft laid over it, into a copy of its
 * set in which it stands in its own place, and every value the model works out for it and for
 * what it owns is taken from there. Nothing in the logbook is touched. `GUI-58`.
 *
 * Immutable: the answers are worked out when it is made, which may be slow and is done off the
 * screen's thread.
 */
internal class Preview private constructor(private val worked: Map<String, Result<Any>>) {

    /** What [field] comes to at [path], or absent where the preview holds no such item. */
    fun resultOf(path: List<String>, field: String): Result<Any>? = worked[keyOf(path, field)]

    companion object {

        /** The preview of [root] under [changes], or absent where the item will not read with them. */
        fun of(root: Item, changes: List<Triple<Item, String, Any?>>, draft: Draft): Preview? {
            val members = mutableOf(ItemWriter.write(root, Units.DEFAULT))
            for ((item, field, given) in changes) {
                val path = pathTo(root, item, draft) ?: continue
                var at = members
                for (step in path) {
                    @Suppress("UNCHECKED_CAST")
                    at = at.getOrPut(step) { LinkedHashMap<String, Any>() } as? MutableMap<String, Any> ?: break
                }
                val stored = storedOf(given)
                if (stored == null) at.remove(field) else at[field] = stored
            }
            val id: String? = if (root is ReferenceableItem) root.set.idOf(root) else null
            val set = root.set.copyWithout(id)
            val standing = ItemReader.read(root.description, storedFrom(members), set, Units.DEFAULT)
            if (id != null) set.add(id, standing)
            val worked = LinkedHashMap<String, Result<Any>>()
            gather(standing, emptyList(), worked)
            return Preview(worked)
        }

        /** Every value the model works out for [item] and for what it owns, by where it is. */
        private fun gather(item: Item, path: List<String>, into: MutableMap<String, Result<Any>>) {
            for (field in item.description.fields) {
                if (field is OwnedItemDescription) {
                    when (field.cardinality) {
                        Cardinality.KEYED -> for ((key, entry) in keyedEntriesOf(item, field.name)) {
                            gather(entry, path + field.name + key, into)
                        }

                        else -> ((item.read(field.name) as? Result.Usable)?.value as? Item)
                            ?.let { gather(it, path + field.name, into) }
                    }
                    continue
                }
                if (field.role !is Role.Derived && field.role !is Role.Overrideable) continue
                if (kindOf(field) == Kind.NONE) continue
                into[keyOf(path, field.name)] = try {
                    item.read(field.name)
                } catch (failed: RuntimeException) {
                    Result.Absent
                }
            }
        }

        private fun keyOf(path: List<String>, field: String): String = (path + field).joinToString("\u0000")

        private fun mutableOf(stored: Stored.Members): MutableMap<String, Any> {
            val out = LinkedHashMap<String, Any>()
            for ((name, value) in stored.members) out[name] = if (value is Stored.Members) mutableOf(value) else value
            return out
        }

        @Suppress("UNCHECKED_CAST")
        private fun storedFrom(members: Map<String, Any>): Stored.Members =
            Stored.Members(members.mapValues { (_, value) -> value as? Stored ?: storedFrom(value as Map<String, Any>) })
    }
}

/**
 * Where [target] is under [root], as the names that lead to it: a block's name, or a collection's
 * and then the entry's key. Empty for [root] itself, and absent where it is not under it.
 */
internal fun pathTo(root: Item, target: Item, draft: Draft): List<String>? {
    if (root === target) return emptyList()
    for (field in root.description.fields) {
        if (field !is OwnedItemDescription) continue
        if (field.cardinality == Cardinality.KEYED) {
            for ((key, entry) in keyedEntriesOf(root, field.name)) {
                pathTo(entry, target, draft)?.let { return listOf(field.name, key) + it }
            }
        } else {
            val block = ((root.read(field.name) as? Result.Usable)?.value as? Item) ?: draft.begunFor(root, field.name)
            block?.let { owned -> pathTo(owned, target, draft)?.let { return listOf(field.name) + it } }
        }
    }
    return null
}
