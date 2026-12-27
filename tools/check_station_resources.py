#!/usr/bin/env python3
"""Release asset, resource, localization, and production-jar integrity validator (§6.1–§6.3 & §7).

Usage:
  python3 tools/check_station_resources.py [--jar build/libs/immersive-apotheosis-1.2.0.jar]
"""
import argparse
import json
import pathlib
import struct
import sys
import zipfile
import zlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources"
ASSETS = RES / "assets/immersive_apotheosis"

TOOLS = ("bellows", "hammer", "cutter", "tongs", "wheel", "polisher", "stylus", "press", "puller", "stamp", "die")
ATLAS_TEX = ("metal", "brass", "handle", "leather", "stone", "felt", "glass")
VALID_ROTATION_ANGLES = (-45.0, -22.5, 0.0, 22.5, 45.0)
STATION_SHEETS = ("inlay", "marks", "feedback", "tools")

EXPECTED_AFFIX_COUNTS = {
    "amulet": 13,
    "bracelet": 12,
    "circlet": 15,
    "ring": 13,
}

REQUIRED_LANG_PREFIXES = {
    "key.immersive_apotheosis.": [
        "perform", "context", "next", "previous", "confirm", "exit", "details",
        "cursor_up", "cursor_down", "cursor_left", "cursor_right", "fine", "focus",
    ],
    "station.immersive_apotheosis.kind.": [
        "simple_reforging", "reforging", "salvaging", "gem_cutting", "augmenting", "socketing",
    ],
    "station.immersive_apotheosis.phase.": [
        "empty", "staged", "ready", "arming", "binding", "working", "settling", "output", "recovery", "quarantined",
    ],
    "station.immersive_apotheosis.op.": [
        "reforge", "salvage", "cut", "upgrade", "reroll", "socket", "add", "withdraw", "unname",
    ],
    "station.immersive_apotheosis.role.": [
        "target", "material", "rebirth", "enhancement", "gem", "twin", "dust", "base", "addition", "batch",
        "tray", "overflow", "seal", "return", "choice", "affix", "mode", "page", "wheel", "socket",
    ],
    "station.immersive_apotheosis.action.": [
        "place", "place_many", "take", "take_all", "remove", "cycle", "select", "confirm", "release", "bind",
        "cancel", "abandon", "collect", "send_overflow", "recover", "retry", "details", "approach",
        "ordinary_smithing", "opt_in", "short_sever", "dismiss", "focus", "unfocus",
    ],
    "station.immersive_apotheosis.quote.": [
        "offer", "rarity", "cap", "held_needed", "material", "sigils", "dust", "xp_gate", "xp_points",
        "ranges", "batch", "sockets", "affix", "level", "alternatives", "page", "full_charge", "paid",
        "risk_gems", "interrupt_result", "failure_cost", "protected_until", "drop_excess", "free_setup",
        "preview_locked",
    ],
    "station.immersive_apotheosis.reason.": [
        "ok", "busy", "not_owner", "wrong_hand", "empty_hand", "wrong_item", "invalid_base", "bad_gem",
        "bad_twin", "max_gem", "invalid_material", "cap", "no_recipe", "no_affix", "no_alternative",
        "max_level", "no_socket", "no_gain", "no_name", "no_gems", "hidden_gems", "missing_material",
        "missing_sigil", "missing_dust", "low_level", "low_points", "role_full", "inventory_full",
        "tray_full", "changed", "stale", "early", "late", "too_far", "blocked", "denied", "interrupted",
        "disabled", "reloaded", "invalid_data", "incompatible", "oversized", "recovery", "fault",
        "no_target", "no_choice", "invalid_mode", "release_first", "hold_still", "empty_output",
    ],
    "station.immersive_apotheosis.result.": [
        "reforge_paid_failed", "salvage_short", "upgrade", "reroll", "augment_interrupted", "add",
        "withdraw", "unname", "socket_wear", "reserved", "retrieved", "overflow", "unchanged",
        "refund", "stored", "recovered", "quarantined",
    ],
    "performance.immersive_apotheosis.": [
        "augmenting", "augmenting.objective", "augmenting.tool", "stage.attune", "stage.bind_rune",
        "guide.attune", "guide.bind_rune", "guide.sever", "guide.add", "guide.withdraw", "guide.unname",
        "meter.resonance", "meter.beat", "meter.count", "meter.remaining", "meter.cooling",
    ],
    "station.immersive_apotheosis.cue.": [
        "heat", "cool", "release", "strike", "trace", "pull", "seat", "clamp", "align", "grind",
        "polish", "hold", "beat", "miss", "success", "error", "countdown", "ready",
    ],
    "station.immersive_apotheosis.guide.": [
        "title", "sigils", "optional_recipe", "no_transfer",
        "simple_reforging.place", "simple_reforging.work", "simple_reforging.collect",
        "reforging.place", "reforging.work", "reforging.collect",
        "salvaging.place", "salvaging.work", "salvaging.collect",
        "gem_cutting.place", "gem_cutting.work", "gem_cutting.collect",
        "augmenting.place", "augmenting.work", "augmenting.collect",
        "socketing.place", "socketing.work", "socketing.collect",
    ],
    "command.immersive_apotheosis.report.": [
        "module", "protocol", "effective", "native", "hands_on", "unavailable", "inherited",
        "claims", "recovery", "fault", "epoch", "automation", "signature", "legacy_charge",
        "inspected", "released", "unloaded", "protected", "incompatible", "no_station",
    ],
    "tooltip.immersive_apotheosis.jewelry.": [
        "active_hook", "unsupported", "effective_sockets", "unavailable_gems",
    ],
    "config.jade.plugin_immersive_apotheosis.": [
        "station_info",
    ],
}

