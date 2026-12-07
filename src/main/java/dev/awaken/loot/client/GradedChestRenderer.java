package dev.awaken.loot.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.awaken.loot.Grade;
import dev.awaken.loot.GradedChestBlock;
import dev.awaken.loot.GradedChestBlockEntity;
import dev.awaken.loot.LootContent;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The moving parts of a graded chest (SPEC §73.2): its lid on a hinge, the lit seam of the great three, the Horned
 * chest's two horns, the Crowned chest's five tines and the seal shard that turns above it, and the prize that rises
 * at the end of an opening moment. The body is the block's own model. Every part is a voxel model made by
 * {@code tools/art/specs/loot_chests.py}, drawn in the chest's own block space, so nothing leaves the texel grid
 * until it moves. What is shown is this viewer's chest: shut and lit until they open it, whoever else has.
 */
public final class GradedChestRenderer implements BlockEntityRenderer<GradedChestBlockEntity, GradedChestRenderer.State> {
    /** Where the lid hinges, in texels of the block, per grade: the body's top at its back edge. */
    private static final float[] HINGE_Y = {8, 9, 10, 10, 11};
    private static final float HINGE_Z = 14;
    /** How far a lid stands open. */
    private static final float OPEN = 62F;
    /** The horns' bases on the Horned lid, and the turn each gives when it unlocks. */
    private static final float HORN_X = 2, HORN_Y = 14, HORN_TURN = 22.5F;
    /** The Crowned lid's tines: where each stands, the order they lift in, and how far. */
    private static final float[] TINE_X = {2, 5, 8, 11, 14};
    private static final float[] TINE_Y = {16, 17, 18, 17, 16};
    private static final int[] TINE_ORDER = {0, 4, 1, 3, 2};
    private static final float TINE_LIFT = 2;
    /** The seal shard hangs this high over the Crowned chest (texels of the block). */
    private static final float SHARD_Y = 29;

    public static final class State extends BlockEntityRenderState {
        final ItemStackRenderState lid = new ItemStackRenderState();
        final ItemStackRenderState seam = new ItemStackRenderState();
        final ItemStackRenderState part = new ItemStackRenderState();
        final ItemStackRenderState shard = new ItemStackRenderState();
        final ItemStackRenderState prize = new ItemStackRenderState();
        Direction facing = Direction.NORTH;
        int grade = 1;
        /** Lid 0 shut to 1 open; the viewer's own moment 0 to 1, or -1 with none; whether the chest is opened for them. */
        float open, moment;
        boolean opened, hasPrize;
        float age;
        int seamLight;
    }

    private final ItemModelResolver items;

    public GradedChestRenderer(BlockEntityRendererProvider.Context ctx) {
        this.items = ctx.itemModelResolver();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public AABB getRenderBoundingBox(GradedChestBlockEntity be) {
        // horns, tines and the shard stand above the block; an open lid leans out behind it
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 0.5, p.getY(), p.getZ() - 0.5, p.getX() + 1.5, p.getY() + 2.5, p.getZ() + 1.5);
    }

