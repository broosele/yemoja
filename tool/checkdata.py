"""Check the test fixtures and the libraries against the field lists in the manual.

The manual is the definition of every data field, so it is the thing to check against:
if a fixture disagrees with it, one of the two is wrong and it is worth knowing which.
"""
import io
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MANUAL = os.path.join(ROOT, 'manual', 'data-fields.md')
DESCRIBED = os.path.join(ROOT, 'logic', 'src', 'commonMain', 'kotlin', 'yemoja', 'logic')


def described_source():
    """Every logic-layer source as one text, comments stripped.

    A folder rather than a file, the types being written one to a file. Reading `Types.kt`
    alone was the same thing until they were split up, after which this went on reporting no
    problems while describing nothing at all -- which is why `main` now refuses an empty
    answer rather than passing it.
    """
    if not os.path.isdir(DESCRIBED):
        return ''
    parts = [
        io.open(os.path.join(DESCRIBED, name), encoding='utf-8').read()
        for name in sorted(os.listdir(DESCRIBED)) if name.endswith('.kt')
    ]
    return re.sub(r'//[^\n]*', '', '\n'.join(parts))

# What each kind in the manual is written as in the logic layer. The manual names a kind
# in prose -- `(text)`, `(true or false)` -- and one class implements each. A kind absent
# here is one nothing describes yet, and is passed over rather than guessed at.
KINDS = {
    'text': 'TextDescription',
    'multiline text': 'MultilineTextDescription',
    'fixed set': 'TextDescription',
    'number': 'NumberDescription',
    'whole number': 'WholeNumberDescription',
    'date': 'DateDescription',
    'time': 'TimeDescription',
    'true or false': 'BooleanDescription',
    'gas': 'GasDescription',
    'reference': 'ReferenceDescription',
    'list of references': 'ReferenceDescription',
    'list of references or text': 'ReferenceDescription',
    'key reference': 'KeyReferenceDescription',
    'owned item': 'OwnedItemDescription',
}

# Fields holding a single owned item, and the section describing it.
OWNED = {
    'details': 'Details', 'environment': 'Environment', 'gear': 'Dive gear',
    'medical': 'Medical', 'insurance': 'Insurance', 'buoyancy': 'Buoyancy',
    'tolerances': 'Tolerances',
}
# Fields holding several owned items, each under a key. Both are JSON objects, so
# only this tells them apart: here the values are the entries, there the fields are.
KEYED = {
    'courses': 'Course', 'maintenances': 'Maintenance', 'gas_sources': 'Gas source',
    'profiles': 'Profile', 'runtime': 'Runtime line',
}
# `pressures` holds a series under each gas-source key, not owned items, so there is
# nothing to walk into and no field list to check it against.
OPAQUE = {'pressures'}
# Where each kind of item lives inside a logbook: a folder of its own name holding one
# file per item, or a single file of that name holding them all. Fixed by convention, so
# that a logbook contains no paths at all, and the name is the type's own, so there is no
# table here mapping one to the other.
TYPE_NAMES = {
    'region': 'Region', 'gear': 'Gear', 'gear_set': 'Gear set', 'certification': 'Certification',
    'dive_site': 'Dive site', 'person': 'Person', 'operator': 'Operator',
    'dive_trip': 'Dive trip', 'dive': 'Dive',
}


# A fixed set that borrows another's vocabulary rather than repeating it. The manual
# says "the same six steps" and is right not to write them twice; the tool has to be
# told, because it cannot read that.
SHARED = {('Environment', 'waves'): ('Environment', 'current')}


