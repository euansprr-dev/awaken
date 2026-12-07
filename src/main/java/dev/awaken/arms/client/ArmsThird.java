package dev.awaken.arms.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.awaken.Awaken;
import dev.awaken.arms.Archetype;
import dev.awaken.arms.Archetypes;
import dev.awaken.arms.Arms;
import dev.awaken.arms.ArmsItems;
import dev.awaken.arms.FpSwings;
import dev.awaken.arms.SwingBlend;
import dev.awaken.arms.ThirdPose;
import dev.awaken.arms.WeaponMesh;
import dev.awaken.core.api.PlayerClips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/**
 * Fighters seen from outside move as their own first person does (SPEC §25 "Third person is first person, seen from
 * outside"; Euan 2026-12-07: "literally just make them one to one to the path that first person makes"). Each frame a
 * fighter is drawn, the keys first person plays (FpSwings) are read at the same point of the same move, carried onto the
 * body by {@link ThirdPose}, and given to the animation library as the arms', the chest's and the weapon's pose
 * ({@link PlayerClips.Live}). Nothing is authored for it: a weapon with first-person keys has its third person.
 * <p>
 * Your own body reads the very clock your hands do (ArmsPredict: the wind-up, the launch, the hit's freeze); anyone
 * else's runs from the server's word of the move. A change of source is carried across as the hands carry it (SwingBlend),
 * and the body eases into the fight and out of it to vanilla's own hold.
 */
final class ArmsThird implements PlayerClips.Live {
    private ArmsThird() {}

    private static final ArmsThird INSTANCE = new ArmsThird();
    private static final boolean BENT = ModList.get().isLoaded("bendable_cuboids");

    static void init() {
        PlayerClips.live(INSTANCE);
    }

    private enum Kind { NONE, MOVE, DRAWN, GUARD, CUT }

    // vanilla's resting hand in the view (ItemInHandRenderer)
    private static final float HX = 0.56F, HY = -0.52F, HZ = -0.72F;
    /** Ticks the body stays in its last pose after a move before it lowers (a chain's next press comes in them), and takes to lower. */
    private static final float LINGER = 4F, LOWER = 7F, QUICK = 2F;
    private static final double SEEN_HELD = 400D;
    private static final float REST_BLEND = 3F, GUARD_BLEND = 2F, CUT_BLEND = 2F;
    /** How much of the look up and down the swing follows, and the most (radians); and the most it turns from the body. */
    private static final float PITCH = 0.6F, MOST_PITCH = 0.6F, MOST_YAW = 0.9F;
    /** Swimming and gliding the body lies flat: its front is the ground's, so the swing goes ahead, past the head. */
    private static final float FLAT = -0.9F;
    /** An arm with nothing of its own to do goes this far with the fight. */
    private static final float FREE = 0.55F;
    /** A blow on the guard, as first person's jolt but to be seen from outside (blocks, radians). */
    private static final float JOLT_Y = 0.05F, JOLT_Z = 0.13F, JOLT_TIP = 0.26F, JOLT_TICKS = 9F;

    private static final class Body {
        final ThirdPose pose = new ThirdPose();
        final SwingBlend main = new SwingBlend(), off = new SwingBlend();
        final SwingBlend.Vec roll = new SwingBlend.Vec();
        // another fighter's: the move the server told of and when it began (this body's clock), or its heavy's draw held
        Archetypes.@Nullable Loaded style;
        Archetype.@Nullable Move move;
        boolean charging;
        double start;
        // cutting a block with the weapon (ArmsChop): since when (this body's clock)
        boolean cutting, axe;
        double cutFrom;
        // what it was last shown doing
        Kind kind = Kind.NONE;
        Archetype.@Nullable Move shown;
        long source;
        /** 0 vanilla's own body .. 1 the fight's. */
        float weight, rise = 1F;
        boolean quick, freeOff, twoHanded;
        double last = Double.NaN, restFrom;
        // a blow on the guard
        double joltAt = -1000;
        boolean toward;
        float legs;
        // the freeze of another fighter's landed blow: their hands stop with what they struck (nanos, the feel's clock)
        long heldFrom, heldUntil, banked;

        double now(boolean local) {
            long n = ArmsFeel.nanos();
            return (n - (local ? ArmsFeel.paused() : banked + Math.min(n, heldUntil) - heldFrom)) / (double) ArmsFeel.TICK_NANOS;
        }

