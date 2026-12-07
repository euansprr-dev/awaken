#version 330
#extension GL_ARB_separate_shader_objects : require

// AWAKEN Far Sight: the game's own clouds while it draws (farsight.client.FarClouds; with Lens's clouds on, the game draws
// none). Far Sight keeps its depth to itself, so by the game's alone a cloud behind a far mountain stood in front of it,
// and no cloud had any of the haze the mountain has. Here far land hides what is behind it, a cloud thins where it meets
// the land (cloudMeets, as Lens's do), and it has Far Sight's own air on it. Otherwise the game's clouds.fsh.
#include <minecraft:fog.glsl>
#include <awaken:farsight.glsl>
#include <awaken:farsight_air.glsl>

uniform sampler2D FarLandSampler;   // Far Sight's depth, the frame's own size

layout(location = 0) in vec3 vPos;
layout(location = 1) in vec4 vColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vColor;
    float dist = length(vPos);
    color.a *= 1.0 - linear_fog_value(dist, 0.0, FogCloudsEnd);
    // how far the land is straight along the view (FarDepth's planes; their second is near 0 where the device's depth is 0
    // to 1 and under -1 where it isn't; open sky reads as the far plane), then along this line of sight
    float depth = texelFetch(FarLandSampler, clamp(ivec2(gl_FragCoord.xy), ivec2(0), textureSize(FarLandSampler, 0) - 1), 0).r;
    float land = FarDepth.x / ((FarDepth.y > -0.5 ? depth : depth * 2.0 - 1.0) - FarDepth.y);
    color.a *= cloudMeets(dist, (land * gl_FragCoord.w - 1.0) * dist);
    // (and no depth where nothing is left of it)
    if (color.a < 0.004) discard;
    // Where Lens's Air fogs the land, its composite fogs these too, by their depth: none of it here.
    color.rgb = mix(farOwnAir(color.rgb, vPos), color.rgb, min(FarLens.w, 1.0));
    fragColor = color;
}
