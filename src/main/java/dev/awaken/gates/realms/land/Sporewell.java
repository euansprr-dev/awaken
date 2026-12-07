package dev.awaken.gates.realms.land;

import dev.awaken.gates.realms.kit.AirPlan;
import dev.awaken.gates.realms.kit.Mats;
import dev.awaken.gates.realms.kit.N;
import dev.awaken.gates.realms.kit.V;
import dev.awaken.gates.realms.Land.Family;
import dev.awaken.gates.realms.kit.crawl.BeatSkin;
import dev.awaken.gates.realms.kit.crawl.Beats.Beat;
import dev.awaken.gates.realms.kit.crawl.Composer;
import dev.awaken.gates.realms.kit.crawl.GeneratedCrawl;
import dev.awaken.gates.realms.kit.crawl.Growth;
import dev.awaken.gates.realms.kit.crawl.Sculpt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.List;

import static dev.awaken.gates.realms.kit.N.rnd;

/**
 * The Sporewells (SPEC §50.9): the Fungal Hollow's skin on a run rolled from the seed. Wells and burrows grown through by
 * one enormous fungus: dark damp earth and stone with its pale threads running through them in veins, shelves of it
 * stepping out of the walls, soft moss underfoot, and glowcaps hanging from every roof. The one dungeon lit cold and
 * soft, teal and pale violet, and lit to the middle of every room.
 */
public final class Sporewell extends GeneratedCrawl<Sporewell.M> {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final List<List<String>> HERDS = List.of(List.of("sporeling*4", "mycelid*2"), List.of("capweaver*3", "puffcap*2"),
            List.of("mycelid*3", "hollow_tender"), List.of("~drip_lurker*3", "sporeling*3"));
    /**
     * How far apart the roof's glowcap clusters are: one in every square of this many cells, so no floor is far from a pool.
     * (At four the roof was a ceiling of lit gills from wall to wall; at six each cluster hangs in dark of its own.)
     */
    private static final int GRID = 6;

    /** The Fungal Hollow has no Realm family of its own: these are its gate's blocks, by id. Amber's names only give the kit its cache. */
    public static final class M extends Mats {
        final BlockState stone = b("fungal_rock"), veined = b("fungal_rock_veined"), loam = b("fungal_loam"), moss = b("fungal_moss"), stem = b("glowcap_stem"),
                cap = b("glowcap_cap"), gills = b("glowcap_gills"), sprouts = b("glowcap_sprouts"), spores = b("fungal_spores"), loamSlab = b("fungal_loam_slab"),
                stoneSlab = b("fungal_rock_slab"), shelf = b("glowcap_shelf"), roots = b("lumen_roots");

        M() {
            super("amber", new Accents(null, null, null, null, null, null, null, null, null));
        }
    }

    private static volatile M mats;

    static M m() {
        M p = mats;
        if (p == null) mats = p = new M();
        return p;
    }

    private final SimplexNoise vein, patch;
    private Arena lord;
    /** Drawn by the wall rules (SPEC §50.9 "Walls"): a gate that stood before them keeps the walls it had. */
    private final boolean walls;

    public Sporewell(Ctx ctx) {
        super(ctx, 0x53504F52L);
        vein = N.noise(seed + 971);
        patch = N.noise(seed + 972);
        walls = walls();
        generate();
        for (Part p : parts) if (p.name.equals("lord") && p instanceof Arena a) lord = a;
    }

    @Override
    protected M mats() {
        return m();
    }

    /** Its beats (SPEC §72.3): fungus shelves to mantle, wells to chimney up; the well chimney. */
    @Override
    protected Composer.Accents accents() {
        return Composer.Accents.of(Beat.CHIMNEY, Family.LEDGE, 3, Family.WALL, 2);
    }

    /** Its beats in its own blocks (SPEC §72.2); the rest is its rock, floor and half step. */
    @Override
    protected BeatSkin beatSkin(Sporewell.M m) {
        // one line of light along a wall to run; what you step up onto is the rock; a stalk lies across what you slide under, caps are what you vault
        if (walls) return super.beatSkin(m).lip(m.cap).plinth(m.stone).plinthTop(m.stoneSlab).beam(m.stem).scuff(m.veined, m.stone).rail(m.cap).dust(m.moss).deck(m.loam).glow(m.gills);
        return super.beatSkin(m).lip(m.cap).plinth(m.stem).beam(m.stem).scuff(m.veined).rail(m.stem).dust(m.moss).deck(m.loam).glow(m.gills);
    }

