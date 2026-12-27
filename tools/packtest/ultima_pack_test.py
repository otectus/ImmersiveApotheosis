#!/usr/bin/env python3
"""Full-modpack acceptance test for Immersive Apotheosis (with the whole Immersive family) against the Ultima pack.

Launches an isolated copy of the pack offline, using the launcher's installed libraries (same approach as
UltimaKingdoms/tools/client-test/production_client.py). The real instance is never modified: jars are cloned
privately, everything else is copied into build/packtest/<label>/. The installed Immersive Smithing, Tanning, Jewelry and
Enchanting jars are replaced by the builds in libs/ (tools/sync_libs.py), and this mod's build is added, so the pack runs
the exact family this repository was tested with.

While the client runs, the game window's real on-screen pixels are captured with grim (Hyprland), so a window that
stops presenting (for example stuck on Forge's early loading screen) is detected even when the log shows the game
reaching the title screen. The immersive_apotheosis_smoketest agent (build/libs/*-smoketest.jar) then creates a flat
world, settles the pack's first-join screens, plays the four performed stations, runs the pack checks (table ownership,
loot-modifier order, ApothicCurios exclusion, bridges, jewelry affixes under the pack's patches) and quits.

Usage:
  python3 tools/packtest/ultima_pack_test.py [--label NAME] [--without-mod] [--early-window-control true|false]
         [--timeout 900]
Exit code 0 = PASS.
"""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
INSTALL = pathlib.Path('/home/otectus/Documents/curseforge/minecraft/Install')
sys.path.insert(0, str(ROOT.parents[1] / '.mcmod-tools'))
from pack_launcher import analyse, capture, forge_command
from test_workspace import record, stage_pack, ultima_pack

PACK = ultima_pack()
FORGE_VERSION = 'forge-47.4.23'
HEAP = '10624M'  # the instance's allocatedMemory
# Installed builds of the Immersive family are left out of the copy (otes- names predate Smithing's rename); the
# builds this repository tested with go in instead.
OWN_JAR_PREFIXES = ('immersive-smithing', 'immersive_smithing', 'otes-smithing', 'otes_smithing', 'immersive-tanning',
                    'immersive-jewelry', 'immersive-enchanting', 'immersive-apotheosis')
SISTERS = ('smithing', 'tanning', 'jewelry', 'enchanting')


def build_instance(work, mod_jars, agent_jar, early_window_control):
    def selected(jar):
        if not jar.name.endswith('.jar') or jar.name.startswith(OWN_JAR_PREFIXES):
            return False
        return True

    jars = (jar for jar in sorted((PACK / 'mods').iterdir()) if selected(jar))
    staged = stage_pack(PACK, work, jars, list(mod_jars) + [agent_jar])
    options = work / 'options.txt'
    if options.exists():
        lines = options.read_text().splitlines()
        overrides = {'fullscreen': 'false', 'pauseOnLostFocus': 'false', 'soundCategory_master': '0.0',
                     'onboardAccessibility': 'false', 'skipMultiplayerWarning': 'true', 'joinedFirstServer': 'true'}
        seen = set()
        for i, line in enumerate(lines):
            key = line.split(':', 1)[0]
            if key in overrides:
                lines[i] = f'{key}:{overrides[key]}'
                seen.add(key)
        lines += [f'{k}:{v}' for k, v in overrides.items() if k not in seen]
        options.write_text('\n'.join(lines) + '\n')
    fml = work / 'config' / 'fml.toml'
    if early_window_control is not None and fml.exists():
        text = re.sub(r'earlyWindowControl\s*=\s*\w+', f'earlyWindowControl = {early_window_control}', fml.read_text())
        fml.write_text(text)
    # MCA's first-join destiny flow can teleport the player away from the stations the agent stages; the copy skips
    # it. (Origins' choice is made by the agent, as a player would.) Unlink first so a linked file is never written.
    mca = work / 'config' / 'mca.json'
    if mca.exists():
        text = re.sub(r'"launchIntoDestiny"\s*:\s*true', '"launchIntoDestiny": false', mca.read_text())
        mca.unlink()
        mca.write_text(text)
    return staged


