// AWAKEN Lens, the bloom prefilter's body, shared by lens_prefilter.fsh (Swift) and lens_prefilter_lit.fsh (Cinematic
// and Ultra, LENS_LIGHT: Lens 2's clouds join the sky). Include lens_far.glsl first.
uniform sampler2D InSampler;     // the frame, bilinear
uniform sampler2D DepthSampler;  // its depth: reversed-Z, so the sky keeps the cleared 0
uniform sampler2D FarDepthSampler; // far terrain's depth (Distant Horizons), when it draws
uniform sampler2D FarTrustSampler; // whether that depth has proven itself (lens_far_probe)
uniform sampler2D ParamsSampler;
#ifdef LENS_LIGHT
uniform sampler2D CloudsSampler;   // Lens 2's clouds (lens_clouds.fsh): rgb their light, a what shows through
uniform sampler2D FrameSampler;    // LensFrame: texel 22 w the Air
uniform sampler2D GlowSampler;     // LensGlow's layer: the light laid over the finished picture (the power effects)
#include <awaken:lens_frame.glsl>
#include <awaken:lens_air.glsl>
#include <awaken:lens_storm_frame.glsl>
#include <awaken:lens_cloud_cells.glsl>
#include <awaken:lens_storm_blocks.glsl>
#include <awaken:lens_cloud_walk.glsl>
#endif

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) out vec4 fragColor;

#include <awaken:lens_block.glsl>

#ifdef LENS_UNIFORMS
vec4 P(int i) { return LensP[i]; }
#else
vec4 P(int i) { return LensUse.x > 0.5 ? LensP[i] : texelFetch(ParamsSampler, ivec2(i, 0), 0); }
#endif

