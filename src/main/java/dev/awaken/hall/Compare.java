package dev.awaken.hall;

import dev.awaken.core.api.GearLive;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * What a piece is against what you carry (SPEC §52, "The compare"): each number split into the piece's own and what has been
 * added to it, so a tempered old piece never reads as the better one. Only the pieces' own numbers are judged.
 */
public final class Compare {
    private Compare() {}

    /** A number's two halves: what the piece is, and what you've put into it (Temper, a raise, a smith's work). */
    public record Part(double own, double added) {
        public double total() {
            return own + added;
        }

        public Part times(double f) {
            return new Part(own * f, added * f);
        }

        public Part plus(double more) {
            return new Part(own, added + more);
        }
    }

    public static final Part NONE = new Part(0, 0);

    /** The pieces' own numbers, this one's against yours: stronger, the same, better at one and worse at another, weaker. */
    public enum Verdict { BETTER, SAME, MIXED, WORSE }

    private static final double CLOSE = .005;

    public static Verdict verdict(Part[] here, Part[] mine) {
        boolean up = false, down = false;
        for (int i = 0; i < here.length; i++) {
            double d = here[i].own() - mine[i].own();
            up |= d > CLOSE;
            down |= d < -CLOSE;
        }
        return up ? down ? Verdict.MIXED : Verdict.BETTER : down ? Verdict.WORSE : Verdict.SAME;
    }

    /** Whether yours matches or beats this one in some number only because of what was added to it. */
    public static boolean heldUpByAdding(Part[] here, Part[] mine) {
        for (int i = 0; i < here.length; i++) {
            if (mine[i].added() > CLOSE && mine[i].own() < here[i].own() - CLOSE && mine[i].total() >= here[i].total() - CLOSE) return true;
        }
        return false;
    }

    /**
     * An attribute's two halves off a stack: its own is every modifier its kind comes with (a rank's health among them), the rest
     * was added. {@code base} is what you have bare-handed (1 for damage, 4 for swings a second).
     */
    public static Part of(ItemStack s, Holder<Attribute> attribute, EquipmentSlot slot, double base) {
        ItemAttributeModifiers kind = s.getPrototype().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double own = base, added = 0;
        for (ItemAttributeModifiers.Entry e : GearLive.of(s).modifiers()) {
            if (e.attribute().value() != attribute.value() || !e.slot().test(slot)) continue;
            if (comesWith(kind, e) || e.modifier().id().getPath().startsWith("armour_health.")) own += e.modifier().amount();
            else added += e.modifier().amount();
        }
        return new Part(own, added);
    }

    private static boolean comesWith(ItemAttributeModifiers kind, ItemAttributeModifiers.Entry e) {
        for (ItemAttributeModifiers.Entry k : kind.modifiers()) if (k.matches(e.attribute(), e.modifier().id())) return true;
        return false;
    }
}
