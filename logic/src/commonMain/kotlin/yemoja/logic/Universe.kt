package yemoja.logic

import yemoja.data.NumberDescription
import yemoja.data.OwnedItem
import yemoja.data.Cardinality
import yemoja.data.Element
import yemoja.data.FieldDescription
import yemoja.data.Item
import yemoja.data.ItemDescription
import yemoja.data.ItemReader
import yemoja.data.ItemSet
import yemoja.data.ItemWriter
import yemoja.data.OwnedItemDescription
import yemoja.data.Reference
import yemoja.data.ReferenceDescription
import yemoja.data.ReferenceableItem
import yemoja.data.Result
import yemoja.data.Stored
import yemoja.data.TextDescription
import yemoja.data.Units
import yemoja.data.json.CachedFileStore
import yemoja.data.json.FileStore
import yemoja.data.json.Json
import yemoja.data.json.LogbookFormatException
import yemoja.data.json.LogbookReader
import yemoja.data.json.SetAside
import yemoja.data.json.LogbookWriter
import yemoja.logic.divecomputer.DiveComputer
import yemoja.logic.divecomputer.Devices
import yemoja.logic.divecomputer.Download
import yemoja.data.sqlite.SqliteFormatException
import yemoja.data.sqlite.isSqlite
import yemoja.logic.divinglog.DivingLog
import yemoja.logic.divinglog.DivingLogFormatException
import yemoja.logic.uddf.Exported
import yemoja.logic.uddf.Uddf
import yemoja.logic.uddf.UddfFormatException

/*
 * The application's working state, and the one door a front end reaches anything through.
 *
 * See ../../../../../doc.md — the layer's own document is logic/doc.md, under "The Universe".
 */

/**
 * The real disk, at [path]. A JVM and Android share one answer; a browser has no disk to be, and
 * never calls this, the planner being the only thing `wasmJs` runs. `LOGIC-43`.
 */
internal expect fun fileStoreAt(path: String): FileStore

/**
 * Universe is what is open: the logbook, and in time whatever else is being worked on.
 *
 * `ui/doc.md` holds every front end to reaching everything through this, so a front end names a
 * folder and never opens one. [open] is the only place in this layer that names a source;
 * everything else takes an [ItemSet] and runs against items assembled in memory.
 *
 * **An item set is reached through it, not wrapped by it.** [logbook] is handed over whole, so
 * nothing here forwards `get` or `allOf`, and there is nothing to drift out of step with what it
 * forwards.
 *
 * **It is the state and the deeds over it**: the open logbook and its user, [change] and
 * [reload] with a [revision] that says something moved, the [settings], the staging, an import
 * under review, an export and a download. Statistics, decompression and the domain rules are
 * each a service beside it rather than a method on it, `LOGIC-1`, and this hands them nothing.
 *
 * Not immutable: a logbook gains items while it is open, and [change] is how.
 */
