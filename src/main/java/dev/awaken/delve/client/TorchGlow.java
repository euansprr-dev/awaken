package dev.awaken.delve.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.awaken.Awaken;
import dev.awaken.delve.HeldLight;
import dev.awaken.delve.HeldLightFlood;
import dev.awaken.lens.client.LensClient;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * Light carried in a hand (SPEC §28.3, "Held light"): a torch, a lantern, glowstone, any held block that gives light
 * ({@link HeldLight}) lights the world round whoever holds it, drawn and never placed (no light blocks, nothing relit).
 * <p>The light finds its surfaces the way the game's own light spreads ({@link HeldLightFlood}: from the flame through
 * open cells, a sphere of its reach, walls stop it, so it turns corners but never goes through rock), done a few hundred
 * cells a frame and redone when the flame moves to another block or one of its blocks is broken or built over. Each face
 * it reaches (and each plant, slab or lantern in a reached cell) is drawn again over itself with its own quads,
 * additively, in the light's colour, by how much brighter the game's light curve would make it there than it already
 * is: nothing at noon, the most in a cave. What stands in the light (a dropped item, a mob, a player, your own hands and
 * what they hold) takes it too, through its render state ({@link #lightEntity}). In the open it also reads like the
 * Ember: a soft pool at your feet and a halo at the hand (hidden in your own first person). Flames flicker; glowstone and
 * sea lanterns are steady. Every player within {@link #OTHERS} carries theirs.
 */
public final class TorchGlow {
    private TorchGlow() {}

    // ---- the numbers -----------------------------------------------------------------------------------------------

    /** Others' held lights are drawn within this of you; at most SLOTS lights at once (yours first). */
    static final double OTHERS = 48;
    static final int SLOTS = 12;
    /**
     * The surfaces one light may draw (yours, another's), nearest first, and the quads all of them may draw a frame. Every
     * face a reached cell touches counts (a ledge is two), so a big cave fills yours before the reach; the light then
     * fades out over the last flood steps it kept instead of stopping at a hard edge. The quads are shared out by distance
     * from the flame, nearest first ({@link #plan}): where they run out the light eases out over {@link #BUDGET_FADE}.
     */
    static final int MAX_OWN = 1024, MAX_OTHER = 240, MAX_QUADS = 3400;
    /** The quad budget's distance bands (blocks from the flame) and how far in from where it runs out the light eases out. */
    static final float BAND = 0.25F, BUDGET_FADE = 1.5F;
    static final int BANDS = 56;
    /** Flood cells walked a frame (all lights, one at a time), and a still light's refresh (blocks changed out of sight). */
    static final int CELLS_PER_FRAME = 900, REFRESH_TICKS = 10;
    /** A flood step's worth of distance: light that had to go round a wall is dimmer than its straight line says. */
    static final float STEP = HeldLightFlood.STEP;
    /** Flood steps over which the light fades out before a cap's edge. */
    static final float EDGE_STEPS = 3F;
    /** The lit surfaces' gain over the game's own light curve, and how far in from the reach the light starts to fade. */
    static final float BRIGHT = 1.15F, FADE = 0.3F;
    /** A plant's blade takes this of the light whichever way it stands (a face takes 0.4 to 1 by its turn to the flame). */
    static final float BLADE = 0.8F;
    /** The pool at the feet (its radius a share of the reach, its strength at a level 15 light in the dark) and the halo. */
    static final float POOL_R = 0.55F, POOL_A = 0.15F, HALO = 0.6F, HALO_A = 0.5F, CORE = 0.055F;
    /**
     * How far under the feet the pool looks for ground to lie on (blocks), and the height over that ground up to which
     * it keeps its whole strength: a jump's top is 1.25, so jumping never pulses the light. From there it fades, gone
     * at POOL_DROP.
     */
    static final int POOL_DROP = 5;
    static final float POOL_FREE = 1.5F;

    /** Mods that already light the world round held items: with one in, only the halo and pool are drawn. */
    private static final String[] DYNAMIC_LIGHTS = {"lambdynlights", "sodiumdynamiclights", "ryoamiclights", "dynamiclights"};
    private static int othersLight = -1;

    private static boolean surfaces() {
        if (othersLight < 0) {
            othersLight = 0;
            for (String id : DYNAMIC_LIGHTS) if (ModList.get().isLoaded(id)) othersLight = 1;
        }
        return othersLight == 0;
    }

    // ---- the lights ----------------------------------------------------------------------------------------------------

    /** One carried light: whose, its kind, its flame this frame and the surfaces its last flood reached. */
    private static final class Light {
        int id = -1;
        boolean seen, own, fixed;
        HeldLight.Kind kind = HeldLight.NONE;
        double x, y, z, feet;
        double poolY;           // the ground under the bearer, where the pool lies
        float aloft;            // how far off that ground the bearer is: 0 up to POOL_FREE, 1 from POOL_DROP up (no pool)
        float flicker, dark;
        boolean dim;            // as bright where it stands as its own light: nothing drawn but the halo (see dim())
        boolean stale;          // one of its blocks was broken or built over since its flood: redo it now
        long origin = Long.MIN_VALUE, builtTick;
        HeldLight.Kind builtKind = HeldLight.NONE;
        int n, edge = HeldLightFlood.NO_EDGE;
        long[] pos = new long[MAX_OWN];
        byte[] face = new byte[MAX_OWN], steps = new byte[MAX_OWN], lit = new byte[MAX_OWN];
        /** Each surface's quads as last drawn (the faces the terrain shows): what {@link #plan} shares the budget by. */
        final byte[] quads = new byte[MAX_OWN];
        /** The open cells its last flood reached and their steps, for Lens ({@link #carried}); grown as needed. */
        int cells;
        long[] cell = new long[0];
        byte[] cellSteps = new byte[0];
    }

    private static final Light[] LIGHTS = new Light[SLOTS];

    /**
     * The Kindle embers burning in this level (SPEC §34.4, set by {@link PickFx}): each one's air cell and the face of
     * the rock it's stuck on. Each within {@link #OTHERS} is a light of its own, a slot after the players'.
     */
    static long[] emberAt = new long[0];
    static byte[] emberFace = new byte[0];
    private static final HeldLight.Kind EMBER = new HeldLight.Kind(12, 0xFF9A50, true);
    private static final int EMBER_ID = 1_900_000_000;

    static {
        for (int i = 0; i < SLOTS; i++) LIGHTS[i] = new Light();
    }

    // the flood: one light at a time, into its own back buffer, swapped in when done
    private static Light building;
    private static long buildFrom;
    private static final HeldLightFlood FLOOD = new HeldLightFlood(8192, MAX_OWN);
    /** A light's quad counts by surface (its position and face) across a flood's swap. */
    private static final Long2ByteOpenHashMap KEPT = new Long2ByteOpenHashMap(MAX_OWN * 2);

    static {
        KEPT.defaultReturnValue((byte) -1);
    }

    private static final Direction[] DIRS = Direction.values();
    private static final BlockPos.MutableBlockPos M = new BlockPos.MutableBlockPos(), N = new BlockPos.MutableBlockPos();
    /** This frame's lights are live (the setting on, a world, a light held): what {@link #lightEntity} reads. */
    private static boolean live;

    // ---- per frame -----------------------------------------------------------------------------------------------------

    private static final Vector3f RIGHT = new Vector3f(), UP = new Vector3f();
    private static final Quaternionf CAM = new Quaternionf();
    private static double cx, cy, cz;
    private static float pt;
    private static int darken;
    private static ClientLevel level;

    static void submit(SubmitCustomGeometryEvent e) {
        Minecraft mc = Minecraft.getInstance();
        level = mc.level;
        live = false;
        if (level == null || mc.player == null || !DelveClientConfig.heldLight()) {
            if (building != null) building = null;
            return;
        }
        var state = e.getLevelRenderState();
        Vec3 cam = state.cameraRenderState.pos;
        cx = cam.x;
        cy = cam.y;
        cz = cam.z;
        pt = state.worldPartialTicks;
        CAM.set(state.cameraRenderState.orientation);
        RIGHT.set(1, 0, 0).rotate(CAM);
        UP.set(0, 1, 0).rotate(CAM);
        darken = level.getSkyDarken();
        RenderType lit = surfaces() ? DelveRender.litSway() : null;
        try {
            if (!gather(mc)) return;
            live = true;
            if (lit != null) flood();
        } catch (RuntimeException ex) {
            Awaken.LOG.error("[delve] held light failed", ex);
            building = null;
            return;
        }
        if (lit != null) e.getSubmitNodeCollector().submitCustomGeometry(e.getPoseStack(), lit, DRAW_LIT);
        e.getSubmitNodeCollector().submitCustomGeometry(e.getPoseStack(), DelveRender.glow(), DRAW_GLOW);
    }

    /** Finds this frame's lights (a slot per player who holds one, yours first); false when there are none. */
    private static boolean gather(Minecraft mc) {
        for (Light l : LIGHTS) l.seen = false;
        List<AbstractClientPlayer> players = level.players();
        boolean any = false;
        float t = (level.getGameTime() % 24000L + pt) / 20F;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < players.size(); i++) {
                AbstractClientPlayer p = players.get(i);
                boolean own = p == mc.player;
                if (own != (pass == 0) || p.isSpectator() || p.isRemoved()) continue;
                boolean off = HeldLight.offhandWins(p.getMainHandItem(), p.getOffhandItem());
                HeldLight.Kind k = HeldLight.of(off ? p.getOffhandItem() : p.getMainHandItem());
                if (k.emission() <= 0 || !own && p.distanceToSqr(mc.player) > OTHERS * OTHERS) continue;
                Light l = slot(p.getId());
                if (l == null) continue;
                l.seen = true;
                l.own = own;
                l.fixed = false;
                l.kind = k;
                flame(mc, l, p, off);
                l.flicker = k.flame() ? 0.93F + 0.045F * Mth.sin(t * 9.1F + p.getId() * 0.37F) + 0.025F * Mth.sin(t * 23.7F + p.getId() * 0.85F) : 1F;
                M.set(Mth.floor(l.x), Mth.floor(l.y), Mth.floor(l.z));
                int block = level.getBrightness(LightLayer.BLOCK, M), sky = level.getBrightness(LightLayer.SKY, M);
                l.dark = 1F - curve(existing(block, sky));
                l.dim = dim(block, sky, k.emission());
                any = true;
            }
        }
        long[] at = emberAt;
        byte[] face = emberFace;
        for (int i = 0; i < at.length && i < face.length; i++) {
            Direction d = Direction.from3DDataValue(face[i]);
            double x = BlockPos.getX(at[i]) + 0.5 + d.getStepX() * 0.38, y = BlockPos.getY(at[i]) + 0.5 + d.getStepY() * 0.38, z = BlockPos.getZ(at[i]) + 0.5 + d.getStepZ() * 0.38;
            if (mc.player.distanceToSqr(x, y, z) > OTHERS * OTHERS) continue;
            Light l = slot(EMBER_ID + i);
            if (l == null) continue;
            l.seen = true;
            l.own = false;
            l.fixed = true;
            l.kind = EMBER;
            l.x = x;
            l.y = y;
            l.z = z;
            l.feet = BlockPos.getY(at[i]);
            l.poolY = l.feet;
            l.aloft = 0F;
            l.flicker = 0.9F + 0.06F * Mth.sin(t * 7.3F + i * 1.7F) + 0.04F * Mth.sin(t * 19.1F + i * 0.6F);
            M.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
            int block = level.getBrightness(LightLayer.BLOCK, M), sky = level.getBrightness(LightLayer.SKY, M);
            l.dark = 1F - curve(existing(block, sky));
            l.dim = dim(block, sky, EMBER.emission());
            any = true;
        }
        for (Light l : LIGHTS) {
            if (l.seen || l.id < 0) continue;
            if (building == l) building = null;
            l.id = -1;
            l.n = 0;
            l.cells = 0;
            l.origin = Long.MIN_VALUE;
        }
        return any;
    }

    private static Light slot(int id) {
        Light free = null;
        for (Light l : LIGHTS) {
            if (l.id == id) return l;
            if (free == null && l.id < 0) free = l;
        }
        if (free != null) {
            free.id = id;
            free.n = 0;
            free.cells = 0;
            free.origin = Long.MIN_VALUE;
        }
        return free;
    }

    /**
     * Where the flame is: in your own first person a little below and ahead of the eye on the holding hand's side (it
     * follows your look); otherwise in the hand, held at the side, as the Ember is.
     */
    private static void flame(Minecraft mc, Light l, AbstractClientPlayer p, boolean off) {
        double x = Mth.lerp(pt, p.xo, p.getX()), y = Mth.lerp(pt, p.yo, p.getY()), z = Mth.lerp(pt, p.zo, p.getZ());
        double side = (!off == (p.getMainArm() == HumanoidArm.RIGHT)) ? -1 : 1;
        l.feet = y;
        // The pool lies on the ground under the bearer, not at their feet. At the feet, a jump or a fall made it a flat
        // disc of light hanging in the air at your own height: it lit what lay under it and nothing over it, so a line
        // ran across every wall and block at the level of your feet (Euan, playing, 11 Nov: "it stays exactly at your
        // level so it creates this weird cut off light effect in caves when you jump"). Whole through a jump, then it
        // fades with height.
        double ground = groundUnder(x, y, z);
        l.poolY = Double.isNaN(ground) ? y : ground;
        l.aloft = Double.isNaN(ground) ? 1F : Mth.clamp(((float) (y - ground) - POOL_FREE) / (POOL_DROP - POOL_FREE), 0F, 1F);
        if (l.own && p == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            float yaw = p.getViewYRot(pt) * Mth.DEG_TO_RAD;
            double fx = -Mth.sin(yaw), fz = Mth.cos(yaw), lx = Mth.cos(yaw), lz = Mth.sin(yaw);
            l.x = x + fx * 0.4 + lx * side * 0.3;
            l.y = y + p.getEyeHeight() - 0.32;
            l.z = z + fz * 0.4 + lz * side * 0.3;
        } else {
            float yaw = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
            double fx = -Mth.sin(yaw), fz = Mth.cos(yaw), lx = Mth.cos(yaw), lz = Mth.sin(yaw);
            l.x = x + fx * 0.3 + lx * side * 0.38;
            l.y = y + (p.isCrouching() ? 0.78 : 0.98);
            l.z = z + fz * 0.3 + lz * side * 0.38;
        }
        // at a wall the hand's point is inside the block: the flame shines from its open side
        if (HeldLightFlood.clear(level, x, l.y, z, l.x, l.y, l.z, OUT, M)) {
            l.x = OUT[0];
            l.y = OUT[1];
            l.z = OUT[2];
        }
    }

    private static final double[] OUT = new double[3];

    /**
     * The top of the ground under a point: the first block down from it, within {@link #POOL_DROP}, with a body to stand
     * on (its collision shape's top: a slab's half, a full block's whole), or NaN when there is none that near. Grass,
     * flowers and water are passed through.
     */
    private static double groundUnder(double x, double y, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        for (int by = Mth.floor(y + 0.05), i = 0; i <= POOL_DROP; i++, by--) {
            M.set(bx, by, bz);
            BlockState s = level.getBlockState(M);
            if (s.isAir()) continue;
            VoxelShape shape = s.getCollisionShape(level, M);
            if (shape.isEmpty()) continue;
            double top = by + shape.max(Direction.Axis.Y);
            if (top <= y + 0.05) return top;
        }
        return Double.NaN;
    }

    // ---- the flood -----------------------------------------------------------------------------------------------------

    /** Walks this frame's share of the flood, starting the next light that needs one when none is under way. */
    private static void flood() {
        if (building == null) start();
        int budget = CELLS_PER_FRAME;
        while (building != null && budget > 0) {
            budget -= FLOOD.step(budget);
            if (FLOOD.done()) finish();
            if (building == null && budget > 0) start();
        }
    }

    /**
     * Picks the light whose surfaces are stale (moved a block, its kind changed, one of its blocks broken or built over,
     * or REFRESH_TICKS old), yours first.
     */
    private static void start() {
        long now = level.getGameTime();
        Light best = null;
        for (Light l : LIGHTS) {
            if (l.id < 0 || !l.seen || l.dim) continue;
            long o = BlockPos.asLong(Mth.floor(l.x), Mth.floor(l.y), Mth.floor(l.z));
            boolean stale = l.stale || o != l.origin || l.kind != l.builtKind || now - l.builtTick >= REFRESH_TICKS || now < l.builtTick;
            if (!stale) continue;
            if (best == null || l.own) best = l;
            if (l.own) break;
        }
        if (best == null) return;
        Light l = best;
        int ox = Mth.floor(l.x), oy = Mth.floor(l.y), oz = Mth.floor(l.z);
        M.set(ox, oy, oz);
        if (level.getBlockState(M).isSolidRender()) {
            // the holder is in rock too (flame() found no open side): start from the cell above the feet
            oy = Mth.floor(l.feet + 0.5);
            M.set(ox, oy, oz);
            if (level.getBlockState(M).isSolidRender()) return;
        }
        building = l;
        buildFrom = BlockPos.asLong(Mth.floor(l.x), Mth.floor(l.y), Mth.floor(l.z));
        l.builtKind = l.kind;
        l.stale = false;
        FLOOD.start(level, BlockPos.asLong(ox, oy, oz), l.kind.reach(), l.own ? MAX_OWN : MAX_OTHER);
    }

    /** The flood is done: its surfaces become the light's (the buffers swap), and its open cells are copied for Lens. */
    private static void finish() {
        Light l = building;
        building = null;
        // a surface found again keeps its count, so the budget's edge doesn't jump at each refresh
        KEPT.clear();
        for (int i = 0; i < l.n; i++) KEPT.put(l.pos[i] << 3 | l.face[i], l.quads[i]);
        long[] p = l.pos;
        byte[] f = l.face, s = l.steps, lt = l.lit;
        l.pos = FLOOD.pos;
        l.face = FLOOD.face;
        l.steps = FLOOD.steps;
        l.lit = FLOOD.lit;
        l.n = FLOOD.n;
        l.edge = FLOOD.edge;
        FLOOD.pos = p;
        FLOOD.face = f;
        FLOOD.steps = s;
        FLOOD.lit = lt;
        l.origin = buildFrom;
        l.builtTick = level.getGameTime();
        l.cells = FLOOD.cells();
        if (l.cell.length < l.cells) {
            l.cell = new long[l.cells + 512];
            l.cellSteps = new byte[l.cells + 512];
        }
        FLOOD.copyCells(l.cell, l.cellSteps);
        // a new one, until drawn once: a face is a quad, a whole block (a tuft, a leaf block) a few
        for (int i = 0; i < l.n; i++) {
            byte q = KEPT.get(l.pos[i] << 3 | l.face[i]);
            l.quads[i] = q >= 0 ? q : (byte) (l.face[i] < HeldLightFlood.WHOLE ? 1 : 4);
        }
    }

    // ---- what stands in the light --------------------------------------------------------------------------------------

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void modifiers(RegisterRenderStateModifiersEvent e) {
        e.registerEntityModifier((Class) EntityRenderer.class, (entity, state) -> lightEntity((Entity) entity, (EntityRenderState) state));
    }

    /**
     * Held light reaches what stands in it (SPEC §28.3): an entity's render state (a dropped item, a mob, a player, and
     * through yours your hands and what they hold in first person) takes the block light a held light gives where it
     * stands, the flame's level less its distance (its bearer, holding it, the whole level), eased out over the reach as
     * the lit faces are, when that is brighter than the light already there. A straight line, so through a thin wall too
     * (rare, and out of sight); the flames are last frame's (entities are gathered before the world is drawn).
     */
    static void lightEntity(Entity e, EntityRenderState s) {
        if (!live) return;
        double x = e.getX(), y = e.getY() + e.getBbHeight() * 0.5, z = e.getZ();
        float best = 0F;
        for (Light l : LIGHTS) {
            if (l.id < 0 || !l.seen) continue;
            double dx = l.x - x, dy = l.y - y, dz = l.z - z;
            // its bearer holds the flame: their hands and what they hold take its whole level, not their middle's
            float d = l.id == e.getId() ? 0F : (float) Math.sqrt(dx * dx + dy * dy + dz * dz), r = l.kind.reach();
            if (d >= r) continue;
            float fade = Mth.clamp((r - d) / (r * FADE), 0F, 1F);
            best = Math.max(best, (l.kind.emission() - d) * fade * fade * (3 - 2 * fade));
        }
        int b = Math.min(15, (int) (best + 0.5F));
        if (b > LightCoordsUtil.block(s.lightCoords)) s.lightCoords = LightCoordsUtil.withBlock(s.lightCoords, b);
    }

    // ---- Lens's shade --------------------------------------------------------------------------------------------------

    /**
     * The held lights as Lens takes them (SPEC §22 "Torches in the shade"): the level each gives every open cell it
     * reaches, by the same distances and fades as the surfaces drawn. Lens's day shade is laid over the whole picture,
     * this light with it, and it only spares light it knows of: a placed torch is in the game's light data, a held one
     * isn't, so a block in the shade stayed dark in the light of the torch held at it.
     */
    static void carried(ClientLevel in, LensClient.CarriedLight out) {
        if (!live || in != level) return;
        for (Light l : LIGHTS) {
            if (l.id < 0 || !l.seen || l.dim) continue;
            float from = l.kind.emission(), r = l.kind.reach();
            for (int i = 0; i < l.cells; i++) {
                long c = l.cell[i];
                int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c), steps = l.cellSteps[i] + 1;
                double dx = x + 0.5 - l.x, dy = y + 0.5 - l.y, dz = z + 0.5 - l.z;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d >= r) continue;
                float fade = Math.min(1F, (r - d) / (r * FADE));
                fade = fade * fade * (3 - 2 * fade);
                if (l.edge < HeldLightFlood.NO_EDGE) fade *= Mth.clamp((l.edge - steps) / EDGE_STEPS, 0F, 1F);
                out.at(x, y, z, (from - Math.max(d, steps * STEP - 1.2F)) * fade);
            }
        }
    }

    // ---- drawing -------------------------------------------------------------------------------------------------------

    // the light and surface being drawn
    private static double lx, ly, lz;
    private static float emission, reach, flick, floorDist, hereCurve, edgeFade, midTurn, dayW;
    private static int rgb, blockHere, skyHere;
    // the day lightmap's colour at the surface as it is (L0) and with the flame's level (L1)
    private static final float[] L0 = new float[3], L1 = new float[3];
    private static final int[] HIST = new int[BANDS];

    /** The game's light curve (a level's brightness on the lightmap, before gamma). */
    static float curve(int lightLevel) {
        return curve(lightLevel / 15F);
    }

    private static float curve(float v) {
        v = Mth.clamp(v, 0F, 1F);
        return v / (4F - 3F * v);
    }

    private static int existing(int block, int sky) {
        return Math.max(block, sky - darken);
    }

    /**
     * As bright where the flame is as the flame itself: nothing drawn but its halo. By night, and with the day lightmap off,
     * any light that bright; by day with it on (SPEC §28.3 "Placed light by day") only block light, since a flame warms
     * the sky's light as a placed one does.
     */
    private static boolean dim(int block, int sky, int flame) {
        return existing(block, sky) >= flame && (block >= flame || DayLight.DAY[sky] <= 0F);
    }

    /**
     * What a flame at block level {@code lvl} adds to a surface by day, as the day lightmap would show it for a placed
     * light: its brightest channel's rise, and half the fall of its coolest (in the open sun the pool only warms, and an
     * added light can only add), over BRIGHT since that gain is applied after. 0 where the flame is no brighter.
     */
    private static float dayAdd(float lvl) {
        if (lvl <= blockHere) return 0F;
        DayLight.lightmap(lvl, skyHere, L1);
        float up = 0F, down = 0F;
        for (int c = 0; c < 3; c++) {
            float d = L1[c] - L0[c];
            up = Math.max(up, d);
            down = Math.max(down, -d);
        }
        return (up + 0.5F * down) / BRIGHT;
    }

    /**
     * The light's colour at a vertex: what the flame adds over the light already there, turned to its quad's own normal
     * (a plant's blade, no normal, takes {@link #BLADE} of it from either side).
     */
    private static final DelveRender.QuadLight SURFACE = (x, y, z, nx, ny, nz) -> {
        double dx = lx - x, dy = ly - y, dz = lz - z;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d >= reach) return 0;
        float de = Math.max((float) d, floorDist);
        float add = Math.max(0F, curve((emission - de) / 15F) - hereCurve);
        // by day the day lightmap's own rise for that level (a placed light's pool); at night dayW is 0, as before
        if (dayW > 0F) add = Mth.lerp(dayW, add, dayAdd(emission - de));
        if (add <= 0) return 0;
        float fade = Mth.clamp((reach - (float) d) / (reach * FADE), 0F, 1F);
        fade = fade * fade * (3 - 2 * fade);
        float turn = BLADE;
        if (d > 1e-3 && (nx != 0F || ny != 0F || nz != 0F)) {
            float k = (float) ((dx * nx + dy * ny + dz * nz) / d);
            turn = 0.4F + 0.6F * Math.max(0F, Math.max(midTurn, k));
        }
        return DelveRender.col(rgb, add * BRIGHT * turn * fade * flick * edgeFade);
    };

    private static final net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer DRAW_LIT = (pose, vc) -> {
        try {
            if (level == null) return;
            int quads = 0;
            for (int pass = 0; pass < 2 && quads < MAX_QUADS; pass++) {
                for (Light l : LIGHTS) {
                    if (l.id < 0 || !l.seen || l.dim || l.n == 0 || l.own != (pass == 0)) continue;
                    quads += drawSurfaces(vc, l, MAX_QUADS - quads);
                    if (quads >= MAX_QUADS) break;
                }
            }
        } catch (RuntimeException ex) {
            Awaken.LOG.error("[delve] held light failed", ex);
            DelveRender.litSwayOk = 0;
            DelveRender.litOk = 0;
        }
    };

    /** A surface's block centre's distance from the flame. */
    private static float centre(long p) {
        double dx = BlockPos.getX(p) + 0.5 - lx, dy = BlockPos.getY(p) + 0.5 - ly, dz = BlockPos.getZ(p) + 0.5 - lz;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** The cheap test before a surface is drawn: in reach, darker than the flame would make it, inside a cap's edge. */
    private static boolean wanted(Light l, int i, float dc) {
        if (dc > reach + 0.9F) return false;
        int lit = l.lit[i] & 255, block = lit >> 4, sky = lit & 15;
        float top = emission - Math.max(0F, dc - 0.9F);
        // already as bright (by day only block light counts: the flame still warms the sky's light)
        if (top <= existing(block, sky) && (top <= block || DayLight.DAY[sky] <= 0F)) return false;
        return l.edge >= HeldLightFlood.NO_EDGE || l.steps[i] < l.edge;
    }

    /**
     * How far from the flame this light's {@code cap} quads reach, by each surface's quads as last drawn, nearest first:
     * where they run out the light eases out (a ring round the flame, never the flood's own order, which ran out in a
     * diamond and cut the last blades off mid-frame). {@link Float#MAX_VALUE} when they all fit.
     */
    private static float plan(Light l, int cap) {
        java.util.Arrays.fill(HIST, 0);
        int total = 0;
        for (int i = 0; i < l.n; i++) {
            float dc = centre(l.pos[i]);
            if (!wanted(l, i, dc)) continue;
            HIST[Math.min(BANDS - 1, (int) (dc / BAND))] += l.quads[i];
            total += l.quads[i];
        }
        if (total <= cap) return Float.MAX_VALUE;
        int sum = 0;
        for (int b = 0; b < BANDS; b++) {
            if (sum + HIST[b] > cap) return (b + (cap - sum) / (float) HIST[b]) * BAND;   // part way through the band, so it moves smoothly
            sum += HIST[b];
        }
        return Float.MAX_VALUE;
    }

    /** One light's surfaces, nearest first, within its share of {@code cap} quads; returns the quads it looked at. */
    private static int drawSurfaces(VertexConsumer vc, Light l, int cap) {
        lx = l.x;
        ly = l.y;
        lz = l.z;
        emission = l.kind.emission();
        reach = l.kind.reach();
        flick = l.flicker;
        rgb = l.kind.rgb();
        float quadEdge = plan(l, cap);
        // last frame's counts can be short (a flood just swapped in): a hard stop well past the plan, never reached in step
        int stop = cap + cap / 4, used = 0;
        for (int i = 0; i < l.n && used < stop; i++) {
            long p = l.pos[i];
            int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
            float dc = centre(p);
            if (dc >= quadEdge || !wanted(l, i, dc)) continue;
            int lit = l.lit[i] & 255;
            int here = existing(lit >> 4, lit & 15);
            // near the edge a cap left, the light eases out over its last flood steps (no hard line across a big cave),
            // and over the last BUDGET_FADE before the quads run out
            edgeFade = l.edge >= HeldLightFlood.NO_EDGE ? 1F : Mth.clamp((l.edge - l.steps[i]) / EDGE_STEPS, 0F, 1F);
            if (quadEdge < Float.MAX_VALUE) edgeFade *= Mth.clamp((quadEdge - dc) / BUDGET_FADE, 0F, 1F);
            if (edgeFade <= 0F) continue;
            hereCurve = curve(here);
            blockHere = lit >> 4;
            skyHere = lit & 15;
            dayW = DayLight.DAY[skyHere];
            if (dayW > 0F) DayLight.lightmap(blockHere, skyHere, L0);
            floorDist = Math.max(0F, l.steps[i] * STEP - 1.2F);
            M.set(x, y, z);
            BlockState s = level.getBlockState(M);
            // broken since the flood: the faces behind it are open now, so the light floods again next frame (a newly
            // opened face lit a frame or two after the break, not up to REFRESH_TICKS later)
            if (s.isAir() || !s.getFluidState().isEmpty()) {
                if (building != l) l.stale = true;
                l.quads[i] = 0;
                continue;
            }
            int f = l.face[i];
            midTurn = -1F;
            if (f < HeldLightFlood.WHOLE) {
                N.setWithOffset(M, DIRS[f]);
                if (level.getBlockState(N).isSolidRender()) {   // built over since the flood: the new block's faces want light
                    if (building != l) l.stale = true;
                    l.quads[i] = 0;
                    continue;
                }
                // a face turns to the flame by its middle's angle too: a flame held right in front of a face lights all of
                // it, where its corners alone see it at a grazing angle and the face pressed to your torch read dim
                Direction dir = DIRS[f];
                double mx = lx - (x + 0.5 + dir.getStepX() * 0.5), my = ly - (y + 0.5 + dir.getStepY() * 0.5);
                double mz = lz - (z + 0.5 + dir.getStepZ() * 0.5), md = Math.sqrt(mx * mx + my * my + mz * mz);
                if (md > 1e-3) midTurn = (float) ((mx * dir.getStepX() + my * dir.getStepY() + mz * dir.getStepZ()) / md);
            }
            DelveRender.litBlock(vc, level, s, M, f, SURFACE, cx, cy, cz);
            l.quads[i] = (byte) Math.min(127, DelveRender.looked);
            used += DelveRender.looked;
        }
        return used;
    }

    private static final net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer DRAW_GLOW = (pose, vc) -> {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (level == null) return;
            boolean firstPerson = mc.options.getCameraType().isFirstPerson();
            for (Light l : LIGHTS) {
                if (l.id < 0 || !l.seen) continue;
                float lvl = l.kind.emission() / 15F;
                // the pool on the ground under the flame: only where it is dark enough to see it
                float pool = l.fixed ? 0F : POOL_A * lvl * l.dark * l.flicker * (1F - l.aloft);
                DelveRender.softPool(vc, (float) (l.x - cx), (float) (l.poolY + 0.03 - cy), (float) (l.z - cz), l.kind.reach() * POOL_R, l.kind.rgb(), pool);
                if (l.own && firstPerson) continue;
                float x = (float) (l.x - cx), y = (float) (l.y - cy), z = (float) (l.z - cz);
                float a = HALO_A * (0.35F + 0.65F * l.dark) * l.flicker, r = HALO * Mth.sqrt(lvl) * l.flicker;
                DelveRender.disc(vc, x, y, z, r, DelveRender.col(l.kind.rgb(), a), DelveRender.col(l.kind.rgb(), 0F), RIGHT, UP);
                DelveRender.disc(vc, x, y, z, r * 0.42F, DelveRender.col(l.kind.rgb(), a * 1.3F), DelveRender.col(l.kind.rgb(), 0F), RIGHT, UP);
                DelveRender.disc(vc, x, y, z, CORE, DelveRender.col(whiter(l.kind.rgb()), 0.9F * l.flicker), DelveRender.col(l.kind.rgb(), 0F), RIGHT, UP);
            }
        } catch (RuntimeException ex) {
            Awaken.LOG.error("[delve] held light glow failed", ex);
        }
    };

    /** The flame's hot core: its colour most of the way to white. */
    private static int whiter(int c) {
        int r = (c >> 16 & 255) + 3 * 255 >> 2, g = (c >> 8 & 255) + 3 * 255 >> 2, b = (c & 255) + 3 * 255 >> 2;
        return r << 16 | g << 8 | b;
    }

    static void reset() {
        building = null;
        live = false;
        for (Light l : LIGHTS) {
            l.id = -1;
            l.n = 0;
            l.cells = 0;
            l.origin = Long.MIN_VALUE;
        }
    }
}
