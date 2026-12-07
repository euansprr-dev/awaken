package dev.awaken.arms;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * A fighter's body from first person's hands (SPEC §25 "Third person is first person, seen from outside"): where first
 * person's keys put each hand's weapon before the eye is carried to the same place before the figure, the arm is solved
 * onto it (its elbow with Bendable Cuboids, a straight arm without), and the weapon keeps exactly first person's turn.
 * One way for every style, worked out each frame from the keys first person plays, so the two views can't drift apart.
 * <p>
 * Plain maths in the player model's space (pixels; the right side at -x, y down, ahead -z), readable on either side.
 * Each fighter has their own: the off hand's grip on a two-handed weapon carries a little state between frames.
 */
public final class ThirdPose {
    /** A block in the model's pixels: the figure is drawn at 0.9375. */
    private static final float BLOCK = 16F / 0.9375F;
    /** Where first person's eye is in the model (a little under the true one: a held weapon covers less of the face). */
    private static final float EYE_Y = -3F;
    private static final float SHOULDER_X = 5F, SHOULDER_Y = 2F;
    /** The furthest a fist is held from its shoulder. */
    private static final float ARM = 10.4F;
    private static final float ELBOW_Y = 4F, MOST_BEND = 2.2F;
    /** A two-handed weapon is held nearer the middle and lower, side-on: both arms have to reach it. */
    private static final float TWO_IN = 4F, TWO_DOWN = 4F, TWO_STANCE = 0.35F;
    /** Where the hand closes on every weapon (arms_weapons.HAND, item space). */
    public static final Vector3fc GRIP = new Vector3f(3F / 16F, 3F / 16F, 0.5F);
    /** Every weapon's length in item space, from the grip to the tip. */
    public static final Vector3fc AXIS = new Vector3f((float) Math.sqrt(0.5), (float) Math.sqrt(0.5), 0F);
    /** ItemInHandLayer's turn from the arm to the hand. */
    private static final Quaternionf HOLD = new Quaternionf().rotateX(-(float) Math.PI / 2F).rotateY((float) Math.PI);
    /** View (x right, y up) to model (right -x, y down): half a turn about the way ahead. */
    private static final Quaternionf TO_MODEL = new Quaternionf(0F, 0F, 1F, 0F);
    /** The head's and the torso's boxes: min x, y, z, max x, y, z. */
    private static final float[][] BOXES = {{-4, 0, -2, 4, 12, 2}, {-4, -8, -4, 4, 0, 4}};
    private static final float PAD = 0.6F;

    /** An item's display in one hand, as drawn (a left hand's already mirrored): its turn, its move (blocks), its size. */
    public record Display(Quaternionf turn, Vector3f move, float size) {}

    /**
     * How one weapon is held in one arm: its first- and third-person displays, where the fist closes on it from outside
     * ({@code grip}, item space) and the points that stand for its shape (x, y, z each, item space), kept out of the body.
     */
    public record Hold(Display first, Display third, Vector3f grip, float[] shape) {}

    /** One arm: what first person does with it (in), and how the body holds it (out). */
    public static final class Arm {
        final int side; // 1 right, -1 left
        // in: the weapon in it (null: none), worn on the fist (a gauntlet: it goes as the arm goes), placed in the fist by
        // its own renderer (a vanilla item is only turned), and the hand in the view as first person draws it
        public @Nullable Hold hold;
        public boolean worn, placed;
        public final Vector3f at = new Vector3f();
        public final Quaternionf turn = new Quaternionf();
        // out: whether the arm is posed, the shoulder's place and the arm's turn, the elbow (radians, flexed below 0), and
        // the weapon's turn: placed, in item space about its grip; else in the hand's frame, before its display
        public boolean posed;
        public final Vector3f shoulder = new Vector3f();
        public final Quaternionf arm = new Quaternionf();
        public float bend;
        public final Quaternionf item = new Quaternionf();
        final Vector3f fist = new Vector3f();
        final Quaternionf weapon = new Quaternionf();