class Universe(
    val logbook: ItemSet,
    owner: ReferenceableItem?,
    private val store: FileStore,
    /** The folder this was opened from, or absent where it was not opened from one. */
    val path: String? = null,
    /**
     * What can look for a dive computer, or absent where nothing on this platform can.
     *
     * Handed in rather than reached for: finding a device needs a native library and platform
     * Bluetooth, which this layer declares a port for and does not implement. `LOGIC-2`.
     */
    private val devices: Devices? = null,
    /**
     * Where a review is staged, or absent where it is worked out from [path].
     *
     * A logbook opened from a folder stages beside it. One opened from nowhere has nowhere to
     * stage and says so rather than writing a folder wherever it happens to be running.
     */
    private val stagingStore: FileStore? = null,
    /**
     * Where an agent's changes are staged, or absent where they are staged beside the logbook.
     *
     * Its own rather than [stagingStore]'s: an import and a change are two things pending at once,
     * each with a folder of its own. `RECON-8`.
     */
    private val proposing: FileStore? = null,
) {

    /**
     * A number that changes whenever anything in this universe does.
     *
     * `ItemSet` carries one of its own and it counts a narrower thing: an item added or taken
     * out, not a field edited. A view has to refresh for both — a dive whose date was corrected
     * moves in a list ordered by date without the count changing — so this counts every change.
     *
     * Not notification. `DATA-6` settles that nothing is announced and nothing subscribes; this
     * is what lets something that may be out of date ask.
     */
    var revision: Int = 0
        private set

    /** The logbook's owner, or absent where the manifest names nobody it holds. `JSON-22`. */
    var user: ReferenceableItem? = owner
        private set

    /**
     * Why [change] cannot be saved in the unit its file declares, or absent where it can.
     *
     * A file declaring a unit Yemoja does not know gives up that dimension's measurements as
     * unusable, `DATA-87`; one typed in now would be saved in the model's unit under that
     * declaration and read as unusable again. Clearing the field is allowed, since nothing is then
     * written in any unit.
     */
    private fun unwritableIn(change: Change.Write, made: Result<Any>): String? {
        if (made !is Result.Usable) return null
        val field = change.item.description[change.field] as? NumberDescription ?: return null
        var root: Item = change.item
        while (root is OwnedItem) root = root.parent
        val owner = root as? ReferenceableItem ?: return null
        val id = logbook.idOf(owner) ?: return null
        val refused = LogbookWriter.unitsOf(store, owner.description, id).refusal(field.dimension)
            ?: return null
        return "${change.field} cannot be saved: $refused. Correct the file's units block first"
    }

    /**
     * Why [item], added under [id], cannot be saved in the units its file declares, or absent
     * where it can.
     *
     * [unwritableIn]'s question for every measurement the item holds, its owned items' included.
     * An import lands its new items this way, so a file in fathoms is not given metres.
     */
    private fun unwritableAdd(item: Item, id: String): String? {
        val units = LogbookWriter.unitsOf(store, item.description, id)
        val refused = refusalIn(item, units) ?: return null
        return "${titleOf(item)} cannot be saved: $refused. Correct the file's units block first"
    }

    /**
     * Makes the person called [id] the logbook's user, and writes it down.
     *
     * **The one place a logbook says whose it is is the manifest**, `JSON-22`, and until this
     * nothing wrote it: a reader added themselves on the Community tab and then edited
     * `yemoja.json` by hand. The libraries the manifest declares are kept as they are; only the
     * owner changes.
     *
     * Refused where [id] names nothing here, or names something that is not a person: an owner
     * is what a certification, a medical and an emergency contact hang off, and a dive site can
     * carry none of them. Nothing else about the logbook moves, and the revision does, so what
     * reads the user reads again.
     */
    fun own(id: String): Outcome {
        val named = logbook[id] ?: return Outcome.Refused("$id is not in this logbook")
        if (named.description != Types.PERSON) {
            return Outcome.Refused("$id is a ${named.description.name} rather than a person")
        }
        // The file as it stands, read once and validated as read, so that whatever else it holds
        // survives the one key changing. A file that will not read is refused rather than
        // written over: the reader's complaint is the one to pass on, and rewriting from nothing
        // would lose what was there.
        val held = try {
            manifestMembers()
        } catch (refused: RuntimeException) {
            return Outcome.Refused("the logbook's manifest could not be read: ${refused.message}")
        }
        val reference = Reference.Identified(id)
        val written = LinkedHashMap(held.members)
        written[LogbookReader.USER] = Stored.Leaf(reference.asWritten)
        try {
            store.writeText(LogbookReader.MANIFEST, Json.write(Stored.Members(written)) + "\n")
        } catch (failed: Exception) {
            return Outcome.Refused("the logbook's manifest could not be written: ${failed.message}")
        }
        logbook.user = reference
        user = named
        revision += 1
        return Outcome.Done()
    }

    /**
     * The manifest as the file holds it, validated, or an empty one where there is no file.
     *
     * Throws as the reader throws: a file that is not an object, or one whose owner or libraries
     * will not read, is the reader's complaint and the caller's to turn into a refusal.
     */
    private fun manifestMembers(): Stored.Members {
        if (!store.isFile(LogbookReader.MANIFEST)) return Stored.Members(emptyMap())
        val parsed = Json.parse(store.readText(LogbookReader.MANIFEST)) as? Stored.Members
            ?: throw LogbookFormatException("${LogbookReader.MANIFEST} should hold an object")
        LogbookReader.manifestOf(parsed)
        return parsed
    }

    /**
     * Reads the logbook's files again, replacing what is held with what is on disk.
     *
     * **For a change made by another hand.** Everything of the window's own goes through [change]
     * and is already in memory; this is for an agent allowed to edit the files directly, whose
     * edits nothing here saw. Without it the window shows what was, and the next change it saves
     * writes an item from memory over the file, losing the edit. `API-5`.
     *
     * A file that will not read refuses the whole reload and leaves everything as it was, so a
     * half-edited logbook does not replace a whole one. The revision moves whether or not anything
     * differed, since what was read is not compared with what was held.
     */
    fun reload(): Outcome {
        // Read afresh: whatever the store remembers of the files may be what changed. `JSON-28`.
        store.forget()
        // Into the set already held: an item asks the set it was read into for what it derives.
        val aside = ArrayList<SetAside>()
        val manifest = try {
            LogbookReader.manifest(store).also { LogbookReader.readInto(logbook, store, it, aside) }
        } catch (refused: RuntimeException) {
            return Outcome.Refused("the logbook could not be read again: ${refused.message}")
        }
        setAside = aside
        (store as? CachedFileStore)?.keep()
        settings.forget()
        val named = manifest.user?.let { logbook[it.id] }
        user = if (named?.description == Types.PERSON) named else null
        revision += 1
        return Outcome.Done()
    }

    /**
     * Does [changes] as one [operation], and saves whatever it touched.
     *
     * **The one way an item changes.** Whose the logbook is changes through [own], which writes
     * the manifest and no item. Nothing above calls a mutator on an item, and the reason
     * is not tidiness: when `FEAT-4` arrives a changeset has to be recorded for every change, and
     * a front end reaching past this would leave nothing to record it from. The shape here is the
     * changeset's own — an operation, and the actions that carried it out — so the journal is a
     * writer added beside this rather than a rewrite of everything that edits.
     *
     * **It lands whole or not at all.** Every part is judged before any is applied, so a refusal
     * leaves the logbook as it was. What is not guaranteed is the files: a change touching two of
     * them can be interrupted between them, which `JSON-25` defers.
     *
     * **Saving is immediate.** There is no unsaved state and no save to forget, which is what
     * makes every change the journal's unit rather than only the ones somebody remembered.
     *
     * Nothing is announced. Whatever is showing the logbook asks again. `DATA-6`.
     */
    fun change(operation: Operation, vararg asked: Change): Outcome {
        // An edit to a recording's cylinders is made on the dive instead. `RECON-7`.
        val plans = asked.filterIsInstance<Change.Write>()
            .filter { it.field == "planned" && ((it.given as? Stored.Leaf)?.value ?: it.given) == true }
            .map { it.item }
        val changes = ArrayList<Change>()
        // The set each dive is given by this change so far, and where in the change it is written.
        // Two fields of one cylinder saved together are two writes, and each is laid on the last.
        val laid = HashMap<Item, Stored.Members>()
        val laidAt = HashMap<Item, Int>()
        for (change in asked) {
            if (change !is Change.Write) {
                changes += change
                continue
            }
            refusedCylinders(change, plans)?.let { return Outcome.Refused(it) }
            val landing = overriding(change, plans, laid)
            if (landing === change) {
                changes += change
                continue
            }
            val given = landing.given as? Stored.Members
            if (given == null) laid.remove(landing.item) else laid[landing.item] = given
            val at = laidAt[landing.item]
            if (at == null) {
                laidAt[landing.item] = changes.size
                changes += landing
            } else {
                changes[at] = landing
            }
        }
        val writes = ArrayList<Pair<Change.Write, Result<Any>>>()
        val adds = ArrayList<Pair<String, ReferenceableItem>>()
        for (change in changes) {
            when (change) {
                is Change.Write -> {
                    val made = change.item.prepared(change.field, change.given, Units.DEFAULT)
                    if (made is Result.Unusable) return Outcome.Refused(made.reason)
                    unwritableIn(change, made)?.let { return Outcome.Refused(it) }
                    writes += change to made
                }

                is Change.Add -> {
                    val item =
                        ItemReader.read(change.description, nothing(), logbook, Units.DEFAULT)
                    for ((name, given) in change.fields) {
                        if (change.description[name] == null) {
                            return Outcome.Refused("${change.description.name} has no field called $name")
                        }
                        val made = item.prepared(name, given, Units.DEFAULT)
                        if (made is Result.Unusable) return Outcome.Refused(made.reason)
                        item.apply(name, made)
                    }
                    // Taken now rather than when it lands, so two additions in one change cannot
                    // both be given the same id: the ones already minted are counted as taken.
                    val minted = adds.map { it.first }
                    val carried = change.id
                    if (carried == LogbookReader.UNITS) {
                        return Outcome.Refused("$carried is a word a logbook's files keep for themselves, so no item can be called it")
                    }
                    if (carried != null && (logbook[carried] != null || carried in minted)) {
                        return Outcome.Refused(
                            "$carried is taken, so nothing can be added under it",
                        )
                    }
                    val id = carried ?: freeId(item, minted)
                    unwritableAdd(item, id)?.let { return Outcome.Refused(it) }
                    adds += id to item
                }

                is Change.Delete -> {
                    if (logbook[change.id] == null) return Outcome.Refused("${change.id} is not in this logbook")
                }
            }
        }
        // A dive given its second profile names the one it had as primary, in the same change.
        // Added to what the change did rather than done beside it, so a journal records it too.
        val done = ArrayList<Change>(changes)
        val written = writes.map { (change, _) -> change.item to change.field }.toSet()
        for ((change, made) in writes.toList()) {
            val kept = primaryKeptBy(change, made, written) ?: continue
            val keptMade = kept.item.prepared(kept.field, kept.given, Units.DEFAULT)
            if (keptMade is Result.Unusable) return Outcome.Refused(keptMade.reason)
            writes += kept to keptMade
            done += kept
        }

        for ((change, made) in writes) change.item.apply(change.field, made)
        for ((id, item) in adds) logbook.add(id, item)

        val touched = LinkedHashSet<Pair<ItemDescription, String>>()
        for ((id, item) in adds) touched += item.description to id
        for (change in done) {
            when (change) {
                is Change.Write -> {
                    val owner = ownerOf(change.item) as ReferenceableItem
                    logbook.idOf(owner)?.let { touched += owner.description to it }
                }

                is Change.Delete -> {
                    val going = logbook[change.id] ?: continue
                    val description = going.description
                    if (change.alsoReferences) touched += clearedOf(change.id)
                    logbook.remove(change.id)
                    touched.remove(description to change.id)
                    LogbookWriter.delete(store, description, change.id)
                }

                is Change.Add -> Unit
            }
        }
        for ((description, id) in touched) {
            logbook[id]?.let { LogbookWriter.write(store, description, id, it) }
        }
        revision += 1
        return Outcome.Done(adds.map { it.first })
    }

    /**
     * The first id free for [item], from what its type proposes.
     *
     * A proposal is not an answer: two items may propose the same thing and neither knows what is
     * already there. Where it is taken the index moves — `2026-04-28#0` to `#1`, `anna_devries` to
     * `anna_devries#1` — which is one rule for both, since a dive proposes an index and everything
     * else proposes none.
     *
     * **The lowest free index, so a deleted item's id comes back.** An id may be reissued, which
     * `DATA-84` once forbade: deleting a dive entered wrongly and entering it again should heal
     * the references to it rather than leave them dangling for ever. What that costs is that a
     * reference to something deleted can come to name something else.
     */
    private fun freeId(item: ReferenceableItem, minted: List<String>): String {
        val proposed = item.description.proposedId?.invoke(item) ?: unknownOf(item)
        // `units` is the file's own word, `DATA-46`. An item called it is read back as the file's
        // units and is gone, so a name that proposes it is given the next one along.
        return freeName(proposed) { it == LogbookReader.UNITS || logbook[it] != null || it in minted }
    }

    /**
     * Clears every reference naming [id], and says which items were changed.
     *
     * Only references. A mention in free text is prose, and `JSON-23` gives it no fixed meaning,
     * so removing one would be editing what somebody wrote.
     */
    private fun clearedOf(id: String): List<Pair<ItemDescription, String>> {
        val changed = ArrayList<Pair<ItemDescription, String>>()
        for (description in logbook.descriptions) {
            for (item in logbook.allOf(description)) {
                if (!clearIn(item, id)) continue
                logbook.idOf(item)?.let { changed += description to it }
            }
        }
        return changed
    }

    /**
     * Takes [id] out of every reference field of [item], and says whether anything moved.
     *
     * **Into the owned items too.** Most of a dive's references are not the dive's own fields:
     * the trip and the operator are in `details`, the equipment in `gear`, the cylinder in a gas
     * source, the computer in a profile. Clearing only the top level would leave most of what
     * named a deleted item still naming it, which is worse than not offering to clear at all.
     */
    private fun clearIn(item: Item, id: String): Boolean {
        var moved = false
        for (field in item.description.fields) {
            if (field is OwnedItemDescription) {
                for (owned in ownedIn(item, field)) if (clearIn(owned, id)) moved = true
                continue
            }
            if (field !is ReferenceDescription) continue
            when (val read = item.read(field.name)) {
                // A derived reference is worked out afresh every time it is read, so it cannot
                // dangle: a site's `dives` follows from the dives naming it and answers without
                // the deleted one the moment it is gone. Clearing it would store what it works
                // out, and a stored value on a derived field shadows the working out for good.
                is Result.Usable -> if (read.origin == Result.Origin.DERIVED) {
                    Unit
                } else {
                    if (field.cardinality == Cardinality.LIST) {
                        @Suppress("UNCHECKED_CAST")
                        val held = read.value as List<Element<Any>>
                        val kept = held.filterNot { names(it, id) }
                        if (kept.size != held.size) {
                            item.apply(field.name, Result.Usable(kept, read.origin))
                            moved = true
                        }
                    } else if (names(Element.Usable(read.value), id)) {
                        item.apply(field.name, Result.Absent)
                        moved = true
                    }
                }

                else -> Unit
            }
        }
        return moved
    }

    /** Every owned item [field] holds on [item], however many it holds. */
    private fun ownedIn(item: Item, field: OwnedItemDescription): List<Item> {
        val read = item.read(field.name) as? Result.Usable ?: return emptyList()
        return when (val held = read.value) {
            is OwnedItem -> listOf(held)
            is Map<*, *> -> held.values.mapNotNull { (it as? Element.Usable<*>)?.value as? Item }
            is List<*> -> held.mapNotNull { (it as? Element.Usable<*>)?.value as? Item }
            else -> emptyList()
        }
    }

    private fun names(held: Element<Any>, id: String): Boolean =
        held is Element.Usable && (held.value as? Reference.Identified)?.id == id

    /**
     * The import being reviewed, or absent where none is.
     *
     * Held here because `ui/doc.md` holds every front end to reaching everything through the
     * Universe, and an import is something being worked on rather than something a screen owns.
     */
    var importing: Import? = null
        private set

    /**
     * What the source being reviewed says about itself, or absent where it says nothing: a Diving
     * Log database names its version and what was left behind. `DLOG-2`, `DLOG-3`.
     */
    var importNote: String? = null
        private set

    /**
     * Stage [source] in [staging], to be reviewed and taken in.
     *
     * [matching] is the source's to say, and saying it wrong loses data: an id minted on the way
     * in names what this model would have called such an item rather than which item it is.
     * [told] hears how many items of how many are staged.
     */
    fun importFrom(
        source: ItemSet,
        staging: FileStore,
        matching: Matching = Matching.BY_ID,
        told: (done: Int, of: Int) -> Unit = { _, _ -> },
    ) {
        importing = Import.begin(source, staging, this, matching, told)
        importNote = null
    }

    /**
     * Writes this logbook to the file at [to] as a UDDF document, and says what went.
     *
     * The whole logbook, and nothing asked about it first: an export changes nothing here, so
     * there is nothing to review. A file already at [to] is written over, the reader having named
     * it. What UDDF has no place for is left out as `uddf.md` sets out, and the one loss worth
     * saying aloud, a dive's other recordings, is counted on what comes back.
     *
     * Throws where the file cannot be written, which is a fault of the place rather than of the
     * logbook.
     */
    fun exportTo(to: String): Exported {
        val exported = Uddf.write(logbook)
        writeAt(to, exported.text)
        return exported
    }

    /**
     * Writes the packing list of the gear sets named by [sets] to the file at [to], as a PDF.
     *
     * An id this logbook holds no gear set for is passed over. A file already at [to] is written
     * over, the reader having named it. Throws where the file cannot be written. `FEAT-27`.
     */
    fun packingListTo(to: String, sets: List<String>) {
        val held = sets.mapNotNull { id -> logbook[id]?.takeIf { it.description == Types.GEAR_SET } }
        writeAt(to, packingListOf(held).pdf())
    }

    /** [text] into the file at [to], whatever folder that is in. */
    private fun writeAt(to: String, text: String) {
        val cut = maxOf(to.lastIndexOf('/'), to.lastIndexOf('\\'))
        val folder = if (cut < 0) "." else to.substring(0, cut).ifEmpty { "/" }
        fileStoreAt(folder).writeText(to.substring(cut + 1), text)
    }

    /**
     * Stage whatever is at [from], beside this logbook.
     *
     * **What is there says how it is read.** A folder is another Yemoja logbook, a file beginning
     * as a SQLite database does is Diving Log's, `DLOG-1`, and any other file is a UDDF document,
     * which is one question fewer to put to somebody who already knows what they are pointing at.
     * Nothing after that differs: each arrives as a set of items and each is reviewed the same way.
     *
     * The staging folder is this logbook's own with `.import` after it, which puts it outside the
     * logbook: what is being reviewed is not part of it and must not be read as though it were.
     * A logbook opened from nowhere in particular stages beside the source instead.
     *
     * [told] hears how many items of how many are staged, once what is at [from] has been read.
     */
    fun importFrom(from: String, told: (done: Int, of: Int) -> Unit = { _, _ -> }): Outcome {
        val store = fileStoreAt(from)
        val where = stagedIn(from)
            ?: return Outcome.Refused("this logbook has nowhere to stage an import")
        if (store.isFolder("")) {
            val source = try {
                LogbookReader.read(store, logbook.descriptions)
            } catch (refused: LogbookFormatException) {
                return Outcome.Refused(refused.message ?: "$from could not be read")
            }
            importFrom(source, where, told = told)
            return Outcome.Done()
        }
        if (!store.isFile("")) {
            return Outcome.Refused("$from cannot be opened: it is neither a folder nor a file")
        }
        val bytes = store.readBytes("")
        if (isSqlite(bytes)) {
            val read = try {
                DivingLog.read(bytes)
            } catch (refused: DivingLogFormatException) {
                return Outcome.Refused("$from is a database, but not Diving Log's: ${refused.message}")
            } catch (refused: SqliteFormatException) {
                return Outcome.Refused("$from cannot be read as a Diving Log database: ${refused.message}")
            }
            if (read.items.allOf(Types.DIVE).isEmpty()) {
                return Outcome.Refused("$from holds no dives, so there is nothing to import from it")
            }
            // Nothing matches by id: Diving Log's ids are its own, and none is kept. `DLOG-4`.
            importFrom(read.items, where, Matching.NONE, told)
            importNote = read.said
            return Outcome.Done()
        }
        val source = try {
            Uddf.read(bytes)
        } catch (refused: UddfFormatException) {
            return Outcome.Refused("$from should be UDDF: ${refused.message}")
        }
        // A file holding no dive would open a review of the items around one and no dive to
        // hang them on, with no word about why.
        if (source.allOf(Types.DIVE).isEmpty()) {
            return Outcome.Refused("$from holds no dives, so there is nothing to import from it")
        }
        // Nothing matches: a UDDF file carries no ids of ours, so the ones its dives have were
        // minted while reading it and say nothing about which dive is which.
        importFrom(source, where, Matching.NONE, told)
        return Outcome.Done()
    }

    /** Every dive computer this machine can reach now, or none where nothing can look. */
    fun attached(): List<DiveComputer> = devices?.found().orEmpty()

    /**
     * Whether a dive computer can be read here at all, whatever is within reach.
     *
     * False where nothing was given to look with, and false where what does the reading is not
     * on this machine. Both mean the same to a reader: not here, not ever, until something is
     * installed. `LOGIC-28`.
     */
    val readable: Boolean get() = devices?.readable == true

    /** Whether Bluetooth is known to be off on this machine, so nothing advertising was heard. `LOGIC-28`. */
    val unheard: Boolean get() = devices?.unheard == true

    /**
     * Stage what [computer] holds that this logbook has not seen.
     *
     * **It resumes.** The newest recording that computer made carries the token the device knows
     * it by, and handing that back means only later dives are transferred at all. `DATA-90`. A
     * logbook that has none of its tokens gets everything, which is slow rather than wrong.
     *
     * Nothing is matched by id: a downloaded dive is named by this model on the way in, so its
     * id says what such a dive would be called rather than which dive it is. What a re-download
     * does bring across is proposed against what overlaps it in time.
     */
    fun downloadFrom(computer: DiveComputer, ask: (String) -> String? = { null }): Outcome {
        val read = readerOf(computer, ask)
        read.run()
        return arrive(read)
    }

    /**
     * A read of [computer], ready to run on any thread while this logbook goes on being edited.
     *
     * Everything the read will ask of the logbook is gathered here, on the logbook's own thread:
     * where each recording it holds stops, and the access codes its gear keeps. `GUI-52`.
     *
     * [ask] puts a question to the user, which only a front end can, and answers nothing where
     * none can: the download is then given up rather than read wrongly.
     */
    fun readerOf(computer: DiveComputer, ask: (String) -> String? = { null }): DeviceRead {
        val codes = logbook.allOf(Types.GEAR).mapNotNull { gear ->
            val serial = (gear.single<String>("serial") as? Result.Usable)?.value
            val code = (gear.single<String>("access_code") as? Result.Usable)?.value
            serial?.let { it to code }
        }
        return DeviceRead(computer, Download.marksIn(logbook), codes, ask)
    }

    /**
     * Stage what [read] brought, against this logbook as it is now.
     *
     * May be called again for the same read, and stages afresh each time: a review the user
     * leaves and comes back to meets the logbook they came back to. A recording whose token the
     * logbook already holds is left out, so a dive taken in on an earlier visit is not offered
     * twice. `GUI-52`.
     */
    fun arrive(read: DeviceRead): Outcome {
        val where = stagedIn(null)
            ?: return Outcome.Refused("this logbook has nowhere to stage a download")
        // Kept once the device has said its serial, which is what says whose it is. `LOGIC-24`.
        val handed = read.handed
        val serial = read.serial
        if (handed != null && serial != null && !read.kept) {
            // Kept only where it was written. Marked kept on a refusal, it was never asked again
            // and the next download asked for the code with nothing to say why.
            read.kept = keepAccessCode(serial, handed)
        }
        // A read that ran to its end has handed over everything the device holds, so whatever
        // an earlier one that broke off left unfetched is in it, and the mark comes off. `LOGIC-48`.
        if (read.stopped == null) {
            val settled = Download.partialsIn(logbook, read.model, read.serial)
            if (settled.isNotEmpty()) {
                change(
                    Operation.DOWNLOAD,
                    *settled.map { Change.Write(it, "partial_download", null) }.toTypedArray(),
                )
            }
        }
        val held = Download.tokensIn(logbook)
        val fresh = read.recordings.filter { recording ->
            recording.fingerprints.none { it in held }
        }
        val staged = Download.read(fresh.asSequence(), logbook, partial = read.stopped != null)
        if (staged.allOf(Types.DIVE).isEmpty()) {
            // A read that broke off has not shown there is nothing new, only that what arrived
            // was not.
            read.stopped?.let {
                return Outcome.Refused(
                    "The download from ${read.name} stopped $it. None of the dives that arrived is new; " +
                        "download again for the rest.",
                )
            }
            return Outcome.Refused(
                "Nothing new to download. Every dive on ${read.name} is in this logbook already.",
            )
        }
        importFrom(staged, where, Matching.NONE)
        return Outcome.Done()
    }

    /** The gear item carrying [serial], or absent where none does. */
    private fun computerWith(serial: String): ReferenceableItem? =
        logbook.allOf(Types.GEAR).firstOrNull { gear ->
            val held = (gear.single<String>("serial") as? Result.Usable)?.value
            held != null && sameSerial(held, serial)
        }

    /**
     * Put [accessCode] on the gear item carrying [serial], and say whether it was written. Where no
     * gear item carries the serial yet it was not, and the next arrival tries again. `LOGIC-24`.
     */
    private fun keepAccessCode(serial: String, accessCode: ByteArray): Boolean {
        val gear = computerWith(serial) ?: return false
        val written = Stored.Leaf(hexOf(accessCode))
        return change(Operation.DOWNLOAD, Change.Write(gear, "access_code", written)) is Outcome.Done
    }

    /**
     * Where to stage a review of what came from [source], or absent where there is nowhere.
     *
     * This logbook's own folder with `.import` after it, which puts it outside the logbook: what
     * is being reviewed is not part of it and must not be read as though it were. A logbook
     * opened from nowhere stages beside the source instead, and a download has no source folder
     * to stage beside.
     */
    private fun stagedIn(source: String?): FileStore? {
        stagingStore?.let { return it }
        return (path ?: source)?.let { fileStoreAt("$it.import") }
    }

    /**
     * Whether the logbook's files have been changed by another hand since they were read: a sync,
     * or another device with the folder open. False where the store cannot say.
     *
     * Asked and nothing more. Reading them again is [reload], and when that is safe is for whoever
     * knows what is open on the screen. May be asked from any thread. `JSON-30`.
     */
    fun changedElsewhere(): Boolean = (store as? CachedFileStore)?.changedElsewhere() == true

    /**
     * The files the last reading passed over because their names are not ids. `JSON-29`.
     *
     * The logbook is open without them, and a front end says so: what is in one is not shown
     * anywhere, and a reader who does not know it is there cannot go and look.
     */
    var setAside: List<SetAside> = emptyList()
        private set

    /**
     * Takes in every file set aside that is a second copy of an item, and deletes it.
     *
     * Two machines that each wrote one item before either had seen the other's leave two files
     * under one name, and a drive keeps both by renaming the second. The copy is laid over the
     * item as an import lays one over: each field it holds is written, a collection member by
     * member, and what it does not hold is left alone. `RECON-6`. Where the item itself is not
     * there the copy becomes it. One whose id names something of another type is left where it is.
     *
     * A change a copy, so one that is refused stops there, with the copies before it taken in and
     * that one still on disk.
     */
    fun mergeCopies(): Outcome {
        for (copy in setAside) {
            val id = copy.copyOf ?: continue
            val description = logbook.descriptions.firstOrNull { it.name == copy.type } ?: continue
            val there = logbook[id]
            if (there != null && there.description !== description) continue
            val item = try {
                LogbookReader.readOne(store, copy.path, description, logbook)
            } catch (refused: RuntimeException) {
                return Outcome.Refused("${copy.path} could not be read: ${refused.message}")
            }
            val held = ItemWriter.write(item, Units.DEFAULT).members.filterKeys { description[it] != null }
            val changes: List<Change> = if (there == null) {
                listOf(Change.Add(description, held, id))
            } else {
                val already = ItemWriter.write(there, Units.DEFAULT).members
                held.map { (field, value) -> Change.Write(there, field, laidOver(already[field], value)) }
            }
            val done = change(Operation.IMPORT, *changes.toTypedArray())
            if (done is Outcome.Refused) return Outcome.Refused("${copy.path} could not be taken in: ${done.reason}")
            store.delete(copy.path)
            setAside = setAside - copy
        }
        return Outcome.Done()
    }

    /** Put the review down, leaving whatever is staged where it is. */
    fun stopImporting() {
        importing = null
        importNote = null
    }

    /**
     * What an agent has staged for this logbook, or absent where it has nowhere to stage it.
     *
     * Held here for the reason an import is: it is something being worked on rather than something
     * a screen owns, and the review of it reaches everything through this. Made on first asking
     * and kept, so the panel and the review are looking at one thing. A logbook opened from
     * nowhere has nowhere beside it and gets none. `RECON-8`.
     */
    val staging: Staging? by lazy {
        val where = proposing ?: path?.let { fileStoreAt(it + Staging.BESIDE) }
        where?.let { Staging.open(this, it) }
    }

    /**
     * What the user chose, from the two settings files beside the logbook and then the defaults.
     *
     * Here rather than in a front end, so that every front end asks one object and none of them can
     * disagree about what the user chose. `UI-2`.
     */
    val settings: Settings by lazy { Settings(store) }

    /**
     * The values [field] suggests: what it ships with, and what this logbook already uses.
     *
     * `DATA-25` writes the presets on the description and leaves the joining to the Universe,
     * which is here because only the Universe knows what is loaded. Empty for a field that
     * suggests nothing, a fixed set being closed rather than suggested.
     *
     * **The presets keep the order they were declared in.** `none, light, moderate, strong` is a
     * scale somebody chose, and sorting it says `light, moderate, none, strong`. What the logbook
     * has added follows, alphabetically, there being no order of its own to keep.
     *
     * A field in [SHARED_WORDS] is offered what any field it shares with has used.
     */
    fun suggested(field: FieldDescription): List<String> {
        val presets = (field as? TextDescription)?.suggestedSet ?: return emptyList()
        val used = (SHARED_WORDS[field] ?: listOf(field)).flatMapTo(HashSet()) { used()[it].orEmpty() }
        return presets.toList() + (used - presets).sorted()
    }

    // Every value in use, by the field holding it, and the revision it was gathered at.
    private var using = HashMap<FieldDescription, MutableSet<String>>()

    private var gathered = -1

    /**
     * Every value in use, worked out once per change.
     *
     * One walk of the logbook rather than one per field. Most fields that suggest anything sit on
     * an owned item — a profile's model, a maintenance's type — so answering for one of them
     * costs the same walk as answering for all of them.
     *
     * Values are gathered by field. [suggested] joins the fields [SHARED_WORDS] declares.
     */
    private fun used(): Map<FieldDescription, Set<String>> {
        if (gathered != revision) {
            using = HashMap()
            for (description in logbook.descriptions) {
                for (item in logbook.allOf(description)) gather(item)
            }
            gathered = revision
        }
        return using
    }

    /** Collect what [item] holds in every field that suggests values, and go into what it owns. */
    private fun gather(item: Item) {
        for (field in item.description.fields) {
            val suggesting = field is TextDescription && field.suggestedSet != null
            if (!suggesting && field !is OwnedItemDescription) continue
            val read = item.read(field.name)
            if (read !is Result.Usable) continue
            for (value in valuesIn(read.value)) {
                when {
                    suggesting && value is String -> using.getOrPut(field) { HashSet() }.add(value)
                    value is Item -> gather(value)
                }
            }
        }
    }

    /**
     * What a field holds, one value at a time, whatever its cardinality.
     *
     * A series is not gone into. It arrives whole and holds numbers, and no field of one
     * suggests anything.
     */
    private fun valuesIn(held: Any): List<Any> = when (held) {
        is List<*> -> held.mapNotNull { (it as? Element.Usable<*>)?.value }
        is Map<*, *> -> held.values.mapNotNull { (it as? Element.Usable<*>)?.value }
        else -> listOf(held)
    }

    companion object {

        /**
         * The logbook in the folder at [path], with the libraries it declares.
         *
         * The owner is whoever `yemoja.json` names, and is absent both where it names nobody and
         * where it names an item this logbook does not hold — a reference that resolves to
         * nothing is a dangling one, not a reason to refuse the logbook. `JSON-22`.
         */
        fun open(
            path: String,
            devices: Devices? = null,
            /** What the folder is read through, which a platform may give a copy to. `JSON-28`. */
            store: FileStore = fileStoreAt(path),
        ): Universe {
            // A folder that is not there answers every question with no, so without this a
            // mistyped path opens as an empty logbook rather than as a mistake.
            require(store.isFolder("")) { "$path should be a folder, and is not" }
            return opened(store, path, devices, null, null)
        }

        /**
         * The logbook [store] holds.
         *
         * For a logbook reached otherwise than by a path, a folder a phone was granted. A review
         * is staged in [staging] and an agent's changes in [proposing], there being no folder
         * beside such a logbook to put them in. `AND-5`.
         */
        fun open(
            store: FileStore,
            staging: FileStore,
            proposing: FileStore,
            devices: Devices? = null,
        ): Universe = opened(store, null, devices, staging, proposing)

        /**
         * The logbook [store] holds. No lock is taken: two windows on one logbook are not kept
         * apart, and the last to write a file wins. `JSON-27`.
         */
        private fun opened(
            store: FileStore,
            path: String?,
            devices: Devices?,
            staging: FileStore?,
            proposing: FileStore?,
        ): Universe {
            val manifest = LogbookReader.manifest(store)
            val aside = ArrayList<SetAside>()
            val items = LogbookReader.read(store, Types.ALL, manifest, aside)
            // What was read is kept for next time, where the store keeps a copy. `JSON-28`.
            (store as? CachedFileStore)?.keep()
            val user = manifest.user?.let { items[it.id] }
            val owner = if (user?.description == Types.PERSON) user else null
            return Universe(items, owner, store, path, devices, staging, proposing).also { it.setAside = aside }
        }

        /**
         * A new logbook in the folder at [path], made and then opened.
         *
         * The folder is made where it is not there, writing the manifest making it. A folder
         * that already holds one is refused: that is a logbook, and opening one is a different
         * thing from making one. Whatever else is in the folder is left alone, a logbook being
         * a folder somebody may keep other things in.
         *
         * **It declares every library the application ships**, so that a new logbook knows the
         * world's regions and the agencies' certifications without anybody editing a file. A
         * user wanting fewer prunes the list, which is what the list is for. `LOGIC-26`.
         *
         * It names no owner. Which of a logbook's people is the user is a thing to say once
         * there are people, and a new logbook has none.
         */
        fun create(path: String, devices: Devices? = null): Universe {
            made(fileStoreAt(path), path)
            return open(path, devices)
        }

        /** A new logbook in [store], made and then opened, as [open] opens one. `AND-5`. */
        fun create(
            store: FileStore,
            called: String,
            staging: FileStore,
            proposing: FileStore,
            devices: Devices? = null,
        ): Universe {
            made(store, called)
            return open(store, staging, proposing, devices)
        }

        /** Writes the manifest that makes [store] a logbook, refusing one that already is. */
        private fun made(store: FileStore, called: String) {
            require(!store.isFile(LogbookReader.MANIFEST)) {
                "$called already holds a logbook, and making one would write over it"
            }
            store.writeText(LogbookReader.MANIFEST, Json.write(manifestOf(shippedIn(store))) + "\n")
        }

        /**
         * Every library the application ships, by the type it holds.
         *
         * A folder under the library root named after a type holds libraries of that type, and
         * each file in it is one. That is the whole of the convention, so nothing here lists
         * what ships; a library file sitting loose rather than in such a folder cannot say what
         * type it holds and is not declared. `LOGIC-26`.
         */
        private fun shippedIn(store: FileStore): Map<String, List<String>> {
            val shipped = LinkedHashMap<String, List<String>>()
            for (type in Types.ALL) {
                val folder = "${FileStore.LIBRARIES}/${type.name}"
                if (!store.isFolder(folder)) continue
                val held = store.namesIn(folder)
                    .filter { it.endsWith(SUFFIX) }
                    .sorted()
                    .map { "${type.name}/${it.removeSuffix(SUFFIX)}" }
                if (held.isNotEmpty()) shipped[type.name] = held
            }
            return shipped
        }
    }
}

