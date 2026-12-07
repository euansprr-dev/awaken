package dev.awaken.farsight;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

/**
 * One far patch's trees as they stand on the client (SPEC §20 "Far forests"): what the prediction planted, what the real
 * chunks' layer planted over it, and the change from what stands now to what should. A change is made once and gently: the
 * trees that stay aren't touched (a spot both have keeps the very tree that stands there), the new ones grow and the gone
 * ones sink over {@link #GROW_MS}. The real chunks come in one at a time and the patch is planted again for each, so a
 * change waits {@link #WAIT_MS} from the first of them and takes them together; by then City Sight has mostly taken those
 * chunks with their real trees, and the far ones under it are hidden already. While a change runs the next one waits.
 *
 * <p>A patch shows no trees before both its layers are in (the coarser ring's stand there until then), and where the
 * coarser ring's did stand, the ones the two share take over at full size in the same frame.
 * Pure, no GPU: {@code FarForest} uploads it. One thread.
 */
public final class FarGrove {
    /** How long trees take to grow or sink (ms), and how long a standing patch waits for more of the real chunks first. */
    public static final long GROW_MS = 1200L, WAIT_MS = 2500L;
    /** Trees of one patch that may sink at once; with {@link FarTrees#MAX} standing, 1024 a patch. Past it they go at once. */
    public static final int MAX_LEAVING = 1024 - FarTrees.MAX;
    /** Why a patch's trees last changed. */
    public enum Why { NOTHING, ARRIVED, TOOK_OVER, REAL_CHUNKS }

    private static final int INTS = FarTrees.INTS;
    private static final int[] NONE = new int[0];

    public int px, pz;
    /** Set once its trees stand (none may be planted): the coarser ring's step aside there. */
    public boolean shown;
    /** The run that stands: {@link #grownFrom} trees as they are, then the growing ones. And the run that sinks. */
    public int[] standing = NONE, leaving = NONE;
    public int grownFrom;
    /** When the change under way began (ms), 0 none. */
    public long began;
    public Why why = Why.NOTHING;
    /** When it last changed (ms), how many trees grew and sank then, and how many changes since the patch came in. */
    public long changedAt;
    public int grew, sank, changes;

    private int[] predicted, real;
    private final short[] known = new short[Rings.PATCH];
    private boolean realComing;
    private long due;

    /** The slot is patch (px, pz)'s now; {@code realComing}: its real chunks' layer was asked for. */
    public void reset(int px, int pz, boolean realComing) {
        this.px = px;
        this.pz = pz;
        this.realComing = realComing;
        shown = false;
        standing = leaving = NONE;
        predicted = real = null;
        java.util.Arrays.fill(known, (short) 0);
        grownFrom = grew = sank = changes = 0;
        began = due = changedAt = 0;
        why = Why.NOTHING;
    }

    /** The real chunks' layer was asked for, its patch new to the window: nothing stands before it is back. */
    public void awaitReal() {
        if (!shown) realComing = true;
    }

    /** The predicted trees are in. */
    public void predicted(int[] trees, int count, long now) {
        predicted = count == 0 ? NONE : java.util.Arrays.copyOf(trees, count * INTS);
        note(now);
    }

    /** The real chunks' layer is back with its trees and the cells it knows ({@link FarTrees#known}, a bit each, by row). */
    public void real(int[] trees, int count, short[] cells, long now) {
        realComing = false;
        real = count == 0 ? NONE : java.util.Arrays.copyOf(trees, count * INTS);
        System.arraycopy(cells, 0, known, 0, known.length);
        note(now);
    }

    /** The real chunks' layer is back with nothing: no chunk seen there. */
    public void realNone(long now) {
        realComing = false;
        note(now);
    }

    private void note(long now) {
        if (predicted == null || realComing) return;
        if (!shown) due = Math.max(1, now);
        else if (due == 0) due = now + WAIT_MS;
    }

    /**
     * A step of the patch's change: ends one that has run, begins one that is due. {@code coarser}: the coarser ring's trees
     * stand on this patch now. True when {@link #standing} or {@link #leaving} changed (upload them).
     */
    public boolean tend(int ring, long now, boolean coarser) {
        if (began != 0) {
            if (now - began < GROW_MS) return false;
            began = 0;
            grownFrom = standing.length / INTS;
            leaving = NONE;
        }
        if (due == 0 || now < due) return false;
        due = 0;
        return change(ring, now, coarser);
    }