        float eased() {
            return weight * weight * (3F - 2F * weight);
        }

        ThirdPose.Arm arm(boolean left) {
            return left ? pose.left : pose.right;
        }
    }

    private static final Map<Integer, Body> BODIES = new HashMap<>();

    /** Whether this fighter's third person is first person's (the library is there and the style has keys for it). */
    private static boolean takes(Entity e, Archetypes.@Nullable Loaded style) {
        return e instanceof Player && style != null && PlayerClips.available() && FpSwings.style(style.id()) != null;
    }

    private static boolean same(Archetypes.@Nullable Loaded a, Archetypes.Loaded b) {
        return a != null && a.id().equals(b.id());
    }

    private static Body body(Entity e) {
        return BODIES.computeIfAbsent(e.getId(), k -> new Body());
    }

    private static boolean local(Entity e) {
        return e == Minecraft.getInstance().player;
    }

    /** A move began; false when the body has no keys for it (its clip, if any, plays instead). */
    static boolean move(Entity e, Archetypes.Loaded style, Archetype.Move move) {
        if (!takes(e, style)) return false;
        FpSwings.Clip c = FpSwings.clip(FpSwings.style(style.id()), move);
        if (c == null || c.size() == 0) return false;
        Body b = body(e);
        b.cutting = false;
        if (local(e)) return true; // read from the hands' own state as it is drawn
        b.style = style;
        b.move = move;
        b.charging = false;
        b.start = b.now(false);
        return true;
    }

    /** A heavy's draw held. */
    static boolean charge(Entity e, Archetypes.@Nullable Loaded style) {
        if (!takes(e, style)) return false;
        Body b = body(e);
        b.cutting = false;
        if (local(e)) return true;
        b.style = style;
        b.move = Archetype.Move.HEAVY;
        b.charging = true;
        b.start = b.now(false);
        return true;
    }

    /** Whether a guard raised with this style is shown here. */
    static boolean guards(Player p, Archetypes.@Nullable Loaded style) {
        if (!takes(p, style)) return false;
        body(p);
        return true;
    }

    /** The weapon cuts a block: the chop or the hack from where the hands enter it. */
    static boolean cut(Entity e, Archetypes.@Nullable Loaded style, boolean axe) {
        FpSwings.Loop loop = takes(e, style) ? FpSwings.loop(FpSwings.style(style.id()), axe) : null;
        if (loop == null) return false;
        Body b = body(e);
        b.style = style;
        b.move = null;
        b.charging = false;
        b.cutting = true;
        b.axe = axe;
        b.cutFrom = b.now(local(e)) - loop.enter();
        return true;
    }

    static void uncut(Entity e) {
        Body b = BODIES.get(e.getId());
        if (b != null) b.cutting = false;
    }

    /** A blow on the guard: the weapon knocked back, or with a deflect ({@code toward}) thrown at it. */
    static void jolt(Entity e, boolean toward) {
        Body b = BODIES.get(e.getId());
        if (b == null) return;
        b.joltAt = b.now(local(e));
        b.toward = toward;
    }

    /** The move is over or refused ({@code quick}: something else takes the body now, a dodge). */
    static void stop(Entity e, boolean quick) {
        Body b = BODIES.get(e.getId());
        if (b == null) return;
        b.move = null;
        b.charging = b.cutting = false;
        b.quick = quick;
    }

    /** Another fighter's blow landed: their swing stops in it as long as what it struck does. */
    static void held(Entity e, int ms) {
        Body b = BODIES.get(e.getId());
        if (b == null || ms <= 0 || local(e) || !ArmsComfort.hitStop()) return;
        long now = ArmsFeel.nanos(), until = now + ms * 1_000_000L;
        if (now < b.heldUntil) {
            b.heldUntil = Math.max(b.heldUntil, until);
            return;
        }
        b.banked += b.heldUntil - b.heldFrom;
        b.heldFrom = now;
        b.heldUntil = until;
    }

    /** Client tick: a fighter's feet come round to where they strike, so the swing goes from a body that faces it. */
    static void tick(Level level) {
        if (BODIES.isEmpty()) return;
        for (var it = BODIES.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Body b = en.getValue();
            if (!(level.getEntity(en.getKey()) instanceof Player p)) {
                it.remove();
                continue;
            }
            boolean drawn = b.now(local(p)) - b.last < 4D; // your own isn't, in first person
            if (drawn && b.kind != Kind.NONE && b.weight > 0F && !p.isPassenger()) p.yBodyRot += Mth.wrapDegrees(p.getYHeadRot() - p.yBodyRot) * 0.4F;
        }
    }

