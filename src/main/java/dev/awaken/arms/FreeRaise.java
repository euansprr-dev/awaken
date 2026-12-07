package dev.awaken.arms;

import dev.awaken.core.api.ArmsApi;
import dev.awaken.core.api.GearCurve;
import dev.awaken.core.api.NoticeEvents;
import dev.awaken.progression.Progression;
import dev.awaken.signal.Signal;
import dev.awaken.signal.SignalWindow;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * For characters from before the gear curve (SPEC §74.6): one message saying the numbers changed, and one weapon raised a
 * rank by Hale for nothing. The weapon has to be in the hand and the hunter at the next rank's level; he asks before he does
 * it, and it waits for as long as it takes.
 */
public final class FreeRaise {
    private FreeRaise() {}

    public static final String ACTION = "arms_free_raise";
    private static final int GOLD = 0xE2B450;

    /** A few seconds after they join, once for ever: whether this character is from before, and if so the message. */
    static void look(ServerPlayer p) {
        ArmsProgress g = ArmsProgress.of(p);
        if (g.curve != 0 || !GearCurve.on()) return;
        boolean old = Progression.profile(p).awakened() && (Progression.profile(p).level() > 1 || ArmsIssue.holdsStyledWeapon(p));
        g.curve = old ? ArmsProgress.CURVE_OWED : ArmsProgress.CURVE_DONE;
        p.setData(ArmsContent.PROGRESS, g);
        if (!old) return;
        NoticeEvents.tell(p, new NoticeEvents.Event("gear/curve", "Gear changed", "New weapon and armour numbers",
                "Weapons and armour have new numbers. Each rank is now a big step up. Nothing was taken from you.",
                List.of("Monsters changed with them, so a weapon of the land's rank still takes about as many hits as before.",
                        "A weapon from a rank below takes more hits than it used to, and one from a rank above takes fewer.",
                        "Armour from C rank up also gives you health.",
                        "Hale will raise one of your weapons to the next rank for free. Hold it and talk to him."),
                NoticeEvents.Kind.PERMANENT, GOLD));
    }

    static boolean owed(ServerPlayer p) {
        return GearCurve.on() && ArmsProgress.of(p).curve == ArmsProgress.CURVE_OWED;
    }

    /** Whether he could do it now: owed, and something in the pack can go up at their level. */
    static boolean ready(ServerPlayer p) {
        if (!owed(p)) return false;
        for (ItemStack s : p.getInventory().getNonEquipmentItems()) {
            ArmsRaise.Plan plan = s.isEmpty() ? null : ArmsRaise.plan(p, s);
            if (plan != null && plan.reached()) return true;
        }
        return false;
    }

    /** Talking to Hale with a weapon in hand: he asks. False when it isn't about this, so his other business goes on. */
    static boolean talk(ServerPlayer p) {
        if (!owed(p)) return false;
        ItemStack held = p.getMainHandItem();
        ArmsRaise.Plan plan = ArmsRaise.plan(p, held);
        if (plan == null || !plan.reached()) return false;
        String rank = ArmsArmoury.TIERS[plan.next()];
        ArmsApi.say(p, "Hale: I owe you one raise, on the house. Want me to do that one?");
        Signal.send(p, SignalWindow.builder(SignalWindow.Kind.NOTICE, held.getHoverName())
                .dialogue()
                .body(Component.literal("Hale raises it to " + rank + " rank for free. He'll only do this for one weapon."))
                .choice(ACTION, "Raise it", "Not now")
                .ttl(20 * 30).build());
        return true;
    }

    /** They said yes: the weapon in the hand now, if it still can go up. */
    static void answer(ServerPlayer p, boolean yes) {
        if (!yes || !owed(p)) return;
        ArmsRaise.Plan plan = ArmsRaise.plan(p, p.getMainHandItem());
        ItemStack out = plan == null || !plan.reached() ? null : ArmsRaise.lift(p.getMainHandItem(), plan);
        if (out == null) {
            ArmsApi.say(p, "Hale: You've put it away. Hold the one you want raised and ask me again.");
            return;
        }
        ArmsProgress g = ArmsProgress.of(p);
        g.curve = ArmsProgress.CURVE_DONE;
        p.setData(ArmsContent.PROGRESS, g);
        p.setItemInHand(InteractionHand.MAIN_HAND, out);
        ArmsRaise.counted(p);
        ArmsNotices.reward(p, "weapon/hale/free_raise", "Weapon raised", out, "Hale raised this weapon to " + ArmsArmoury.TIERS[plan.next()] + " rank.",
                List.of("It kept its name, its Marks, its Temper and its enchantments.", "From here on you raise weapons at a War Anvil, for that rank's parts."));
        p.level().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 0.8F, 0.9F);
        ArmsApi.say(p, "Hale: There. Same weapon, hits a good deal harder.");
    }
}
