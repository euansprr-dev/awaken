package dev.awaken.farsight;

import dev.awaken.terrain.alpine.AlpineSurface;
import dev.awaken.terrain.api.CityBasin;
import dev.awaken.terrain.alpine.Erosion;

/**
 * Far forests (SPEC §20, Far Sight 2): the trees a far patch stands, as instances the client draws as opaque voxel trees
 * (a trunk and a crown, shaped by kind). Rings 1 to 4 (cells of 4 to 32 blocks) plant them, from where the real chunks end
 * to four kilometres; farther a tree is under a pixel and the ground's canopy shading carries the forest.
 *
 * <p>A place grows the same trees whichever ring asks: the land is one grid of 4-block cells, each with one spot for a tree
 * (its place in the cell, its seed), and a ring stands some of those spots, every one of them a spot of the finer ring
 * inside it too ({@link #spot}). So where one ring hands over to the next, the trees both stand are the same trees
 * ({@link #SHARED}) and only the finer ring's others come or go. A spot takes a tree as often as the forest is dense there,
 * and never on water, on slopes too steep for soil, or above the treeline (a little under the alpine snow line).
 *
 * <p>Works from a patch's corner texels ({@link FarColumns#patch}, or the real chunks' {@link FarStore#patch}), so the
 * prediction and the generated layer plant alike. Pure, allocation-free; worker threads.
 */
public final class FarTrees {
    private FarTrees() {}

    /** Trees one patch may hold (the densest ring 3 forest stands about 550), and the ints per tree. */
    public static final int MAX = 640, INTS = 4;
    /** The rings that plant trees. */
    public static final int FIRST_RING = 1, LAST_RING = 4;
    /** Set in a tree's fourth int where the next coarser ring has the same spot. */
    public static final int SHARED = 1 << 8;
    /** A 4-block cell has one spot. */
    private static final int SPOT = 4;
    /** Spots per cell, by ring (more per cell as cells grow, so forests keep their look; ring 4's are dots, the canopy
     * shading carries the forest there). */
    private static final int[] SPOTS = {0, 1, 2, 3, 1};

    /**
     * Spot {@code t} of a ring's cell (its cell coordinates), as the 4-block cell it lies in ({@link Rings#key}). Each ring
     * picks among the spots the finer ring's cells have: ring 2 two of four (across from each other), ring 3 one each from
     * three of the four ring 2 cells under it, ring 4 one of the twelve the ring 3 cells under it stand.
     */
    static long spot(int ring, int cx, int cz, int t) {
        if (ring == 4) {
            int h = Erosion.hash(cx, cz, 0x7EE4), q = h & 3;
            t = (h >>> 2 & 0xFFFF) % 3;
            cx = cx * 2 + (q & 1);
            cz = cz * 2 + (q >> 1);
            ring = 3;
        }
        if (ring == 3) {
            int h = Erosion.hash(cx, cz, 0x7EE3), none = h & 3, q = t < none ? t : t + 1;
            t = h >>> 4 + q & 1;
            cx = cx * 2 + (q & 1);
            cz = cz * 2 + (q >> 1);
            ring = 2;
        }
        if (ring == 2) {
            cz = cz * 2 + (t ^ Erosion.hash(cx, cz, 0x7EE2) & 1);
            cx = cx * 2 + t;
        }
        return Rings.key(cx, cz);
    }

    /** Whether the next coarser ring stands this spot of the ring's cell too. */
    static boolean shared(int ring, int cx, int cz, long spot) {
        if (ring >= LAST_RING) return false;
        for (int t = 0; t < SPOTS[ring + 1]; t++) if (spot(ring + 1, cx >> 1, cz >> 1, t) == spot) return true;
        return false;
    }

    /**
     * Whether the patch's texels hold all the ground under cell (i, j): its four corners, or those of them the patch has
     * (a cell along its far edges has the rest in the next patch). Where the real chunks' layer does, its trees stand;
     * everywhere else the predicted ones.
     */
    public static boolean known(int[] height, int i, int j) {
        int k = j * Rings.PATCH + i, e = i < Rings.PATCH - 1 ? 1 : 0, f = j < Rings.PATCH - 1 ? Rings.PATCH : 0;
        return height[k] != 0 && height[k + e] != 0 && height[k + f] != 0 && height[k + e + f] != 0;
    }