void main() {
    // four bilinear taps, each the mean of a 2x2 block: a cheap box filter that keeps small lights from flickering
    vec2 t = 1.0 / InSize;
    vec3 c = (texture(InSampler, texCoord + t * vec2(-1.0, -1.0)).rgb + texture(InSampler, texCoord + t * vec2(1.0, -1.0)).rgb
            + texture(InSampler, texCoord + t * vec2(-1.0, 1.0)).rgb + texture(InSampler, texCoord + t * vec2(1.0, 1.0)).rgb) * 0.25;
    float sky = texture(DepthSampler, texCoord).r < 1.0e-7 ? 1.0 : 0.0;
    vec4 p0 = P(0);
    float farDepth = sky > 0.5 && p0.b > 0.5 ? texture(FarDepthSampler, texCoord).r : 0.0;
    bool farLand = sky > 0.5 && p0.b > 0.5 && farHit(farDepth, farFlags(p0), texelFetch(FarTrustSampler, ivec2(0, 0), 0));
#ifdef LENS_LIGHT
    // the light the chain's last pass lays over the picture is not in the frame (SPEC §22 "Light over the Air": the
    // power effects are drawn into Lens's layer, never into the frame it reads), and it blooms as the frame does:
    // it joins what blooms here as it will lie there (premultiplied colour over what it covers; one clear texel on
    // a frame nothing drew)
    {
        vec4 glow = texture(GlowSampler, texCoord);
        c = c * (1.0 - glow.a) + glow.rgb;
    }
    // the clouds are part of the sky that blooms and that the shafts are made of: bright edges glow, cloud cuts the rays
    // (Lite, parameter texel 25 r, draws no far clouds' buffer: its sampler is a stand-in)
    vec4 cl = P(25).r > 0.5 ? vec4(0.0, 0.0, 0.0, 1.0) : texture(CloudsSampler, texCoord);
    {
        // the Air's near clouds in front of the others: walked here at this pass's own half size (lens_cloud_walk.glsl)
        float dz = texture(DepthSampler, texCoord).r;
        vec3 pw = unproject(frameMat(0), texCoord, sky > 0.5 ? 1.0e-5 : dz, F(16).x > 0.5);
        // (a storm cell's blocks first, as the composite has them: a storm in front of the sun cuts its glow and rays)
        vec3 nv = normalize(pw);
        // (far land hides the ones behind it here too, or they glow through the mountain)
        float reachTo = farLand ? cloudAlong(farView(farDepth, farFlags(p0), P(15), p0.g > 0.5), nv) : (sky > 0.5 ? 1.0e9 : length(pw)), stormAt;
        vec4 sb = stormBlocks(nv, reachTo, stormAt);
        cl = vec4(sb.rgb + sb.a * cl.rgb, sb.a * cl.a);
        if (sb.a < 0.5) reachTo = min(reachTo, stormAt);
        vec4 cb = cloudNear(nv, reachTo);
        cl = vec4(cb.rgb + cb.a * cl.rgb, cb.a * cl.a);
    }
    // (the shafts read the open sky's own brightness: bright cloud tops below the camera mustn't streak into rays)
    float openLuma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    if (sky > 0.5) c = c * cl.a + cl.rgb;
#endif
    // far terrain isn't open sky (no sky bloom or light shafts through it), by its own depth once Lens trusts that
    // skyLit: how much of what is bright here is the sky's own light, which blooms by the look's sky bloom
    float skyLit = sky;
    if (farLand) {
        sky = 0.0;
        skyLit = 0.0;
#ifdef LENS_LIGHT
        // far land that came with the Air's fog on it (SPEC §22 "One air to the horizon"; the real chunks get theirs after
        // this pass) is pale with the sky's light, not bright of itself: as a surface it would glow four times the sky
        // beside it and veil the trees in front. By the fog's own brightness, so a far city's lamps glow by night.
        vec3 fogC = P(10).rgb;
        if (F(62).z > 0.0) skyLit = smoothstep(0.45, 0.80, max(fogC.r, max(fogC.g, fogC.b)));
#endif
    }
    vec4 b = P(6);                    // r bloom strength/2, g threshold, b sky bloom, a shaft strength
    // keyed on the brightest channel, not luminance: Awaken's glows are saturated (pink vortices, blue runes, red
    // eyes) and luminance alone would never let them bloom; plain white surfaces (clouds, snow) bloom less
    float hi = max(c.r, max(c.g, c.b)), lo = min(c.r, min(c.g, c.b));
    float sat = hi > 1.0e-4 ? (hi - lo) / hi : 0.0;
    // soft-knee threshold: lights fade into the bloom instead of popping in
    float knee = 0.22;
    float soft = clamp(hi - b.g + knee, 0.0, 2.0 * knee);
    soft = soft * soft / (4.0 * knee + 1.0e-4);
    float w = max(soft, hi - b.g) / max(hi, 1.0e-4);
    w = clamp(w, 0.0, 1.0) * mix(0.45, 1.0, sat) * mix(1.0, b.b, skyLit);
    // AWAKEN's glows (bright, saturated, not a warm hue: runes, vortices, the Signal's blue, eyes) bloom more than lit
    // surfaces of the same brightness, by the look's glow (texel 20 a; Lens 2)
    float cool = c.b >= c.g * 0.9 || (c.g > c.r && c.b > c.r) ? 1.0 : 0.0;
    w *= 1.0 + 1.5 * P(20).a * smoothstep(0.6, 0.9, hi) * smoothstep(0.45, 0.8, sat) * cool;
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
#ifdef LENS_LIGHT
    if ((LensUse.x > 0.5 ? LensF[22] : texelFetch(FrameSampler, ivec2(22, 0), 0)).w > 0.0) {
        // the Air: its rays are made of the open sky whatever its colour (the light is the sun's own neighbourhood, by
        // the shafts pass), and its clouds are solid: they cut a ray whole
        sky *= cl.a;
        luma = 1.0;
    } else {
        // (only partly: soft clouds cutting the rays fully streak the whole sky like rain curtains)
        sky *= mix(1.0, cl.a, 0.6);
        luma = openLuma;
    }
#endif
    fragColor = vec4(c * w, sky * smoothstep(0.35, 0.95, luma));
}
