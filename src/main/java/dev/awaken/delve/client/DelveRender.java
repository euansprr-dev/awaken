package dev.awaken.delve.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.awaken.Awaken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

/**
 * The deep's light, drawn (no light blocks, nothing relit), in two additive passes shared by the miner's lamp and the
 * vein giving way: {@link #lit} redraws a block's own face quads (the model variant the world chose there, so it lines
 * up) over themselves, so the rock's own texture comes up out of the dark (an ore brightest where its ore pixels are),
 * and lays block-atlas sprites (the vein's cracks) on faces; {@link #glow} is soft untextured colour (a lamp's haze, a
 * pool of light on a face). If the lit pipeline doesn't compile that pass is skipped; the glow falls back to lightning.
 */
final class DelveRender {
    private DelveRender() {}

    private static final RenderPipeline.Snippet GLOW_SNIPPET = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader("core/rendertype_lightning")
            .withFragmentShader("core/rendertype_lightning")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .buildSnippet();
    static final RenderPipeline GLOW = RenderPipeline.builder(GLOW_SNIPPET)
            .withLocation(Awaken.id("pipeline/delve_lamp"))
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .build();
    static final OitPipelineSet GLOW_OIT = OitPipelineSet.builder(Awaken.id("delve_lamp"),
            RenderPipeline.builder(GLOW_SNIPPET).withShaderDefine("OIT_ADDITIVE")).build();
    static final RenderPipeline LIT = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader("core/position_tex_color")
            .withFragmentShader("core/position_tex_color")
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .withLocation(Awaken.id("pipeline/delve_lamp_lit"))
            .build();
    /**
     * The held light's lit pass (SPEC §28.3): as {@link #LIT}, but its own shaders move every leaf and plant vertex
     * exactly as Awaken's waving terrain shader moves the block under it (the same wind texels in the block atlas's
     * corner, the same marker, the same sums), and drop texels where the terrain's own layer drops them. UV2 carries
     * the marker and the face ({@link #litBlock}). Drawn still, the light slid off swaying blades and leaves.
     */
    static final RenderPipeline LIT_SWAY = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader(Awaken.id("core/delve_lamp_sway"))
            .withFragmentShader(Awaken.id("core/delve_lamp_sway"))
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .withLocation(Awaken.id("pipeline/delve_lamp_sway"))
            .build();
    /** How far a lit copy sits off its face, toward the face's side (the sway shader's NUDGE). */
    static final float NUDGE = 0.0015F;

    private static RenderType glowType, litType, litSwayType;
    private static int glowOk = -1;
    static int litOk = -1, litSwayOk = -1;

    static void onRegister(RegisterRenderPipelinesEvent e) {
        e.registerOptionalPipeline(GLOW);
        e.registerOitPipelineSet(GLOW_OIT);
        e.registerOptionalPipeline(LIT);
        e.registerOptionalPipeline(LIT_SWAY);
    }

    private static boolean compiled(RenderPipeline p) {
        try {
            return RenderSystem.getCompiledPipelineNullable(p) != null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static RenderType glow() {
        if (glowOk < 0) glowOk = compiled(GLOW) ? 1 : 0;
        if (glowOk == 0) return RenderTypes.lightning();
        if (glowType == null) glowType = RenderType.create("awaken_delve_lamp", RenderSetup.builder(GLOW).setOitPipelines(GLOW_OIT).createRenderSetup());
        return glowType;
    }

    /** The lit-rock pass, or null when its pipeline didn't compile. */
    static RenderType lit() {
        if (litOk < 0) litOk = compiled(LIT) ? 1 : 0;
        if (litOk == 0) return null;
        if (litType == null) litType = RenderType.create("awaken_delve_lamp_lit", RenderSetup.builder(LIT)
                .withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS).createRenderSetup());
        return litType;
    }

    /**
     * The held light's pass: {@link #LIT_SWAY}, or the still {@link #lit} pass when it didn't compile (the light keeps
     * lighting, it just doesn't follow the sway), or null when neither is there. {@link #litBlock} writes for either.
     */
    static RenderType litSway() {
        if (litSwayOk < 0) litSwayOk = compiled(LIT_SWAY) ? 1 : 0;
        if (litSwayOk == 0) return lit();
        if (litSwayType == null) litSwayType = RenderType.create("awaken_delve_lamp_sway", RenderSetup.builder(LIT_SWAY)
                .withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS).createRenderSetup());
        return litSwayType;
    }

    // ---- drawing --------------------------------------------------------------------------------------------------

