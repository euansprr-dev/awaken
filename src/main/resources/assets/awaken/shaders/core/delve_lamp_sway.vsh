#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The held light's lit copy of a block (SPEC 28.3 "Held light", delve.client.DelveRender.LIT_SWAY): drawn again over
// itself, additively, and moved here exactly as Awaken's waving terrain shader moves the block under it, so a lit leaf
// or blade stays on its leaf or blade in any wind. It was drawn still while the terrain swayed: the light slid off as
// bright ghosts and a face that swayed toward you hid its own light (Euan, 2026-12-06: "Looks dark and glitchy, and
// the light makes waves of weird shadows").
//
// POSITION_TEX_LIGHTMAP_COLOR. Colour is the light (its alpha the strength). UV2.x is the sway marker, the quad's baked
// colour alpha exactly as the terrain's vertex carries it (WavingModel: 254 a leaf, 213..253 a plant, 255 still);
// UV2.y is the face the copy was nudged off along (0..5, a Direction ordinal) plus 8 x the terrain's layer for the
// fragment shader (0 solid, 1 cutout, 2 translucent).
//
// Nothing sways unless the terrain's does: the marker only exists while Awaken's waving pack is on, and the wind
// texels (the same block atlas corner the terrain reads) carry no signature otherwise.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in ivec2 UV2;
layout(location = 3) in vec4 Color;

// the block atlas: the texture the fragment shader samples, read here for the wind texels
uniform sampler2D Sampler0;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out float layerMode;

// DelveRender.NUDGE: the copy sits this far off its face, along the face's direction
const float NUDGE = 0.0015;
const vec3 FACE_STEP[6] = vec3[](vec3(0.0, -1.0, 0.0), vec3(0.0, 1.0, 0.0), vec3(0.0, 0.0, -1.0), vec3(0.0, 0.0, 1.0),
        vec3(-1.0, 0.0, 0.0), vec3(1.0, 0.0, 0.0));

// AWAKEN sway ------------------------------------------------------------------------------------------------------
// A copy of the waving block in resourcepacks/awaken_waving_leaves/assets/sodium/shaders/blocks/block_layer_opaque.vsh
// (itself a line-by-line mirror of dev.awaken.terrain.SwayMath): change one, change all three. Only three lines differ,
// each marked HELD: the atlas is Sampler0 here (u_BlockTex there), and the world position is rebuilt from this frame's
// camera (_awk_world) rather than from Sodium's render region. Sodium's terrain shader can't include a file of ours
// (Awaken only swaps its vertex shader, and only for the exact Sodium it was written against), so the code is copied.
const float AWK_LEAF_ALPHA = 254.0 / 255.0;
const uint AWK_SIGNATURE = 0x444E5741u; // "AWND", little-endian
const float AWK_TAU = 6.28318530718;
const int AWK_TEXELS = 45;
const int AWK_T_TIME = 1;
const int AWK_T_CAM = 2;
const int AWK_T_DIR = 5;
const int AWK_T_STEADY = 6;
const int AWK_T_PROFILE_OFF = 7;
const int AWK_T_GUST = 8;
const int AWK_T_PLANT = 40;
const int AWK_T_FEET = 41;
const int AWK_T_PUSH = 44;

vec4 _awk_bytes(ivec2 p) {
    return round(texelFetch(Sampler0, p, 0) * 255.0); // HELD: Sampler0
}

uint _awk_u32(ivec2 p) {
    uvec4 b = uvec4(_awk_bytes(p));
    return b.r | (b.g << 8u) | (b.b << 16u) | (b.a << 24u);
}

float _awk_f32(ivec2 p) {
    return uintBitsToFloat(_awk_u32(p));
}

uint _awk_hash(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return v.x ^ v.y ^ v.z;
}

// sin of a phase in turns, reduced first
float _awk_sin(float turns) {
    return sin(AWK_TAU * fract(turns));
}

// a time phase: k whole turns in 2048 s
float _awk_tt(float t, float k) {
    return t * (k / 2048.0);
}

