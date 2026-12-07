package dev.awaken.farsight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.awaken.Awaken;
import dev.awaken.compat.Companions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ARGB;
import net.neoforged.neoforge.client.CustomCloudsRenderer;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.pipeline.PipelineModifier;
import net.neoforged.neoforge.client.pipeline.RegisterPipelineModifiersEvent;
import org.joml.Matrix4fc;

/**
 * The game's own clouds while Far Sight draws (Lens off, Swift, or a look that leaves the clouds to the game; Lens's own
 * have this in lens_cloud_walk.glsl and lens_clouds.fsh): the game's mesh and buffers, drawn by
 * {@link FarPipelines#CLOUDS} in place of the game's pipeline, whose shader also knows Far Sight's depth and air
 * (farsight_clouds.fsh). It takes NeoForge's place for a custom cloud renderer for this frame only, once Far Sight has
 * drawn and only when nothing else has it: with Far Sight off the game draws its clouds as ever.
 */
final class FarClouds implements CustomCloudsRenderer {
    private static final ResourceKey<PipelineModifier> MODIFIER = ResourceKey.create(PipelineModifier.MODIFIERS_KEY, Awaken.id("farsight_clouds"));
    private static final FarClouds INSTANCE = new FarClouds();

    private static FarRenderer far;
    // this frame's clouds are in the picture already (improved transparency, afterOpaque)
    private static boolean laid;

    private FarClouds() {}

    static void onRegister(RegisterPipelineModifiersEvent e) {
        e.register(MODIFIER, (pipeline, name) -> pipeline == RenderPipelines.CLOUDS ? FarPipelines.CLOUDS
                : pipeline == RenderPipelines.FLAT_CLOUDS ? FarPipelines.FLAT_CLOUDS : pipeline);
    }

    /** After Far Sight has drawn this frame: the game's clouds are drawn against it, when the game draws any. */
    static void take(LevelRenderState state, FarRenderer renderer) {
        laid = false;
        if (!drawn(state) || state.customCloudsRenderer != null || Companions.shaderPackActive() || !FarPipelines.cloudsOk()) return;
        far = renderer;
        state.customCloudsRenderer = INSTANCE;
    }

    /** Whether the game draws clouds this frame (Lens takes their colour's alpha where it draws its own). */
    private static boolean drawn(LevelRenderState state) {
        return ARGB.alpha(state.cloudColor) > 0 && Minecraft.getInstance().options.getCloudStatus() != CloudStatus.OFF;
    }

    /**
     * With improved transparency the game draws its clouds in passes of its own, which take no inputs of ours. They go in
     * just before instead, over everything solid and with their depth: what is clear and in front of one is laid over it as
     * before, and what is clear behind one is hidden by it.
     */
    static void afterOpaque(RenderLevelStageEvent.AfterOpaqueFeatures e) {
        LevelRenderState state = e.getLevelRenderState();
        if (state.customCloudsRenderer != INSTANCE || !Minecraft.getInstance().gameRenderer.useImprovedTransparency() || !drawn(state)) return;
        laid = draw(Minecraft.getInstance().options.getCloudStatus(), e.getRenderPass());
    }

    @Override
    public boolean renderClouds(LevelRenderState state, CloudStatus status, Matrix4fc modelView, RenderPass pass) {
        return draw(status, pass);
    }

    @Override
    public boolean renderCloudsOit(LevelRenderState state, CloudStatus status, Matrix4fc modelView, OitStage stage, GpuTextureView mainDepth,
            OitRenderPassProvider.Parameters params) {
        return laid;
    }

    /** False when they can't be drawn this way: the game then draws them itself. */
    private static boolean draw(CloudStatus status, RenderPass pass) {
        GpuTextureView land = far.depthView();
        if (land == null || land.isClosed() || far.frame() == null) return false;
        pass.setUniform("FarFrame", far.frame());
        pass.setUniform("FarLandSampler", land, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        RenderSystem.pushPipelineModifier(MODIFIER);
        try {
            Minecraft.getInstance().levelRenderer.cloudRenderer().render(status, pass);
        } finally {
            RenderSystem.popPipelineModifier();
        }
        return true;
    }
}