def manual_vocabularies():
    """What a fixed set may hold, and what range a number may fall in.

    Both are stated in prose, so both are read conservatively. A fixed set collects
    every backticked value in its bullet, including the ones the prose repeats while
    explaining the steps; a stray field name caught that way widens the set by one
    word nobody would write, which is the safe direction to be wrong in. A range is
    read only from the exact phrase "from N to M".
    """
    if not os.path.isfile(MANUAL):
        sys.exit('%s is missing, and it is the source of truth for the fields' % MANUAL)
    text = io.open(MANUAL, encoding='utf-8').read()
    sets, ranges, current, bullet, field, kind = {}, {}, None, None, None, None
    # Prose inside a bullet backticks other fields while explaining itself. Those are
    # names, not values, and every one of them is already known.
    known_fields = set().union(*manual_fields().values())

    def close():
        if not bullet or not field:
            return
        if kind == 'fixed set':
            values = set(re.findall(r'`([a-z0-9_ ]+)`', bullet)) - known_fields
            if values:
                sets[(current, field)] = values
        span = re.search(r'from (\d+) to (\d+)', bullet)
        if span:
            ranges[(current, field)] = (int(span.group(1)), int(span.group(2)))

    for line in text.split('\n'):
        heading = re.match(r'^#{3,5} (.+)$', line)
        start = re.match(r'^- `([a-z0-9_]+)` \((fixed set|whole number|number)\)(.*)$', line)
        if heading or start or (line.startswith('- ') and bullet):
            close()
            bullet, field, kind = None, None, None
        if heading:
            current = heading.group(1)
        elif start:
            field, kind, bullet = start.group(1), start.group(2), start.group(3)
        elif bullet is not None and line.startswith('  '):
            bullet += ' ' + line.strip()
    close()

    for target, source in SHARED.items():
        if source in sets:
            sets[target] = sets[source]
    return sets, ranges


def manual_fields():
    """Every field the manual defines, per item type and owned item.

    The whole chapter is field lists, so there is nothing to slice out: a heading
    names an item type or an owned item, and a bullet opening with backticked names
    defines fields on whatever heading is in force.
    """
    text = io.open(MANUAL, encoding='utf-8').read()
    fields, current = {}, None
    for line in text.split('\n'):
        heading = re.match(r'^#{3,5} (.+)$', line)
        if heading:
            current = heading.group(1)
            fields[current] = set()
        item = re.match(r'^- (`[a-z0-9_]+`(?:, `[a-z0-9_]+`)*)', line)
        if item and current:
            fields[current] |= set(re.findall(r'`([a-z0-9_]+)`', item.group(1)))
    return fields


def manual_order():
    """The fields of each type in the order the manual lists them, and which it marks.

    The order is checked because it is one an interface follows: `ItemDescription` holds
    its fields "in the order an interface offers them". The manual groups them the same
    way rather than by whether they are recorded, so that one order serves both.
    """
    text = io.open(MANUAL, encoding='utf-8').read()
    order, derived, current = {}, {}, None
    for line in text.split('\n'):
        heading = re.match(r'^#{3,5} (.+)$', line)
        if heading:
            current = heading.group(1)
            order[current], derived[current] = [], set()
        item = re.match(r'^- (`[a-z0-9_]+`(?:, `[a-z0-9_]+`)*) \(([a-z ]+?)(, derived)?\)', line)
        if item and current:
            names = re.findall(r'`([a-z0-9_]+)`', item.group(1))
            order[current].extend(names)
            if item.group(3):
                derived[current] |= set(names)
    return order, derived


def described_roles():
    """Which fields carry a role, per type, read the same way the rest of the source is."""
    text = described_source()
    shared = {
        field for field, tail in re.findall(
            r'val [A-Z_]+[^=\n]*=\s*\w+Description\(\s*"([a-z0-9_]+)"([^\n]*)', text)
        if 'Role.' in tail
    }
    roles = {}
    for match in re.finditer(r'ItemDescription\(\s*"([a-z0-9_]+)"\s*,\s*listOf\(', text):
        body = balanced(text, text.index('(', match.end() - len('listOf(')))
        here = set(shared)
        for piece in re.split(r'(?=\w+Description\(\s*")', body):
            named = re.match(r'\w+Description\(\s*"([a-z0-9_]+)"', piece)
            if named and 'Role.' in piece:
                here.add(named.group(1))
        roles[match.group(1)] = here
    return roles


def manual_bullets():
    """Each field's bullet, whole, keyed by the heading it sits under and by its own name.

    A bullet may open with several names — ``entry``, ``exit`` — and is then the bullet for
    each of them. Keyed by heading as well as name because five types have a `category`.
    """
    bullets, here, names, held = {}, None, [], []

    def close():
        for one in names:
            bullets[(here, one)] = ' '.join(held)

    for line in io.open(MANUAL, encoding='utf-8').read().split('\n'):
        heading = re.match(r'^#{3,5} (.+)$', line)
        start = re.match(r'^- (`[a-z0-9_]+`(?:, `[a-z0-9_]+`)*) \(', line)
        if heading or start or (line.startswith('- ') and names):
            close()
            names, held = [], []
        if heading:
            here = heading.group(1)
        elif start:
            names = re.findall(r'`([a-z0-9_]+)`', start.group(1))
            held = [line]
        elif names and line.startswith('  '):
            held.append(line.strip())
    close()
    return bullets


