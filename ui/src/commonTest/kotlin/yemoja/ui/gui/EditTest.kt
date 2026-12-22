package yemoja.ui.gui

import yemoja.data.ItemReader
import yemoja.data.OwnedItem
import yemoja.data.OwnedItemDescription
import yemoja.data.Result
import yemoja.data.Stored
import yemoja.data.json.LogbookReader
import yemoja.data.json.MemoryFileStore
import yemoja.logic.Change
import yemoja.logic.Operation
import yemoja.logic.Outcome
import yemoja.logic.Types
import yemoja.logic.Universe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * What an edit form hands the model. See ../../../../../../gui/doc.md — `GUI-29`.
 */
class EditTest {

    private val set = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "person.json" to """{"anna": {"first_name": "Anna"}}""",
                "dive/2026-06-21#0.json" to
                    """{"dive_site": "@blue", "buddies": ["@anna", "Jo"], "rating": 7,
                       "profiles": {"p": {"depth": [[0, 0], [60, 12.0], [120, 0]]}}}""",
            ),
        ),
        Types.ALL,
    )

    private val dive = set["2026-06-21#0"]!!

    /** A dive whose recording says twelve metres and whose logbook says fourteen and a half. */
    private val overridden = LogbookReader.read(
        MemoryFileStore(
            mapOf(
                "dive/2026-06-21#0.json" to """{"max_depth": 14.5,
                    "profiles": {"p": {"depth": [[0, 0], [60, 12.0], [120, 0]]}}}""",
            ),
        ),
        Types.ALL,
    )["2026-06-21#0"]!!

    /** A dive with nobody named on it, so its buddy count has nothing to calculate from. */
    private val noBuddies = LogbookReader.read(
        MemoryFileStore(mapOf("dive/2026-06-21#0.json" to """{"rating": 4}""")),
        Types.ALL,
    )["2026-06-21#0"]!!

    private fun field(name: String) = Types.DIVE[name]!!

    @Test
    fun `a box the model fills in is locked, and one written over is not`() {
        val draft = Draft()
        val calculated = offeredOf(field("duration"), dive, draft)
        assertTrue(calculated.locked, "nobody wrote it, so it is the model's box")
        assertEquals(120.0, (calculated.held as Result.Usable).value)
        assertTrue(!calculated.overridden)
        val absent = offeredOf(field("buddy_count"), noBuddies, Draft())
        assertTrue(absent.locked, "and locked just the same with nothing to calculate")
        assertEquals(Result.Absent, absent.held)
        val plain = offeredOf(field("rating"), dive, draft)
        assertTrue(!plain.locked, "a field the model never fills in is always the reader's")
    }

    @Test
    fun `a correction in the logbook leaves the box live`() {
        val corrected = offeredOf(field("max_depth"), overridden, Draft())
        assertTrue(!corrected.locked)
        assertTrue(corrected.overridden)
        assertEquals(14.5, (corrected.held as Result.Usable).value)
    }

    @Test
    fun `overriding opens the box, and reverting locks it on the calculation again`() {
        val draft = Draft()
        // Override seeds the box with what it was showing.
        draft.put(overridden, "max_depth", "20")
        val typed = offeredOf(field("max_depth"), overridden, draft)
        assertTrue(!typed.locked, "being typed into")
        // Revert: the logbook still holds 14.5 until Save, and the box must not show it.
        draft.put(overridden, "max_depth", null, null)
        val reverted = offeredOf(field("max_depth"), overridden, draft)
        assertTrue(reverted.locked, "back to the model's box")
        assertEquals(
            12.0,
            (reverted.held as Result.Usable).value,
            "what the recording says, not the correction on its way out",
        )
        assertTrue(reverted.overridden, "and Save still has a correction to clear")
    }

    @Test
    fun `reverting something typed here rather than stored leaves nothing to save`() {
        val draft = Draft()
        draft.put(dive, "duration", "90")
        assertTrue(!draft.isEmpty)
        // What Revert does where the logbook holds no correction: the draft forgets it.
        draft.drop(dive, "duration")
        assertTrue(draft.isEmpty, "Save is not offered for a change nobody made")
        assertTrue(offeredOf(field("duration"), dive, draft).locked)
    }

    @Test
    fun `each kind of field is edited its own way`() {
        assertEquals(Kind.NUMBER, kindOf(field("max_depth")))
        assertEquals(Kind.CLOCK, kindOf(field("duration")))
        assertEquals(Kind.RATING, kindOf(field("rating")))
        assertEquals(Kind.WHOLE, kindOf(field("dive_number")))
        assertEquals(Kind.DATE, kindOf(field("start_date")))
        assertEquals(Kind.YES_NO, kindOf(field("deco")))
        assertEquals(Kind.REFERENCE, kindOf(field("dive_site")))
        assertEquals(Kind.KEY, kindOf(field("primary_profile")))
        assertEquals(Kind.CHOICE, kindOf(Types.DIVE_SITE["water_type"]!!))
        assertEquals(Kind.SUGGESTED, kindOf(Types.DIVE_SITE["entry"]!!), "offered, not enforced")
        assertEquals(Kind.LONG_TEXT, kindOf(field("remarks")))
        assertEquals(Kind.NONE, kindOf(profile()["depth"]!!), "a series is read on the graph")
    }

    @Test
    fun `a key reference into another item is typed, not chosen from a list`() {
        // The entries are another dive's, so this form has no list to offer and would have asked
        // the profile for a collection profiles do not have. That threw, and opening the form on
        // any dive with a recording took the window with it.
        assertEquals(Kind.TEXT, kindOf(profile()["previous_profile"]!!))
        assertEquals(Kind.KEY, kindOf(field("primary_profile")), "its own are still chosen")
    }

    @Test
    fun `every list a form offers keys from is one the edited item has`() {
        // The general case of the crash above: the form reads the collection off the item it is
        // editing or the nearest owner holding one, so a key field chosen from a list must name a
        // list that type or an owner declares. Walked through everything a dive holds, owned items
        // inside owned items included.
        val seen = HashSet<String>()
        fun walk(type: yemoja.data.ItemDescription, owners: List<yemoja.data.ItemDescription>) {
            if (!seen.add(type.name)) return
            val arranged = arrangedOf(type, editing = true)
            for (each in arranged.plain) {
                val key = each as? yemoja.data.KeyReferenceDescription ?: continue
                if (kindOf(key) != Kind.KEY) continue
                assertTrue(
                    (owners + type).any { it[key.collection] != null },
                    "${type.name}.${key.name} offers keys from ${key.collection}, which neither a" +
                        " ${type.name} nor what holds it has",
                )
            }
            for (inset in arranged.insets) walk(inset.description, owners + type)
        }
        walk(Types.DIVE, emptyList())
        assertTrue("profile" in seen && "gas_source" in seen, "the walk reached a plan's cylinders")
        assertTrue("runtime_line" in seen, "and a plan's lines, which name those cylinders")
    }

    private fun profile() = (field("profiles") as yemoja.data.OwnedItemDescription).description

    @Test
    fun `what is worked out is not edited, and what is worked out unless told otherwise is`() {
        assertTrue(!editable(field("name")), "a dive's name is its id")
        assertTrue(editable(field("max_depth")) && overrideable(field("max_depth")))
        assertTrue(editable(field("rating")) && !overrideable(field("rating")))
    }

    @Test
    fun `a value is edited as the text a file holds it as, a time as a clock`() {
        assertEquals("@blue", textOf(field("dive_site"), yemoja.data.Reference.Identified("blue")))
        assertEquals("Jo", textOf(field("buddies"), yemoja.data.Reference.OneOff("Jo")))
        assertEquals("61:16", textOf(field("duration"), 3676.0))
        assertEquals("12.345", textOf(field("max_depth"), 12.345), "every digit the file holds")
        assertEquals("1.234", textOf(Types.GEAR["buoyancy"].let { it as yemoja.data.OwnedItemDescription }.description["mass"]!!, 1.234))
        assertEquals("", textOf(field("max_depth"), null))
    }

    @Test
    fun `a clock typed is seconds given, and a bare number is minutes`() {
        assertEquals("3676", givenOf(Kind.CLOCK, "61:16"))
        assertEquals("2700", givenOf(Kind.CLOCK, "45"))
        assertEquals("-60", givenOf(Kind.CLOCK, "-1:00"))
        // Not a clock, so it is left as typed for the model to refuse.
        assertEquals("1:75", givenOf(Kind.CLOCK, "1:75"))
        assertNull(givenOf(Kind.CLOCK, "  "), "nothing typed is the field cleared")
        assertEquals("12.3", givenOf(Kind.NUMBER, " 12.3 "))
    }

    @Test
    fun `a list's entries are edited as texts`() {
        val buddies = (dive.read("buddies") as yemoja.data.Result.Usable<*>).value
        assertEquals(listOf("@anna", "Jo"), entriesOf(field("buddies"), buddies))
    }

    @Test
    fun `a draft becomes one write per field changed, a list as its entries`() {
        val draft = Draft()
        assertTrue(draft.isEmpty)
        draft.put(dive, "max_depth", "12.3")
        draft.put(dive, "buddies", listOf("@anna"), listOf("@anna"))
        draft.put(dive, "rating", null, null)
        val writes = draft.writes().map { it as Change.Write }.associateBy { it.field }
        assertEquals(setOf("max_depth", "buddies", "rating"), writes.keys)
        assertEquals(Stored.Leaf("12.3"), writes.getValue("max_depth").given)
        assertTrue(writes.getValue("buddies").given is Stored.Elements)
        assertNull(writes.getValue("rating").given, "a clearing is nothing given")
    }

    @Test
    fun `an entry left blank is not written`() {
        val draft = Draft()
        val shown = listOf("@anna", "", "  ")
        draft.put(dive, "buddies", shown, shown.map { givenOf(Kind.REFERENCE, it) })
        val write = draft.writes().single() as Change.Write
        assertEquals(Stored.Elements(listOf(Stored.Leaf("@anna"))), write.given)
    }

    @Test
    fun `an empty entry already in the file is found to be written away`() {
        val store = MemoryFileStore(
            mapOf(
                "gear.json" to """{"fins": {"name": "Fins"}}""",
                "gear_set.json" to """{"kit": {"name": "Kit", "items": ["@fins", ""]}, "tidy": {"name": "Tidy", "items": ["@fins"]}}""",
            ),
        )
        val set = LogbookReader.read(store, Types.ALL)
        val write = blankEntriesOf(set["kit"]!!).single()
        assertEquals("items", write.field)
        assertEquals(Stored.Elements(listOf(Stored.Leaf("@fins"))), write.given)
        assertTrue(blankEntriesOf(set["tidy"]!!).isEmpty())
    }

    @Test
    fun `an empty entry in a block is found too`() {
        val store = MemoryFileStore(mapOf("dive/d#0.json" to """{"gear": {"items": ["", "@fins"]}}"""))
        val dive = LogbookReader.read(store, Types.ALL)["d#0"]!!
        assertEquals(listOf("items"), blankEntriesOf(dive).map { it.field })
    }

    @Test
    fun `the model's refusal is known before anything is saved`() {
        val draft = Draft()
        draft.put(dive, "max_depth", "deep")
        assertTrue(draft.refusalOf(dive, "max_depth")!!.isNotEmpty())
        draft.put(dive, "max_depth", "12.3")
        assertNull(draft.refusalOf(dive, "max_depth"))
        assertNull(draft.refusalOf(dive, "rating"), "not drafted, nothing to refuse")
    }

    @Test
    fun `a field of an owned item is drafted on that item, told apart by identity`() {
        val draft = Draft()
        val read = (dive.read("profiles") as yemoja.data.Result.Usable<*>).value
        @Suppress("UNCHECKED_CAST")
        val profiles = read as Map<String, yemoja.data.Element<Any>>
        val entry = (profiles.getValue("p") as yemoja.data.Element.Usable).value
        val p = entry as yemoja.data.OwnedItem
        draft.put(p, "remarks", "cold")
        assertTrue(draft.changed(p, "remarks"))
        assertTrue(!draft.changed(dive, "remarks"))
        assertEquals(p, (draft.writes().single() as Change.Write).item)
    }

    @Test
    fun `a collection is changed whole, without the entry taken out or with one added`() {
        val two = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "dive/2026-06-22#0.json" to
                        """{"gas_sources": {"tank_1": {"gas_type": "EAN32"}, "tank_2": {}}}""",
                ),
            ),
            Types.ALL,
        )["2026-06-22#0"]!!
        val without = withoutEntry(two, "gas_sources", "tank_2")
        assertEquals(listOf("tank_1"), without.members.keys.toList())
        val kept = without.members.getValue("tank_1") as Stored.Members
        assertEquals("EAN32", (kept.members.getValue("gas_type") as Stored.Leaf).value)
        val (key, with) = withEntry(two, "gas_sources")
        assertEquals("gas", key, "what a gas source holding nothing is called")
        assertEquals(listOf("tank_1", "tank_2", "gas"), with.members.keys.toList())
    }

    @Test
    fun `every draft on an entry is dropped when the entry is no longer the one held`() {
        val draft = Draft()
        val (_, tank) = keyedEntriesOf(dive, "profiles").single()
        draft.put(tank, "remarks", "cold")
        draft.put(dive, "rating", "8")
        draft.dropAll(tank)
        assertTrue(!draft.changed(tank, "remarks"))
        assertTrue(draft.changed(dive, "rating"))
    }

    @Test
    fun `an entry that will not read is written back as it was, not left out`() {
        val odd = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "dive/2026-06-22#0.json" to
                        """{"gas_sources": {"tank_1": {"gas_type": "EAN32"}, "tank_2": "oops", "tank_3": {}}}""",
                ),
            ),
            Types.ALL,
        )["2026-06-22#0"]!!
        val without = withoutEntry(odd, "gas_sources", "tank_3")
        assertEquals(listOf("tank_1", "tank_2"), without.members.keys.toList())
        assertEquals(Stored.Leaf("oops"), without.members["tank_2"])
        val (_, with) = withEntry(odd, "gas_sources")
        assertEquals(Stored.Leaf("oops"), with.members["tank_2"])
    }
}