/**
 * A new logbook's manifest: the [libraries] it uses by type, and no owner yet. `JSON-3`.
 *
 * Choosing the owner later edits the file rather than writing it afresh, so whatever else a
 * manifest comes to hold survives; this is the one place a manifest is made from nothing.
 */
private fun manifestOf(libraries: Map<String, List<String>>): Stored.Members = Stored.Members(
    mapOf(
        FileStore.LIBRARIES to Stored.Members(
            libraries.mapValues { (_, held) -> Stored.Elements(held.map { Stored.Leaf(it) }) },
        ),
    ),
)

/** What a library file is called. */
private const val SUFFIX = ".json"

/** The first measurement in [item] that [units] cannot say, as [Units.refusal] says it, or absent. */
private fun refusalIn(item: Item, units: Units): String? {
    for ((name, held) in item.fields) {
        if (held !is Result.Usable) continue
        when (val field = item.description[name]) {
            is NumberDescription -> units.refusal(field.dimension)?.let { return it }
            is OwnedItemDescription -> for (owned in ownedIn(held.value)) refusalIn(owned, units)?.let { return it }
            else -> Unit
        }
    }
    return null
}

/** The owned items in a field's value, however many it holds and however they are kept. */
private fun ownedIn(value: Any?): List<OwnedItem> = when (value) {
    is OwnedItem -> listOf(value)
    is Element.Usable<*> -> ownedIn(value.value)
    is Map<*, *> -> value.values.flatMap { ownedIn(it) }
    is Iterable<*> -> value.flatMap { ownedIn(it) }
    else -> emptyList()
}
