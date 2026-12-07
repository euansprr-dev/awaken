// AWAKEN Lens 2 (SPEC §22): the frame's float values (dev.awaken.lens.client.LensFrame, 64x1 RGBA32F) and the terrain's
// heights (lens_height.glsl). Needs FrameSampler declared before it; lens_height.glsl needs HeightSampler and
// lens_normal.glsl DepthSampler.
//   0-3  inverse view-projection (NDC -> camera-relative world), from the projection the world was drawn with (its
//        bob, hurt tilt, nausea and any camera mod's roll; WorldProjection)
//   4-7  view-projection          8-11 last frame's view-projection (relative to last frame's camera)
//   12   camera in the heightfield ring: x, z modulo 1024, y absolute; w frame counter
//   13   camera moved since last frame (now - then); w 1 when last frame's history is usable
//   14   toward the light (sun, or the moon by night); w how strongly it lights the world (0: no sun model here)
//   15   heightfield: x its size (0: none), y the highest surface in it, z blocks from the camera it can be trusted
//   16   x 1 for zero-to-one depth, y 1 when the light is the moon, z rain, w the near plane
//   17   x seconds, wrapping every hour (ripples, shimmer); y 1 when clouds and light are spread over frames
//   18-19 the clouds (lens_clouds.glsl)
//   20   x the Holo world plates drawn this frame, y the storm cells
//   21   the sun on screen: xy uv, z 1 when it is ahead of the camera (WorldProjection, which writes all four
//        components every frame: nothing else can live in this texel)
//   24-41 each plate: camera-relative centre,
//        half-width and half-height vectors (3 texels a plate); 42-47 the storm cells (lens_storm_frame.glsl)
//        (their w's are spare: 24-27 the land's horizon, lens_air.glsl; 28 the camera's z in the lit air's volume;
//        29 the development view of the Sun Pass's parts, lens_light.fsh; 30 to 33 the small shade's reach: how wide a
//        light texel may be, in the art's pixels, where the contact shadows fade from and to, then the ambient shade;
//        34 the edge's hold: how much of a contact shadow the screen can no longer see is let go each frame, 0 none
//        kept; 36 and 37 the fog made for Far Sight: its curve's step and its scale, with texel 62)
//   48-59 dust and fog as air (hazeAir in lens_composite.glsl; LensClient.haze), up to three volumes, four texels each,
//        filled from the first (a volume with no thickness ends the list):
//        48 + 4k  its centre, camera-relative; w its density at the core, per block (0: none)
//        49 + 4k  its half-extents: along its track, across it, up
//        50 + 4k  xy the track's direction on the ground (unit x, z); z its clock in seconds; w 1 / its billows' size
//        51 + 4k  its colour in full light; w how much of the sun's or the moon's light it takes
//   60   the plants (lens_plant.glsl): x, z the world's block x and z where the heightfield's ring starts (multiples of
//        1024: a ring place plus these is the world's); y how far from a plant's quad a point may lie and still be on
//        it, in blocks (0: no plants); w how far a surface's turn may be from the quad's (1 - cos)
//   61   eaves (lens_light.fsh mapHolds): x 1 when the contact shadows and the ambient shade leave a block the Sun
//        Pass holds to it (0: every face on the screen half a block thick, as before); the torches in the shade
//        (lens_composite.glsl torchShare, LensBlockLight): y how much of a placed light's share the shade leaves it (the
//        day's share; 0: none, the light as it was), z the block light window's lowest y, w its trusted reach (0: none)
//   62   the torches in the shade: x the lightmap's block factor, y the Brightness setting; one air to the horizon
//        (lens_far_fog.glsl airBetween, FarTerrain.airTaken): z where Far Sight's land ends, in blocks over the ground,
//        while it draws with the Air's fog on it (0: it doesn't, and the Air's fog is as without it), w the eye's height
//        over the fog's floor
//   63   the torches in the shade: the block light window's chunk columns that hold any block light, sixteen bits a
//        component as whole numbers, chunk slot (z & 7) * 8 + (x & 7) from x's bit 0

#include <awaken:lens_block.glsl>

#ifdef LENS_UNIFORMS
vec4 F(int i) { return LensF[i]; }
#elif defined(PROBE_NUDGE)
// (measurement only, tools/lens/twincheck.py: every value one step of its last bit up, the rounding control)
vec4 F(int i) { return (LensUse.x > 0.5 ? LensF[i] : texelFetch(FrameSampler, ivec2(i, 0), 0)) * 1.00000012; }
#else
vec4 F(int i) { return LensUse.x > 0.5 ? LensF[i] : texelFetch(FrameSampler, ivec2(i, 0), 0); }
#endif

mat4 frameMat(int i) { return mat4(F(i), F(i + 1), F(i + 2), F(i + 3)); }