    static void reset() {
        BODIES.clear();
    }

    /** The resources were read again: how each weapon is held with them. */
    static void reload() {
        WEAPONS.clear();
    }

    // ---- each frame ------------------------------------------------------------------------------------------------------

    private static final Vector3f D = new Vector3f(), OD = new Vector3f(), REST_D = new Vector3f(), OFF_REST_D = new Vector3f(), VD = new Vector3f(),
            VW = new Vector3f(), ZERO = new Vector3f(), A = new Vector3f(), ROLL = new Vector3f(), ROLL_V = new Vector3f();
    private static final Quaternionf Q = new Quaternionf(), OQ = new Quaternionf(), REST_Q = new Quaternionf(), OFF_REST_Q = new Quaternionf(),
            QA = new Quaternionf(), QB = new Quaternionf(), ID = new Quaternionf();

    /** The player's render-state modifier, after every other: its body posed for this frame, its hands' items marked with their arm. */
    static void modify(Entity entity, EntityRenderState state) {
        if (!(entity instanceof Player p) || !(state instanceof ArmedEntityRenderState armed)) return;
        Body b = BODIES.get(p.getId());
        LocalPlayer self = Minecraft.getInstance().player;
        if (b == null) {
            // a held pose (the autopilot's arms pose) begins no move
            if (p != self || ArmsHands.preview == null && !ArmsPredict.plunging || !takes(p, Arms.styleOf(p.getMainHandItem()))) return;
            b = body(p);
        }
        if (!PlayerClips.available() || !update(b, p, p == self, armed)) {
            b.weight = 0F;
            return;
        }
        mark(p, armed);
    }

