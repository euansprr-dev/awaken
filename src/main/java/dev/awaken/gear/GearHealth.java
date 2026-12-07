package dev.awaken.gear;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Health worn armour gives (SPEC §74.4), kept when the player is loaded. The game reads health back before anything worn
 * counts again, so a full suit of S would come in 40 down after every login, End trip and respawn. What was lost to that,
 * and only that, is given back on the first tick the suit counts.
 */
final class GearHealth {
    private GearHealth() {}

    /** Written as the player leaves and taken out as they come back, so a stale one can never heal. */
    private static final String LEFT = "awaken_left_health";
    private static final Map<UUID, Float> OWED = new HashMap<>();

    static void init(IEventBus bus) {
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            OWED.remove(e.getEntity().getUUID());
            if (e.getEntity().isAlive()) e.getEntity().getPersistentData().putFloat(LEFT, e.getEntity().getHealth());
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            float left = e.getEntity().getPersistentData().getFloatOr(LEFT, 0);
            e.getEntity().getPersistentData().remove(LEFT);
            owe(e.getEntity(), left - e.getEntity().getHealth());
        });
        bus.addListener((PlayerEvent.Clone e) -> {
            if (!e.isWasDeath()) owe(e.getEntity(), e.getOriginal().getHealth() - e.getEntity().getHealth());
        });
        // a respawn is at your real maximum (progression's rule), what you still wear counted
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (!e.isEndConquered()) owe(e.getEntity(), Float.MAX_VALUE);
        });
        bus.addListener((PlayerTickEvent.Post e) -> {
            if (!OWED.isEmpty() && e.getEntity() instanceof ServerPlayer p) pay(p);
        });
        bus.addListener((ServerStoppedEvent e) -> OWED.clear());
    }

    static void owe(LivingEntity who, float health) {
        if (health > 0 && who.isAlive()) OWED.put(who.getUUID(), health);
    }

    static void pay(LivingEntity who) {
        Float owed = OWED.remove(who.getUUID());
        if (owed != null && who.isAlive()) who.setHealth(Math.min(who.getMaxHealth(), who.getHealth() + owed));
    }
}
