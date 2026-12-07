package dev.awaken.loot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A chest of one of the five grades (SPEC §73.2). The grade is in the block state, so the body's shape and its light
 * are the same for everyone; what is inside, and whether its lid stands open, is each player's own. It stands under
 * water as a chest does (a wreck's, a sunken ruin's). A great chest never breaks; a Worn or Banded one out in the world
 * can be cleared away once everyone here has opened theirs (SPEC §73.10).
 */
public final class GradedChestBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final IntegerProperty GRADE = IntegerProperty.create("grade", 1, 5);
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    /** A plain chest's hardness: what clearing one away takes. */
    static final float CLEAR_HARDNESS = 2.5F;
    /**
     * The chests this client was told its player may clear away now (the server decides; this only lets the hand start).
     * Written by the client's chest views, never on a server.
     */
    public static final java.util.Set<BlockPos> CLEARABLE = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final VoxelShape LOW = Block.box(1, 0, 1, 15, 13, 15);
    private static final VoxelShape TALL = Block.box(1, 0, 1, 15, 15, 15);
    private static final VoxelShape PLINTH = Block.box(0, 0, 0, 16, 16, 16);

    public GradedChestBlock(BlockBehaviour.Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(GRADE, 1).setValue(FACING, Direction.NORTH).setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(GRADE, FACING, WATERLOGGED);
    }

    public static Grade grade(BlockState state) {
        return Grade.of(state.getValue(GRADE));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite())
                .setValue(WATERLOGGED, ctx.getLevel().getFluidState(ctx.getClickedPos()).getType() == Fluids.WATER);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighbourPos,
                                     BlockState neighbour, RandomSource random) {
        if (state.getValue(WATERLOGGED)) ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, level, ticks, pos, direction, neighbourPos, neighbour, random);
    }

    /** Nothing for a great chest or one that is still somebody's to open; a plain chest's pace for one that can be cleared away. */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (state.getValue(GRADE) > 2) return 0F;
        boolean can = player instanceof ServerPlayer sp ? Chests.clearable(sp, pos) : CLEARABLE.contains(pos);
        return can ? player.getDestroySpeed(state, pos) / CLEAR_HARDNESS / 30F : 0F;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        // cleared away by hand: what anybody left in it falls out (a creative hand takes it away whole, as it always could)
        if (level instanceof ServerLevel server && !player.hasInfiniteMaterials()) Chests.cleared(server, pos);
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int g = state.getValue(GRADE);
        return g == 5 ? PLINTH : g >= 3 ? TALL : LOW;
    }

    @Override
    protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GradedChestBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) Chests.use(sp, pos);
        return InteractionResult.SUCCESS;
    }
}
