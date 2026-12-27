#!/usr/bin/env python3
"""Copies the jars the build compiles against into libs/ (read-only on every source).

Sister mods come from their sibling repositories' build/libs (run their `build` first); ApothicCurios comes from the
Ultima CurseForge instance. Names follow gradle.properties: libs/<name>-<version>.jar.

  python3 tools/sync_libs.py            # copy what is missing or older
  python3 tools/sync_libs.py --check    # report only; exit 1 if anything is missing or stale
"""
import argparse
import hashlib
import pathlib
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
PROJECTS = ROOT.parent
ULTIMA_MODS = pathlib.Path('/home/otectus/Documents/curseforge/minecraft/Instances/Ultima/mods')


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
    for sister, repo in [('smithing', 'ImmersiveSmithing'), ('tanning', 'ImmersiveTanning'),
                         ('jewelry', 'ImmersiveJewelry'), ('enchanting', 'ImmersiveEnchanting')]:
        version = props[f'immersive_{sister}_version']
        name = f'immersive-{sister}-{version}.jar'
        src = pathlib.Path(overrides[sister]) if sister in overrides else PROJECTS / repo / 'build/libs' / name
        yield src, name
    version = props['apothic_curios_version']
    name = f'apothic-curios-{version}.jar'
    src = pathlib.Path(overrides['apothic_curios']) if 'apothic_curios' in overrides else ULTIMA_MODS / f'ApothicCurios-1.20.1-{version}.jar'
    yield src, name


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--override', action='append', default=[],
                        help='key=PATH override for smithing, tanning, jewelry, enchanting, apothic_curios')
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
