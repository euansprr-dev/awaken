package dev.awaken.loot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * Heirlooms (SPEC §73.9): the named things only the rarest chests hold. None exist yet: they are Stage 5 of the loot
 * plan and wait for their own approval page, so every Heirloom's place in a prize table pays a weapon with two Marks.
 */
final class Heirlooms {
    private Heirlooms() {}

    /** An Heirloom this player does not own, or empty when there is none to give. */
    static ItemStack lacking(ServerPlayer p, RandomSource r) {
        return ItemStack.EMPTY;
    }
}
