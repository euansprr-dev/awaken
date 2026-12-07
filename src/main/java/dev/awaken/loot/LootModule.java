package dev.awaken.loot;

import dev.awaken.core.api.LootApi;
import dev.awaken.core.api.Sources;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Worth Opening (SPEC §73; docs/loot/PLAN.md): chests in five grades, each player's own contents behind a screen, and
 * the finds inside. This module owns the chest and its rules; a place that has chests (the gates) answers for what is in
 * them through {@link LootApi.Side}.
 */
public final class LootModule {
    private LootModule() {}

    public static void init(IEventBus modBus) {
        LootContent.register(modBus);
        modBus.addListener(LootNet::register);
        LootApi.install(Chests.INSTANCE);
        Deeds.register();
        LootGoals.register();
        LootCommands.register();
        Heirlooms.registerUnlocks();
        ways();
        var bus = NeoForge.EVENT_BUS;
        // a blow closes the chest, or breaks the moment off with the chest still shut (SPEC §73.2)
        bus.addListener((LivingDamageEvent.Post e) -> {
            if (e.getEntity() instanceof ServerPlayer p && e.getInflictedDamage() > 0) Chests.hit(p);
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> Chests.gone(e.getEntity()));
        // Heirlooms (SPEC §73.9): the client is told its own on joining; the Key and the Awl hear a crouched use themselves
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) Heirlooms.sync(p);
        });
        bus.addListener(Heirlooms::onRightClick);
        // a chest that will not break says why (SPEC §73.10)
        bus.addListener((PlayerInteractEvent.LeftClickBlock e) -> {
            if (e.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && e.getEntity() instanceof ServerPlayer p) Chests.struck(p, e.getPos());
        });
        bus.addListener((ServerStoppedEvent e) -> {
            Chests.resetAll();
            WorldChests.reset();
            Census.reset();
            Fittings.reset();
        });
        // the world's chests: an unopened chest of ours becomes a graded one when its land loads (SPEC §73.6)
        bus.addListener(WorldChests::onLoad);
        bus.addListener(WorldChests::tick);
        // and a chest minecart's, before anything else takes it for its own (SPEC §73.10)
        bus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, WorldChests::onJoin);
        bus.addListener(Census::tick);
        // vanilla's and the other mods' chest tables, graded (SPEC §73.8)
        bus.addListener(PackTables::addReload);
        LootTests.register();
    }

    /** The ledger (SPEC §43.11): how each thing of ours comes into the game, and the pieces that are only ever drawn. */
    private static void ways() {
        Sources.declare("the prize of a Gilded chest most often, two in a Horned one, now and then in a Banded one or stowed in another mod's chest; "
                + "the Fitter's Awl lifts one back off a weapon (loot.Prizes, loot.PackTables, loot.Fittings, SPEC §73.7)", "fitting");
        Sources.declare("rises out of a Crowned chest, and one Horned chest in ten, once for each player, who keeps it for good; "
                + "the item is how it looks rising and in the Journal, and in a pocket it becomes its holder's and is gone (loot.Heirlooms, SPEC §73.9)", "heirloom");
        Sources.declare("stands in every gate, at our own places and, once its land loads, wherever a structure of the land had a chest; "
                + "opened where it stands and never picked up, so the item is creative's (loot.Chests, loot.WorldChests, SPEC §73.2, §73.10)", "graded_chest");
        Sources.neverHeld("a graded chest's moving parts, as its renderer draws them (a lid for each grade, the lit seam of the great three, "
                + "a horn, a tine, the seal's shard): no chest, drop or recipe gives one (loot.client)",
                "loot_lid_1", "loot_lid_2", "loot_lid_3", "loot_lid_4", "loot_lid_5", "loot_seam_3", "loot_seam_4", "loot_seam_5",
                "loot_horn", "loot_tine", "loot_shard");
    }
}