    @Override
    public void extractRenderState(GradedChestBlockEntity be, State state, float partialTicks, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay crumbling) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTicks, camera, crumbling);
        BlockPos pos = be.getBlockPos();
        Grade grade = be.grade();
        state.grade = grade.level;
        state.facing = be.getBlockState().getValue(GradedChestBlock.FACING);
        ChestViews.want(pos);
        ChestViews.State seen = ChestViews.state(pos);
        ChestViews.Moment m = ChestViews.moment(pos);
        state.opened = seen != null && seen.opened();
        state.open = ChestViews.lid(pos, partialTicks);
        state.moment = m != null && m.mine() ? m.progress(partialTicks) : -1F;
        state.age = ChestViews.now() + partialTicks;
        int seed = (int) pos.asLong();
        var level = be.getLevel();
        items.updateForTopItem(state.lid, new ItemStack(LootContent.LIDS[grade.level - 1].get()), ItemDisplayContext.FIXED, level, null, seed);

        // the seam is lit until this viewer's lid lifts
        boolean lit = grade.great() && state.open < 0.05F;
        if (lit) {
            if (grade.level >= 4 && !state.opened) ChestHum.lit(pos);
            items.updateForTopItem(state.seam, new ItemStack(LootContent.SEAMS[grade.level - 3].get()), ItemDisplayContext.FIXED, level, null, seed);
            float glow = switch (grade) {
                case HORNED -> 11.5F + 3.5F * (float) Math.sin(state.age * 0.09F); // it breathes
                case CROWNED -> 14F + (float) Math.sin(state.age * 0.31F);
                default -> 12F;
            };
            if (state.moment >= 0F) glow = Math.max(glow, 9F + 6F * Math.min(1F, state.moment / 0.5F)); // the light gathers under the hand
            state.seamLight = LightCoordsUtil.pack(Math.clamp(Math.round(glow), 0, 15), LightCoordsUtil.sky(state.lightCoords));
        } else {
            state.seam.clear();
        }

        if (grade == Grade.HORNED) items.updateForTopItem(state.part, new ItemStack(LootContent.HORN.get()), ItemDisplayContext.FIXED, level, null, seed);
        else if (grade == Grade.CROWNED) items.updateForTopItem(state.part, new ItemStack(LootContent.TINE.get()), ItemDisplayContext.FIXED, level, null, seed);
        else state.part.clear();

        // the shard hangs over a Crowned chest nobody here has opened, and breaks as the moment begins
        if (grade == Grade.CROWNED && !state.opened && (state.moment < 0F || state.moment < 0.2F)) {
            items.updateForTopItem(state.shard, new ItemStack(LootContent.SHARD.get()), ItemDisplayContext.FIXED, level, null, seed);
        } else {
            state.shard.clear();
        }

        state.hasPrize = m != null && m.mine() && !m.prize().isEmpty() && state.moment >= 0.8F;
        if (state.hasPrize) items.updateForTopItem(state.prize, m.prize(), ItemDisplayContext.FIXED, level, null, seed);
        else state.prize.clear();
    }

    private static float px(float texels) {
        return texels / 16F - 0.5F;
    }

    private static float span(float p, float from, float to) {
        return Math.clamp((p - from) / (to - from), 0F, 1F);
    }

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
        int g = s.grade;
        float hy = px(HINGE_Y[g - 1]), hz = px(HINGE_Z);
        // how far the horns and tines have unlocked: with the lid for anyone, in their own beat for the opener
        float unlock = s.moment >= 0F ? span(s.moment, 0.4F, 0.6F) : s.open;
        if (s.opened && s.moment < 0F) unlock = 1F;

        pose.pushPose();
        pose.translate(0.5F, 0.5F, 0.5F);
        pose.rotateDegrees(Axis.YP, 180F - s.facing.toYRot());

        if (!s.seam.isEmpty()) s.seam.submit(pose, out, s.seamLight, OverlayTexture.NO_OVERLAY, 0);

        // the lid and what stands on it
        pose.pushPose();
        pose.translate(0F, hy, hz);
        pose.rotateDegrees(Axis.XP, OPEN * s.open);
        pose.translate(0F, -hy, -hz);
        s.lid.submit(pose, out, s.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        if (g == 4 && !s.part.isEmpty()) {
            float turn = HORN_TURN * ChestViews.ease(unlock);
            for (int side = 0; side < 2; side++) {
                pose.pushPose();
                if (side == 1) pose.rotateDegrees(Axis.YP, 180F); // the far horn is the near one turned round
                pose.translate(px(HORN_X), px(HORN_Y), 0F);
                pose.rotateDegrees(Axis.ZP, turn);
                s.part.submit(pose, out, s.lightCoords, OverlayTexture.NO_OVERLAY, 0);
                pose.popPose();
            }
        } else if (g == 5 && !s.part.isEmpty()) {
            for (int i = 0; i < 5; i++) {
                // one after another, the ends first and the middle last
                float from = TINE_ORDER[i] / 5F;
                float lift = TINE_LIFT * ChestViews.ease(span(unlock, from * 0.8F, from * 0.8F + 0.36F));
                pose.pushPose();
                pose.translate(px(TINE_X[i]), px(TINE_Y[i] + lift), 0F);
                s.part.submit(pose, out, s.lightCoords, OverlayTexture.NO_OVERLAY, 0);
                pose.popPose();
            }
        }
        pose.popPose();

        if (!s.shard.isEmpty()) {
            // it turns slowly; as the moment begins it spins up and draws in before it breaks
            float in = s.moment >= 0F ? span(s.moment, 0F, 0.2F) : 0F;
            pose.pushPose();
            pose.translate(0F, px(SHARD_Y) + (float) Math.sin(s.age * 0.07F) * 0.05F - in * 0.2F, 0F);
            pose.rotateDegrees(Axis.YP, s.age * 2.2F + in * in * 720F);
            s.shard.submit(pose, out, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }

        if (s.hasPrize) {
            // it rises half a block out of the chest and turns once
            float t = ChestViews.ease(span(s.moment, 0.8F, 1F));
            pose.pushPose();
            pose.translate(0F, hy + 0.1F + 0.5F * t, 0F);
            pose.rotateDegrees(Axis.YP, 360F * t);
            pose.scale(0.6F, 0.6F, 0.6F);
            s.prize.submit(pose, out, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
        pose.popPose();
    }
}
