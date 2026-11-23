# Data layer — JSON source

Implements the contracts in [../doc.md](../doc.md) by keeping the logbook as plain
JSON files on disk.

## Why this source exists

Two project goals meet here:

- **Human readable and hand maintainable.** Someone with a text editor must be able
  to read a dive, correct a typo, and have the app accept the result.
- **Works offline.**

On top of those, the storage system is expected to provide versioning, syncing,
backup and conflict resolution. What each of those means is specified in
[requirements.md](requirements.md); this document covers how they are satisfied.

## Layout

A logbook is a **folder**, versioned as a whole — except `settings.local.json`, which
belongs to one installation and is excluded from syncing, backup and history alike. At
its root sits **`yemoja.json`**, saying whose logbook it is and which
[libraries](../libraries.md) it uses. Settings sit beside it in their own files; see
`JSON-3`.

**Nothing in a logbook is a path.** Libraries are named and the application resolves
them; a logbook's own items live under fixed names — `dive/` or `dive.json` — and are
found by looking rather than by being declared. A path is the one thing that can point
outside the folder, and a logbook that does not contain itself cannot be copied, synced,
or turned into a repository: `../../../person.json` survives on the machine that wrote
it and nowhere else.

[Referenceable items](../doc.md) are stored one of two ways, chosen per logbook:

- **Grouped by type** — one file holding every dive, one holding every buddy.
- **One file per item** — a directory per type, a file per item inside it.

Neither is declared. Each type lives under a fixed name and the application uses whichever
of the two is there, which is `JSON-21` — an earlier draft of this section had `yemoja.json`
declaring the layout, and it does not. What that decision keeps is the part worth keeping: a
logbook can be reorganised without the application changing, and different types can be
stored differently — many large dives one per file, a handful of buddies grouped.

[Owned items](../doc.md) belong to their owner. Whether that means physically
inside the owner's file is a separate question: a dive profile is owned by its dive
but is far larger than the rest of it, and grouping every dive into one file would
make that file unusable by hand — which is the point of the format.

## Versioning

Yemoja keeps its own history, inside the logbook folder, in the same readable JSON as
everything else. There is no version control system underneath and no native library on
any platform.

That is not the obvious choice, so the reasoning is worth keeping. Git was the
candidate, and three of the four things it is normally chosen for do not apply here:

- **Its merge is excluded** by [requirement 4](requirements.md) — conflicts are resolved
  with rules that understand what a dive is, and with the user, not by a textual merge.
- **Its attribution is the wrong shape.** Requirement 1 wants to know which installation
  and which kind of operation produced a change. Git offers an author, an address and a
  message, so that metadata would have to be encoded by hand anyway.
- **Its transport only helps with git remotes.** Sync goes through whatever location the
  user provides, and a `.git` directory carried by a file-sync service is a well-known
  way to corrupt a repository.

What remains is genuine — content-addressed integrity, parent-linked history, and files
readable by tools that will certainly outlive this project. It was not enough to justify
a native dependency on five platforms resting on a single maintained binding whose
predecessor has been untouched since 2023.

Scale is what makes writing it reasonable. A logbook is small: twenty dives is about
forty kilobytes. Keeping every superseded version of every item for a lifetime of
diving stays in single-digit megabytes, so the compression and packing that a version
control system exists to provide buy nothing here.

### The journal

The journal is a list of **changesets**. A changeset is one thing the user did, and it
holds the **actions** that carried it out:

```json
[
  {
    "when": "2026-02-23T19:40:00+01:00",
    "installation": "desktop",
    "operation": "download",
    "actions": [
      {
        "dive": "@2026-02-23#0",
        "add": { }
      }
    ]
  },
  {
    "when": "2026-02-24T08:12:00+01:00",
    "installation": "phone",
    "operation": "edit",
    "actions": [
      {
        "person": "@jacques_cousteau",
        "edit": {"birthday": ["1920-12-03", "1923-11-07"]}
      }
    ]
  }
]
```

A changeset records three things about its origin, which is what makes *where did this
come from* answerable: **when** it happened, **which installation** did it, and **what
kind of operation** it was — a manual edit, a dive computer download, an import, a sync.
All three are known at the moment of the change and none has to be asked for.

It also carries a **sequence number of its own installation's making**, which is what
orders the journal. Within one installation that order is certain. Merging two journals
interleaves them by recorded time, which is only as good as the clocks were — and that
turns out not to matter much. A wrong interleaving changes the outcome only for two
changes to the *same field*, and those are conflicts, already found and resolved by rule
or by asking. Changes to different things commute, so the order they end up in is
immaterial.

Nothing more elaborate is used. A logical clock would order them correctly whatever the
clocks said, at the cost of putting a number in every changeset that means nothing to
anyone reading the file — which is a poor trade in a format whose point is being legible
by hand.

Every action can be applied in either direction. An `edit` carries only the fields that
changed, each as the value before and the value after. An `add` and a `delete` carry the
whole item, because that is what reversing them needs. Undo and redo are therefore the
same machinery run in opposite directions, and nothing outside the journal has to know
how to invert anything. Reversing a changeset is reversing its actions, backwards.

**Every change to the logbook belongs to exactly one changeset**, including a single
edit of a single field, which becomes a changeset holding one action. The uniformity is
worth the small overhead: the unit the user undoes is the unit the file is made of.

Two things follow from grouping this way, and both were required anyway. A download or
an import is *one* labelled thing to review and revert rather than four hundred, which
is what [reconciliation](../../logic/reconciliation.md) depends on. And attribution —
when, on which installation, by which kind of operation — is written once per changeset
instead of on every action, which is what `REQ-1` asks for and where it now lives.

This also settles what the journal stores and how conflicts are compared: both work in
fields, so two installations editing different fields of one dive is not a conflict at
all.

**An action can reach inside an item.** A field on the item is named plainly; a field
within a singular owned item is named by a path; an entry in a keyed collection is named
by the key it sits under, which is a path segment like any other:

```json
[
  {
    "when": "2026-03-01T10:00:00+01:00",
    "installation": "desktop",
    "operation": "edit",
    "actions": [
      {
        "person": "@anna_devries",
        "edit": {
          "medical.body_mass": [64, 63],
          "courses.k3.date": ["2022-08-20", "2022-08-21"]
        }
      }
    ]
  }
]
```

