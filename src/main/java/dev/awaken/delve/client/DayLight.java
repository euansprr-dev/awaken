package dev.awaken.delve.client;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.awaken.Awaken;
import dev.awaken.compat.Companions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3fc;

import java.util.Optional;

/**
 * Placed light by day (SPEC §28.3, setting {@code day_light}): the game's lightmap drawn by our own shader
 * ({@code core/day_lightmap.fsh}, vanilla's with a day treatment), so a torch, lantern or any light leaves a warm pool in
 * daylight where the game's sum clipped it to the white of the sky. Night, under ground and anywhere without block light
 * stay exactly vanilla's; Sodium's terrain, entities and items all read this one texture.
 *
 * <p>How it takes over, without a mixin or a shader pack: the game extracts its lightmap's inputs once a tick and draws
 * the 16x16 texture at the start of the frame. On {@link RenderFrameEvent.Pre}, between the two, this draws the same
 * texture from the same inputs with its own pipeline and marks the tick's update done, so the game's own draw skips it.
 * The pipeline is optional: if it doesn't compile, or the setting is off, or an Iris shaderpack draws the world (it
 * brings its own light), nothing here runs and the game draws its own, the very next tick after a change.
 */
public final class DayLight {
    private DayLight() {}

    static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Awaken.id("pipeline/day_lightmap"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Awaken.id("core/day_lightmap"))
            .withBindGroupLayout(BindGroupLayouts.LIGHTMAP_INFO)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    // the shader's numbers (day_lightmap.fsh, where each is explained): change both together
    static final float DAY_FROM = 0.28F, DAY_FULL = 0.5F, DAY_WHITE = 0.35F, DAY_KEEP = 0.75F, SUN_FROM = 0.8F, SUN_EASE = 0.5F,
            BLOCK_FULL = 0.2F;

    /** The game's LightmapInfo block (Lightmap's own layout). */
    private static final int UBO_SIZE = new Std140SizeCalculator().putFloat().putFloat().putFloat().putFloat().putFloat().putFloat()
            .putVec3().putVec3().putVec3().putVec3().get();
    private static MappableRingBuffer ubo;      // made on first draw, when the device exists
    private static boolean failed;              // a draw threw: the game's own lightmap from then on

    /** This frame's lightmap is ours: the held light reads {@link #lightmap} and {@link #DAY}. */
    private static boolean active;
    /** The day's share at each sky level this frame (the shader's {@code day}); all 0 while not {@link #active}. */
    static final float[] DAY = new float[16];
    // the inputs, kept for the mirror (Vector3fc's are swapped whole by the game, never changed in place)
    private static LightmapRenderState state;

