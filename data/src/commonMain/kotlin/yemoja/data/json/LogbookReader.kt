package yemoja.data.json

import yemoja.data.ItemDescription
import yemoja.data.ItemReader
import yemoja.data.ItemSet
import yemoja.data.ReferenceableItem
import yemoja.data.Reference
import yemoja.data.Stored
import yemoja.data.ValueFormatException
import yemoja.data.Units

/**
 * LogbookFormatException is thrown when a folder is not a logbook this version can read.
 *
 * A whole logbook rather than a value or a file: something about the shape of the folder stops the
 * reading before any item exists. A value that cannot be believed is kept and reported instead,
 * which is `DATA-24` and a different matter entirely.
 */
class LogbookFormatException(message: String) : RuntimeException(message)

/**
 * SetAside is a file a reading passed over because its name is not an id, and why.
 *
 * A folder holds an item to a file and the file's name is the id. A name that cannot be one is
 * not the logbook's own doing: a drive that meets two files of one name renames the second, and
 * `2026-11-21#0 (1).json` is what that leaves. Refusing the whole logbook for it kept a reader out
 * of several hundred dives for the sake of one file they did not make.
 *
 * Immutable.
 */
class SetAside(
    /** Where the file is, in the logbook. */
    val path: String,
    /** The type whose folder it is in, by name. */
    val type: String,
    val reason: String,
    /**
     * The id this is a second copy of, where its name is that id with a count in brackets after
     * it, or absent where the name says no such thing.
     */
    val copyOf: String?,
)

/**
 * Manifest is what the file at the top of a logbook says about it.
 *
 * Immutable.
 *
 * [user] is the person the logbook belongs to, named rather than described, so that the one
 * place a logbook records its owner is here and a person carries no flag saying it is you.
 * Absent where the file names none, which is allowed. [libraries] are the supplied sets it uses,
 * by the type each holds and in the order they are wanted.
 */
class Manifest(val user: Reference.Identified?, libraries: Map<String, List<String>>) {

    // Copied. A Map is read-only, not immutable.
    val libraries: Map<String, List<String>> = libraries.toMap()

    companion object {

        /** A logbook that declares nothing, which is what a folder with no manifest is. */
        val NOTHING: Manifest = Manifest(null, emptyMap())
    }
}

/**
 * LogbookReader reads a logbook's files, and the libraries it declares, into a set of items.
 *
 * It starts at [MANIFEST], which names the libraries the logbook uses. Which files then hold a
 * type is [FileStore.getPaths]'s to answer, and it answers in reading order. This turns each of
 * them into items: a file inside a type's folder is one item under the name of the file, and any
 * other file holds many under ids of their own.
 *
 * **A type is stored under its own name.** `dive` holds dives, so nothing here maps one name to
 * another and nothing here holds a list of type names — which it could not, being a source that
 * must work for a subject other than diving. `JSON-21`.
 */
object LogbookReader {

    /** The file at the top of a logbook, saying whose it is and which libraries it uses. */
    const val MANIFEST: String = "yemoja.json"

    /** The key [MANIFEST] names the logbook's owner under. */
    const val USER: String = "user"

    /**
     * The key a file declares its units under, in either shape.
     *
     * Reserved, so no item and no field may be called this. In a file holding many items it sits
     * among their ids, and in a file holding one it sits among that item's fields. `DATA-46`.
     */
    const val UNITS: String = "units"

    /**
     * Every item in [store], of the [types] given.
     *
     * Where two files give one id the first wins and the second is passed over, which is how a
     * logbook item shadows a supplied one. Two items of one id within a single file are refused by
     * the parser, and one id used by two types in a logbook is refused by [ItemSet].
     *
     * Throws where the folder is not a logbook: a type stored both ways at once, a file that is
     * not JSON, or a file whose shape is not a set of items. **One unreadable file stops the whole
     * read**, which is the strict answer and probably not the last word — reporting the file and
     * carrying on would need somewhere to report to, and nothing has settled what that is.
     */
    fun read(
        store: FileStore,
        types: List<ItemDescription>,
        manifest: Manifest = manifest(store),
        /**
         * Where a file whose name is not an id is noted and passed over. Absent, such a file
         * refuses the whole reading, as anything else that will not read does.
         */
        aside: MutableList<SetAside>? = null,
    ): ItemSet = ItemSet(types, manifest.user).also { fill(it, heldIn(store, types, manifest, aside)) }

