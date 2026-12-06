// AWAKEN Lens 2 (SPEC §22 "Plants"): whether a point lies on one of a plant's own quads, by the shapes the game draws
// them with, so a plant's shade can be a plant's: partial, short, and never on the plant itself. Lens has no picture of
// what a pixel is, and a tuft and a pig both stand on the ground in open cells (a pig in a meadow stands in the grass's
// own cell); what tells them apart is that a blade lies exactly in a plane its model puts it in, and a flank almost
// never does. Needs lens_frame.glsl (F) and lens_height.glsl before it.
// Frame texel 60 (LensFrame.plants): x and z the world's block x and z where the heightfield's ring starts (the
// camera's world place less its place in the ring: whole multiples of 1024), so a point's column is known in the world,
// where the game's offset for it lives; y how far from a quad's plane a point may lie and still be on it, in blocks (0:
// no plant is ever found, the light as it was); w how far a surface's turn may be from the quad's, as 1 - cos.

// The game's own shapes, not tuning (block/cross.json, block/crop.json, BlockBehaviour.Properties.offsetType):
// a cross's two quads run corner to corner through the middle of its block, stopping 0.8/16 short of the corners
const float CROSS_HALF = 0.45;
// a plant's random offset moves it up to a quarter block either way on x and z (getMaxHorizontalOffset)
const float OFFSET_MAX = 0.25;
// a crop's four quads stand a quarter block either side of its block's middle, two across x and two across z
const float CROP_AT = 0.25;

// The game's random offset for a plant in world column c (Mth.getSeed(x, 0, z), then offsetType XZ or XYZ, whose x and z
// are the same). getSeed works in 64 bits, but the two four-bit fields read from it are bits 16 to 27 of a product that
// only the low 32 bits of its inputs reach, so unsigned 32-bit arithmetic, wrapping as Java's does, gives them exactly
// (checked against getSeed on 206,400 columns, negative ones and the world's edge among them).
vec2 plantOffset(ivec2 c) {
    uint s = (uint(c.x) * 3129871u) ^ (uint(c.y) * 116129781u);
    uint r = s * s * 42317861u + s * 11u;
    return (vec2(float((r >> 16) & 15u), float((r >> 24) & 15u)) / 15.0 - 0.5) * 0.5;
}

// whether a point q (on x and z, from a cross's middle) lies on one of its two quads: turn 1 only the one along x = z,
// 2 only the one along x = -z, anything else either
bool onCross(vec2 q, int turn, float edge) {
    if (max(abs(q.x), abs(q.y)) > CROSS_HALF + edge) return false;
    // (a point's distance from the line x = z is |x - z| / sqrt 2)
    float e = edge * 1.41421356;
    return (turn != 2 && abs(q.x - q.y) < e) || (turn != 1 && abs(q.x + q.y) < e);
}

// Whether a point o (its place in the heightfield's ring) lies on a plant's quad: a crop's in its own column; a cross
// in its own column, offset or not (a sapling, a mushroom, a berry bush have none), or in the column beside it, whose
// offset can lean its quads over the line. turn: which quads the surface's own turn allows (plantTurn); 0 any, for a
// point met in a march, whose turn isn't known.
bool plantQuad(vec3 o, int turn, float edge) {
    ivec2 c = ivec2(floor(o.xz));
    vec2 f = o.xz - vec2(c);
    if ((turn == 0 || turn == 3) && abs(abs(f.x - 0.5) - CROP_AT) < edge) return true;
    if ((turn == 0 || turn == 4) && abs(abs(f.y - 0.5) - CROP_AT) < edge) return true;
    if (turn > 2) return false;
    if (onCross(f - 0.5, turn, edge)) return true;
    // (an offset cross's quads reach this far into the next column, at most)
    float lean = CROSS_HALF + OFFSET_MAX - 0.5 + edge;
    ivec2 lo = -ivec2(lessThan(f, vec2(lean))), hi = ivec2(greaterThan(f, vec2(1.0 - lean)));
    ivec2 world = c + ivec2(F(60).xz);
    for (int dz = lo.y; dz <= hi.y; dz++) {
        for (int dx = lo.x; dx <= hi.x; dx++) {
            ivec2 d = ivec2(dx, dz);
            if (onCross(f - vec2(d) - 0.5 - plantOffset(world + d), turn, edge)) return true;
        }
    }
    return false;
}

// Whether a point met in a march (o: its place in the ring) is a plant's: on one of a plant's quads (any: its turn
// isn't known) and above its column's solid top. A wall's post stands a quarter block in, where a crop's quad would,
// and a fence's or an anvil's side can cross a cross's line; they are blocks the heightfield holds, and stay solid. A
// creature's flank that happens to lie on a quad's line is taken for a plant there, and the march walks on and meets
// the creature again a step later. (The height is read only once the quads have matched.)
bool plantHit(vec3 o, float edge) {
    return plantQuad(o, 0, edge) && o.y > heightAt(ivec2(floor(o.xz)), 0).g + edge;
}

// which of a plant's quads a surface turned this way (n, its normal) could be: 1 a cross's along x = z, 2 along x = -z,
// 3 a crop's across x, 4 across z; 0 none (they all stand upright, and turn only those four ways). turn: the tolerance
int plantTurn(vec3 n, float turn) {
    if (abs(n.x - n.z) * 0.70710678 >= 1.0 - turn) return 1;
    if (abs(n.x + n.z) * 0.70710678 >= 1.0 - turn) return 2;
    if (abs(n.x) >= 1.0 - turn) return 3;
    if (abs(n.z) >= 1.0 - turn) return 4;
    return 0;
}

// Whether a surface point p (camera-relative; n its normal) is a plant's own: turned as one of a plant's quads is, lying
// on it, and no block's face (a wall's post stands where a crop's quad would; under a roof everything reads as a block,
// so a plant there keeps the light as it was). Most pixels are settled by their turn alone: the ground faces up and a
// block's side is never a quarter block in.
bool plantPixel(vec3 p, vec3 n) {
    vec4 k = F(60);
    if (k.y <= 0.0 || F(15).x < 1.0) return false;
    int turn = plantTurn(n, k.w);
    if (turn == 0) return false;
    vec3 o = p + F(12).xyz;
    return plantQuad(o, turn, k.y) && !blockFace(o, n);
}