    @Override
    protected List<String> herd(int index) {
        return HERDS.get(Math.floorMod(index + (int) seed, HERDS.size()));
    }

    @Override
    protected List<String> ambushPack() {
        return List.of("sporeling*6", "puffcap*2");
    }

    @Override
    protected List<String> wardenPack() {
        return List.of("mycelid*2", "capweaver");
    }

    /** A dark cap in the wall; its gills light before it spits. */
    @Override
    protected BlockState spitOn(M m) {
        return m.gills;
    }

    @Override
    protected BlockState spitOff(M m) {
        return m.cap;
    }

    @Override
    protected BlockState tooth(M m) {
        return m.stem;
    }

    @Override
    protected BlockState thinFloor(M m) {
        return m.moss;
    }

    @Override
    protected double wild() {
        return 1;
    }

    /** The fungus, big: it stands and hangs in the rooms as well as out of the walls. */
    @Override
    protected Growth.Kind growth(M m) {
        return new Growth.Kind(m.stem, m.cap, m.gills, true);
    }

    @Override
    protected BlockState rock(M m, int x, int y, int z) {
        if (walls) {
            // one stone. A bed of black earth lies through it here and there, three to five thick, folding slowly: nearly as dark
            // as the stone, so it is read as the ground's own layers and never as a pattern
            double lie = y + 5 * patch.get(x / 30.0, z / 30.0);
            return patch.get(lie / 11.0, 300) > 0.5 ? m.loam : m.stone;
        }
        // the fungus's threads: thin pale veins that wander through everything, wherever two folds of the noise meet
        // (the pale stalk itself at the heart of each vein, lit rock either side of it: the gate's own stone is near black, and
        // without these a wall reads as nothing at all)
        double thread = Math.abs(vein.get(x / 11.0 + y / 13.0, z / 11.0 - y / 9.0));
        if (thread < 0.05) return m.stem;
        if (thread < 0.17) return m.veined;
        // damp earth in beds between the stone
        return Math.floorMod((int) Math.floor(y + 3 * patch.get(x / 16.0, z / 16.0)), 6) == 0 ? m.loam : m.stone;
    }

    @Override
    protected BlockState deep(M m) {
        return m.stone;
    }

    @Override
    protected BlockState skinFloor(M m, Part part, int x, int y, int z) {
        // a ledge over a drop is bare earth, so the mossy stretch that gives way can be told from it
        if (part instanceof Shaft) return m.loam;
        // a lane is trodden earth, and the moss is in the hollows beside it: the way is the dark line between two glows
        // (not to a ruled edge: it thins out at a hollow's end, and where it is thickest it comes a cell out into the lane)
        if (walls && part instanceof Sculpt s) {
            boolean in = s.hollow(x, y + 1, z), by = in;
            for (int[] d : SIDES) by |= s.hollow(x + d[0], y + 1, z + d[1]);
            return by && patch.get(x / 6.0 + 40, z / 6.0) > (in ? -0.25 : 0.3) ? m.moss : m.loam;
        }
        if (walls) return patch.get(x / 13.0 + 40, z / 13.0) > 0.0 ? m.moss : m.loam;
        // moss in beds on dark earth (all moss, the floor was one bright speckle from wall to wall)
        return patch.get(x / 9.0 + 40, z / 9.0) > -0.05 ? m.moss : m.loam;
    }

    @Override
    protected BlockState step(M m) {
        return m.loamSlab;
    }

    @Override
    protected BlockState doorBlock(M m) {
        return m.stem;
    }