    /** Where this body is in its fight and its pose there; false when it is vanilla's own again. */
    private static boolean update(Body b, Player p, boolean self, ArmedEntityRenderState state) {
        ItemStack stack = p.getMainHandItem();
        Archetypes.Loaded inHand = Arms.styleOf(stack);
        FpSwings.Style st = inHand == null ? null : FpSwings.style(inHand.id());
        double now = b.now(self);
        float ticks = Double.isNaN(b.last) ? 0F : (float) Mth.clamp(now - b.last, 0D, 20D);
        b.last = now;
        if (st == null) { // put away: at once, the next thing is in the hand already
            b.kind = Kind.NONE;
            b.move = null;
            b.charging = b.cutting = false;
            return lowered(b);
        }
        boolean ours = ArmsItems.of(stack.getItem()) != null;

        // ---- what it does, as first person has it (ArmsHands.lab)
        Archetype.Move m = null;
        float t = 0F, blend = 0F, rate = 1F;
        boolean drawn = false;
        long source = 0L;
        if (self) {
            if (ArmsHands.preview != null) {
                m = ArmsHands.preview;
                Archetype.MoveDef def = inHand.move(m);
                t = def == null ? 0F : ArmsHands.previewAt * def.total();
            } else if (ArmsPredict.fights((LocalPlayer) p) && (ArmsPredict.style == null || same(ArmsPredict.style, inHand))) {
                if (ArmsPredict.plunging) {
                    m = Archetype.Move.PLUNGE;
                } else if (ArmsPredict.drawn()) {
                    m = Archetype.Move.HEAVY;
                    drawn = true;
                    source = Long.MIN_VALUE;
                    blend = ArmsPredict.drawTicks();
                } else if (ArmsPredict.undecided()) {
                    m = ArmsPredict.underMove();
                    t = ArmsPredict.underTime();
                    source = ArmsPredict.underSource;
                } else {
                    m = ArmsPredict.move;
                    t = ArmsPredict.viewTime();
                    source = ArmsPredict.moveNanos;
                    blend = ArmsPredict.launch();
                    rate = ArmsPredict.launchRate();
                }
            }
        } else if (b.move != null && same(b.style, inHand)) {
            m = b.move;
            drawn = b.charging;
            t = drawn ? 0F : (float) (now - b.start);
            source = Double.doubleToRawLongBits(b.start);
            blend = drawn ? ArmsBodies.SEEN_DRAW : 0F;
        }
        FpSwings.Clip clip = FpSwings.clip(st, m);
        if (clip == null || clip.size() == 0 || ArmsHands.preview == null && t > (clip.size() - 1) * FpSwings.dt()) {
            m = null;
            if (!self) b.move = null;
        }
        Archetype.MoveDef def = m == null ? null : inHand.move(m);
        boolean guard = p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND && Arms.guards(p.getUseItem());
        if (!self && drawn && (guard || now - b.start > SEEN_HELD)) { // the server tells of a draw, not of one let go for something else
            b.move = m = null;
            b.charging = false;
        }
        Kind kind = m == null ? Kind.NONE : drawn ? Kind.DRAWN : Kind.MOVE;
        // a guard raised as a blow runs out takes over from it, as it does in the hands
        if (guard && (m == null || def != null && kind == Kind.MOVE && t > def.activeEnd())) kind = Kind.GUARD;
        if (kind == Kind.NONE && b.cutting && same(b.style, inHand)) kind = Kind.CUT;
        if (kind != Kind.MOVE && kind != Kind.DRAWN) {
            source = 0L;
            blend = 0F; // the launch was the move's
        }

        // ---- where that puts each hand (authored right-handed)
        ItemStack twin = ArmsOffHand.twinOf(p);
        boolean pair = !twin.isEmpty();
        if (!FpSwings.stance(st, ours, REST_D, REST_Q)) {
            REST_D.zero();
            REST_Q.identity();
        }
        if (!pair || !FpSwings.offStance(st, OFF_REST_D, OFF_REST_Q)) {
            OFF_REST_D.set(REST_D);
            OFF_REST_Q.set(REST_Q);
        }
        boolean mainMoves = false, offMoves = false;
        float roll = 0F;
        switch (kind) {
            case MOVE, DRAWN -> {
                FpSwings.Hand hand = FpSwings.hand(st, m);
                FpSwings.sample(st, m, t, ours, VD, QA);
                boolean idle = !drawn && FpSwings.idle(st, m, t, ours, A, QB);
                mainMoves = hand != FpSwings.Hand.OFF;
                offMoves = hand == FpSwings.Hand.OFF || hand == FpSwings.Hand.BOTH && !idle;
                D.set(mainMoves ? VD : idle ? A : REST_D);
                Q.set(mainMoves ? QA : idle ? QB : REST_Q);
                OD.set(offMoves ? VD : idle ? A : OFF_REST_D);
                OQ.set(offMoves ? QA : idle ? QB : OFF_REST_Q);
                if (mainMoves) roll = FpSwings.turn(st, m, t);
            }
            case GUARD -> {
                int inv = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
                ArmsHands.guardMove(st, ours, 1F, 0F, inv, D, Q, false);
                if (pair) ArmsHands.guardMove(st, ours, 1F, 0F, inv, OD, OQ, true);
            }
            case CUT -> {
                boolean has = self && ArmsChop.pose(st, ours, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), D, Q)
                        || FpSwings.cut(st, b.axe, (float) (now - b.cutFrom), ours, D, Q);
                if (!has) {
                    D.set(REST_D);
                    Q.set(REST_Q);
                }
                OD.set(OFF_REST_D);
                OQ.set(OFF_REST_Q);
            }
            case NONE -> {
                D.set(REST_D);
                Q.set(REST_Q);
                OD.set(OFF_REST_D);
                OQ.set(OFF_REST_Q);
            }
        }

