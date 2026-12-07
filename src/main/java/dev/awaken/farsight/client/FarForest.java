package dev.awaken.farsight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import dev.awaken.farsight.FarGrove;
import dev.awaken.farsight.FarTrees;
import dev.awaken.farsight.FarWorkers;
import dev.awaken.farsight.Rings;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The far forests on the GPU (SPEC §20 "Far forests"): per ring 1-4 slot room for {@link #STRIDE} trees, those that stand or
 * grow and after them those that sink, 16 bytes each, in one texel buffer the tree shader reads. What stands is decided in
 * {@link FarGrove}, once a change; each frame the shader gets only every slot's {@link #state}. Render thread only.
 */
final class FarForest implements AutoCloseable {
    static final int TREE_BYTES = 16, TREE_RINGS = FarTrees.LAST_RING - FarTrees.FIRST_RING + 1;
    private static final int SLOTS = Rings.PATCHES * Rings.PATCHES;
    /** A slot's trees in the buffer (farsight_trees.vsh has both numbers): the standing from 0, the sinking from {@link FarTrees#MAX}. */
    static final int STRIDE = FarTrees.MAX + FarGrove.MAX_LEAVING;
    /** {@link #state}: the first growing tree's number, the change's share (0..255), and whether the patch's trees are shown. */
    private static final int FROM_BITS = 10, SHOWN = 1 << 18;

    final GpuBuffer trees;
    private final FarGrove[] groves = new FarGrove[TREE_RINGS * SLOTS];
    private final ByteBuffer staging = MemoryUtil.memAlloc(FarTrees.MAX * TREE_BYTES).order(ByteOrder.LITTLE_ENDIAN);
    private long now;
    /** Patches whose trees changed since the last {@code farsight status}, by {@link FarGrove.Why}. */
    final int[] changes = new int[FarGrove.Why.values().length];

    FarForest() {
        trees = RenderSystem.getDevice().createBuffer(() -> "awaken far sight trees", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER,
                (long) TREE_RINGS * SLOTS * STRIDE * TREE_BYTES);
        for (int i = 0; i < groves.length; i++) groves[i] = new FarGrove();
    }

    /** The buffer's first tree of a slot's standing run, or of its sinking one. */
    static int run(int ring, int slot, boolean leaving) {
        return index(ring, slot) * STRIDE + (leaving ? FarTrees.MAX : 0);
    }

    private static int index(int ring, int slot) {
        return (ring - FarTrees.FIRST_RING) * SLOTS + slot;
    }

    FarGrove grove(int ring, int slot) {
        return groves[index(ring, slot)];
    }

    /** The slot is patch (px, pz)'s now, with nothing in it. */
    void reset(int ring, int slot, int px, int pz) {
        if (FarTrees.plants(ring)) grove(ring, slot).reset(px, pz, false);
    }

    /** The real chunks' layer was asked for there. */
    void awaitReal(int ring, int slot) {
        if (FarTrees.plants(ring)) grove(ring, slot).awaitReal();
    }

    /** A patch's trees are in, predicted or the real chunks' layer's (which may know no chunk there). */
    void arrived(FarWorkers.Patch p, int slot) {
        if (!FarTrees.plants(p.ring)) return;
        FarGrove g = grove(p.ring, slot);
        long ms = net.minecraft.util.Util.getMillis();
        if (!p.generated) g.predicted(p.trees, p.treeCount, ms);
        else if (p.range < 0) g.realNone(ms);
        else g.real(p.trees, p.treeCount, p.known, ms);
    }

    /** Whether ring {@code ring}'s trees stand on its patch (px, pz). */
    boolean shown(int ring, int px, int pz) {
        if (!FarTrees.plants(ring)) return false;
        FarGrove g = grove(ring, Rings.slot(px, pz));
        return g.shown && g.px == px && g.pz == pz;
    }

    /**
     * Each frame, after the patches that arrived and before the plans: the changes under way and those due. The cached
     * horizon's slices a changing patch shows in are drawn live until it is done.
     */
    void tend(FarHorizon horizon, double camX, double camZ) {
        now = net.minecraft.util.Util.getMillis();
        CommandEncoder enc = null;
        // coarsest first: what a finer ring takes over stands before it asks
        for (int r = FarTrees.LAST_RING; r >= FarTrees.FIRST_RING; r--) {
            int pb = Rings.patchBlocks(r);
            for (int slot = 0; slot < SLOTS; slot++) {
                FarGrove g = grove(r, slot);
                boolean busy = g.began != 0, had = g.shown;
                if (g.tend(r, now, shown(r + 1, g.px >> 1, g.pz >> 1))) {
                    if (enc == null) enc = RenderSystem.getDevice().createCommandEncoder();
                    upload(enc, g.standing, run(r, slot, false));
                    upload(enc, g.leaving, run(r, slot, true));
                    changes[g.why.ordinal()]++;
                    busy = true;
                }
                if (!busy) continue;
                float ax = (float) ((double) g.px * pb - camX), az = (float) ((double) g.pz * pb - camZ);
                horizon.changed(ax, az, ax + pb, az + pb);
                // the coarser ring's trees step aside there, and they may be the cached horizon's where this patch isn't
                if (!had) horizon.cityChanged(ax, az, ax + pb, az + pb);
            }
        }
    }

    private void upload(CommandEncoder enc, int[] run, int first) {
        if (run.length == 0) return;
        staging.clear();
        for (int t : run) staging.putInt(t);
        staging.flip();
        enc.writeToBuffer(trees.slice((long) first * TREE_BYTES, run.length * 4L), staging);
    }

    /** What the tree shader needs to know of a slot this frame. */
    int state(int ring, int slot) {
        FarGrove g = grove(ring, slot);
        if (!g.shown) return 0;
        return (g.began == 0 ? (1 << FROM_BITS) - 1 : g.grownFrom) | Math.round(g.share(now) * 255f) << FROM_BITS | SHOWN;
    }

    /** The patches whose trees changed since the last status, by why, and those changing now. */
    String status() {
        int n = 0;
        for (FarGrove g : groves) if (g.began != 0) n++;
        String s = String.format(java.util.Locale.ROOT, " tree_patches=[in %d, taken over %d, real chunks %d; changing %d]", changes[FarGrove.Why.ARRIVED.ordinal()],
                changes[FarGrove.Why.TOOK_OVER.ordinal()], changes[FarGrove.Why.REAL_CHUNKS.ordinal()], n);
        java.util.Arrays.fill(changes, 0);
        return s;
    }

    /** One patch's trees in words ({@code farsight look}). */
    String describe(int ring, int px, int pz) {
        FarGrove g = grove(ring, Rings.slot(px, pz));
        if (g.px != px || g.pz != pz || !g.shown) return "not in yet";
        return (g.standing.length / FarTrees.INTS) + " trees, last change " + switch (g.why) {
            case NOTHING -> "none";
            case ARRIVED -> "came in";
            case TOOK_OVER -> "took over from the ring outside";
            case REAL_CHUNKS -> "real chunks learned";
        } + String.format(java.util.Locale.ROOT, " %.1f s ago (%d grew, %d sank), %d in all", (net.minecraft.util.Util.getMillis() - g.changedAt) / 1000.0, g.grew, g.sank, g.changes);
    }

    @Override
    public void close() {
        trees.close();
        MemoryUtil.memFree(staging);
    }
}
