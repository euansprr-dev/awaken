package dev.awaken.arms;

import dev.awaken.arms.net.ArmsPayloads;
import dev.awaken.core.AwakenNet;
import dev.awaken.core.api.Bodies;
import dev.awaken.core.api.CreatureTag;
import dev.awaken.core.api.GearCurve;
import dev.awaken.core.api.GearLive;
import dev.awaken.core.api.MobRole;
import dev.awaken.core.api.Strikes;
import dev.awaken.powers.WaveSurface;
import dev.awaken.progression.Progression;
import dev.awaken.signal.Signal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * What a weapon's rank does besides hitting harder (SPEC §74.7): from D up each rank adds one thing every weapon of it does,
 * whatever its style, and a higher rank keeps the earlier ones. They answer where you stand and what you hit, never a timing.
 * None of them touches a Lord, a Proving or a duel, so those fights stay as they were tuned, and none of them sets another
 * off: what a gift strikes is struck by plain damage, not by a move.
 */
public final class RankGifts {
    private RankGifts() {}

    public enum Gift {
        THROW(1, "Throw", "The last blow of a chain throws a monster back. Whatever it hits is hurt too."),
        REACH(2, "Reach", "The last blow of a chain runs on four blocks along the ground and cuts what stands there."),
        HANGING(3, "Hanging cut", "That cut stays there for a moment and cuts the next three monsters that walk into it."),
        FOLLOW(4, "Follow-through", "When a blow kills, the damage left over goes into the nearest monster."),
        JUDGEMENT(5, "Judgement", "The last blow of a chain ends any ordinary monster of a lower rank.");

        /** The weapon rank that has it (1 D to 5 S), its name, and what it does, as the tooltip and the first few times say it. */
        public final int rank;
        public final String title, words;

        Gift(int rank, String title, String words) {
            this.rank = rank;
            this.title = title;
            this.words = words;
        }
    }

    static final float THROW_SHARE = 0.25F, CUT_SHARE = 0.4F;
    static final int CUT_BLOCKS = 4, CUT_TICKS = 30, CUT_BODIES = 3, MAX_BODIES = 8;
    static final double FOLLOW_RANGE = 4;
    private static final double THROW_SPEED = 1.05, THROW_LIFT = 0.3, THROW_LOOK = 7, CUT_HALF = 0.9;
    private static final float THROW_TURN = 22F;
    private static final int THROW_TICKS = 16, TOLD = 3, STAGGER = 8;

    /** The rank of the weapon's gifts, 0 for none: ours only, and none with the curve off. */
    public static int rank(ItemStack stack) {
        return GearCurve.on() && stack.getItem() instanceof GearLive.Ranked r && r.damage(stack) > 0 ? r.rank(stack) : 0;
    }

    /** What a weapon of this rank does, the highest last (the tooltip names the newest). */
    public static @Nullable Gift newest(int rank) {
        return rank <= 0 ? null : Gift.values()[Math.min(rank, Gift.values().length) - 1];
    }

    /** A gift may strike it: something hostile that isn't a Lord, a Proving's or a duel's body. */
    static boolean works(ServerPlayer p, LivingEntity t) {
        return t != p && t.isAlive() && ArmsServer.foe(p, t) && !Bodies.big(t) && !Strikes.duelist(t);
    }

    /** An ordinary monster: no elite either. */
    static boolean ordinary(LivingEntity t) {
        return !CreatureTag.of(t).elite() && MobRole.of(t).role() != MobRole.Role.ELITE;
    }

    // ---- a blow landed ------------------------------------------------------------------------------------------------

    /**
     * A move's blow has landed on {@code t}. {@code power} is the blow before armour, {@code left} what a killing blow had
     * over the health it met (0 otherwise), and {@code dx, dz} the way it pushed.
     */
    static void landed(ServerPlayer p, ArmsState s, Archetype.MoveDef def, LivingEntity t, boolean kill, float power, float left, double dx, double dz) {
        int rank = rank(p.getMainHandItem());
        if (rank == 0) return;
        if (kill && left >= 1F && rank >= Gift.FOLLOW.rank && !Bodies.big(t)) follow(p, t, left);
        if (!def.finisher() || Bodies.big(t) || Strikes.duelist(t) || !kill && !works(p, t)) return;
        if (!kill && rank >= Gift.JUDGEMENT.rank && ordinary(t) && GearCurve.rankAt(Bodies.level(t)) < rank) {
            kill = judge(p, t);
        }
        if (ordinary(t)) toss(p, s, t, power, dx, dz);
        else if (!kill && t.onGround()) Strikes.stagger(t, STAGGER);
    }

