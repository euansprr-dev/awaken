package dev.awaken.variety;

import dev.awaken.Awaken;
import dev.awaken.core.api.LootApi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.loot.LootTable;
import noobanidus.mods.lootr.common.api.config.LootrCommonConfig;
import noobanidus.mods.lootr.common.api.config.LootrConfig;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lootr beside our own chests (SPEC §14.2 "Finds", §73.10 "Lootr"). Both give a chest to each player on their own, so
 * each must know which are the other's, or the two race for it and a chest is whoever's came first.
 *
 * <p>Read from Lootr 1.25.42.124's own classes, the version the pack locks and this compiles against. It notes a
 * container as it joins its chunk and changes it at the end of a server tick, once that chunk and the eight round it are
 * loaded ({@code BlockEntityTicker}, from a {@code ServerTickEvent.Post} listener of default priority). A chest minecart
 * it changes as the cart joins its level ({@code HandleCart}, default priority). Nothing else of its own changes one.
 * Both ask {@code isLootTableBlacklisted} at that moment and leave a listed table's container as it is; the answer comes
 * from one set that {@link LootrConfig#getLootTableBlacklist} builds once and hands out itself.
 *
 * <p>So the tables whose chests take our look ({@link LootApi#claimedTables}) are put in that set before the server's
 * first tick, and the set is looked at again as every tick starts: who comes to a chest first no longer matters. It is
 * that set and not Lootr's own setting they go into, so nothing of ours is ever written into the player's Lootr file,
 * and they come out again when a switch of ours is turned off or the server stops.
 */
final class LootrBridge {
    private LootrBridge() {}

    /** The tables we put in Lootr's set ourselves, to take out again: never one it held already (the player's own, or another mod's). */
    private static final Set<ResourceKey<LootTable>> ADDED = new HashSet<>();
    /** The set we last filled and our claim's stamp then: while both still hold there is nothing to do. */
    private static @Nullable Set<ResourceKey<LootTable>> filled;
    private static int stamp;
    /** Lootr could not be reached once: it is left alone from then on (it may then take a chest of ours before we do). */
    private static boolean broken;

    /** Our own tables and worlds, by mod id: a chest of a place of ours and anything in a gate is never Lootr's. */
    static void leaveOurs() {
        for (List<String> l : List.of(LootrCommonConfig.Restrictions.lootTableModidBlacklist, LootrCommonConfig.Restrictions.modidDimensionBlacklist))
            if (!l.contains(Awaken.MODID)) l.add(Awaken.MODID);
    }

    /**
     * Keeps Lootr off every table whose chests take our look. Called before the first tick and as each one starts, ahead
     * of anything Lootr changes in it; a few field reads unless our claim changed (the data was read again, a switch
     * was turned) or Lootr built its set anew.
     */
    static void keepOff(MinecraftServer server) {
        if (broken) return;
        try {
            Set<ResourceKey<LootTable>> live = LootrConfig.getLootTableBlacklist();
            int now = LootApi.claimStamp();
            if (live == filled && now == stamp) return;
            Set<Identifier> ours = LootApi.claimedTables(server);
            // a set Lootr built anew holds nothing of ours, and what it holds under the same names is not ours to take out
            if (live == filled) live.removeAll(ADDED);
            ADDED.clear();
            filled = live;
            stamp = now;
            for (Identifier table : ours) {
                ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, table);
                if (live.add(key)) ADDED.add(key);
            }
            Awaken.LOG.info("AWAKEN keeps Lootr off {} chest tables whose chests are ours", ADDED.size());
        } catch (RuntimeException | LinkageError e) {
            // another Lootr than the one this was read against: say so once, and never let it stop the server
            broken = true;
            Awaken.LOG.warn("[variety] Lootr's list of tables could not be reached, so it may take a chest of ours before we do: {}", e.toString());
        }
    }

    /** The server stopped: Lootr's set is as it was without us, for whatever world comes next. */
    static void release() {
        if (filled != null) filled.removeAll(ADDED);
        ADDED.clear();
        filled = null;
    }
}
