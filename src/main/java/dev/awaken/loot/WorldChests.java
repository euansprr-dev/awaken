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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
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
 * From Stage 4 the same look takes the rich chests of vanilla and the other mods ({@link PackTables}, SPEC §73.8), and
 * from Stage 6 every one of them (SPEC §73.10): a village's, a mineshaft's cart, a dungeon's, each half of a double
 * chest, a wreck's under water, and whatever a pack mod's structure holds. Now and then such a chest is a lucky one, a
 * grade or two better than its place.
 */
public final class WorldChests {
    private WorldChests() {}

    /** Chunks looked at per tick: a flight loads land in bursts, and this work can wait a moment. */
    static final int PER_TICK = 6;
    /** With every chest ours the look comes at once: a chest is ours by the time anyone can reach it, however fast they came. */
    static final int PER_TICK_EVERY = 64;
    /**
     * A lucky chest, in ten-thousandths, by the grade its table makes (Worn, Banded, Gilded): one grade better, and two
     * grades better. Each grows by a fifth with every rank of the land. Never past Horned: nothing of another's is Crowned.
     */
    static final int[] LIFT_ONE = {1000, 800, 500}, LIFT_TWO = {100, 100, 0};
    static final double LIFT_PER_RANK = 0.2;
    /** A chest minecart waits this long for its land before it is left a cart. */
    static final int CART_WAIT = 100;
    /** On a cart whose table we took off to make a chest of it: the table and its seed, so a cart saved meanwhile loses nothing. */
    static final String CART_TABLE = "awaken_loot_table", CART_SEED = "awaken_loot_seed";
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

