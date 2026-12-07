package dev.awaken.lens;

import dev.awaken.Awaken;
import dev.awaken.core.test.AwakenTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The shipped rain stays neutral and restrained at the game's native weather texture footprint; the heightfield sees a
 * roof the game's heightmaps skip.
 */
final class LensTests {
    private LensTests() {}

    static void register() {
        AwakenTests.register("lens_heights_skipped_roof", 20, LensTests::skippedRoof);
        // the shipped grade reads (SPEC §22 "Grades"): a grade that fails to parse just leaves the Look page's list
        AwakenTests.register("lens_grade_vivid_reads", 20, h -> {
            try (var stream = LensTests.class.getResourceAsStream("/assets/awaken/lens_grade/vivid.json")) {
                h.assertTrue(stream != null, "the Vivid grade is packaged");
                LensGrade g = LensGrade.parse("vivid", com.google.gson.JsonParser.parseReader(
                        new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
                h.assertTrue(g.name().equals("Vivid") && g.order() > LensGrade.AWAKEN.order(), "named, and after the look as built");
                float sum = 0;
                for (float v : g.colour()) sum += v;
                h.assertTrue(sum > 0f, "it has a colour step");
                for (float v : LensGrade.AWAKEN.colour()) h.assertTrue(v == 0f, "the look as built has none");
                h.succeed();
            } catch (java.io.IOException | RuntimeException ex) {
                h.fail("the Vivid grade did not read: " + ex.getMessage());
            }
        });
        // the Air's horizon on the CPU against lens_air.glsl's own numbers (SPEC §22 "The game's fog under the Air")
        AwakenTests.register("lens_air_horizon", 20, h -> {
            float[] c = new float[3];
            // noon, looking away from the sun: dayH, no glow
            LensAir.horizon(0f, 1f, 0f, 1f, 0f, 0f, c);
            h.assertTrue(Math.abs(c[0] - 0.83f) < 1.0e-3f && Math.abs(c[1] - 0.86f) < 1.0e-3f && Math.abs(c[2] - 0.98f) < 1.0e-3f, "noon is dayH");
            // midnight: nightH
            LensAir.horizon(0f, 1f, 0f, -1f, 0f, 0f, c);
            h.assertTrue(Math.abs(c[0] - 0.050f) < 1.0e-3f && Math.abs(c[1] - 0.076f) < 1.0e-3f && Math.abs(c[2] - 0.155f) < 1.0e-3f, "midnight is nightH");
            // the sun on the horizon: gold toward it, violet away
            float[] away = new float[3];
            LensAir.horizon(1f, 0f, 1f, 0f, 0f, 0f, c);
            LensAir.horizon(-1f, 0f, 1f, 0f, 0f, 0f, away);
            h.assertTrue(c[0] > c[2] && away[2] > away[0], "dusk: warm at the sun, violet away from it");
            // rain greys it and never brightens it
            float[] wet = new float[3];
            LensAir.horizon(0f, 1f, 0f, 1f, 0f, 1f, wet);
            h.assertTrue(wet[2] < 0.98f && Math.abs(wet[0] - wet[2]) < 0.12f, "rain: a cool grey");
            h.succeed();
        });
        AwakenTests.register("lens_far_fog", 20, LensTests::farFog);
        AwakenTests.register("lens_rain_texture", 20, h -> {
            try (var stream = LensTests.class.getResourceAsStream("/assets/minecraft/textures/environment/rain.png")) {
                h.assertTrue(stream != null, "the weather texture is packaged at vanilla's rain path");
                var image = javax.imageio.ImageIO.read(stream);
                h.assertTrue(image != null && image.getWidth() == 64 && image.getHeight() == 256,
                        "rain keeps the existing 64 by 256 texture footprint and UV scale");
                long alpha = 0;
                int visible = 0, peak = 0, maxRow = 0;
                for (int y = 0; y < image.getHeight(); y++) {
                    int row = 0;
                    for (int x = 0; x < image.getWidth(); x++) {
                        int rgba = image.getRGB(x, y), a = rgba >>> 24;
                        if (a == 0) continue;
                        int r = rgba >> 16 & 255, g = rgba >> 8 & 255, b = rgba & 255;
                        h.assertTrue(r == g && g == b, "rain has no painted blue cast");
                        h.assertTrue(r >= 180 && r <= 225, "silver grey rather than emissive white");
                        visible++; row++; alpha += a; peak = Math.max(peak, a);
                    }
                    maxRow = Math.max(maxRow, row);
                }
                h.assertTrue(visible >= 200 && visible <= 600, "sparse streaks, no continuous rain veil: " + visible);
                h.assertTrue(peak >= 80 && peak <= 145, "soft opacity without opaque bands: " + peak);
                double mean = alpha / (64.0 * 256);
                h.assertTrue(mean >= 0.5 && mean <= 2.5, "restrained total opacity: " + mean);
                h.assertTrue(maxRow <= 6, "individual thin drops, no horizontal band: " + maxRow);
                rainSplash(h);
                h.succeed();
            } catch (java.io.IOException ex) {
                h.fail("rain texture did not decode: " + ex.getMessage());
            }
        });
    }

    /**
     * The fog made for Far Sight (SPEC §22 "One air to the horizon"): the CPU's layers are the shader's, and the curve does
     * what it is for: near land clear, even steps to the horizon, whole at the end, low, and a tree one thing.
     */
    private static void farFog(GameTestHelper h) {
        String glsl;
        try (var in = LensTests.class.getResourceAsStream("/assets/awaken/shaders/include/lens_far_fog.glsl")) {
            h.assertTrue(in != null, "the curve's shader side is packaged");
            glsl = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            h.fail("lens_far_fog.glsl did not read: " + ex.getMessage());
            return;
        }
        String[] names = {"AIR_LOW", "AIR_LOW_HEIGHT", "AIR_HIGH_HEIGHT", "AIR_DEEP"};
        float[] here = {LensFarFog.LOW, LensFarFog.LOW_HEIGHT, LensFarFog.HIGH_HEIGHT, LensFarFog.DEEP};
        for (int i = 0; i < names.length; i++) {
            var m = java.util.regex.Pattern.compile("\\b" + names[i] + " = (-?[0-9.]+)").matcher(glsl);
            h.assertTrue(m.find() && Float.parseFloat(m.group(1)) == here[i], names[i] + " is the shader's");
        }
        float[] hides = new float[4];
        for (float blue = 0f; blue <= 1f; blue += 0.25f) {
            LensFarFog.detail(blue, hides);
            h.assertTrue(hides[0] < hides[2] && hides[2] + 0.05f < hides[3] && hides[3] <= hides[1], "the trees go after the blocks start to, and are gone by where those are");
        }
        float[] day = new float[2], land = new float[2], dusk = new float[2], wet = new float[2], thick = new float[2];
        LensFarFog.curve(0.9f, 0f, false, 0f, 1f, day, 0);
        LensFarFog.curve(0.9f, 0f, true, 0f, 1f, land, 0);
        LensFarFog.curve(0f, 0f, false, 0f, 1f, dusk, 0);
        LensFarFog.curve(0.9f, 1f, false, 0f, 1f, wet, 0);
        LensFarFog.curve(0.9f, 0f, false, 0f, 2f, thick, 0);
        float end = 14592f, before = 0f;
        for (float d = 32f; d < end; d *= 2f) {
            float f = level(day, end, d);
            h.assertTrue(f > before && f < level(dusk, end, d) && level(dusk, end, d) < level(wet, end, d), "thicker by distance, at dusk and in rain, at " + d);
            h.assertTrue(level(land, end, d) < f, "a land with a sky of its own keeps its thinner day, at " + d);
            before = f;
        }
        h.assertTrue(level(day, end, 64f) < 0.27f && level(day, end, 4000f) > 0.88f && level(day, end, 4000f) < 0.94f, "near land clear, ridges still there at four kilometres");
        h.assertTrue(level(day, end, 128f) > 0.38f && level(day, end, 1000f) > 0.78f, "thick from where the real chunks end at eight chunks, and by a kilometre");
        h.assertTrue(LensAir.blue(0.9f, 0f) == 1f && LensAir.blue(0f, 0f) < 0.1f && LensAir.blue(-0.5f, 0f) == 0f && LensAir.blue(0.9f, 1f) == 0f, "the air is blue by clear day only");
        h.assertTrue(level(day, end, end) == 1f && level(day, 3456f, 3456f) == 1f, "whole where the land ends, on both settings");
        // twice as thick: what stood two kilometres off stands one off (the four blocks before it starts aside)
        h.assertTrue(Math.abs(level(thick, end, 1004f) - level(day, end, 2004f)) < 0.002f, "a thickness brings it nearer");
        float foot = up(day, end, 4000f, 0f), peak = up(day, end, 4000f, 250f), tree = up(day, end, 400f, 0f) - up(day, end, 400f, 20f);
        h.assertTrue(foot - peak > 0.1f, "a mountain's feet go before its peak");
        h.assertTrue(tree > 0f && tree < 0.03f, "a tree is one thing: " + tree);
        // a box's nearest distance and its top never have more fog than a point on it (what isn't drawn is hidden)
        float least = up(day, end, 3000f, 60f);
        for (float y = -20f; y <= 60f; y += 20f) {
            for (float d = 3000f; d <= 5000f; d += 500f) {
                float far = LensFarFog.amount(day[0], day[1], end, 0f, (float) Math.hypot(d, y), d, y);
                h.assertTrue(far >= least - 1.0e-5f, "the nearest and highest point has the least fog");
            }
        }
        h.succeed();
    }

    private static float level(float[] curve, float end, float d) {
        return up(curve, end, d, 0f);
    }

    private static float up(float[] curve, float end, float d, float y) {
        return LensFarFog.amount(curve[0], curve[1], end, 0f, d, d, y);
    }

    /**
     * Rain lands in the streaks' grey (SPEC §22): the rain particle names our splash sprites, each a few opaque neutral
     * pixels (the particle's layer is opaque), while the water splash keeps vanilla's.
     */
    private static void rainSplash(GameTestHelper h) throws java.io.IOException {
        String rain;
        try (var in = LensTests.class.getResourceAsStream("/assets/minecraft/particles/rain.json")) {
            h.assertTrue(in != null, "the rain particle's definition is packaged");
            rain = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        h.assertTrue(!rain.contains("minecraft:splash"), "rain no longer lands in the water splash's blue sprites");
        for (int i = 0; i < 4; i++) {
            h.assertTrue(rain.contains("\"awaken:rain_splash_" + i + "\""), "rain names splash sprite " + i);
            try (var in = LensTests.class.getResourceAsStream("/assets/awaken/textures/particle/rain_splash_" + i + ".png")) {
                h.assertTrue(in != null, "splash sprite " + i + " is packaged");
                var image = javax.imageio.ImageIO.read(in);
                h.assertTrue(image != null && image.getWidth() == 8 && image.getHeight() == 8, "splash " + i + " is 8 by 8");
                int visible = 0;
                for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                    int rgba = image.getRGB(x, y), a = rgba >>> 24;
                    if (a == 0) continue;
                    int r = rgba >> 16 & 255, g = rgba >> 8 & 255, b = rgba & 255;
                    h.assertTrue(a == 255, "splash " + i + " is fully on or off for the opaque layer");
                    h.assertTrue(r == g && g == b && r >= 150 && r <= 215, "splash " + i + " is the rain's neutral grey");
                    visible++;
                }
                h.assertTrue(visible >= 1 && visible <= 4, "splash " + i + " is a few drops: " + visible);
            }
        }
    }

    /**
     * Lens 2's heightfield sees every roof (SPEC §22): Carillon's clay tiles cover their column (in the motion tag since
     * SPEC §1's rule, so the heightmaps count them themselves), under leaves too; a stone-brick roof and a torch read
     * exactly as the heightmaps say; a sign or a cobweb, which vanilla leaves out of the tag, is no roof.
     */
    private static void skippedRoof(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos o = h.absolutePos(new BlockPos(0, 2, 0));
        for (int dx = 0; dx < 5; dx++) for (int dy = 0; dy < 10; dy++) for (int dz = 0; dz < 5; dz++) {
            level.setBlock(o.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        Block tiles = BuiltInRegistries.BLOCK.getValue(Awaken.id("clay_tiles"));
        h.assertTrue(tiles != Blocks.AIR, "Carillon's clay tiles are registered");
        h.assertFalse(LensHeights.skipped(tiles.defaultBlockState()), "the heightmaps count clay tiles themselves");
        h.assertFalse(LensHeights.skipped(Blocks.STONE_BRICKS.defaultBlockState()), "the heightmaps count stone bricks themselves");
        h.assertFalse(LensHeights.skipped(Blocks.TORCH.defaultBlockState()), "a torch is no roof");
        h.assertFalse(LensHeights.skipped(Blocks.OAK_SIGN.defaultBlockState()), "a sign is no roof");
        h.assertFalse(LensHeights.skipped(Blocks.COBWEB.defaultBlockState()), "a cobweb is no roof");
        for (int dx = 1; dx <= 3; dx += 2) for (int dz = 1; dz <= 3; dz += 2) {
            level.setBlock(o.offset(dx, 0, dz), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(o.offset(1, 3, 1), tiles.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(o.offset(3, 3, 1), Blocks.STONE_BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(o.offset(1, 1, 3), Blocks.TORCH.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(o.offset(3, 3, 3), tiles.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(o.offset(3, 4, 3), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), Block.UPDATE_CLIENTS);
        int y = o.getY();
        int[] t = tops(level, o.offset(1, 0, 1));
        h.assertValueEqual(t[1], y + 4, "the clay-tile roof covers its column");
        h.assertValueEqual(t[0], y + 4, "and blocks motion there");
        t = tops(level, o.offset(3, 0, 1));
        h.assertValueEqual(t[1], y + 4, "a stone-brick roof as the heightmap has it");
        t = tops(level, o.offset(1, 0, 3));
        h.assertValueEqual(t[1], y + 1, "a torch on the floor leaves the floor the top");
        t = tops(level, o.offset(3, 0, 3));
        h.assertValueEqual(t[0], y + 5, "leaves over the tiles top everything that blocks motion");
        h.assertValueEqual(t[1], y + 4, "and the tiles are the roof under them");
        h.succeed();
    }

    private static int[] tops(ServerLevel level, BlockPos at) {
        LevelChunk ch = level.getChunkAt(at);
        boolean[] has = new boolean[ch.getSectionsCount()];
        int[] out = new int[2];
        LensHeights.sections(ch, has);
        LensHeights.column(ch, has, at.getX() & 15, at.getZ() & 15, out);
        return out;
    }
}
