package dev.awaken.gates.realms.kit.crawl;

import dev.awaken.gates.realms.kit.N;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;

import java.util.ArrayList;
import java.util.List;

/**
 * Depth for the walls of a line of beats (SPEC §50.9 "Walls"). A lane is three wide between two flat walls under a flat
 * roof, because that is what its moves were proved in, and a flat wall is a sheet for a pattern however good its stone.
 * This cuts the rock back from the lane once the whole run stands: hollows one or two deep with buttresses between them,
 * the rock coming over toward you at their tops; a roof that goes up in clefts; water running in under the foot of a pit's
 * walls. In something built the same is done by rule: recesses a block deep between piers a bay apart, under a straight
 * lintel, and a roof coffered between them.
 *
 * <p>It only ever takes rock away, and never any that a move needs ({@link Sculpt#needed}) or that is a beat's own piece:
 * a face that is run along, the stone behind a lip, what came down over a slide. Every hollow has the floor of the lane
 * beside it, half steps and water included, so it has no sill to catch on, hides nobody from a fall, and can't be a way
 * round a step, a gate or a gap: at each of those it has the same step, or the gap, or it isn't there. A cell of rock stands
 * between a hollow and anything else that is open. The moves are proved again on what comes of it (the caller's part).
 */
final class Relief {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final CrawlLand<?> land;
    private final Sculpt from, to;
    private final List<CrawlLand.Part> near = new ArrayList<>();
    /** The cells cut so far, each with the side of the lane it was cut on (an index into SIDES, plus one; 9 for a roof). */
    private final Long2ByteOpenHashMap cuts = new Long2ByteOpenHashMap();
    private final SimplexNoise swell, roofs, lean;
    /** How far apart the piers are in something built; 0 for something dug or grown. */
    private final int bay;

    private Relief(CrawlLand<?> land, Sculpt s, long seed, int bay) {
        this.land = land;
        this.bay = bay;
        from = s;
        to = s.copy();
        swell = N.noise(seed + 1);
        roofs = N.noise(seed + 2);
        lean = N.noise(seed + 3);
        for (CrawlLand.Part p : land.parts) if (p.x1 >= s.x0 - 5 && p.x0 <= s.x1 + 5 && p.z1 >= s.z0 - 5 && p.z0 <= s.z1 + 5) near.add(p);
    }

    /** The line with its walls and roof cut back, finished; not yet proved, and not yet in the land. */
    static Sculpt cut(CrawlLand<?> land, Sculpt s, long seed, int bay) {
        Relief r = new Relief(land, s, seed, bay);
        for (int x = s.x0; x <= s.x1; x++) for (int z = s.z0; z <= s.z1; z++) for (int[] f : s.floors(x, z)) r.walls(x, z, f);
        for (int x = s.x0; x <= s.x1; x++) for (int z = s.z0; z <= s.z1; z++) for (int[] f : s.floors(x, z)) r.roof(x, z, f);
        return r.to.done();
    }

    private boolean open(int x, int y, int z) {
        for (CrawlLand.Part p : near) if (p.open(x, y, z)) return true;
        return false;
    }

    private boolean openOrCut(int x, int y, int z) {
        return cuts.containsKey(BlockPos.asLong(x, y, z)) || open(x, y, z);
    }

