package dev.awaken.farsight.voxel;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * Turns a {@link VoxelSnapshot} into the quads Far Sight draws for it (SPEC §20, City Sight): level 0 block for block,
 * levels 1-3 in cells of 2, 4 and 8 blocks. One instance per worker thread (it reuses its arrays).
 *
 * <p>Level 0: every face of a cube (FULL or SOFT) that no opaque cube hides, merged into the largest rectangles of the
 * same look, tint and light (greedy meshing), so a wall of one brick is a few quads; slabs, beds and the like as their
 * box, carpets and snow layers as their top, water as its surface (at 14/16) and the sides it shows. Each face carries
 * the light of the air in front of it, as the game lights it. Thin things (fences, panes, bars, doors) as their own
 * boxes and plants as two crossed quads go in a level-0 detail run of their own, drawn only while a block is big enough
 * on screen to show them (SPEC §20 C). Coarser levels: a cell is solid where at least half its
 * blocks are (so thin things thin out with distance, never swell), wearing the look most of its blocks have, and on
 * top the look most of its columns' highest blocks have (roofs from above).
 *
 * <p>A quad is four ints: {@code x16 | z16 << 9 | dir << 18 | eu << 21 | lod << 30}, {@code y16 | ev << 14 | detail << 28},
 * {@code look | slot << 16}, {@code tint | sky << 24 | block << 28}: its least corner in sixteenths of a block (x, z in
 * the chunk, y from the level's floor), its face (down, up, north, south, west, east; 6 and 7 a plant's two diagonals,
 * from the corner toward +x +z and toward +x -z), its extent along the face's u and v axes (x and z for up and down, x
 * and y for north and south, z and y for west and east, the diagonal and y for a plant) in sixteenths, its look and
 * chunk slot, its tint (0xRRGGBB) and light.
 */
public final class VoxelMesher {
    /** How a block's faces look: the client's models and colours (a test's stand-in). */
    public interface Looks {
        /**
         * The face of block state {@code id} toward {@code dir} (down, up, north, south, west, east): its look (0..65535)
         * and, from bit 16, its tint index + 1 (0 untinted); -1 for none.
         */
        int face(int id, int dir);

        /** The tint (0xRRGGBB) of a face of state {@code id} with tint index {@code tintIndex} in this biome. */
        int tint(int id, int tintIndex, @Nullable Holder<Biome> biome);

        /** A thin block (a pane, a door) closing a dark room, seen from outside: its face toward dir, drawn as a window. */
        int window(int id, int dir);

        /**
         * A standing plant's two sheets (grass, flowers, crops: a model of upright sheets inside the block), each as
         * {@link #face} gives one; drawn as two crossed quads whatever the block's outline. Null for anything else.
         */
        default int @Nullable [] plant(int id) {
            return null;
        }

        /** Whether this look is cut out, showing what lies behind it through its holes (petals on the ground, rails). */
        default boolean holes(int look) {
            return false;
        }

        /** The colour (0xRRGGBB) state {@code id}'s face toward dir shows from afar: its texture's average, tinted. */
        default int colour(int id, int dir, @Nullable Holder<Biome> biome) {
            return 0x808080;
        }

        /** The player's brightness setting (0 moody, 1 bright): how far a dim light level lifts in the game's lightmap. */
        default float brightness() {
            return 0.5f;
        }
    }

    public static final int LEVELS = 4, INTS = 4;
    /** The water texture's average grey and opacity (water_still.png), as the game blends it over what lies under it. */
    public static final float WATER_GREY = 0.694f, WATER_ALPHA = 0.706f;
    /** Blocks each way water's colour blends over (the game's default blend is 2: a little wider, seen from afar). */
    static final int BLEND = 4;
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    private static final long PRESENT = 1L << 63;

    private final Looks looks;
    private final int waterId = Block.BLOCK_STATE_REGISTRY.getId(Blocks.WATER.defaultBlockState());
    /** What a dark room's mouth shows (its curtain): stone, unlit. */
    private final int curtainId = Block.BLOCK_STATE_REGISTRY.getId(Blocks.STONE.defaultBlockState());
    private int[] ids = new int[0];
    private byte[] kinds = new byte[0];
    /** Per state id, {@link #kindOf} once asked (0: not yet). */
    private byte[] own = new byte[0];
    /** Per block: the air of a dark room (open, no sky light, at most a glimmer of lamp light). */
    private boolean[] darkAir = new boolean[0];
    private long[] mask = new long[0];
    private final int[][] out = new int[LEVELS][];
    private final int[] size = new int[LEVELS];
    private VoxelSnapshot snap;
    private int height, yBase, slot, lod;
    private int minY16, maxY16;
    // the coarse grids: solid look per cell (0 empty, -1 water, else state id + 1) and the up faces' look (a water
    // cell's: -1 - the row of its highest water block in the cell)
    private int[] coarse = new int[0], coarseTop = new int[0];