def check_suggested():
    """The values a suggested set offers, against the ones the manual names for that field.

    A fixed set is already checked, both ways: the data is held to it and the manual states
    it. A suggested set is open, so no value can be wrong -- but the manual says *these are
    the usual ones*, and if the two lists differ then one of them is out of date. They did:
    the supplied regions use `world` and `area`, the description offered both, and the manual
    named neither.
    """
    source = described_source()
    offered = {}
    for match in re.finditer(r'ItemDescription\(\s*"([a-z0-9_]+)"\s*,\s*listOf\(', source):
        body = balanced(source, source.index('(', match.end() - len('listOf(')))
        for field, name in re.findall(r'"([a-z0-9_]+)"[^\n]*suggestedSet = ([A-Z_]+)', body):
            offered.setdefault(name, set()).add((match.group(1), field))
    sets = {name: set(re.findall(r'"([^"]+)"', body)) for name, body in
            re.findall(r'val ([A-Z_]+) = setOf\(([^)]*)\)', source, re.S)}

    bullets = manual_bullets()
    sections = dict(TYPE_NAMES)
    sections.update(INSIDE)
    known = set().union(*manual_fields().values())
    problems = []
    for name in sorted(offered):
        if name not in sets:
            continue
        for storage, field in sorted(offered[name]):
            bullet = bullets.get((sections.get(storage), field), '')
            said = set(re.findall(r'`([A-Za-z0-9_ /]+)`', bullet))
            # A bullet backticks other field names while explaining itself, and those are not
            # values. One that is also a value stays, being named among the others.
            said -= known - sets[name]
            if said != sets[name]:
                problems.append(
                    '%s.%s suggests %s, and the manual names %s'
                    % (storage, field, sorted(sets[name]), sorted(said)))
    return problems


def described_order():
    """The stored types in the order `Types.ALL` gives them.

    That order is what a front end offers its tabs in, so the manual's chapters follow it and
    one order serves both.
    """
    source = described_source()
    named = dict(re.findall(
        r'val ([A-Z_]+): ItemDescription = ItemDescription\(\s*"([a-z0-9_]+)"', source))
    listed = re.search(r'val ALL: List<ItemDescription> = listOf\((.*?)\)', source, re.S)
    if not listed:
        return []
    return [named[name] for name in re.findall(r'\b([A-Z_]+),', listed.group(1)) if name in named]


def check_sections():
    """The manual's chapters, and the list that introduces them, against `Types.ALL`.

    Its field lists have been held to the descriptions since the order was settled; its
    chapters were not, and drifted a whole release behind without anything saying so. The
    opening list is checked with them because it had been missing `Wreck` outright.
    """
    wanted = [TYPE_NAMES[name] for name in described_order() if name in TYPE_NAMES]
    if not wanted:
        # Nothing to compare against passes, so say why rather than passing. `described_source`
        # had to learn this once already; the same trap was dug again here a commit later.
        return [] if not described_types() else [
            'the types are described but Types.ALL was not found, so their order is unchecked']
    text = io.open(MANUAL, encoding='utf-8').read()
    problems = []
    chapters = re.findall(r'^### (.+)$', text, re.M)
    if chapters != wanted:
        problems.append('the manual lists its item types in a different order from Types.ALL: %s'
                        % ', '.join(chapters))
    listed = re.findall(r'^- \*\*([A-Z][a-z ]+)\*\* —', text, re.M)
    if listed != wanted:
        problems.append('the manual introduces a different set of item types from the chapters '
                        'it then gives: %s' % ', '.join(listed))
    return problems


def check_order():
    """The manual against the descriptions, on order and on what is derived."""
    problems = []
    order, marked = manual_order()
    roles = described_roles()
    for storage, present in sorted(described_types().items()):
        heading = TYPE_NAMES.get(storage) or INSIDE.get(storage)
        if heading is None or heading not in order:
            continue
        if order[heading] != list(present):
            problems.append(
                '%s lists its fields in a different order from the manual' % storage)
        for field in sorted(set(present) & set(order[heading])):
            says = field in marked[heading]
            does = field in roles.get(storage, set())
            if says and not does:
                problems.append('%s.%s is marked derived and has no role' % (storage, field))
            if does and not says:
                problems.append('%s.%s has a role and is not marked derived'
                                % (storage, field))
    return problems