def launch_command(work, props):
    return forge_command(work, props, 'ImmersiveApotheosisPackTest', INSTALL, FORGE_VERSION, HEAP)


def read_gradle_props():
    props = {}
    for line in (ROOT / 'gradle.properties').read_text(encoding='utf-8').splitlines():
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        k, v = line.split('=', 1)
        props[k.strip()] = v.strip()
    return props


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--label', default=time.strftime('%Y%m%d-%H%M%S'))
    parser.add_argument('--without-mod', action='store_true', help='the pack as installed, no agent (a baseline)')
    parser.add_argument('--early-window-control', choices=['true', 'false'])
    parser.add_argument('--timeout', type=int, default=900)
    parser.add_argument('--observe-after-title', type=int, default=30,
                        help='seconds to keep watching after the title screen when no agent runs')
    args = parser.parse_args()

    props_cfg = read_gradle_props()
    mod_ver = props_cfg['mod_version']
    mod_archive = props_cfg.get('mod_archive', 'immersive-apotheosis')
    libs = ROOT / 'build' / 'libs'
    mod_jars, agent_jar = [], None
    if not args.without_mod:
        exact_mod = libs / f'{mod_archive}-{mod_ver}.jar'
        if not exact_mod.is_file():
            raise SystemExit(f'Missing exact production jar {exact_mod}; build version {mod_ver} first')
        mod_jars.append(exact_mod)
        for sister in SISTERS:
            ver = props_cfg[f'immersive_{sister}_version']
            exact_sister = ROOT / 'libs' / f'immersive-{sister}-{ver}.jar'
            if not exact_sister.is_file():
                raise SystemExit(f'Missing exact sister jar {exact_sister}; run tools/sync_libs.py')
            mod_jars.append(exact_sister)
        exact_agent = libs / f'{mod_archive}-{mod_ver}-smoketest.jar'
        if not exact_agent.is_file():
            raise SystemExit(f'Missing exact smokeTest jar {exact_agent}; run gradlew smokeTestJar first')
        agent_jar = exact_agent
    work = ROOT / 'build' / 'packtest' / args.label
    if work.exists():
        raise SystemExit(f'Refusing to reuse {work}')
    work.mkdir(parents=True)
    linked = build_instance(work, mod_jars, agent_jar, args.early_window_control)
    props = {}
    if agent_jar:
        props = {'immersive_apotheosis.smoketest.output': str(work), 'immersive_apotheosis.smoketest.pack': 'true'}
    cmd = launch_command(work, props)
    artifacts = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in mod_jars + [agent_jar] if p}
    (work / 'launch.json').write_text(json.dumps({'pack_source': str(PACK), 'command': cmd, 'artifacts': artifacts, 'pack_jars': linked,
                                                  'early_window_control': args.early_window_control}, indent=2))
    print(f'[packtest] {work.name}: {linked} pack jars, mods={[p.name for p in mod_jars] or "none"}, '
          f'earlyWindowControl={args.early_window_control or "pack default"}', flush=True)

    captures = work / 'captures'
    captures.mkdir()
    log_path = work / 'client.log'
    start = time.time()
    title_at = None
    frames = []  # (seconds, red fraction, digest, file)
    with log_path.open('w') as log:
        proc = subprocess.Popen(cmd, cwd=work, stdout=log, stderr=subprocess.STDOUT)
        next_capture = 0.0
        while proc.poll() is None:
            now = time.time() - start
            if now > args.timeout:
                proc.terminate()
                try:
                    proc.wait(20)
                except subprocess.TimeoutExpired:
                    proc.kill()
                break
            if title_at is None and 'seconds to start' in log_path.read_text(errors='replace'):
                title_at = now
                print(f'[packtest] title screen logged at {now:.0f}s', flush=True)
            if now >= next_capture:
                next_capture = now + 5
                shot = capture(proc.pid, captures / f'{int(now):04d}.png')
                if shot:
                    red, digest = analyse(shot)
                    frames.append((round(now, 1), round(red, 3), digest, shot.name))
            if agent_jar is None and title_at is not None and now - title_at > args.observe_after_title:
                proc.terminate()
                try:
                    proc.wait(20)
                except subprocess.TimeoutExpired:
                    proc.kill()
                break
            time.sleep(1)
    elapsed = time.time() - start

    # Verdicts.
    text = log_path.read_text(errors='replace')
    after_title = [f for f in frames if title_at is not None and f[0] >= title_at + 20]
    if title_at is None:
        freeze = 'NO_TITLE'
    elif len(after_title) < 3:
        freeze = 'UNOBSERVED'
    elif all(f[1] > 0.5 for f in after_title):
        freeze = 'FROZEN'
    else:
        freeze = 'OK'
    handoff_error = 'trouble handing off the window' in text or 'ERROR DISPLAY' in text
    if handoff_error:
        freeze = 'EARLY_DISPLAY_HANDOFF_FAILED'
    own_frames = sorted(set(own_traces(text)))
    crashes = sorted(p.name for p in (work / 'crash-reports').glob('*.txt')) if (work / 'crash-reports').is_dir() else []
    own_errors = [line for line in text.splitlines() if ('/ERROR]' in line or '/FATAL]' in line) and OWN_LOG.search(line)]
    result = None
    if (work / 'smoketest-result.json').exists():
        result = json.loads((work / 'smoketest-result.json').read_text())
    passed = (freeze in ('OK', 'UNOBSERVED') and title_at is not None and not own_frames and not own_errors and not crashes
              and (agent_jar is None or (result is not None and result.get('pass'))))
    summary = {'pass': passed, 'freeze': freeze, 'title_seconds': title_at, 'elapsed_seconds': round(elapsed),
               'exit_code': proc.returncode, 'agent_result': result, 'own_stack_frames': own_frames[:20],
               'own_error_lines': own_errors[:20], 'crash_reports': crashes, 'frames': frames}
    record(ROOT.name, work, summary)
    print(f'[packtest] {"PASS" if passed else "FAIL"}: freeze={freeze}, title={title_at and round(title_at)}s, '
          f'agent={result and result.get("pass")}, own stack traces={len(own_frames)}, own errors={len(own_errors)}, '
          f'crash reports={len(crashes)}')
    print(f'[packtest] evidence: {work}/summary.json, {work}/client.log, {captures}/')
    sys.exit(0 if passed else 1)