// a phase fixed in the world: (nx, nz) whole turns in 4096 blocks
float _awk_wt(vec2 xz, vec2 n) {
    return dot(xz, n) * (1.0 / 4096.0);
}

// The wind header every swaying vertex reads.
struct AwkWind {
    ivec2 base;
    float t;
    vec3 cam;
    vec2 dir;
    float steady;
    float leafAmp;
    float profileOff;
};

bool _awk_wind(out AwkWind w) {
    w.base = textureSize(Sampler0, 0) - ivec2(AWK_TEXELS, 1); // HELD: Sampler0
    if (_awk_u32(w.base) != AWK_SIGNATURE) return false;
    w.t = _awk_f32(w.base + ivec2(AWK_T_TIME, 0));
    w.cam = vec3(_awk_f32(w.base + ivec2(AWK_T_CAM, 0)), _awk_f32(w.base + ivec2(AWK_T_CAM + 1, 0)), _awk_f32(w.base + ivec2(AWK_T_CAM + 2, 0)));
    vec4 d = _awk_bytes(w.base + ivec2(AWK_T_DIR, 0));
    vec2 dir = vec2(d.r + d.g * 256.0, d.b + d.a * 256.0) * (2.0 / 65535.0) - 1.0;
    w.dir = dir * inversesqrt(max(dot(dir, dir), 1e-4));
    vec4 st = _awk_bytes(w.base + ivec2(AWK_T_STEADY, 0));
    w.steady = (st.r + st.g * 256.0) / 65535.0;
    w.leafAmp = st.b / 255.0 * 0.25;
    w.profileOff = _awk_f32(w.base + ivec2(AWK_T_PROFILE_OFF, 0));
    return true;
}

// HELD: the terrain rebuilds the world position (x, z less whole 4096-block wraps) from Sodium's region offset, rounded
// to whole regions against the camera Awaken wrote. That comes to the true position less the wraps the written camera
// was taken by; here the same from the game's own camera (Globals: its block and the offset from it) and the vertex
// relative to that camera. The two cameras are at most a frame apart, far less than half a wrap.
vec3 _awk_world(AwkWind w, vec3 rel) {
    int kx = int(round((float(CameraBlockPos.x) - w.cam.x) / 4096.0));
    int kz = int(round((float(CameraBlockPos.z) - w.cam.z) / 4096.0));
    return vec3(float(CameraBlockPos.x - kx * 4096), float(CameraBlockPos.y), float(CameraBlockPos.z - kz * 4096)) + (rel - CameraOffset);
}

// One gust sample of the profile (16-bit, two to a texel).
float _awk_gust_sample(AwkWind w, int i) {
    vec4 b = _awk_bytes(w.base + ivec2(AWK_T_GUST + (i >> 1), 0));
    return ((i & 1) == 0 ? b.r + b.g * 256.0 : b.b + b.a * 256.0) / 65535.0;
}

// The gust passing a place: the profile along the wind, 4 blocks a sample on a grid fixed in the world.
float _awk_gust_at(AwkWind w, vec2 xz) {
    float gi = clamp((dot(xz - w.cam.xz, w.dir) - w.profileOff) * 0.25 + 31.5, 0.0, 63.0);
    int i0 = int(gi);
    return mix(_awk_gust_sample(w, i0), _awk_gust_sample(w, min(i0 + 1, 63)), gi - float(i0));
}

// Offset for one leaf vertex (regionPos: here the vertex relative to the camera, which _awk_world takes).
vec3 _awk_leaf_offset(vec3 regionPos) {
    AwkWind w;
    if (!_awk_wind(w)) return vec3(0.0);
    vec3 wp = _awk_world(w, regionPos);
    float gust = _awk_gust_at(w, wp.xz);
    float push = min(1.0, w.steady * (0.6 + 0.8 * gust) + 0.25 * gust); // Wind.strength
    push *= 0.4 + 0.6 * gust; // the sway itself mostly comes with the gusts

    float sway = _awk_sin(_awk_tt(w.t, 551.0) + _awk_wt(wp.xz, vec2(150.0, 202.0)) + wp.y * (0.21 / AWK_TAU));
    float crossSway = _awk_sin(_awk_tt(w.t, 945.0) + _awk_wt(wp.xz, vec2(372.0, -274.0)) + wp.y * (0.37 / AWK_TAU));
    ivec3 q = ivec3(floor(wp * 16.0 + 0.5));
    uint h = _awk_hash(uvec3(ivec3(q.x & 65535, q.y + 1048576, q.z & 65535)));
    float flutter = _awk_sin(_awk_tt(w.t, 2376.0) + float(h & 1023u) / 1024.0);

    vec2 side = vec2(-w.dir.y, w.dir.x);
    vec3 offset;
    offset.xz = w.dir * (0.5 + 0.5 * sway + 0.2 * flutter) + side * (0.35 * crossSway);
    offset.y = 0.3 * crossSway * sway + 0.25 * flutter;
    return offset * (w.leafAmp * push);
}