        Arm(int side) {
            this.side = side;
        }

        /** A placed weapon's way from where vanilla's hold sets its grip, beyond the knuckles, to the middle of the fist (item space). */
        public Vector3f seat(Vector3f out) {
            Hold h = hold;
            if (h == null) return out.zero();
            HOLD.transformInverse(out.set(-side / 16F, 9F / 16F, 0F)).sub(side / 16F, 2F / 16F, -10F / 16F);
            h.third().turn().transformInverse(out.sub(h.third().move())).div(h.third().size());
            return out.add(0.5F, 0.5F, 0.5F).sub(h.grip());
        }
    }

    public final Arm right = new Arm(1), left = new Arm(-1);
    /** The chest's turn (radians, the model's yRot). */
    public float chest;
    /** Whether the off hand, with nothing of its own, closes on the weapon: its place along it from the grip (pixels) and the way it may slide. */
    public boolean twoHanded;
    public float second, slideFrom, slideTo;
    // the off hand's grip now: how far it has hold (0..1), its place along the weapon
    private float grip2, along2;
    private boolean fresh = true;

    private final Vector3f v = new Vector3f(), w = new Vector3f(), g = new Vector3f(), h = new Vector3f(), axis = new Vector3f(), pole = new Vector3f();
    private final Vector3f a0 = new Vector3f(), a1 = new Vector3f(), a2 = new Vector3f(), b0 = new Vector3f(), b1 = new Vector3f(), b2 = new Vector3f();
    private final Matrix3f m0 = new Matrix3f(), m1 = new Matrix3f();
    private final Quaternionf q = new Quaternionf(), undo = new Quaternionf(), torso = new Quaternionf();

    /** The body was let go: the off hand takes hold afresh next time. */
    public void reset() {
        fresh = true;
    }

    /**
     * Poses the body. {@code main}: 1 a right main arm, -1 a left; {@code bent}: elbows are drawn; {@code yaw} the view's
     * turn from the body and {@code pitch} how far the swing follows the look down (radians); {@code ticks} since the last.
     */
    public void solve(int main, boolean bent, float yaw, float pitch, float ticks) {
        Arm m = main > 0 ? right : left, o = main > 0 ? left : right;
        boolean two = twoHanded && m.hold != null && o.hold == null;
        carry(m, pitch, two, main);
        carry(o, pitch, false, main);
        chest = chest(m, o, two, main);
        torso.rotationY(chest);
        right.shoulder.set(-SHOULDER_X, SHOULDER_Y, 0F).rotateY(chest);
        left.shoulder.set(SHOULDER_X, SHOULDER_Y, 0F).rotateY(chest);
        m.posed = o.posed = false;
        if (m.hold != null) hold(m, o, two, bent);
        if (o.hold != null) hold(o, m, false, bent);
        else if (m.hold != null) off(m, o, two, bent, ticks);
        if (yaw != 0F) { // the whole of it turned with the look: the feet stay where they are
            chest += yaw;
            q.rotationY(yaw);
            right.shoulder.rotateY(yaw);
            left.shoulder.rotateY(yaw);
            right.arm.premul(q);
            left.arm.premul(q);
        }
    }

    /** First person's hand onto the figure: the grip at the same place before its eye, the weapon turned the same. */
    private void carry(Arm a, float pitch, boolean two, int main) {
        Hold d = a.hold;
        if (d == null) return;
        Display f = d.first();
        f.turn().transform(v.set(GRIP).sub(0.5F, 0.5F, 0.5F).mul(f.size())).add(f.move());
        a.turn.transform(v).add(a.at);
        a.fist.set(-v.x * BLOCK, EYE_Y - v.y * BLOCK, v.z * BLOCK);
        if (two) a.fist.add(main * TWO_IN, TWO_DOWN, 0F);
        TO_MODEL.mul(a.turn, a.weapon).mul(f.turn());
        if (pitch != 0F) {
            a.fist.y -= SHOULDER_Y;
            a.fist.rotateX(pitch);
            a.fist.y += SHOULDER_Y;
            a.weapon.premul(q.rotationX(pitch));
        }
    }