    /** The hollow in the wall on each side of one column of the lane. */
    private void walls(int x, int z, int[] f) {
        int base = Math.floorDiv(f[0], 2), air = CrawlLand.Part.airFrom(f[0]), roof = f[1], wet = f[2];
        // a crawl, a chute and a hand slot are as low as they are on purpose
        if (wet == 0 && roof - air < 4) return;
        for (int d = 0; d < 4; d++) {
            int dx = SIDES[d][0], dz = SIDES[d][1];
            // how far back the wall stands here: under nothing it is a buttress, and keeps its face
            double v = bay > 0 ? Math.floorMod(dx != 0 ? z : x, bay) == 0 ? -1 : 0.2 : swell.get((x + dx) / 4.6 + base / 23.0, (z + dz) / 4.6 - base / 23.0);
            if (v < -0.12) continue;
            int top;
            if (wet > 0) top = base + wet + (v > 0.25 ? 2 : 1); // under the foot of a pit's wall: low enough that nobody hangs there
            else if (bay > 0) top = Math.min(roof - 1, air + 4);
            else top = Math.min(roof, air + 2 + (int) Math.round((roof - air - 1) * Math.min(1, (v + 0.12) / 0.5)));
            int deep = v > 0.22 ? 2 : 1;
            for (int k = 1; k <= deep; k++) {
                int nx = x + dx * k, nz = z + dz * k;
                // the rock leans in over it: each cell further back is lower by one or two
                int t = top - (k - 1) * (lean.get(nx / 3.0, nz / 3.0) > 0 ? 2 : 1);
                if (t - base < (wet > 0 ? wet + 1 : 2 + air - base) || !clear(nx, nz, base, t, d)) break;
                to.cut(nx, nz, f[0], t, wet);
                for (int y = base; y < t; y++) cuts.put(BlockPos.asLong(nx, y, nz), (byte) (d + 1));
            }
        }
    }

    /** Whether the rock of one column can go from {@code base} up to {@code top}, seen from the lane beside it on side {@code d}. */
    private boolean clear(int x, int z, int base, int top, int d) {
        int dx = SIDES[d][0], dz = SIDES[d][1];
        for (int y = base - 2; y <= top + 1; y++) {
            boolean own = y >= base && y < top;
            // the column itself: solid now, with two of rock left under it and over it
            if (openOrCut(x, y, z)) return false;
            if (own && (from.needed(x, y, z) || from.solidAt(x, y, z) != null || land.inDoor(x, y, z))) return false;
            // behind it nothing is open; behind it to each side only the deep part of this same wall's next hollow
            if (openOrCut(x + dx, y, z + dz)) return false;
            for (int s = -1; s <= 1; s += 2) {
                int px = dz * s, pz = dx * s;
                byte back = cuts.get(BlockPos.asLong(x + dx + px, y, z + dz + pz));
                if (back != 0 ? back != d + 1 : open(x + dx + px, y, z + dz + pz)) return false;
                if (y < base - 1 || y > top) continue;
                // beside it: rock, or the next hollow of this same wall
                byte by = cuts.get(BlockPos.asLong(x + px, y, z + pz));
                if (by != 0 ? by != d + 1 : open(x + px, y, z + pz)) return false;
            }
        }
        return true;
    }

    /** The roof over one column of the lane: up to three higher, highest along its middle. */
    private void roof(int x, int z, int[] f) {
        int air = CrawlLand.Part.airFrom(f[0]), roof = f[1];
        if (f[2] == 0 && roof - air < 4) return;
        boolean middle = open(x + 1, roof - 1, z) && open(x - 1, roof - 1, z) && open(x, roof - 1, z + 1) && open(x, roof - 1, z - 1);
        int want = bay > 0 ? Math.floorMod(x, bay) == 0 || Math.floorMod(z, bay) == 0 || !middle ? 0 : 1 : Math.min(3, (int) Math.round(2.3 * roofs.get(x / 5.0, z / 5.0) + (middle ? 1.3 : 0.1))), up = 0;
        while (up < want) {
            int y = roof + up;
            if (from.needed(x, y, z) || from.solidAt(x, y, z) != null || land.inDoor(x, y, z)) break;
            boolean ok = !openOrCut(x, y, z) && !openOrCut(x, y + 1, z) && !openOrCut(x, y + 2, z);
            for (int i = 0; i < 4 && ok; i++) {
                int nx = x + SIDES[i][0], nz = z + SIDES[i][1];
                // beside it only rock, or the lane itself going up to here in one piece
                for (int up2 = y; up2 <= y + 1 && ok; up2++) if (openOrCut(nx, up2, nz)) for (int q = roof - 1; q < up2 && ok; q++) ok = openOrCut(nx, q, nz);
            }
            if (!ok) break;
            up++;
        }
        if (up == 0) return;
        to.column(x, z, f[0], roof + up, f[2]);
        for (int y = roof; y < roof + up; y++) cuts.put(BlockPos.asLong(x, y, z), (byte) 9);
    }
}