        // ---- a change of source: each hand carried from where it was into the new one
        if (kind != b.kind || kind != Kind.GUARD && m != b.shown || source != b.source) {
            if (kind == Kind.NONE) b.restFrom = now;
            else b.quick = false;
            if (blend <= 0F) {
                blend = switch (kind) {
                    case GUARD -> GUARD_BLEND;
                    case CUT -> CUT_BLEND;
                    case NONE -> REST_BLEND;
                    default -> def == null ? REST_BLEND : Mth.clamp(def.windup() * 0.8F, 1F, 2.5F);
                };
            }
            b.kind = kind;
            b.shown = m;
            b.source = source;
            b.rise = blend;
            if (b.weight <= 0F) { // from vanilla's hold: the weight carries it in
                b.main.reset();
                b.off.reset();
                b.roll.reset();
                b.pose.reset();
            } else {
                if (kind == Kind.MOVE) motion(st, m, t, ours, mainMoves ? D : OD, mainMoves ? Q : OQ, rate);
                else {
                    VD.zero();
                    VW.zero();
                }
                b.main.begin(now, D, Q, mainMoves ? VD : ZERO, mainMoves ? VW : ZERO, blend);
                b.off.begin(now, OD, OQ, offMoves ? VD : ZERO, offMoves ? VW : ZERO, blend);
                ROLL_V.set(kind == Kind.MOVE && mainMoves ? (FpSwings.turn(st, m, t + 0.1F) - roll) * rate / 0.1F : 0F, 0F, 0F);
                b.roll.begin(now, ROLL.set(roll, 0F, 0F), ROLL_V, blend);
            }
        }
        b.main.apply(now, D, Q);
        b.off.apply(now, OD, OQ);
        b.roll.apply(now, ROLL.set(roll, 0F, 0F));
        if (kind != Kind.NONE) b.weight = Math.min(1F, b.weight + (b.weight <= 0F && ticks <= 0F ? 0.05F : ticks / Math.max(1F, b.rise)));
        else if (b.quick) b.weight -= ticks / QUICK;
        else if (now - b.restFrom > LINGER) b.weight -= ticks / LOWER;
        if (b.weight <= 0F) return lowered(b);
        float j = jolt(b, now);
        if (j != 0F) {
            D.add(0F, JOLT_Y * j, (b.toward ? -JOLT_Z : JOLT_Z) * j);
            QA.rotationX(JOLT_TIP * j).mul(Q, Q);
            if (pair) {
                OD.add(0F, JOLT_Y * j, (b.toward ? -JOLT_Z : JOLT_Z) * j);
                QA.rotationX(JOLT_TIP * j).mul(OQ, OQ);
            }
        }