    /** The chest turns with the weapon: its shoulder drawn back with it and driven through with the cut. */
    private static float chest(Arm m, Arm o, boolean two, int main) {
        if (m.hold == null) return 0F;
        float t;
        if (o.hold != null) {
            Arm r = main > 0 ? m : o, l = main > 0 ? o : m;
            t = clamp((r.fist.z - l.fist.z) * 0.05F, -0.55F, 0.55F) + 0.25F * (bearing(m) + bearing(o));
        } else {
            t = 0.75F * (bearing(m) - main * (float) Math.atan2(5, 12)) + (two ? main * TWO_STANCE : 0F);
        }
        return clamp(t, -0.75F, 0.75F);
    }

    /** How far to its right the fist is, from a little behind the chest (radians). */
    private static float bearing(Arm a) {
        return (float) Math.atan2(-a.fist.x, 4F - a.fist.z);
    }

    /** An arm onto its weapon. */
    private void hold(Arm a, Arm other, boolean two, boolean bent) {
        Hold d = a.hold;
        // first person's hands are further out than an arm is long: their distance eased onto it, never cut off
        v.set(a.fist).sub(a.shoulder);
        float n = Math.max(1e-3F, v.length());
        a.fist.set(a.shoulder).add(v.mul(10.7F * (float) Math.tanh(Math.max(n - 3F, 1F) / 9.5F) / n));
        if (two) {
            a.weapon.transform(axis.set(AXIS));
            for (int i = 0; i < 3; i++) { // brought in by what the other arm falls short
                h.set(axis).mul(along(a.fist, other.shoulder)).add(a.fist).sub(other.shoulder);
                n = Math.max(1e-3F, h.length());
                a.fist.fma(-Math.min(Math.max(0F, n - 9.6F) * 0.8F, 3F) / n, h);
                v.set(a.fist).sub(a.shoulder);
                n = Math.max(1e-3F, v.length());
                a.fist.set(a.shoulder).fma(clamp(n, 4.6F, ARM) / n, v);
                clear(a.fist, a.weapon, d, 4F);
            }
        } else if (!a.worn) {
            clear(a.fist, a.weapon, d, 5F);
        } else { // a gauntlet is as wide as the chest's half: held out before it
            torso.transformInverse(v.set(a.fist));
            float over = v.z + 7.5F;
            if (over > 0F) {
                v.z -= over * smooth((7F - Math.abs(v.x)) / 4F);
                torso.transform(a.fist.set(v));
            }
        }
        reach(a, a.fist, bent, true);
        if (a.worn) return;
        float tip = tilt(a.fist, a.weapon, d);
        if (tip != 0F) { // about the chest's own side-to-side
            q.rotationY(chest).rotateX(tip).rotateY(-chest);
            a.weapon.premul(q);
            if (!a.placed) reach(a, a.fist, bent, true);
        }
        forearm(a).mul(HOLD);
        if (a.placed) q.mul(d.third().turn()).conjugate().mul(a.weapon, a.item);
        else q.conjugate().mul(a.weapon, a.item).mul(d.third().turn().conjugate(undo));
    }

    private Quaternionf forearm(Arm a) {
        return q.set(a.arm).rotateX(a.bend);
    }

    /** The off arm with nothing of its own: closed on the weapon where it can reach it, else easy before the hip. */
    private void off(Arm m, Arm o, boolean two, boolean bent, float ticks) {
        torso.transform(w.set(-o.side * 1.5F, 7.2F, -3.5F)).add(o.shoulder);
        if (two) {
            m.weapon.transform(axis.set(AXIS));
            float s = along(m.fist, o.shoulder);
            h.set(axis).mul(s).add(m.fist);
            float k = 1F - smooth((h.distance(o.shoulder) - ARM) / 3F);
            if (fresh) {
                grip2 = k;
                along2 = s;
            } else { // it lets go and takes hold again over a moment, and runs along the haft, never a jump
                grip2 += clamp(k - grip2, -ticks / 1.5F, ticks / 1.5F);
                along2 += clamp(s - along2, -8F * ticks, 8F * ticks);
            }
            fresh = false;
            h.set(axis).mul(along2).add(m.fist);
            w.lerp(h, grip2);
        }
        v.set(w).sub(o.shoulder);
        float n = Math.max(1e-3F, v.length());
        o.fist.set(o.shoulder).fma(clamp(n, 4F, ARM) / n, v);
        reach(o, o.fist, bent, false);
    }