# Frames from these packages never decide who threw: the first frame outside them names the responsible mod.
PLATFORM_PACKAGES = ('java.', 'javax.', 'jdk.', 'sun.', 'net.minecraft.', 'com.mojang.', 'net.minecraftforge.',
                     'cpw.mods.', 'org.spongepowered.', 'com.llamalad7.', 'com.google.', 'it.unimi.', 'io.netty.',
                     'org.apache.', 'org.lwjgl.')


# Log lines of the Immersive family: its loggers (co.ot.im.*) and its mod ids. (ImmersiveUI, another pack mod, is not ours.)
OWN_LOG = re.compile(r'co\.ot\.im\.|immersive_(apotheosis|smithing|tanning|jewelry|enchanting)')


def own_traces(text):
    """Innermost non-platform frame of every stack trace (and each Caused by) that belongs to the Immersive family.

    Our frames deeper in a stack do not count: the pack-test agent creating a world is on the stack whenever
    another mod's reload listener logs an exception, and that exception is not ours."""
    found, current = [], []
    for line in text.splitlines() + ['']:
        stripped = line.strip()
        if stripped.startswith('at '):
            current.append(stripped)
            continue
        if current:
            # A mixin handler merged into a platform class (".handler$") is the injecting mod's code, not the platform's:
            # it names the responsible mod (ours when its name carries our prefix, as all of the family's handlers do).
            first = next((f for f in current if not f[3:].startswith(PLATFORM_PACKAGES) or '.handler$' in f), None)
            if first and (first[3:].startswith('com.otectus.immersive') or ('.handler$' in first and '$immersive' in first.lower())):
                found.append(first)
            current = []
    return found


if __name__ == '__main__':
    main()