    /** The light at a vertex (world position): an additive colour, its alpha the strength. */
    interface VertexLight {
        int at(double x, double y, double z);
    }

    private static final List<BlockStateModelPart> PARTS = new ArrayList<>();
    private static final RandomSource RANDOM = RandomSource.createThreadLocalInstance(0L);
    private static final int[] C = new int[4];

    /**
     * One face of one block, drawn again over itself from its own model quads, lit by {@code light} (camera at cx, cy,
     * cz). Returns the quads drawn.
     */
    static int face(VertexConsumer vc, ClientLevel level, BlockState s, BlockPos pos, Direction face, VertexLight light,
                    double cx, double cy, double cz) {
        BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s);
        PARTS.clear();
        RANDOM.setSeed(s.getSeed(pos));
        model.collectParts(level, pos, s, RANDOM, PARTS);
        int n = 0;
        float nx = face.getStepX() * 0.0015F, ny = face.getStepY() * 0.0015F, nz = face.getStepZ() * 0.0015F;
        for (BlockStateModelPart part : PARTS) {
            for (BakedQuad q : part.getQuads(face)) {
                boolean any = false;
                for (int v = 0; v < 4; v++) {
                    Vector3fc pv = q.position(v);
                    C[v] = light.at(pos.getX() + pv.x(), pos.getY() + pv.y(), pos.getZ() + pv.z());
                    any |= (C[v] >>> 24) > 1;
                }
                if (!any) continue;
                for (int v = 0; v < 4; v++) {
                    Vector3fc pv = q.position(v);
                    long uv = q.packedUV(v);
                    // (less the camera first, in doubles: a float thousands of blocks out rounds the nudge away)
                    vc.addVertex((float) (pos.getX() - cx + pv.x() + nx), (float) (pos.getY() - cy + pv.y() + ny), (float) (pos.getZ() - cz + pv.z() + nz))
                            .setUv(UVPair.unpackU(uv), UVPair.unpackV(uv)).setColor(C[v]);
                }
                n++;
            }
        }
        return n;
    }

    /**
     * Light that cares which way a quad faces: (nx, ny, nz) is the quad's own unit normal, or all 0 for a blade (a
     * plant's upright quad the game shades as if it faced up): the game lights a tuft's blades alike whichever way they
     * stand, and lit by their turn one blade of a tuft was bright and the one crossing it dark.
     */
    interface QuadLight {
        int at(double x, double y, double z, float nx, float ny, float nz);
    }

    private static final Direction[] DIRS = Direction.values();
    private static final BlockPos.MutableBlockPos NB = new BlockPos.MutableBlockPos();
    /** The quads {@link #litBlock}'s last call looked at (the faces the terrain shows, lit or not): what it costs. */
    static int looked;
    // the block being drawn: the game draws it opaque (leaves without cutout), the faces it shows, its tint
    private static boolean opaque, tintHas;
    private static int facesKnown, facesShown, tintAt, tintRgb;
    // where its model stands: the block's corner and, for a plant, the offset the game scatters it by
    private static double atX, atY, atZ;

    /**
     * A block drawn again over itself lit, like {@link #face}, but tinted as the world tints it (grass and leaves come up
     * green, not grey): one face ({@code face} 0-5, a {@link Direction} ordinal) or, with 6, every quad it has. Only the
     * faces the terrain draws (the game's own face culling): with leaves drawn opaque, a leaf's face against the next
     * leaf is hidden, and lit it showed as a ghost of a leaf that isn't there. It stands where the terrain's does: grass
     * and flowers are scattered up to a quarter block off their block's middle, and without that offset the light lay
     * beside each tuft as a see-through ghost and the tuft stayed dark. Each vertex carries, in UV2, the terrain's
     * sway marker (the quad's baked colour alpha), the face the copy is nudged off and the layer the terrain draws the
     * quad in, for {@link #LIT_SWAY}; the still pass has no UV2 and drops them. Returns the quads drawn.
     */
    static int litBlock(VertexConsumer vc, ClientLevel level, BlockState s, BlockPos pos, int face, QuadLight light,
                        double cx, double cy, double cz) {
        BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s);
        PARTS.clear();
        RANDOM.setSeed(s.getSeed(pos));
        model.collectParts(level, pos, s, RANDOM, PARTS);
        opaque = ModelBlockRenderer.forceOpaque(Minecraft.getInstance().options.cutoutLeaves().get(), s);
        facesKnown = 0;
        facesShown = 0;
        tintAt = -1;
        looked = 0;
        atX = pos.getX();
        atY = pos.getY();
        atZ = pos.getZ();
        if (s.hasOffsetFunction()) {
            Vec3 scatter = s.getOffset(pos);
            atX += scatter.x;
            atY += scatter.y;
            atZ += scatter.z;
        }
        int n = 0;
        for (BlockStateModelPart part : PARTS) {
            if (face < 6) {
                if (shown(level, s, pos, DIRS[face])) n += litQuads(vc, level, s, pos, part.getQuads(DIRS[face]), light, cx, cy, cz);
            } else {
                for (Direction d : DIRS) {
                    List<BakedQuad> quads = part.getQuads(d);
                    if (!quads.isEmpty() && shown(level, s, pos, d)) n += litQuads(vc, level, s, pos, quads, light, cx, cy, cz);
                }
                n += litQuads(vc, level, s, pos, part.getQuads(null), light, cx, cy, cz);
            }
        }
        return n;
    }

    /** Whether the terrain draws the block's face toward {@code d}, asked once a block. */
    private static boolean shown(ClientLevel level, BlockState s, BlockPos pos, Direction d) {
        int bit = 1 << d.ordinal();
        if ((facesKnown & bit) == 0) {
            facesKnown |= bit;
            if (Block.shouldRenderFace(level, pos, s, level.getBlockState(NB.setWithOffset(pos, d)), d)) facesShown |= bit;
        }
        return (facesShown & bit) != 0;
    }

    private static int litQuads(VertexConsumer vc, ClientLevel level, BlockState s, BlockPos pos, List<BakedQuad> quads, QuadLight light,
                                double cx, double cy, double cz) {
        int n = 0;
        for (int k = 0; k < quads.size(); k++) {
            BakedQuad q = quads.get(k);
            looked++;
            Direction d = q.direction();
            // the quad's own normal, across its diagonals, turned to its face's side
            Vector3fc p0 = q.position(0), p1 = q.position(1), p2 = q.position(2), p3 = q.position(3);
            float ax = p2.x() - p0.x(), ay = p2.y() - p0.y(), az = p2.z() - p0.z();
            float bx = p3.x() - p1.x(), by = p3.y() - p1.y(), bz = p3.z() - p1.z();
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (d.getAxis().isHorizontal() && q.materialInfo().shadeDirectionOverride() != null) {
                nx = ny = nz = 0F;   // a blade: lit alike whichever way it stands
            } else if (len > 1e-6F) {
                if (nx * d.getStepX() + ny * d.getStepY() + nz * d.getStepZ() < 0F) len = -len;
                nx /= len;
                ny /= len;
                nz /= len;
            } else {
                nx = d.getStepX();
                ny = d.getStepY();
                nz = d.getStepZ();
            }
            boolean any = false;
            for (int v = 0; v < 4; v++) {
                Vector3fc pv = q.position(v);
                C[v] = light.at(atX + pv.x(), atY + pv.y(), atZ + pv.z(), nx, ny, nz);
                any |= (C[v] >>> 24) > 1;
            }
            if (!any) continue;
            int tint = q.materialInfo().tintIndex();
            if (tint >= 0) {
                if (tint != tintAt) {   // one look-up a block, not one a quad (a grass tuft is four)
                    tintAt = tint;
                    var src = Minecraft.getInstance().getBlockColors().getTintSource(s, tint);
                    tintHas = src != null;
                    if (tintHas) tintRgb = src.colorInWorld(s, level, pos);
                }
                if (tintHas) for (int v = 0; v < 4; v++) C[v] = tinted(C[v], tintRgb);
            }
            // the layer as the terrain draws it: 0 every texel, 1 cutout (under half dropped), 2 translucent
            ChunkSectionLayer layer = q.materialInfo().layer();
            int mode = opaque || layer == ChunkSectionLayer.SOLID ? 0 : layer == ChunkSectionLayer.TRANSLUCENT ? 2 : 1;
            int flags = (mode << 3 | d.ordinal()) << 16;
            BakedColors baked = q.bakedColors();
            float ox = d.getStepX() * NUDGE, oy = d.getStepY() * NUDGE, oz = d.getStepZ() * NUDGE;
            for (int v = 0; v < 4; v++) {
                Vector3fc pv = q.position(v);
                long uv = q.packedUV(v);
                int marker = baked == null ? 255 : baked.color(v) >>> 24;
                vc.addVertex((float) (atX + pv.x() + ox - cx), (float) (atY + pv.y() + oy - cy), (float) (atZ + pv.z() + oz - cz))
                        .setUv(UVPair.unpackU(uv), UVPair.unpackV(uv)).setLight(flags | marker).setColor(C[v]);
            }
            n++;
        }
        return n;
    }

    private static int tinted(int c, int t) {
        int r = (c >> 16 & 255) * (t >> 16 & 255) / 255, g = (c >> 8 & 255) * (t >> 8 & 255) / 255, b = (c & 255) * (t & 255) / 255;
        return c & 0xFF000000 | r << 16 | g << 8 | b;
    }

    /**
     * A pool of light lying flat (camera-relative centre), the city lanterns' profile (a broad bright middle, then a long
     * tail easing out to nothing, no rim) in the given colour.
     */
    static void softPool(VertexConsumer vc, float x, float y, float z, float r, int rgb, float a) {
        if (a <= 0.003F) return;
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, 0F, r * 0.2F, col(rgb, a), col(rgb, a * 0.95F));
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, r * 0.2F, r * 0.4F, col(rgb, a * 0.95F), col(rgb, a * 0.78F));
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, r * 0.4F, r * 0.6F, col(rgb, a * 0.78F), col(rgb, a * 0.5F));
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, r * 0.6F, r * 0.78F, col(rgb, a * 0.5F), col(rgb, a * 0.24F));
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, r * 0.78F, r * 0.92F, col(rgb, a * 0.24F), col(rgb, a * 0.07F));
        ring(vc, x, y, z, 1, 0, 0, 0, 0, 1, r * 0.92F, r, col(rgb, a * 0.07F), col(rgb, 0F));
    }

    /** A block-atlas sprite laid over a whole face of a block (its rotation picked by {@code turn}, 0-3). */
    static void sprite(VertexConsumer vc, TextureAtlasSprite sp, BlockPos pos, Direction face, int turn, int argb, double cx, double cy, double cz) {
        float o = 0.002F;
        float x0 = pos.getX(), y0 = pos.getY(), z0 = pos.getZ();
        float[][] q = switch (face) {
            case UP -> new float[][]{{0, 1 + o, 0}, {0, 1 + o, 1}, {1, 1 + o, 1}, {1, 1 + o, 0}};
            case DOWN -> new float[][]{{0, -o, 0}, {1, -o, 0}, {1, -o, 1}, {0, -o, 1}};
            case NORTH -> new float[][]{{1, 1, -o}, {1, 0, -o}, {0, 0, -o}, {0, 1, -o}};
            case SOUTH -> new float[][]{{0, 1, 1 + o}, {0, 0, 1 + o}, {1, 0, 1 + o}, {1, 1, 1 + o}};
            case WEST -> new float[][]{{-o, 1, 0}, {-o, 0, 0}, {-o, 0, 1}, {-o, 1, 1}};
            case EAST -> new float[][]{{1 + o, 1, 1}, {1 + o, 0, 1}, {1 + o, 0, 0}, {1 + o, 1, 0}};
        };
        float[] us = {sp.getU0(), sp.getU0(), sp.getU1(), sp.getU1()}, vs = {sp.getV0(), sp.getV1(), sp.getV1(), sp.getV0()};
        for (int v = 0; v < 4; v++) {
            int k = (v + turn) & 3;
            vc.addVertex((float) (x0 + q[v][0] - cx), (float) (y0 + q[v][1] - cy), (float) (z0 + q[v][2] - cz)).setUv(us[k], vs[k]).setColor(argb);
        }
    }

    static TextureAtlasSprite blockSprite(Identifier id) {
        return Minecraft.getInstance().getAtlasManager().get(new SpriteId(TextureAtlas.LOCATION_BLOCKS, id));
    }

    private static final int SEG = 16;
    private static final float[] COS = new float[SEG + 1], SIN = new float[SEG + 1];

    static {
        for (int i = 0; i <= SEG; i++) {
            COS[i] = Mth.cos(i * Mth.TWO_PI / SEG);
            SIN[i] = Mth.sin(i * Mth.TWO_PI / SEG);
        }
    }

    /** A soft disc of light lying on a face (camera-relative centre): {@code inner} in the middle, nothing at its rim. */
    static void pool(VertexConsumer vc, float x, float y, float z, Direction face, float r, int inner, int mid) {
        float ux, uy, uz, vx, vy, vz;
        switch (face.getAxis()) {
            case Y -> { ux = 1; uy = 0; uz = 0; vx = 0; vy = 0; vz = 1; }
            case X -> { ux = 0; uy = 1; uz = 0; vx = 0; vy = 0; vz = 1; }
            default -> { ux = 1; uy = 0; uz = 0; vx = 0; vy = 1; vz = 0; }
        }
        ring(vc, x, y, z, ux, uy, uz, vx, vy, vz, 0F, r * 0.35F, inner, mid);
        ring(vc, x, y, z, ux, uy, uz, vx, vy, vz, r * 0.35F, r, mid, mid & 0xFFFFFF);
    }

    private static void ring(VertexConsumer vc, float x, float y, float z, float ux, float uy, float uz, float vx, float vy, float vz,
                             float r0, float r1, int c0, int c1) {
        for (int i = 0; i < SEG; i++) {
            float ca = COS[i], sa = SIN[i], cb = COS[i + 1], sb = SIN[i + 1];
            vc.addVertex(x + (ux * ca + vx * sa) * r0, y + (uy * ca + vy * sa) * r0, z + (uz * ca + vz * sa) * r0).setColor(c0);
            vc.addVertex(x + (ux * ca + vx * sa) * r1, y + (uy * ca + vy * sa) * r1, z + (uz * ca + vz * sa) * r1).setColor(c1);
            vc.addVertex(x + (ux * cb + vx * sb) * r1, y + (uy * cb + vy * sb) * r1, z + (uz * cb + vz * sb) * r1).setColor(c1);
            vc.addVertex(x + (ux * cb + vx * sb) * r0, y + (uy * cb + vy * sb) * r0, z + (uz * cb + vz * sb) * r0).setColor(c0);
        }
    }

    /** A soft disc facing the camera (right and up are the camera's): centre colour fading to nothing at its rim. */
    static void disc(VertexConsumer vc, float x, float y, float z, float r, int inner, int outer, Vector3f right, Vector3f up) {
        for (int i = 0; i < 8; i++) {
            int a = i * SEG / 8, b = (i + 1) * SEG / 8;
            float ax = (right.x * COS[a] + up.x * SIN[a]) * r, ay = (right.y * COS[a] + up.y * SIN[a]) * r, az = (right.z * COS[a] + up.z * SIN[a]) * r;
            float bx = (right.x * COS[b] + up.x * SIN[b]) * r, by = (right.y * COS[b] + up.y * SIN[b]) * r, bz = (right.z * COS[b] + up.z * SIN[b]) * r;
            vc.addVertex(x, y, z).setColor(inner);
            vc.addVertex(x + ax, y + ay, z + az).setColor(outer);
            vc.addVertex(x + bx, y + by, z + bz).setColor(outer);
            vc.addVertex(x, y, z).setColor(inner);
        }
    }

    /** A box's six faces in one colour (camera-relative corners). */
    static void box(VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int c) {
        vc.addVertex(x0, y0, z0).setColor(c); vc.addVertex(x1, y0, z0).setColor(c); vc.addVertex(x1, y0, z1).setColor(c); vc.addVertex(x0, y0, z1).setColor(c);
        vc.addVertex(x0, y1, z0).setColor(c); vc.addVertex(x0, y1, z1).setColor(c); vc.addVertex(x1, y1, z1).setColor(c); vc.addVertex(x1, y1, z0).setColor(c);
        vc.addVertex(x0, y0, z0).setColor(c); vc.addVertex(x0, y1, z0).setColor(c); vc.addVertex(x1, y1, z0).setColor(c); vc.addVertex(x1, y0, z0).setColor(c);
        vc.addVertex(x0, y0, z1).setColor(c); vc.addVertex(x1, y0, z1).setColor(c); vc.addVertex(x1, y1, z1).setColor(c); vc.addVertex(x0, y1, z1).setColor(c);
        vc.addVertex(x0, y0, z0).setColor(c); vc.addVertex(x0, y0, z1).setColor(c); vc.addVertex(x0, y1, z1).setColor(c); vc.addVertex(x0, y1, z0).setColor(c);
        vc.addVertex(x1, y0, z0).setColor(c); vc.addVertex(x1, y1, z0).setColor(c); vc.addVertex(x1, y1, z1).setColor(c); vc.addVertex(x1, y0, z1).setColor(c);
    }

    /** Additive colour: rgb (0xRRGGBB) at strength {@code a} (the lightning blend weighs the colour by alpha). */
    static int col(int rgb, float a) {
        return Mth.clamp((int) (a * 255F), 0, 255) << 24 | (rgb & 0xFFFFFF);
    }
}
