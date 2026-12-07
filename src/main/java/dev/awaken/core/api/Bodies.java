package dev.awaken.core.api;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * What a body is, whatever its level made of its health (SPEC §74.3). Rules that used to read a fixed number of health to
 * tell a Lord from a monster ask here: by what the creature is, so a common monster deep in S land is still a common one.
 */
public final class Bodies {
    private Bodies() {}

    /** Vanilla's ceiling on max health: what a body is scaled to past it is carried as {@link #bulk}. */
    public static final double CEILING = 1024;
    /** A creature whose own kind has this much health before any level (an ender dragon, a warden) is big by itself. */
    private static final double BIG_BASE = 150;

    /** The body's level as its role or its band says it; 0 when it has none. */
    public static int level(LivingEntity e) {
        int tagged = CreatureTag.of(e).level();
        return tagged > 0 ? tagged : Math.max(0, MobRole.of(e).contentLevel());
    }

    /** A Lord, a warden, a named beast or something as big: never reeled in, thrown or turned, and no blow takes much of it. */
    public static boolean big(LivingEntity e) {
        CreatureTag.Kind k = CreatureTag.of(e).kind();
        if (k == CreatureTag.Kind.BOSS || k == CreatureTag.Kind.WARDEN || k == CreatureTag.Kind.BEAST) return true;
        switch (MobRole.of(e).role()) {
            case BOSS, BREAK, NIGHTMARE, WARDEN -> {
                return true;
            }
            default -> {}
        }
        return e.getAttributeBaseValue(Attributes.MAX_HEALTH) >= BIG_BASE;
    }

    /** The max health a body was scaled to, vanilla's ceiling left aside. */
    public static double wanted(LivingEntity e) {
        AttributeInstance a = e.getAttribute(Attributes.MAX_HEALTH);
        if (a == null) return e.getMaxHealth();
        // AttributeInstance.calculateValue without the sanitize that clamps it
        double add = 0, mulBase = 0, mulTotal = 1;
        for (AttributeModifier m : a.getModifiers()) {
            switch (m.operation()) {
                case ADD_VALUE -> add += m.amount();
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        return (a.getBaseValue() + add) * (1.0 + mulBase) * mulTotal;
    }

    /**
     * The health a blow's ceiling on a big body is a share of (a power takes at most a fifth of a boss, a Mark a fiftieth):
     * what the bar held before the curve, moved by the curve, so a ceiling that bites takes the share it always did.
     */
    public static float share(LivingEntity e) {
        double step = GearCurve.step(e), wanted = wanted(e);
        return (float) (step == 1.0 || wanted <= CEILING * Math.min(1.0, step) ? e.getMaxHealth() : Math.min(CEILING, wanted / step) * step);
    }

    /**
     * What a blow on a body is divided by so a bar vanilla stops at 1024 holds what the curve gave it: a body stood at that
     * ceiling before the curve and still does, moved by as much as the weapons were.
     */
    public static float bulk(LivingEntity e) {
        double step = GearCurve.step(e);
        if (step == 1.0) return 1F;
        double wanted = wanted(e);
        if (wanted <= CEILING && wanted / step <= CEILING) return 1F;
        return (float) (Math.min(CEILING, wanted / step) * step / Math.max(1.0, e.getMaxHealth()));
    }
}