Addressing by key rather than by position is what lets actions be reordered and dropped
at all: the second course is only the second course until something moves.

**Actions do not generally commute**, which matters because rearranging and dropping
them is wanted. Two actions may be reordered safely when they touch different items,
or different fields of the same item. Everything else has a dependency: an `edit`
after an `add` of the same item needs that `add`; an `edit` before a `delete` is
undone by it. Removing or moving an action outside the safe set has to be refused or
made to cascade, and which of those is `JSON-13`.

What has to be built, and is not free:

- An append-only journal of changes, recording what changed, when, on which
  installation, and by which kind of operation.
- Superseded content, kept so that a value can actually be restored rather than merely
  described.
- Ordering that survives two installations editing while apart, since wall-clock time
  from two devices cannot be trusted to agree.
- Merging two journals on sync. The journal travels with the items — see `REQ-4` — so
  an installation can account for a change made anywhere, including one that arrived
  from elsewhere. That is the point of keeping history at all, and it is also the hardest
  part of this design: two journals that diverged have to become one, and the order they
  end up in has to be defensible.
The journal is never compacted and nothing is ever discarded from it. The arithmetic
allows that comfortably: a changeset is a few hundred bytes, so even a user making
twenty changes a week accumulates well under a megabyte a year — less, over twenty years,
than a single dive's profile. An application whose purpose is answering *what happened*
should not be quietly forgetting on a schedule.

## Ids and references

An item's id is its **key**, and the key comes from where the item is
stored: the file name when each item has its own file, or the key it sits under
when several share one.

```json
// person.json
{
  "anna_devries": { }
}
```

```json
// dive/2026-04-28#0.json
{
  "buddies": ["@anna_devries"]
}
```

A **reference** is the key prefixed with `@`. A value in the same position *without*
`@` is a [one-off](../doc.md) — a plain value asserting no id:

```json
{
  "buddies": ["john"]
}
```

### What follows from id being the key

Keys are readable and hand-editable, which is the point of the format. Two
consequences come with that:

**Renaming is a data change — but not to the item.** The item itself contains no
mention of its key, so renaming rewrites the container and every reference to it, and
leaves the item's own content untouched. That is workable, since changes group into
a single revertible unit, see [requirements.md](requirements.md) — but it has to be an
operation the application performs, not something a user does in a text editor and
hopes.

**A key is a handle, not a value.** Where a key encodes content — a dive keyed
`2026-04-28#0` — the item itself still holds the authoritative version of that
content, at full precision and with a time and offset the key cannot carry. Correcting
a dive's date changes the item and leaves the key alone. A key may therefore drift
from what it appears to say, which is the price of references that do not break.

For the same reason the index within a day is *assignment order* — the first dive
logged that day — and is never re-sorted. Otherwise discovering a forgotten earlier
dive would renumber its neighbours and break every reference to them.

## Scope

- The on-disk layout: which item goes in which file, and how files are named.
- The canonical serialised form — the exact formatting rules that make a file
  deterministic, so that two writes of the same data are byte-identical and diffs
  stay minimal.
- How a schema version is recorded in a file and how an older or newer file is
  handled on read.
- Versioning, syncing, backup and conflict resolution, as specified in
  [requirements.md](requirements.md).
- Tolerating hand edits: reformatting, unknown fields, and changes made while the
  app was not running.

## Reading

Everything here is in `src/commonMain/kotlin/yemoja/data/json/`, but for `DiskFileStore`, which
names Okio and so lives in `src/javaMain`.
`FileStore` and `DiskFileStore` are files rather than JSON, but what they are asked is this
format's question — which files hold a type, given that one is a `.json` file or a folder of
them — so they sit with it and not at the layer's root. `DATA-86` argues the dependency.

`LogbookReader` starts at `yemoja.json`, which names the libraries the logbook uses; a
logbook without one reads as a logbook declaring none, since whether the file is required has
never been settled and being strict would make a folder of dives unreadable for want of a file
saying only what it has none of. Nothing reads the owner it also declares.

Two readers, both ours. `LogbookReader` turns
a logbook's files into a set of items. *Which* files those are is the store's to answer, by
the convention `JSON-21` settles and with nothing declaring the layout; this turns each of
them into items, whether it is one item named by its file or many under their own ids. `Json`
turns one text into a tree, and everything below is about that one.

It builds a `Stored` tree — the data layer's own, not one of this source's — and knows
nothing about fields: `"max_depth": "deep"` reads happily as a string and is refused later
by the description, which is the division `DATA-64` draws. Building the layer's tree rather
than a JSON-shaped one is what lets the walk from a description to an item's fields be
written once instead of once per source.

**No library.** JSON is a small grammar and the reader is about three hundred lines, which
buys the bottom layer keeping its promise of no dependencies. The deciding argument was
not the reader, though — it was the writer. This format wants a settled field order so that
saving a file nobody edited produces no diff, and a general-purpose writer offers its own
formatting rather than ours, so the writer was always going to be ours. The reader is the
smaller half of a job already begun.

**A whole number is told from a fraction.** `7` becomes a 64-bit integer and `7.0` a
double, because a whole number field must refuse `7.0` while a number field accepts `7`,
and the fixtures are full of whole-looking numbers in number fields. Nothing is needed to
carry the distinction: the two are different types already. **A number this machine cannot
hold** — a whole one past 64 bits, a fraction past the largest double — is kept as the digits it
was written as, `Digits`, so it is judged where fields are judged rather than stopping the file,
and its digits go back unchanged and unquoted. A field expecting a whole number refuses it; one expecting a number reads
it if it can. It was refused in the reader once, which cost the whole logbook for one field,
against `DATA-77`.

**A null is carried, not refused**, as a leaf holding nothing. A reader does not know what
a field is, so what a null means — most likely that the field is absent — belongs to
whatever reads against a description. No file in the fixtures or the libraries contains
one.

**Nothing is rendered back into text on the way in.** A boolean and a number reach a
description as a boolean and a number, and only a date, a gas, a reference and the rest
arrive as strings, because JSON has no such thing. Rendering `false` back to `"false"` so
that a description could parse it would make `"deco": "false"` and `"deco": false` the same
value, which the format says they are not.

**Two forgivenesses, in the reading only, and the writer offers neither.** A trailing comma
after the last member or element, so that deleting a line does not break the line above it.
And a byte order mark at the start, because editors on Windows leave one, nobody can see it,
and refusing it would point at a brace that looks perfectly correct. Everywhere else a byte
order mark is an ordinary character and the text rules refuse it.