    @Override
    protected void adorn(V v, M m, Part part, int x, int y, int z, boolean onFloor, boolean underRoof, int wx, int wz) {
        boolean wall = wx != 0 || wz != 0, room = part instanceof Cave, shaft = part instanceof Shaft;
        boolean narrow = part.name.equals("slip") || part.name.startsWith("side_");
        int up = y - Part.airFrom(part.feet2(x, z));
        if (walls) {
            grown(v, m, part, x, y, z, onFloor, underRoof, wx, wz, up, narrow);
            return;
        }
        if (wall) {
            // the wall beside you: brackets of the fungus have come through it, each a dark cap with its gills glowing along
            // the underside, and a light in the air beside some of those, so the shafts and the narrow ways are lit from their
            // own walls. (The first pass set gills, stalk and cap cell by cell at random, and in the real game every wall read
            // as a chequer of five blocks; a wall is rock now, with whole brackets in it and moss creeping up from its foot.
            // Once rooms had lumps, piers and banked ground there was twice the wall for them to come through, and a room read
            // as lit cubes scattered on the dark again: in a room a bracket is half as common now, and the room is lit by its
            // roof's clusters and its well instead.)
            int ax = x + wx, az = z + wz;
            BlockState at = v.get(ax, y, az);
            double edge = shaft || narrow ? 0.3 : 0.56;
            if (at == m.stone || at == m.loam || at == m.veined) {
                if (bracket(ax, y, az) > edge) {
                    boolean under = up <= 0 || bracket(ax, y - 1, az) <= edge;
                    v.set(ax, y, az, under ? m.gills : m.cap);
                    if (up >= 1 && rnd(ax * 17L + y, az, 975) < (under ? 0.6 : shaft || narrow ? 0.2 : 0)) {
                        v.set(x, y, z, m.light);
                        return;
                    }
                } else if (at != m.veined && up <= (patch.get(ax / 6.0 + 90, az / 6.0) > 0.1 ? 1 : -1)) v.set(ax, y, az, m.moss);
            }
        }
        if (narrow || shaft) return;
        // shelves of the fungus step out of a room's walls above head height
        if (wall && room && !onFloor && !underRoof && up >= 3 && up <= 6 && v.get(x + wx, y, z + wz) == m.cap && rnd(Math.floorDiv(x, 2), Math.floorDiv(z, 2) * 7L + up / 2, 976) < 0.3) {
            v.set(x, y, z, m.cap);
            return;
        }
        // at the foot of a real wall (two cells high beside you): a standing glowcap now and then, sprouts and spores round it
        boolean foot = false;
        for (int[] d : SIDES) foot |= V.holds(v.get(x + d[0], y, z + d[1])) && V.holds(v.get(x + d[0], y + 1, z + d[1]));
        if (onFloor && up <= 0) {
            double cluster = rnd(Math.floorDiv(x, 3), Math.floorDiv(z, 3), 977), own = rnd(x, z, 978);
            if (foot && room && cluster < 0.4 && own < 0.4 && v.get(x, y + 1, z) == null && v.get(x, y + 2, z) == null) {
                v.set(x, y, z, m.stem);
                v.set(x, y + 1, z, m.gills);
                return;
            }
            if (foot && own < 0.4) v.set(x, y, z, m.sprouts);
            else if (own > 0.93) v.set(x, y, z, m.spores);
        }
        if (underRoof && !onFloor && !wall && up >= 3) {
            // glowcaps hang from the roof, one cluster to every few cells: a stalk, a dark cap, the lit gills lowest, and a
            // light under each so its pool reaches the floor. Nothing comes lower than three clear cells over the floor.
            int gx = Math.floorDiv(x, GRID), gz = Math.floorDiv(z, GRID);
            boolean heart = Math.floorMod(x, GRID) == (int) (rnd(gx, gz, 979) * GRID) && Math.floorMod(z, GRID) == (int) (rnd(gx, gz, 980) * GRID);
            int room2 = up - 2; // cells from here down to the lowest it may reach
            if (heart) {
                int len = Math.min(room2, room ? 2 + (int) (rnd(x, z, 981) * (up > 9 ? 6 : 3)) : 1), low = y;
                for (int k = 0; k < len && v.get(x, y - k, z) == null; k++) {
                    v.set(x, y - k, z, k == len - 1 ? m.gills : k == len - 2 ? m.cap : m.stem);
                    low = y - k;
                }
                if (v.get(x, low - 1, z) == null) v.set(x, low - 1, z, m.light);
                int over = y - up + 3; // and one just over head height, however high the roof is
                if (over < low - 1 && v.get(x, over, z) == null) v.set(x, over, z, m.light);
            } else if (rnd(x, z, 982) < (room ? 0.03 : 0.05)) {
                // small ones between the clusters
                int len = Math.min(room2, 1 + (int) (rnd(x, z, 983) * 2));
                for (int k = 0; k < len && v.get(x, y - k, z) == null; k++) v.set(x, y - k, z, k == len - 1 ? m.gills : m.stem);
            }
        }
    }

