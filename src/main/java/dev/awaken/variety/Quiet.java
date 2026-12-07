package dev.awaken.variety;

import dev.awaken.Awaken;
import dev.awaken.core.api.Ready;
import dev.awaken.core.api.StoryHooks;
import dev.awaken.variety.api.Variety;
import dev.awaken.world.stilled.StilledModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Who of the variety mods' walks our world (SPEC §14.2). The creatures in {@code #awaken:variety/off} never come in by
 * themselves: doubles of ours, and ones that don't move like the rest of the world. And nobody lives in the wild (the Lull,
 * SPEC §43.1): a villager or trader that another mod's place brought with it sits there as one of the stone figures.
 */
final class Quiet {
    private Quiet() {}

    static final TagKey<EntityType<?>> OFF = Variety.creatures("off");
    /** Somebody asked for this one by hand (or brought their own along), so it may stay. */
    private static final Set<EntitySpawnReason> ASKED = EnumSet.of(EntitySpawnReason.COMMAND, EntitySpawnReason.SPAWN_ITEM_USE, EntitySpawnReason.DISPENSER,
            EntitySpawnReason.BUCKET, EntitySpawnReason.DIMENSION_TRAVEL, EntitySpawnReason.BREEDING);

    /** Somebody who came with the land, to look at once their chunk is whole. */
    private record Person(UUID id, BlockPos at, long until) {}

    private static final ArrayDeque<Person> PEOPLE = new ArrayDeque<>();
    /** How long a new chunk's people are waited for, and how many are looked at in a tick. */
    private static final int WAIT = 20 * 60, EACH_TICK = 8;

    /** On a villager that was looked at and may stay, so moving into another mod's house later never turns them to stone. */
    private static final String LOOKED = "awaken.lull_looked";

    static void join(EntityJoinLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Entity x = e.getEntity();
        if (x.typeHolder().is(OFF)) {
            if (!e.loadedFromDisk() && (!(x instanceof Mob m) || !ASKED.contains(m.getSpawnType()))) e.setCanceled(true);
        } else if (x instanceof AbstractVillager v && level.dimension() == Level.OVERWORLD && Kinds.any() && v.getSpawnType() == EntitySpawnReason.STRUCTURE
                && !v.entityTags().contains(LOOKED)) {
            // whose place it is can't be read here: the chunk is only now being given to the world. From disk too: their chunk
            // may have gone before they were looked at
            PEOPLE.add(new Person(x.getUUID(), x.blockPosition(), level.getGameTime() + WAIT));
        }
    }

    static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        for (int n = Math.min(EACH_TICK, PEOPLE.size()); n > 0; n--) {
            Person p = PEOPLE.poll();
            if (!Ready.loaded(level, p.at) || !(level.getEntity(p.id) instanceof AbstractVillager v)) {
                if (level.getGameTime() < p.until) PEOPLE.add(p);
            } else if (!settle(level, v)) {
                // a place of many chunks: the one it starts in may still be on its way
                if (Kinds.unsure(level, v.blockPosition())) PEOPLE.add(p);
                else v.addTag(LOOKED);
            }
        }
    }

    /** One of the places' people: gone, with a stone figure where they stood if there's room for one. Returns whether they were. */
    static boolean settle(ServerLevel level, AbstractVillager v) {
        if (StoryHooks.colourRestored(level.getServer()) || Kinds.at(level, v.blockPosition(), 4) == null) return false;
        BlockPos at = v.blockPosition();
        v.discard();
        BlockPos sat = StilledModule.sitInside(level, at, level.getSeed() ^ at.asLong() * 0x9E3779B97F4A7C15L);
        Awaken.LOG.debug("[variety] nobody lives at {}: {}", at.toShortString(), sat == null ? "empty" : "a figure sits there");
        return true;
    }

    static void clear() {
        PEOPLE.clear();
    }
}