**What it refuses beyond the grammar.** A name given twice, since this format keys items by
id and two members of one name is a real mistake rather than an undefined one. And nesting
beyond sixty-four deep, so that a corrupt file of nothing but brackets is reported instead
of exhausting the stack.

All forty-two files in `fixtures/` and `libraries/` are strict JSON, so nothing yet depends on
either forgiveness.

## Not in scope

Anything another source would also need — that belongs one level up.

The format as a *user* encounters it — what to type, and where it goes — is documented
in the user manual, `manual/data-format.md`, which owns it; what each field *means* is
`manual/data-fields.md`. This document covers why the format is as it is and what
follows from it.

## Open questions

To settle when we discuss architecture:

- **JSON-13 — When an action or a changeset may be moved or dropped.** Two actions commute
   if they touch different items, or different fields of one item; outside that they
   depend on each other. Either the journal refuses a change that would break a
   dependency, or it cascades to whatever depended on it. This is the ground operational
   transforms and CRDTs occupy, and the rule is worth borrowing rather than inventing.
- **JSON-16 — How an absent field is written in a before-and-after pair.**
   Nulls are never stored and absent means absent, so `null` is not available to mean
   "this field did not exist". Adding a field and changing one must still be told
   apart.
- **JSON-27 — How a logbook says it is open for editing.** *Settled, for now:* **it does not.**
  *Withdrawn on 2026-10-01; what follows records the lock as it was, for when it returns.*

  The lock was taken out at the author's word. Nothing keeps two windows, or a window and a phone
  sharing a synced folder, from having one logbook open at once, and where both write, the last
  file written is the one kept. A lock left behind had been refusing the next opening after every
  crash, and on a phone after every time Android ended the app.

  *As it stood:* **a file inside it, `.yemoja.lock`, that says what took it.** *Revised from a
  folder beside it, below.*

  *Revised:* **inside the logbook, so a sync carries it.** A phone is granted the folder it is
  given and nothing beside it, so a lock beside the logbook was out of its reach, `AND-5`. And a
  phone and a desktop sharing one synced folder are exactly the two windows a lock exists to keep
  apart, which a lock beside the folder never told each other about. So the lock moved inside, on
  every platform, and is reached through the logbook's own store. The reader asks for files by
  type and never reads it.

  Two things went with the folder. **It is no longer atomic**: making a folder was the test and
  the setting in one step, and writing a file is not, so the file is read back once written and
  the lock held only where it still names this holder. Two windows starting in the same instant
  can still race between looking and writing. **And a phone takes over its own**: Android runs
  one copy of an app and ends it without warning, so a lock bearing the name that install took it
  under is one it left, and is taken over. A desktop never does, two windows on one machine being
  possible.

  What follows is the decision as first made, kept for the reasoning it answered.

  A folder rather than a file because making one is the one thing every file system does
  atomically: two windows racing for one logbook get one winner and one refusal, with no moment
  where both believe they hold it. Beside the logbook rather than in it for the reason `.import`,
  `.proposed` and `.agent` are: the logbook stays the reader's dives and nothing else, and a
  sync that carries the folder does not carry a lock from another machine with it.

  **A lock nobody released stays until somebody removes it.** Nothing portable can tell a window
  that crashed from one still running, so the refusal says where the folder is and the manual
  says to delete it. A file-system lock that dies with its process would be better, and is not
  available to every platform this is meant to reach.

  A logbook that will not read is not held: the lock is taken before the files are read and
  released again if reading refuses, so a window that never opened leaves nothing behind.

- **JSON-26 — What a writer works from.** *Settled:* **the file it is about to replace**, not
   the item set.

   Two things a reader does not keep are still in the file, and a writer needs both. **What
   units it is written in**: `LogbookReader` holds them only while converting and discards
   them, so nothing above knows a file was written in feet, and a writer without them would
   quietly turn an imperial logbook metric — which is exactly what `DATA-76` exists to
   prevent. **Which items are the logbook's own**: a set holds the logbook's items and every
   library's together, with no mark to tell them apart, so a writer rebuilding `region.json`
   from `allOf` would copy all 350 supplied regions into somebody's own logbook.

   Reading the file answers both and costs one read of a small file. It was reached by looking
   for a place to record provenance and finding that the file already is one.

   What follows is worth as much as what was asked for. Every item the writer did not touch
   goes back as the raw it was read as, so a save changes only what changed — a newer version's
   fields included, and a value that would not read, which `DATA-50` keeps the raw of precisely
   so it can be shown and now also so it can be written.

   The alternative was to mark provenance on the item or to hold libraries in a second set. The
   first puts a storage fact on a source-neutral item; the second is a larger change to how a
   reference resolves, and `logic/doc.md` already has the Universe holding more than one set for
   a different reason. Neither is refused for ever, and neither is needed for this.

- **JSON-25 — Whether a change that touches several files lands whole or not at all.**
   One thing a user does can make two items — a dive at a new site — and each is a file.
   `FileStore.writeText` replaces a file outright, with no temporary file and no rename, so
   a change interrupted between the two leaves a dive pointing at a site nobody wrote.

   Per-file atomicity is a temporary file and a rename, and does not answer this: the
   process can still die between two renames. Per-*operation* needs an intent record —
   write every new file under a temporary name, write a small file listing the moves,
   perform them, delete it. On opening, a list left behind means finish the moves, since
   the temporary files hold complete content and rolling forward is both correct and
   simpler than rolling back.

   That is a write-ahead log, which is to say a small ancestor of `FEAT-4`'s journal, and
   it is worth naming as one so that it is not built twice. Deferred deliberately: the
   exposure is a crash inside a single save of a small file, and the machinery is not
   free.

   `requirements.md` says nothing about crash-safety, which `DATA-86` already named as the
   thing that would decide whether the writing half needs a rename as well as a write.

## Settled

