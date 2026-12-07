#!/usr/bin/env python3
"""Lens looks per biome for Awakened Lands (docs/modules/lands.md): writes assets/awaken/lens/looks_lands.json.

  python3 -I tools/terrain/looks.py write | check

Each named look only says how it differs from Lens's overworld default (looks.json "default"); Lens fills in the
rest. Vanilla biomes get gentle looks (the land they already are, a little more so); Awakened biomes get strong ones.
Rules from SPEC §14: exposure ≤ 1.05, shadows never lifted (no shadow lift fields exist), and the haze goes toward
the game's own fog colour unless hazeTintMix says otherwise. Biomes not listed keep the default look.
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../.."))
OUT = os.path.join(ROOT, "src/main/resources/assets/awaken/lens/looks_lands.json")

LOOKS = {
    # --- vanilla groups: gentle ---
    "sunbaked": ("Sunbaked: warm dust in the air, bleached highlights, a pale gold haze", {
        "warmth": 0.14, "saturation": 1.06, "highlightTint": [1.0, 0.9, 0.7], "haze": 0.4, "hazeStart": 0.35,
        "hazeTint": [0.95, 0.85, 0.65], "hazeTintMix": 0.45, "hazeDesaturate": 0.18, "sunGlow": 1.0}),
    "red_rock": ("Red rock: rust shadows, hot light, dust", {
        "warmth": 0.18, "contrast": 1.12, "shadowTint": [0.5, 0.36, 0.32], "highlightTint": [1.0, 0.82, 0.6],
        "haze": 0.36, "hazeTint": [0.95, 0.75, 0.6], "hazeTintMix": 0.4, "sunsetWarmth": 0.8}),
    "golden_grass": ("Golden grass: long warm light over the savanna", {
        "warmth": 0.12, "saturation": 1.1, "highlightTint": [1.0, 0.88, 0.62], "haze": 0.34,
        "hazeTint": [0.95, 0.88, 0.7], "hazeTintMix": 0.35, "sunsetWarmth": 0.8}),
    "humid": ("Humid: wet green air, soft highlights, haze close in", {
        "saturation": 1.16, "warmth": 0.04, "shadowTint": [0.36, 0.5, 0.4], "bloom": 0.85, "haze": 0.46,
        "hazeStart": 0.28, "hazeTint": [0.7, 0.85, 0.72], "hazeTintMix": 0.4, "shafts": 0.7}),
    "murk": ("Murk: olive water light, low mist, flat shadows", {
        "saturation": 0.98, "warmth": 0.02, "shadowTint": [0.38, 0.44, 0.36], "highlightTint": [0.92, 0.95, 0.8],
        "haze": 0.5, "hazeStart": 0.25, "hazeTint": [0.62, 0.7, 0.6], "hazeTintMix": 0.5, "hazeDesaturate": 0.2,
        "vignette": 0.18}),
    "deep_wood": ("Deep wood: dim, cool undergrowth, light breaking through", {
        "contrast": 1.12, "saturation": 1.06, "shadowTint": [0.34, 0.42, 0.42], "vignette": 0.2, "shafts": 0.8,
        "haze": 0.36, "hazeStart": 0.3, "hazeTint": [0.6, 0.7, 0.66], "hazeTintMix": 0.35}),
    "pine_mist": ("Pine mist: cool air, blue-green distance", {
        "warmth": -0.04, "shadowTint": [0.36, 0.46, 0.52], "haze": 0.42, "hazeStart": 0.32,
        "hazeTint": [0.66, 0.78, 0.82], "hazeTintMix": 0.4, "hazeDesaturate": 0.16, "shafts": 0.65}),
    "crisp_cold": ("Crisp cold: clean blue shadows, bright snow, clear distance", {
        "warmth": -0.08, "contrast": 1.1, "saturation": 1.04, "shadowTint": [0.4, 0.5, 0.7],
        "highlightTint": [0.96, 0.97, 1.0], "bloomThreshold": 0.7, "haze": 0.26, "hazeTint": [0.75, 0.85, 1.0],
        "hazeTintMix": 0.35, "sunGlow": 0.9}),
    "high_air": ("High air: thin and clear, deep sky, sharp light", {
        "contrast": 1.12, "saturation": 1.1, "shadowTint": [0.4, 0.46, 0.64], "haze": 0.22, "hazeStart": 0.6,
        "hazeTint": [0.7, 0.8, 1.0], "hazeTintMix": 0.3}),
    "bright_meadow": ("Bright meadow: warm open light, colour in the flowers", {
        "saturation": 1.18, "warmth": 0.08, "bloom": 0.8, "haze": 0.3}),
    "blossom": ("Blossom: soft pink bloom, warm light", {
        "saturation": 1.14, "warmth": 0.08, "highlightTint": [1.0, 0.88, 0.9], "bloom": 0.9, "bloomThreshold": 0.58,
        "haze": 0.34, "hazeTint": [0.98, 0.85, 0.9], "hazeTintMix": 0.35}),
    "fungal": ("Fungal: violet shadows, a strange soft light", {
        "saturation": 1.08, "shadowTint": [0.46, 0.38, 0.52], "highlightTint": [1.0, 0.9, 0.95],
        "haze": 0.38, "hazeTint": [0.8, 0.7, 0.85], "hazeTintMix": 0.45}),
    "pale": ("Pale: drained colour, grey mist, an old stillness", {
        "saturation": 0.85, "contrast": 1.06, "shadowTint": [0.44, 0.46, 0.48], "haze": 0.45, "hazeStart": 0.28,
        "hazeTint": [0.72, 0.74, 0.74], "hazeTintMix": 0.55, "hazeDesaturate": 0.3, "vignette": 0.18}),
    # --- the variety mods' showpiece lands (SPEC 14.2): between the two; their other biomes take their vanilla cousin's look ---
    "autumn": ("Autumn: low copper light through turning leaves, a smoky gold haze", {
        "saturation": 1.14, "warmth": 0.13, "contrast": 1.08, "shadowTint": [0.46, 0.4, 0.42], "highlightTint": [1.0, 0.86, 0.6],
        "haze": 0.36, "hazeStart": 0.34, "hazeTint": [0.96, 0.82, 0.62], "hazeTintMix": 0.4, "shafts": 0.75, "sunsetWarmth": 0.8}),
    "lavender": ("Lavender: clear warm light, violet in the shadows and the distance", {
        "saturation": 1.16, "warmth": 0.06, "shadowTint": [0.44, 0.4, 0.58], "bloom": 0.8, "haze": 0.32,
        "hazeTint": [0.86, 0.8, 0.96], "hazeTintMix": 0.35}),
    "mystic": ("Mystic grove: rose light over blue-green grass, everything bright a little soft, the flowers glowing at dusk", {
        "saturation": 1.14, "contrast": 1.06, "shadowTint": [0.36, 0.5, 0.58], "highlightTint": [1.0, 0.86, 0.94], "splitTone": 0.16,
        "bloom": 1.1, "bloomThreshold": 0.48, "haze": 0.38, "hazeStart": 0.3, "hazeTint": [0.98, 0.8, 0.9], "hazeTintMix": 0.42, "shafts": 0.7}),
    "ominous": ("Ominous woods: drained violet dusk at noon, close mist, dark corners", {
        "exposure": 0.97, "saturation": 0.86, "contrast": 1.12, "warmth": -0.06, "shadowTint": [0.38, 0.32, 0.5], "highlightTint": [0.88, 0.88, 1.0],
        "splitTone": 0.18, "vignette": 0.24, "haze": 0.5, "hazeStart": 0.2, "hazeTint": [0.5, 0.52, 0.66], "hazeTintMix": 0.5, "hazeDesaturate": 0.25}),
    "haunted": ("Haunted woods: grey light, cold green shadows, mist to the trunks", {
        "exposure": 0.97, "saturation": 0.82, "contrast": 1.1, "warmth": -0.05, "shadowTint": [0.36, 0.42, 0.42], "highlightTint": [0.92, 0.94, 0.92],
        "vignette": 0.22, "haze": 0.5, "hazeStart": 0.18, "hazeTint": [0.62, 0.65, 0.64], "hazeTintMix": 0.5, "hazeDesaturate": 0.3}),
    "ashen": ("Ashen: black ground under a dull sky, the only colour is the fire", {
        "saturation": 0.94, "contrast": 1.14, "warmth": 0.05, "shadowTint": [0.4, 0.36, 0.36], "highlightTint": [1.0, 0.86, 0.72],
        "bloom": 1.0, "bloomThreshold": 0.5, "vignette": 0.18, "haze": 0.44, "hazeTint": [0.62, 0.56, 0.54], "hazeTintMix": 0.5, "hazeDesaturate": 0.25}),
    "wasted": ("Wasteland: sour yellow air, bleached, nothing sharp in the distance", {
        "saturation": 0.86, "contrast": 1.06, "warmth": 0.1, "shadowTint": [0.46, 0.45, 0.36], "highlightTint": [0.98, 0.96, 0.78],
        "haze": 0.5, "hazeStart": 0.22, "hazeTint": [0.84, 0.82, 0.64], "hazeTintMix": 0.5, "hazeDesaturate": 0.2}),
    "jade": ("Jade cliffs: pale green distance, soft high light", {
        "saturation": 1.06, "contrast": 1.06, "shadowTint": [0.38, 0.48, 0.46], "highlightTint": [0.96, 1.0, 0.9],
        "haze": 0.42, "hazeStart": 0.3, "hazeTint": [0.76, 0.86, 0.78], "hazeTintMix": 0.45, "shafts": 0.6}),
    "auroral": ("Auroral garden: pale ice light, teal shadows, the sky's colours in the snow", {
        "saturation": 1.06, "contrast": 1.08, "warmth": -0.1, "shadowTint": [0.38, 0.54, 0.7], "highlightTint": [0.9, 1.0, 0.98], "splitTone": 0.18,
        "bloom": 0.95, "bloomThreshold": 0.55, "haze": 0.3, "hazeTint": [0.8, 0.94, 0.98], "hazeTintMix": 0.4}),
    # --- Awakened biomes: strong ---
    "elderwood": ("Gold Elderwood: sun through a high canopy, gold highlights, green-gold shadows, a warm haze, strong shafts", {
        "exposure": 1.02, "contrast": 1.1, "saturation": 1.15, "warmth": 0.14, "shadowTint": [0.45, 0.5, 0.4],
        "highlightTint": [1.0, 0.88, 0.6], "splitTone": 0.14, "vignette": 0.14, "bloom": 0.8, "bloomThreshold": 0.6,
        "skyBloom": 0.3, "shafts": 1.0, "haze": 0.38, "hazeStart": 0.35, "hazeTint": [0.95, 0.85, 0.6],
        "hazeTintMix": 0.45, "hazeDesaturate": 0.08, "sunsetWarmth": 0.75, "sunGlow": 0.9}),
    "lumen": ("Lumen: cool teal shadows, the glow blooms at night, a low blue mist", {
        "exposure": 1.0, "contrast": 1.12, "saturation": 1.1, "warmth": -0.08, "shadowTint": [0.3, 0.5, 0.6],
        "highlightTint": [0.75, 0.95, 1.0], "splitTone": 0.16, "vignette": 0.2, "bloom": 1.35, "bloomThreshold": 0.38,
        "skyBloom": 0.2, "shafts": 0.4, "haze": 0.42, "hazeStart": 0.3, "hazeTint": [0.45, 0.75, 0.85],
        "hazeTintMix": 0.55, "hazeDesaturate": 0.15, "sunsetWarmth": 0.35, "sunGlow": 0.6}),
    "glass_steppe": ("Glass Steppe: bleached and high-key, warm light, a strong sun glow and heat haze over the glass", {
        "exposure": 1.04, "contrast": 1.06, "saturation": 0.92, "warmth": 0.16, "shadowTint": [0.5, 0.44, 0.38],
        "highlightTint": [1.0, 0.94, 0.8], "splitTone": 0.1, "vignette": 0.1, "bloom": 0.95, "bloomThreshold": 0.55,
        "skyBloom": 0.45, "shafts": 0.5, "haze": 0.46, "hazeStart": 0.22, "hazeTint": [1.0, 0.9, 0.72],
        "hazeTintMix": 0.55, "hazeDesaturate": 0.22, "sunsetWarmth": 0.85, "sunGlow": 1.25}),
    "shattered_highlands": ("Shattered Highlands: crisp high air, violet-tinged shadows, the faults blooming at night", {
        "exposure": 1.0, "contrast": 1.14, "saturation": 1.04, "warmth": -0.05, "shadowTint": [0.42, 0.38, 0.62],
        "highlightTint": [0.95, 0.96, 1.0], "splitTone": 0.18, "vignette": 0.16, "bloom": 1.0, "bloomThreshold": 0.52,
        "skyBloom": 0.25, "shafts": 0.45, "haze": 0.24, "hazeStart": 0.55, "hazeTint": [0.72, 0.72, 0.95],
        "hazeTintMix": 0.4, "hazeDesaturate": 0.1, "sunsetWarmth": 0.6, "sunGlow": 0.85}),
    "frost_spires": ("Frost Spires: cold clear light, blue shadows, the aurora's green and violet in the split tone, the spires blooming at night", {
        "exposure": 1.0, "contrast": 1.12, "saturation": 1.06, "warmth": -0.14, "shadowTint": [0.36, 0.5, 0.74],
        "highlightTint": [0.82, 1.0, 0.95], "splitTone": 0.24, "vignette": 0.14, "bloom": 1.05, "bloomThreshold": 0.5,
        "skyBloom": 0.5, "shafts": 0.35, "haze": 0.3, "hazeStart": 0.4, "hazeTint": [0.72, 0.86, 1.0],
        "hazeTintMix": 0.45, "hazeDesaturate": 0.12, "sunsetWarmth": 0.3, "sunGlow": 0.8}),
    "mirror_marsh": ("Mirror Marsh: still and dark, deep shadows, a silver-green mist low and close, the moonblooms blooming at night", {
        "exposure": 0.98, "contrast": 1.14, "saturation": 0.88, "warmth": -0.04, "shadowTint": [0.3, 0.36, 0.38],
        "highlightTint": [0.88, 0.96, 0.92], "splitTone": 0.14, "vignette": 0.24, "bloom": 1.0, "bloomThreshold": 0.52,
        "skyBloom": 0.3, "shafts": 0.3, "haze": 0.5, "hazeStart": 0.18, "hazeTint": [0.6, 0.68, 0.66],
        "hazeTintMix": 0.55, "hazeDesaturate": 0.3, "sunsetWarmth": 0.4, "sunGlow": 0.6}),
}

BIOMES = {
    "sunbaked": ["desert", "beach"],
    "red_rock": ["badlands", "eroded_badlands", "wooded_badlands"],
    "golden_grass": ["biomesoplenty:mediterranean_forest", "savanna", "savanna_plateau", "windswept_savanna"],
    "humid": ["jungle", "sparse_jungle", "bamboo_jungle"],
    "murk": ["swamp", "mangrove_swamp"],
    "deep_wood": ["dark_forest"],
    "pine_mist": ["biomesoplenty:redwood_forest", "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "windswept_forest"],
    "crisp_cold": ["snowy_plains", "ice_spikes", "snowy_taiga", "grove", "snowy_slopes", "snowy_beach", "frozen_river"],
    "high_air": ["jagged_peaks", "frozen_peaks", "stony_peaks", "windswept_hills", "windswept_gravelly_hills"],
    "bright_meadow": ["meadow", "flower_forest", "sunflower_plains"],
    "blossom": ["cherry_grove", "biomesoplenty:snowblossom_grove"],
    "fungal": ["mushroom_fields", "biomesoplenty:fungal_jungle"],
    "pale": ["pale_garden"],
    "autumn": ["biomesoplenty:maple_woods", "biomesoplenty:seasonal_forest", "biomesoplenty:pumpkin_patch"],
    "lavender": ["biomesoplenty:lavender_field"],
    "mystic": ["biomesoplenty:mystic_grove"],
    "ominous": ["biomesoplenty:ominous_woods"],
    "haunted": ["nyctophobia:haunted_forest", "nyctophobia:eroded_haunted_forest", "nyctophobia:haunted_lakes"],
    "ashen": ["biomesoplenty:volcano", "biomesoplenty:volcanic_plains", "nyctophobia:burnt_forest"],
    "wasted": ["biomesoplenty:wasteland", "biomesoplenty:wasteland_steppe"],
    "jade": ["biomesoplenty:jade_cliffs"],
    "auroral": ["biomesoplenty:auroral_garden"],
    "elderwood": ["awaken:elderwood"],
    "lumen": ["awaken:lumen_forest"],
    "glass_steppe": ["awaken:glass_steppe"],
    "shattered_highlands": ["awaken:shattered_highlands"],
    "frost_spires": ["awaken:frost_spires"],
    "mirror_marsh": ["awaken:mirror_marsh"],
}


def render():
    looks = {}
    seen = set()
    for look, biomes in BIOMES.items():
        name, fields = LOOKS[look]
        for b in biomes:
            bid = b if ":" in b else "minecraft:" + b
            assert bid not in seen, f"{bid} has two looks"
            seen.add(bid)
            assert fields.get("exposure", 1.0) <= 1.05, f"{look}: exposure over 1.05"
            looks["biome:" + bid] = {"_name": name, **fields}
    doc = {
        "schemaVersion": 1,
        "_about": "GENERATED by tools/terrain/looks.py (edit there). Lens looks per biome for Awakened Lands "
                  "(docs/modules/lands.md): keys biome:<id> win over the dimension's look where the camera's biome "
                  "matches; missing fields inherit from default. Merged with looks.json by Lens.",
        "looks": dict(sorted(looks.items())),
    }
    return json.dumps(doc, indent=2) + "\n"


def main(argv):
    text = render()
    if len(argv) > 1 and argv[1] == "write":
        with open(OUT, "w") as f:
            f.write(text)
        print(f"looks: {text.count('biome:')} biome looks written")
        return 0
    if len(argv) > 1 and argv[1] == "check":
        current = open(OUT).read() if os.path.exists(OUT) else ""
        if current != text:
            print("looks: looks_lands.json is stale; run tools/terrain/looks.py write")
            return 1
        print("looks: up to date")
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