    /** Where along the weapon the off hand closes: its own place, or on a haft the one nearest its shoulder. */
    private float along(Vector3f fist, Vector3f shoulder) {
        return slideTo <= slideFrom ? second : clamp(g.set(shoulder).sub(fist).dot(axis), slideFrom, slideTo);
    }

    /**
     * The shoulder's turn and the elbow that bring the fist to {@code at} (and leave it where the fist really is). With no
     * elbow a hand drawn in hangs lower on the straight arm, so a thrust still comes up and out.
     */
    private void reach(Arm a, Vector3f at, boolean bent, boolean armed) {
        boolean turned = armed && !a.worn && !a.placed;
        // the fist's middle; an item its renderer can't seat there is held at vanilla's own spot by the knuckles
        g.set(-a.side, turned ? 10F : 9F, turned ? -2F : 0F);
        if (turned) { // its grip's way from that spot, as it will be turned
            Display t = a.hold.third();
            t.turn().transform(w.set(a.hold.grip()).sub(0.5F, 0.5F, 0.5F).mul(t.size())).add(t.move());
            t.turn().transformInverse(w);
            a.weapon.transform(w).mul(16F);
        } else {
            w.zero();
        }
        v.set(at).sub(w).sub(a.shoulder);
        float n = Math.max(1e-3F, v.length());
        a.bend = 0F;
        if (bent) {
            float y = g.y - ELBOW_Y, r = (float) Math.sqrt(y * y + g.z * g.z);
            float c = (n * n - g.x * g.x - ELBOW_Y * ELBOW_Y - r * r) / (2F * ELBOW_Y);
            a.bend = clamp(-(float) Math.acos(clamp(c / r, -1F, 1F)) - (float) Math.atan2(g.z, y), -MOST_BEND, 0F);
            g.y = y;
            g.rotateX(a.bend);
            g.y += ELBOW_Y;
        } else {
            float len = g.length();
            if (n < len) {
                float k = smooth(-v.y / 4F);
                b0.set(v).mul(k / n).add(0F, 1F - k, 0F).normalize();
                float d = v.dot(b0);
                v.fma(-d + (float) Math.sqrt(d * d + len * len - n * n), b0);
            }
        }
        // the fist's line onto the target, the elbow down, out and a little back
        torso.transform(pole.set(-a.side * 0.55F, 0.8F, 0.35F));
        basis(v, pole, m0, a0, a1, a2);
        basis(g, b0.set(0F, 0F, 1F), m1, b0, b1, b2);
        m0.mul(m1.transpose()).getNormalizedRotation(a.arm);
        a.arm.transform(v.set(g));
        at.set(a.shoulder).add(v).add(w);
        a.posed = true;
    }

    /** Columns: the line, the way to {@code side} square to it, and the third. */
    private static void basis(Vector3f line, Vector3f side, Matrix3f out, Vector3f x, Vector3f y, Vector3f z) {
        y.set(side);
        x.set(line).normalize();
        y.fma(-y.dot(x), x).normalize();
        x.cross(y, z);
        out.set(x, y, z);
    }