// PROBE_PRECISE (measurement only, tools/lens/twincheck.py; the shader that defines it turns on GL_ARB_gpu_shader5): the
// sums that lead to the light buffer's neighbour pick kept in source order, none fused, to see whether the twin's
// rounding can be pinned. Without it every line below is as it was.
#ifdef PROBE_PRECISE
#define LENS_P precise
vec3 unproject(mat4 inv, vec2 uv, float depth, bool zeroToOne) {
    precise vec4 w = inv * vec4(uv * 2.0 - 1.0, zeroToOne ? depth : depth * 2.0 - 1.0, 1.0);
    precise vec3 r = w.xyz / w.w;
    return r;
}
#else
#define LENS_P

// camera-relative world position of a depth sample (reversed-Z: the sky keeps the cleared 0)
vec3 unproject(mat4 inv, vec2 uv, float depth, bool zeroToOne) {
    vec4 w = inv * vec4(uv * 2.0 - 1.0, zeroToOne ? depth : depth * 2.0 - 1.0, 1.0);
    return w.xyz / w.w;
}
#endif

// a camera-relative point on screen: xy uv, z the depth value it would store
vec3 project(mat4 vp, vec3 p, bool zeroToOne) {
    vec4 c = vp * vec4(p, 1.0);
    vec3 n = c.xyz / c.w;
    return vec3(n.xy * 0.5 + 0.5, zeroToOne ? n.z : n.z * 0.5 + 0.5);
}

// distance along the view axis for a stored depth (26.3's reversed-Z projection; near 0.05)
float linearDepth(float depth, float zFar, bool zeroToOne) {
    const float zNear = 0.05;
    if (zeroToOne) return zNear * zFar / (depth * (zFar - zNear) + zNear);
    float ndc = depth * 2.0 - 1.0;
    return 2.0 * zFar * zNear / (ndc * (zFar - zNear) + (zFar + zNear));
}

// 16-bit log distance, 0 for sky, as two bytes (the light buffer's b and a)
vec2 packDistance(float d) {
    float v = d <= 0.0 ? 0.0 : clamp(log2(d + 1.0) / 13.0, 1.0 / 65535.0, 1.0);
    float q = floor(v * 65535.0 + 0.5);
    return vec2(floor(q / 256.0), mod(q, 256.0)) / 255.0;
}

float unpackDistanceCode(vec2 ba) {
    return (floor(ba.x * 255.0 + 0.5) * 256.0 + floor(ba.y * 255.0 + 0.5)) / 65535.0;
}

#ifdef PROBE_PRECISE
float distanceCode(float d) {
    precise float v = log2(d + 1.0) / 13.0;
    return d <= 0.0 ? 0.0 : clamp(v, 1.0 / 65535.0, 1.0);
}
#else
float distanceCode(float d) { return d <= 0.0 ? 0.0 : clamp(log2(d + 1.0) / 13.0, 1.0 / 65535.0, 1.0); }
#endif

// interleaved gradient noise, stepped every frame (temporal accumulation averages it away)
float ign(vec2 p, float frame) {
    p += 5.588238 * mod(frame, 64.0);
    return fract(52.9829189 * fract(0.06711056 * p.x + 0.00583715 * p.y));
}

// a height (-256..768 blocks) in two bytes, 1/64 block steps (the sun map's r/g and b/a)
vec2 packHeight(float h) {
    float q = floor(clamp((h + 256.0) / 1024.0, 0.0, 1.0) * 65535.0 + 0.5);
    return vec2(floor(q / 256.0), mod(q, 256.0)) / 255.0;
}

float unpackHeight(vec2 v) {
    return (floor(v.x * 255.0 + 0.5) * 256.0 + floor(v.y * 255.0 + 0.5)) / 65535.0 * 1024.0 - 256.0;
}

// the same distance code in one byte (the light buffer's alpha: about 3.6% steps), 0 for sky
#ifdef PROBE_PRECISE
float packDistance8(float d) {
    precise float q = floor(distanceCode(d) * 255.0 + 0.5);
    return d <= 0.0 ? 0.0 : max(1.0, q) / 255.0;
}
#else
float packDistance8(float d) { return d <= 0.0 ? 0.0 : max(1.0, floor(distanceCode(d) * 255.0 + 0.5)) / 255.0; }
#endif

// whether a camera-relative surface point lies on one of this frame's Holo world plates (glass that writes its depth at
// a creature's distance): Lens keeps its light, ambient occlusion and haze off them, as for the panels within arm's reach
bool onPlate(vec3 p) {
    int n = int(F(20).x + 0.5);
    for (int k = 0; k < 6; k++) {
        if (k >= n) break;
        vec3 c = F(24 + k * 3).xyz, r = F(25 + k * 3).xyz, u = F(26 + k * 3).xyz;
        vec3 d = p - c;
        vec3 nrm = normalize(cross(r, u));
        if (abs(dot(d, nrm)) < 0.15 && abs(dot(d, r)) < dot(r, r) * 1.06 && abs(dot(d, u)) < dot(u, u) * 1.1) return true;
    }
    return false;
}