- **JSON-30 — Files changed by another hand while the logbook is open.** *Settled:* **noticed
  when the window comes back to the front, and read again once nothing open would be lost.**
  Decided on 2026-11-23.

  A phone left open for days went on holding the folder as it had listed it. A dive the desktop
  had downloaded meanwhile was not in that listing, so the phone downloaded the same dive, found
  no file of that name, and made one: a second file under a name the drive already held. `JSON-27`
  says two devices are not kept apart and the last to write wins; this is what stops one of them
  writing from a view that is days old.

  **The stamps are compared, not the files.** `JSON-28` already lists every file's date and size
  to decide what to read from the copy. Listing them again and comparing says whether anything
  was written, added or taken away, without opening a file. Only files ending in `.json` count,
  a drive keeping files of its own in the folder, and what this store wrote or deleted itself is
  not another hand's.

  **Asked when the window regains the front**, which is when somebody has been somewhere else,
  not at the opening, and not twice within a minute. It is asked off the screen's thread and
  alters nothing, so the store has a way to list afresh that leaves its own listing alone.

  **Read again only when nothing is being edited, made, downloaded or reviewed.** Each of those
  holds items as they were read, and reading again under one would leave it writing to what is
  gone. Until then the home screen says the files have changed, and they are read as soon as it
  is safe. A reading that is refused says why in the same place.

  **A phone asks the folder once more before it makes a file.** A name missing from a listing
  as old as the opening may be there all the same, and a provider lets a second file be made
  under a name already taken. What turns up is written over, as it would be on a disk.

- **JSON-29 — A file whose name is not an id.** *Settled:* **it is set aside and said, and the
  logbook opens without it.** Decided on 2026-11-23.

  A folder holds an item to a file and the name is the id, so a name with a space in it is no
  item. It refused the whole logbook, as every file that will not read does: a phone and a desktop
  had each written `dive/2026-11-21#0.json` before either saw the other's, the drive kept both by
  calling the second `2026-11-21#0 (1).json`, and the desktop would not open three hundred and
  fifty dives for the sake of one file its user had not made.

  **Only the name is forgiven.** A file that is not JSON, or an id two types both claim, still
  stops the reading. Those are faults in what the logbook says, and carrying on past one would
  show a logbook that is quietly not the one on disk. A name that is no id says nothing at all,
  and the file is not so much as opened.

  **It is reported upward rather than handled here.** `LogbookReader` notes each one in a list
  its caller hands it, and refuses as before where it is handed none, so a reading that has
  nowhere to say it does not swallow it. The Universe keeps the list and a front end shows it.

  **A name that is an id with a count in brackets after it is a second copy of that item**, which
  is what a drive makes of two files under one name. The Universe can take such a copy in: laid
  over the item as an import lays one over, `RECON-6`, and its file deleted. That is offered and
  not done unasked, since which of two versions of a dive is wanted is the user's to say.

- **JSON-28 — Whether a logbook is read through a copy.** *Settled:* **yes, a local copy of the
  files, each taken from it only while its date and size are what they were.** Decided on
  2026-10-01.

  A logbook on a cloud drive is slow to read file by file: on a desktop each file is fetched
  through the drive, and on a phone each is a separate request to the drive's own app. What a
  folder's listing says of every file at once, its date and its size, is cheap on both: a few
  milliseconds for three hundred and fifty files on a desktop, and the one query per folder a phone
  makes anyway. So each file is stamped from the listing, and one whose stamp matches the copy is
  read from the copy. On the author's logbook in Google Drive, opening went from about 400 ms to
  about 70.

  **The logbook stays the only truth.** A file not copied, or one whose stamp differs, is read
  from the logbook and copied afresh; one with no stamp is read from the logbook and not copied.
  What the application writes is read back as written for as long as it is open. A folder's own date is not used: it moves when files
  are added or removed, and not reliably when one is edited. A folder whose name begins with a dot
  is not stamped, a logbook under version control holding thousands of files nothing reads. The
  copy is one file kept outside the logbook, in the user's application data on a desktop and in
  the app's own storage on a phone, one per logbook; losing it costs one slower opening.

  `CachedFileStore` does it over any store, and each platform supplies the listing. It also says
  which files a reading will ask the logbook for, so that a store able to fetch several at once
  does so before the reading begins, as the phone's does: a first opening from a cloud drive is
  hundreds of requests, and one after another they took minutes. Reading the
  logbook again after an agent's turn forgets the stamps first, since what changed was changed by
  other hands.

- **JSON-7 — Whether a one-off can be richer than a string.** *Settled:* it cannot. A
  one-off is a name and nothing else. Anything with properties is an item — **generic**
  where it must still assert no identity, which is the mechanism that already exists for
  exactly that.

  The two halves of what a one-off is for both argue against widening it. Something with
  coordinates is known well enough to record, which is the first case gone; and once two
  dives carry the same coordinates a reader will take them for the same place, which is
  the inference the second case exists to prevent. A richer one-off would quietly become
  the weaker reference that *References and one-off values* says it is not.

  It also keeps a reference field to two shapes rather than three — `"@id"` or a plain
  name — so no reader has to branch on a third. And an inline object would be an item
  with no description behind it: nothing would say which fields are legal, so the
  usable-absent-unusable of `DATA-50` would have nothing to check against.

  **What it costs falls on import.** A foreign file carrying a site with coordinates that
  matches nothing here must either become an item — with the duplicate risk that
  [../../logic/reconciliation.md](../../logic/reconciliation.md) records for fuzzy
  matching — or keep the name and lose the position. That is a reconciliation decision,
  and better made there with the whole file in view than by widening the format for every
  logbook.

