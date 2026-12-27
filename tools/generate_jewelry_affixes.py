#!/usr/bin/env python3
"""Writes the jewelry affix set from Apotheosis's own affix files.

Each jewelry affix is an Apotheosis affix (same type and value table, so jewelry sits at gear parity before the
server's `jewelry.affixValueMultiplier`) retargeted to one Immersive Apotheosis jewelry category. Names and suffixes
come from Apotheosis's lang. A few affixes for Iron's Spellbooks attributes are authored here and load only when that
mod is present.

  python3 tools/generate_jewelry_affixes.py            # --check (default): report files that differ, write nothing
  python3 tools/generate_jewelry_affixes.py --write    # regenerate
  python3 tools/generate_jewelry_affixes.py --jar PATH # another Apotheosis jar (default: the Gradle cache)
"""
import argparse
import collections
import glob
import hashlib
import json
import pathlib
import sys
import zipfile

PINNED_APOTHEOSIS_ID = 'HmPKjBaR'
PINNED_APOTHEOSIS_SHA1 = 'ae3e3506ab7a4de8e3e8a01c93f5a28f7aa71b88'

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / 'src/main/resources'
OUT = RES / 'data/immersive_apotheosis/affixes/jewelry'
LANG = RES / 'assets/immersive_apotheosis/lang/en_us.json'
MOD = 'immersive_apotheosis'
RARITIES = [
    'apotheosis:common',
    'apotheosis:uncommon',
    'apotheosis:rare',
    'apotheosis:epic',
    'apotheosis:mythic',
]
STAT_TYPES = {'apotheosis:attribute'}

# form -> Apotheosis 8.x affix paths (under data/apotheosis/affixes/), optionally (source, out_name) when the
# output filename disambiguates a duplicate basename. Every form has at least three stats valid from Common, so
# every rarity rolls cleanly; abilities use only triggers worn jewelry dispatches (attack, hurt, block break, damage).
FORMS = {
    'ring': [  # offense
        'melee/attribute/intricate', 'melee/attribute/lacerating', 'melee/attribute/vampiric', 'melee/attribute/piercing',
        'breaker/attribute/experienced', 'armor/attribute/fortunate', 'weapon/attribute/runebreaking',
        'melee/mob_effect/weakening', 'melee/mob_effect/elusive', 'melee/mob_effect/bloodletting',
        'melee/mob_effect/sophisticated', 'melee/executing', 'melee/thunderstruck'],
    'amulet': [  # defense
        'armor/attribute/blessed', 'armor/attribute/ironforged', 'melee/attribute/berserking', 'armor/attribute/windswept',
        'breaker/attribute/experienced', 'armor/attribute/stalwart', 'armor/attribute/spiritual', 'armor/attribute/steel_touched',
        'armor/mob_effect/bolstering', 'armor/dmg_reduction/runed', 'armor/dmg_reduction/blockading', 'armor/dmg_reduction/blast_forged',
        'armor/mob_effect/revitalizing'],
    'bracelet': [  # dexterity
        'ranged/attribute/agile', 'ranged/attribute/elven', 'ranged/attribute/streamlined', 'melee/attribute/graceful',
        'breaker/attribute/destructive', 'breaker/attribute/lengthy',
        'armor/mob_effect/nimble', 'melee/mob_effect/elusive', 'breaker/mob_effect/swift', 'breaker/mob_effect/spelunkers',
        'armor/dmg_reduction/feathery', 'melee/thunderstruck'],
    'circlet': [  # mind
        'breaker/attribute/experienced', 'breaker/attribute/lengthy', ('melee/attribute/lengthy', 'elongated'), 'armor/attribute/blessed',
        'breaker/attribute/destructive', 'generic/attribute/lucky', 'armor/attribute/spiritual',
        'armor/dmg_reduction/runed', 'melee/mob_effect/sophisticated', 'breaker/mob_effect/swift', 'armor/mob_effect/blinding'],
}


def steps(values):
    """Five Apotheosis 8.x rarities from (min, steps, step) triples, common to mythic."""
    return {
        r: {'min': m, 'max': round(m + n * s, 6), 'step': s}
        for r, (m, n, s) in zip(RARITIES, values)
    }


IRONS = {'type': 'neoforge:mod_loaded', 'modid': 'irons_spellbooks'}
# Iron's Spellbooks attributes for circlets, at a gear-like scale (spell power +5% at Common to +20% at Mythic).
AUTHORED = {
    'circlet': {
        'arcane': ('Arcane', 'of the Magus', 'irons_spellbooks:spell_power', 'add_multiplied_base',
                   steps([(0.05, 5, 0.01), (0.06, 5, 0.01), (0.08, 5, 0.01), (0.10, 6, 0.01), (0.12, 8, 0.01)])),
        'deep_welled': ('Deep-Welled', 'of the Wellspring', 'irons_spellbooks:max_mana', 'add_value',
                        steps([(25, 5, 5), (35, 5, 5), (50, 5, 5), (60, 6, 5), (75, 8, 5)])),
        'replenishing': ('Replenishing', 'of Flowing Thought', 'irons_spellbooks:mana_regen', 'add_multiplied_base',
                         steps([(0.05, 5, 0.01), (0.06, 5, 0.01), (0.08, 5, 0.01), (0.10, 6, 0.01), (0.12, 8, 0.01)])),
        'quickened': ('Quickened', 'of the Swift Tongue', 'irons_spellbooks:cooldown_reduction', 'add_multiplied_base',
                      steps([(0.02, 3, 0.01), (0.03, 3, 0.01), (0.04, 4, 0.01), (0.05, 4, 0.01), (0.06, 5, 0.01)])),
    },
}