def manual_kinds():
    """The kind the manual gives each field, per item type and owned item.

    One bullet may open with several names sharing a kind -- `west`, `east`, `south`,
    `north` are all numbers -- so every name in the opening run takes the same one.
    """
    text = io.open(MANUAL, encoding='utf-8').read()
    kinds, current = {}, None
    for line in text.split('\n'):
        heading = re.match(r'^#{3,5} (.+)$', line)
        if heading:
            current = heading.group(1)
        bullet = re.match(
            r'^- (`[a-z0-9_]+`(?:, `[a-z0-9_]+`)*) \(([a-z ]+?)(?:, derived)?\)', line)
        if bullet and current:
            for name in re.findall(r'`([a-z0-9_]+)`', bullet.group(1)):
                kinds[(current, name)] = bullet.group(2)
    return kinds


# What an item inside an item is called where the logic layer describes it. The manual heads
# each with its own name, and the description takes the same one in the project's spelling.
INSIDE = {
    heading.lower().replace(' ', '_'): heading
    for heading in set(OWNED.values()) | set(KEYED.values())
}


def described_types():
    """Every item type the logic layer describes, as {storage name: {field: class}}.

    Read out of the source rather than by running it, so this stays one Python script
    with no Kotlin toolchain behind it. A field written through a shared value --
    `REMARKS` -- is resolved from that value's own declaration.
    """
    text = described_source()
    # An item type held in a value is a type of its own rather than a field, and is found as
    # one below.
    shared = {
        name: (kind, field)
        for name, kind, field in re.findall(
            r'val ([A-Z_]+)[^=\n]*=\s*(\w+Description)\(\s*"([a-z0-9_]+)"', text)
        if kind != 'ItemDescription'
    }
    types = {}
    for match in re.finditer(
            r'ItemDescription\(\s*"([a-z0-9_]+)"\s*,\s*listOf\(', text):
        body = balanced(text, text.index('(', match.end() - len('listOf(')))
        # In the order written, a shared field where it stands, so the order can be checked.
        fields = {}
        for written in re.finditer(r'(\w+Description)\(\s*"([a-z0-9_]+)"|\b([A-Z_]{2,})\b', body):
            kind, field, name = written.groups()
            if field:
                fields[field] = kind
            elif name in shared:
                fields[shared[name][1]] = shared[name][0]
        types[match.group(1)] = fields
    return types


def balanced(text, opening):
    """What sits between [opening] and the bracket closing it, quotes respected."""
    depth, at = 0, opening
    while at < len(text):
        if text[at] == '"':
            at = text.index('"', at + 1)
        elif text[at] == '(':
            depth += 1
        elif text[at] == ')':
            depth -= 1
            if depth == 0:
                return text[opening + 1:at]
        at += 1
    raise ValueError('unbalanced brackets in the logic layer')


def check_descriptions(fields, kinds):
    """The logic layer's item types against the manual, which defines them.

    Only one direction is a fault. A field described here that the manual does not
    define is a field nobody agreed to, and a kind that disagrees is one of the two
    documents being wrong. A field the manual defines and nothing describes yet is work
    not done, so it is counted rather than complained about.
    """
    problems, described, total = [], 0, 0
    for storage, present in sorted(described_types().items()):
        heading = TYPE_NAMES.get(storage) or INSIDE.get(storage)
        if heading is None or heading not in fields:
            problems.append('%s is described and is nothing the manual names'
                            % storage)
            continue
        total += len(fields[heading])
        for field, kind in sorted(present.items()):
            if field not in fields[heading]:
                problems.append('%s.%s is described and the manual does not define it'
                                % (storage, field))
                continue
            described += 1
            wanted = KINDS.get(kinds.get((heading, field)))
            if wanted and wanted != kind:
                problems.append('%s.%s is %s here and %s in the manual'
                                % (storage, field, kind, kinds[(heading, field)]))
    return problems, described, total


