package yemoja.logic

import yemoja.data.Date
import yemoja.data.Item
import yemoja.data.ItemDescription
import yemoja.data.ItemSet
import yemoja.data.ItemWriter
import yemoja.data.Moment
import yemoja.data.ReferenceableItem
import yemoja.data.Result
import yemoja.data.Stored
import yemoja.data.Time
import yemoja.data.Units
import yemoja.data.inOrder
import yemoja.data.json.FileStore
import yemoja.data.json.Json
import yemoja.data.json.LogbookReader
import yemoja.data.json.LogbookWriter
import yemoja.data.json.MemoryFileStore

/*
 * Items arriving from somewhere else, and what becomes of them.
 *
 * See ../../../../../doc.md — the layer's own document is logic/reconciliation.md.
 */

/**
 * Matching is how an incoming item is recognised as one already held, which only its source knows.
 *
 * **An id means something only where it was carried.** Two Yemoja logbooks name the same item the
 * same way, so an id matches exactly and is what sync matches on. A source with no ids of its own
 * has them minted on the way in, and a minted id says only what this model would have called such
 * an item — so two dives on one day are both `2024-06-15#0` whether or not they are the same
 * dive, and matching on that would fold a stranger's dive into the user's.
 */
enum class Matching {

    /** By the id it came with, which is what another Yemoja logbook offers. */
    BY_ID,

    /**
     * Not at all: everything is new, and an id already taken is minted afresh.
     *
     * The honest position for a source whose ids were minted here. Importing the same file twice
     * puts everything in twice, which is visible and can be deleted, where the alternative is
     * quietly writing over dives the user already had. A rule that recognises a dive by when it
     * was and how deep it went is what `reconciliation.md` asks for and it is not built.
     */
    NONE,
}

/** Meeting is what an incoming item finds in the logbook it is going into. */
enum class Meeting {

    /** Nothing answers to its id, so it goes in under the id it came with. */
    NOTHING,

    /** One of its own type under its own id, whose fields it writes onto. */
    THE_SAME,

    /** Its id is taken by something of another type, so it cannot go in at all. */
    SOMETHING_ELSE,
}

/**
 * Import is a set of items arriving from somewhere else, and what is to be done with each.
 *
 * **The incoming items are a logbook of their own.** They are written to a folder of their own and
 * read back from it, so reviewing them costs nothing new: everything that reads, edits and saves a
 * logbook reads, edits and saves these. That is what [staged] is, and it is why every edit made
 * while reviewing is on disk the moment it is made rather than held in memory until the end.
 * `RECON-1`.
 *
 * **Deciding is editing.** An item taken in leaves the staged logbook, and so does one turned
 * down, so what is left in the folder is exactly what has not been decided. There is no list of
 * decisions to keep beside the items, and a review put down halfway is taken up where it stopped
 * without anything having been written to remember that.
 *
 * **Not immutable.** A review is a thing being worked on.
 */
