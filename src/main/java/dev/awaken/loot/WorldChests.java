package dev.awaken.loot;

import dev.awaken.Awaken;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.api.LootApi;
import dev.awaken.living.region.RegionMap;
import dev.awaken.living.region.RegionService;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The world's chests (SPEC §73.6). Our own places set plain chests with a loot table of ours; when their land loads, a
 * chest nobody has opened yet becomes a graded chest that keeps the table and gives each player their own share of it.
 * The grade follows the table, so the place decides it; a chest somebody already opened stays what it was. Nothing is
 * stamped on the chunk: a second look finds nothing left to change, and a stamp would write every chunk out again.
 * From Stage 4 the same look takes the rich chests of vanilla and the other mods ({@link PackTables}, SPEC §73.8).
 */
public final class WorldChests {
    private WorldChests() {}

    /** Chunks looked at per tick: a flight loads land in bursts, and this work can wait a moment. */
    static final int PER_TICK = 6;
    /** The rank a place outside the mapped land counts as: the Nether C, the End A, anywhere else (the Halo) B. */
    static final int FAR_RANK = 3, NETHER_RANK = 2, END_RANK = 4;
    public static final String CLIMB = "climb";

    /** What a table's chest becomes: the grade, a second grade it is this many times in a hundred, a rank the table itself names (-1: the land's), a deed. */
    record Rule(int grade, int other, int otherPercent, int rank, String deed) {
        static Rule of(int grade) {
            return new Rule(grade, grade, 0, -1, "");
        }

        Rule deed(String deed) {
            return new Rule(grade, other, otherPercent, rank, deed);
        }

        Rule rank(int rank) {
            return new Rule(grade, other, otherPercent, rank, deed);
        }

        int gradeAt(BlockPos pos) {
            return otherPercent > 0 && Math.floorMod(pos.asLong() * 0x9E3779B97F4A7C15L >>> 40, 100) < otherPercent ? other : grade;
        }
    }

    /** Our own tables by path (SPEC §73.6's table). A table of ours that is not listed makes a Worn chest, one in four a Banded one. */
    private static final Map<String, Rule> OURS = new HashMap<>();
    private static final Rule PLAIN = new Rule(1, 2, 25, -1, "");

    static {
        OURS.put("chests/landmark_outer", new Rule(1, 2, 30, -1, ""));
        for (int rank = 0; rank <= 5; rank++) OURS.put("chests/living/secret_" + rank, Rule.of(1 + rank / 2).rank(rank));
        OURS.put("chests/delve/grotto_cache", Rule.of(3));
        OURS.put("chests/precursor_spawn_antechamber", Rule.of(2));
        OURS.put("chests/precursor_spawn_vault", Rule.of(3));
        OURS.put("chests/precursor_vault", Rule.of(3));
        OURS.put("chests/precursor_monolith", Rule.of(3));
        OURS.put("chests/precursor_ocean", Rule.of(3));
        // a climb's cache: Gilded, shut to whoever built their way up, a Horned prize behind its inner seal for whoever the line carried
        OURS.put("chests/precursor_spire", Rule.of(3).deed(CLIMB));
        OURS.put("chests/precursor_sky", Rule.of(3).deed(CLIMB));
        OURS.put("chests/halo_cache", Rule.of(4).deed(Deeds.GUARDED));
    }

