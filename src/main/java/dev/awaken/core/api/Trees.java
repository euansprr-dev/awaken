package dev.awaken.core.api;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChainBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Nothing leaves part of a tree in the air (SPEC §12, "Trees"). One rule for everything that cuts one: a <b>piece</b> is the
 * logs and leaves that touch each other (faces, edges and corners), and it stands if any block of it rests on, or sits
 * against, something that can hold it up: the ground, or anything built (a wall, a fence, a chain, a lantern). A piece
 * that touches nothing of the kind goes, with what grew on it. Whose tree it was and what cut it make no difference.
 *
 * <p>{@link #settle} judges what a chunk holds (every new overworld chunk, once, by {@code core.TreeTidy});
 * {@link #cut} judges only what touched blocks just cleared, for whoever clears land while the world is played.
 * Server thread; never loads a chunk: a piece that runs into one that isn't there is taken to stand.
 */
public final class Trees {
    private Trees() {}

    /** Blocks of a module's own that are meant to hang with nothing under them. */
    @FunctionalInterface
    public interface Cells {
        boolean at(int x, int y, int z);
    }

    /** What a module keeps in a chunk, or null for nothing there. Asked only when a piece there would go. */
    @FunctionalInterface
    public interface Keeper {
        @Nullable Cells in(ServerLevel level, ChunkPos chunk);
    }

    private static final List<Keeper> KEEPERS = new CopyOnWriteArrayList<>();

    /** A piece with a block a keeper claims is left whole. */
    public static void keep(Keeper keeper) {
        KEEPERS.add(keeper);
    }

    /** A piece bigger than this is taken to stand (no loose piece is anywhere near it). */
    private static final int LARGEST = 40_000;
    /** Under the sea by more than this nothing is judged: floating trees are a thing of the open sky. */
    private static final int BELOW_SEA = 8;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** A tree's wood: its logs, the heart in a pale oak's trunk and a mangrove's roots. */
    public static boolean wood(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(Blocks.CREAKING_HEART) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS);
    }

    /** A block of a tree: wood, leaves, or the nest that hangs in them. */
    public static boolean part(BlockState s) {
        return !s.isAir() && (s.is(BlockTags.LEAVES) || s.is(Blocks.BEE_NEST) || wood(s));
    }

    /**
     * Whether a block can hold a tree up: solid ground or anything built. Not air or water, not what grows (plants, bamboo,
     * cocoa, hanging moss, fungus on bark), not snow lying on a crown.
     */
    public static boolean holds(BlockState s) {
        if (s.isAir() || part(s) || s.canBeReplaced()) return false;
        Block b = s.getBlock();
        if (b instanceof LiquidBlock || b instanceof VegetationBlock || b instanceof BambooStalkBlock || b instanceof CocoaBlock || b == Blocks.SNOW) return false;
        return s.isSolid() || s.hasBlockEntity() || b instanceof LanternBlock || b instanceof ChainBlock;
    }

    /** Takes every loose piece with a block in this chunk (and the rest of it, over the edge). Returns the blocks taken. */
    public static int settle(ServerLevel level, ChunkPos pos) {
        return settle(level, pos, new Walk(level, false));
    }

    /**
     * For land that may have been lived in: takes only the loose pieces that carry proof they were cut
     * ({@link #cutFromItsTrunk}). Leaves anyone has set down record their distance rightly, so they never do.
     */
    public static int settleCut(ServerLevel level, ChunkPos pos) {
        return settle(level, pos, new Walk(level, true));
    }

    private static int settle(ServerLevel level, ChunkPos pos, Walk walk) {
        LevelChunk chunk = walk.chunk(pos.x(), pos.z());
        if (chunk == null) return 0;
        int first = Math.max(0, chunk.getSectionIndex(Math.max(chunk.getMinY(), level.getSeaLevel() - BELOW_SEA)));
        int taken = 0;
        for (int si = first; si < chunk.getSectionsCount(); si++) {
            LevelChunkSection section = chunk.getSection(si);
            if (section.hasOnlyAir() || !section.maybeHas(Trees::part)) continue;
            int by = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(si));
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (part(section.getBlockState(lx, ly, lz))) {
                            taken += walk.judge(BlockPos.asLong(pos.getMinBlockX() + lx, by + ly, pos.getMinBlockZ() + lz));
                        }
                    }
                }
            }
        }
        return taken;
    }

    /**
     * After clearing blocks in a world already being played: takes the loose pieces that touched them, and nothing else
     * (so nothing anyone hung somewhere on purpose is looked at). Returns the blocks taken.
     */
    public static int cut(ServerLevel level, LongList cleared) {
        Walk walk = new Walk(level, false);
        int taken = 0;
        for (int i = 0; i < cleared.size(); i++) {
            long c = cleared.getLong(i);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long n = BlockPos.offset(c, dx, dy, dz);
                        BlockState s = walk.state(n);
                        if (s != null && part(s)) taken += walk.judge(n);
                    }
                }
            }
        }
        return taken;
    }

    /** One look round: what's already known to stand, and the chunks read. */
    private static final class Walk {
        private final ServerLevel level;
        private final LongOpenHashSet standing = new LongOpenHashSet();
        private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
        private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        /** Only pieces that show they were cut. */
        private final boolean proven;

        Walk(ServerLevel level, boolean proven) {
            this.level = level;
            this.proven = proven;
        }

        @Nullable LevelChunk chunk(int cx, int cz) {
            long key = ChunkPos.pack(cx, cz);
            LevelChunk c = this.chunks.get(key);
            if (c == null) {
                c = this.level.getChunkSource().getChunkNow(cx, cz);
                if (c != null) this.chunks.put(key, c);
            }
            return c;
        }

        /** The block there, or null where the chunk isn't. */
        @Nullable BlockState state(long pos) {
            this.m.set(pos);
            LevelChunk c = chunk(this.m.getX() >> 4, this.m.getZ() >> 4);
            return c == null ? null : c.getBlockState(this.m);
        }

        /** Whether something holds the tree block here up (or may, past what can be read). */
        private boolean held(long pos, boolean wooden) {
            if (BlockPos.getY(pos) <= this.level.getMinY()) return true;
            for (Direction side : Direction.values()) {
                BlockState n = state(BlockPos.offset(pos, side));
                if (n == null || holds(n)) return true;
                // a fallen trunk may lie on water
                if (wooden && side == Direction.DOWN && !n.getFluidState().isEmpty() && !part(n)) return true;
            }
            return false;
        }

        /** Walks the piece this tree block belongs to, and takes it if nothing holds any of it. */
        int judge(long start) {
            if (this.standing.contains(start)) return 0;
            LongOpenHashSet piece = new LongOpenHashSet();
            LongArrayList open = new LongArrayList();
            piece.add(start);
            open.add(start);
            while (!open.isEmpty()) {
                long p = open.removeLong(open.size() - 1);
                BlockState here = state(p);
                if (here == null || held(p, wood(here))) return stands(piece);
                // downward last onto the stack, so first off it: the ground is found in a few steps
                for (int dy = 1; dy >= -1; dy--) {
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long n = BlockPos.offset(p, dx, dy, dz);
                            if (this.standing.contains(n)) return stands(piece);
                            if (piece.contains(n)) continue;
                            BlockState s = state(n);
                            if (s == null) return stands(piece);
                            if (!part(s)) continue;
                            piece.add(n);
                            open.add(n);
                        }
                    }
                }
                if (piece.size() > LARGEST) return stands(piece);
            }
            if (this.proven && !cutFromItsTrunk(piece) || kept(piece)) return stands(piece);
            return take(piece);
        }

        /**
         * Whether some leaf of the piece records a log nearer than anything round it allows: it was beside one, which went
         * without the leaf being told (world generation and quiet clearing tell nothing). Any change made in play tells
         * its neighbours, which then count again, so nothing placed or trimmed by hand reads this way.
         */
        private boolean cutFromItsTrunk(LongOpenHashSet piece) {
            for (long p : piece) {
                BlockState s = state(p);
                if (s == null || !(s.getBlock() instanceof LeavesBlock)) continue;
                int says = s.getValue(LeavesBlock.DISTANCE);
                if (says >= LeavesBlock.DECAY_DISTANCE) continue;
                int allows = LeavesBlock.DECAY_DISTANCE;
                for (Direction side : Direction.values()) {
                    BlockState n = state(BlockPos.offset(p, side));
                    if (n != null) allows = Math.min(allows, LeavesBlock.getOptionalDistanceAt(n).orElse(LeavesBlock.DECAY_DISTANCE) + 1);
                }
                if (says < allows) return true;
            }
            return false;
        }

        private int stands(LongOpenHashSet piece) {
            this.standing.addAll(piece);
            return 0;
        }

        private boolean kept(LongOpenHashSet piece) {
            if (KEEPERS.isEmpty()) return false;
            Long2ObjectOpenHashMap<LongArrayList> byChunk = new Long2ObjectOpenHashMap<>();
            for (long p : piece) {
                long key = ChunkPos.pack(BlockPos.getX(p) >> 4, BlockPos.getZ(p) >> 4);
                byChunk.computeIfAbsent(key, k -> new LongArrayList()).add(p);
            }
            for (var e : byChunk.long2ObjectEntrySet()) {
                ChunkPos at = new ChunkPos(ChunkPos.getX(e.getLongKey()), ChunkPos.getZ(e.getLongKey()));
                for (Keeper keeper : KEEPERS) {
                    Cells cells = keeper.in(this.level, at);
                    if (cells == null) continue;
                    LongArrayList list = e.getValue();
                    for (int i = 0; i < list.size(); i++) {
                        long p = list.getLong(i);
                        if (cells.at(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p))) return true;
                    }
                }
            }
            return false;
        }

        private int take(LongOpenHashSet piece) {
            LongArrayList gone = new LongArrayList(piece.size());
            for (long p : piece) {
                BlockState s = state(p);
                if (s == null) continue;
                this.level.setBlock(this.m.set(p), s.getFluidState().createLegacyBlock(), FLAGS);
                gone.add(p);
            }
            int taken = gone.size();
            // nothing told what grew on it: vines, snow, hanging moss, cocoa, fungus on bark
            for (int i = 0; i < gone.size(); i++) {
                for (Direction side : Direction.values()) {
                    long q = BlockPos.offset(gone.getLong(i), side);
                    BlockState s = state(q);
                    if (s == null || s.isAir() || part(s)) continue;
                    BlockPos at = BlockPos.of(q);
                    BlockState now = !s.canSurvive(this.level, at) ? s.getFluidState().createLegacyBlock()
                            : s.is(Blocks.VINE) ? Block.updateFromNeighbourShapes(s, this.level, at) : s;
                    if (now == s) continue;
                    this.level.setBlock(at, now, FLAGS);
                    if (!now.is(Blocks.VINE)) {
                        gone.add(q);
                        taken++;
                    }
                }
            }
            return taken;
        }
    }
}