class Import private constructor(
    /** The incoming items, as a logbook of their own. */
    val staged: Universe,
    private val into: Universe,
    private val matching: Matching,
) {

    /** Every incoming item, each type in the order that type asks for. `DATA-89`. */
    val incoming: List<ReferenceableItem>
        get() = staged.logbook.descriptions.flatMap { staged.logbook.inOrder(it) }

    /** What the item called [id] finds in the logbook it is going into. */
    fun meeting(id: String): Meeting {
        if (matching == Matching.NONE) return Meeting.NOTHING
        val here = staged.logbook[id] ?: return Meeting.NOTHING
        val there = into.logbook[id] ?: return Meeting.NOTHING
        return if (there.description == here.description) Meeting.THE_SAME
        else Meeting.SOMETHING_ELSE
    }

    /**
     * Put the item called [id] into the logbook, and take it out of the staged one.
     *
     * [onto] is the item already held that this one turns out to be, whose fields it writes onto.
     * Absent means it is new. Where nothing could be matched by id, only the person reading can
     * say which it is, so this is asked rather than worked out. `RECON-2`.
     *
     * It is out of the staged logbook only where it went into the other, so a refusal leaves the
     * review as it was and the reason can be shown against an item still on the screen.
     */
    fun insert(id: String, onto: String? = null): Outcome {
        if (onto == null && meeting(id) == Meeting.SOMETHING_ELSE) {
            val taken = into.logbook[id]?.description?.name
            return Outcome.Refused("$id is a $taken in this logbook already, so nothing else can be taken in under it")
        }
        val landing = LinkedHashMap<String, String>()
        val done = into.change(Operation.IMPORT, *changesFor(listOf(id), onto, landing).toTypedArray())
        if (done is Outcome.Done) {
            drop(listOf(id))
            repoint(landing)
        }
        return done
    }

    /**
     * The staged items whose id is taken by something of another type, which cannot go in.
     *
     * They stay staged when the rest is applied, so a review can say what was left behind.
     */
    val leftOut: List<String>
        get() = incoming.mapNotNull { staged.logbook.idOf(it) }.filter { meeting(it) == Meeting.SOMETHING_ELSE }

    /**
     * Whether taking [id] in is a question rather than a fact.
     *
     * It is where nothing could be matched by id, which is every source but another Yemoja
     * logbook. A carried id already says which item it is and asking would be noise.
     */
    fun asked(id: String): Boolean =
        matching == Matching.NONE && staged.logbook[id] != null

    /**
     * Which item already held the arriving one called [id] appears to be, or absent where none.
     *
     * **Two rules, and neither has a number in it.**
     *
     * One that says when it was is matched by **overlapping in time**, which is an impossibility
     * rather than a tolerance: nobody is on two dives at once, so two recordings that overlap are
     * two recordings of one dive. What `reconciliation.md` asks for — a start time within a
     * tolerance, a duration, a maximum depth — is three numbers nobody can pick well.
     *
     * Everything else is matched by **the name its type would give it**. Eight of the nine types
     * propose an id from the item's own `name`, so two logbooks each holding a site called Blue
     * Hole both propose `blue_hole`: the proposal is the name match, and it is the one a reader
     * would make by eye. The index a proposal may carry is left off, saying only where an item
     * sat rather than what it is.
     *
     * **It proposes and does not decide**, so being over-eager costs a keystroke. Two people both
     * called John Smith are proposed as one and the reader says otherwise, which is `JSON-6`'s
     * collision met where somebody can answer it.
     */
    fun proposal(id: String): String? {
        val here = staged.logbook[id] ?: return null
        val span = spanOf(here)
        val named = if (span == null) nameOf(here) else null
        if (span == null && named == null) return null
        for (there in into.logbook.allOf(here.description)) {
            val same =
                if (span != null) meets(span, spanOf(there)) else nameOf(there) == named
            if (same) return into.logbook.idOf(there)
        }
        return null
    }

    /** Whether two spans touch or overlap, a missing one meeting nothing. */
    private fun meets(span: Pair<Long, Long>, other: Pair<Long, Long>?): Boolean =
        other != null && span.first <= other.second && other.first <= span.second

    /**
     * What [item]'s type would call it, without the index that says only where it sat.
     *
     * Absent where the type falls back to `unknown_person` and the like: two items nobody named
     * are not one item, and proposing that they are would be worse than proposing nothing.
     */
    private fun nameOf(item: ReferenceableItem): String? {
        val proposed = item.description.proposedId?.invoke(item) ?: return null
        val base = proposed.substringBefore('#')
        return if (base.isEmpty() || base == unknownOf(item)) null else base
    }

    /**
     * When [item] began and ended, in seconds on the clock every dive shares, or absent where it
     * does not say.
     *
     * A missing duration is no length rather than no answer, so two that began at the same
     * instant still meet. `duration` is worked out from the times or the recording where nothing
     * wrote one, so a dive that says when it was usually says how long it took as well. Each dive's
     * local time has its own `time_zone_offset` taken off. `LOGIC-32`.
     */
    private fun spanOf(item: Item): Pair<Long, Long>? {
        if (item.description != Types.DIVE) return null
        val date = (item.read("start_date") as? Result.Usable)?.value as? Date ?: return null
        val time = (item.read("start_time") as? Result.Usable)?.value as? Time ?: return null
        val began = absoluteOf(item, Moment(date, time)).epochSecond
        val long = (item.read("duration") as? Result.Usable)?.value as? Double ?: 0.0
        return began to began + long.toLong()
    }

    /** Take [id] out of the staged logbook without putting it anywhere. */
    fun remove(id: String) {
        drop(listOf(id))
    }

    /**
     * Put every accepted item into the logbook, as one change.
     *
     * An item nothing answers to is added under the id it came with. One the logbook already
     * holds has each field the incoming one holds written onto it, and **the fields it does not
     * hold are left alone**: a source has opinions about some fields and none about others, and
     * silence is not an instruction to erase. A dive computer knows nothing about buddies, and
     * re-downloading a dive must not take them out.
     *
     * One change, so it lands whole or not at all, and so the journal has one thing to record and
     * one thing to take back. `REQ-2`.
     *
     * **Applying twice does nothing the second time.** What was added answers to its id
     * afterwards, so it is met as [Meeting.THE_SAME] and writes the same values it already holds.
     */
    fun apply(): Outcome {
        val ids = staged.logbook.descriptions
            .flatMap { staged.logbook.allOf(it) }
            .mapNotNull { staged.logbook.idOf(it) }
        // Asked before anything lands. What cannot go in is not taken out of the review either.
        val going = ids.filter { meeting(it) != Meeting.SOMETHING_ELSE }
        val done = into.change(Operation.IMPORT, *changesFor(going).toTypedArray())
        if (done is Outcome.Done) drop(going)
        return done
    }

    /**
     * What putting the items called [ids] into the logbook comes to.
     *
     * [landing] is filled with each id that lands under another: one minted afresh because its
     * name was taken, and one taken in onto an item already held. What the same change writes is
     * pointed at where each went, so a dive arriving with its site still names that site and not
     * whatever the logbook already had under the site's old id.
     */
    private fun changesFor(
        ids: List<String>,
        onto: String? = null,
        landing: MutableMap<String, String> = LinkedHashMap(),
    ): List<Change> {
        val made = madeFor(ids, onto, landing)
        if (landing.isEmpty()) return made
        return made.map { change ->
            when (change) {
                is Change.Add -> Change.Add(
                    change.description,
                    change.fields.mapValues { (_, given) -> (given as? Stored)?.let { repointed(it, landing) } ?: given },
                    change.id,
                )

                is Change.Write -> Change.Write(
                    change.item,
                    change.field,
                    (change.given as? Stored)?.let { repointed(it, landing) } ?: change.given,
                )

                else -> change
            }
        }
    }

    /** Points whatever is still staged at where the ids in [landing] went. */
    private fun repoint(landing: Map<String, String>) {
        if (landing.isEmpty()) return
        val writes = ArrayList<Change>()
        for (item in incoming) {
            for ((field, held) in ItemWriter.write(item, Units.DEFAULT).members) {
                if (item.description[field] == null) continue
                val pointed = repointed(held, landing)
                if (pointed != held) writes += Change.Write(item, field, pointed)
            }
        }
        if (writes.isNotEmpty()) staged.change(Operation.EDIT, *writes.toTypedArray())
    }

    private fun madeFor(ids: List<String>, onto: String?, landing: MutableMap<String, String>): List<Change> {
        val changes = ArrayList<Change>()
        for (id in ids) {
            val item = staged.logbook[id] ?: continue
            val description = item.description
            val held = ItemWriter.write(item, Units.DEFAULT).members
                .filterKeys { description[it] != null }
            val chosen = onto?.let { into.logbook[it] }?.takeIf { it.description == description }
            if (chosen != null) {
                changes += writesOnto(chosen, held)
                if (onto != id) landing[id] = onto
                continue
            }
            when (meeting(id)) {
                // A name already taken is minted afresh, which only arises where nothing is
                // matched: under `BY_ID` a taken id is a match rather than a clash.
                // An item staged under the name it had nothing to be named after is given the id
                // its own fields propose, a review having filled in what the source could not.
                Meeting.NOTHING -> {
                    val free = freeIn(proposedFor(item, id), changes)
                    if (free != id) landing[id] = free
                    changes += Change.Add(description, held, free)
                }
                Meeting.THE_SAME -> {
                    val there = into.logbook[id] ?: continue
                    changes += writesOnto(there, held)
                }

                Meeting.SOMETHING_ELSE -> Unit
            }
        }
        return changes
    }

    /**
     * Each field [held] holds written onto [there], laid over what [there] holds in it.
     *
     * A field is written whole, and some fields are whole collections: the profiles, the gas
     * sources, the environment. Laying the arriving one over the held one member by member is
     * what puts a second computer's profile beside the first rather than in its place, and
     * keeps the visibility a computer knows nothing about. `RECON-6`.
     */
    private fun writesOnto(there: Item, held: Map<String, Stored>): List<Change> {
        val already = ItemWriter.write(there, Units.DEFAULT).members
        val recorded = matching == Matching.NONE && there.description == Types.DIVE
        val writing = if (recorded) recordingOnto(already, held) ?: held else held
        return writing.map { (field, value) ->
            Change.Write(there, field, laidOver(already[field], value))
        }
    }

    /**
     * The first name free from [id], counting what [going] is already adding.
     *
     * A reference to an item that lands under another id is pointed at it. See [changesFor].
     */
    private fun proposedFor(item: Item, id: String): String =
        if (id.removeSuffix(indexIn(id)) != unknownOf(item)) id
        else item.description.proposedId?.invoke(item) ?: id

    /** The `#1` a minted id may carry, or nothing where it carries none. */
    private fun indexIn(id: String): String = id.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }

    private fun freeIn(id: String, going: List<Change>): String {
        val minted = going.filterIsInstance<Change.Add>().mapNotNull { it.id }
        return freeName(id) { it == LogbookReader.UNITS || into.logbook[it] != null || it in minted }
    }

    /** Take [ids] out of the staged logbook, which is what leaves the review shorter. */
    private fun drop(ids: List<String>) {
        val going = ids.filter { staged.logbook[it] != null }
        if (going.isEmpty()) return
        staged.change(Operation.EDIT, *going.map { Change.Delete(it) }.toTypedArray())
    }

    companion object {

        /**
         * Stage [incoming] in [staging], to go into [into], telling [told] how many items of how
         * many are staged as it goes.
         *
         * The items are written out as an ordinary logbook and read back from it, which is what
         * makes them resolvable in their own right: a dive that names a person finds that person
         * among the items that arrived with it rather than in the logbook it is going into.
         */
        fun begin(
            arriving: ItemSet,
            staging: FileStore,
            into: Universe,
            matching: Matching = Matching.BY_ID,
            told: (done: Int, of: Int) -> Unit = { _, _ -> },
        ): Import {
            val incoming = fileNamed(arriving)
            val byType = incoming.descriptions.associateWith { description ->
                incoming.allOf(description).mapNotNull { item -> incoming.idOf(item)?.let { it to item } }
            }
            val of = byType.values.sumOf { it.size }
            var done = 0
            told(done, of)
            // A review put down and never taken up is still in the folder. Left there it would be
            // read back with these, and matched by this source's rule rather than its own.
            for (description in incoming.descriptions) {
                val type = description.name
                if (staging.isFile("$type.json")) staging.delete("$type.json")
                if (staging.isFolder(type)) {
                    for (name in staging.namesIn(type)) {
                        if (staging.isFile("$type/$name")) staging.delete("$type/$name")
                    }
                }
            }
            for ((description, items) in byType) {
                // A file an item: each is taken out of the folder as it is decided, and taking
                // one out of a shared file writes the rest of it back.
                LogbookWriter.writeAll(staging, description, items, apart = true) { told(++done, of) }
            }
            // Written once, beside the items: how they match is a fact about where they came
            // from, and a review taken up later has no other way to know it. Forgetting it would
            // match a minted id as though it were carried, which is the overwriting this stops.
            val said = Stored.Members(mapOf(MATCHING to Stored.Leaf(matching.name)))
            staging.writeText(ABOUT, Json.write(said))
            return open(staging, incoming.descriptions, into)
        }

        /**
         * An import already staged in [staging], as it was left.
         *
         * What each item meets is worked out again rather than remembered: the logbook it is
         * going into may have changed while the review was put down. What is left in the folder
         * is what has not been decided, an item taken in or turned down having left it.
         */
        fun open(staging: FileStore, types: List<ItemDescription>, into: Universe): Import {
            val staged = Universe(LogbookReader.read(staging, types), null, staging)
            return Import(staged, into, matchingIn(staging))
        }

        /**
         * How a staged review's items match, as [begin] wrote it down.
         *
         * **Absent means nothing matches.** A folder with no note is one whose source is not
         * known, and the safe reading of that is the one that duplicates rather than the one
         * that overwrites.
         */
        private fun matchingIn(staging: FileStore): Matching {
            if (!staging.isFile(ABOUT)) return Matching.NONE
            val read = Json.parse(staging.readText(ABOUT)) as? Stored.Members
                ?: return Matching.NONE
            val said = (read.members[MATCHING] as? Stored.Leaf)?.value as? String
            return Matching.entries.firstOrNull { it.name == said } ?: Matching.NONE
        }

        /** The file beside a staged review that says what kind of source it came from. */
        const val ABOUT: String = "import.json"

        private const val MATCHING = "matching"
    }
}

