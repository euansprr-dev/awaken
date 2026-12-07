package dev.awaken.loot;

import dev.awaken.core.api.LootApi;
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
}
