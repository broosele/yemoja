# A dive computer against this model

A field-by-field comparison between what
[libdivecomputer](https://libdivecomputer.org/) hands over and the items described in
`manual/data-fields.md`. It is the companion to [uddf.md](uddf.md), which does the same for
a file format, and it feeds `FEAT-3` — downloading from a dive computer.

**This is the map between two data models**, and what a download does with each part of it.
The mapping is built on both sides of the port, `LOGIC-2` having settled where the
device-facing half lives; what each section below says is what the code does. *What is built*
and *What is owed* at the end say how far that has been proven on real devices.

Each row cites the question that settled it. The reasoning lives with the question in
[doc.md](doc.md); this document is the map.

## Where the shape came from

Two things are read: **fields**, asked for one at a time and describing the dive as a
whole, and **samples**, walked in order through it. The names below are the enumerators of
`dc_field_type_t` and `dc_sample_type_t`, taken from the published header.

Reading that header is not the contested ground the project's provenance rule is about. It
is the interface a program links against, and using it is what the LGPL contemplates. The
implementation behind it was not read and is not needed.

**One asymmetry worth stating up front.** UDDF is a file, so a bad mapping can be redone
from the same file tomorrow. A dive computer's log is a ring buffer: it overwrites itself,
and a dive dropped on the way in is usually gone for good. That is why `LOGIC-17` modelled
rather than dropped.

## What a download creates

**Dives, and a dive site where the user asks for one.** With a dive come the owned items it
holds — its environment, its gear, its profiles, its gas sources — and nothing else is made at
all: no gear, no person, no operator, no trip, no region. `LOGIC-20`.

So a downloaded dive is a skeleton, deliberately. It has its times, its depths, its gas and
what the computer thought; it has no site until asked, no buddies, no rating, no trip, no
tags, and nothing about the conditions but temperature and pressure. A computer does not know
those things, and the review is where a user adds them.

Filling a reference is not creating one, and `profile.dive_computer` is not even filled: the
serial is written, and the reference is worked out from it as the gear item carrying the same
serial. `LOGIC-23`. A brand and a model are the same two strings on a user's computer and on a
club's, so they name nothing — though the user may always pick an item themselves, the dives
being live before they are saved.

## The dive as a whole

| libdivecomputer | ours | |
|---|---|---|
| `datetime` | `profile.start_date`, `start_time` | as the computer's clock read |
| the descriptor | the profile's key | the gear item the serial named, else the device's name |
| `devinfo.serial` | `profile.serial` | what `dive_computer` is worked out from: `LOGIC-23` |
| `devinfo.model`, `.firmware` | — | dropped: the product name is what a user reads |
| `clock.devtime`, `.systime` | — | a second route to the offset, unverified |
| `datetime.timezone` | `dive.time_zone_offset` | where reported: `LOGIC-32` |
| `DIVETIME` | `profile.duration` | written as an override: `LOGIC-19` |
| the transmitter's tank | joined to the mix the dive began on | `LOGIC-42` |
| `MAXDEPTH` | `profile.max_depth` | written as an override: `DATA-124` |
| `AVGDEPTH` | `profile.average_depth` | written as an override |
| `GASMIX`, `GASMIX_COUNT` | `profile.gas_sources` | with the tanks: `LOGIC-12` |
| `TANK`, `TANK_COUNT` | `profile.gas_sources` | `LOGIC-12` |
| `SALINITY` | `profile.water_type`, `density` | type and density both: `LOGIC-14` |
| `ATMOSPHERIC` | `profile.atmospheric_pressure` | absolute in both: `DATA-124` |
| `TEMPERATURE_MINIMUM` | `profile.bottom_temperature` | the coldest water |
| `TEMPERATURE_SURFACE` | `profile.surface_temperature` | water, not air: `LOGIC-19` |
| `TEMPERATURE_MAXIMUM` | — | dropped: neither surface nor bottom |
| `DIVEMODE` | — | dropped: `LOGIC-10`, as UDDF's is |
| `DECOMODEL` | `profile.deco_model` and three more | `LOGIC-17` |
| `LOCATION` | — | not asked: the sample carries the same fix, `LOGIC-18` |

## The samples

| libdivecomputer | ours | |
|---|---|---|
| `TIME`, `DEPTH` | `profile.depth` | thinned: `LOGIC-15` |
| `TEMPERATURE` | `profile.temperature` | thinned |
| `PRESSURE` | `profile.pressures` | keyed by tank there, by gas source here |
| `GASMIX` | `profile.gas_switches` | the first source on that mix: `LOGIC-12` |
| `DECO` | `profile.decostop`, `no_deco_time` | two of four types: `LOGIC-13`; thinned at zero |
| `EVENT` | `profile.alarms` | five of twenty-six: `LOGIC-16` |
| `CNS` | `profile.cns` | a fraction there, a percentage here; thinned at zero |
| `RBT` | — | dropped, though its alarm is kept |
| `HEARTBEAT` | — | dropped |
| `BEARING` | — | dropped |
| `SETPOINT`, `PPO2` | — | dropped: rebreather, and `FEAT-21` rules those out |
| `VENDOR` | — | dropped: a maker's own bytes |
| `LOCATION` | proposes a `dive_site` | `LOGIC-18` |

## What their structs carry

The enumerators above say what can be asked for. Several answer with a struct, and its
members needed deciding too — the first audit of this document checked the enums and missed
them.

| member | ours | |
|---|---|---|
| `gasmix.oxygen`, `.helium`, `.nitrogen` | `gas_source.gas_type` | the mix as divers write it |
| `gasmix.usage`, `tank.usage` | `gas_source.configuration`, for `SIDEMOUNT` only | `LOGIC-12` |
| `tank.gasmix` | which mix a gas source carries | `LOGIC-12` |
| `tank.type` | — | consumed: `NONE` means there is no volume to write |
| `tank.volume` | `gas_source.volume` | already water capacity, both kinds |
| `tank.workpressure` | — | dropped: no gear is created, so nothing holds it |
| `tank.beginpressure`, `.endpressure` | `start_pressure`, `end_pressure` | gauge in both |
| `salinity.type`, `.density` | `profile.water_type`, `density` | `LOGIC-14` |
| `decomodel.type` | `profile.deco_model` | `LOGIC-17` |
| `decomodel.conservatism` | `profile.conservatism` | a dial position, no range |
| `decomodel.params.gf` | `gradient_factor_low`, `_high` | 0 to 1, not 0 to 100 |
| `location.latitude`, `.longitude` | a proposed site's | `LOGIC-18` |
| `location.altitude` | a proposed site's `elevation` | filled in and shown: `LOGIC-18` |
| `sample.pressure.tank` | which gas source | `LOGIC-12` |
| `sample.event.type`, `.flags` | `profile.alarms` | five of twenty-six, beginnings only |
| `sample.event.value` | — | dropped: per event and per device |
| `sample.deco.type`, `.time`, `.depth` | `decostop`, `no_deco_time` | `LOGIC-13` |
| `sample.deco.tts` | — | dropped: a prediction, and nothing holds one |
| `sample.ppo2.sensor` | — | moot, the sample being dropped |
| `sample.vendor.type`, `.size`, `.data` | — | dropped: a maker's own bytes |

## What has no source at all

Six things this model holds that a download does not supply, and each has somewhere else to
come from:

- **`dive.time_zone_offset`** — where the device reports no zone, which no computer read so far
  has. The dive is then taken to be on GMT, and the user writes it: `LOGIC-32`.
- **`profile.recorded_time_offset`** — a device cannot know its own clock was wrong. The user's
  alone, and a download never writes it.
- **`otu`, `no_flight_time`, `desaturation_time`** — computers display them; the library
  does not report them. They come from UDDF, or from the user.
- **`gas_source.usage`** — `bottom`, `stage`, `deco` and `travel` are a diver's words for what
  a cylinder was *for*, and no computer records that. `LOGIC-12`.
- **`gas_source.cylinder`** — a download creates no gear and a tank has no identity to match one
  by, so nothing points at a gear item. `volume` is written directly instead. `LOGIC-12`.
- **`alarms`: `breath`, `deco`, `error`, `skincooling`** — four of our nine words that no
  event maps onto. `LOGIC-16` refuses to stretch a near-miss into them.
## Where the two models disagree in shape

Four places where the difference is structural rather than a name.

**Two arrays against one collection, and no cylinder in either.** Gas mixes and tanks are
separate lists there, the second indexing into the first; here a gas and the cylinder it came
out of are one thing. But a tank is not a cylinder: it has no identity, so a download creates
no gear and names none.
`LOGIC-12` makes a tank a gas source and adds one for any mix that was breathed without a
tank. What follows is that a gas switch names a mix, and where two tanks share one, only the
first can be pointed at — a computer records which gas was switched to and has no idea which
cylinder the diver reached for.

**A stop is not a stop.** Their `DECO` sample carries four types; our `decostop` is a
*required* stop and nothing else. Folding a safety stop in would be the simplest mapping and
would make `deco` derive true for every recreational dive that held three minutes at five
metres. `LOGIC-13`.

**An event may be an interval.** `SAMPLE_FLAGS_BEGIN` and `SAMPLE_FLAGS_END` make an event a
state starting or stopping; `alarms` is a series of instants. `LOGIC-16` keeps the beginning,
because two identical words in the series could not say which was which.

**A position is not a place.** A dive has no coordinates and a site does, so a fix cannot be
written anywhere. `LOGIC-18` makes it a proposal at review with three answers, one of which
is nothing.

## What this is better at than a file

Worth recording, because it runs the other way from every other row.

`DATA-59` calls one thing the sharpest gap in the UDDF mapping: *UDDF stores the converted
depth and discards the conversion.* A depth is a pressure divided by an assumed density, and
without that density nothing can be worked back.

**A download hands the conversion over.** `SALINITY` gives a type and a density together, so
a downloaded profile knows what its depths were made with and the `salt_density` a gear item
carries is never consulted for one. The same is true of `DECOMODEL`: the manual already said
`decostop` and `no_deco_time` were computed with the device's own model and settings, and a
download is where those settings arrive.

## What is built

**Everything above the port.** `logic/divecomputer/` holds the recording a device hands over,
the port it hands it through, the thinning, and the mapping in the tables above. A download makes
dives with their environment, their gas sources and their profile, and nothing else at all —
`LOGIC-20`.

**The port's other side, for the JVM.** libdivecomputer is called through JNA and linked as a
shared library, which is what the licence position in README turns on. Looking finds what is
attached over USB HID and serial and what is advertising over Bluetooth LE; opening one walks its
dives and parses each into a recording.

**Bluetooth LE is the application's to do.** The library owns serial and USB and hands over
nothing for Bluetooth LE but a stream of fifteen functions to fill and a name filter: it knows
which advertised names are which model, and nothing about scanning, connecting, or which of a
device's characteristics carry the bytes. Kable does the radio, on every target it will be built
for. A scan listens for four seconds and matches what it heard by name; opening connects, picks
the pair of characteristics by the rule `LOGIC-22` gives, subscribes before the first write, and
hands the library a stream whose reads answer one notification apiece — over Bluetooth LE the
library reads packets, not counts, and offers a buffer bigger than any of them. The stream answers
the two requests the drivers that speak Bluetooth make — the advertised name, and a
characteristic read by UUID — and calls a PIN or an access code unsupported until a device is
met that wants one.

**What is attached is enumerated once and matched in memory.** The obvious reading of the API is
to ask each of the three hundred and fifty odd models whether it is there, and that is what this
did first: twenty-six seconds, because every question enumerates the bus again. An iterator may be
given no descriptor at all, so one enumeration per transport and a few thousand comparisons by
`dc_descriptor_filter` give the same answer in about a fifth of a second.

**A second download transfers only what is new.** Each dive comes with a token the device knows
it by, and handing the last one back before the next download tells the device where to stop.
`DATA-90` keeps it on the profile, so it travels with a synced logbook, survives a restore, and
recognises a dive exactly rather than by proposing one. Where to resume from is a question the
logbook answers: the newest recording that computer made and that carries one, and the last
token on it. A recording carries one token per stretch, a device that cut a dive in two being
put back together before any of it is a dive: `LOGIC-25`.

**Two dive computers have been met**, both over Bluetooth LE on Windows. A Shearwater Perdix 2
gave up a hundred dives in twenty minutes, each with its samples, tank pressures, gradient
factors, water and fingerprint. An Aqualung i330R does the same behind the code it shows on its
own screen, `LOGIC-24`. USB and serial have met nothing.

**A computer keeps recording after the diver surfaces.** The Perdix waits before it ends a dive,
and how long it waits is a setting: about eight minutes on every dive made before that setting
was changed and about two on every dive after, all of it a flat line at the surface on the end of
the profile. The i330R does not wait — its last sample is its own end of dive, to the second.
`LOGIC-30` cuts the tail off as the recording is read, at the surfacing, which is where both
computers' own figures for the dive end anyway.

**A sample's time is not always a clock, and the i330R's is not.** One dive was read from both
at once. The diver spent about three minutes on the surface part way through, and the two
recordings say different things about it. The Perdix ended its dive there and began another,
which is `LOGIC-25`'s whole case, and the gap between its two recordings is those three minutes
to the second. The i330R recorded straight through with no gap in its samples at all, and its
sample times skip the three minutes: it has the diver touching a metre and descending again two
seconds later, and its length for the dive is three minutes shorter.

So its samples are counted in time underwater rather than in time. Two things follow. Its
profile drifts against a wall clock, by the whole of every surface pause, which is why the two
recordings of that dive line up at the start and are three minutes apart by the end. And
matching one computer's dives against another's by when they happened has that much slack in
it, which `RECON`'s merging will have to carry rather than assume away.

What is tested without a device is the sample walk — the offsets a reading is taken at, and
the constants that decide which stop is a required one and which event is an alarm — driven
with memory laid out by hand. Three of those
constants were wrong when first written, and one of them mapped `decostop` onto a safety stop,
which is exactly what `LOGIC-13` refuses.

One more gap, a decision rather than typing:

- **`LOGIC-15`'s tolerances.** The thinning is built and the figures it uses are provisional.

**A fix has a source, and it is read.** The library declares a location *field* and nothing
in it fills one, for any device. It also has a location *sample*, a position at an instant, and
the Shearwater driver fills that. Reading twenty Perdix dives gave a position on nineteen of
them, always on the first sample, and on four of the nineteen a second one on the last: an entry
fix and sometimes an exit fix, which settles what a dive's one position is made of. The download
turns it into a proposed dive site at review, which is `LOGIC-18` built.

## What is owed

Decided and not built, or built and not proven. Each is here rather than in somebody's head.

- **Two computers, over one transport.** A Shearwater Perdix 2 and an Aqualung i330R, both over
  Bluetooth LE. Every other model, and USB and serial altogether, are tested on recordings
  written by hand above the port and memory laid out by hand below it, which catches a wrong
  offset and not a wrong reading of what a device means. Three constants were wrong when first
  written and all three were found by re-reading the header. Each device then found an error no
  test had: a read that waited to fill its buffer where the library wanted one packet, a write
  split at twenty bytes where the driver meant one packet of twenty-one, a whole family of
  models answering to one another's names, and a density of zero written as though it were a
  measurement. That is the class still waiting for every model not yet met.
- **A second reading has not used the access code.** The i330R was paired once, the code was
  typed, and the sixteen bytes it handed back are kept. Nothing has yet handed them back to it,
  so whether a kept code opens the device without asking is the one half of `LOGIC-24` still
  unproven. The rest is: the driver asks for the code by an advertised name that spells the
  serial, and *unsupported* is what makes it ask the user instead.
- **A Shearwater takes twenty minutes where an Aqualung takes eight, and neither is this
  side's doing.** Timing a Perdix read: a write costs 1.6 milliseconds and the whole minute
  goes on waiting for the next packet, 684 of 731 waits landing between 100 and 140
  milliseconds. Not one packet arrived within five milliseconds of the one before, so the
  device sends exactly one twenty-byte packet per connection event and the connection interval
  is around 120 — about 170 bytes a second. The i330R moves 71 packets a second over the same
  radio on the same machine, so nothing here is a fixed ceiling.

  Windows can be asked for a throughput-optimised connection interval, and neither Kable nor
  the btleplug it is built on exposes that, so there is nothing to call. Other applications
  being quicker is consistent with their asking. Whether it is worth reaching past Kable to the
  platform for this is not decided. The window shows how far a read has got and carries on
  meanwhile, `GUI-52`; the terminal's silence is `TUI-8`'s.
- **A second computer's dive is a second profile, merged through the review.** It keeps its own
  cylinders and fills only the dive fields left empty. `RECON-7`.
- **A link that drops keeps what it got.** The second session lost the connection after fifteen
  minutes and seventy-two dives, for no reason either side reported; the seventy-two were handed
  over. What was not got cannot be fetched by resuming, because a device counts from its newest
  dive and the fingerprint says where to stop, not where to start. The older dives take another
  full download that lasts, and the next one is that: each recording from a read that broke off is
  marked `partial_download`, a computer with any such recording is handed no fingerprint, and a
  read that runs to its end takes the marks off. `LOGIC-48`.
- **A read that fails says why.** A computer that could not be reached, would not open, or broke
  off before any dive arrived is a failure in words: what libdivecomputer's status means, and the
  last error the library logged. One that broke off after some dives keeps them, as above, and says
  beside them that it stopped and why. Until 2026-10-18 all three read as a computer with nothing
  new: a Perdix 2 on a phone said every dive was in the logbook while its newest was missing. The
  library's errors and warnings also go to the system log as they come, which on a phone is where
  a failure's detail is found.
- **On Android the application asks for larger packets.** That Perdix 2 answered its first
  question in 18 bytes and its second, the firmware version, in more than 20, and only the first 20
  arrived: Android connects at the smallest packet, 20 bytes, and leaves asking for more to the
  application, and the Perdix sends each answer as one packet cut to that size rather than
  several. Windows asks for larger packets on connecting, which is why the same Perdix read there.
  Asked for the largest Android allows, the Perdix agreed to 80 bytes and was read whole, on a
  Pixel 9a on 2026-10-18. The i330R's answers fit in 20 bytes, which is why it read on the phone
  before this. `largerPackets` asks, on Android alone.
- **The fix crosses the port, as the dive's first one.** No parser answers the location
  *field*, but the Shearwater driver fills a location *sample*, and a Perdix sends one on nearly
  every dive: always on the first sample, and sometimes a second on the last. So the walk keeps
  the first and drops the rest, which is `LOGIC-18`'s reading of what those samples are. It is
  carried to be asked about rather than written: a dive has no position, and what the review
  does with it is a question with three answers.
- **A sample type the walk does not name is dropped without being counted.** Twenty Perdix
  dives went past carrying twenty-three positions and six and a half thousand
  remaining-bottom-time readings, and nothing said so. Nothing is meant to, `LOGIC-21`, but
  this list of what is dropped is then the only place it is said, and it does not yet name every
  sample type the walk passes over.
- **The serial has not been read off a device.** The JVM listens for the device-info event and
  hands the serial over as a decimal number, and nothing has yet compared that number with what
  a Perdix prints on its screen. The comparison reads a hexadecimal spelling as its number, so
  either way round should match; whether it does is the next download's to say.
- **A re-download replaces its own recording.** Its profile is laid over the one the same
  computer gave before, member by member, so its series and its cylinders are the new download's
  and a correction made inside that recording does not survive. Nothing the dive holds is
  changed: a recording fills only the dive fields left empty, so a max depth or a cylinder
  corrected on the dive stays. `RECON-6`, `RECON-7`.
- **A logbook resumes only through a serial its gear items carry.** A profile that names a gear
  item by hand is found through that item's serial, so the item must have one. Until it does,
  the resume lookup finds no chain for the device and the next download fetches everything
  again. `LOGIC-23`.

## Open questions

None is open.

What this document also waits on is elsewhere:

- **`LOGIC-22`** — how the characteristics a device talks through are found, which is decided
  and proven on the two devices met. Every other vendor is unproven.
- **`RECON-2`** — whether an import can be accepted in part, which `LOGIC-18` gives a new
  kind of candidate to.
