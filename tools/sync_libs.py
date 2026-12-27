#!/usr/bin/env python3
"""Copies the NeoForge 1.21.1 sister-mod jars into neoforge-1.21.1/libs/ (read-only on every source).

Sister mods come from their sibling repositories' neoforge-1.21.1/build/libs directories.
Names follow gradle.properties.

  python3 tools/sync_libs.py            # copy what is missing or older
  python3 tools/sync_libs.py --check    # report only; exit 1 if anything is missing or stale
"""
import argparse
import hashlib
import pathlib
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
PROJECTS = ROOT.parent.parent


def sha256(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(65536), b''):
            h.update(chunk)
    return h.hexdigest()


def properties():
    props = {}
    for line in (ROOT / 'gradle.properties').read_text().splitlines():
        if '=' in line and not line.lstrip().startswith('#'):
            key, value = line.split('=', 1)
            props[key.strip()] = value.strip()
    return props


def sources(props, overrides):
    mc = props['minecraft_version']
    sisters = [
        ('smithing', 'ImmersiveSmithing', f"immersive-smithing-neoforge-{mc}-{props['immersive_smithing_version']}.jar"),
        ('tanning', 'ImmersiveTanning', f"immersive-tanning-neoforge-{mc}-{props['immersive_tanning_version']}.jar"),
        ('jewelry', 'ImmersiveJewelry', f"immersive-jewelry-neoforge-{mc}-{props['immersive_jewelry_version']}.jar"),
        ('enchanting', 'ImmersiveEnchanting', f"immersive-enchantment-neoforge-{mc}-{props['immersive_enchantment_version']}.jar"),
        ('runic_skills', 'RunicSkills', f"runicskills-{props['runic_skills_version']}-neoforge-{mc}.jar"),
    ]
    for key, repo, name in sisters:
        src = pathlib.Path(overrides[key]) if key in overrides else PROJECTS / repo / 'neoforge-1.21.1/build/libs' / name
        yield src, name


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--override', action='append', default=[],
                        help='key=PATH override for smithing, tanning, jewelry, enchanting, runic_skills')
    args = parser.parse_args()
    overrides = {}
    for item in args.override:
        if '=' not in item:
            parser.error(f'invalid --override {item!r}, expected key=PATH')
        k, v = item.split('=', 1)
        overrides[k.strip()] = v.strip()

    libs = ROOT / 'libs'
    if not args.check:
        libs.mkdir(exist_ok=True)
    problems = 0
    for source, name in sources(properties(), overrides):
        target = libs / name
        if not source.is_file():
            if target.is_file():
                print(f'local   {name}  sha256={sha256(target)[:16]} (source absent: {source})')
            else:
                print(f'MISSING {name} (source absent: {source})')
                problems += 1
            continue
        src_hash = sha256(source)
        tgt_hash = sha256(target) if target.is_file() else None
        if tgt_hash == src_hash:
            print(f'ok      {name}  sha256={tgt_hash[:16]}')
        elif args.check:
            status = 'MISSING' if tgt_hash is None else 'STALE  '
            print(f'{status} {name} (target={tgt_hash[:16] if tgt_hash else "none"} source={src_hash[:16]} from {source})')
            problems += 1
        else:
            shutil.copy2(source, target)
            print(f'copied  {name}  sha256={src_hash[:16]} <- {source}')
    return 1 if problems and args.check else 0


if __name__ == '__main__':
    sys.exit(main())