    /**
     * A crown's width (blocks) on a tree this tall, by shape, as the real ones grow: a tall tree's crown spreads wide.
     * One width a shape drew every tall broadleaf as a column: a lumen tree (16 tall, a crown 6 deep and 11 wide on a
     * 2-block trunk) stood 5 wide with a crown 10 deep (Euan, 2026-10-28: "some trees look very long").
     */
    public static float crownWidth(int shape, float tall) {
        return switch (shape) {
            case FarPalette.CONIFER -> 2.5f + 0.25f * tall;   // a spruce 8 tall: 4.5; a giant one 25 tall: 9
            case FarPalette.JUNGLE -> 3f + 0.3f * tall;       // a big jungle tree 25 tall: 10.5
            case FarPalette.ACACIA -> 7f;
            default -> 1.2f + 0.55f * tall;                   // an oak 6 tall: 4.5; a lumen tree 17 tall: 10.5
        };
    }

    /** A crown's base above the ground (blocks) on a tree this tall: a broadleaf's crown is a cap a few blocks deep on top. */
    public static float crownBase(int shape, float tall) {
        return switch (shape) {
            case FarPalette.CONIFER -> tall * 0.18f;
            case FarPalette.JUNGLE -> tall * 0.62f;
            case FarPalette.ACACIA -> tall * 0.68f;
            default -> tall - Math.min(0.62f * tall, 2.5f + 0.22f * tall); // an oak 6 tall: 3.7 deep; a lumen tree 17: 6.2
        };
    }

    public static boolean plants(int ring) {
        return ring >= FIRST_RING && ring <= LAST_RING;
    }