/*
 * Beginning a singular owned item that the logbook has none of.
 * See ../../../../../../gui/doc.md — `GUI-29`.
 */
class MakingFromAReferenceTest {

    @Test
    fun `a name nothing answers to offers to make one, named as the type is`() {
        assertEquals("New dive site: \"Blue Hole\"", makingSaid(Types.DIVE_SITE, "Blue Hole"))
        assertEquals("New person: \"Anna\"", makingSaid(Types.PERSON, " Anna "), "trimmed")
        assertEquals(
            "New dive site: type a name",
            makingSaid(Types.DIVE_SITE, null),
            "offered with nothing typed, saying what it needs",
        )
    }

    @Test
    fun `keeping a name and making an item are two lines, and only one field takes both`() {
        assertEquals("Keep \"John\" as a name only", keepingSaid("John"))
        assertEquals("Keep as a name: type one", keepingSaid(" "))
        val buddies = Types.DIVE["buddies"] as yemoja.data.ReferenceDescription
        assertEquals(true, buddies.oneOffAllowed, "a buddy may be a name and nothing else")
        val site = Types.DIVE["dive_site"] as yemoja.data.ReferenceDescription
        assertEquals(true, site.oneOffAllowed, "a quarry dived once is a name, as a buddy may be")
        val trip = Types.DIVE["dive_trip"] as yemoja.data.ReferenceDescription
        assertEquals(false, trip.oneOffAllowed, "a trip gathers dives, so it has to be an item")
    }
}