- **JSON-18 — What a local key looks like.** *Settled:* **proposed from the entry's own
  data, with `#<index>` where that clashes** — the same machinery as an id, one level
  down. A service keyed by its date reads as something; `k1` reads as nothing, and a key
  is now visible structure rather than a field among others.

  The proposal rule is a property of each collection, exactly as an id's proposal is a
  property of each type, and each is written beside the type it keys in the logic layer.
  One collection is exempt: a profile's `pressures` is keyed by the `gas_sources` entry it
  measured, so its keys are borrowed rather than proposed, and one series per cylinder
  follows from that rather than needing a rule.

  The other five are what a diver would say about the entry:

  | Collection | Keyed by | Falling back to |
  |---|---|---|
  | `profiles` | the dive computer that recorded it, or a plan's name | `profile` |
  | `gas_sources` | what it was for — `bottom`, `deco` | the gas in it, then `gas` |
  | `courses` | the certification it was for | the date, then `course` |
  | `maintenances` | what was done and when | `maintenance` |
  | `runtime` | its place in the plan, `1` for the first line | `runtime_line`, read after every numbered line |

  A plan has no computer, so it is keyed by the name it is saved under: the first letter free,
  *Plan A*, written `Plan_A` since a key holds no spaces, its case kept because it is a name a
  reader gave. `GUI-44`.

  Each names the thing that tells one entry from another where there is more than one. A
  dive has a second profile precisely when a second computer was worn; a set of cylinders
  is divided by what each is for. `maintenances` is the one collection where the same
  thing happens again and again, so it takes both halves: a yearly inspection and a
  five-yearly test keyed by date alone would read as bare dates with nothing to tell them
  apart, and nothing points at a maintenance by key, so the length costs little.

  A fallback is what an empty entry gets, and an entry made by hand is empty. So one made
  in a front end is `course`, and `course#1` where that is taken, exactly as an item made
  by hand is `unknown_person`. Filling the fields in afterwards does not revise it, for
  the reason an id is not revised: it is what other things point at.

  **A hand editor may write anything** not already present. Edits by hand exist to keep
  data lean, and someone doing that deliberately is not to be second-guessed. Uniqueness
  is structural, since a collection is a keyed object; nothing else is enforced.

  **A key is not reused once its entry is gone**, and that binds the application rather
  than the user. Only history can say which keys were ever used — the items show what is
  in use, not what was — and history is also the only thing reuse can harm: the damage is
  a recorded action naming `k1` reaching an entry it was not written against, which
  requires such an action to exist. So a key freed before any history existed is safe to
  reuse by construction, and one freed afterwards is recorded as deleted and can be known.
  `JSON-12` keeps history in full, so that record does not age out. The rule is
  enforceable exactly when it matters.

  **Not for immediate implementation.** Keys themselves are core — a collection cannot be
  written without them — but avoiding reuse waits on `FEAT-4`, which is *Planned*. Until
  a journal exists there is nothing to protect and reuse costs nothing; the obligation
  arrives with the means to meet it.

  One consequence for the journal rather than for keys: minting a key will need to consult
  history, and `JSON-9` settles only that the *logbook* is read on opening. Whether
  history is read then too, or read when a key is minted, is part of the parked journal
  work — a journal kept in full never gets smaller, so neither answer is free.

- **JSON-21 — How a logbook's own files are found.** *Settled:* by **convention, not by
  declaration.** Each kind of item lives under **its own name** — `dive`, `person`,
  `region`, `dive_site`, `gear`, `certification`, `operator`, `dive_trip` — as
  either a folder of one file per item or a single file of them all, and the application
  uses whichever is there. Both at once is the one case it cannot resolve, and it says so
  rather than choosing.

  **The name is the type's own, so nothing maps one to the other.** A source is handed
  descriptions and reads `dive` for the type *dive*; it holds no list of type names, which it
  could not, being a source that has to work for a subject other than diving.

  The names were plural until the reader was written, and writing it showed what that cost:
  something had to turn *dive* into `dives`, and it could not be a rule. `gear` is uncountable
  and takes nothing, and `persons` is a deliberate departure from English, so any derivation
  was a table with two exceptions — `tool/checkdata.py` had been carrying exactly that table.
  Singular also agrees with the rest of the format, since `yemoja.json` already groups its
  libraries under `region` and `certification`.

  **A folder is read in sorted order; a grouped file keeps its own.** What a folder lists
  first is the platform's business, and two machines reading one logbook should hold it the
  same way. A file's order is one somebody chose, and a writer emits it settled so that
  saving an unchanged logbook produces no diff.

  **A file that is not named `.json` is passed over.** A logbook is a folder that someone
  may also keep other things in.

  **One unreadable file stops the whole read**, for now. A file that is not JSON, or that
  does not hold a set of items, ends the reading rather than being reported and skipped.
  That is the strict answer and probably not the last one: carrying on would need somewhere
  to report the file to, and nothing has settled what that is. It is a different matter from
  a value that cannot be believed, which is kept and reported by `DATA-24`.

  `yemoja.json` therefore has no `logbook` section and no paths of any kind. The
  flexibility removed was never used: every entry in `fixtures/cousteau` was the
  predictable one.

  The reason is that a path is the only thing in a logbook that can point outside it. An
  absolute path stops working the moment the folder is copied; `../shared/person.json`
  means the folder no longer *is* the logbook, so making it a repository or syncing it
  quietly leaves data behind. And a path carries a case-sensitivity trap across devices —
  `./Person.json` against a file named `person.json` works on Windows and fails on Linux
  and Android, revealing nothing on the machine that wrote it.

  What the section used to say survives without it. Which layout a type uses is visible in
  the folder. Which type a file holds comes from its name. And which types a logbook
  contains is simply which files exist, so a type added in a later version is readable in
  an older logbook rather than absent from its declaration.

- **JSON-20 — How a collection of owned items is written.** *Settled:* as an **object
  keyed by the entry's key**, not as a list with the key inside each entry.

  ```json
  {
    "maintenances": {
      "k1": {"type": "visual inspection", "date": "2025-06-02"},
      "k2": {"type": "pressure test", "date": "2026-06-10"}
    }
  }
  ```

  The old shape contradicted a rule the project already had. *An item does not own its
  id* puts an id in the file name or the key an item sits under, and says nothing inside
  the item records it — yet a `key` field sat inside every owned entry, which is the same
  thing one level down. Keying the collection makes both levels read alike: a file of
  persons is an object keyed by id, a person's courses an object keyed by key, and in
  neither does the thing carry its own name.

  Three problems stop existing. Two entries cannot share a key in a file that parses. No
  entry can lack one, so the journal always has an address and there is no question of
  assigning keys lazily. And adding an entry shifts nothing, so a diff shows the entry
  added and not everything after it — which is what per-field history in `REQ-14` wants
  from the file.

  **What it costs** is that a hand editor must invent a key rather than leaving it out for
  Yemoja to fill in. That is the same act the format already asks for one level up, where
  adding a dive by hand means choosing its file name, which is choosing its id.

  **Order carries no meaning** and is dealt with in [../doc.md](../doc.md): worked out
  from contents where it matters, and written in a settled order regardless so that saving
  an unchanged file produces no diff.

