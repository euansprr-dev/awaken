package dev.awaken.lens.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One dimension's look, as a flat float array so the client can ease between looks every tick without allocating.
 * Field order is the layout {@link LensParams} packs into the shader's parameter texture.
 */
final class Look {
    private Look() {}

    static final int EXPOSURE = 0, CONTRAST = 1, SATURATION = 2, WARMTH = 3, SHADOW_TINT = 4, HIGHLIGHT_TINT = 7,
            SPLIT_TONE = 10, VIGNETTE = 11, BLOOM = 12, BLOOM_THRESHOLD = 13, SKY_BLOOM = 14, SHAFTS = 15, HAZE = 16,
            HAZE_START = 17, HAZE_TINT = 18, HAZE_TINT_MIX = 21, HAZE_DESATURATE = 22, SUNSET_WARMTH = 23, SUN_GLOW = 24,
            // Lens 2 (Cinematic and Ultra, SPEC §22): the sun's light and shade, ambient occlusion, the filmic shoulder
            LIGHT = 25, SHADE = 26, SHADE_TINT = 27, KEY_WARMTH = 30, AO = 31, FILMIC = 32,
            // and its atmosphere: the sunlit mist and how high it reaches, lights glowing in fog, the sky's scattering
            MIST = 33, MIST_HEIGHT = 34, FOG_GLOW = 35, SKY_GLOW = 36,
            // and water and magic: reflections on water, heat shimmer, frost at the frame's edge, emissive glow
            WATER = 37, HEAT = 38, FROST = 39, GLOW = 40,
            // and the sky: how much of it Lens's own volumetric clouds cover (0: none, vanilla's stay)
            CLOUDS = 41,
            // and plants (SPEC §22 "Plants"): how dark a plant's contact shadow is where it leaves the ground (a solid's
            // is 1), how far along the sun's ray it reaches (blocks, up to 4), how much of the ambient shade a plant
            // takes, how much sun a lit blade lets through to its shaded side, and how much the ambient shade lifts on
            // open land in the sun by day
            PLANT_SHADE = 42, PLANT_REACH = 43, PLANT_AO = 44, PLANT_SUN = 45, OPEN_LIFT = 46, SIZE = 47;

    /** The neutral look: the frame exactly as the game drew it, apart from the dither. */
    static float[] neutral() {
        float[] v = new float[SIZE];
        v[EXPOSURE] = v[CONTRAST] = v[SATURATION] = 1.0f;
        for (int i = 0; i < 3; i++) v[SHADOW_TINT + i] = v[HIGHLIGHT_TINT + i] = v[HAZE_TINT + i] = 0.5f;
        v[BLOOM_THRESHOLD] = 1.0f;
        v[HAZE_START] = 0.4f;
        for (int i = 0; i < 3; i++) v[SHADE_TINT + i] = 1.0f;
        // (a plant's shade as near a solid's as the numbers go: whole where it leaves the ground, over the longest reach,
        // and the whole ambient shade; /awaken lens plants off is the old light exactly)
        v[PLANT_SHADE] = v[PLANT_AO] = 1.0f;
        v[PLANT_REACH] = 4.0f;
        return v;
    }

    /**
     * Whether a look's number at {@code i} is a scale of the picture (exposure, contrast, saturation): a look laid over
     * another ({@link Looks#shift}) multiplies these and adds the rest.
     */
    static boolean scales(int i) {
        return i == EXPOSURE || i == CONTRAST || i == SATURATION;
    }