    /** Plain damage from a gift: it always lands whole, and is the player's kill. */
    private static boolean strike(ServerPlayer p, LivingEntity t, float damage) {
        t.damageCooldownTime = 0;
        return t.hurtServer(p.level(), p.damageSources().playerAttack(p), Math.max(1F, damage));
    }

    private static void follow(ServerPlayer p, LivingEntity dead, float left) {
        Vec3 from = dead.getBoundingBox().getCenter();
        LivingEntity next = null;
        double best = FOLLOW_RANGE * FOLLOW_RANGE;
        for (LivingEntity t : p.level().getEntitiesOfClass(LivingEntity.class, dead.getBoundingBox().inflate(FOLLOW_RANGE), t -> t != dead && works(p, t))) {
            double d = t.getBoundingBox().distanceToSqr(from);
            if (d < best && ArmsWalls.sees(p.level(), from, t.getBoundingBox())) {
                best = d;
                next = t;
            }
        }
        if (next == null) return;
        Vec3 to = next.getBoundingBox().getCenter();
        show(p, Gift.FOLLOW, next.getId(), from, to.subtract(from));
        strike(p, next, left);
        ArmsSounds.play(p.level(), null, to.x, to.y, to.z, ArmsSounds.GIFT_FOLLOW.get(), 0.8F, 1F);
        tell(p, Gift.FOLLOW);
    }

    private static boolean judge(ServerPlayer p, LivingEntity t) {
        Vec3 at = t.getBoundingBox().getCenter();
        float was = t.getHealth();
        // a hair left and one more blow, so its death is a death like any other and no silly number is shown for it
        t.setHealth(Math.min(was, 0.5F));
        strike(p, t, 20F);
        if (!t.isDeadOrDying()) {
            t.setHealth(was); // something about it refuses to die that way: it keeps what it had
            return false;
        }
        show(p, Gift.JUDGEMENT, t.getId(), at, new Vec3(0, t.getBbHeight(), 0));
        ArmsSounds.play(p.level(), null, at.x, at.y, at.z, ArmsSounds.GIFT_JUDGEMENT.get(), 1F, 1F);
        tell(p, Gift.JUDGEMENT);
        return true;
    }

    // ---- Throw --------------------------------------------------------------------------------------------------------

    /** A body in the air, thrown by {@code by} in the move {@code seq}. */
    private static final class Flight {
        final ServerPlayer by;
        final LivingEntity body;
        final int seq;
        final float damage;
        final int[] struck = new int[3];
        int count, age;

        Flight(ServerPlayer by, LivingEntity body, int seq, float damage) {
            this.by = by;
            this.body = body;
            this.seq = seq;
            this.damage = damage;
        }
    }

    private static final List<Flight> FLIGHTS = new ArrayList<>();

    private static void toss(ServerPlayer p, ArmsState s, LivingEntity t, float power, double dx, double dz) {
        double hold = 1 - t.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        if (hold < 0.2 || FLIGHTS.size() >= MAX_BODIES * 4) return;
        // toward whoever stands nearly behind it: the throw you lined up goes where you lined it up
        double best = THROW_TURN * Mth.DEG_TO_RAD, way = Mth.atan2(dz, dx), turn = 0;
        for (LivingEntity o : p.level().getEntitiesOfClass(LivingEntity.class, t.getBoundingBox().inflate(THROW_LOOK, 1.5, THROW_LOOK), o -> o != t && works(p, o) && !s.hasHit(o.getId()))) {
            double off = Mth.wrapDegrees((float) ((Mth.atan2(o.getZ() - t.getZ(), o.getX() - t.getX()) - way) * Mth.RAD_TO_DEG)) * Mth.DEG_TO_RAD;
            if (Math.abs(off) < best) {
                best = Math.abs(off);
                turn = off;
            }
        }
        double vx = Math.cos(way + turn), vz = Math.sin(way + turn);
        t.setDeltaMovement(vx * THROW_SPEED * hold, THROW_LIFT, vz * THROW_SPEED * hold);
        t.setOnGround(false);
        t.needsSync = true;
        FLIGHTS.add(new Flight(p, t, s.moveSeq, power * THROW_SHARE));
        Vec3 at = t.getBoundingBox().getCenter();
        show(p, Gift.THROW, t.getId(), at, new Vec3(vx, 0.25, vz));
        ArmsSounds.play(p.level(), null, at.x, at.y, at.z, ArmsSounds.GIFT_THROW.get(), 0.9F, 1F);
        tell(p, Gift.THROW);
    }

