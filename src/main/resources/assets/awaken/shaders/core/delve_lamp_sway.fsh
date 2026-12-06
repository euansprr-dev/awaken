#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

// The held light's lit copy of a block (SPEC 28.3 "Held light", delve.client.DelveRender.LIT_SWAY): the block's own
// texel times the light, added (lightning blend: colour weighted by alpha, added). A texel is dropped exactly where the
// terrain drops it, by the layer the terrain drew the quad in (the vertex shader's layerMode): a solid quad, and leaves
// when the game draws them opaque, keeps every texel (dropping a leaf's see-through texels left them dark among lit
// ones); a cutout quad drops what is under half; a translucent one is weighted by its own alpha (Sodium's 0.01 cut).

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in float layerMode;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
    float strength = vertexColor.a;
    if (layerMode > 1.5) {
        if (tex.a < 0.01) discard;
        strength *= tex.a;
    } else if (layerMode > 0.5) {
        if (tex.a < 0.5) discard;
    }
    fragColor = vec4(tex.rgb * vertexColor.rgb, strength) * ColorModulator;
}