- **JSON-19 — How a field points at an entry by key.** *Settled:* with a marker of its
  own, **`*`**, as an id reference carries `@`. A dive names its primary profile as
  `"*p1"`; a gas switch names its gas source the same way.

  The marker is what an id reference gets for the same reason: a value that points at
  something should not be mistakable for one that says something. A bare key would be
  indistinguishable from text, and unlike an id — which is unique across the whole logbook
  and so interpretable on its own — a key means nothing outside its list. Bare, it would
  be readable only through the field's description, with nothing to fall back on if that
  were wrong.

  `*` is taken from the alias syntax of YAML, where `*name` is the entry labelled *name*.
  It is rare at the start of anything a user writes, and it does not collide with `#`,
  which is already structural inside an id.

  **The sigil marks the reference, never the key itself** — exactly as with ids, where a
  file name or JSON key is bare and only a reference to it carries `@`. The entry sits
  under a bare `p1`; everything pointing at it writes `*p1`.

  **Where the list is rooted comes from the description**, as the referenced type does in
  `JSON-5`. That matters more than it first appears: a pressure series inside a profile
  names a gas source belonging to the *dive*, not to the profile, so a key reference does
  not always address a list beside it. The description says which list and where it hangs;
  the file says which entry.

  *Amended:* the description names the list, and **the nearest one is the one meant** — the
  item holding the reference where it keeps a list of that name, and its owner otherwise. A
  recording keeps no gas sources, so its switches and its pressures name the dive's, which is
  what the paragraph above describes. A profile that keeps its own names those, and the field
  is the same field.

  The rule is written out because it is what a reader of a file has to apply, and it takes one
  sentence: look inside the item you are reading, and then outwards. It also means adding a
  collection to a type changes what a key beneath it means, which is the cost of not naming the
  owner in every description that reaches one. `Item.rootOf` in the data layer is the one place
  it is worked out.

  Two things follow. Text may not begin with `*` any more than with `@`. And multiline
  text is where both markers stop being structure and become a convention, which
  `JSON-23` settles.

  **The two markers compose, should reaching into another item ever be wanted.**
  `@<id>*<key>` reads as the entry keyed *key* inside the item *id* — `@anna_devries*c1`
  for one of her courses. Nothing needs it yet: every key reference so far points inside
  the item doing the pointing. A dive naming a leg of a trip nearly did, until trips were
  given a `parent` instead and the reference stayed a plain id. It is written down because
  the syntax falls out of the two sigils already chosen, and knowing the shape is
  available stops a different one being invented later for the same job.

  *Amended:* **something needs it now.** A profile's `previous_profile` names the run whose gas
  is still in the user, which is a profile of an earlier dive, so it is written
  `@2026-09-20#0*p1`. `DATA-57` says why a plan names one rather than taking the earlier dive's
  primary: two plans for one afternoon are two things that might happen, and the plan after says
  which it assumes.

  **A field takes one form or the other, and its description says which.** Where the collection
  is another item's, the id is required and a bare `*key` is refused; where it is the nearest
  one's, an id is refused. Nothing has to guess from the value what the field meant, and a
  misplaced sigil is reported rather than read as something else.

  This is the first thing to point at an owned item from outside the item that owns it. What is
  owed with it is the rename: `FEAT-14` carries references when an id changes, and these now
  carry a key alongside the id.

  That form only parses if **`*` is excluded from a proposed id**, as `#` already is —
  otherwise `@a*b*c` has no single reading. Names may contain `*` even though text may
  not begin with one, so the exclusion belongs where `#`'s does: see *An item does not
  own its id* in [../doc.md](../doc.md). Free to impose now and breaking to impose
  later, once ids exist that contain one.

- **JSON-8 — Where the logbook lives, and whether a user can keep several.** *Settled:*
  **the user chooses, from a per-platform default**, and **one logbook is open at a time
  while any number may exist on disk.**

  Choosing matters because a logbook is a folder — copy it and you have copied
  everything. A location the user cannot reach is a format that is readable in principle
  and not in practice, and it forecloses putting a logbook on an external disk or inside
  whatever the user already syncs. So Yemoja proposes a place and does not insist on it.

  Where that leaves a phone is a per-platform question rather than this one: Android's
  scoped storage and iOS's sandbox may not offer an arbitrary path, in which case the
  default is the only choice there. That is a narrowing of this rule on those platforms,
  not an exception to it — see the storage entries in
  [../../ui/gui/phone/android/doc.md](../../ui/gui/phone/android/doc.md) and
  [../../ui/gui/phone/iphone/doc.md](../../ui/gui/phone/iphone/doc.md).

  **One open at a time** keeps every mechanism here concerned with exactly one logbook,
  which is what they already assume: the journal is a logbook's history, sync is between
  two copies of *the same* logbook, and an `ItemSet` resolves ids within one. Several on
  disk costs nothing — a logbook is a folder. Nothing is built around keeping several to hand,
  which `FEAT-15` asked for and is rejected.

  A consequence for the local settings: `settings.local.json` lives in the logbook folder
  and belongs to one installation, so a user who moves or copies a folder carries it
  along. `JSON-3` records that cost; choosing the location makes it likelier to arise,
  since copying a folder is now an ordinary thing to do rather than a rare one.

- **JSON-6 — Key collisions.** *Settled:* the local half already was — two people with
  the same name become `john_smith` and `john_smith#1` by `DATA-15`. The distributed half
  is answered from the journal.

  Two installations offline, each creating a different John Smith, both propose
  `john_smith`, both find it free, and both take it. `#<index>` cannot help: an index
  resolves a clash within a collection someone can see, and neither side can see the
  other. **The journal can.** `JSON-10` has each installation numbering its own
  changesets, so the history already says which installation created an item and that
  neither creation descends from the other. Two items sharing an id with no common
  ancestor are a collision, not a match.

  Sync therefore asks, as `REQ-15` requires of any genuine collision: one person or two?
  If two, one is renamed and every reference to it moves in the same changeset, which is
  `JSON-17` and needs nothing new.

  **This corrects something stated in [../../logic/reconciliation.md](../../logic/reconciliation.md).**
  That document rates sync matching as exact and names file import as the only source
  that can mis-identify. Sync can too, in exactly this case, and unlike import it would
  fuse two people silently — the ids match perfectly, so nothing looks wrong. What makes
  it recoverable rather than dangerous is that the journal has the evidence; what makes it
  worth writing down is that the obvious implementation, matching on id alone, is wrong.

  The alternatives were rejected for the same reason: both cure the collision by making
  ids carry something other than meaning. An id minted with an installation marker, or a
  hidden creation token matched on instead of the id, would each work — and each gives up
  that a proposal produces `anna_devries` and never `p_00417`, or that two equal ids mean
  the same item. The collision is rare; the readability is on every screen and in every
  file.

