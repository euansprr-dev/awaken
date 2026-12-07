package dev.awaken.arms.client;

import dev.awaken.arms.Archetype;
import dev.awaken.arms.Archetypes;
import dev.awaken.arms.Arms;
import dev.awaken.arms.ArmsClips;
import dev.awaken.core.api.PlayerClips;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * Fighters' bodies in third person (SPEC §25), for players with the Player Animation Library (optional), on the fighter's
 * own prediction and on everyone else's word: each move, the heavy's draw, the guard and the chop as first person has them
 * ({@link ArmsThird}), and the dodge's clip by its way. The other clips ({@link ArmsClips}) are for a style with no
 * first-person keys. Without the library {@link PlayerClips} plays
 * nothing and the fighter keeps vanilla's arm swing.
 */
final class ArmsBodies {
    private ArmsBodies() {}

    /** The looped clip a player is holding (guard or charge), so each starts once and settles once. */
    private static final Map<Integer, String> HELD = new HashMap<>();

    static void move(Entity e, Archetypes.Loaded style, Archetype.Move move) {
        String clip = ArmsClips.of(style.def().id(), move);
        if (clip == null) return;
        ArmsChop.moved(e.getId());
        if (ArmsThird.move(e, style, move)) {
            unhold(e);
            if (e == Minecraft.getInstance().player) ArmsFilm.event("body " + move.key);
            return;
        }
        HELD.remove(e.getId());
        boolean played = PlayerClips.play(e.getId(), clip, 1);
        if (e == net.minecraft.client.Minecraft.getInstance().player) ArmsFilm.event("clip " + clip + (played ? "" : " (none)"));
    }

    /** Ticks another fighter's body takes into the held draw once the server says it charges (its word comes at the mark). */
    static final int SEEN_DRAW = 5;

    /** The body into the heavy's held draw, over {@code fade} ticks. */
    static void charge(Entity e, int fade) {
        Archetypes.Loaded style = e instanceof LivingEntity l ? Arms.styleOf(l.getMainHandItem()) : null;
        if (ArmsThird.charge(e, style)) {
            unhold(e);
            return;
        }
        String clip = style == null ? ArmsClips.CHARGE : ArmsClips.charge(style.id());
        if (PlayerClips.play(e.getId(), clip, fade)) HELD.put(e.getId(), clip);
    }

    /** The dodge's clip for a way (dx, dz in the world): back, or a step to one side, mirrored for a left hand. */
    static void dodge(Entity e, double dx, double dz) {
        float way = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F;
        float rel = Mth.wrapDegrees(way - e.getYRot());
        if (e instanceof LivingEntity l && l.getMainArm() == HumanoidArm.LEFT) rel = -rel; // the clip is mirrored for it
        HELD.remove(e.getId());
        ArmsThird.stop(e, true);
        PlayerClips.play(e.getId(), ArmsClips.dodge(rel), 1);
    }

    /**
     * The chop's or the hack's loop on a body while it cuts (ArmsChop; true while it plays); a held guard or draw keeps
     * the body. Its clip begins where the hands enter the loop, so the blows land on it.
     */
    static boolean chop(Entity e, boolean axe) {
        String held = HELD.get(e.getId());
        if (held != null && !ArmsClips.cuts(held)) return false;
        if (ArmsThird.cut(e, e instanceof LivingEntity l ? Arms.styleOf(l.getMainHandItem()) : null, axe)) return true;
        String clip = axe ? ArmsClips.CHOP : ArmsClips.HACK;
        if (!PlayerClips.play(e.getId(), clip, 2)) return false;
        HELD.put(e.getId(), clip);
        return true;
    }

    /** The cutting stopped: its loop settles. */
    static void unchop(Entity e) {
        ArmsThird.uncut(e);
        String held = HELD.get(e.getId());
        if (held != null && ArmsClips.cuts(held)) unhold(e);
    }

    /** Players whose guard a shot jolted: entity id → the tick its jolt is over and the guard is held again. */
    private static final Map<Integer, Integer> JOLTED = new HashMap<>();

    /** A blow or a shot met a raised guard ({@code toward}: deflected, thrown back at it): a clip's jolt plays over it, then it is held again (tick). */
    static void jolt(Entity e, boolean toward) {
        ArmsThird.jolt(e, toward);
        String held = HELD.get(e.getId());
        if (!ArmsClips.isGuard(held)) return;
        if (PlayerClips.play(e.getId(), ArmsClips.guardJolt(held), 0)) JOLTED.put(e.getId(), ArmsPredict.ticks + ArmsClips.GUARD_JOLT_TICKS);
    }

    /** A refused or cancelled move: whatever is held settles. */
    static void settle(Entity e) {
        ArmsThird.stop(e, false);
        unhold(e);
    }

    private static void unhold(Entity e) {
        String held = HELD.remove(e.getId());
        if (held != null && !PlayerClips.play(e.getId(), held + "_end", 2)) PlayerClips.stop(e.getId());
    }

    /** Guards up and down for every player near: the guard clip held while one is raised. */
    static void tick() {
        if (!PlayerClips.available()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        for (Player p : mc.level.players()) {
            if (p.distanceToSqr(mc.player) > 48 * 48) continue;
            boolean guarding = p.isUsingItem() && Arms.guards(p.getUseItem());
            String held = HELD.get(p.getId());
            Integer jolted = JOLTED.get(p.getId());
            if (guarding && !ArmsClips.isGuard(held)) {
                Archetypes.Loaded style = Arms.styleOf(p.getMainHandItem());
                if (ArmsThird.guards(p, style)) continue;
                String clip = style == null ? ArmsClips.GUARD : ArmsClips.guard(style.id());
                if (PlayerClips.play(p.getId(), clip, 2)) HELD.put(p.getId(), clip);
            } else if (!guarding && ArmsClips.isGuard(held)) {
                JOLTED.remove(p.getId());
                String ending = HELD.remove(p.getId());
                if (ending != null && !PlayerClips.play(p.getId(), ending + "_end", 2)) PlayerClips.stop(p.getId());
            } else if (jolted != null && ArmsPredict.ticks >= jolted) {
                // the jolt ended on the guard's own pose: hold it again
                JOLTED.remove(p.getId());
                if (ArmsClips.isGuard(held)) PlayerClips.play(p.getId(), held, 1);
            }
        }
        if (!HELD.isEmpty()) HELD.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        if (!JOLTED.isEmpty()) JOLTED.keySet().removeIf(id -> !ArmsClips.isGuard(HELD.get(id)));
        ArmsThird.tick(mc.level);
    }

    static void reset() {
        HELD.clear();
        JOLTED.clear();
        ArmsThird.reset();
    }
}