    /** How far the change under way has gone (0..1); 1 with none. */
    public float share(long now) {
        if (began == 0) return 1f;
        float t = Math.clamp((now - began) / (float) GROW_MS, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private boolean change(int ring, long now, boolean coarser) {
        int[] next = wanted(ring);
        int n = next.length / INTS, stood = standing.length / INTS;
        boolean first = !shown;
        shown = true;
        Int2IntOpenHashMap at = new Int2IntOpenHashMap(Math.max(16, stood));
        at.defaultReturnValue(-1);
        for (int i = 0; i < stood; i++) at.put(standing[i * INTS], i);
        int[] keep = new int[next.length], grow = new int[next.length];
        int kept = 0, growing = 0;
        for (int i = 0; i < n; i++) {
            int was = at.get(next[i * INTS]);
            if (was >= 0 && alike(standing, was, next, i)) {
                at.remove(next[i * INTS]);
                System.arraycopy(standing, was * INTS, keep, kept * INTS, INTS);
                // the ground it was planted at may be known better now; the tree is the same
                keep[kept * INTS + 1] = keep[kept * INTS + 1] & ~0xFFFF | next[i * INTS + 1] & 0xFFFF;
                kept++;
            } else if (first && coarser && (next[i * INTS + 3] & FarTrees.SHARED) != 0) {
                System.arraycopy(next, i * INTS, keep, kept++ * INTS, INTS);
            } else {
                System.arraycopy(next, i * INTS, grow, growing++ * INTS, INTS);
            }
        }
        if (!first && growing == 0 && at.isEmpty()) return false;
        int[] gone = at.isEmpty() ? NONE : new int[Math.min(at.size(), MAX_LEAVING) * INTS];
        int going = 0;
        for (int i = 0; i < stood && going * INTS < gone.length; i++) {
            if (at.containsKey(standing[i * INTS])) System.arraycopy(standing, i * INTS, gone, going++ * INTS, INTS);
        }
        System.arraycopy(grow, 0, keep, kept * INTS, growing * INTS);
        standing = keep;
        leaving = gone;
        grownFrom = kept;
        began = growing + going > 0 ? Math.max(1, now) : 0;
        why = !first ? Why.REAL_CHUNKS : coarser ? Why.TOOK_OVER : Why.ARRIVED;
        changedAt = now;
        grew = growing;
        sank = going;
        changes++;
        return true;
    }

    /** The trees that should stand: the real chunks' where they know the cell, the predicted ones everywhere else. */
    private int[] wanted(int ring) {
        if (real == null) return predicted;
        int cell = Rings.cellSize(ring) * 16, n = 0, max = FarTrees.MAX * INTS;
        int[] out = new int[Math.min(max, predicted.length + real.length)];
        for (int i = 0; i < predicted.length && n < max; i += INTS) {
            int cx = (predicted[i] & 0xFFFF) / cell, cz = (predicted[i] >>> 16) / cell;
            if ((known[cz] >> cx & 1) != 0) continue;
            System.arraycopy(predicted, i, out, n, INTS);
            n += INTS;
        }
        int more = Math.min(real.length, max - n);
        System.arraycopy(real, 0, out, n, more);
        return java.util.Arrays.copyOf(out, n + more);
    }

    /** Whether two plans' trees of one spot look the same: the shape, the height to a quarter, the crown's colour nearly. */
    static boolean alike(int[] a, int i, int[] b, int j) {
        int ta = a[i * INTS + 1], tb = b[j * INTS + 1], ha = ta >> 16 & 255, hb = tb >> 16 & 255;
        if ((ta >> 24 & 3) != (tb >> 24 & 3) || Math.abs(ha - hb) * 4 > Math.max(ha, hb)) return false;
        int ca = a[i * INTS + 2], cb = b[j * INTS + 2];
        return Math.abs((ca & 255) - (cb & 255)) + Math.abs((ca >> 8 & 255) - (cb >> 8 & 255)) + Math.abs((ca >> 16 & 255) - (cb >> 16 & 255)) <= 48;
    }
}