- **JSON-5 — How the referenced type is known.** *Settled:* from the field's description.
  A reference is written as a bare id — `"@anna_devries"` — and what it points at is a
  property of the field holding it, not of the value.

  Nothing is lost by leaving it out, because an id already names an item in the whole
  logbook: `@anna_devries` identifies exactly one thing whether or not anything says it is
  a person. A type in the reference would therefore be a restatement, and a restatement
  can disagree — a file could say `@person:...` of something that is not one, and then
  either the type or the id has to be believed.

  It also keeps resolution to one moving part. An `ItemSet` resolves an id by first match
  across the logbook and its libraries, which is what makes shadowing work; a type
  participating in that match would give the same id two possible answers.

  And the description has to carry the type regardless. An interface offering "add a
  buddy" must know which items to offer, and a derivation reading a gas source's
  `cylinder` must know it is looking at gear. Writing it into the file as well would put
  the same fact in two places, one of which nobody reads.

  **What it costs:** a file is no longer self-describing. Reading `"@northshore_diving"`
  by hand does not say whether that is an operator or a dive site — the manual does. For a
  format meant to be legible without the application, that is a real loss, accepted
  because a good id is recognisable on sight and the alternative pays on every reference
  in every file to serve a rare reading.

- **JSON-24 — Whether a rename carries the mentions in free text.** *Settled:* **yes, and
  exactly the ones that resolve to the item being renamed.**

  `JSON-17` makes a rename one changeset rewriting every reference to the old id. A mention is
  not a reference, so nothing carried it and `@willy` went on naming an id that no longer
  existed. The user wrote it meaning the person, and leaving it behind is data decaying under
  a rename the user asked for.

  **What resolves is what changes**, and that one rule answers the objection this looked like
  it had. `JSON-23` gives a mention no fixed meaning, so rewriting one might assert a reading
  the format declines to make — but the set being rewritten is not *every* candidate. It is
  the candidates naming the item whose id is changing, which is precisely the set an interface
  already treats as links: the ones it underlines and follows, because they resolve. Nothing
  is being decided that was not decided the moment the item existed under that name.

  So an address is never touched, because `@example.invalid` names nobody. A mention of some
  other item is never touched. `@willy` in a remark is rewritten when *willy* is renamed and
  at no other time.

  **Only the plain `@<id>` form.** `*<key>` and `@<id>*<key>` cannot be resolved without a
  description, and what cannot be resolved cannot be known to name the thing being renamed.
  That is a partial guarantee, and it is the same partiality the whole convention has: what
  resolves is what counts.

  **A rewritten field is recorded whole**, before and after, as a field-level replacement.
  Addressing part of a string would be a finer action than the journal has, and a remark is
  small. Undo then puts the sentence back exactly as it was, punctuation and capitals
  included, which is the property that matters for prose.

  One case stays outside: a library item is not the logbook's to rewrite. Nothing there should
  name a logbook item — a library is self-contained by construction — so this is a boundary
  rather than a gap, and an import that ever broke it would be reported rather than mended.

  Case folding is the one thing lost. `@Willy` resolves to *willy*, so it is carried; it comes
  back as the new id, in the lowercase every id is written in. A user who capitalised a name at
  the start of a sentence gets a lowercase one there afterwards. That is a small cost against a
  mention that would otherwise name nothing, and the alternative — matching the old
  capitalisation onto a new name of a different length — is guesswork.
- **JSON-23 — Whether `@` and `*` mean anything inside multiline text.** *Settled:* **yes,
  by convention, and nothing enforces it.**

  A mention in free text — `@willy`, `*p1`, `@anna_devries*c1` — names an item, an entry
  of this item, or an entry of another one, in the two markers `JSON-19` already gives a
  field. An interface may draw it as a link, or show the item's name in its place, or pass
  over it entirely.

  **The text is the value.** A remark holding `@willy` holds those six characters. Reading,
  writing and comparing never see anything else, nothing is resolved on load or rewritten
  on save, and a mention naming an item that is not there is not a fault — it is text that
  happens to look like a mention. That is what free text means, and it is why this costs
  the reader nothing: no kind changes, and `remarks` is parsed exactly as before.

  One consequence follows, and it is the price of the convention rather than a defect: **a
  mention cannot be broken**, having never been a link, so `tool/checkdata.py` counts
  references and passes over these.

  **A rename carries a mention with it**, though the machinery that carries a reference does
  not reach one by itself: `JSON-17` rewrites every reference, and a reference is a field
  while a mention sits inside a string nobody parsed. What is rewritten is what resolves,
  which is `JSON-24`.

  **What a mention looks like.** After an `@`, the longest run of ASCII letters, digits,
  `_`, `-`, `.` and `#` — the characters `DATA-84` allows in an id. A trailing `_`, `-`,
  `.` or `#` comes off, no id ending in one, so a full stop closing a sentence stays a
  full stop. An empty run is no candidate at all. The run is folded to lowercase, which
  `DATA-84` makes unambiguous — an id is lowercase ASCII exactly so that `Anna` and `anna`
  cannot be two of them — so `@Willy` opening a sentence finds *willy* rather than finding
  nothing in silence.

  So `@willy,` names *willy*, `@blue_hole.` ends a sentence and names *blue_hole*,
  `@generic_0.5_kg_lead_weight` keeps the dot carrying its decimal, `@2026-02-23#0` names
  a dive whole, and `@ 22m` names nothing, the run being empty.

  **Nothing says where a mention may begin**, and no rule should. An `@` in a remark may
  be an address, a handle from another system, `@media` in a snippet, or the word *at* —
  which in a dive log is the likeliest of all: `max depth @ 22m`, `gas switch @ 21min`.
  What separates those from a mention is intent, and this question declines to read it.

  A rule was tried and dropped: that a mention must follow a space or a line start. It
  refused `tom@example.invalid` for a reason that turns out to be luck, an email's local
  part happening to be built from characters an id may hold, and it refused `(@willy)` and
  `"@willy"` along with it, which is prose anybody writes. It aimed at intent through a
  correlation and hit ordinary punctuation instead.

  **What makes a candidate safe is resolution, not grammar.** `@example.invalid` inside an
  address is looked up, found to be nothing, and goes on being the text it always was.
  `@30m` likewise. The candidate that does resolve is the one that was meant: `dived
  @ravensgate_quarry today` links the site.

  **So an interface marks only what resolves.** One that helpfully highlighted unresolved
  candidates, to catch a typo the way a spell checker does, would light up every address
  and every `@media` in the logbook. That is the one thing this convention asks of a
  reader, and it is the whole of it.

  **A mention is still read more narrowly than a field.** `DATA-84` binds where an id is
  minted, and reading a reference refuses only whitespace and `*`, so a field holding
  `@André` resolves or dangles visibly. A mention cannot be that generous: it has to find
  where a word ends, which a field holding one value never has to, so it stops at the `é`
  and offers *andr* — a candidate like any other, and like most of them one that resolves
  to nothing.

  **A bare `*<key>` is the weakest of the three.** `JSON-19` has a field's description say
  which collection a key belongs to, and free text has no description, so `*p1` says only
  *some entry keyed p1 on the item this is written on* — and an interface facing two
  collections that both hold that key must choose or decline. `@<id>*<key>` is no better
  off. Neither is pinned down further, because nothing depends on it: an interface that
  cannot resolve a mention unambiguously leaves it as the text it already is.

