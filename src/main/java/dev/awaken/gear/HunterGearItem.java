package dev.awaken.gear;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/** Every Hunter gear piece. The stats are vanilla components; the tooltip says the tier and what the piece adds. */
public class HunterGearItem extends Item implements dev.awaken.core.api.Lasting, dev.awaken.core.api.GearLive.Ranked {
    public final HunterTier tier;
    public final Piece piece;

    public HunterGearItem(Item.Properties p, HunterTier tier, Piece piece) {
        super(p);
        this.tier = tier;
        this.piece = piece;
    }

    static final int GREY = 0x8A93A6;
    static final int LIGHT = 0xC9D2E3;

    @Override
    public int rank(ItemStack stack) {
        return tier.ordinal();
    }

    /** A blade hits as its rank's Longsword does; a Focus and a Mattock keep their own. */
    @Override
    public double damage(ItemStack stack) {
        return piece != Piece.BLADE ? -1 : dev.awaken.core.api.GearCurve.on() ? tier.blade.damage() : tier.blade.was();
    }

    /** The uses an E or a D blade or armour piece had until 2026-11-11 (SPEC §68.1); 0 for what never changed. */
    @Override
    public int formerUses() {
        return tier.formerUses(piece);
    }

    @Override
    public void inventoryTick(ItemStack stack, net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Entity owner,
                              net.minecraft.world.entity.@org.jspecify.annotations.Nullable EquipmentSlot slot) {
        if (piece.isArmour()) dev.awaken.core.api.Lasting.raiseOld(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        dev.awaken.core.api.Lasting.tooltip(stack, piece == Piece.BLADE || piece == Piece.FOCUS || piece == Piece.MATTOCK, out);
        out.accept(Component.literal(tier.rank.label + "-rank " + (piece == Piece.BLADE ? "Hunter blade" : "Hunter gear") + " · " + tier.setName).withColor(tier.rank.colour));
        switch (piece) {
            case FOCUS -> {
                int pct = (int) Math.round(GearCombat.focusBonus(stack) * 100);
                out.accept(Component.literal("Powers deal +" + pct + "% damage").withColor(LIGHT));
                out.accept(Component.literal("Held in either hand").withColor(GREY));
            }
            case MATTOCK -> {
                out.accept(Component.literal("Mines stone, wood and earth").withColor(LIGHT));
                out.accept(Component.literal("Any War Anvil will remake it free as a forged Mattock").withColor(LIGHT));
            }
            case BLADE -> {}
            default -> {
                for (SetBonus.Line line : SetBonus.lines(tier)) {
                    out.accept(Component.literal(line.pieces() + " worn: " + line.text()).withColor(GREY));
                }
            }
        }
    }
}
