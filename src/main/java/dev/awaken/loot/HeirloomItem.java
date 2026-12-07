package dev.awaken.loot;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * How an Heirloom looks while it rises out of its chest, and in the Journal (SPEC §73.9). Nobody carries one: the chest
 * makes it its finder's the moment it rises. Should one ever lie in somebody's pockets all the same, it becomes theirs
 * there and is gone.
 */
public final class HeirloomItem extends Item {
    public HeirloomItem(Properties p) {
        super(p);
    }

    public static ItemStack of(Heirloom h) {
        ItemStack s = new ItemStack(LootContent.HEIRLOOM.get());
        s.set(LootContent.HEIRLOOM_ID.get(), h.id);
        return s;
    }

    public static @Nullable Heirloom in(ItemStack stack) {
        return stack.getItem() instanceof HeirloomItem ? Heirloom.of(stack.get(LootContent.HEIRLOOM_ID.get())) : null;
    }

    @Override
    public Component getName(ItemStack stack) {
        Heirloom h = in(stack);
        return h == null ? super.getName(stack) : h.title();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        Heirloom h = in(stack);
        if (h == null) return;
        out.accept(Component.literal(h.line).withStyle(ChatFormatting.GRAY));
        out.accept(Component.literal("Yours for good. It is never carried.").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot) {
        if (!(owner instanceof ServerPlayer p)) return;
        Heirloom h = in(stack);
        if (h != null) Heirlooms.grant(p, h);
        stack.setCount(0);
    }
}
