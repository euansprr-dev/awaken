package dev.awaken.core.api;

import dev.awaken.core.AwakenConfig;
import net.minecraft.util.Mth;

/**
 * The gear curve (SPEC §74): how strong each rank's gear is, and everything that has to move with it. One table for the
 * weapons' ladder, monster health and damage, powers, Focus, armour's health, Temper and Lord-forged, so nothing can drift
 * from the rest. Each rank's weapon hits about 40% harder than the last, so a monster's health at that rank's level is
 * multiplied by how much harder its rank's weapon hits than it used to: hits to kill on your own level stay as they were,
 * and a rank under or over is felt. The server setting {@code gearCurve} turns the whole of it off: every number here then
 * answers as it was before, and nothing finished is written on an item, so old and new can be gone between freely.
 */
public final class GearCurve {
    private GearCurve() {}

    /** The ranks' own levels (E to S): the table's corners, straight lines between them, flat past both ends. */
    private static final int[] LEVELS = {5, 17, 35, 57, 85, 118};
    /** The Longsword's blow at each rank as its tooltip says it (the player's 1 counted), now and before. */
    private static final double[] HIT = {5, 7, 10, 14, 19.5, 27}, HIT_BEFORE = {6.5, 7.5, 8.5, 9.5, 10.5, 11.5};
    private static final double[] MONSTER_DAMAGE = {1, 1, 1.08, 1.18, 1.26, 1.48};
    /**
     * The same for a Lord. Armour lets more of a big blow through, so at S, where the step is largest, the monsters' factor
     * would take a Lord's heavy blow from under half of you to three fifths (SPEC §47.14's budget is half): this keeps its share.
     */
    private static final double[] LORD_DAMAGE = {1, 1, 1.08, 1.18, 1.26, 1.28};
    private static final double[] FOCUS = {0.06, 0.15, 0.25, 0.36, 0.48, 0.62}, FOCUS_BEFORE = {0.06, 0.09, 0.12, 0.15, 0.18, 0.22};
    /** Health a piece of armour of each rank adds (a full set: C 4, B 12, A 20, S 40). */
    private static final double[] PIECE_HEALTH = {0, 0, 1, 3, 5, 10};

    private static final double[] HEALTH = new double[6], POWER = new double[6];

    static {
        for (int i = 0; i < 6; i++) {
            HEALTH[i] = HIT[i] / HIT_BEFORE[i];
            // the power's part of it: the rank's Focus pays the rest
            POWER[i] = HEALTH[i] * (1 + FOCUS_BEFORE[i]) / (1 + FOCUS[i]);
        }
    }

    /** Temper, a level: this share of a weapon's own blow, this much less damage taken for each worn piece, a Focus's power. */
    public static final double TEMPER_WEAPON = 0.04, TEMPER_ARMOUR = 0.0075, TEMPER_FOCUS = 0.01, TEMPER_FOCUS_BEFORE = 0.02;
    /** A Lord-forged weapon over its rank's forged one (a Raise gives it the next rank's number, with this over it). */
    public static final double LORD_FORGED = 0.10;
    /** What a finisher on a boss is worth by how many ranks the weapon stands over (or under) it: -2, -1, its own, +1, +2. */
    private static final float[] FINISHER = {0.7F, 0.85F, 1F, 1.3F, 1.6F};

    private static @org.jspecify.annotations.Nullable Boolean forced;

    /** Whether the curve is on: the world's setting, and on wherever no world has loaded one yet (menus, recipe viewers). */
    public static boolean on() {
        Boolean f = forced;
        return f != null ? f : !AwakenConfig.SPEC.isLoaded() || AwakenConfig.GEAR_CURVE.get();
    }

    /** Runs something with the curve on or off (tests, the tables in the docs); always hand back with {@code null}. */
    public static void force(@org.jspecify.annotations.Nullable Boolean value) {
        forced = value;
    }

    private static double at(double[] table, double level) {
        if (level <= LEVELS[0]) return table[0];
        for (int i = 1; i < LEVELS.length; i++) {
            if (level <= LEVELS[i]) return Mth.lerp((level - LEVELS[i - 1]) / (LEVELS[i] - LEVELS[i - 1]), table[i - 1], table[i]);
        }
        return table[LEVELS.length - 1];
    }

    private static int rank(int rank) {
        return Mth.clamp(rank, 0, 5);
    }

    // ---- monsters -----------------------------------------------------------------------------------------------------

    /** What a monster's health was multiplied by at this level before the curve (SPEC §2). */
    public static double healthBefore(int level) {
        return 1.0 + 0.075 * level;
    }

