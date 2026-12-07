#version 330
#extension GL_ARB_separate_shader_objects : require

// AWAKEN Far Sight: the game's own clouds while it draws (farsight.client.FarClouds). The game's clouds.vsh as it is in
// 26.3, from the same buffers, with the point itself handed on in place of its distance: the fragment shader needs it.
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

const int FLAG_MASK_DIR = 7, FLAG_INSIDE_FACE = 1 << 4, FLAG_USE_TOP_COLOR = 1 << 5, FLAG_EXTRA_Z = 1 << 6, FLAG_EXTRA_X = 1 << 7;

layout(std140) uniform CloudInfo {
    vec4 CloudColor;
    vec3 CloudOffset;
    vec3 CellSize;
};

uniform isamplerBuffer CloudFaces;

layout(location = 0) out vec3 vPos;
layout(location = 1) out vec4 vColor;

// a face's corner, by its direction and number (the game's own packed table)
vec3 corner(int index) {
    return vec3(float((0xF03CC3 >> index) & 1), float((0x6666F0 >> index) & 1), float((0xC3F066 >> index) & 1));
}

void main() {
    int quadVertex = gl_VertexIndex % 4, index = (gl_VertexIndex / 4) * 3;
    int cellX = texelFetch(CloudFaces, index).r, cellZ = texelFetch(CloudFaces, index + 1).r, flags = texelFetch(CloudFaces, index + 2).r;
    int direction = flags & FLAG_MASK_DIR;
    cellX = (cellX << 1) | ((flags & FLAG_EXTRA_X) >> 7);
    cellZ = (cellZ << 1) | ((flags & FLAG_EXTRA_Z) >> 6);
    vec3 at = corner(direction * 4 + ((flags & FLAG_INSIDE_FACE) != 0 ? 3 - quadVertex : quadVertex));
    vPos = (at + vec3(cellX, 0, cellZ)) * CellSize + CloudOffset;
    gl_Position = ProjMat * ModelViewMat * vec4(vPos, 1.0);
    // the game's shade by face: under 0.7, over 1, north and south 0.8, west and east 0.9
    float shade = (flags & FLAG_USE_TOP_COLOR) != 0 || direction == 1 ? 1.0 : (direction == 0 ? 0.7 : (direction < 4 ? 0.8 : 0.9));
    vColor = vec4(vec3(shade), 1.0) * CloudColor;
}
