package dev.awaken.arms;

import dev.awaken.core.api.GearCurve;
import net.minecraft.world.item.ItemStack;

/**
 * An Arms weapon's number and rank as the gear curve stands (SPEC §74.2): its row's, or with the curve off what it was. A
 * Lord-forged one is a tenth over its rank's forged weapon, and a Raise gives it the next rank's with the same tenth over it.
 */
public final class ArmsNumbers {
    private ArmsNumbers() {}

    /** Its rank, 0 (E) to 5 (S), raises counted. */
    static int rank(ItemStack stack) {
        ArmsData.Weapon w = ArmsItems.of(stack.getItem());
        return w == null ? 0 : Math.min(5, Math.max(0, ArmsArmoury.tierIndex(w.tier())) + ArmsRaise.raised(stack));
    }

    /** Its attack damage over the player's 1, no Temper. */
    static double damage(ItemStack stack) {
        ArmsData.Weapon w = ArmsItems.of(stack.getItem());
        if (w == null) return -1;
        int raised = ArmsRaise.raised(stack);
        if (!GearCurve.on()) return w.was() + raised;
        if (raised == 0) return w.damage();
        ArmsData.Weapon forged = ArmsItems.byId(dev.awaken.Awaken.id(ArmsArmoury.PREFIX[rank(stack)] + "_" + w.style()));
        return forged == null ? w.damage() : lordForged(forged.damage() + 1) - 1;
    }

    /** A rank's blow with a Lord's tenth over it, to a quarter point (the catalog in arms_weapons.py reckons it the same way). */
    static double lordForged(double hit) {
        return Math.rint(hit * (1 + GearCurve.LORD_FORGED) * 4) / 4;
    }
}