    /**
     * By the wall rules: nothing here ever changes the rock. What grows is small and stands out of it: shelves in groups over
     * head height, alight underneath; sprouts at the foot of a wall; roots of light from the roof of a hollow. The big ones
     * are {@link Growth}'s.
     */
    private void grown(V v, M m, Part part, int x, int y, int z, boolean onFloor, boolean underRoof, int wx, int wz, int up, boolean narrow) {
        boolean wall = wx != 0 || wz != 0;
        if (part instanceof Sculpt lane) {
            // a lane with floors under its own: up is from the one this cell is over
            int[] more = lane.more(x, z);
            if (more != null) for (int i = 0; i < more.length; i += 3) if (y >= Part.airFrom(more[i]) && y < more[i + 1]) up = y - Part.airFrom(more[i]);
            if (!lane.hollow(x, y, z)) return;
            if (wall && up >= 3 && tuft(x, y, z, seed + 990, 0.85)) v.set(x, y, z, shelf(m, wx, wz));
            else if (onFloor && up == 0 && rnd(x, z, 991) < 0.4 && V.holds(v.get(x, y - 1, z)) && !dev.awaken.gates.realms.kit.Kinds.low(v.get(x, y - 1, z))) v.set(x, y, z, m.sprouts);
            else if (underRoof && up >= 3 && rnd(x, z, 992) < 0.16) v.set(x, y, z, m.roots);
            return;
        }
        if (narrow) {
            // no room for a shelf over anyone's head: lit from the ground
            if (onFloor && wall && rnd(x, z, 993) < 0.3) v.set(x, y, z, m.sprouts);
            return;
        }
        if (wall && !onFloor && !underRoof && up >= 3 && tuft(x, y, z, seed + 994, part instanceof Cave ? 0.4 : 0.7)) {
            v.set(x, y, z, shelf(m, wx, wz));
            return;
        }
        if (onFloor && up <= 0) {
            boolean foot = false;
            for (int[] d : SIDES) foot |= V.holds(v.get(x + d[0], y, z + d[1])) && V.holds(v.get(x + d[0], y + 1, z + d[1]));
            double own = rnd(x, z, 978);
            if (foot && rnd(Math.floorDiv(x, 4), Math.floorDiv(z, 4), 977) < 0.45 && own < 0.5) v.set(x, y, z, m.sprouts);
        }
    }

