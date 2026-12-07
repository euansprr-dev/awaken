package dev.awaken.gates.realms.kit.crawl;

import dev.awaken.gates.realms.kit.V;
import dev.awaken.gates.realms.kit.crawl.CrawlLand.Arena;
import dev.awaken.gates.realms.kit.crawl.CrawlLand.Cave;
import dev.awaken.gates.realms.kit.crawl.CrawlLand.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * What stands out of a rolled dungeon's walls and lights it, big enough to be planned and not decided cell by cell (SPEC
 * §50.9 "Walls"): shelves of whatever the kind has, dark over and alight under, in tiers round a room, one side and then the
 * other over a lane, a knob of it under the roof of a low way. A kind that grows tall ({@link Kind#tall}: The Sporewells) has
 * standing ones and hung clusters in its rooms too. Everything here stands in a place's own air, joined to its rock or its
 * floor, off the way through it, over the head of anyone under it and clear of every cell a move goes through.
 *
 * <p>The light between the pools ({@link #fill}) is every kind's, with something that grows or without.
 */
public final class Growth {
    /** What a kind's growth is made of: its stalk, its dark upper side, its lit underside; and whether it stands and hangs in rooms as well. */
    public record Kind(BlockState stem, BlockState cap, BlockState gills, boolean tall) {}

    /** One thing grown: its cells, and which of the blocks each is. */
    private record Grown(int x0, int z0, int x1, int z1, List<int[]> cells) {}

    private static final int STEM = 0, CAP = 1, GILLS = 2, LIGHT = 3;
    /** The light between the pools: unseen, and low enough that a pool still reads as one, so the rock's shape is seen everywhere. */
    private static final BlockState FILL = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 10);
    /** The same in a kind that grows no pools of its own. */
    private static final BlockState FILL_ALONE = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 12);
    private static final double FILL_APART = 7;

    private final GeneratedCrawl<?> land;
    private final List<Grown> grown = new ArrayList<>();
    private final Set<Long> used = new HashSet<>();
    private final List<int[]> fills = new ArrayList<>();
    private final @Nullable Kind kind;

    Growth(GeneratedCrawl<?> land, long seed, @Nullable Kind kind) {
        this.land = land;
        this.kind = kind;
        if (kind != null) for (Part p : land.parts) {
            Random r = p instanceof Cave c ? new Random(seed * 7919 + c.cx * 31L + c.cz) : new Random(seed * 7919 + p.x0 * 31L + p.z0);
            if (p instanceof Sculpt && !p.name.endsWith("_rises")) over(p, r);
            else if (p instanceof CrawlLand.Tunnel && !kind.tall && !narrow(p)) {
                over(p, r);
                knobs(p, r);
            }
            if (!(p instanceof Cave room) || narrow(p)) continue;
            boolean arena = room instanceof Arena;
            shelves(room, r, Math.max(2, (int) Math.round((room.rl + room.rw) / 5)));
            if (!kind.tall) continue;
            if (Math.min(room.rl, room.rw) >= 6) standing(room, r, arena ? 5 : Math.max(2, (int) Math.round(room.rl * room.rw / 45)), arena);
            hanging(room, r);
        }
        for (Part p : land.parts) if (!(p instanceof CrawlLand.Shaft) && !(p instanceof CrawlLand.Chasm)) fill(p);
    }

    private static boolean narrow(Part p) {
        return p.name.equals("slip") || p.name.startsWith("side_");
    }

    /** What grows, before the walls are dressed. */
    void draw(V v, BlockState light) {
        if (kind == null) return;
        for (Grown g : grown) {
            if (g.x1 < v.x0 - 1 || g.x0 > v.x0 + 16 || g.z1 < v.z0 - 1 || g.z0 > v.z0 + 16) continue;
            for (int[] c : g.cells) v.add(c[0], c[1], c[2], switch (c[3]) {
                case STEM -> kind.stem;
                case CAP -> kind.cap;
                case GILLS -> kind.gills;
                default -> light;
            });
        }
    }

    /** The dim light, after everything: it is only ever in air that nothing else wanted, so nothing hung is cut short by it. */
    void fill(V v) {
        for (int[] c : fills) v.add(c[0], c[1], c[2], kind == null ? FILL_ALONE : FILL);
    }

    /** Puts it in, if every one of its cells is the room's own air and nothing's there yet. */
    private boolean grow(List<int[]> cells) {
        for (int[] c : cells) if (c[3] != LIGHT && used.contains(BlockPos.asLong(c[0], c[1], c[2]))) return false;
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int[] c : cells) {
            used.add(BlockPos.asLong(c[0], c[1], c[2]));
            x0 = Math.min(x0, c[0]);
            x1 = Math.max(x1, c[0]);
            z0 = Math.min(z0, c[2]);
            z1 = Math.max(z1, c[2]);
        }
        grown.add(new Grown(x0, z0, x1, z1, List.copyOf(cells)));
        return true;
    }

    /** Whether something over people's heads may be in a cell: the room's air, three clear under it, and no door or light well there. */
    private boolean over(Cave room, int x, int y, int z) {
        int f = room.feet2(x, z);
        return f != CrawlLand.NONE && room.open(x, y, z) && y >= Part.airFrom(f) + 3 && land.hangs(room, x, y, z);
    }

    /** The floors of a column of a place: each its feet in halves, its roof. */
    private static List<int[]> floors(Part p, int x, int z) {
        if (p instanceof Sculpt lane) return lane.floors(x, z);
        int f = p.feet2(x, z);
        return f == CrawlLand.NONE ? List.of() : List.of(new int[]{f, p.roof(x, z)});
    }

    /** Dim lights through a place's air, three over its floor and about seven apart. */
    private void fill(Part p) {
        List<int[]> made = new ArrayList<>();
        for (int x = p.x0; x <= p.x1; x++) for (int z = p.z0; z <= p.z1; z++) {
            for (int[] f : floors(p, x, z)) {
                int y = Part.airFrom(f[0]) + 3;
                while (y > Part.airFrom(f[0]) && !p.open(x, y, z)) y--;
                if (!p.open(x, y, z) || used.contains(BlockPos.asLong(x, y, z))) continue;
                boolean near = false;
                for (int[] o : made) near |= sq(o[0] - x) + sq(o[1] - y) + sq(o[2] - z) < FILL_APART * FILL_APART;
                if (!near) made.add(new int[]{x, y, z});
            }
        }
        fills.addAll(made);
    }

    // ---- shelves ----------------------------------------------------------------------------------------------------

    /** Groups of shelves round the walls: two or three to a group, each higher than the last and a little along from it. */
    private void shelves(Cave room, Random r, int groups) {
        double turn = r.nextDouble() * Math.PI * 2;
        for (int g = 0; g < groups; g++) {
            double a = turn + g * Math.PI * 2 / groups + (r.nextDouble() - 0.5) * 0.5;
            int tiers = 1 + r.nextInt(3);
            double size = 1.9 + r.nextDouble() * Math.min(2.0, room.height / 7.0);
            int up = 4 + r.nextInt(2);
            for (int t = 0; t < tiers; t++) {
                shelf(room, a, up, size);
                up += 2 + r.nextInt(2);
                a += (r.nextBoolean() ? 1 : -1) * (1.4 + r.nextDouble()) / Math.max(5, room.reach(a));
                size = Math.max(1.5, size - 0.3 - r.nextDouble() * 0.5);
            }
        }
    }

    /** One shelf: half a round of cap out of the wall, its gills under all but its rim. */
    private void shelf(Cave room, double heading, int up, double size) {
        double sx = Math.sin(heading), sz = Math.cos(heading);
        int wx = room.cx, wz = room.cz, lx = wx, lz = wz;
        int far = (int) room.reach(heading) + 2, y = Integer.MIN_VALUE;
        // along the heading until there's rock at the shelf's own height; a wall that leans in is met sooner
        boolean met = false;
        for (double t = 2; t <= far && !met; t += 0.5) {
            int x = (int) Math.round(room.cx + sx * t), z = (int) Math.round(room.cz + sz * t), f = room.feet2(x, z);
            if (f != CrawlLand.NONE) y = Part.airFrom(f) + up;
            if (f == CrawlLand.NONE || !room.open(x, y, z)) {
                wx = x;
                wz = z;
                met = true;
            } else {
                lx = x;
                lz = z;
            }
        }
        if (!met || land.open(wx, y, wz) || !room.open(lx, y, lz) || Math.hypot(wx - room.cx, wz - room.cz) < 4) return;
        List<int[]> cells = half(wx, y, wz, lx, lz, size, (a, b, c) -> over(room, a, b, c));
        if (cells != null) grow(cells);
    }

    private interface Where {
        boolean ok(int x, int y, int z);
    }

    /** Half a round of cap out of the wall at ({@code wx}, {@code wz}) from the cell beside it, where it may be; null when too little of it can. */
    private @Nullable List<int[]> half(int wx, int y, int wz, int lx, int lz, double size, Where where) {
        // the cells of it that hang together, from the one against the wall
        List<int[]> caps = new ArrayList<>(), cells = new ArrayList<>();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        next.add(new int[]{lx, lz});
        seen.add(BlockPos.asLong(lx, 0, lz));
        while (!next.isEmpty()) {
            int[] c = next.poll();
            if (Math.hypot(c[0] - wx, c[1] - wz) > size || !where.ok(c[0], y, c[1])) continue;
            caps.add(c);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) if (seen.add(BlockPos.asLong(c[0] + d[0], 0, c[1] + d[1]))) next.add(new int[]{c[0] + d[0], c[1] + d[1]});
        }
        // the first cell may be beside rock only at a corner: it has to have rock against a face of it
        boolean held = false;
        for (int[] c : caps) held |= !land.open(c[0] + 1, y, c[1]) || !land.open(c[0] - 1, y, c[1]) || !land.open(c[0], y, c[1] + 1) || !land.open(c[0], y, c[1] - 1);
        if (caps.size() < 3 || !held) return null;
        for (int[] c : caps) {
            cells.add(new int[]{c[0], y, c[1], CAP});
            if (Math.hypot(c[0] - wx, c[1] - wz) <= size - 0.9 && where.ok(c[0], y - 1, c[1])) cells.add(new int[]{c[0], y - 1, c[1], GILLS});
        }
        return cells;
    }

    // ---- over a lane ------------------------------------------------------------------------------------------------

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    /** How far one shelf over a lane is from the next (a shelf's light is 12 and carries about eight to the floor). */
    private static final double APART = 8.5, APART_SAME_SIDE = 13;

    /** Shelves over a lane, each out of the wall on one side, as low as its moves let it be and never under four from the floor. */
    private void over(Part lane, Random r) {
        List<int[]> spots = new ArrayList<>(), made = new ArrayList<>();
        for (int x = lane.x0; x <= lane.x1; x++) for (int z = lane.z0; z <= lane.z1; z++) for (int[] f : floors(lane, x, z)) for (int d = 0; d < 4; d++) {
            int air = Part.airFrom(f[0]);
            for (int y = air + 4; y < f[1]; y++) {
                if (!overLane(lane, x, y, z) || !overLane(lane, x, y - 1, z)) continue;
                if (!land.open(x + SIDES[d][0], y, z + SIDES[d][1])) spots.add(new int[]{x, y, z, d, r.nextInt()});
                break;
            }
        }
        // the order is the roll; what was made so far keeps the next away
        spots.sort(java.util.Comparator.comparingInt(s -> s[4]));
        for (int pass = 0; pass < 2; pass++) for (int[] s : spots) {
            boolean near = false;
            for (int[] m : made) near |= Math.sqrt(sq(m[0] - s[0]) + sq(m[2] - s[2]) + 2 * sq(m[1] - s[1])) < (m[3] == s[3] && pass == 0 ? APART_SAME_SIDE : APART);
            if (near) continue;
            double size = 1.7 + r.nextDouble() * 1.1;
            List<int[]> cells = half(s[0] + SIDES[s[3]][0], s[1], s[2] + SIDES[s[3]][1], s[0], s[2], size, (x, y, z) -> overLane(lane, x, y, z));
            if (cells == null) continue;
            // a light in the air under it, so its pool is as bright on the floor as it looks from along the lane
            for (int[] c : cells) if (c[3] == GILLS) {
                if (land.open(c[0], c[1] - 1, c[2])) cells.add(new int[]{c[0], c[1] - 1, c[2], LIGHT});
                break;
            }
            if (grow(cells)) made.add(s);
        }
    }

    /** A low way has no room for a shelf over anyone's head: a knob of it under the roof by a wall, three over the floor, with a light under it. */
    private void knobs(Part way, Random r) {
        List<int[]> spots = new ArrayList<>(), made = new ArrayList<>();
        for (int x = way.x0; x <= way.x1; x++) for (int z = way.z0; z <= way.z1; z++) for (int[] f : floors(way, x, z)) {
            int y = f[1] - 1, air = Part.airFrom(f[0]);
            if (y != air + 3 || !overLane(way, x, y, z) || land.open(x, y + 1, z)) continue;
            for (int[] d : SIDES) if (!land.open(x + d[0], y, z + d[1]) && !land.open(x + d[0], y - 1, z + d[1])) {
                spots.add(new int[]{x, y, z, r.nextInt()});
                break;
            }
        }
        spots.sort(java.util.Comparator.comparingInt(s -> s[3]));
        for (int[] s : spots) {
            boolean near = false;
            for (int[] m : made) near |= sq(m[0] - s[0]) + sq(m[1] - s[1]) + sq(m[2] - s[2]) < APART * APART;
            if (!near && grow(List.of(new int[]{s[0], s[1], s[2], GILLS}, new int[]{s[0], s[1] - 1, s[2], LIGHT}))) made.add(s);
        }
    }

    private static double sq(double d) {
        return d * d;
    }

    /** Whether a shelf may be in a cell over a lane: its air, four or more over the floor it's over (three for what is under a cap), no cell of a move, no beat's piece, no door. */
    private boolean overLane(Part lane, int x, int y, int z) {
        if (!lane.open(x, y, z) || lane instanceof Sculpt s && s.kept(x, y, z) || land.shuts(x, y, z)) return false;
        for (int k = 1; k <= 3; k++) if (!lane.open(x, y - k, z)) return false;
        return true;
    }

    // ---- standing ---------------------------------------------------------------------------------------------------

    /** Glowcaps in the room: one tall one and lesser ones near it, off the way through. In a fight's great room only by the walls. */
    private void standing(Cave room, Random r, int want, boolean rimOnly) {
        double turn = r.nextDouble() * Math.PI * 2;
        for (int i = 0, made = 0; i < want * 6 && made < want; i++) {
            double a = turn + i * 2.399963, out = rimOnly ? 0.86 + 0.06 * r.nextDouble() : 0.45 + 0.4 * r.nextDouble(), reach = room.reach(a);
            int x = (int) Math.round(room.cx + Math.sin(a) * reach * out), z = (int) Math.round(room.cz + Math.cos(a) * reach * out);
            int f = room.feet2(x, z);
            if (f == CrawlLand.NONE || (f & 1) != 0 || !land.spare(room, x, z)) continue;
            int foot = Math.floorDiv(f, 2), head = room.roof(x, z) - foot;
            if (head < 7) continue;
            int tall = Math.min(head - 2, made == 0 ? 6 + r.nextInt(5) : 5 + r.nextInt(2));
            double rad = Math.min(tall / 2.4, made == 0 ? 2.3 + r.nextDouble() * 1.3 : 1.5 + r.nextDouble() * 0.6);
            if (glowcap(room, x, foot, z, tall, rad)) made++;
        }
    }

    /** A stalk with a cap on it: gills under the rim and round the stalk, the cap over them, and a crown on that when it's wide. */
    private boolean glowcap(Cave room, int x, int foot, int z, int tall, double rad) {
        List<int[]> cells = new ArrayList<>();
        int brim = foot + tall - 1;
        for (int y = foot; y < brim; y++) {
            if (!room.open(x, y, z)) return false;
            cells.add(new int[]{x, y, z, STEM});
        }
        int n = (int) Math.ceil(rad), got = 0, all = 0;
        for (int dx = -n; dx <= n; dx++) for (int dz = -n; dz <= n; dz++) {
            double far = Math.hypot(dx, dz);
            if (far > rad + 0.2) continue;
            all++;
            if (far > 0 && !over(room, x + dx, brim - 1, z + dz) || !room.open(x + dx, brim, z + dz)) continue;
            got++;
            cells.add(new int[]{x + dx, brim, z + dz, CAP});
            if (far > 0.5 && far <= rad - 0.7) cells.add(new int[]{x + dx, brim - 1, z + dz, GILLS});
            if (far <= rad - 1.2 && room.open(x + dx, brim + 1, z + dz)) cells.add(new int[]{x + dx, brim + 1, z + dz, CAP});
        }
        return got * 4 >= all * 3 && joined(cells) && grow(cells);
    }

    // ---- hanging ----------------------------------------------------------------------------------------------------

    /** Clusters hung from the roof, one to about nine cells square: a stalk down from the rock and a glowcap on the end of it, two or three to a cluster at different lengths. */
    private void hanging(Cave room, Random r) {
        final int grid = 9;
        for (int gx = Math.floorDiv(room.x0, grid); gx <= Math.floorDiv(room.x1, grid); gx++) for (int gz = Math.floorDiv(room.z0, grid); gz <= Math.floorDiv(room.z1, grid); gz++) {
            int x = gx * grid + 1 + r.nextInt(grid - 2), z = gz * grid + 1 + r.nextInt(grid - 2);
            for (int k = 0, n = 2 + r.nextInt(2); k < n; k++) {
                int hx = x + (k == 0 ? 0 : r.nextInt(5) - 2), hz = z + (k == 0 ? 0 : r.nextInt(5) - 2), f = room.feet2(hx, hz);
                int more = r.nextInt(4);
                if (f == CrawlLand.NONE) continue;
                int roof = room.roof(hx, hz), air = Part.airFrom(f), clear = roof - air - 4;
                if (land.open(hx, roof, hz)) continue;
                if (clear < 2) {
                    // too low for a stalk: the cap lies against the roof itself, its gills just over people's heads
                    if (k == 0 && clear >= 1) button(room, r, hx, roof, hz);
                    continue;
                }
                int len = Math.min(clear, k == 0 ? 3 + more : 2 + more / 2), low = roof - len;
                List<int[]> cells = new ArrayList<>();
                boolean ok = true;
                for (int y = roof - 1; y >= low && ok; y--) {
                    ok = over(room, hx, y, hz);
                    cells.add(new int[]{hx, y, hz, y == low ? GILLS : y == low + 1 ? CAP : STEM});
                }
                if (!ok) continue;
                // the first of a cluster is a whole cap: its brim goes round the stalk
                if (k == 0 && len >= 3) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) if (over(room, hx + d[0], low + 1, hz + d[1])) cells.add(new int[]{hx + d[0], low + 1, hz + d[1], CAP});
                if (k == 0 && room.open(hx, low - 1, hz)) cells.add(new int[]{hx, low - 1, hz, LIGHT});
                grow(cells);
            }
        }
    }

    /** A glowcap flat against a low roof: a round of cap, and gills under the middle of it. */
    private void button(Cave room, Random r, int x, int roof, int z) {
        double size = 1.5 + r.nextDouble() * 0.9;
        List<int[]> cells = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            double far = Math.hypot(dx, dz);
            if (far > size || !over(room, x + dx, roof - 1, z + dz)) continue;
            cells.add(new int[]{x + dx, roof - 1, z + dz, CAP});
            if (far <= size - 0.9 && over(room, x + dx, roof - 2, z + dz)) cells.add(new int[]{x + dx, roof - 2, z + dz, GILLS});
        }
        boolean lit = false;
        for (int[] c : cells) lit |= c[3] == GILLS;
        // its middle is under rock; a roof with a step in it may have cut a piece of the rim off from that
        if (lit && cells.size() >= 5 && joined(cells)) grow(cells);
    }

    /** Whether every cell can be reached from the first by faces: no brim cut off by a lump of rock is left in the air. */
    private static boolean joined(List<int[]> cells) {
        Set<Long> left = new HashSet<>();
        for (int[] c : cells) left.add(BlockPos.asLong(c[0], c[1], c[2]));
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(cells.getFirst());
        left.remove(BlockPos.asLong(cells.getFirst()[0], cells.getFirst()[1], cells.getFirst()[2]));
        while (!next.isEmpty()) {
            int[] c = next.poll();
            for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                int x = c[0] + d[0], y = c[1] + d[1], z = c[2] + d[2];
                if (left.remove(BlockPos.asLong(x, y, z))) next.add(new int[]{x, y, z});
            }
        }
        return left.isEmpty();
    }
}