    static void init(IEventBus modBus) {
        modBus.addListener(RegisterRenderPipelinesEvent.class, e -> e.registerOptionalPipeline(PIPELINE));
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> frame());
    }

    static boolean active() {
        return active;
    }

    private static void frame() {
        Minecraft mc = Minecraft.getInstance();
        GameRenderState g = mc.gameRenderer.gameRenderState();
        LightmapRenderState s = g.lightmapRenderState;
        boolean was = active;
        active = false;
        if (!failed && g.shouldRenderLevel && DelveClientConfig.dayLight() && !Companions.shaderPackActive()) {
            var pipeline = compiled();
            if (pipeline != null) {
                // turned on since the last tick's update: draw now rather than show the game's for up to a tick
                if (s.needsUpdate || !was) draw(mc, s, pipeline);
                active = !failed;
            }
        }
        state = s;
        for (int i = 0; i < 16; i++) DAY[i] = active ? day(i / 15F, s) : 0F;
    }

    private static CompiledRenderPipeline compiled() {
        try {
            return RenderSystem.getCompiledPipelineNullable(PIPELINE);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void draw(Minecraft mc, LightmapRenderState s, CompiledRenderPipeline pipeline) {
        try {
            if (ubo == null) ubo = new MappableRingBuffer(() -> "awaken day lightmap", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
            try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
                Std140Builder.intoBuffer(view.data())
                        .putFloat(s.skyFactor)
                        .putFloat(s.blockFactor)
                        .putFloat(s.nightVisionEffectIntensity)
                        .putFloat(s.darknessEffectScale)
                        .putFloat(s.bossOverlayWorldDarkening)
                        .putFloat(s.brightness)
                        .putVec3(s.blockLightTint)
                        .putVec3(s.skyLightColor)
                        .putVec3(s.ambientColor)
                        .putVec3(s.nightVisionColor);
            }
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
                    .createRenderPass(() -> "awaken day lightmap", mc.gameRenderer.levelLightmap(), Optional.empty())) {
                pass.setPipeline(pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("LightmapInfo", ubo.currentBuffer());
                pass.draw(3, 1, 0, 0);
            }
            ubo.rotate();
            s.needsUpdate = false;   // this tick's texture is drawn: the game's own pass skips it
        } catch (RuntimeException e) {
            failed = true;
            Awaken.LOG.error("[delve] the day lightmap failed; the game's own lightmap from now on", e);
        }
    }

    private static float brightness(float level) {
        return level / (4F - 3F * level);
    }

    private static float smooth(float from, float to, float x) {
        float t = Mth.clamp((x - from) / (to - from), 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** The shader's {@code day} at a sky level (0-1): by the sky's own brightness, so nothing at night. */
    private static float day(float skyLevel, LightmapRenderState s) {
        return smooth(DAY_FROM, DAY_FULL, brightness(skyLevel) * s.skyFactor);
    }

    private static float c(Vector3fc v, int i) {
        return i == 0 ? v.x() : i == 1 ? v.y() : v.z();
    }

    /**
     * The lightmap's colour at a block light level (0-15, fractional allowed: a held flame's level less its distance) and
     * a sky level, as {@code day_lightmap.fsh} computes it, into {@code out} (r, g, b). Only while {@link #active}.
     */
    static void lightmap(float block, int sky, float[] out) {
        LightmapRenderState s = state;
        float bl = Mth.clamp(block / 15F, 0F, 1F), sl = Mth.clamp(sky, 0, 15) / 15F;
        float bb = brightness(bl) * s.blockFactor, sb = brightness(sl) * s.skyFactor;
        float day = smooth(DAY_FROM, DAY_FULL, sb);
        float para = (2F * bl - 1F) * (2F * bl - 1F);
        float white = 0.9F * para * Mth.lerp(day, 1F, DAY_WHITE);
        float boss = s.bossOverlayWorldDarkening;
        float peak = -Float.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            float v = Math.max(c(s.ambientColor, i), c(s.nightVisionColor, i) * s.nightVisionEffectIntensity);
            v += c(s.skyLightColor, i) * sb;
            v += Mth.lerp(white, c(s.blockLightTint, i), 1F) * bb;
            v = Mth.lerp(boss, v, v * (i == 0 ? 0.7F : 0.6F));
            v -= s.darknessEffectScale;
            out[i] = v;
            peak = Math.max(peak, v);
        }
        float keep = DAY_KEEP * day * (1F - SUN_EASE * smooth(SUN_FROM, 1F, sb)) * smooth(0F, BLOCK_FULL, bb);
        float max = 0F;
        for (int i = 0; i < 3; i++) {
            float clipped = Mth.clamp(out[i], 0F, 1F);
            float kept = peak > 1F ? Math.max(out[i] / peak, 0F) : clipped;
            out[i] = Mth.lerp(keep, clipped, kept);
            max = Math.max(max, out[i]);
        }
        if (max <= 0F) return;
        float inv = 1F - max, scaled = (1F - inv * inv * inv * inv) / max;
        for (int i = 0; i < 3; i++) out[i] = Mth.lerp(s.brightness, out[i], out[i] * scaled);
    }
}