/**
 * [incoming] with every id that cannot be a file name minted afresh, and what points at it
 * following. `DATA-84`.
 *
 * Another logbook's shared file may hold members called `Anna` and `anna`, which on Windows would
 * be one file, or `../x`, which would be a file outside the folder. Each is given the id its type
 * proposes for a new item. The set is returned as it came where every id is already a file name.
 */
internal fun fileNamed(incoming: ItemSet): ItemSet {
    val held = incoming.descriptions.associateWith { description ->
        incoming.allOf(description).mapNotNull { item -> incoming.idOf(item)?.let { it to item } }
    }
    val ids = held.values.flatten().map { it.first }
    val taken = ids.filter { ItemSet.fileNameRefusal(it) == null }.toMutableSet()
    val landing = LinkedHashMap<String, String>()
    for ((id, item) in held.values.flatten()) {
        if (ItemSet.fileNameRefusal(id) == null) continue
        val proposed = item.description.proposedId?.invoke(item) ?: unknownOf(item)
        val minted = freeName(proposed) { it in taken || it == LogbookReader.UNITS }
        taken += minted
        landing[id] = minted
    }
    if (landing.isEmpty()) return incoming
    // Through files of shared members held in memory, where any name is only a key.
    val memory = MemoryFileStore(emptyMap())
    for ((description, items) in held) LogbookWriter.writeAll(memory, description, items)
    for (description in incoming.descriptions) {
        val file = "${description.name}.json"
        if (!memory.isFile(file)) continue
        val members = (Json.parse(memory.readText(file)) as? Stored.Members)?.members ?: continue
        val renamed = members.entries.associate { (id, stored) -> (landing[id] ?: id) to repointed(stored, landing) }
        memory.writeText(file, Json.write(Stored.Members(renamed)))
    }
    return LogbookReader.read(memory, incoming.descriptions)
}