    /**
     * The one item the file at [path] holds, read as [description] into [set] without being added
     * to it: what a file that was set aside says, for whoever decides what becomes of it.
     */
    fun readOne(store: FileStore, path: String, description: ItemDescription, set: ItemSet): ReferenceableItem {
        val read = membersOf(store, path)
        return ItemReader.read(description, Stored.Members(read.members - UNITS), set, unitsOf(read, path))
    }

    /**
     * Reads the logbook in [store] again into [set], in place of everything [set] held.
     *
     * An item belongs to the set it was read into and asks that set for whatever it derives, so a
     * logbook read again has to land in the set already in use. Items read into a second set and
     * moved across would go on asking the second one, which nothing changes afterwards.
     *
     * **It lands whole or not at all.** Everything is read and tried before [set] is touched, so a
     * file that will not read throws as [read] does and leaves [set] as it was.
     */
    fun readInto(
        set: ItemSet,
        store: FileStore,
        manifest: Manifest = manifest(store),
        aside: MutableList<SetAside>? = null,
    ) {
        val held = heldIn(store, set.descriptions, manifest, aside)
        fill(ItemSet(set.descriptions, manifest.user), held)
        for (description in set.descriptions) {
            for (item in set.allOf(description)) set.idOf(item)?.let { set.remove(it) }
        }
        fill(set, held)
        set.user = manifest.user
    }

    /** Everything the files hold, type by type, before any of it is made into an item. */
    private fun heldIn(
        store: FileStore,
        types: List<ItemDescription>,
        manifest: Manifest,
        aside: MutableList<SetAside>?,
    ): List<Triple<ItemDescription, String, Held>> = types.flatMap { description ->
        val named = manifest.libraries[description.name].orEmpty()
        itemsOf(store, description.name, named, aside).map { (id, held) -> Triple(description, id, held) }
    }

    private fun fill(set: ItemSet, read: List<Triple<ItemDescription, String, Held>>) {
        for ((description, id, held) in read) {
            val item = ItemReader.read(description, held.members, set, held.units)
            try {
                set.add(id, item)
            } catch (refused: IllegalArgumentException) {
                throw LogbookFormatException("${description.name} $id: ${refused.message}")
            }
        }
    }

    /**
     * What [MANIFEST] says about the logbook in [store].
     *
     * **A logbook without a manifest declares nothing.** Whether the file is required has never
     * been settled, and being strict would make a folder of dives unreadable for want of a file
     * saying only what it has none of.
     */
    fun manifest(store: FileStore): Manifest {
        if (!store.isFile(MANIFEST)) return Manifest.NOTHING
        return manifestOf(membersOf(store, MANIFEST))
    }

    /**
     * What [read] says as a manifest, for a caller that has the file's members in hand already.
     *
     * The same reading [manifest] gives, so a caller that goes on to edit those members and
     * write them back has validated the document it is about to change rather than a second
     * reading of the file. Refuses as [manifest] refuses.
     */
    fun manifestOf(read: Stored.Members): Manifest = Manifest(userIn(read), librariesIn(read))

    /**
     * Who the logbook belongs to, or absent where it says nothing. `JSON-22`.
     *
     * A plain name is refused where an id is wanted: an owner is an item, because it carries the
     * details a certification or an emergency contact hangs off. Whether the item is there is not
     * asked here — nothing is loaded yet, and an owner naming an item nobody wrote is a dangling
     * reference like any other.
     */
    private fun userIn(read: Stored.Members): Reference.Identified? {
        val declared = (read.members[USER] ?: return null) as? Stored.Leaf
        val written = declared?.value as? String
            ?: throw LogbookFormatException("$USER in $MANIFEST should name a person, as text")
        return try {
            Reference.parse(written, oneOffAllowed = false) as Reference.Identified
        } catch (refused: ValueFormatException) {
            throw LogbookFormatException(
                "$USER in $MANIFEST should name a person: ${refused.message}",
            )
        }
    }