    static boolean on() {
        try {
            return AwakenConfig.LOOT_WORLD_CHESTS.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** What an unopened chest with this table becomes, or null when it stays as it is. */
    static @Nullable Rule ruleOf(Identifier table) {
        if (table.getNamespace().equals(Awaken.MODID)) {
            if (!on() || !table.getPath().startsWith("chests/")) return null;
            return OURS.getOrDefault(table.getPath(), PLAIN);
        }
        return PackTables.promoted(table);
    }

    /** The land's rank at a place, 0 E to 5 S: the region's own where the land is mapped. */
    static int rankAt(ServerLevel level, BlockPos pos) {
        if (level.dimension() == Level.NETHER) return NETHER_RANK;
        if (level.dimension() == Level.END) return END_RANK;
        if (level.dimension() != Level.OVERWORLD) return FAR_RANK;
        RegionMap map = RegionService.mapIfReady(level.getServer());
        return map == null ? 0 : Math.max(0, Math.min(5, RegionMap.rankOf(map.levelAt(pos.getX(), pos.getZ()))));
    }

    // ---- the look at each chunk as it loads -------------------------------------------------------------------------------

    private static final Map<ResourceKey<Level>, LongArrayFIFOQueue> QUEUES = new HashMap<>();

    static void onLoad(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.getChunk().getBlockEntities().isEmpty() || LootApi.sideOf(level) != null) return;
        if (!on() && !PackTables.on()) return;
        QUEUES.computeIfAbsent(level.dimension(), k -> new LongArrayFIFOQueue()).enqueue(e.getChunk().getPos().pack());
    }

    static void tick(ServerTickEvent.Post e) {
        if (QUEUES.isEmpty()) return;
        MinecraftServer server = e.getServer();
        int budget = PER_TICK;
        for (var q : QUEUES.entrySet()) {
            ServerLevel level = server.getLevel(q.getKey());
            LongArrayFIFOQueue queue = q.getValue();
            if (level == null) {
                queue.clear();
                continue;
            }
            while (budget > 0 && !queue.isEmpty()) {
                long at = queue.dequeueLong();
                budget--;
                // gone again already: it is looked at the next time it loads
                LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(at), ChunkPos.getZ(at));
                if (chunk != null) scan(level, chunk);
            }
        }
    }

    static void reset() {
        QUEUES.clear();
    }

    /** Turns every unopened chest in the chunk whose table has a rule into a graded chest; says how many. */
    static int scan(ServerLevel level, LevelChunk chunk) {
        List<RandomizableContainerBlockEntity> found = null;
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (!(be instanceof RandomizableContainerBlockEntity rc) || rc.getLootTable() == null || ruleOf(rc.getLootTable().identifier()) == null) continue;
            if (found == null) found = new ArrayList<>(2);
            found.add(rc);
        }
        if (found == null) return 0;
        int n = 0;
        for (RandomizableContainerBlockEntity rc : found) if (convert(level, rc)) n++;
        return n;
    }

    /** One chest: the same place and facing, the table and its seed kept. A double chest or one under water stays as it is. */
    static boolean convert(ServerLevel level, RandomizableContainerBlockEntity rc) {
        ResourceKey<net.minecraft.world.level.storage.loot.LootTable> key = rc.getLootTable();
        if (key == null) return false;
        Rule rule = ruleOf(key.identifier());
        BlockPos pos = rc.getBlockPos();
        BlockState old = rc.getBlockState();
        if (rule == null || old.hasProperty(BlockStateProperties.WATERLOGGED) && old.getValue(BlockStateProperties.WATERLOGGED)) return false;
        if (old.hasProperty(ChestBlock.TYPE) && old.getValue(ChestBlock.TYPE) != ChestType.SINGLE) return false;
        // a chest Lootr already made its own keeps its table for good: nothing says whether anyone has opened it
        if (BuiltInRegistries.BLOCK.getKey(old.getBlock()).getNamespace().equals("lootr")) return false;
        // another mod's table: only a plain chest changes; a trapped one is somebody's trap, a barrel is part of a room
        if (!key.identifier().getNamespace().equals(Awaken.MODID) && (!(old.getBlock() instanceof ChestBlock) || old.getBlock() instanceof TrappedChestBlock)) return false;
        Direction facing = Direction.NORTH;
        if (old.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) facing = old.getValue(BlockStateProperties.HORIZONTAL_FACING);
        else if (old.hasProperty(BlockStateProperties.FACING) && old.getValue(BlockStateProperties.FACING).getAxis().isHorizontal()) facing = old.getValue(BlockStateProperties.FACING);
        long seed = rc.getLootTableSeed();
        // with no table left there is nothing in it to spill when the block changes
        rc.setLootTable(null);
        level.removeBlockEntity(pos);
        int grade = rule.gradeAt(pos);
        level.setBlock(pos, Chests.INSTANCE.chest(grade, facing), Block.UPDATE_CLIENTS);
        GradedChestBlockEntity c = Chests.at(level, pos);
        if (c == null) return false;
        String deed = rule.deed().isEmpty() && grade >= 4 ? Deeds.GUARDED : rule.deed(); // a great chest is always sealed by something
        c.setUp(Chests.WORLD, key.identifier().toString(), seed, rule.rank() >= 0 ? rule.rank() : rankAt(level, pos), "", deed);
        return true;
    }
}