/** [stored] with each reference to an id in [landing] naming where that id went instead. */
internal fun repointed(stored: Stored, landing: Map<String, String>): Stored = when (stored) {
    is Stored.Leaf -> {
        val target = (stored.value as? String)?.takeIf { it.startsWith("@") }?.substring(1)
        val id = target?.substringBefore('*')
        val named = id?.let { landing[it] }
        // `@id*key` reaches inside an item, and its key stays as it was.
        if (target == null || id == null || named == null) stored else Stored.Leaf("@$named${target.removePrefix(id)}")
    }

    is Stored.Elements -> Stored.Elements(stored.elements.map { repointed(it, landing) })
    is Stored.Members -> Stored.Members(stored.members.mapValues { (_, value) -> repointed(value, landing) })
}

/**
 * [incoming] laid over [existing]: where both are sets of members they are merged member by
 * member, the arriving one winning where both hold a member that is not itself a set; anywhere
 * else the arriving value stands. `RECON-6`.
 *
 * A keyed collection is a set of members and so is each item in it, so a profile arriving under
 * a new key lands beside the ones held, and one arriving under a held key has its fields laid
 * over that profile's. A series or a list is replaced whole: half of one is not a thing.
 */
internal fun laidOver(existing: Stored?, incoming: Stored): Stored {
    if (existing !is Stored.Members || incoming !is Stored.Members) return incoming
    val out = LinkedHashMap(existing.members)
    for ((key, value) in incoming.members) out[key] = laidOver(existing.members[key], value)
    return Stored.Members(out)
}