    public VoxelMesher(Looks looks) {
        this.looks = looks;
        for (int l = 0; l < LEVELS; l++) out[l] = new int[4096];
    }

    /** The quads of one chunk, every level. {@code slot} is written into each quad. */
    public VoxelMesh mesh(VoxelSnapshot s, int slot) {
        snap = s;
        this.slot = slot;
        height = s.height();
        yBase = (s.minY() - s.levelMinY()) * 16;
        int n = 256 * height;
        if (ids.length < n) {
            ids = new int[n];
            kinds = new byte[n];
            darkAir = new boolean[n];
        }
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int i = index(x, y, z), id = s.state(x, y, z);
                    byte k = id == 0 ? VoxelKinds.AIR : kindOf(id);
                    ids[i] = id;
                    kinds[i] = k;
                    darkAir[i] = VoxelKinds.open(k) && s.skyLight(x, y, z) == 0 && s.blockLight(x, y, z) <= 2;
                }
            }
        }
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        int[][] quads = new int[LEVELS][];
        int[][] starts = new int[LEVELS][8];
        for (int l = 0; l < LEVELS; l++) {
            lod = l;
            size[l] = 0;
            minY16 = Integer.MAX_VALUE;
            maxY16 = Integer.MIN_VALUE;
            if (l == 0) level0();
            else coarse(1 << l);
            quads[l] = byFace(out[l], size[l], starts[l]);
            if (size[l] > 0) {
                lo = Math.min(lo, minY16);
                hi = Math.max(hi, maxY16);
            }
        }
        snap = null;
        int levelMin = s.levelMinY();
        return new VoxelMesh(s.chunkX(), s.chunkZ(), slot, lo == Integer.MAX_VALUE ? 0 : levelMin + Math.floorDiv(lo, 16),
                hi == Integer.MIN_VALUE ? 0 : levelMin + Math.floorDiv(hi + 15, 16), s.ground(), quads, starts);
    }

    /**
     * What a block is here: its kind ({@link VoxelKinds}), but a standing plant is a thin thing whatever its outline, and
     * one under water is water. Taken by its outline, tall grass was a whole cube, two high, and short grass a box: their
     * model has no face up, down or along an axis, so most of their faces wore the bare texture, untinted, and the far
     * meadows were strewn with grey blocks that weren't there up close (Euan, 2026-12-07).
     */
    private byte kindOf(int id) {
        if (id >= own.length) own = Arrays.copyOf(own, Math.max(id + 1, Block.BLOCK_STATE_REGISTRY.size()));
        byte k = own[id];
        if (k != VoxelKinds.UNKNOWN) return k;
        k = VoxelKinds.kind(id);
        if ((k == VoxelKinds.SOFT || k == VoxelKinds.BOX || k == VoxelKinds.FLAT) && looks.plant(id) != null) {
            k = VoxelKinds.inWater(id) ? VoxelKinds.WATER : VoxelKinds.THIN;
        }
        own[id] = k;
        return k;
    }

    /**
     * The level's quads grouped by face (down, up, north, south, west, east), then the detail run; starts[d] the first
     * of group d, in quads ([7] the count).
     */
    private static int[] byFace(int[] q, int n, int[] starts) {
        int[] count = new int[7];
        for (int i = 0; i < n; i += INTS) count[group(q, i)]++;
        starts[0] = 0;
        for (int d = 0; d < 7; d++) starts[d + 1] = starts[d] + count[d];
        int[] at = Arrays.copyOf(starts, 7), sorted = new int[n];
        for (int i = 0; i < n; i += INTS) {
            int to = at[group(q, i)]++ * INTS;
            System.arraycopy(q, i, sorted, to, INTS);
        }
        return sorted;
    }

    private static int group(int[] q, int i) {
        return (q[i + 1] >>> 28 & 1) != 0 ? 6 : q[i] >> 18 & 7;
    }

    /**
     * Light in steps of three (0, 3, 6 .. 15): a level's difference doesn't show from where City Sight draws, and
     * walls lit a level apart then merge into one quad.
     */
    private static int step(int light) {
        return Math.min(15, (light + 1) / 3 * 3);
    }

    private static int index(int x, int y, int z) {
        return (y << 8) | (z << 4) | x;
    }

    private byte kindAt(int x, int y, int z) {
        // under the snapshot: the ground it was cut from (or the world's floor)
        if (y < 0) return VoxelKinds.FULL;
        if (y >= height || x < 0 || x > 15 || z < 0 || z > 15) return VoxelKinds.AIR;
        return kinds[index(x, y, z)];
    }

    // ---- level 0 ----------------------------------------------------------------------------------------------------

    private void level0() {
        // the cubes' faces, merged; then boxes, sheets and water's sides one by one
        for (int dir = 0; dir < 6; dir++) greedy(dir);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    byte k = kinds[index(x, y, z)];
                    if (k == VoxelKinds.BOX || k == VoxelKinds.FLAT) box(x, y, z, k);
                    else if (k == VoxelKinds.WATER) waterSides(x, y, z);
                    else if (k == VoxelKinds.THIN) {
                        thinWalls(x, y, z);
                        detail(x, y, z);
                    }
                }
            }
        }
    }

    /** The key of the cube or water face at (x, y, z) toward dir, or 0 if none shows. */
    private long faceKey(int x, int y, int z, int dir) {
        int i = index(x, y, z);
        byte k = kinds[i];
        int nx = x + DX[dir], ny = y + DY[dir], nz = z + DZ[dir];
        byte nk = kindAt(nx, ny, nz);
        int look, offset;
        int id = ids[i];
        boolean curtain = false;
        if (k == VoxelKinds.FULL || k == VoxelKinds.SOFT) {
            if (nk == VoxelKinds.FULL) return 0;
            if (k == VoxelKinds.SOFT && nk == VoxelKinds.SOFT && ids[index(nx, ny, nz)] == id) return 0;
            // a face into a dark room (no sky, hardly a lamp) shows from afar only through its windows and doors, which
            // close it (thinWalls): never drawn
            if (dark(nx, ny, nz)) return 0;
            look = looks.face(id, dir);
            offset = (dir & 1) == 1 ? 16 : 0;
        } else if (k == VoxelKinds.WATER) {
            // the surface only: under another water block, or a block above, nothing shows from afar
            if (dir != 1 || nk == VoxelKinds.WATER || nk == VoxelKinds.FULL || nk == VoxelKinds.SOFT) return 0;
            id = waterId;
            look = looks.face(waterId, 1);
            offset = 14;
        } else if (darkAir[i] && ny >= 0 && ny < height && VoxelKinds.open(nk) && !dark(nx, ny, nz)) {
            // a dark room open to the light (an undercut, a cave's mouth): its faces aren't drawn, so where the light
            // ends it gets an unlit curtain, as the dark there looks from afar, never a hole through to the sky
            // (Euan, 2026-10-26: the sky showed under the ledge at the basin's rim). Past the chunk's side counts as
            // light (as the snapshot reads it): a curtain the next chunk's dark hides costs a quad, a missing one a slit
            id = curtainId;
            look = looks.face(curtainId, dir);
            offset = (dir & 1) == 1 ? 16 : 0;
            curtain = true;
        } else {
            return 0;
        }
        if (look < 0) return 0;
        int tint = 0xFFFFFF;
        if (!curtain && (look >>> 16) != 0) {
            tint = id == waterId ? overFloor(x, y, z, waterTint(x, y, z, (look >>> 16) - 1))
                    : looks.tint(id, (look >>> 16) - 1, snap.biome(x, y, z)) & 0xFFFFFF;
        }
        int sky = curtain ? 0 : step(snap.skyLight(nx, ny, nz)), block = curtain ? 0 : step(snap.blockLight(nx, ny, nz));
        return PRESENT | (long) offset << 52 | (long) block << 48 | (long) sky << 44 | (long) tint << 16 | (look & 0xFFFF);
    }

    /** Whether (x, y, z) is the air of a dark room: open, no sky light, at most a glimmer of lamp light. */
    private boolean dark(int x, int y, int z) {
        return x >= 0 && x <= 15 && z >= 0 && z <= 15 && y >= 0 && y < height && darkAir[index(x, y, z)];
    }

    /**
     * Panes, doors and bars between a dark room and the light: their outward face, as a window (dark glass, a door),
     * so a room whose inner faces aren't drawn never shows through to the sky. A plant, a vine or a pebble at a cave's
     * mouth is no window: there the dark's own curtain closes it (faceKey).
     */
    private void thinWalls(int x, int y, int z) {
        if (dark(x, y, z) || ids[index(x, y, z)] == 0) return;
        int id = ids[index(x, y, z)];
        int[] boxes = VoxelKinds.parts(id);
        if (boxes.length == 0 || VoxelKinds.sheet(boxes[0]) || looks.plant(id) != null) return;
        for (int dir = 2; dir < 6; dir++) {
            int ox = x - DX[dir], oz = z - DZ[dir], nx = x + DX[dir], nz = z + DZ[dir];
            if (!dark(ox, y, oz)) continue;
            byte nk = kindAt(nx, y, nz);
            if (nk == VoxelKinds.FULL || dark(nx, y, nz)) continue;
            int look = looks.window(id, dir);
            if (look < 0) continue;
            int sky = step(snap.skyLight(nx, y, nz)), block = step(snap.blockLight(nx, y, nz));
            int bx = x * 16, by = y * 16, bz = z * 16;
            switch (dir) {
                case 2 -> quad(bx, by, bz, 2, 16, 16, look & 0xFFFF, 0xFFFFFF, sky, block);
                case 3 -> quad(bx, by, bz + 16, 3, 16, 16, look & 0xFFFF, 0xFFFFFF, sky, block);
                case 4 -> quad(bx, by, bz, 4, 16, 16, look & 0xFFFF, 0xFFFFFF, sky, block);
                default -> quad(bx + 16, by, bz, 5, 16, 16, look & 0xFFFF, 0xFFFFFF, sky, block);
            }
        }
    }

    private void greedy(int dir) {
        boolean y = dir < 2;
        int slices = y ? height : 16, uN = 16, vN = y ? 16 : height;
        if (mask.length < uN * vN) mask = new long[uN * vN];
        for (int s = 0; s < slices; s++) {
            boolean any = false;
            for (int v = 0; v < vN; v++) {
                for (int u = 0; u < uN; u++) {
                    long key;
                    if (dir < 2) key = faceKey(u, s, v, dir);
                    else if (dir < 4) key = faceKey(u, v, s, dir);
                    else key = faceKey(s, v, u, dir);
                    mask[v * uN + u] = key;
                    any |= key != 0;
                }
            }
            if (!any) continue;
            for (int v = 0; v < vN; v++) {
                for (int u = 0; u < uN; ) {
                    long key = mask[v * uN + u];
                    if (key == 0) {
                        u++;
                        continue;
                    }
                    int w = 1;
                    while (u + w < uN && mask[v * uN + u + w] == key) w++;
                    int h = 1;
                    grow:
                    while (v + h < vN) {
                        for (int k = 0; k < w; k++) if (mask[(v + h) * uN + u + k] != key) break grow;
                        h++;
                    }
                    for (int dv = 0; dv < h; dv++) Arrays.fill(mask, (v + dv) * uN + u, (v + dv) * uN + u + w, 0L);
                    int offset = (int) (key >>> 52 & 31);
                    int plane = s * 16 + offset;
                    int look = (int) (key & 0xFFFF), tint = (int) (key >>> 16 & 0xFFFFFF), sky = (int) (key >>> 44 & 15), block = (int) (key >>> 48 & 15);
                    if (dir < 2) quad(u * 16, plane, v * 16, dir, w * 16, h * 16, look, tint, sky, block);
                    else if (dir < 4) quad(u * 16, v * 16, plane, dir, w * 16, h * 16, look, tint, sky, block);
                    else quad(plane, v * 16, u * 16, dir, w * 16, h * 16, look, tint, sky, block);
                    u += w;
                }
            }
        }
    }

    /** A box's (slab, bed) or sheet's (carpet) faces, each its own quad, lit by the air in front where it can be. */
    private void box(int x, int y, int z, byte k) {
        int id = ids[index(x, y, z)], b = VoxelKinds.box(id);
        int x0 = VoxelKinds.x0(b), y0 = VoxelKinds.y0(b), z0 = VoxelKinds.z0(b), x1 = VoxelKinds.x1(b), y1 = VoxelKinds.y1(b), z1 = VoxelKinds.z1(b);
        int bx = x * 16, by = y * 16, bz = z * 16;
        for (int dir = 0; dir < 6; dir++) {
            if (k == VoxelKinds.FLAT && dir != 1) continue;
            // a face on the block's edge hides behind an opaque neighbour
            boolean edge = switch (dir) {
                case 0 -> y0 == 0;
                case 1 -> y1 == 16;
                case 2 -> z0 == 0;
                case 3 -> z1 == 16;
                case 4 -> x0 == 0;
                default -> x1 == 16;
            };
            int nx = x + DX[dir], ny = y + DY[dir], nz = z + DZ[dir];
            if (edge && kindAt(nx, ny, nz) == VoxelKinds.FULL) continue;
            int look = looks.face(id, dir);
            if (look < 0) continue;
            int tint = (look >>> 16) != 0 ? looks.tint(id, (look >>> 16) - 1, snap.biome(x, y, z)) & 0xFFFFFF : 0xFFFFFF;
            int lx = edge ? nx : x, ly = edge ? ny : y, lz = edge ? nz : z;
            int sky = step(Math.max(snap.skyLight(lx, ly, lz), edge ? 0 : snap.skyLight(x, y + 1, z))), block = step(snap.blockLight(lx, ly, lz));
            // a sheet with holes (clover, petals, leaf litter, rails) goes with the thin things, whose pipeline cuts it out: the
            // plain one fills holes with dark, a dark square on the lawn
            boolean cut = k == VoxelKinds.FLAT && looks.holes(look & 0xFFFF);
            switch (dir) {
                case 0 -> quad(bx + x0, by + y0, bz + z0, 0, x1 - x0, z1 - z0, look, tint, sky, block);
                case 1 -> quad(bx + x0, by + y1, bz + z0, 1, x1 - x0, z1 - z0, look, tint, sky, block, cut);
                case 2 -> quad(bx + x0, by + y0, bz + z0, 2, x1 - x0, y1 - y0, look, tint, sky, block);
                case 3 -> quad(bx + x0, by + y0, bz + z1, 3, x1 - x0, y1 - y0, look, tint, sky, block);
                case 4 -> quad(bx + x0, by + y0, bz + z0, 4, z1 - z0, y1 - y0, look, tint, sky, block);
                default -> quad(bx + x1, by + y0, bz + z0, 5, z1 - z0, y1 - y0, look, tint, sky, block);
            }
        }
    }

    /**
     * A thin thing or a plant, for the detail run: a plant's cross (its sheets on the two diagonals, lit by its own
     * block), else the thing's boxes, every face that no opaque cube hides, and of a sheet (a vine) only its two sides.
     */
    private void detail(int x, int y, int z) {
        int i = index(x, y, z), id = ids[i];
        if (id == 0 || dark(x, y, z)) return;
        int bx = x * 16, by = y * 16, bz = z * 16;
        int sky = step(snap.skyLight(x, y, z)), block = step(snap.blockLight(x, y, z));
        int[] plant = looks.plant(id);
        if (plant != null) {
            for (int s = 0; s < 2; s++) {
                int look = plant[s];
                if (look < 0) continue;
                int tint = (look >>> 16) != 0 ? looks.tint(id, (look >>> 16) - 1, snap.biome(x, y, z)) & 0xFFFFFF : 0xFFFFFF;
                quad(bx, by, bz + s * 16, 6 + s, 16, 16, look, tint, sky, block, true);
            }
            return;
        }
        for (int b : VoxelKinds.parts(id)) {
            int x0 = VoxelKinds.x0(b), y0 = VoxelKinds.y0(b), z0 = VoxelKinds.z0(b), x1 = VoxelKinds.x1(b), y1 = VoxelKinds.y1(b), z1 = VoxelKinds.z1(b);
            if (x1 <= x0 || y1 <= y0 || z1 <= z0) continue;
            boolean sheet = VoxelKinds.sheet(b);
            for (int dir = 0; dir < 6; dir++) {
                if (sheet && (dir < 2 ? y1 - y0 : dir < 4 ? z1 - z0 : x1 - x0) > 1) continue;
                boolean edge = switch (dir) {
                    case 0 -> y0 == 0;
                    case 1 -> y1 == 16;
                    case 2 -> z0 == 0;
                    case 3 -> z1 == 16;
                    case 4 -> x0 == 0;
                    default -> x1 == 16;
                };
                if (edge && kindAt(x + DX[dir], y + DY[dir], z + DZ[dir]) == VoxelKinds.FULL) continue;
                int look = looks.face(id, dir);
                if (look < 0) continue;
                int tint = (look >>> 16) != 0 ? looks.tint(id, (look >>> 16) - 1, snap.biome(x, y, z)) & 0xFFFFFF : 0xFFFFFF;
                switch (dir) {
                    case 0 -> quad(bx + x0, by + y0, bz + z0, 0, x1 - x0, z1 - z0, look, tint, sky, block, true);
                    case 1 -> quad(bx + x0, by + y1, bz + z0, 1, x1 - x0, z1 - z0, look, tint, sky, block, true);
                    case 2 -> quad(bx + x0, by + y0, bz + z0, 2, x1 - x0, y1 - y0, look, tint, sky, block, true);
                    case 3 -> quad(bx + x0, by + y0, bz + z1, 3, x1 - x0, y1 - y0, look, tint, sky, block, true);
                    case 4 -> quad(bx + x0, by + y0, bz + z0, 4, z1 - z0, y1 - y0, look, tint, sky, block, true);
                    default -> quad(bx + x1, by + y0, bz + z0, 5, z1 - z0, y1 - y0, look, tint, sky, block, true);
                }
            }
        }
    }

    /**
     * Water's colour at (x, y, z), its biome's blended with the biomes' within {@link #BLEND} blocks (in the chunk),
     * block by block, as the game blends it: unblended, a biome border's 4-block steps drew hard-edged patches of
     * another water colour across a lake (Euan, 2026-10-27: the lumen forest's teal against the river's blue).
     */
    private int waterTint(int x, int y, int z, int tintIndex) {
        Holder<Biome> here = snap.biome(x, y, z);
        int own = looks.tint(waterId, tintIndex, here) & 0xFFFFFF;
        int x0 = Math.max(0, x - BLEND), x1 = Math.min(15, x + BLEND), z0 = Math.max(0, z - BLEND), z1 = Math.min(15, z + BLEND);
        long r = 0, g = 0, b = 0, n = 0;
        boolean mixed = false;
        // the biome cells (4 blocks) the square reaches, each weighed by the blocks of it inside
        for (int cz = z0 >> 2; cz <= z1 >> 2; cz++) {
            int wz = Math.min(z1, cz * 4 + 3) - Math.max(z0, cz * 4) + 1;
            for (int cx = x0 >> 2; cx <= x1 >> 2; cx++) {
                int wx = Math.min(x1, cx * 4 + 3) - Math.max(x0, cx * 4) + 1;
                Holder<Biome> biome = snap.biome(cx * 4, y, cz * 4);
                int t = biome == here ? own : looks.tint(waterId, tintIndex, biome) & 0xFFFFFF;
                mixed |= t != own;
                int w = wx * wz;
                r += (long) (t >> 16 & 255) * w;
                g += (long) (t >> 8 & 255) * w;
                b += (long) (t & 255) * w;
                n += w;
            }
        }
        if (!mixed) return own;
        return (int) ((r + n / 2) / n) << 16 | (int) ((g + n / 2) / n) << 8 | (int) ((b + n / 2) / n);
    }

    /**
     * A water surface's tint with its floor seen through it, as the game draws water: its texture (grey
     * {@link #WATER_GREY}, {@link #WATER_ALPHA} opaque) over the floor, which each block of water above dims a sky light
     * level, by the game's daytime lightmap at the player's brightness. City Sight's water is one opaque face, so the floor
     * goes into its tint: drawn as the plain tinted texture it stood lighter and flatter than the real water beside it,
     * the floor's dark seagrass and the depth's dimming gone (Euan, 2026-10-28).
     */
    private int overFloor(int x, int y, int z, int water) {
        int fy = y, d = 0;
        while (fy >= 0 && Block.BLOCK_STATE_REGISTRY.byId(ids[index(x, fy, z)]) instanceof BlockState st && st.is(Blocks.WATER)) {
            fy--;
            d++;
        }
        // under the snapshot (deep water, where the floor is dark anyway): grey stone
        int floor = fy >= 0 ? looks.colour(ids[index(x, fy, z)], 1, snap.biome(x, fy, z)) : 0x707070;
        float lit = dayLight(Math.max(0, 15 - d), looks.brightness()) * (1f - WATER_ALPHA) / WATER_GREY;
        int out = 0;
        for (int sh = 0; sh <= 16; sh += 8) {
            float v = WATER_ALPHA * (water >> sh & 255) + lit * (floor >> sh & 255);
            out |= Math.min(255, Math.round(v)) << sh;
        }
        return out;
    }

    /** The game's daytime lightmap at sky light {@code sky} as a share of the open sky's (lightmap.fsh, no block light). */
    public static float dayLight(int sky, float brightness) {
        float f = sky / 15f, c = f / (4f - 3f * f), inv = 1f - c;
        float bright = 1f - inv * inv * inv * inv;
        return c + (bright - c) * brightness;
    }

    /** Water's sides where it meets open air (a fall, a fountain's rim seen from outside), up to its surface. */
    private void waterSides(int x, int y, int z) {
        int look = looks.face(waterId, 2);
        if (look < 0) return;
        boolean under = kindAt(x, y + 1, z) == VoxelKinds.WATER;
        int top = under ? 16 : 14;
        int tint = (look >>> 16) != 0 ? waterTint(x, y, z, (look >>> 16) - 1) : 0xFFFFFF;
        for (int dir = 2; dir < 6; dir++) {
            int nx = x + DX[dir], nz = z + DZ[dir];
            byte nk = kindAt(nx, y, nz);
            if (!VoxelKinds.open(nk) && nk != VoxelKinds.FLAT) continue;
            // the chunk's edge: its neighbour draws its own side if it has one
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
            int sky = step(snap.skyLight(nx, y, nz)), block = step(snap.blockLight(nx, y, nz));
            int bx = x * 16, by = y * 16, bz = z * 16;
            switch (dir) {
                case 2 -> quad(bx, by, bz, 2, 16, top, look & 0xFFFF, tint, sky, block);
                case 3 -> quad(bx, by, bz + 16, 3, 16, top, look & 0xFFFF, tint, sky, block);
                case 4 -> quad(bx, by, bz, 4, 16, top, look & 0xFFFF, tint, sky, block);
                default -> quad(bx + 16, by, bz, 5, 16, top, look & 0xFFFF, tint, sky, block);
            }
        }
    }

    private void quad(int x16, int y16, int z16, int dir, int eu, int ev, int look, int tint, int sky, int block) {
        quad(x16, y16, z16, dir, eu, ev, look, tint, sky, block, false);
    }

    private void quad(int x16, int y16, int z16, int dir, int eu, int ev, int look, int tint, int sky, int block, boolean detail) {
        int l = lod;
        if (size[l] + INTS > out[l].length) out[l] = Arrays.copyOf(out[l], out[l].length * 2);
        int[] o = out[l];
        int at = size[l];
        int y = yBase + y16;
        o[at] = x16 | z16 << 9 | dir << 18 | eu << 21 | l << 30;
        o[at + 1] = y | ev << 14 | (detail ? 1 << 28 : 0);
        o[at + 2] = (look & 0xFFFF) | slot << 16;
        o[at + 3] = (tint & 0xFFFFFF) | sky << 24 | block << 28;
        size[l] = at + INTS;
        minY16 = Math.min(minY16, y);
        int top = (dir < 2 ? y : y + ev);
        maxY16 = Math.max(maxY16, top);
    }

    // ---- levels 1-3 -------------------------------------------------------------------------------------------------

    private int cellIndex(int cx, int cy, int cz, int n) {
        return (cy * n + cz) * n + cx;
    }

    /** Coarse cells of c blocks: solid by majority, then meshed as cubes. */
    private void coarse(int c) {
        int n = 16 / c, ny = height / c, cells = n * n * ny;
        if (coarse.length < cells) {
            coarse = new int[cells];
            coarseTop = new int[cells];
        }
        int half = c * c * c / 2;
        int[] seenId = new int[16], seenN = new int[16];
        for (int cy = 0; cy < ny; cy++) {
            for (int cz = 0; cz < n; cz++) {
                for (int cx = 0; cx < n; cx++) {
                    int solid = 0, water = 0, distinct = 0, waterTop = -1;
                    for (int y = cy * c; y < cy * c + c; y++) {
                        for (int z = cz * c; z < cz * c + c; z++) {
                            for (int x = cx * c; x < cx * c + c; x++) {
                                int i = index(x, y, z);
                                byte k = kinds[i];
                                if (k == VoxelKinds.WATER) {
                                    water++;
                                    waterTop = y - cy * c;
                                } else if (k == VoxelKinds.FULL || k == VoxelKinds.SOFT || k == VoxelKinds.BOX) {
                                    solid++;
                                    distinct = count(seenId, seenN, distinct, ids[i]);
                                }
                            }
                        }
                    }
                    int ci = cellIndex(cx, cy, cz, n);
                    if (solid >= half && solid > 0) {
                        coarse[ci] = top(seenId, seenN, distinct) + 1;
                        // the top: the look most of its columns' highest solid blocks have
                        int td = 0;
                        for (int z = cz * c; z < cz * c + c; z++) {
                            for (int x = cx * c; x < cx * c + c; x++) {
                                for (int y = cy * c + c - 1; y >= cy * c; y--) {
                                    byte k = kinds[index(x, y, z)];
                                    if (k == VoxelKinds.FULL || k == VoxelKinds.SOFT || k == VoxelKinds.BOX) {
                                        td = count(seenId, seenN, td, ids[index(x, y, z)]);
                                        break;
                                    }
                                }
                            }
                        }
                        coarseTop[ci] = td == 0 ? coarse[ci] : top(seenId, seenN, td) + 1;
                    } else if (water > 0 && (solid + water >= half
                            || water * 2 >= c * c && (cy == 0 || coarse[cellIndex(cx, cy - 1, cz, n)] != 0))) {
                        // water, its surface where the real one is (a cell's top put a lake a block high or low, by how
                        // its surface met the cells: off the real water's, Lens's ripples missed it and levels
                        // cross-fading over the lake left holes to the sky); a cell holding the surface's last half
                        // layer over water or ground is water too, never the empty cell over a surface a block low
                        coarse[ci] = -1;
                        coarseTop[ci] = -1 - waterTop;
                    } else {
                        coarse[ci] = 0;
                        coarseTop[ci] = 0;
                    }
                }
            }
        }
        for (int dir = 0; dir < 6; dir++) coarseGreedy(dir, c, n, ny);
    }

    private static int count(int[] ids, int[] counts, int distinct, int id) {
        for (int k = 0; k < distinct; k++) {
            if (ids[k] == id) {
                counts[k]++;
                return distinct;
            }
        }
        if (distinct < ids.length) {
            ids[distinct] = id;
            counts[distinct] = 1;
            return distinct + 1;
        }
        return distinct;
    }

    private static int top(int[] ids, int[] counts, int distinct) {
        int best = 0;
        for (int k = 1; k < distinct; k++) if (counts[k] > counts[best]) best = k;
        return ids[best];
    }

    private int coarseAt(int cx, int cy, int cz, int n, int ny) {
        if (cy < 0) return 1;
        if (cy >= ny || cx < 0 || cx >= n || cz < 0 || cz >= n) return 0;
        return coarse[cellIndex(cx, cy, cz, n)];
    }

    private long coarseKey(int cx, int cy, int cz, int dir, int c, int n, int ny) {
        int ci = cellIndex(cx, cy, cz, n), cell = coarse[ci];
        if (cell == 0) return 0;
        int ncx = cx + DX[dir], ncy = cy + DY[dir], ncz = cz + DZ[dir];
        int nb = coarseAt(ncx, ncy, ncz, n, ny);
        int id, look, offset;
        if (cell > 0) {
            if (nb > 0) return 0;
            id = (dir == 1 ? coarseTop[ci] : cell) - 1;
            look = looks.face(id, dir);
            offset = (dir & 1) == 1 ? c * 16 : 0;
        } else {
            if (dir != 1 || nb != 0) return 0;
            id = waterId;
            look = looks.face(waterId, 1);
            offset = (-1 - coarseTop[ci]) * 16 + 14;
        }
        if (look < 0) return 0;
        // the light of the air in front of the face: the brightest of the blocks a block out across the whole face.
        // One block at its middle was often a wall or a roof of the cell beside (a cell is empty with up to half its
        // blocks solid), and a solid block holds no light: whole coarse faces came out black, dark slabs where the city
        // stood (Euan, 2026-10-26, from the Commons)
        int mx = cx * c + c / 2, my = cy * c + c / 2, mz = cz * c + c / 2;
        int x0 = cx * c, y0 = cy * c, z0 = cz * c, skyMax = 0, blockMax = 0;
        for (int a = 0; a < c; a++) {
            for (int b = 0; b < c; b++) {
                int lx, ly, lz;
                switch (dir) {
                    case 0 -> { lx = x0 + a; ly = y0 - 1; lz = z0 + b; }
                    case 1 -> { lx = x0 + a; ly = y0 + c; lz = z0 + b; }
                    case 2 -> { lx = x0 + a; ly = y0 + b; lz = z0 - 1; }
                    case 3 -> { lx = x0 + a; ly = y0 + b; lz = z0 + c; }
                    case 4 -> { lx = x0 - 1; ly = y0 + b; lz = z0 + a; }
                    default -> { lx = x0 + c; ly = y0 + b; lz = z0 + a; }
                }
                skyMax = Math.max(skyMax, snap.skyLight(lx, ly, lz));
                blockMax = Math.max(blockMax, snap.blockLight(lx, ly, lz));
            }
        }
        int sky = step(skyMax), block = step(blockMax);
        int surface = cy * c + (cell < 0 ? -1 - coarseTop[ci] : 0);
        int tint = (look >>> 16) == 0 ? 0xFFFFFF : cell < 0 ? overFloor(mx, surface, mz, waterTint(mx, surface, mz, (look >>> 16) - 1))
                : looks.tint(id, (look >>> 16) - 1, snap.biome(mx, my, mz)) & 0xFFFFFF;
        return PRESENT | (long) (offset & 255) << 52 | (long) block << 48 | (long) sky << 44 | (long) tint << 16 | (look & 0xFFFF);
    }

    private void coarseGreedy(int dir, int c, int n, int ny) {
        boolean y = dir < 2;
        int slices = y ? ny : n, uN = n, vN = y ? n : ny;
        if (mask.length < uN * vN) mask = new long[uN * vN];
        for (int s = 0; s < slices; s++) {
            boolean any = false;
            for (int v = 0; v < vN; v++) {
                for (int u = 0; u < uN; u++) {
                    long key;
                    if (dir < 2) key = coarseKey(u, s, v, dir, c, n, ny);
                    else if (dir < 4) key = coarseKey(u, v, s, dir, c, n, ny);
                    else key = coarseKey(s, v, u, dir, c, n, ny);
                    mask[v * uN + u] = key;
                    any |= key != 0;
                }
            }
            if (!any) continue;
            int cs = c * 16;
            for (int v = 0; v < vN; v++) {
                for (int u = 0; u < uN; ) {
                    long key = mask[v * uN + u];
                    if (key == 0) {
                        u++;
                        continue;
                    }
                    int w = 1;
                    while (u + w < uN && mask[v * uN + u + w] == key) w++;
                    int h = 1;
                    grow:
                    while (v + h < vN) {
                        for (int k = 0; k < w; k++) if (mask[(v + h) * uN + u + k] != key) break grow;
                        h++;
                    }
                    for (int dv = 0; dv < h; dv++) Arrays.fill(mask, (v + dv) * uN + u, (v + dv) * uN + u + w, 0L);
                    int offset = (int) (key >>> 52 & 255);
                    int plane = s * cs + offset;
                    int look = (int) (key & 0xFFFF), tint = (int) (key >>> 16 & 0xFFFFFF), sky = (int) (key >>> 44 & 15), block = (int) (key >>> 48 & 15);
                    if (dir < 2) quad(u * cs, plane, v * cs, dir, w * cs, h * cs, look, tint, sky, block);
                    else if (dir < 4) quad(u * cs, v * cs, plane, dir, w * cs, h * cs, look, tint, sky, block);
                    else quad(plane, v * cs, u * cs, dir, w * cs, h * cs, look, tint, sky, block);
                    u += w;
                }
            }
        }
    }
}
