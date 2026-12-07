// AWAKEN Far Sight 2 (dev.awaken.farsight, SPEC §20): what the far-terrain shaders share. Each ring's atlases are
// 256 x (256*7) texels, one 256x256 block per ring (ring k's block starts at row 256k), addressed toroidally. A texel
// is the ring's grid corner (i * cell, j * cell), so a coarse ring's corners are every other corner of the finer ring:
//   height (R16): (top + 1024) * 16 / 65535, 0 unknown;
//   colour (RGBA8): the ground's colour; alpha flags: 1 alpine (Awakened Alpine's snow line), 2 cold (snows),
//                   4 badlands, 8 stony, 128 generated (the real chunks' colour);
//   info (RGBA8): r the water's depth / 255, g the canopy's height * 4 / 255, b tree density;
//   crown (RGBA8): the trees' crown colour, their shape in alpha (0 broadleaf, 1 conifer, 2 jungle, 3 acacia);
//   shade (RGBA8, baked): the normal's x and z (* 0.5 + 0.5), b valley shade, a sunlight (1 lit, 0 behind a ridge).

layout(std140) uniform FarFrame {
    mat4 FarViewRot;
    vec4 FarDepth;      // clip.z = x + y * clip.w (Far Sight's own planes); z where far terrain starts (horizontal
                        // blocks from the camera), w the dither band over which it fades in
    vec4 FarFog;        // x, y the horizon fade's start and end; z the camera's y; w sea level
    vec4 FarSun;        // xyz toward the light (world space), w the sun's strength (0 night .. 1 noon)
    vec4 FarCam;        // x, z the camera's position less FarCamInt (0..256), y parts off (measuring: 1 detail, 4 mist);
                        // w the debug view
    vec4 FarRing[7];    // per ring: x, z of the window's first corner (blocks from the camera), cell size, 1 if placed
    ivec4 FarTexel[7];  // per ring: the window's first corner as a texel (x, z), the ring's first atlas row
    vec4 FarSunColor;   // rgb the sunlight's colour, a golden hour (0..1)
    vec4 FarAir;        // x haze per block at sea level, y its scale height (blocks), z sun in-scatter, w rain (0..1)
    ivec4 FarCamInt;    // x, z the camera's x and z rounded down to a multiple of 256 (exact world cells for the shaders);
                        // y Sodium's render distance in blocks
    vec4 FarMist;       // valley cloud: x its floor (y), y its depth (blocks), z density per block, w how much of the sky
                        // it covers (0 none .. 1 a cloud sea)
    vec4 FarLens;       // Lens's Air (SPEC §22 "One air to the horizon"): xyz toward its sun (under the horizon by night),
                        // w how much of its fog this land takes (0: none, Far Sight's own air as without Lens)
    vec4 FarLensSky;    // rgb the game's sky colour, w the rain as the Air has it
    vec4 FarLensLand;   // a land with a sky of its own: rgb its horizon, w how far the sky is the land's
    vec4 FarLensFog;    // the fog's curve (lens_far_fog.glsl): x its step, y its scale (blocks), z the eye's height over the
                        // fog's floor; w the look's hazeDesaturate
    vec4 FarDetail;     // what the fog hides isn't drawn (LensFarFog): x, y the fog over which the land's blocks give way to
                        // their average, z, w the fog over which the trees go
    vec4 FarView;       // (the last: FarHorizon writes it for each slice) x the screen's footprint per pixel over this target's (1 on screen; more in a cached horizon
                        // slice, which holds more pixels per degree), y 1 drawing a horizon slice
};

// the fog's curve, as airBetween takes it
vec4 farCurve() {
    return vec4(FarLensFog.xy, FarFog.y, FarLensFog.z);
}

// how much of the fog on a thing counts for leaving its detail out (0 while the land wears Far Sight's own thin air): none
// of it just past the real chunks, where the far land stands beside them and keeps all it has in any weather
float farHides(float horizontal) {
    return FarLens.w * smoothstep(FarDepth.z + 64.0, FarDepth.z + 384.0, horizontal); // FarRenderer.PAST_REAL
}

float farHeight(float texel) {
    return texel * (65535.0 / 16.0) - 1024.0;
}

// Whether Sodium draws the section holding p (blocks from the camera) when its chunk is loaded: it draws a section whose
// box, grown by a block, comes within the render distance horizontally (a circle) and vertically (OcclusionCuller,
// Sodium 0.9.3). Far terrain hides exactly there: no band where both draw (a far cell's top round a thin spire, a far
// roof standing over the real one) and none where neither does.
bool farRealSection(vec3 p) {
    vec2 o = floor((p.xz + FarCam.xz) / 16.0) * 16.0 - FarCam.xz;
    vec2 d = clamp(vec2(0.0), o - 1.0, o + 17.0);
    float oy = floor((p.y + FarFog.z) / 16.0) * 16.0 - FarFog.z;
    float dy = clamp(0.0, oy - 1.0, oy + 17.0);
    float r = float(FarCamInt.y);
    return dot(d, d) < r * r && abs(dy) < r;
}

// a cheap, well-spread hash of two integers to [0, 1)
float farHash(ivec2 p) {
    uint h = uint(p.x) * 374761393u + uint(p.y) * 668265263u;
    h = (h ^ (h >> 13u)) * 1274126177u;
    return float(h ^ (h >> 16u)) / 4294967296.0;
}

// Awakened Alpine's rule (dev.awaken.terrain.alpine.AlpineSurface): the same numbers
const float SNOW_LINE = 186.0, SNOW_WANDER = 9.0, NORTH_DROP = 22.0, SOUTH_LIFT = 14.0;
const float SNOW_SLOPE = 1.25, SCREE_SLOPE = 1.15, ROCK_SLOPE = 1.5;
const float ERODE_FROM = 74.0, ERODE_FULL = 140.0;
