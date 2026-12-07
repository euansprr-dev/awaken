package dev.awaken.loot;

import dev.awaken.core.api.Goals;
import dev.awaken.core.api.Goals.Goal;
import dev.awaken.core.api.Goals.Step;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The Tasks page's three steps for chests (SPEC §73.4): open a Gilded chest, open a Lord's hoard, fit a Fitting. Each
 * shows once it is in reach (you have opened any graded chest; you hold a Fitting) and goes when it is done.
 */
final class LootGoals {
    private LootGoals() {}

    static void register() {
        Goals.register(LootGoals::steps);
    }

    static List<Step> steps(ServerPlayer p) {
        LootRecord rec = Chests.record(p);
        List<Step> out = new ArrayList<>(3);
        boolean any = rec.seenFrom(Grade.WORN) > 0;
        if (any && rec.seenFrom(Grade.GILDED) == 0) {
            out.add(Step.of("loot/gilded", Goal.RANK, "Open a gilded chest").lead()
                    .why("Chests in gates come in five kinds, and you can tell them apart before you open them. A gilded one always has a prize in it.")
                    .priority(18).icon("awaken:graded_chest").build());
        }
        if (any && rec.hoards() == 0) {
            out.add(Step.of("loot/hoard", Goal.RANK, "Open a Gate Lord's hoard").lead()
                    .why("When a Gate Lord falls, its hoard rises as a chest where it stood. It's gilded at least, and it holds the Lord's weapon when one falls.")
                    .priority(17).icon("awaken:graded_chest").build());
        }
        if (rec.fitted() == 0 && Prizes.fittings() && holdsFitting(p)) {
            out.add(Step.of("loot/fit", Goal.WEAPONS, "Fit your Fitting to a weapon you forged")
                    .why("A Fitting gives a weapon you made one Mark. Put the weapon and the Fitting on a War Anvil. One Fitting to a weapon: a new one replaces the old.")
                    .priority(30).icon("awaken:fitting").build());
        }
        return out;
    }

    private static boolean holdsFitting(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(LootContent.FITTING.get())) return true;
        }
        return false;
    }
}