    /** True when the flight is over. */
    private static boolean fly(Flight f) {
        LivingEntity b = f.body;
        if (b.isRemoved() || f.by.isRemoved() || b.level() != f.by.level() || ++f.age > THROW_TICKS || f.age > 3 && b.onGround()) return true;
        for (LivingEntity o : f.by.level().getEntitiesOfClass(LivingEntity.class, b.getBoundingBox().inflate(0.35), o -> o != b && works(f.by, o))) {
            if (thrownWith(f, o) || struck(f, o.getId())) continue;
            f.struck[f.count++] = o.getId();
            Vec3 v = b.getDeltaMovement(), at = o.getBoundingBox().getCenter();
            strike(f.by, o, f.damage);
            o.push(v.x * 0.5, 0.12, v.z * 0.5);
            o.needsSync = true;
            show(f.by, Gift.THROW, -1, at, new Vec3(v.x, 0, v.z));
            ArmsSounds.play(f.by.level(), null, at.x, at.y, at.z, ArmsSounds.GIFT_THROWN.get(), 0.9F, 1F);
            if (f.count >= f.struck.length) return true;
        }
        return false;
    }

    /** Bodies one blow threw together never hurt each other. */
    private static boolean thrownWith(Flight f, LivingEntity o) {
        for (Flight g : FLIGHTS) if (g.body == o && g.by == f.by && g.seq == f.seq) return true;
        return false;
    }

    private static boolean struck(Flight f, int id) {
        for (int i = 0; i < f.count; i++) if (f.struck[i] == id) return true;
        return false;
    }

    // ---- Reach, and the cut that hangs --------------------------------------------------------------------------------

    /** A cut along the ground: where it runs, how far it has run, and how long it stays. */
    private static final class Cut {
        final ServerPlayer by;
        final ServerLevel level;
        final Vec3[] at;
        final float damage;
        final boolean hangs;
        final int[] spared = new int[32];
        int known, age, hits, walked;

        Cut(ServerPlayer by, Vec3[] at, float damage, boolean hangs) {
            this.by = by;
            this.level = by.level();
            this.at = at;
            this.damage = damage;
            this.hangs = hangs;
        }

        boolean knows(int id) {
            for (int i = 0; i < known; i++) if (spared[i] == id) return true;
            return false;
        }

        void know(int id) {
            if (known < spared.length) spared[known++] = id;
        }
    }

    private static final List<Cut> CUTS = new ArrayList<>();