class Checker:
    def __init__(self, fields, sets, ranges):
        self.fields = fields
        self.sets = sets
        self.ranges = ranges
        self.problems = []
        self.ids = set()
        # Where each id was seen. One id names one item across every type, since a
        # reference carries no type and has only the id to go on. A second sighting is
        # legitimate only as shadowing: same type, and laid over rather than beside —
        # a logbook item over a supplied one, or one library over another.
        self.seen_ids = {}
        self.keyed = set()
        self.references = []
        self.items = 0

    def item(self, rec, kind, where, ident=None):
        self.items += 1
        if kind == 'Region':
            self.extent(rec, where)
        self.walk(rec, kind, where, ident)

    def extent(self, rec, where):
        """A region's box. `east` may be numerically below `west`, which is what a box
        crossing the antimeridian looks like; `north` may not be below `south`, since
        latitude does not wrap. Neither pair may leave its range."""
        box = {k: rec[k] for k in ('west', 'east', 'south', 'north')
               if isinstance(rec.get(k), (int, float))}
        for edges, limit in ((('west', 'east'), 180), (('south', 'north'), 90)):
            for edge in edges:
                if edge in box and not -limit <= box[edge] <= limit:
                    self.problems.append('%s: %s is %s, outside +/-%d'
                                         % (where, edge, box[edge], limit))
        if 'south' in box and 'north' in box and box['south'] > box['north']:
            self.problems.append(
                '%s: south %s is above north %s, and latitude does not wrap'
                % (where, box['south'], box['north']))

    def walk(self, rec, kind, where, ident=None):
        for key, value in rec.items():
            if key == 'units':
                continue
            if key in OPAQUE:
                continue
            if key in KEYED and not isinstance(value, dict):
                self.problems.append(
                    '%s: %s should be an object keyed by entry, not %s'
                    % (where, key, type(value).__name__))
                continue
            if key in KEYED and isinstance(value, dict):
                for entry_key in value:
                    if ident is not None:
                        self.keyed.add('%s*%s' % (ident, entry_key))
                for entry_key, entry in value.items():
                    if not isinstance(entry, dict):
                        self.problems.append('%s: %s/%s is not an entry'
                                             % (where, key, entry_key))
                        continue
                    if 'key' in entry:
                        self.problems.append(
                            '%s: %s/%s carries a `key` field; the key is where it sits'
                            % (where, key, entry_key))
                    self.walk(entry, KEYED[key], where)
                continue
            # A name is not guaranteed to mean the same thing on every type: what is
            # an owned item on one may be a plain field on another. Descend only where
            # the value is actually nested.
            if key in OWNED and isinstance(value, dict):
                self.walk(value, OWNED[key], where, ident)
                continue
            if key not in self.fields.get(kind, set()):
                self.problems.append('%s: "%s" is not a field of %s' % (where, key, kind))
            self.value(kind, key, value, where)
            for item in (value if isinstance(value, list) else [value]):
                # An id holds no whitespace, so `@willy and I` opening a remark is not one.
                if isinstance(item, str) and re.fullmatch(r'@\S+', item):
                    self.references.append((where, item[1:]))

    def identify(self, ident, kind, where, library=False):
        if ident in self.seen_ids:
            first_kind, first_where, first_library = self.seen_ids[ident]
            if kind != first_kind:
                self.problems.append('%s: id %s is the %s in %s, and cannot also be a %s'
                                     % (where, ident, first_kind.lower(), first_where,
                                        kind.lower()))
            elif not library and not first_library:
                self.problems.append('%s: id %s is already used in %s'
                                     % (where, ident, first_where))
        # A shadowing item does not replace what was recorded first: the message should
        # name where the id was introduced, not the last place it was laid over.
        self.seen_ids.setdefault(ident, (kind, where, library))
        self.ids.add(ident)

    def value(self, kind, key, value, where):
        allowed = self.sets.get((kind, key))
        if allowed is not None:
            for item in (value if isinstance(value, list) else [value]):
                if isinstance(item, str) and item not in allowed:
                    self.problems.append('%s: %s is "%s", which is not one of %s'
                                         % (where, key, item, ', '.join(sorted(allowed))))
        span = self.ranges.get((kind, key))
        if span and isinstance(value, (int, float)) and not span[0] <= value <= span[1]:
            self.problems.append('%s: %s is %s, outside %d to %d'
                                 % (where, key, value, span[0], span[1]))

    def resolve(self):
        for where, target in self.references:
            # `@id*key` reaches an entry inside another item: the id must resolve, and
            # the key is checked where that item's collections are known.
            ident = target.split('*')[0]
            if ident not in self.ids:
                self.problems.append('%s: nothing named @%s' % (where, ident))
            elif '*' in target and target not in self.keyed:
                self.problems.append('%s: @%s has no entry %s'
                                     % (where, ident, target.split('*', 1)[1]))