    /**
     * Plants the patch's trees into {@code out} ({@link #INTS} ints each) and returns how many:
     * <ol>
     *   <li>x and z in the patch, 1/16 block, 16 bits each;</li>
     *   <li>the ground under it at planting (a height texel; the shader stands the tree on the mesh as drawn), the
     *       canopy's height × 4 (8 bits), the shape (2 bits), a seed (6 bits);</li>
     *   <li>the crown's colour (RGB) and its width × 8 (8 bits);</li>
     *   <li>the crown's base above the ground × 4 (8 bits), and {@link #SHARED}.</li>
     * </ol>
     * The first is the spot itself: the same in every plan of the patch, so it tells one plan's trees from another's.
     * The crown texel's alpha is the shape (the generated layer's is filled in from the biome before this runs).
     */
    public static int plant(int ring, int px, int pz, int[] height, int[] colour, int[] info, int[] crown, int seaLevel, int[] out) {
        if (!plants(ring)) return 0;
        int s = Rings.cellSize(ring), spots = SPOTS[ring], last = Rings.PATCH - 1, n = 0;
        for (int j = 0; j < Rings.PATCH; j++) {
            for (int i = 0; i < Rings.PATCH; i++) {
                if (!known(height, i, j)) continue;
                int k = j * Rings.PATCH + i, e = i < last ? 1 : 0, f = j < last ? Rings.PATCH : 0;
                float density = 0f;
                boolean dry = true;
                int forest = k;
                for (int q = 0; q < 4; q++) {
                    int c = k + (q & 1) * e + (q >> 1) * f;
                    float dq = (info[c] >> 16 & 255) / 255f;
                    // the corner the forest is densest at gives the trees (a forest's edge on open ground took that
                    // ground's blank crown: flat black trees, Euan 2026-10-26)
                    if (dq > density) {
                        density = dq;
                        forest = c;
                    }
                    // water anywhere in the cell: no trees on it
                    if ((info[c] & 255) > 0) dry = false;
                }
                if (!dry || density <= 0f || (crown[forest] & 0xFFFFFF) == 0) continue;
                // the cell's corners; one in the next patch is taken to lie as far on as the last step went (the cells along a
                // patch's far edges stood no trees at all, a bare line a cell wide round every patch)
                float h00 = FarColumns.unpackHeight(height[k]);
                float h10 = e > 0 ? FarColumns.unpackHeight(height[k + 1]) : on(height, k, 1);
                float h01 = f > 0 ? FarColumns.unpackHeight(height[k + f]) : on(height, k, Rings.PATCH);
                float h11 = e > 0 && f > 0 ? FarColumns.unpackHeight(height[k + 1 + f]) : e > 0 ? on(height, k + 1, Rings.PATCH)
                        : f > 0 ? on(height, k + f, 1) : h10 + h01 - h00;
                // (that corner's water can't be seen from here: none where the ground runs down to the sea)
                if ((e == 0 || f == 0) && Math.min(h10, Math.min(h01, h11)) < seaLevel + 1) continue;
                // the cell's slope (rise per block): too steep for soil, no trees
                float gx = ((h10 - h00) + (h11 - h01)) * 0.5f / s, gz = ((h01 - h00) + (h11 - h10)) * 0.5f / s;
                float slope = (float) Math.sqrt(gx * gx + gz * gz);
                if (slope > AlpineSurface.TREE_SLOPE) continue;
                int flags = colour[k] >>> 24;
                int cx = px * Rings.PATCH + i, cz = pz * Rings.PATCH + j;
                for (int t = 0; t < spots; t++) {
                    if (n >= MAX) return n;
                    long spot = spot(ring, cx, cz, t);
                    int sx = Rings.keyX(spot), sz = Rings.keyZ(spot);
                    int hash = Erosion.hash(sx * SPOT, sz * SPOT, 0x7EE5);
                    // a spot takes a tree as often as the forest is dense (the densest forests: about two in three)
                    if (Erosion.unit(hash * 0x297A2D39) >= density * 0.72f) continue;
                    // the spot in its 4-block cell, and from there in the ring's
                    float lu = SPOT * (0.12f + 0.76f * Erosion.unit(hash)), lv = SPOT * (0.12f + 0.76f * Erosion.unit(hash * 0x2C1B3C6D));
                    float u = (sx * SPOT - cx * s + lu) / s, v = (sz * SPOT - cz * s + lv) / s;
                    float ground = h00 * (1 - u) * (1 - v) + h10 * u * (1 - v) + h01 * (1 - u) * v + h11 * u * v;
                    float wx = sx * SPOT + lu, wz = sz * SPOT + lv;
                    // the city's reserve is paved and swept of trees: none stands there far off either
                    if (CityBasin.reserved((int) Math.floor(wx), (int) Math.floor(wz))) continue;
                    // the treeline, as the chunks' own trees keep it (Awakened Alpine's awaken:treeline)
                    if ((flags & FarColumns.ALPINE) != 0 && !AlpineSurface.treeAllowed(wx, ground, wz, gx, gz)) continue;
                    int at = n * INTS;
                    // (whole numbers from the world's grid, so every ring gives the spot the same place to the last bit)
                    int lx = (sx * SPOT - px * Rings.PATCH * s) * 16 + Math.round(lu * 16), lz = (sz * SPOT - pz * Rings.PATCH * s) * 16 + Math.round(lv * 16);
                    int c = crown[forest];
                    int canopy = info[forest] >> 8 & 255;
                    // each tree a little taller or shorter than the forest's mean
                    float tall = 0.75f + 0.5f * Erosion.unit(hash >>> 3);
                    int canopyQuarter = Math.clamp(Math.round(Math.max(canopy, 16) * tall), 8, 255);
                    int shape = c >>> 24 & 3;
                    float blocks = canopyQuarter / 4f, wide = 0.8f + 0.4f * Erosion.unit(hash >>> 7);
                    out[at] = lx & 0xFFFF | (lz & 0xFFFF) << 16;
                    out[at + 1] = FarColumns.packHeight(ground) | canopyQuarter << 16 | shape << 24 | (hash >>> 26) << 26;
                    out[at + 2] = (c & 0xFFFFFF) | Math.clamp(Math.round(crownWidth(shape, blocks) * wide * 8), 8, 255) << 24;
                    out[at + 3] = Math.clamp(Math.round(crownBase(shape, blocks) * 4), 0, 255) | (shared(ring, cx, cz, spot) ? SHARED : 0);
                    n++;
                }
            }
        }
        return n;
    }

    /** The height a corner past {@code at} would have if the ground ran on as it does up to it ({@code step} texels back). */
    private static float on(int[] height, int at, int step) {
        float h = FarColumns.unpackHeight(height[at]);
        return height[at - step] == 0 ? h : 2 * h - FarColumns.unpackHeight(height[at - step]);
    }
}
