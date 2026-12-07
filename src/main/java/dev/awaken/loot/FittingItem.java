package dev.awaken.loot;

import dev.awaken.core.api.ArmsApi;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * A Fitting (SPEC §73.7): a pommel, a guard or a wrap that carries one Mark. Fitted at the War Anvil to a weapon you
 * forged, the weapon gains that Mark; one Fitting to a weapon, and a new one takes the old one's place.
 */
public final class FittingItem extends Item {
    static final String[] KINDS = {"pommel", "guard", "wrap"};

    public FittingItem(Properties p) {
        super(p);
    }

    public static ItemStack of(String markId) {
        ItemStack s = new ItemStack(LootContent.FITTING.get());
        s.set(LootContent.FITTING_MARK.get(), markId);
        return s;
    }

    public static String mark(ItemStack stack) {
        String id = stack.get(LootContent.FITTING_MARK.get());
        return id == null ? "" : id;
    }

    /** Which part it is, by its Mark, so a Mark's Fitting always looks the same (tools/art/specs/loot_chests.py draws by the same rule). */
    public static String kind(String markId) {
        return KINDS[Math.floorMod(markId.hashCode(), KINDS.length)];
    }

    @Override
    public Component getName(ItemStack stack) {
        String id = mark(stack), name = ArmsApi.markName(id);
        if (name.isEmpty()) return super.getName(stack);
        return Component.translatable("item.awaken.fitting." + kind(id), name);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        String line = ArmsApi.markLine(mark(stack));
        if (!line.isEmpty()) out.accept(Component.literal(line).withStyle(ChatFormatting.GRAY));
        out.accept(Component.translatable("awaken.loot.fitting.how").withStyle(ChatFormatting.DARK_GRAY));
    }
}