    /** Monster health over its base at a content level; never under vanilla's own. */
    public static double health(int level) {
        return health(level, on());
    }

    private static double health(int level, boolean on) {
        double was = healthBefore(level);
        return on ? Math.max(1.0, was * at(HEALTH, level)) : was;
    }

    /** Monster damage over its base at a content level. */
    public static double damage(int level) {
        return (1.0 + 0.04 * level) * damageStep(level);
    }

    /** How much harder a monster hits at this level than before the curve: what the rank's armour now holds in health. */
    public static double damageStep(int level) {
        return damageStep(level, on());
    }

    static double damageStep(int level, boolean on) {
        return on ? at(MONSTER_DAMAGE, level) : 1.0;
    }

    /** {@link #damage(int)} for a body of this role: a Lord's grows by its own column. */
    public static double damage(int level, MobRole.Role role) {
        return (1.0 + 0.04 * level) * damageStep(level, role, on());
    }

    static double damageStep(int level, MobRole.Role role, boolean on) {
        return switch (role) {
            case BOSS, BREAK, NIGHTMARE -> on ? at(LORD_DAMAGE, level) : 1.0;
            default -> damageStep(level, on);
        };
    }

    /**
     * How much the curve moved health at this level: 1 with it off. What a blow with a fixed number (a slam, a falling
     * ceiling, a mirror's beam) is multiplied by so it takes the share of a monster it always took.
     */
    public static double step(int level) {
        return step(level, on());
    }

    static double step(int level, boolean on) {
        return health(level, on) / healthBefore(level);
    }

    /** The same for a body, by its own level; 1 for one with none (a player, an animal nobody levelled). */
    public static float step(net.minecraft.world.entity.LivingEntity e) {
        int level = Bodies.level(e);
        return level <= 0 ? 1F : (float) step(level);
    }

    // ---- powers -------------------------------------------------------------------------------------------------------

    /** A power's damage over its base at the caster's level; with the rank's Focus in hand it keeps up with monster health. */
    public static double power(int level) {
        double was = healthBefore(level);
        return on() ? Math.max(1.0, was * at(POWER, level)) : was;
    }

    /** The health of what a caster of this level sends to fight for them: it stands as many monsters' blows as it did. */
    public static double ally(int level) {
        return healthBefore(level) * damageStep(level);
    }

    /** A Focus's power damage by its rank (0 E to 5 S) and its Temper. */
    public static double focus(int rank, int temper) {
        return on() ? FOCUS[rank(rank)] + TEMPER_FOCUS * temper : FOCUS_BEFORE[rank(rank)] + TEMPER_FOCUS_BEFORE * temper;
    }

    // ---- the gear -----------------------------------------------------------------------------------------------------

    /** The Longsword's blow at a rank, as its tooltip says it. */
    public static double hit(int rank) {
        return (on() ? HIT : HIT_BEFORE)[rank(rank)];
    }

    /** How much harder a rank's gear strikes than it did (an armour ability's own blow moves by it). */
    public static double rankStep(int rank) {
        return on() ? HEALTH[rank(rank)] : 1.0;
    }

    /** Health one piece of a rank's armour adds. */
    public static double pieceHealth(int rank) {
        return on() ? PIECE_HEALTH[rank(rank)] : 0;
    }

    /** The rank (0 E to 5 S) a blow of this size belongs to: the highest whose Longsword it at least equals. */
    public static int rankOf(double hit) {
        int r = 0;
        for (int i = 1; i < HIT.length; i++) if (hit >= HIT[i] - 1e-6) r = i;
        return r;
    }

    /** The rank a content level belongs to (0 E to 5 S; past S is S): a monster's or a boss's own. */
    public static int rankAt(int level) {
        return level >= 100 ? 5 : level >= 70 ? 4 : level >= 45 ? 3 : level >= 25 ? 2 : level >= 10 ? 1 : 0;
    }

    /**
     * The rank a boss belongs to. Gate Lords stand inside their rank; a Proving is fought at the level the next rank asks
     * for (10, 25, 45, 70, 100) with the gear of the one it takes you out of, so it counts as that one's.
     */
    public static int bossRank(int level) {
        return rankAt(level - 1);
    }

    /** What a finisher on a boss is multiplied by for the weapon's rank against the boss's. */
    public static float finisher(int weaponRank, int bossRank) {
        return on() ? FINISHER[Mth.clamp(weaponRank - bossRank, -2, 2) + 2] : 1F;
    }
}