def load(path):
    try:
        return json.load(io.open(path, encoding='utf-8'))
    except ValueError as refused:
        sys.exit('%s is not JSON: %s' % (path, refused))


def check_logbook(checker, folder):
    """A logbook: yemoja.json, the files it points at, and the libraries it names."""
    meta = load(os.path.join(folder, 'yemoja.json'))

    for kind, names in meta.get('libraries', {}).items():
        for name in (names if isinstance(names, list) else [names]):
            checker.libraries_seen.add(name)
            path = os.path.join(ROOT, 'libraries', name + '.json')
            if not os.path.exists(path):
                checker.problems.append('yemoja.json: no library named %s' % name)
                continue
            for ident, rec in load(path).items():
                if ident == 'units':
                    continue
                checker.identify(ident, TYPE_NAMES[kind], name, library=True)
                checker.item(rec, TYPE_NAMES[kind], name, ident)

    # No paths: each kind lives under its own name, as either a folder of one file
    # per item or a single file holding them all. Whichever is present is used.
    for name in TYPE_NAMES:
        stem = name
        as_dir = os.path.join(folder, stem)
        as_file = as_dir + '.json'
        if os.path.isdir(as_dir) and os.path.exists(as_file):
            checker.problems.append('%s: both %s/ and %s.json exist'
                                    % (os.path.basename(folder), stem, stem))
            continue
        if os.path.isdir(as_dir):
            # Only what the application reads: a desktop.ini beside the items is not one.
            for fn in sorted(f for f in os.listdir(as_dir) if f.endswith('.json')):
                checker.identify(fn[:-len('.json')], TYPE_NAMES[name],
                                 os.path.basename(folder) + '/' + fn)
                checker.item(load(os.path.join(as_dir, fn)), TYPE_NAMES[name],
                             os.path.basename(folder) + '/' + fn, fn[:-len('.json')])
        elif os.path.exists(as_file):
            for ident, rec in load(as_file).items():
                if ident == 'units':
                    continue
                checker.identify(ident, TYPE_NAMES[name],
                                 os.path.basename(folder) + '/' + stem + '.json')
                checker.item(rec, TYPE_NAMES[name],
                             os.path.basename(folder) + '/' + stem + '.json', ident)


def unchecked_libraries(seen):
    """Library files no fixture declares. Their type is unknown, so their fields
    cannot be checked — which is worth saying rather than passing silently."""
    root = os.path.join(ROOT, 'libraries')
    rest = []
    for base, _, files in os.walk(root):
        for fn in sorted(files):
            if not fn.endswith('.json'):
                continue
            full = os.path.join(base, fn)
            name = os.path.relpath(full, root).replace(os.sep, '/')[:-len('.json')]
            if name in seen:
                continue
            load(full)  # at least it must parse
            rest.append(name)
    return rest


def main():
    sets, ranges = manual_vocabularies()
    checker = Checker(manual_fields(), sets, ranges)
    checker.libraries_seen = set()
    fixtures = os.path.join(ROOT, 'fixtures')
    for name in sorted(os.listdir(fixtures)):
        folder = os.path.join(fixtures, name)
        if os.path.isdir(folder) and os.path.exists(os.path.join(folder, 'yemoja.json')):
            check_logbook(checker, folder)
    checker.resolve()

    described, count, total = check_descriptions(checker.fields, manual_kinds())
    checker.problems.extend(described)
    checker.problems.extend(check_order())
    checker.problems.extend(check_sections())
    checker.problems.extend(check_suggested())
    # A checker that finds nothing to check passes, which is the one answer it must not give
    # quietly. Splitting the types one to a file left this reading a source that no longer
    # held any, and it reported no problems against no fields.
    if not described_types():
        checker.problems.append('no item types were found in the logic layer, so nothing '
                                'about it was checked')

    print('checked %d items and %d references, against %d fixed sets and %d ranges'
          % (checker.items, len(checker.references), len(sets), len(ranges)))
    print('the logic layer describes %d of the %d fields those types define'
          % (count, total))
    for problem in checker.problems:
        print(' ', problem)
    rest = unchecked_libraries(checker.libraries_seen)
    if rest:
        print('%d libraries parse but are declared by no fixture, so their fields are '
              'unchecked:' % len(rest))
        for name in rest:
            print('  ', name)
    print('%d problems' % len(checker.problems))
    return 1 if checker.problems else 0


if __name__ == '__main__':
    sys.exit(main())
