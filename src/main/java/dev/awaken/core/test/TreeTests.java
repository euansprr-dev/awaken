package dev.awaken.core.test;

import dev.awaken.core.api.Trees;
import dev.awaken.ground.wild.BracketFungusBlock;
import dev.awaken.ground.wild.WildBlocks;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** No part of a tree is left in the air (SPEC §12, "Trees"). */
public final class TreeTests {
    private TreeTests() {}

    private static final int KNOWN = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    static void register() {
        AwakenTests.registerIsolated("trees_nothing_hangs", 40, TreeTests::nothingHangs);
    }

    private static void nothingHangs(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos a = AwakenTests.site(h, new BlockPos(0, 1, 0), new BlockPos(14, 1, 21), Blocks.STONE.defaultBlockState());
        BlockPos cut = a.offset(3, 0, 3), standing = a.offset(11, 0, 3), snag = a.offset(3, 0, 11), hung = a.offset(11, 0, 11), felled = a.offset(3, 0, 18);
        // three trees with leaves that never fall (the Wild Lands'), a dead trunk with fungus, and a bough hung on a chain
        for (BlockPos t : new BlockPos[]{cut, standing, felled}) tree(level, t);
        BlockState bare = Blocks.STRIPPED_OAK_LOG.defaultBlockState();
        for (int y = 1; y <= 8; y++) level.setBlock(snag.above(y), bare, KNOWN);
        level.setBlock(snag.offset(1, 6, 0), WildBlocks.BRACKET_FUNGUS.get().defaultBlockState().setValue(BracketFungusBlock.FACING, Direction.EAST), KNOWN);
        level.setBlock(hung.above(5), bare, KNOWN);
        level.setBlock(hung.above(6), Blocks.IRON_CHAIN.defaultBlockState(), KNOWN);
        // what a village or a monument does: the foot goes and nothing round it is told
        LongArrayList cleared = new LongArrayList();
        for (int y = 1; y <= 4; y++) {
            level.setBlock(cut.above(y), Blocks.AIR.defaultBlockState(), KNOWN);
            level.setBlock(snag.above(y), Blocks.AIR.defaultBlockState(), KNOWN);
            level.setBlock(felled.above(y), Blocks.AIR.defaultBlockState(), KNOWN);
            cleared.add(felled.above(y).asLong());
        }
        // cleared in play: only what touched the cleared blocks is judged
        Trees.cut(level, cleared);
        h.assertTrue(level.getBlockState(felled.above(7)).isAir() && level.getBlockState(felled.offset(2, 7, 0)).isAir(), "a tree cut in play comes down whole");
        h.assertTrue(!level.getBlockState(cut.above(7)).isAir(), "and a cut elsewhere isn't looked at");
        // land that may have been lived in: only what shows it was cut. Leaves set down by hand count rightly
        BlockPos placed = a.offset(11, 9, 18);
        level.setBlock(placed, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), KNOWN);
        for (int cx = a.getX() >> 4; cx <= (a.getX() + 14) >> 4; cx++) {
            for (int cz = a.getZ() >> 4; cz <= (a.getZ() + 21) >> 4; cz++) Trees.settleCut(level, new ChunkPos(cx, cz));
        }
        h.assertTrue(level.getBlockState(cut.offset(2, 7, 0)).isAir(), "in old land a crown cut from its trunk goes");
        h.assertTrue(level.getBlockState(placed).is(Blocks.OAK_LEAVES) && level.getBlockState(snag.above(6)).is(Blocks.STRIPPED_OAK_LOG), "and what shows no cut stays");
        // new land: the chunks are judged once everything has been written
        for (int cx = a.getX() >> 4; cx <= (a.getX() + 14) >> 4; cx++) {
            for (int cz = a.getZ() >> 4; cz <= (a.getZ() + 21) >> 4; cz++) Trees.settle(level, new ChunkPos(cx, cz));
        }
        h.assertTrue(level.getBlockState(cut.above(5)).isAir() && level.getBlockState(placed).isAir(), "in new land every loose piece goes");
        h.assertTrue(level.getBlockState(snag.above(6)).isAir() && level.getBlockState(snag.offset(1, 6, 0)).isAir(), "a dead trunk's top goes, with its fungus");
        h.assertTrue(!level.getBlockState(standing.above(1)).isAir() && !level.getBlockState(standing.offset(2, 7, 0)).isAir(), "a tree on the ground stays");
        h.assertTrue(level.getBlockState(hung.above(5)).is(Blocks.STRIPPED_OAK_LOG), "a bough hung on a chain stays");
        h.succeed();
    }

    /** A trunk six high with a crown of persistent leaves five across round its top. */
    private static void tree(ServerLevel level, BlockPos ground) {
        BlockState leaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true).setValue(LeavesBlock.DISTANCE, 1);
        for (int y = 5; y <= 8; y++) {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(ground.offset(dx, y, dz), leaf, KNOWN);
        }
        for (int y = 1; y <= 6; y++) level.setBlock(ground.above(y), Blocks.OAK_LOG.defaultBlockState(), KNOWN);
    }
}