    /** Reads a look; missing fields keep the values from {@code base}. */
    static float[] parse(JsonObject o, float[] base) {
        float[] v = base.clone();
        num(o, "exposure", v, EXPOSURE);
        num(o, "contrast", v, CONTRAST);
        num(o, "saturation", v, SATURATION);
        num(o, "warmth", v, WARMTH);
        rgb(o, "shadowTint", v, SHADOW_TINT);
        rgb(o, "highlightTint", v, HIGHLIGHT_TINT);
        num(o, "splitTone", v, SPLIT_TONE);
        num(o, "vignette", v, VIGNETTE);
        num(o, "bloom", v, BLOOM);
        num(o, "bloomThreshold", v, BLOOM_THRESHOLD);
        num(o, "skyBloom", v, SKY_BLOOM);
        num(o, "shafts", v, SHAFTS);
        num(o, "haze", v, HAZE);
        num(o, "hazeStart", v, HAZE_START);
        rgb(o, "hazeTint", v, HAZE_TINT);
        num(o, "hazeTintMix", v, HAZE_TINT_MIX);
        num(o, "hazeDesaturate", v, HAZE_DESATURATE);
        num(o, "sunsetWarmth", v, SUNSET_WARMTH);
        num(o, "sunGlow", v, SUN_GLOW);
        num(o, "light", v, LIGHT);
        num(o, "shade", v, SHADE);
        rgb(o, "shadeTint", v, SHADE_TINT);
        num(o, "keyWarmth", v, KEY_WARMTH);
        num(o, "ao", v, AO);
        num(o, "filmic", v, FILMIC);
        num(o, "mist", v, MIST);
        num(o, "mistHeight", v, MIST_HEIGHT);
        num(o, "fogGlow", v, FOG_GLOW);
        num(o, "skyGlow", v, SKY_GLOW);
        num(o, "water", v, WATER);
        num(o, "heat", v, HEAT);
        num(o, "frost", v, FROST);
        num(o, "glow", v, GLOW);
        num(o, "clouds", v, CLOUDS);
        num(o, "plantShade", v, PLANT_SHADE);
        num(o, "plantReach", v, PLANT_REACH);
        num(o, "plantAo", v, PLANT_AO);
        num(o, "plantSun", v, PLANT_SUN);
        num(o, "openLift", v, OPEN_LIFT);
        return v;
    }

    /**
     * Where a single number of a look sits by its name in the looks files, or -1 (a colour, or no such name): what a
     * grade's {@code look.scale} and {@code look.add} address (LensGrades).
     */
    static int index(String key) {
        return switch (key) {
            case "exposure" -> EXPOSURE;
            case "contrast" -> CONTRAST;
            case "saturation" -> SATURATION;
            case "warmth" -> WARMTH;
            case "splitTone" -> SPLIT_TONE;
            case "vignette" -> VIGNETTE;
            case "bloom" -> BLOOM;
            case "bloomThreshold" -> BLOOM_THRESHOLD;
            case "skyBloom" -> SKY_BLOOM;
            case "shafts" -> SHAFTS;
            case "haze" -> HAZE;
            case "hazeStart" -> HAZE_START;
            case "hazeTintMix" -> HAZE_TINT_MIX;
            case "hazeDesaturate" -> HAZE_DESATURATE;
            case "sunsetWarmth" -> SUNSET_WARMTH;
            case "sunGlow" -> SUN_GLOW;
            case "light" -> LIGHT;
            case "shade" -> SHADE;
            case "keyWarmth" -> KEY_WARMTH;
            case "ao" -> AO;
            case "filmic" -> FILMIC;
            case "mist" -> MIST;
            case "mistHeight" -> MIST_HEIGHT;
            case "fogGlow" -> FOG_GLOW;
            case "skyGlow" -> SKY_GLOW;
            case "water" -> WATER;
            case "glow" -> GLOW;
            case "plantShade" -> PLANT_SHADE;
            case "plantReach" -> PLANT_REACH;
            case "plantAo" -> PLANT_AO;
            case "plantSun" -> PLANT_SUN;
            case "openLift" -> OPEN_LIFT;
            default -> -1;
        };
    }

    private static void num(JsonObject o, String key, float[] v, int i) {
        JsonElement e = o.get(key);
        if (e != null) v[i] = e.getAsFloat();
    }

    private static void rgb(JsonObject o, String key, float[] v, int i) {
        JsonElement e = o.get(key);
        if (e == null) return;
        JsonArray a = e.getAsJsonArray();
        for (int k = 0; k < 3; k++) v[i + k] = a.get(k).getAsFloat();
    }
}