- **JSON-22 — How a logbook says whose it is.** *Settled:* a `user` key holding a reference
  to a person, `"user": "@jacques_cousteau"`, and it is **optional**.

  One place, and it is this one. The alternative was a field on a person saying *this is me*,
  which puts a logbook-wide fact on an item and then needs a rule for what two of them mean.
  A reference has none of that: a logbook names one person or names nobody.

  **A plain name is refused where an id is wanted.** An owner is an item, because it is what a
  certification, an emergency contact and a medical hang off, and a bare name can carry none
  of them. This is the one reference in the format that may not be a one-off.

  **Naming somebody who is not there is not an error.** The owner is then absent, exactly as a
  dangling reference is elsewhere — the person may be written later, and refusing to open the
  logbook over it would be a heavy answer to an optional field. Naming an item that is not a
  person is the same case: not the owner, and not a refusal.

  What *is* refused is a `user` that is not text, or is text that is not a reference. Those are
  a malformed file rather than a missing person, and the sibling declaration in the same file
  refuses the same way.

  *Extended:* **the application writes it.** `Universe.own` names a person in the manifest and
  leaves the libraries it declares alone; the window offers it on the person's card, `GUI-51`.
  Until then the field was read and never written, and a reader set it by editing the file.

- **JSON-3 — What `yemoja.json` holds.** *Settled:* the structure of the logbook and
  nothing else — who owns it and which libraries it uses. *Amended:* it said *and where each
  type's files live*, which `JSON-21` later took away by making the layout a convention. The
  file holds no paths at all.

  Settings move out, into two files of their own:

  | File | Holds | Travels |
  |---|---|---|
  | `yemoja.json` | what the logbook *is* | with the logbook |
  | `settings.json` | the logbook layer of `DATA-9` | with the logbook |
  | `settings.local.json` | the local layer of `DATA-9` | never |

  **The settings files are not part of the data model.** They sit in the logbook and sync
  with it, and there the resemblance stops: no compatibility promise, no schema version,
  no place in `manual/data-fields.md`, and no obligation on a future release to read what
  an older one wrote. An unrecognised setting is ignored and the default is used, which is
  a licence the data itself will never have. They are documented for users in
  `manual/settings.md`, deliberately apart from the format chapters.

  That is the sharper reason for the split, beyond the fact that two things change for
  different reasons and by different hands. The structure is written once when a logbook is made and rarely touched; settings
  are edited whenever a user changes their mind. Keeping them apart also means the file
  a user is most likely to open by hand is the small one.

  **`settings.local.json` sits in the logbook folder and is excluded from everything.**
  Not synced, not backed up, and not in the journal — it is not logbook data, and a
  history of window sizes is worth nothing. Its absence is harmless: a reader falls
  through to `settings.json` and then to the built-in defaults, which is the whole point
  of the chain having three layers.

  The cost, recorded rather than glossed: a logbook folder copied to another machine by
  hand carries the local file with it, and those settings were meant to stay behind. The
  name is the mitigation — a file saying `local` in the middle of it is one a user can
  delete knowing what it was — and nothing breaks if they do.

Kept with their identifiers so earlier discussion still resolves.

- **JSON-1 — Versioning and sync mechanism.** *Settled:* Yemoja keeps its own history. See
  *Versioning*.
- **JSON-15 — How actions are grouped.** *Settled:* The journal is a list of changesets, each
  holding its actions and carrying its own attribution.
- **JSON-14 — How an action addresses something nested.** *Settled:* By path, with a list entry
  named by its local key rather than its position.
- **JSON-4 — Escaping.** *Settled:* nothing is escaped. Text may not begin with `@` or
  `*`, so a value starting with one is a reference to an item, a value starting with the
  other is a reference to a key, and a value starting with neither is text. *Amended by
  `JSON-19`,* which added the second marker; the rule is unchanged, it now excludes two
  characters rather than one.
- **JSON-2 — Where profiles go.** *Settled:* inside the dive, as series of time-value
  pairs, read and parsed with it.
- **JSON-9 — Index and startup cost.** *Settled:* no index. The whole logbook is read
  and constructed on opening. If that becomes slow enough to matter, the answer is lazy
  loading and caching of the computation — not writing derived values into the files.
- **JSON-17 — Whether renaming is one action.** *Settled:* it is one *changeset*. Every
  change belongs to exactly one, so a rename and the reference rewrites it forces are
  undone together and a half-undone rename cannot arise.
- **JSON-10 — How the journal is ordered.** *Settled:* each installation numbers its own
  changesets, and merging interleaves the two by recorded time.
- **JSON-12 — When history is compacted.** *Settled:* never. It is kept in full, see
  `REQ-3`.
- **JSON-11 — What the journal holds against what the items hold.** *Settled:* fields.
  An `edit` carries the fields that changed, each as before and after; an `add` or
  `delete` carries the whole item. Conflicts are therefore per field too, which is
  `REQ-14`. A profile is one value and is never split, see `REQ-18`.
