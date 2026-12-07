package dev.awaken.loot;

import dev.awaken.core.api.ArmsApi;
import dev.awaken.powers.Fx;
import dev.awaken.powers.fx.FxKind;
import dev.awaken.powers.fx.FxStyle;
import dev.awaken.signal.Signal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Fitting a Fitting (SPEC §73.7). At a War Anvil, the Fitting in one hand and a weapon you forged in the other: the
 * weapon takes the Fitting's Mark. One Fitting to a weapon; a second takes the first one's place, and the anvil asks
 * twice before it does (with the Fitter's Awl the first comes back to your hand, and nothing is asked). A found weapon
 * keeps its own Marks and takes none; so does a Lord's.
 */
final class Fittings {
    private Fittings() {}

    /** A second use within this long confirms putting a new Mark where one is fitted. */
    static final int CONFIRM = 100;

    private record Asked(String key, long at) {}

    private static final Map<UUID, Asked> ASKED = new HashMap<>();

    static void reset() {
        ASKED.clear();
    }

    /** The player used a War Anvil. True when a Fitting was in a hand, so the use was this and nothing else. */
    static boolean at(ServerPlayer p, BlockPos anvil) {
        InteractionHand hand = p.getMainHandItem().getItem() instanceof FittingItem ? InteractionHand.MAIN_HAND
                : p.getOffhandItem().getItem() instanceof FittingItem ? InteractionHand.OFF_HAND : null;
        if (hand == null || !Prizes.fittings()) return false;
        ItemStack fitting = p.getItemInHand(hand);
        ItemStack weapon = p.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        String mark = FittingItem.mark(fitting), name = ArmsApi.markName(mark);
        if (name.isEmpty()) return false; // a Fitting with no Mark this game knows: nothing to fit
        if (weapon.isEmpty()) {
            Signal.toast(p, Component.translatable("awaken.loot.fitting.other_hand"));
            return true;
        }
        if (!ArmsApi.fits(weapon)) {
            Signal.toast(p, Component.translatable("awaken.loot.fitting.not_forged", weapon.getHoverName()));
            return true;
        }
        String old = ArmsApi.fitted(weapon);
        ServerLevel level = p.level();
        if (old.equals(mark)) {
            Signal.toast(p, Component.translatable("awaken.loot.fitting.same", weapon.getHoverName(), name));
            return true;
        }
        // the Fitter's Awl (SPEC §73.9): the old Fitting comes away whole, so nothing is lost and nothing is asked twice
        boolean awl = !old.isEmpty() && Heirlooms.has(p, Heirloom.AWL);
        if (!old.isEmpty() && !awl) {
            // the old Mark is lost: say so, and wait for the second strike
            String key = anvil.asLong() + "|" + mark + "|" + old;
            Asked a = ASKED.get(p.getUUID());
            if (a == null || !a.key().equals(key) || level.getGameTime() - a.at() > CONFIRM) {
                ASKED.put(p.getUUID(), new Asked(key, level.getGameTime()));
                Signal.toast(p, Component.translatable("awaken.loot.fitting.replace", ArmsApi.markName(old), name));
                return true;
            }
        }
        ASKED.remove(p.getUUID());
        if (!ArmsApi.fit(weapon, mark)) return true;
        if (!p.hasInfiniteMaterials()) fitting.shrink(1);
        if (awl) {
            ItemStack back = FittingItem.of(old);
            if (p.getItemInHand(hand).isEmpty()) p.setItemInHand(hand, back);
            else p.getInventory().placeItemBackInInventory(back, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        p.setData(LootContent.RECORD, Chests.record(p).fittedOne());
        p.swing(hand, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        level.playSound(null, anvil, LootContent.SND_FIT.get(), SoundSource.BLOCKS, 1F, 1F);
        Fx.at(level, FxKind.RING, FxStyle.NEUTRAL, new Vec3(anvil.getX() + 0.5, anvil.getY() + 1.05, anvil.getZ() + 0.5)).colour(0xFF000000 | Grade.GILDED.colour).scale(0.8).ticks(10).send();
        Signal.toast(p, awl ? Component.literal("Fitted. The " + weapon.getHoverName().getString() + " carries " + name + ", and the Awl kept " + ArmsApi.markName(old) + " whole.")
                : Component.translatable("awaken.loot.fitting.fitted", weapon.getHoverName(), name));
        return true;
    }
}