class BegunTest {

    private fun logbook(vararg files: Pair<String, String>): Universe {
        val store = MemoryFileStore(mapOf(*files))
        return Universe(LogbookReader.read(store, Types.ALL), null, store, null, null)
    }

    @Test
    fun `an item is made from what was typed, so its id is minted from that`() {
        // An id is minted once, at creation, and nothing renames it afterwards. Making the item
        // before the form is filled in would call every one of them unknown_person. `GUI-35`.
        val held = logbook()
        val draft = Draft()
        val making = ItemReader.read(
            Types.PERSON,
            Stored.Members(emptyMap()),
            held.logbook,
            yemoja.data.Units.DEFAULT,
        )
        draft.put(making, "first_name", "Anna")
        draft.put(making, "last_name", "Devries")
        val done = assertIs<Outcome.Done>(
            held.change(Operation.EDIT, Change.Add(Types.PERSON, draft.fieldsOf(making))),
        )
        assertEquals(listOf("anna_devries"), done.added)
    }

    @Test
    fun `a block begun inside an item being made folds into the fields that make it`() {
        val held = logbook()
        val draft = Draft()
        val making = ItemReader.read(
            Types.GEAR,
            Stored.Members(emptyMap()),
            held.logbook,
            yemoja.data.Units.DEFAULT,
        )
        draft.put(making, "name", "Wing blue")
        val buoyancy = draft.begin(making, making.description["buoyancy"] as OwnedItemDescription)
        draft.put(buoyancy, "mass", "2.4")
        val fields = draft.fieldsOf(making)
        assertEquals(setOf("name", "buoyancy"), fields.keys, "there is no owner to write onto yet")
        val done = assertIs<Outcome.Done>(
            held.change(Operation.EDIT, Change.Add(Types.GEAR, fields)),
        )
        val made = held.logbook[done.added.single()]!!
        val block = (made.read("buoyancy") as Result.Usable).value as OwnedItem
        assertEquals(2.4, (block.single<Double>("mass") as Result.Usable).value)
    }