// A plant vertex's alpha is 253 - code (PlantSway): code = mode * 8 + level - 1, or 40 for a pad floating on water.
const float AWK_PLANT_MIN = 212.5; // alpha * 255 above this and below 253.5: a plant
const int AWK_MODE_ROOTED = 0;
const int AWK_MODE_HANGING = 1;
const int AWK_MODE_WATER = 2;
const int AWK_MODE_WALL_X = 3;
const int AWK_MODE_WALL_Z = 4;
const int AWK_FLOAT_CODE = 40;
const float AWK_PLANT_FADE = 72.0;
const float AWK_PLANT_FAR = 112.0;

// Offset for one plant vertex (regionPos as for leaves; rel: the vertex relative to the camera); tint comes back above
// 1 on grass tips while a gust front bends them.
vec3 _awk_plant_offset(vec3 regionPos, vec3 rel, int code, out float tint) {
    tint = 1.0;
    float dist2 = dot(rel, rel);
    if (dist2 > AWK_PLANT_FAR * AWK_PLANT_FAR) return vec3(0.0); // no texel read for far plants
    float dist = sqrt(dist2);
    float near = 1.0 - smoothstep(AWK_PLANT_FADE, AWK_PLANT_FAR, dist);
    AwkWind w;
    if (!_awk_wind(w)) return vec3(0.0);
    vec4 plant = _awk_bytes(w.base + ivec2(AWK_T_PLANT, 0)) / 255.0;
    float air = plant.x * 0.5, water = plant.y * 0.5, sheen = plant.z * 0.5;
    if (air == 0.0 && water == 0.0) return vec3(0.0); // plants switched still (debug 3): skip the rest
    vec3 wp = _awk_world(w, regionPos); // x, z modulo 4096; y is the true height

    if (code == AWK_FLOAT_CODE) {
        float bob = _awk_sin(_awk_tt(w.t, 717.0) + _awk_wt(wp.xz, vec2(847.0, 587.0)))
                + 0.4 * _awk_sin(_awk_tt(w.t, 1311.0) + _awk_wt(wp.xz, vec2(-456.0, 717.0)));
        return vec3(0.0, bob * (0.006 + 0.01 * w.steady) * near, 0.0);
    }

    int mode = code >> 3;
    float weight = float((code & 7) + 1) * 0.25;
    vec3 off = vec3(0.0);

    if (mode == AWK_MODE_WATER) {
        float a = 1.1 * _awk_sin(_awk_wt(wp.xz, vec2(14.0, 11.0))) + 0.7 * _awk_sin(_awk_wt(wp.xz, vec2(-8.0, 19.0)));
        vec2 axis = vec2(cos(a), sin(a));
        float ph = _awk_wt(wp.xz, vec2(202.0, 150.0)) - wp.y * (0.45 / AWK_TAU);
        float ph2 = _awk_wt(wp.xz, vec2(323.0, 240.0)) - wp.y * (0.72 / AWK_TAU) + 1.3 / AWK_TAU;
        float surge = _awk_sin(_awk_tt(w.t, 410.0) + ph);
        float roll = _awk_sin(_awk_tt(w.t, 717.0) + ph2);
        off.xz = (axis * (0.8 * surge + 0.2 * roll) + vec2(-axis.y, axis.x) * (0.3 * roll)) * (water * weight);
        off.y = -0.5 * dot(off.xz, off.xz) / max(weight, 0.5);
        return off * near;
    }

    float expo = smoothstep(30.0, 50.0, wp.y) * plant.w;
    float gust = _awk_gust_at(w, wp.xz) * expo;
    float s = mix(0.12, min(1.0, w.steady * (0.6 + 0.8 * gust) + 0.25 * gust), expo); // Wind.strength

    float warp = (1.7 / AWK_TAU) * _awk_sin(_awk_wt(wp.xz, vec2(-189.0, 267.0)));
    bool hanging = mode != AWK_MODE_ROOTED;
    float yt = hanging ? wp.y * (0.7 / AWK_TAU) : 0.0;
    float ph1 = _awk_wt(wp.xz, vec2(541.0, 306.0)) + warp + yt;
    float ph2 = _awk_wt(wp.xz, vec2(741.0, 420.0)) + 1.37 * (warp + yt) + 2.1 / AWK_TAU;
    float phc = _awk_wt(wp.xz, vec2(-128.0, 655.0)) + 0.5 * (warp + yt);
    float sway = 0.72 * _awk_sin(_awk_tt(w.t, hanging ? 922.0 : 1536.0) + ph1) + 0.28 * _awk_sin(_awk_tt(w.t, hanging ? 1597.0 : 2662.0) + ph2);
    float crossSway = _awk_sin(_awk_tt(w.t, hanging ? 700.0 : 1167.0) + phc);
    float lean = s * (0.35 + 0.65 * s);       // a lean downwind that deepens as a front passes
    float swing = (0.3 + 0.5 * s) * (0.4 + 0.6 * expo); // and the to-and-fro around it
    vec2 side = vec2(-w.dir.y, w.dir.x);
    off.xz = (w.dir * (lean + swing * sway) + side * (0.4 * swing * crossSway)) * (air * weight);

    if (mode == AWK_MODE_ROOTED) {
        if (dist2 < 100.0) {
            vec3 feet = vec3(_awk_f32(w.base + ivec2(AWK_T_FEET, 0)), _awk_f32(w.base + ivec2(AWK_T_FEET + 1, 0)), _awk_f32(w.base + ivec2(AWK_T_FEET + 2, 0)));
            vec3 d = wp - feet;
            d.xz -= round(d.xz / 4096.0) * 4096.0;
            float r = length(d.xz);
            if (r < 1.3 && d.y > -0.5 && d.y < 2.6) {
                float push = _awk_bytes(w.base + ivec2(AWK_T_PUSH, 0)).x / 255.0;
                float k = 1.0 - r / 1.3;
                k *= k;
                float wt = min(weight, 1.0);
                off.xz += d.xz / max(r, 0.05) * (k * push * wt);
                off.y -= k * push * 0.35 * wt;
            }
        }
        tint = 1.0 + sheen * 0.5 * gust * min(weight, 1.0) * near;
    }
    off.y += (hanging ? 0.5 : -0.5) * dot(off.xz, off.xz) / max(weight, 0.5);
    if (mode == AWK_MODE_WALL_X) off.x = 0.0;
    if (mode == AWK_MODE_WALL_Z) off.z = 0.0;
    return off * near;
}
// ----------------------------------------------------------------------------------------------------------------

void main() {
    vec3 pos = Position;
    vec4 color = Color;
    // the terrain's test on the same alpha byte: above 212.5 and below 254.5 sways, 254 is a leaf
    int marker = UV2.x;
    if (marker > 212 && marker < 255) {
        // the sway is taken where the terrain's own vertex is, before the copy's nudge off its face
        int face = UV2.y & 7;
        vec3 at = face < 6 ? Position - FACE_STEP[face] * NUDGE : Position;
        if (marker == 254) {
            pos += _awk_leaf_offset(at);
        } else {
            float tint;
            pos += _awk_plant_offset(at, at, 253 - marker, tint);
            color.rgb = min(color.rgb * tint, vec3(1.0));
        }
    }
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    texCoord0 = UV0;
    vertexColor = color;
    layerMode = float(UV2.y >> 3);
}