        // ---- onto the body
        int main = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        boolean offEmpty = p.getOffhandItem().isEmpty();
        Weapon w = weapon(stack, st, ours);
        hand(b.arm(main < 0), w, main, ours, ArmsHands.worn(inHand), D, Q);
        hand(b.arm(main > 0), pair ? weapon(twin, st, ours) : null, -main, ours, ArmsHands.worn(inHand), OD, OQ);
        ThirdPose body = b.pose;
        body.twoHanded = b.twoHanded = !pair && offEmpty && !Float.isNaN(w.second());
        if (body.twoHanded) {
            body.second = w.second();
            boolean slides = w.haft();
            body.slideFrom = slides ? w.second() > 0F ? SECOND_NEAR : -SECOND_FAR : w.second();
            body.slideTo = slides ? w.second() > 0F ? SECOND_FAR : -SECOND_NEAR : w.second();
        }
        b.freeOff = !pair && offEmpty;
        float flat = state instanceof HumanoidRenderState h ? h.isFallFlying ? 1F : h.swimAmount : 0F;
        float pitch = Mth.lerp(flat, Mth.clamp(state.xRot * Mth.DEG_TO_RAD * PITCH, -MOST_PITCH, MOST_PITCH), FLAT);
        float yaw = flat > 0F ? 0F : Mth.clamp(state.yRot * Mth.DEG_TO_RAD, -MOST_YAW, MOST_YAW);
        body.solve(main, BENT, yaw, pitch, ticks);
        // a one-faced head turned about its own length, after everything that holds it
        if (ROLL.x != 0F && w.faced()) b.arm(main < 0).item.mul(QA.fromAxisAngleRad(ThirdPose.AXIS, Mth.PI * ROLL.x));
        // standing still it steps into the blow with the foot of the shoulder that leads; walking keeps its own stride
        boolean stands = !(state instanceof HumanoidRenderState h && h.isPassenger) && flat <= 0F;
        b.legs = stands ? Mth.clamp(body.chest - yaw, -0.75F, 0.75F) * 0.4F * (1F - Math.min(1F, state.walkAnimationSpeed * 3F)) : 0F;
        return true;
    }

    private static boolean lowered(Body b) {
        b.weight = 0F;
        b.main.reset();
        b.off.reset();
        b.roll.reset();
        b.pose.reset();
        return false;
    }

    private static float jolt(Body b, double now) {
        float t = (float) (now - b.joltAt);
        if (b.kind != Kind.GUARD || t < 0F || t >= JOLT_TICKS) return 0F;
        return (float) Math.exp(-t / 2.2F) * Mth.cos(t * 1.25F) * (1F - t / JOLT_TICKS);
    }

    /** A move's own motion at {@code t} into VD (blocks a tick) and VW (radians a tick about an axis), as ArmsHands.sourceMotion. */
    private static void motion(FpSwings.Style st, Archetype.Move m, float t, boolean ours, Vector3f d, Quaternionf q, float rate) {
        float h = 0.1F;
        FpSwings.sample(st, m, t + h, ours, VD, QA);
        VD.sub(d).mul(rate / h);
        QA.mul(q.conjugate(QB), QA);
        if (QA.w < 0F) QA.set(-QA.x, -QA.y, -QA.z, -QA.w);
        float s = (float) Math.sqrt(Math.max(0F, 1F - QA.w * QA.w));
        if (s > 1e-6F) VW.set(QA.x / s, QA.y / s, QA.z / s).mul(2F * (float) Math.acos(Math.min(1F, QA.w)) * rate / h);
        else VW.zero();
    }

    /** One hand's place in the view, mirrored for a left one, as first person draws it. */
    private static void hand(ThirdPose.Arm a, @Nullable Weapon w, int side, boolean ours, boolean worn, Vector3f d, Quaternionf q) {
        a.hold = w == null ? null : side > 0 ? w.right() : w.left();
        a.worn = worn;
        a.placed = ours;
        a.at.set(side * (HX + d.x), HY + d.y, HZ + d.z);
        if (side > 0) a.turn.set(q);
        else a.turn.set(q.x, -q.y, -q.z, q.w);
    }

    // ---- the library asks (PlayerClips.Live) -----------------------------------------------------------------------------

    @Override
    public boolean active(int entityId) {
        if (BODIES.isEmpty()) return false;
        Body b = BODIES.get(entityId);
        return b != null && b.weight > 0F;
    }

    /** A slide, a ledge, a power's cast: it takes the arms from a fight that is over at once. */
    @Override
    public void taken(int entityId) {
        Body b = BODIES.get(entityId);
        if (b != null && b.kind == Kind.NONE) b.quick = true;
    }

    private static final Quaternionf BASE = new Quaternionf();

    @Override
    public float bone(int entityId, String bone, Vector3f position, Vector3f rotation, float bend) {
        Body b = BODIES.get(entityId);
        if (b == null || b.weight <= 0F) return bend;
        float w = b.eased();
        switch (bone) {
            case "right_arm" -> {
                return arm(b, false, w, position, rotation, bend);
            }
            case "left_arm" -> {
                return arm(b, true, w, position, rotation, bend);
            }
            case "torso" -> rotation.y = Mth.lerp(w, rotation.y, b.pose.chest);
            case "right_leg" -> rotation.x += b.legs * w;
            case "left_leg" -> rotation.x -= b.legs * w;
            case "right_item" -> item(b, false, w, position, rotation);
            case "left_item" -> item(b, true, w, position, rotation);
            default -> { }
        }
        return bend;
    }

    private static float arm(Body b, boolean left, float w, Vector3f position, Vector3f rotation, float bend) {
        ThirdPose.Arm a = b.arm(left);
        if (!a.posed) return bend;
        if (a.hold == null && !b.twoHanded) {
            // its own shoulder still goes round with the chest; an off hand that holds something else stays as vanilla has it
            float s = left ? 5F : -5F;
            position.x = Mth.lerp(w, position.x, a.shoulder.x - s);
            position.z = Mth.lerp(w, position.z, a.shoulder.z);
            if (!b.freeOff) return bend;
            w *= FREE;
        } else {
            position.x = Mth.lerp(w, position.x, a.shoulder.x - (left ? 5F : -5F));
            position.z = Mth.lerp(w, position.z, a.shoulder.z);
        }
        BASE.rotationZYX(rotation.z, rotation.y, rotation.x).slerp(a.arm, w).getEulerAnglesZYX(rotation);
        return Mth.lerp(w, bend, a.bend);
    }

    /** The held item: a clip's own turn of it fades, and one only vanilla draws takes the weapon's turn here. */
    private static void item(Body b, boolean left, float w, Vector3f position, Vector3f rotation) {
        ThirdPose.Arm a = b.arm(left);
        if (!a.posed || a.hold == null) return;
        position.mul(1F - w);
        rotation.mul(1F - w);
        if (a.placed || a.worn) return;
        BASE.identity().slerp(a.item, w).getEulerAnglesZYX(A);
        rotation.sub(A.x, A.z, A.y); // the library turns the item about Z by -y, Y by -z and X by -x
    }

    // ---- the weapon's own renderer ---------------------------------------------------------------------------------------

    /** The arm whose item is being resolved (0 none, 1 right, 2 left) and whose it is: read by WeaponRenderer. */
    static int marking, markedHolder = -1;

    /** The hands' items again, marked with their arm, so their renderer sets them in the fist. */
    private static void mark(Player p, ArmedEntityRenderState armed) {
        var resolver = Minecraft.getInstance().getItemModelResolver();
        markedHolder = p.getId();
        try {
            marking = 1;
            if (!armed.rightHandItemStack.isEmpty()) {
                resolver.updateForLiving(armed.rightHandItemState, armed.rightHandItemStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, p);
            }
            marking = 2;
            if (!armed.leftHandItemStack.isEmpty()) {
                resolver.updateForLiving(armed.leftHandItemState, armed.leftHandItemStack, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, p);
            }
        } finally {
            marking = 0;
            markedHolder = -1;
        }
    }

    private static final Quaternionf TURN = new Quaternionf();
    private static final Vector3f SEAT = new Vector3f();

    /** Sets a marked weapon (in item space) in its holder's fist, turned as first person's; false (nothing pushed) when no fight holds it. */
    static boolean place(int holder, boolean left, PoseStack ps) {
        Body b = BODIES.get(holder);
        if (b == null || b.weight <= 0F) return false;
        ThirdPose.Arm a = b.arm(left);
        if (!a.posed || a.hold == null || !a.placed || a.worn) return false;
        float w = b.eased();
        Vector3f g = a.hold.grip();
        a.seat(SEAT).mul(w);
        TURN.identity().slerp(a.item, w);
        ps.pushPose();
        ps.translate(SEAT.x, SEAT.y, SEAT.z);
        ps.rotateAround(TURN, g.x, g.y, g.z);
        return true;
    }

    /** A vanilla blade's ribbon (BladeTraceLayer): the forearm's bend on this arm now (radians; 0 with no elbows drawn). */
    static float bend(int holder, boolean left) {
        Body b = BENT ? BODIES.get(holder) : null;
        return b == null || b.weight <= 0F || !b.arm(left).posed ? 0F : b.arm(left).bend * b.eased();
    }

    /** And the item's turn before its display; false when it has none. */
    static boolean turned(int holder, boolean left, Quaternionf out) {
        Body b = BODIES.get(holder);
        if (b == null || b.weight <= 0F) return false;
        ThirdPose.Arm a = b.arm(left);
        if (!a.posed || a.hold == null || a.placed || a.worn) return false;
        out.identity().slerp(a.item, b.eased());
        return true;
    }

    // ---- how each weapon is held -----------------------------------------------------------------------------------------

    /**
     * A weapon in either arm; where a two-handed one's off hand closes along it from the fist (pixels, NaN: one hand) and
     * whether it may run along it there (a haft); and whether its head has one face (FpSwings.faced3).
     */
    private record Weapon(ThirdPose.Hold right, ThirdPose.Hold left, float second, boolean haft, boolean faced) {}

    private static final Map<Identifier, Weapon> WEAPONS = new HashMap<>();
    private static final float SECOND_NEAR = 3.6F, SECOND_FAR = 9F;
    private static final String MAUL = "maul";

    private static Weapon weapon(ItemStack stack, FpSwings.Style st, boolean ours) {
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        if (model == null) model = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Weapon w = WEAPONS.get(model);
        if (w == null) WEAPONS.put(model, w = read(model, st, ours, stack));
        return w;
    }

    private static Weapon read(Identifier model, FpSwings.Style st, boolean ours, ItemStack stack) {
        String mesh = model.getPath();
        WeaponMesh shape = null;
        if (ours) {
            if (WeaponMeshes.get(mesh + "_blade") != null) mesh += "_blade"; // the Shieldblade's sword: its shield is the other hand's
            shape = WeaponMeshes.get(mesh);
        }
        Vector3f at = ours ? FpSwings.grip3(mesh) : null;
        boolean haft = at != null;
        Vector3f grip = haft ? new Vector3f(at) : new Vector3f(ThirdPose.GRIP);
        float[] points = ThirdPose.shape(shape == null ? null : shape.pos());
        JsonObject shown = display(model);
        ThirdPose.Hold right = new ThirdPose.Hold(display(shown, "firstperson", false), display(shown, "thirdperson", false), grip, points);
        ThirdPose.Hold left = new ThirdPose.Hold(display(shown, "firstperson", true), display(shown, "thirdperson", true), grip, points);
        float second = Float.NaN;
        Vector3f off = ours ? st.offHand() : st.vanillaOffHand();
        if (off != null) { // from the hand's space to the item's (both as a right hand's), along the weapon from the fist
            ThirdPose.Display f = right.first();
            Vector3f v = f.turn().transformInverse(new Vector3f(off).sub(f.move())).div(f.size()).add(0.5F, 0.5F, 0.5F).sub(grip);
            second = v.dot(ThirdPose.AXIS) * right.third().size() * 16F;
            second = Math.copySign(Mth.clamp(Math.abs(second), SECOND_NEAR, SECOND_FAR), second);
        }
        Archetypes.Loaded style = Arms.styleOf(stack);
        return new Weapon(right, left, second, haft && style != null && !MAUL.equals(style.id()), ours && FpSwings.faced3(mesh));
    }

    /** An item's model's displays in the hands: its {@code _in_hand} model's where it has one, else its own or its parents'. */
    private static @Nullable JsonObject display(Identifier model) {
        JsonObject o = json(model.withPath("models/item/" + model.getPath() + "_in_hand.json"));
        if (o == null) o = json(model.withPath("models/item/" + model.getPath() + ".json"));
        for (int i = 0; i < 8 && o != null; i++) {
            if (o.has("display") && o.getAsJsonObject("display").has("thirdperson_righthand")) return o.getAsJsonObject("display");
            Identifier parent = o.has("parent") ? Identifier.tryParse(o.get("parent").getAsString()) : null;
            o = parent == null ? null : json(parent.withPath("models/" + parent.getPath() + ".json"));
        }
        return null;
    }

    private static @Nullable JsonObject json(Identifier file) {
        var res = Minecraft.getInstance().getResourceManager().getResource(file);
        if (res.isEmpty()) return null;
        try (Reader r = res.get().openAsReader()) {
            return JsonParser.parseReader(r).getAsJsonObject();
        } catch (java.io.IOException | RuntimeException e) {
            Awaken.LOG.warn("[arms] {} did not read: {}", file, e.getMessage());
            return null;
        }
    }

    // item/handheld.json, for an item whose model says nothing of the hands
    private static final float[] FIRST = {0, -90, 25, 1.13F, 3.2F, 1.13F, 0.68F}, THIRD = {0, -90, 55, 0, 4, 0.5F, 0.85F};

    private static ThirdPose.Display display(@Nullable JsonObject shown, String view, boolean left) {
        float[] v = ("firstperson".equals(view) ? FIRST : THIRD).clone();
        JsonObject o = shown == null ? null : shown.getAsJsonObject(view + (left && shown.has(view + "_lefthand") ? "_lefthand" : "_righthand"));
        if (o != null) {
            numbers(o, "rotation", v, 0, 0F);
            numbers(o, "translation", v, 3, 0F);
            v[6] = o.has("scale") ? o.getAsJsonArray("scale").get(0).getAsFloat() : 1F;
        } else if (left) { // handheld's own left is written turned, and turned back (below)
            v[1] = -v[1];
            v[2] = -v[2];
        }
        int s = left ? -1 : 1; // ItemTransform.apply's left hand
        return new ThirdPose.Display(new Quaternionf().rotationXYZ(v[0] * Mth.DEG_TO_RAD, s * v[1] * Mth.DEG_TO_RAD, s * v[2] * Mth.DEG_TO_RAD),
                new Vector3f(s * v[3] / 16F, v[4] / 16F, v[5] / 16F), v[6]);
    }

    private static void numbers(JsonObject o, String key, float[] to, int at, float none) {
        JsonArray a = o.has(key) ? o.getAsJsonArray(key) : null;
        for (int i = 0; i < 3; i++) to[at + i] = a == null ? none : a.get(i).getAsFloat();
    }
}