    /** The least way forward (the chest's) that takes the weapon out of the head and the body, up to {@code most}. */
    private void clear(Vector3f fist, Quaternionf turn, Hold d, float most) {
        float need = 0F, size = d.third().size() * 16F;
        float[] s = d.shape();
        for (int i = 0; i < s.length; i += 3) {
            turn.transform(v.set(s[i], s[i + 1], s[i + 2]).sub(d.grip()).mul(size)).add(fist);
            for (int k = 0; k < 2; k++) {
                float[] x = BOXES[k];
                if (k == 0) torso.transformInverse(w.set(v));
                else w.set(v);
                float side = Math.min(Math.min(w.x - x[0] + PAD, x[3] + PAD - w.x), Math.min(w.y - x[1] + PAD, x[4] + PAD - w.y));
                float in = w.z - x[2] + PAD;
                if (side > 0F && in > 0F && w.z <= x[5] + PAD) need = Math.max(need, Math.min(in, side * 3F));
            }
        }
        if (need > 0F) fist.add(torso.transform(v.set(0F, 0F, -Math.min(need, most))));
    }

    /** What is still inside turned out of it about the fist (radians, the chest's pitch; + tips the weapon's top forward). */
    private float tilt(Vector3f fist, Quaternionf turn, Hold d) {
        float up = 0F, down = 0F, size = d.third().size() * 16F;
        float[] s = d.shape();
        for (int i = 0; i < s.length; i += 3) {
            turn.transform(g.set(s[i], s[i + 1], s[i + 2]).sub(d.grip()).mul(size));
            for (int k = 0; k < 2; k++) {
                float[] x = BOXES[k];
                v.set(g);
                w.set(g).add(fist);
                if (k == 0) {
                    torso.transformInverse(v);
                    torso.transformInverse(w);
                }
                float side = Math.min(Math.min(w.x - x[0], x[3] - w.x), Math.min(w.y - x[1], x[4] - w.y)), in = w.z - x[2] - 0.8F;
                if (side <= 0F || in <= 0F || w.z > x[5]) continue;
                float t = Math.min(in, side * 2F) / Math.max(3F, Math.abs(v.y));
                if (v.y < 0F) up = Math.max(up, t);
                else down = Math.max(down, t);
            }
        }
        return clamp(up - down, -0.5F, 0.5F);
    }

    /** The points that stand for a weapon's shape: the two sides of each tenth of its length (item space). */
    public static float[] shape(float @Nullable [] pos) {
        int bins = 10;
        float[] out = new float[bins * 6];
        if (pos == null || pos.length < 3) { // a flat item along its diagonal
            for (int i = 0; i < bins; i++) {
                float a = (i + 0.5F) / bins;
                out[i * 6] = out[i * 6 + 3] = out[i * 6 + 1] = out[i * 6 + 4] = a;
                out[i * 6 + 2] = out[i * 6 + 5] = 0.5F;
            }
            return out;
        }
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = 0; i < pos.length; i += 3) {
            float a = pos[i] + pos[i + 1];
            lo = Math.min(lo, a);
            hi = Math.max(hi, a);
        }
        float[] most = new float[bins], least = new float[bins];
        java.util.Arrays.fill(most, -Float.MAX_VALUE);
        java.util.Arrays.fill(least, Float.MAX_VALUE);
        int n = 0;
        for (int i = 0; i < pos.length; i += 3) {
            int k = Math.min(bins - 1, (int) ((pos[i] + pos[i + 1] - lo) / Math.max(1e-6F, hi - lo) * bins));
            float e = pos[i] - pos[i + 1];
            if (e > most[k]) {
                most[k] = e;
                System.arraycopy(pos, i, out, k * 6, 3);
            }
            if (e < least[k]) {
                least[k] = e;
                System.arraycopy(pos, i, out, k * 6 + 3, 3);
            }
        }
        for (int k = 0; k < bins; k++) { // a stretch with no corner in it (a plain haft) runs on from the one before
            if (most[k] != -Float.MAX_VALUE) n = k;
            else System.arraycopy(out, n * 6, out, k * 6, 6);
        }
        return out;
    }

    private static float smooth(float u) {
        u = clamp(u, 0F, 1F);
        return u * u * (3F - 2F * u);
    }

    private static float clamp(float x, float lo, float hi) {
        return Math.max(lo, Math.min(hi, x));
    }
}