    /** Whether every chest of vanilla's and the other mods' takes our look, not only the rich ones (SPEC §73.10). */
    static boolean every() {
        try {
            return AwakenConfig.LOOT_EVERY_CHEST.get() && PackTables.on();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** What an unopened chest with this table becomes, or null when it stays as it is. */
    static @Nullable Rule ruleOf(Identifier table) {
        return ruleOf(table, null);
    }

    /** The same with the level at hand, so a table nobody listed can be looked at: a chest's own makes a Worn chest. */
    static @Nullable Rule ruleOf(Identifier table, @Nullable ServerLevel level) {
        if (table.getNamespace().equals(Awaken.MODID)) {
            if (!on() || !table.getPath().startsWith("chests/")) return null;
            return OURS.getOrDefault(table.getPath(), PLAIN);
        }
        return every() ? PackTables.any(table, level) : PackTables.promoted(table);
    }

    /**
     * The grade a chest of another's table stands at: its table's, or for a lucky one a grade or two better. Decided by
     * the place and the world's seed alone, so it is the same whoever comes first and whenever.
     */
    static int lifted(int grade, BlockPos pos, long worldSeed, int rank) {
        if (grade < 1 || grade > 3) return grade;
        long h = (pos.asLong() ^ worldSeed) * 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        int x = (int) Math.floorMod(h, 10000L);
        double k = 1 + LIFT_PER_RANK * Math.max(0, Math.min(5, rank));
        int two = (int) Math.round(LIFT_TWO[grade - 1] * k), one = (int) Math.round(LIFT_ONE[grade - 1] * k);
        if (x < two) return Math.min(4, grade + 2);
        if (x < two + one) return Math.min(4, grade + 1);
        return grade;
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
        // a chunk loads in the middle of the level's own work: its chests are looked at when the tick ends
        QUEUES.computeIfAbsent(level.dimension(), k -> new LongArrayFIFOQueue()).enqueue(e.getChunk().getPos().pack());
    }

    static void tick(ServerTickEvent.Post e) {
        if (!CARTS.isEmpty()) carts(e.getServer());
        if (QUEUES.isEmpty()) return;
        MinecraftServer server = e.getServer();
        int budget = every() ? PER_TICK_EVERY : PER_TICK;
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
        CARTS.clear();
    }

    /** Turns every unopened chest in the chunk whose table has a rule into a graded chest; says how many. */
    static int scan(ServerLevel level, LevelChunk chunk) {
        List<RandomizableContainerBlockEntity> found = null;
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (!(be instanceof RandomizableContainerBlockEntity rc) || rc.getLootTable() == null || ruleOf(rc.getLootTable().identifier(), level) == null) continue;
            if (found == null) found = new ArrayList<>(2);
            found.add(rc);
        }
        if (found == null) return 0;
        // which halves are the lower of a pair is settled before anything changes: the first half to change makes the other a single chest
        boolean[] lower = new boolean[found.size()];
        for (int i = 0; i < lower.length; i++) lower[i] = lowerHalf(level, found.get(i));
        int n = 0;
        for (int i = 0; i < lower.length; i++) if (convert(level, found.get(i), lower[i])) n++;
        return n;
    }

    /** The right half of a double chest whose other half holds a table too: it stands a grade lower, so a pair is not two of the best. */
    private static boolean lowerHalf(ServerLevel level, RandomizableContainerBlockEntity rc) {
        BlockState state = rc.getBlockState();
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) != ChestType.RIGHT) return false;
        BlockPos other = rc.getBlockPos().relative(ChestBlock.getConnectedDirection(state));
        return level.isLoaded(other) && level.getBlockEntity(other) instanceof RandomizableContainerBlockEntity pair && pair.getLootTable() != null;
    }

    /**
     * One chest: the same place and facing, the table and its seed kept. With every chest ours (SPEC §73.10) a chest
     * under water keeps its water and each half of a double chest becomes a chest of its own, the right half a grade
     * lower so a pair is not two of the best; without it both stay as they are.
     */
    static boolean convert(ServerLevel level, RandomizableContainerBlockEntity rc) {
        return convert(level, rc, lowerHalf(level, rc));
    }

    private static boolean convert(ServerLevel level, RandomizableContainerBlockEntity rc, boolean lower) {
        ResourceKey<net.minecraft.world.level.storage.loot.LootTable> key = rc.getLootTable();
        if (key == null) return false;
        Rule rule = ruleOf(key.identifier(), level);
        BlockPos pos = rc.getBlockPos();
        BlockState old = rc.getBlockState();
        boolean every = every(), ours = key.identifier().getNamespace().equals(Awaken.MODID);
        boolean water = old.hasProperty(BlockStateProperties.WATERLOGGED) && old.getValue(BlockStateProperties.WATERLOGGED);
        ChestType type = old.hasProperty(ChestBlock.TYPE) ? old.getValue(ChestBlock.TYPE) : ChestType.SINGLE;
        if (rule == null || !every && (water || type != ChestType.SINGLE)) return false;
        // a chest Lootr made its own (in a world played before it was kept off ours) keeps its table for good: nothing says whether anyone has opened it
        if (BuiltInRegistries.BLOCK.getKey(old.getBlock()).getNamespace().equals("lootr")) return false;
        // another mod's table: only a plain chest changes; a trapped one is somebody's trap, a barrel is part of a room
        if (!ours && (!(old.getBlock() instanceof ChestBlock) || old.getBlock() instanceof TrappedChestBlock)) return false;
        Direction facing = Direction.NORTH;
        if (old.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) facing = old.getValue(BlockStateProperties.HORIZONTAL_FACING);
        else if (old.hasProperty(BlockStateProperties.FACING) && old.getValue(BlockStateProperties.FACING).getAxis().isHorizontal()) facing = old.getValue(BlockStateProperties.FACING);
        long seed = rc.getLootTableSeed();
        // with no table left there is nothing in it to spill when the block changes
        rc.setLootTable(null);
        level.removeBlockEntity(pos);
        int rank = rule.rank() >= 0 ? rule.rank() : rankAt(level, pos);
        int made = rule.gradeAt(pos), grade = made;
        if (!ours && every) grade = lower ? Math.max(1, made - 1) : lifted(made, pos, level.getSeed(), rank);
        return stand(level, pos, grade, facing, water, key.identifier(), seed, rank, rule.deed(), grade > made);
    }

    /** Stands the graded chest and says what it holds. A great chest is always sealed by something: one nobody gave a deed is guarded. */
    private static boolean stand(ServerLevel level, BlockPos pos, int grade, Direction facing, boolean water, Identifier table, long seed, int rank, String deed,
                                 boolean lifted) {
        level.setBlock(pos, Chests.INSTANCE.chest(grade, facing).setValue(GradedChestBlock.WATERLOGGED, water), Block.UPDATE_CLIENTS);
        GradedChestBlockEntity c = Chests.at(level, pos);
        if (c == null) return false;
        c.setUp(Chests.WORLD, table.toString(), seed, rank, "", deed.isEmpty() && grade >= 4 ? Deeds.GUARDED : deed);
        c.lifted = lifted;
        return true;
    }

    // ---- chest minecarts (SPEC §73.10) -------------------------------------------------------------------------------------

    private record Cart(MinecartChest cart, Identifier table, long seed, long since) {}

    private static final List<Cart> CARTS = new ArrayList<>();

    /**
     * A chest minecart with a table nobody has opened comes into the world (a mineshaft's): it will be a graded chest
     * where it stands. Its table is taken off at once, so nothing else takes the cart for its own, and written on the
     * cart, so a cart that is saved before the chest stands still has it. The chest is stood when the tick ends: a cart
     * arrives in the middle of its chunk's loading, where no block may be set.
     */
    static void onJoin(EntityJoinLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof MinecartChest cart) || cart.getType() != EntityTypes.CHEST_MINECART) return;
        CompoundTag kept = cart.getPersistentData();
        Identifier table = cart.getContainerLootTable() != null ? cart.getContainerLootTable().identifier()
                : kept.getString(CART_TABLE).map(Identifier::tryParse).orElse(null);
        if (table == null) return;
        long seed = cart.getContainerLootTable() != null ? cart.getContainerLootTableSeed() : kept.getLongOr(CART_SEED, 0L);
        if (!every() || LootApi.sideOf(level) != null || ruleOf(table, level) == null || table.getNamespace().equals(Awaken.MODID)) {
            restore(cart, table, seed); // a cart we once took the table off, and now leave alone
            return;
        }
        kept.putString(CART_TABLE, table.toString());
        kept.putLong(CART_SEED, seed);
        cart.setContainerLootTable(null);
        CARTS.add(new Cart(cart, table, seed, level.getGameTime()));
    }

    private static void restore(MinecartChest cart, Identifier table, long seed) {
        if (cart.getContainerLootTable() == null) {
            cart.setContainerLootTable(ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE, table));
            cart.setContainerLootTableSeed(seed);
        }
        cart.getPersistentData().remove(CART_TABLE);
        cart.getPersistentData().remove(CART_SEED);
    }

    static void carts(MinecraftServer server) {
        for (int i = CARTS.size() - 1; i >= 0; i--) {
            Cart c = CARTS.get(i);
            MinecartChest cart = c.cart();
            // gone with its chunk before the chest could stand: the table is written on it, and it is met again when it comes back
            if (cart.isRemoved() || !(cart.level() instanceof ServerLevel level)) {
                CARTS.remove(i);
                continue;
            }
            BlockPos pos = cart.blockPosition();
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                if (level.getGameTime() - c.since() > CART_WAIT) {
                    restore(cart, c.table(), c.seed());
                    CARTS.remove(i);
                }
                continue;
            }
            CARTS.remove(i);
            if (!stand(level, cart, c)) restore(cart, c.table(), c.seed());
        }
    }

    /** The cart becomes a chest on its own block: on the rail it stood on, or on the floor. A cart in the air or in something stays a cart. */
    private static boolean stand(ServerLevel level, MinecartChest cart, Cart c) {
        Rule rule = ruleOf(c.table(), level);
        BlockPos pos = cart.blockPosition();
        BlockState at = level.getBlockState(pos);
        boolean rail = at.getBlock() instanceof BaseRailBlock;
        if (rule == null || !rail && !at.canBeReplaced() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false;
        boolean water = level.getFluidState(pos).getType() == Fluids.WATER;
        if (!water && !level.getFluidState(pos).isEmpty()) return false;
        Direction facing = null;
        if (rail) {
            // along the track, towards whichever end is open: that is the way somebody comes
            RailShape shape = ((BaseRailBlock) at.getBlock()).getRailDirection(at, level, pos, null);
            Direction a = shape == RailShape.EAST_WEST || shape == RailShape.ASCENDING_EAST || shape == RailShape.ASCENDING_WEST ? Direction.EAST : Direction.SOUTH;
            boolean flip = (pos.asLong() * 0x9E3779B97F4A7C15L >>> 41 & 1) == 1;
            facing = open(level, pos, flip ? a.getOpposite() : a) ? (flip ? a.getOpposite() : a) : open(level, pos, flip ? a : a.getOpposite()) ? (flip ? a : a.getOpposite()) : null;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) if (facing == null && open(level, pos, d)) facing = d;
        if (facing == null) facing = Direction.NORTH;
        int rank = rule.rank() >= 0 ? rule.rank() : rankAt(level, pos);
        int made = rule.gradeAt(pos), grade = lifted(made, pos, level.getSeed(), rank);
        if (!stand(level, pos, grade, facing, water, c.table(), c.seed(), rank, rule.deed(), grade > made)) return false;
        cart.getPersistentData().remove(CART_TABLE);
        cart.discard();
        return true;
    }

    private static boolean open(ServerLevel level, BlockPos pos, Direction d) {
        BlockState s = level.getBlockState(pos.relative(d));
        return s.canBeReplaced() || s.getBlock() instanceof BaseRailBlock;
    }
}