    private fun librariesIn(read: Stored.Members): Map<String, List<String>> {
        val declared = read.members[FileStore.LIBRARIES] ?: return emptyMap()
        if (declared !is Stored.Members) {
            throw LogbookFormatException(
                "${FileStore.LIBRARIES} in $MANIFEST should hold a list of names for each type",
            )
        }
        return declared.members.mapValues { (type, named) -> namesOf(type, named) }
    }

    private fun namesOf(type: String, named: Stored): List<String> {
        if (named !is Stored.Elements) throw namesExpected(type)
        return named.elements.map {
            (it as? Stored.Leaf)?.value as? String ?: throw namesExpected(type)
        }
    }

    private fun namesExpected(type: String): LogbookFormatException = LogbookFormatException(
        "${FileStore.LIBRARIES}.$type in $MANIFEST should be a list of library names",
    )

    /** One item as a file held it, with what the numbers of that file are written in. */
    private class Held(val members: Stored.Members, val units: Units)

    private fun itemsOf(
        store: FileStore,
        type: String,
        libraries: List<String>,
        aside: MutableList<SetAside>?,
    ): Map<String, Held> {
        val paths = try {
            store.getPaths(type, libraries)
        } catch (stored: FileStoreAmbiguous) {
            throw LogbookFormatException(stored.message!!)
        }
        val items = LinkedHashMap<String, Held>()
        for (path in paths) {
            // Before it is opened: a name that is no id is no item, whatever the file holds.
            if (aside != null && path.startsWith("$type/")) {
                val named = path.removePrefix("$type/").removeSuffix(".json")
                val refusal = ItemSet.refusalOf(named)
                if (refusal != null) {
                    val copyOf = COPY.matchEntire(named)?.groupValues?.get(1)?.takeIf { ItemSet.refusalOf(it) == null }
                    aside += SetAside(path, type, refusal, copyOf)
                    continue
                }
            }
            val read = membersOf(store, path)
            val units = unitsOf(read, path)
            val rest = Stored.Members(read.members - UNITS)
            // A file inside the type's own folder is one item and its name is the id. A file's own
            // order is kept otherwise: unlike a folder listing it is an order somebody chose, and a
            // writer emits it settled so that saving an unchanged logbook produces no diff.
            if (path.startsWith("$type/")) {
                val id = path.removePrefix("$type/").removeSuffix(".json")
                if (id !in items) items[id] = Held(rest, units)
            } else {
                for ((id, held) in rest.members) {
                    val members = held as? Stored.Members ?: throw fieldsExpected(id, path)
                    if (id !in items) items[id] = Held(members, units)
                }
            }
        }
        return items
    }

    /**
     * What the numbers of one file are written in.
     *
     * A file declaring nothing is written in the defaults. A name nobody knows is kept and refuses
     * its own dimension when a value is read, so it does not stop the file. `DATA-87`.
     */
    private fun unitsOf(read: Stored.Members, path: String): Units {
        val declared = read.members[UNITS] ?: return Units.DEFAULT
        if (declared !is Stored.Members) {
            throw LogbookFormatException("$UNITS in $path should name a unit for each dimension")
        }
        return Units.of(declared.members.mapValues { (it.value as? Stored.Leaf)?.value })
    }

    /** A name a drive gives the second of two files it was handed under one name: the name, and a count. */
    private val COPY = Regex("""(.+) \([0-9]+\)""")

    private fun fieldsExpected(id: String, path: String): LogbookFormatException =
        LogbookFormatException("$id in $path should be a set of fields")

    private fun membersOf(store: FileStore, path: String): Stored.Members {
        val read = try {
            Json.parse(store.readText(path))
        } catch (refused: JsonFormatException) {
            throw LogbookFormatException("$path should be JSON: ${refused.message}")
        }
        return read as? Stored.Members
            ?: throw LogbookFormatException("$path should hold a set of fields")
    }
}