/**
 * What an arriving dive writes onto a held dive that already has a recording, or null where the
 * held one has none and takes the arrival whole.
 *
 * **Each recording stays within its own profile.** One from a computer the dive already has a
 * recording from is laid over that recording; one from another computer goes in beside it under
 * a key of its own, and the first stays primary. Each brings its own cylinders. Of the dive's own
 * fields, a recording fills only what is empty: a site or a time zone the first left out can be
 * added, and nothing the dive holds is changed. `RECON-7`.
 *
 * [already] is the held dive as written and [held] the fields the arriving one holds.
 */
internal fun recordingOnto(already: Map<String, Stored>, held: Map<String, Stored>): Map<String, Stored>? {
    val had = membersOf(already[PROFILES_FIELD]) ?: return null
    val recorded = had.filterValues { !plannedOf(it) }
    if (recorded.isEmpty()) return null
    val writing = LinkedHashMap<String, Stored>()
    for ((field, value) in held) {
        if (field != PROFILES_FIELD && already[field] == null) writing[field] = value
    }
    val arriving = membersOf(held[PROFILES_FIELD]) ?: return writing
    val profiles = LinkedHashMap<String, Stored>()
    for ((key, profile) in arriving) {
        val onto = recorded.entries.firstOrNull { sameComputer(it.key, it.value, key, profile) }?.key
            ?: key.takeIf { it !in had && it !in profiles }
            ?: freeKey("p", had.keys + profiles.keys)
        profiles[onto] = profile
    }
    writing[PROFILES_FIELD] = Stored.Members(profiles)
    return writing
}

