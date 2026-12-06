#version 330
#extension GL_ARB_separate_shader_objects : require

// Placed light by day (SPEC 28.3, delve.client.DayLight): Minecraft 26.3's lightmap.fsh, the same in every line but
// those marked AWAKEN, drawn in its place while the setting day_light is on. In the game's own sum, a torch under a sunny
// roof is clipped to plain white with the sky (sky alone is near 1 there), and its tint mixed toward white at bright
// levels, so a lit torch in the day left the floor as it was (Euan, 2026-12-06: "light sources during the day ... not
// lighting anything"). By day a clipped sum keeps the light's hue instead, so a torch leaves a warm pool. Where nothing
// is clipped, at night (the sky factor is 0.24 then), under ground, in the Nether and the End, and anywhere with no block
// light, every texel is exactly vanilla's. delve.client.DayLight.lightmap mirrors this for the held light: change both.

layout(std140) uniform LightmapInfo {
    float SkyFactor;
    float BlockFactor;
    float NightVisionFactor;
    float DarknessScale;
    float BossOverlayWorldDarkeningFactor;
    float BrightnessFactor;
    vec3 BlockLightTint;
    vec3 SkyLightColor;
    vec3 AmbientColor;
    vec3 NightVisionColor;
} lightmapInfo;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// AWAKEN: how much of the day's treatment a texel takes, by its sky's own brightness (the curve times the sky factor):
// none up to DAY_FROM (night's whole sky is 0.24, the day's sky light 9 is 0.27), all of it from DAY_FULL (sky light 12)
const float DAY_FROM = 0.28;
const float DAY_FULL = 0.5;
// AWAKEN: by day the brightest block light mixes this share of vanilla's way toward white, so a torch stays warm
const float DAY_WHITE = 0.35;
// AWAKEN: by day a sum past 1 keeps this share of its hue instead of clipping to white
const float DAY_KEEP = 0.75;
// AWAKEN: in the open sun (sky brightness from SUN_FROM to 1) that share eases by SUN_EASE: a torch at noon is gentle
const float SUN_FROM = 0.8;
const float SUN_EASE = 0.5;
// AWAKEN: block brightness by which the hue is kept in full (a faint edge of light fades in from nothing)
const float BLOCK_FULL = 0.2;

float get_brightness(float level) {
    return level / (4.0 - 3.0 * level);
}

vec3 notGamma(vec3 color) {
    float maxComponent = max(max(color.x, color.y), color.z);
    float maxInverted = 1.0f - maxComponent;
    float maxScaled = 1.0f - maxInverted * maxInverted * maxInverted * maxInverted;
    return color * (maxScaled / maxComponent);
}

float parabolicMixFactor(float level) {
    return (2.0 * level - 1.0) * (2.0 * level - 1.0);
}

void main() {
    // Calculate block and sky brightness levels based on texture coordinates
    float block_level = floor(texCoord.x * 16) / 15;
    float sky_level = floor(texCoord.y * 16) / 15;

    float block_brightness = get_brightness(block_level) * lightmapInfo.BlockFactor;
    float sky_brightness = get_brightness(sky_level) * lightmapInfo.SkyFactor;

    // AWAKEN: the day's share here
    float day = smoothstep(DAY_FROM, DAY_FULL, sky_brightness);

    // Calculate ambient color with or without night vision
    vec3 nightVisionColor = lightmapInfo.NightVisionColor * lightmapInfo.NightVisionFactor;
    vec3 color = max(lightmapInfo.AmbientColor, nightVisionColor);

    // Add sky light
    color += lightmapInfo.SkyLightColor * sky_brightness;

    // Add block light
    vec3 BlockLightColor = mix(lightmapInfo.BlockLightTint, vec3(1.0), 0.9 * parabolicMixFactor(block_level) * mix(1.0, DAY_WHITE, day)); // AWAKEN: * mix(...)
    color += BlockLightColor * block_brightness;

    // Apply boss overlay darkening effect
    color = mix(color, color * vec3(0.7, 0.6, 0.6), lightmapInfo.BossOverlayWorldDarkeningFactor);

    // Apply darkness effect scale
    color = color - vec3(lightmapInfo.DarknessScale);

    // AWAKEN: where the sum passes 1, vanilla clips each channel to 1 (white); by day it keeps part of the hue instead,
    // scaling the whole colour down to its brightest channel. Below 1 nothing changes.
    vec3 clipped = clamp(color, 0.0, 1.0);
    float peak = max(max(color.r, color.g), color.b);
    vec3 kept = peak > 1.0 ? max(color / peak, vec3(0.0)) : clipped;
    float keep = DAY_KEEP * day * (1.0 - SUN_EASE * smoothstep(SUN_FROM, 1.0, sky_brightness)) * smoothstep(0.0, BLOCK_FULL, block_brightness);

    // Apply brightness
    color = mix(clipped, kept, keep); // AWAKEN: was clamp(color, 0.0, 1.0)
    vec3 notGamma = notGamma(color);
    color = mix(color, notGamma, lightmapInfo.BrightnessFactor);

    fragColor = vec4(color, 1.0);
}
