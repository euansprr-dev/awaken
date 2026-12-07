package dev.awaken.farsight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.awaken.Awaken;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

import java.util.Optional;

/**
 * Far Sight's pipelines, registered as optional so a driver that can't build them turns Far Sight off instead of
 * failing the resource reload. Neither takes a vertex buffer: every vertex is worked out from its index.
 * <ul>
 *   <li>{@link #TERRAIN}: the rings as continuous meshes, triangles from one index buffer per piece width, into the main
 *       colour target and Far Sight's own depth (reversed-Z, the game's convention);</li>
 *   <li>{@link #BAKE}: one triangle over the ring atlases that derives each corner's normal, valley shade and sunlight
 *       (the fragment-pass implementation of {@link FarGpu});</li>
 *   <li>{@link #MARKS}: landmarks ({@link dev.awaken.farsight.FarLandmarks}) as glowing columns.</li>
 * </ul>
 */
final class FarPipelines {
    private FarPipelines() {}

    static final BindGroupLayout TERRAIN_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("FarDraw", UniformType.UNIFORM_BUFFER)
            .withUniform("HeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("InfoSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("CrownSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenHeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenInfoSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenCrownSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ShadeSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("LightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ChunkSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("VoxelSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    static final BindGroupLayout BAKE_INPUTS = BindGroupLayout.builder()
            .withUniform("FarBake", UniformType.UNIFORM_BUFFER)
            .withUniform("HeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenHeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    static final RenderPipeline TERRAIN = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(TERRAIN_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_terrain"))
            .withVertexShader(Awaken.id("core/farsight_terrain"))
            .withFragmentShader(Awaken.id("core/farsight_terrain"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build();

    /**
     * The far land where the fog made for Far Sight hides its blocks ({@link FarRenderer.View#veiled}): the same shader with
     * the block walk, the grain, the patches and the masks of the near land not compiled in, and no discard.
     */
    static final RenderPipeline TERRAIN_VEILED = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(TERRAIN_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_terrain_veiled"))
            .withVertexShader(Awaken.id("core/farsight_terrain"))
            .withFragmentShader(Awaken.id("core/farsight_terrain"))
            .withShaderDefine("VEILED")
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build();

    static final BindGroupLayout TREE_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("Trees", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_UINT)
            .withUniform("TreeSlots", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_SINT)
            .withUniform("ShadeSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GenHeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("HeightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("LightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ClearingSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    /** Far forests: opaque voxel trees from the tree buffer, after the terrain, into the same targets. */
    static final RenderPipeline TREES = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(TREE_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_trees"))
            .withVertexShader(Awaken.id("core/farsight_trees"))
            .withFragmentShader(Awaken.id("core/farsight_trees"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build();

    static final BindGroupLayout VOXEL_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("FarVoxel", UniformType.UNIFORM_BUFFER)
            .withUniform("Quads", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_UINT)
            .withUniform("Chunks", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_SINT)
            .withUniform("Looks", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
            .withUniform("AtlasSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("LightSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SectionSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    /** City Sight (Far Sight 3): real chunks' blocks from their pulled quads, after the terrain, into the same targets. */
    static final RenderPipeline VOXELS = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(VOXEL_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_voxels"))
            .withVertexShader(Awaken.id("core/farsight_voxels"))
            .withFragmentShader(Awaken.id("core/farsight_voxels"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build();

    /** City Sight without discard, for chunks clear of the render distance's edge and of a level's fade (see VoxelLayer#EDGED). */
    static final RenderPipeline VOXELS_PLAIN = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(VOXEL_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_voxels_plain"))
            .withVertexShader(Awaken.id("core/farsight_voxels"))
            .withFragmentShader(Awaken.id("core/farsight_voxels"))
            .withShaderDefine("NO_DISCARD")
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build();

    static final BindGroupLayout MARK_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("FarMarks", UniformType.UNIFORM_BUFFER)
            .build();

    /** Landmarks: glowing columns over far terrain, tested against Far Sight's depth, never writing it. */
    static final RenderPipeline MARKS = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(MARK_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_marks"))
            .withVertexShader(Awaken.id("core/farsight_marks"))
            .withFragmentShader(Awaken.id("core/farsight_marks"))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .build();

    static final BindGroupLayout CLOUD_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("FarLandSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    /** The game's own clouds over far land ({@link FarClouds}): the game's pipeline for them with Far Sight's shader on it. */
    static final RenderPipeline CLOUDS = RenderPipeline.builder(RenderPipelines.CLOUDS_SNIPPET)
            .withBindGroupLayout(CLOUD_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_clouds"))
            .withVertexShader(Awaken.id("core/farsight_clouds"))
            .withFragmentShader(Awaken.id("core/farsight_clouds"))
            .build();

    /** The same for the game's flat ones (Clouds: Fast), seen from both sides. */
    static final RenderPipeline FLAT_CLOUDS = RenderPipeline.builder(RenderPipelines.CLOUDS_SNIPPET)
            .withBindGroupLayout(CLOUD_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_flat_clouds"))
            .withVertexShader(Awaken.id("core/farsight_clouds"))
            .withFragmentShader(Awaken.id("core/farsight_clouds"))
            .withCull(false)
            .build();

    static final RenderPipeline BAKE = RenderPipeline.builder()
            .withBindGroupLayout(BAKE_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_bake"))
            .withVertexShader(Awaken.id("core/farsight_bake"))
            .withFragmentShader(Awaken.id("core/farsight_bake"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(Optional.empty())
            .withCull(false)
            .build();

    static final BindGroupLayout HORIZON_INPUTS = BindGroupLayout.builder()
            .withUniform("FarFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("Horizon", UniformType.UNIFORM_BUFFER)
            .withUniform("HorizonColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("HorizonDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    /**
     * The cached horizon's composite (FarHorizon): one triangle over the screen, laying the served slices into the main
     * colour target and writing Far Sight's depth itself.
     */
    static final RenderPipeline HORIZON = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(HORIZON_INPUTS)
            .withLocation(Awaken.id("pipeline/farsight_horizon"))
            .withVertexShader(Awaken.id("core/farsight_horizon"))
            .withFragmentShader(Awaken.id("core/farsight_horizon"))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true))
            .withCull(false)
            .build();

    private static int ok = -1, horizonOk = -1, veiledOk = -1, cloudsOk = -1; // -1 unknown, 0 failed, 1 compiled

    static void onRegister(RegisterRenderPipelinesEvent e) {
        e.registerOptionalPipeline(TERRAIN);
        e.registerOptionalPipeline(TERRAIN_VEILED);
        e.registerOptionalPipeline(BAKE);
        e.registerOptionalPipeline(MARKS);
        e.registerOptionalPipeline(TREES);
        e.registerOptionalPipeline(VOXELS);
        e.registerOptionalPipeline(VOXELS_PLAIN);
        e.registerOptionalPipeline(HORIZON);
        e.registerOptionalPipeline(CLOUDS);
        e.registerOptionalPipeline(FLAT_CLOUDS);
    }

    /** Whether the clouds' pipelines compiled (without them the game draws its clouds itself, over far land or not). */
    static boolean cloudsOk() {
        if (cloudsOk < 0) {
            try {
                cloudsOk = RenderSystem.getCompiledPipelineNullable(CLOUDS) != null && RenderSystem.getCompiledPipelineNullable(FLAT_CLOUDS) != null ? 1 : 0;
            } catch (RuntimeException e) {
                cloudsOk = 0;
            }
            if (cloudsOk == 0) Awaken.LOG.warn("[farsight] the clouds' shader did not load; the game's clouds draw without far land");
        }
        return cloudsOk == 1;
    }

    /** Whether the cached horizon's composite compiled (without it, Far Sight draws everything live). */
    static boolean horizonOk() {
        if (horizonOk < 0) {
            try {
                horizonOk = RenderSystem.getCompiledPipelineNullable(HORIZON) != null ? 1 : 0;
            } catch (RuntimeException e) {
                horizonOk = 0;
            }
            if (horizonOk == 0) Awaken.LOG.warn("[farsight] the cached horizon's shader did not load; Far Sight draws everything live");
        }
        return horizonOk == 1;
    }

    /** Whether the veiled land's pipeline compiled (without it every piece draws by {@link #TERRAIN}, which looks the same). */
    static boolean veiledOk() {
        if (veiledOk < 0) {
            try {
                veiledOk = RenderSystem.getCompiledPipelineNullable(TERRAIN_VEILED) != null ? 1 : 0;
            } catch (RuntimeException e) {
                veiledOk = 0;
            }
            if (veiledOk == 0) Awaken.LOG.warn("[farsight] the veiled land's shader did not load; all far land draws with its detail");
        }
        return veiledOk == 1;
    }

    /** Whether both pipelines compiled; checked once per resource load (a failed one would recompile every lookup). */
    static boolean ok() {
        if (ok < 0) {
            try {
                ok = RenderSystem.getCompiledPipelineNullable(TERRAIN) != null && RenderSystem.getCompiledPipelineNullable(BAKE) != null
                        && RenderSystem.getCompiledPipelineNullable(MARKS) != null && RenderSystem.getCompiledPipelineNullable(TREES) != null
                        && RenderSystem.getCompiledPipelineNullable(VOXELS) != null && RenderSystem.getCompiledPipelineNullable(VOXELS_PLAIN) != null ? 1 : 0;
            } catch (RuntimeException e) {
                ok = 0;
            }
            if (ok == 0) Awaken.LOG.warn("[farsight] its shaders did not load; Far Sight stays off");
        }
        return ok == 1;
    }

    static void recheck() {
        ok = -1;
        horizonOk = -1;
        veiledOk = -1;
        cloudsOk = -1;
    }
}