/**
 * Whether two recordings, filed under [oneKey] and [otherKey], are from one computer.
 *
 * By `serial` where both carry one, compared as `sameSerial` compares. Where either does not, by
 * a `fingerprint` in common, which is one dive downloaded twice, or by being filed under one key,
 * which a download takes from the computer's name. `LOGIC-23` tells computers apart the same way.
 */
private fun sameComputer(oneKey: String, one: Stored, otherKey: String, other: Stored): Boolean {
    val left = membersOf(one) ?: return false
    val right = membersOf(other) ?: return false
    val leftSerial = textOf(left["serial"])
    val rightSerial = textOf(right["serial"])
    if (leftSerial != null && rightSerial != null) return sameSerial(leftSerial, rightSerial)
    return oneKey == otherKey || fingerprintsOf(left).intersect(fingerprintsOf(right)).isNotEmpty()
}

/** The first of `p1`, `p2` and so on that [taken] does not hold. */
private fun freeKey(prefix: String, taken: Set<String>): String =
    generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it !in taken }

private fun plannedOf(profile: Stored): Boolean =
    (membersOf(profile)?.get("planned") as? Stored.Leaf)?.value == true

private fun fingerprintsOf(profile: Map<String, Stored>): Set<String> =
    (profile["fingerprint"] as? Stored.Elements)?.elements.orEmpty().mapNotNull(::textOf).toSet()

private fun membersOf(stored: Stored?): Map<String, Stored>? = (stored as? Stored.Members)?.members

private fun textOf(stored: Stored?): String? = ((stored as? Stored.Leaf)?.value as? String)?.ifBlank { null }


private const val PROFILES_FIELD = "profiles"