    @Test
    fun `a block the form began writes nothing while nothing is typed into it`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val draft = Draft()
        val inset = suit.description["buoyancy"] as OwnedItemDescription
        draft.begin(suit, inset)
        assertEquals(emptyList(), draft.writes(), "an empty block is not a change")
    }

    @Test
    fun `a block the form began lands whole once a field is typed into it`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val draft = Draft()
        val inset = suit.description["buoyancy"] as OwnedItemDescription
        val block = draft.begin(suit, inset)
        draft.put(block, "mass", "4.2")
        val write = draft.writes().single() as Change.Write
        assertEquals("buoyancy", write.field, "one write, of the block onto its owner")
        assertTrue(write.item === suit)
        val members = (write.given as Stored.Members).members
        assertEquals(listOf("mass"), members.keys.toList(), "holding what was typed and no more")
    }

    @Test
    fun `a cylinder is chosen from the cylinders, and a buddy from everybody`() {
        val held = LogbookReader.read(
            MemoryFileStore(
                mapOf(
                    "gear.json" to """{"twelve": {"name": "Twelve", "category": "cylinder"},
                        "reg": {"name": "Regulator", "category": "regulator"},
                        "stage": {"name": "Stage", "category": "Cylinder"},
                        "loose": {"name": "Loose"}}""",
                    "person.json" to """{"anna": {"first_name": "Anna"}}""",
                ),
            ),
            Types.ALL,
        )
        val source = (Types.DIVE["gas_sources"] as OwnedItemDescription).description
        val cylinder = source["cylinder"] as yemoja.data.ReferenceDescription
        assertEquals(
            listOf("stage", "twelve"),
            candidatesOf(held, source, cylinder).map { it.id }.sorted(),
            "the category read without regard to case",
        )
        val buddies = Types.DIVE["buddies"] as yemoja.data.ReferenceDescription
        assertEquals(listOf("anna"), candidatesOf(held, Types.DIVE, buddies).map { it.id })
    }

    @Test
    fun `an offset is typed and read as hours and minutes with a sign`() {
        // As minutes and seconds two hours would read 120:00. `LOGIC-32`.
        val zone = Types.DIVE["time_zone_offset"]!!
        assertEquals(Kind.OFFSET, kindOf(zone))
        assertEquals(Kind.CLOCK, kindOf(Types.DIVE["duration"]!!), "a length of time is a clock")
        assertEquals("+2:00", textOf(zone, 7200.0))
        assertEquals("-3:30", textOf(zone, -12600.0))
        assertEquals("+0:00", textOf(zone, 0.0))
        assertEquals("7200", givenOf(Kind.OFFSET, "+2:00"))
        assertEquals("-12600", givenOf(Kind.OFFSET, "-3:30"))
        assertEquals("19800", givenOf(Kind.OFFSET, "5:30"))
        assertEquals("-5400", givenOf(Kind.OFFSET, "-1.5"), "a bare number is hours")
        assertEquals("2:75", givenOf(Kind.OFFSET, "2:75"), "not an offset, and left for the model")
    }

    @Test
    fun `closing the form forgets what was typed, and the blocks it began`() {
        // A cancelled edit reopened with its values still typed in, and Save offered them.
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val draft = Draft()
        val inset = suit.description["buoyancy"] as OwnedItemDescription
        val block = draft.begin(suit, inset)
        draft.put(block, "mass", "4.2")
        draft.put(suit, "name", "Wetsuit")
        draft.clear()
        assertTrue(draft.isEmpty)
        assertEquals(emptyList(), draft.writes())
        assertTrue(draft.begin(suit, inset) !== block, "a block begun afterwards is a new one")
    }

    @Test
    fun `beginning the same block twice gives the same one back`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val draft = Draft()
        val inset = suit.description["buoyancy"] as OwnedItemDescription
        assertTrue(draft.begin(suit, inset) === draft.begin(suit, inset), "one block, not two")
    }

    @Test
    fun `writing an empty block gives an item one it did not have`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        assertEquals(Result.Absent, suit.read("buoyancy"), "nothing to fill in yet")
        val done = held.change(
            Operation.EDIT,
            Change.Write(suit, "buoyancy", Stored.Members(emptyMap())),
        )
        assertTrue(done is Outcome.Done, "an empty block is a shape, not a value")
        val begun = held.logbook["suit"]!!.read("buoyancy")
        assertTrue(begun is Result.Usable, "and now there is one")
        val buoyancy = (begun as Result.Usable).value as OwnedItem
        assertEquals(Result.Absent, buoyancy.read("mass"), "empty, with its fields to fill in")
        assertTrue(
            buoyancy.description.fields.any { it.name == "compressible_fraction" },
            "including the ones that were unreachable",
        )
    }

    @Test
    fun `a field written into the begun block lands`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        held.change(
            Operation.EDIT,
            Change.Write(held.logbook["suit"]!!, "buoyancy", Stored.Members(emptyMap())),
        )
        val buoyancy = (held.logbook["suit"]!!.read("buoyancy") as Result.Usable).value as OwnedItem
        val done = held.change(Operation.EDIT, Change.Write(buoyancy, "mass", Stored.Leaf(4.2)))
        assertTrue(done is Outcome.Done)
        val read = (held.logbook["suit"]!!.read("buoyancy") as Result.Usable).value as OwnedItem
        assertEquals(4.2, (read.single<Double>("mass") as Result.Usable).value)
    }

    @Test
    fun `a block the form began belongs to the item it was begun on`() {
        // So what is worked out from the item above it reads in the form as it does on the card.
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val block = Draft().begin(suit, suit.description["buoyancy"] as OwnedItemDescription)
        assertTrue((block as yemoja.data.OwnedItem).parent === suit)
        assertTrue(block.set === held.logbook)
    }

    @Test
    fun `an entry added to an item being made is made with it, what was typed into it included`() {
        val held = logbook()
        val draft = Draft()
        val making = ItemReader.read(
            Types.DIVE,
            Stored.Members(emptyMap()),
            held.logbook,
            yemoja.data.Units.DEFAULT,
        )
        // The form's own +, which writes the collection onto the item at once.
        val (key, written) = withEntry(making, "gas_sources")
        assertIs<Outcome.Done>(held.change(Operation.EDIT, Change.Write(making, "gas_sources", written)))
        val entry = keyedEntriesOf(making, "gas_sources").single().second
        draft.put(entry, "gas_type", "EAN32")
        draft.put(making, "start_date", "2026-06-22")
        val done = assertIs<Outcome.Done>(
            held.change(Operation.EDIT, Change.Add(Types.DIVE, draft.fieldsOf(making))),
        )
        val dive = held.logbook[done.added.single()]!!
        val source = keyedEntriesOf(dive, "gas_sources").single()
        assertEquals(key, source.first)
        assertEquals("EAN32", (source.second.read("gas_type") as Result.Usable).value.toString())
    }

    @Test
    fun `a shut block says the first few things it holds, and nothing where it holds none`() {
        val held = logbook(
            "dive/2026-06-22#0.json" to """{"environment": {"current": "hard", "visibility": 10,
                "air_temperature": 24, "bottom_temperature": 18, "remarks": "Green and cold."}}""",
            "dive/2026-06-23#0.json" to """{"environment": {}}""",
        )
        fun environmentOf(id: String): yemoja.data.Item =
            (held.logbook[id]!!.read("environment") as Result.Usable).value as yemoja.data.Item
        val said = summaryOf(environmentOf("2026-06-22#0"))!!
        assertTrue(said.startsWith("Current Hard · Visibility 10 m"), said)
        assertEquals(4, said.split(" · ").size, "the first four, a line being a line")
        assertEquals(null, summaryOf(environmentOf("2026-06-23#0")))
    }

    @Test
    fun `what the model works out is previewed from the form, and the logbook is left as it was`() {
        val held = logbook(
            "dive/2026-06-01#0.json" to
                """{"start_date": "2026-06-01", "start_time": "10:00:00", "duration": 3600}""",
            "dive/2026-06-01#1.json" to
                """{"start_date": "2026-06-01", "start_time": "14:00:00", "duration": 1800, "buddies": ["Anna"]}""",
        )
        val dive = held.logbook["2026-06-01#1"]!!
        fun stored(field: String): Any? = (dive.read(field) as? Result.Usable)?.value
        assertEquals(10800.0, stored("surface_interval"))
        assertEquals(1, stored("buddy_count"))

        val draft = Draft()
        draft.put(dive, "start_time", "16:00:00")
        draft.put(dive, "buddies", listOf("Anna", "Bo"))
        val preview = Preview.of(dive, draft.drafted(), draft)!!
        fun previewed(field: String): Any? = (preview.resultOf(emptyList(), field) as? Result.Usable)?.value
        // From the first dive's end, and not from this dive as the logbook still holds it.
        assertEquals(18000.0, previewed("surface_interval"))
        assertEquals(2, previewed("buddy_count"))
        assertEquals(10800.0, stored("surface_interval"), "nothing was written")
        assertEquals(1, stored("buddy_count"))
        assertTrue(held.logbook["2026-06-01#1"] === dive, "and the logbook holds the item it held")
    }

    @Test
    fun `a field of a block is previewed where the block is, begun or held`() {
        val held = logbook("gear.json" to """{"suit": {"name": "Drysuit", "category": "suit"}}""")
        val suit = held.logbook["suit"]!!
        val draft = Draft()
        val block = draft.begin(suit, suit.description["buoyancy"] as OwnedItemDescription)
        assertEquals(listOf("buoyancy"), pathTo(suit, block, draft))
        assertEquals(emptyList(), pathTo(suit, suit, draft))
        draft.put(block, "mass", "4.2")
        // It reads, with the block the form began laid in where it would land.
        assertTrue(Preview.of(suit, draft.drafted(), draft) != null)
    }
}
