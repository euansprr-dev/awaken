package dev.awaken.farsight;

import java.util.Arrays;

/**
 * Where the far trees give way to the real ones (SPEC §20 "Far forests"), a share per chunk: 0 they stand, 255 they are
 * gone. A chunk asks for it while the real trees are drawn there, by the game's own chunks or by City Sight, and the two are
 * asked together: the land's masks for them are kept apart, each with its own waits, and a chunk passing from the one to the
 * other was in neither for up to two seconds, so a far tree came back over the real one and went again (Euan, 2026-12-07,
 * moving fast). A chunk's trees go in one quick step and grow back gently once nothing real is drawn there; while it is
 * real they never do. Hiding a tree a moment early costs nothing, as hiding land does (a hole to the sky), so nothing here
 * waits.
 *
 * <p>256×256 chunks, by chunk coordinate masked to 255, as City Sight's coverage. Each frame: {@link #begin}, the chunks
 * ({@link #real}, {@link #dissolving}), {@link #step}. Pure, no GPU: {@code FarRenderer} uploads it. One thread.
 */
public final class FarClearing {
    public static final int SIDE = 256;
    /** How long a chunk's trees take to go once the real ones are drawn, and to stand again once they aren't (ms). */
    public static final long SINK_MS = 150L, GROW_MS = 600L;
    /** They are gone this far into City Sight's dissolve (0..255): the real trees are then four pixels in ten. */
    public static final int DISSOLVED = 102;
    /** Past this much time between two steps, or this many chunks moved, nothing eases: the view is a new one. */
    static final long NEW_VIEW_MS = 1000L;
    static final int NEW_VIEW_CHUNKS = 8;

    private final byte[] want = new byte[SIDE * SIDE], gone = new byte[SIDE * SIDE];
    private float sink, grow;
    private long last;
    private int lastX, lastZ;
    private boolean fresh = true;

    static int at(int cx, int cz) {
        return (cz & SIDE - 1) << 8 | (cx & SIDE - 1);
    }

    /** A new level: the next step eases nothing. */
    public void reset() {
        fresh = true;
    }

    /** A new frame: no chunk is real until said so. */
    public void begin() {
        Arrays.fill(want, (byte) 0);
    }

    /** The real trees of chunk (cx, cz) are drawn. */
    public void real(int cx, int cz) {
        want[at(cx, cz)] = (byte) 255;
    }

    /** City Sight draws chunk (cx, cz), {@code fade} (0..255) into its dissolve. */
    public void dissolving(int cx, int cz, int fade) {
        int i = at(cx, cz);
        want[i] = (byte) Math.max(want[i] & 255, Math.min(255, fade * 255 / DISSOLVED));
    }

    /** What chunk (cx, cz) asks for so far this frame, and to put it back (City Sight ran out of draws for the chunk). */
    public int asked(int cx, int cz) {
        return want[at(cx, cz)] & 255;
    }

    public void ask(int cx, int cz, int share) {
        want[at(cx, cz)] = (byte) share;
    }

    /**
     * Moves every chunk within {@code near} chunks of chunk (cx, cz) toward what it asks for, and puts the others there at
     * once: City Sight's dissolve eases them as it is, and the cached horizon draws them only when that moves. True if any
     * share changed.
     */
    public boolean step(long now, int cx, int cz, int near) {
        long dt = now - last;
        boolean ease = !fresh && dt >= 0 && dt <= NEW_VIEW_MS && Math.max(Math.abs(cx - lastX), Math.abs(cz - lastZ)) <= NEW_VIEW_CHUNKS;
        fresh = false;
        last = now;
        lastX = cx;
        lastZ = cz;
        if (ease) {
            // whole steps of a 255th; what is left of one is kept for the next frame
            sink += dt * 255f / SINK_MS;
            grow += dt * 255f / GROW_MS;
            int down = (int) sink, up = (int) grow;
            sink -= down;
            grow -= up;
            for (int dz = -near; dz <= near; dz++) {
                for (int dx = -near; dx <= near; dx++) {
                    if (dx * dx + dz * dz > near * near) continue;
                    int i = at(cx + dx, cz + dz), is = gone[i] & 255, to = want[i] & 255;
                    if (is < to) want[i] = (byte) Math.min(to, is + down);
                    else if (is > to) want[i] = (byte) Math.max(to, is - up);
                }
            }
        }
        if (Arrays.equals(want, gone)) return false;
        System.arraycopy(want, 0, gone, 0, gone.length);
        return true;
    }

    /** How far chunk (cx, cz)'s far trees have given way (0..255), as of the last step. */
    public int gone(int cx, int cz) {
        return gone[at(cx, cz)] & 255;
    }

    /** Every chunk's, for the GPU. */
    public byte[] shares() {
        return gone;
    }

    /**
     * Whether the game's own chunks reach chunk (cx, cz) from here: its box from {@code low} to {@code high} (y, the sections
     * its surface lies in), grown by a block, within {@code reach} horizontally, as a circle, and vertically (Sodium's rule,
     * as {@code farRealSection} in farsight.glsl).
     */
    public static boolean reaches(double camX, double camY, double camZ, int cx, int cz, int low, int high, int reach) {
        double dx = Math.max(0, Math.max(cx * 16 - 1 - camX, camX - (cx * 16 + 17)));
        double dz = Math.max(0, Math.max(cz * 16 - 1 - camZ, camZ - (cz * 16 + 17)));
        double dy = Math.max(0, Math.max(low - 1 - camY, camY - (high + 1)));
        return dx * dx + dz * dz < (double) reach * reach && dy < reach;
    }
}
