package dev.awaken.core.client.ui;

/**
 * How a figure in a screen turns to a point (SPEC §57.1, "Turns, never tips"): pure numbers, so a check can run it without a
 * game. Vanilla's inventory figure turns its body, its head on the body, leans the whole body back and pitches the head on
 * top, each by {@code atan(offset / 40)} radians read as twenty degrees: fine in the bag's little box, but it adds up to a head
 * 63 degrees round and 63 up with the body leant 31 back, and a K-menu figure fed a far pointer stood thrown back and twisted
 * (Euan, 6 Dec: "if I go too far they glitch and look up"). Here the head leads and the body follows a little, every angle
 * eases into a soft limit, and the whole body only ever leans a few degrees: however far the pointer goes, a figure holds a
 * natural "looking over there".
 */
public final class FigureLook {
    private FigureLook() {}

    /**
     * Degrees. The body's turn from facing you and the head's turn on the body (+ toward your left as you look at it, as
     * vanilla's), the head's pitch on the body (+ up) and the whole body's lean (+ back, its top away from you).
     */
    public record Look(float bodyYaw, float headYaw, float headPitch, float lean) {}

    public static final Look REST = new Look(0F, 0F, 0F, 0F);

    /** How far in front of its eyes a figure takes the pointer to be, in blocks: the nearer, the quicker it turns. */
    public static final float DEPTH = 2.5F;
    /** The head's turn from facing you, at most (so on the body at most {@link #HEAD_TURN} less {@link #BODY_TURN}). */
    public static final float HEAD_TURN = 50F;
    /** The body's turn, at most, and how much of the look it takes before then: the head leads, the body follows a little. */
    public static final float BODY_TURN = 24F, BODY_SHARE = .45F;
    /** The head's pitch from level, at most, the lean included: up, and down. */
    public static final float LOOK_UP = 30F, LOOK_DOWN = 25F;
    /** The whole body's lean, at most, and how much of the pitch it takes: a hint of the chest following the eyes, never a tip. */
    public static final float LEAN = 4F, LEAN_SHARE = .15F;
    /** Where an angle starts to ease into its limit, as a share of the limit: below it the turn is exact. */
    static final float KNEE = .6F;

    /**
     * Toward a point on a plane {@code depth} in front of the eyes: {@code dx} to the figure's middle's left as you look at
     * it, {@code dy} above its eyes (both in the same pixels as {@code depth}). The look-at is true for a near point and
     * eases into the limits for a far one.
     */
    public static Look toward(float dx, float dy, float depth) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || !(depth > 0F) || !Float.isFinite(depth)) return REST;
        float yaw = (float) Math.toDegrees(Math.atan2(dx, depth));
        float pitch = (float) Math.toDegrees(Math.atan2(dy, Math.hypot(dx, depth)));
        return of(yaw, yaw * BODY_SHARE, pitch, pitch * LEAN_SHARE);
    }

    /**
     * Vanilla's angles (each {@code atan} of the pointer's offset, read as twenty degrees for the body and the lean and forty
     * for the head), held to the same limits: a small turn is vanilla's exactly, a big or runaway one eases into the limit.
     */
    public static Look angles(float turn, float tilt) {
        if (!Float.isFinite(turn)) turn = 0F;
        if (!Float.isFinite(tilt)) tilt = 0F;
        return of(40F * turn, 20F * turn, 40F * tilt, 20F * tilt);
    }

    /** The head's whole turn and pitch and the body's share of each, held to the limits; the head's are then taken on the body. */
    private static Look of(float head, float body, float pitch, float lean) {
        float h = soft(head, HEAD_TURN), b = soft(body, BODY_TURN);
        float p = soft(pitch, pitch >= 0F ? LOOK_UP : LOOK_DOWN), l = soft(lean, LEAN);
        return new Look(b, h - b, p - l, l);
    }

    /**
     * {@code a} up to {@link #KNEE} of {@code max}, then easing toward {@code max} without reaching it: smooth (the slope is
     * one at the knee and falls away after), the same either side of zero.
     */
    static float soft(float a, float max) {
        float m = Math.abs(a), knee = KNEE * max;
        if (m <= knee) return a;
        float room = max - knee;
        return Math.copySign(knee + room * (float) Math.tanh((m - knee) / room), a);
    }
}