def sha1_of(path):
    h = hashlib.sha1()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(65536), b''):
            h.update(chunk)
    return h.hexdigest()


def default_jar():
    pinned = glob.glob(str(pathlib.Path.home() / f'.gradle/caches/modules-2/files-2.1/maven.modrinth/apotheosis/{PINNED_APOTHEOSIS_ID}/*/apotheosis-{PINNED_APOTHEOSIS_ID}.jar'))
    if pinned:
        return pinned[0]
    found = glob.glob(str(pathlib.Path.home() / '.gradle/caches/modules-2/files-2.1/maven.modrinth/apotheosis/*/*/apotheosis-*.jar'))
    found = [f for f in found if 'sources' not in f]
    if not found:
        sys.exit('No Apotheosis jar in the Gradle cache; build once or pass --jar')
    return sorted(found)[0]


def dump(obj):
    return json.dumps(obj, indent=2, ensure_ascii=False) + '\n'


def build(jar):
    files, lang = {}, {}
    with zipfile.ZipFile(jar) as z:
        apoth_lang = json.loads(z.read('assets/apotheosis/lang/en_us.json'))
        for form, sources in FORMS.items():
            category = f'{MOD}:{form}'
            for spec in sources:
                source, name = spec if isinstance(spec, tuple) else (spec, spec.split('/')[-1])
                data = json.loads(z.read(f'data/apotheosis/affixes/{source}.json'))
                if 'categories' in data:
                    data['categories'] = [category]
                else:
                    data['types'] = [category]
                files[OUT / form / f'{name}.json'] = dump(data)
                key = f'affix.{MOD}:jewelry/{form}/{name}'
                lang[key] = apoth_lang[f'affix.apotheosis:{source}']
                lang[key + '.suffix'] = apoth_lang[f'affix.apotheosis:{source}.suffix']
    for form, affixes in AUTHORED.items():
        for name, (title, suffix, attribute, operation, values) in affixes.items():
            data = {
                'neoforge:conditions': [IRONS],
                'type': 'apotheosis:attribute',
                'attribute': attribute,
                'categories': [f'{MOD}:{form}'],
                'definition': {
                    'affix_type': 'stat',
                    'exclusive_set': [],
                    'weights': {
                        'quality': 0.1,
                        'weight': 25,
                    },
                },
                'operation': operation,
                'values': values,
            }
            files[OUT / form / f'{name}.json'] = dump(data)
            key = f'affix.{MOD}:jewelry/{form}/{name}'
            lang[key], lang[key + '.suffix'] = title, suffix
    return files, lang


def coverage(files):
    """Stats, basic_effects, and abilities per form and rarity; satisfies Apotheosis 8.x loot rules cleanly."""
    table = collections.defaultdict(lambda: collections.Counter())
    for path, text in files.items():
        data = json.loads(text)
        if data.get('neoforge:conditions') or data.get('conditions'):
            continue  # optional; coverage must hold without other mods
        kind = data['definition']['affix_type']
        for rarity in data['values']:
            table[(path.parent.name, rarity)][kind] += 1
    ok = True
    for form in FORMS:
        row = [
            f'{r.split(":")[-1][:3]} {table[(form, r)]["stat"]}s/{table[(form, r)]["basic_effect"]}b/{table[(form, r)]["ability"]}a'
            for r in RARITIES
        ]
        print(f'  {form:9s} ' + '  '.join(row))
        ok &= all(table[(form, r)]['stat'] >= 4 for r in RARITIES)
        ok &= all(table[(form, r)]['basic_effect'] >= 2 for r in RARITIES[2:])
        ok &= all(table[(form, r)]['ability'] >= 1 for r in RARITIES[3:])
    return ok


def main():
    parser = argparse.ArgumentParser()
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--write', action='store_true')
    mode.add_argument('--check', action='store_true')
    parser.add_argument('--jar')
    parser.add_argument('--allow-unpinned', action='store_true')
    args = parser.parse_args()
    jar_path = args.jar or default_jar()
    actual_sha1 = sha1_of(jar_path)
    if not args.allow_unpinned and actual_sha1 != PINNED_APOTHEOSIS_SHA1:
        sys.exit(f'Apotheosis jar SHA-1 mismatch: {jar_path} has {actual_sha1}, expected pinned {PINNED_APOTHEOSIS_SHA1} (pass --allow-unpinned to override)')
    files, lang = build(jar_path)
    print('coverage (stats/abilities per rarity):')
    if not coverage(files):
        sys.exit('a form lacks three stat affixes at some rarity')

    current = json.loads(LANG.read_text()) if LANG.exists() else {}
    stale_keys = [k for k in current if k.startswith(f'affix.{MOD}:jewelry/') and k not in lang]
    merged = {k: v for k, v in current.items() if k not in stale_keys}
    merged.update(lang)
    files[LANG] = dump(merged)
    existing = set(OUT.rglob('*.json')) if OUT.exists() else set()
    orphans = sorted(existing - set(files))

    differ = [p for p, text in files.items() if not p.exists() or p.read_text() != text]
    if not args.write:
        for p in differ:
            print(f'differs: {p.relative_to(ROOT)}')
        for p in orphans:
            print(f'orphan:  {p.relative_to(ROOT)}')
        print(f'{len(files) - len(differ)}/{len(files)} generated files up to date')
        return 1 if differ or orphans else 0
    for p in orphans:
        p.unlink()
    for p, text in files.items():
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text)
    print(f'wrote {len(files)} files, removed {len(orphans)}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