    /** A chain's last blow has passed: from C up it runs on along the ground from where the blade ended. */
    static void swung(ServerPlayer p, ArmsState s, Archetype.MoveDef def) {
        int rank = rank(p.getMainHandItem());
        if (rank < Gift.REACH.rank || !def.finisher() || CUTS.size() >= 64) return;
        float yaw = p.getYRot() * Mth.DEG_TO_RAD;
        double dx = -Mth.sin(yaw), dz = Mth.cos(yaw);
        int ground = WaveSurface.start(p.level(), p.getX(), p.getY(), p.getZ());
        if (ground == WaveSurface.NONE || p.getY() - ground > 3) return; // high in a jump: no ground to run along
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        List<Vec3> at = new ArrayList<>();
        int y = ground;
        // walked from the feet, so a wall between you and where the blade ends stops it
        int from = Math.max(2, Math.round(def.reach() * 2) - 1); // half blocks
        for (int k = 1; k <= from + CUT_BLOCKS * 2; k++) {
            double d = k * 0.5;
            int top = WaveSurface.top(p.level(), m, Mth.floor(p.getX() + dx * d), y, Mth.floor(p.getZ() + dz * d), 1, 2);
            if (top == WaveSurface.NONE) break;
            y = top;
            if (k >= from && (k - from) % 2 == 0) at.add(new Vec3(p.getX() + dx * d, y + 1, p.getZ() + dz * d));
        }
        if (at.size() < 2) return;
        float power = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) * ArmsRules.motion(def, s.cadence, s.perfectHeavy);
        boolean hangs = rank >= Gift.HANGING.rank;
        Cut c = new Cut(p, at.toArray(Vec3[]::new), power * CUT_SHARE, hangs);
        for (int i = 0; i < s.hitCount && i < s.hit.length; i++) c.know(s.hit[i]); // the blade itself had those
        CUTS.add(c);
        Vec3 a = c.at[0], b = c.at[c.at.length - 1];
        show(p, hangs ? Gift.HANGING : Gift.REACH, p.getId(), a, b.subtract(a));
        ArmsSounds.play(p.level(), null, a.x, a.y, a.z, ArmsSounds.GIFT_REACH.get(), 0.7F, 1F);
    }

    /** True when the cut is gone. It runs a block a tick; one that hangs then waits for whoever walks in. */
    private static boolean run(Cut c) {
        if (c.by.isRemoved() || c.by.level() != c.level) return true;
        int legs = c.at.length - 1, leg = c.age++;
        boolean running = leg < legs;
        if (!running && (!c.hangs || leg >= CUT_TICKS || c.walked >= CUT_BODIES)) return true;
        for (int i = running ? leg : 0; i < (running ? leg + 1 : legs); i++) {
            Vec3 a = c.at[i], b = c.at[i + 1];
            AABB box = new AABB(a, b).inflate(CUT_HALF, 0, CUT_HALF).expandTowards(0, 1.8, 0).expandTowards(0, -0.3, 0);
            for (LivingEntity t : c.level.getEntitiesOfClass(LivingEntity.class, box, t -> works(c.by, t) && !c.knows(t.getId()))) {
                if (off(a, b, t) > CUT_HALF + t.getBbWidth() * 0.5) continue;
                if (running ? c.hits >= MAX_BODIES : c.walked >= CUT_BODIES) return !c.hangs || !running;
                c.know(t.getId());
                if (running) c.hits++;
                else c.walked++;
                Vec3 at = t.getBoundingBox().getCenter();
                strike(c.by, t, c.damage);
                show(c.by, Gift.REACH, t.getId(), at, Vec3.ZERO);
                ArmsSounds.play(c.level, null, at.x, at.y, at.z, ArmsSounds.GIFT_CUT.get(), 0.8F, 1F);
                tell(c.by, running ? Gift.REACH : Gift.HANGING);
            }
        }
        return false;
    }

    /** How far a body's middle stands from the line a..b, on the flat. */
    private static double off(Vec3 a, Vec3 b, LivingEntity t) {
        double lx = b.x - a.x, lz = b.z - a.z, n = lx * lx + lz * lz;
        double k = n < 1e-6 ? 0 : Mth.clamp(((t.getX() - a.x) * lx + (t.getZ() - a.z) * lz) / n, 0, 1);
        double x = t.getX() - a.x - lx * k, z = t.getZ() - a.z - lz * k;
        return Math.sqrt(x * x + z * z);
    }

    // ---- the rest -----------------------------------------------------------------------------------------------------

    static void tick() {
        for (Iterator<Flight> it = FLIGHTS.iterator(); it.hasNext(); ) if (fly(it.next())) it.remove();
        for (Iterator<Cut> it = CUTS.iterator(); it.hasNext(); ) if (run(it.next())) it.remove();
    }

    static void clear() {
        FLIGHTS.clear();
        CUTS.clear();
    }

    /** Its name and what it did, the first few times it does something; then its look and sound carry it. */
    private static void tell(ServerPlayer p, Gift g) {
        String key = "awaken:taught/gift_" + g.name().toLowerCase(java.util.Locale.ROOT);
        if (Progression.profile(p).counter(key) >= TOLD) return;
        ArmsState s = ArmsServer.state(p);
        long now = p.level().getGameTime();
        if (now - s.giftToldAt < 60) return;
        s.giftToldAt = now;
        Progression.count(p, key, 1);
        Signal.toast(p, Component.literal(g.title).withColor(0xE2B450).append(Component.literal(" · " + g.words).withColor(0xC8C2B0)));
    }

    private static void show(ServerPlayer p, Gift g, int entity, Vec3 at, Vec3 d) {
        ArmsData.Weapon w = ArmsItems.of(p.getMainHandItem().getItem());
        ArmsPayloads.Gift msg = new ArmsPayloads.Gift(g.ordinal(), entity, at.toVector3f(), d.toVector3f(), w == null ? 0xF0F6FF : w.trail());
        for (ServerPlayer o : p.level().players()) if (o.distanceToSqr(at) < 48 * 48) AwakenNet.send(o, msg);
    }
}