    /** One small shelf out of a wall (awaken:glowcap_shelf), its back to the rock that is ({@code wx}, {@code wz}) of it. */
    private static BlockState shelf(M m, int wx, int wz) {
        return m.shelf.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, net.minecraft.core.Direction.getApproximateNearest(-wx, 0, -wz));
    }

    /** Whether a small shelf grows at a cell: in groups of a few, one group to about seven cells of wall, climbing to one side. */
    private static boolean tuft(int x, int y, int z, long seed, double share) {
        int gx = Math.floorDiv(x, 6), gy = Math.floorDiv(y, 7), gz = Math.floorDiv(z, 6);
        long g = N.hash(gx * 341873L + gy * 7919L, gz, seed);
        if ((g >>> 40 & 1023) / 1023.0 > share) return false;
        int dx = Math.floorMod(x, 6) - 1 - (int) (g & 3), dy = Math.floorMod(y, 7) - 1 - (int) ((g >>> 4 & 7) % 5), dz = Math.floorMod(z, 6) - 1 - (int) (g >>> 8 & 3);
        if (Math.abs(dx) > 1 || Math.abs(dz) > 1 || Math.abs(dy) > 1) return false;
        // up one side: along whichever way the wall runs, the next one along is the next one up
        int lean = (g >>> 12 & 1) == 0 ? 1 : -1;
        return dy == lean * (dx + dz) || dy == 0 && dx == 0 && dz == 0;
    }

    /** Where a bracket of the fungus has come through the rock: whole patches, a few cells across. */
    private double bracket(int x, int y, int z) {
        return patch.get(x / 5.0 + y / 6.0, z / 5.0 - y / 5.0);
    }

    @Override
    protected void skinSpecial(V v, M m) {
        if (lord == null) return;
        for (int x = Math.max(lord.x0, v.x0 - 1); x <= Math.min(lord.x1, v.x0 + 16); x++) for (int z = Math.max(lord.z0, v.z0 - 1); z <= Math.min(lord.z1, v.z0 + 16); z++) {
            if (lord.out(x, z) >= 1) continue;
            double d = Math.hypot(x - lord.cx, z - lord.cz);
            if (walls) {
                // the Lord's hall stands on glowcaps that have grown into its roof: bare stalks, and where each meets the roof its cap, alight underneath
                int roof = lord.roof(x, z);
                if (lord.pillar(x, z)) for (int y = lord.feet; y < roof; y++) v.set(x, y, z, m.stem);
                else if (near(x, z, 1.9) && roof - lord.feet >= 8) {
                    v.set(x, roof - 1, z, m.cap);
                    v.set(x, roof - 2, z, near(x, z, 1.1) ? m.gills : m.cap);
                } else if (Math.abs(d - 9.4) < 0.55) v.set(x, lord.feet - 1, z, m.veined); // one ring of light in the floor, where it's fought
                continue;
            }
            // the Lord's hall stands on stalks as thick as trees, banded with lit gills; a ring of them glows in the floor
            if (lord.pillar(x, z)) for (int y = lord.feet; y < lord.roof(x, z); y++) v.set(x, y, z, (y - lord.feet) % 5 == 3 ? m.gills : m.stem);
            else if (d < 1.6 || Math.abs(d - 9.4) < 0.55 || Math.abs(d - 16.4) < 0.55) v.set(x, lord.feet - 1, z, m.gills);
        }
    }

    /** Whether a pillar of the Lord's hall stands within this many cells of a column. */
    private boolean near(int x, int z, double far) {
        int n = (int) Math.ceil(far);
        for (int dx = -n; dx <= n; dx++) for (int dz = -n; dz <= n; dz++) if (Math.hypot(dx, dz) <= far && lord.pillar(x + dx, z + dz)) return true;
        return false;
    }

    @Override
    public dev.awaken.gates.world.FloorAir air() {
        AirPlan air = new AirPlan().shaft(0, rockTop(), 4, 0, mouthFeet(), 4, 3, 0xbfe8e0, 0.7F);
        if (lord != null) air.mist(lord.feet + 1, 5, 0x4a8a90, 0.5F).light(lord.cx, lord.feet + 4, lord.cz, 0x80e0d8, 18, 0.8F);
        return airOf(air);
    }

    /** What this kind is cut like (SPEC §50.9, "No two alike"): wells grown through: round hollows, a well you walk round, caps to cross on. */
    @Override
    protected Style style() {
        return new Style(List.of(Cave.Form.OVAL, Cave.Form.RING, Cave.Form.PIT, Cave.Form.RIFT), List.of(Arena.Plan.RING, Arena.Plan.TIERS),
                List.of(Arena.Plan.ROTUNDA, Arena.Plan.RING), List.of(Chasm.Kind.PILLARS, Chasm.Kind.HANGERS, Chasm.Kind.FORD, Chasm.Kind.STEPS), false, 2.3, 4);
    }

    /** Its small pieces (SPEC §50.9 "Depth"): sprouts everywhere off the way, threads of it over the earth, moss drifted against the rock, roots that glow. */
    @Override
    protected Trim trim(Sporewell.M m) {
        return new Trim(named("fungal_rock_stairs"), named("fungal_rock_stairs"), named("fungal_moss_drift"), named("fungal_spores"),
                namedAll("glowcap_sprouts", "glowcap_sprouts", "mycelium_threads"), namedAll("lumen_roots"), 1.3);
    }

    /** The colour of its light in the air (the same as its biome's). */
    @Override
    protected int airTint() {
        return 0xa8f0e0;
    }
}