FORBIDDEN_IN_PROD_JAR = [
    "testsupport/",
    "WorkAutoplay.class",
    "WorldGestureDriver.class",
    "ClientPerformance.class",
    "PerformanceOverlay.class",
    "VanillaGui.class",
    "WorkbenchArt.class",
    "StationSlots.class",
    "PerformanceSessions.class",
    "SessionClock.class",
    "SlotRequestC2S.class",
    "CancelC2S.class",
    "ContainerClickMixin.class",
    "GemCuttingMenuMixin.class",
    "ItemCombinerMenuMixin.class",
    "ReforgingMenuMixin.class",
    "SalvagingMenuMixin.class",
    "ReforgingMenuInvoker.class",
    "SmokeTestAgent.class",
    "test_superior_socket.json",
]


def check_png(path: pathlib.Path, exp_w: int, exp_h: int, errors: list[str]):
    if not path.is_file():
        errors.append(f"Missing PNG: {path.relative_to(ROOT)}")
        return
    raw = path.read_bytes()
    if not raw.startswith(b"\x89PNG\r\n\x1a\n"):
        errors.append(f"Invalid PNG signature: {path.relative_to(ROOT)}")
        return
    w, h = struct.unpack(">II", raw[16:24])
    if (w, h) != (exp_w, exp_h):
        errors.append(f"PNG {path.relative_to(ROOT)} size {w}x{h} != expected {exp_w}x{exp_h}")
    # Verify zlib decompression of IDAT chunks
    pos = 8
    idat = bytearray()
    while pos + 8 <= len(raw):
        length = struct.unpack(">I", raw[pos:pos + 4])[0]
        tag = raw[pos + 4:pos + 8]
        data = raw[pos + 8:pos + 8 + length]
        if tag == b"IDAT":
            idat.extend(data)
        pos += 12 + length
    try:
        zlib.decompress(bytes(idat))
    except Exception as e:
        errors.append(f"Corrupt PNG IDAT in {path.relative_to(ROOT)}: {e}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", help="Optional production jar to verify")
    args = parser.parse_args()
    errors: list[str] = []

    # 1. Check 50 jewelry affix files (§6.1)
    affix_root = RES / "data/immersive_apotheosis/affixes/jewelry"
    total_affixes = 0
    for form, expected in EXPECTED_AFFIX_COUNTS.items():
        files = sorted((affix_root / form).glob("*.json"))
        total_affixes += len(files)
        if len(files) != expected:
            errors.append(f"Expected {expected} {form} affix files, found {len(files)}")
        for f in files:
            try:
                d = json.loads(f.read_text(encoding="utf-8"))
                cats = d.get("categories") if "categories" in d else d.get("types")
                if cats != [f"immersive_apotheosis:{form}"]:
                    errors.append(f"Wrong categories/types in {f.relative_to(ROOT)}: {cats}")
                if "definition" not in d:
                    errors.append(f"Missing definition block in {f.relative_to(ROOT)}")
            except Exception as e:
                errors.append(f"Invalid JSON in {f.relative_to(ROOT)}: {e}")

    # 2. Check polishing dust tag (§6.1, singular 1.21.1 folder)
    tag_file = RES / "data/immersive_jewelry/tags/item/polishing_dusts.json"
    if not tag_file.is_file():
        errors.append(f"Missing {tag_file.relative_to(ROOT)}")

    # 3. Check baked tool models (§6.2) including strict vanilla Minecraft element bounds & rotation angles
    for t in TOOLS:
        mf = ASSETS / "models/station" / f"{t}.json"
        if not mf.is_file():
            errors.append(f"Missing tool model: {mf.relative_to(ROOT)}")
            continue
        try:
            m = json.loads(mf.read_text(encoding="utf-8"))
            textures = m.get("textures", {})
            if "particle" not in textures:
                errors.append(f"Model {mf.name} missing textures.particle")
            elements = m.get("elements")
            if not elements:
                errors.append(f"Model {mf.name} has empty elements")
                continue
            for idx, el in enumerate(elements):
                for key in ("from", "to"):
                    vec = el.get(key)
                    if not isinstance(vec, list) or len(vec) != 3 or any(v < -16.0 or v > 32.0 for v in vec):
                        errors.append(f"Model {mf.name} element[{idx}] invalid {key}: {vec}")
                rot = el.get("rotation")
                if rot is not None:
                    angle = float(rot.get("angle", 0.0))
                    if not any(abs(angle - valid) < 1e-6 for valid in VALID_ROTATION_ANGLES):
                        errors.append(f"Model {mf.name} element[{idx}] invalid rotation angle {angle} (must be in {VALID_ROTATION_ANGLES})")
                    if rot.get("axis") not in ("x", "y", "z"):
                        errors.append(f"Model {mf.name} element[{idx}] invalid rotation axis: {rot.get('axis')}")
                for face_name, face in el.get("faces", {}).items():
                    tex_ref = face.get("texture", "")
                    if tex_ref.startswith("#") and tex_ref[1:] not in textures:
                        errors.append(f"Model {mf.name} element[{idx}].faces.{face_name} missing texture key {tex_ref}")
        except Exception as e:
            errors.append(f"Invalid model JSON {mf.name}: {e}")

    # 4. Check station PNG textures (§6.2)
    for tex in ATLAS_TEX:
        check_png(ASSETS / "textures/block/station" / f"{tex}.png", 32, 32, errors)
    for sheet in STATION_SHEETS:
        check_png(ASSETS / "textures/station" / f"{sheet}.png", 128, 128, errors)
    check_png(ASSETS / "textures/station/burnished.png", 16, 16, errors)
    check_png(ASSETS / "textures/gui/station_hints.png", 128, 64, errors)

    # 5. Check en_us.json (§6.3)
    lang_file = ASSETS / "lang/en_us.json"
    if not lang_file.is_file():
        errors.append("Missing en_us.json")
    else:
        lang = json.loads(lang_file.read_text(encoding="utf-8"))
        for prefix, suffixes in REQUIRED_LANG_PREFIXES.items():
            for s in suffixes:
                k = prefix + s
                if k not in lang or not str(lang[k]).strip():
                    errors.append(f"Missing or empty lang key: {k}")

    # 6. Check mixins.json matches existing classes
    mixins_json = json.loads((RES / "immersive_apotheosis.mixins.json").read_text(encoding="utf-8"))
    for entry in mixins_json.get("mixins", []) + mixins_json.get("client", []):
        rel = entry.replace(".", "/") + ".java"
        java_path = ROOT / "src/main/java/com/otectus/immersiveapotheosis/mixin" / rel
        if not java_path.is_file():
            errors.append(f"Mixin listed in mixins.json does not exist: {entry}")

    # 7. Optional production jar check
    if args.jar:
        jar_path = pathlib.Path(args.jar)
        if not jar_path.is_file():
            errors.append(f"Jar not found: {jar_path}")
        else:
            with zipfile.ZipFile(jar_path) as zf:
                names = set(zf.namelist())
                if "assets/immersive_apotheosis/textures/station/burnished.png" not in names:
                    errors.append("Production jar missing burnished station support texture")
                if "META-INF/neoforge.mods.toml" not in names:
                    errors.append("Production jar missing META-INF/neoforge.mods.toml")
                if "META-INF/mods.toml" in names:
                    errors.append("Production jar still contains legacy META-INF/mods.toml")
                if "data/immersive_jewelry/tags/item/polishing_dusts.json" not in names:
                    errors.append("Production jar missing singular data/immersive_jewelry/tags/item/polishing_dusts.json")
                for forbidden in FORBIDDEN_IN_PROD_JAR:
                    hits = [n for n in names if n.endswith("/" + forbidden) or n == forbidden]
                    if hits:
                        errors.append(f"Forbidden artifact in production jar: {hits}")
                for t in TOOLS:
                    p = f"assets/immersive_apotheosis/models/station/{t}.json"
                    if p not in names:
                        errors.append(f"Production jar missing {p}")

    if errors:
        print(f"FAIL: {len(errors)} station resource check error(s):")
        for err in errors:
            print("  -", err)
        return 1

    print(f"PASS: all §6.1–§6.3 resources verified ({total_affixes} affixes, {len(TOOLS)} models, {len(ATLAS_TEX) + len(STATION_SHEETS) + 2} PNGs, lang keys"
          + (f", jar={args.jar}" if args.jar else "") + ").")
    return 0


if __name__ == "__main__":
    sys.exit(main())
