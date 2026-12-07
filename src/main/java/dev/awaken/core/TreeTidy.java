package dev.awaken.core;

import com.mojang.serialization.Codec;
import dev.awaken.Awaken;
import dev.awaken.core.api.Trees;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * No tree left floating in new land (SPEC §12, "Trees"). Structures and features cut trees in whatever order the chunks
 * are made, and a chunk decorated later can take the trunk from under a crown that was finished long before, so no step
 * of world generation can see the whole of it. A new overworld chunk is therefore marked, and judged once
 * ({@link Trees#settle}) when it and the eight round it are whole: nothing can write into any of them after that. The
 * mark is saved with the chunk, so one that was unloaded first is judged when it next comes in.
 *
 * <p>A chunk with no mark was made before this and may have been lived in. It is looked at once too, and loses only what
 * shows it was cut from its trunk ({@link Trees#settleCut}).
 */
public final class TreeTidy {
    private TreeTidy() {}

    private static final int NEW = 1, DONE = 2;
    /** Time a tick may spend here (the SPEC header's budget for background work is 3 ms), and chunks looked at for it. */
    private static final long BUDGET_NS = 1_500_000L;
    private static final int LOOKS = 48;

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Awaken.MODID);
    private static final Supplier<AttachmentType<Integer>> TREES = ATTACHMENTS.register("trees",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT.fieldOf("v"), v -> v != 0).build());

    /** The overworld's loaded chunks still to judge (server thread). */
    private static final LongLinkedOpenHashSet WAITING = new LongLinkedOpenHashSet();

    static void init(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
        NeoForge.EVENT_BUS.addListener(TreeTidy::loaded);
        NeoForge.EVENT_BUS.addListener(TreeTidy::unloaded);
        NeoForge.EVENT_BUS.addListener(TreeTidy::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> WAITING.clear());
    }

    /** Only the overworld: the other dimensions hang things in the air on purpose. Never under GameTests, which build their own. */
    private static boolean judged(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD && !(level.getServer() instanceof GameTestServer);
    }

    private static void loaded(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !judged(level)) return;
        LevelChunk chunk = e.getChunk();
        // the chunk's own data only: the level isn't to be touched from this event
        if (e.isNewChunk()) chunk.setData(TREES.get(), NEW);
        Integer state = chunk.getExistingDataOrNull(TREES.get());
        if (state == null || state != DONE) WAITING.add(chunk.getPos().pack());
    }

    private static void unloaded(ChunkEvent.Unload e) {
        if (e.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) WAITING.remove(e.getChunk().getPos().pack());
    }

    private static void tick(ServerTickEvent.Post e) {
        if (WAITING.isEmpty()) return;
        ServerLevel level = e.getServer().overworld();
        long start = System.nanoTime();
        for (int looks = Math.min(LOOKS, WAITING.size()); looks > 0 && System.nanoTime() - start < BUDGET_NS; looks--) {
            long key = WAITING.removeFirstLong();
            int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) continue;                    // gone again: its mark brings it back
            if (!whole(level, cx, cz)) {
                WAITING.add(key);                           // at the edge of the land: to the back of the line
                continue;
            }
            Integer state = chunk.getExistingDataOrNull(TREES.get());
            int taken = state != null && state == NEW ? Trees.settle(level, chunk.getPos()) : Trees.settleCut(level, chunk.getPos());
            chunk.setData(TREES.get(), DONE);
            if (taken > 0) Awaken.LOG.info("[trees] chunk {}, {}: {} floating blocks taken", cx, cz, taken);
        }
    }

    private static boolean whole(ServerLevel level, int cx, int cz) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) if (level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) return false;
        }
        return true;
    }
}
