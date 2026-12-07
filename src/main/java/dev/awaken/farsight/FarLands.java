package dev.awaken.farsight;

import static dev.awaken.farsight.FarPalette.BROADLEAF;
import static dev.awaken.farsight.FarPalette.CONIFER;
import static dev.awaken.farsight.FarPalette.ACACIA;
import static dev.awaken.farsight.FarPalette.GRAVEL;
import static dev.awaken.farsight.FarPalette.SHALE;
import static dev.awaken.farsight.FarPalette.SNOW;
import static dev.awaken.farsight.FarPalette.SPRUCE;
import static dev.awaken.farsight.FarPalette.STONE;
import static dev.awaken.farsight.FarPalette.STONY;
import static dev.awaken.farsight.FarPalette.mix;
import static dev.awaken.farsight.FarPalette.scale;

import dev.awaken.farsight.FarPalette.Look;
import org.jspecify.annotations.Nullable;

/**
 * The variety mods' lands from afar (SPEC §14.2), where the vanilla biome a land stands for has another ground or another
 * forest: a wasteland is salt, not red sand; a maple wood is crimson over amber grass. Colours are the average of the
 * mods' own textures. Every other land of theirs takes its archetype's look in its own grass and leaf colours.
 */
final class FarLands {
    private FarLands() {}

    private static final int BLACK_SAND = 0x2B2B2E, BASALT = 0x4A494E, SALT = 0x8A826B, ORANGE_SAND = 0xCC9A61, PODZOL = 0x5B4322,
            LAVENDER = 0x6E6CA6, MAPLE = 0x6A2C46, DEAD_LEAVES = 0x54452D, CHAR = 0x2E2B29;

    /** A land's own look, or null where its archetype's is right. */
    static @Nullable Look look(String biome, Look base, int lawn, int leaves) {
        return switch (biome) {
            // bare ground
            case "biomesoplenty:volcanic_plains" -> of(base, mix(BLACK_SAND, lawn, 0.85f), 10, 6, BROADLEAF, leaves, SHALE);
            case "biomesoplenty:volcano" -> of(base, BASALT, 0, 0, 0, 0, STONY);
            case "biomesoplenty:wasteland" -> of(base, SALT, 4, 5, BROADLEAF, DEAD_LEAVES, 0);
            case "biomesoplenty:wasteland_steppe" -> of(base, lawn, 0, 0, 0, 0, 0);
            case "biomesoplenty:cold_desert" -> of(base, mix(GRAVEL, SNOW, 0.8f), 0, 0, 0, 0, STONY);
            case "biomesoplenty:lush_desert" -> of(base, mix(ORANGE_SAND, lawn, 0.85f), 30, 7, ACACIA, leaves, 0);
            case "biomesoplenty:tundra" -> of(base, lawn, 12, 5, BROADLEAF, leaves, 0);
            case "biomesoplenty:highland" -> of(base, lawn, 0, 0, 0, 0, 0);
            case "biomesoplenty:jade_cliffs" -> of(base, mix(lawn, STONE, 0.6f), 110, 10, CONIFER, leaves, 0);
            case "biomesoplenty:marsh", "biomesoplenty:moor", "nyctophobia:marshlands" -> of(base, base.ground(), 0, 0, 0, 0, 0);
            // flowers thick enough to colour the land
            case "biomesoplenty:lavender_field" -> of(base, mix(LAVENDER, lawn, 0.5f), 18, 7, BROADLEAF, 0x8383BE, 0);
            case "biomesoplenty:origin_valley" -> of(base, 0x76B14A, 60, 6, BROADLEAF, 0x41BD2F, 0);
            case "biomesoplenty:wintry_origin_valley" -> of(base, SNOW, 50, 6, BROADLEAF, mix(0x41BD2F, SNOW, 0.7f), 0);
            // forests of other trees
            case "biomesoplenty:maple_woods" -> of(base, lawn, 190, 8, BROADLEAF, MAPLE, 0);
            case "biomesoplenty:seasonal_forest" -> of(base, lawn, 180, 8, BROADLEAF, mix(MAPLE, SPRUCE, 0.7f), 0);
            case "biomesoplenty:snowy_maple_woods" -> of(base, base.ground(), 150, 8, BROADLEAF, mix(MAPLE, SNOW, 0.7f), 0);
            case "biomesoplenty:snowblossom_grove" -> of(base, base.ground(), 130, 8, BROADLEAF, 0xC9C8BC, 0);
            case "biomesoplenty:auroral_garden" -> of(base, base.ground(), 70, 7, BROADLEAF, leaves, 0);
            case "biomesoplenty:mystic_grove" -> of(base, lawn, 170, 8, BROADLEAF, mix(0x4482B8, leaves, 0.6f), 0);
            case "biomesoplenty:ominous_woods" -> of(base, lawn, 225, 10, BROADLEAF, 0x232336, 0);
            case "biomesoplenty:dead_forest" -> of(base, lawn, 110, 8, BROADLEAF, DEAD_LEAVES, 0);
            case "biomesoplenty:old_growth_dead_forest" -> of(base, mix(lawn, PODZOL, 0.7f), 160, 13, BROADLEAF, DEAD_LEAVES, 0);
            case "biomesoplenty:redwood_forest" -> of(base, PODZOL, 190, 28, CONIFER, 0x485F2B, 0);
            case "nyctophobia:burnt_forest" -> of(base, lawn, 70, 9, CONIFER, CHAR, 0);
            case "nyctophobia:haunted_forest" -> of(base, scale(lawn, 0.85f), 210, 12, CONIFER, SPRUCE, 0);
            case "nyctophobia:eroded_haunted_forest" -> of(base, mix(lawn, STONE, 0.75f), 130, 12, CONIFER, SPRUCE, 0);
            case "nyctophobia:haunted_lakes" -> of(base, scale(lawn, 0.85f), 110, 12, CONIFER, SPRUCE, 0);
            default -> null;
        };
    }

    private static Look of(Look base, int ground, int density, int canopy, int shape, int crown, int flags) {
        return new Look(ground, density, canopy, shape, crown, flags, base.archetype());
    }
}
