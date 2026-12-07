// AWAKEN Lens: far terrain drawn by a companion with its own depth (compat.client.FarTerrain), shared by the Lens passes.
// Params texel 0: b = far terrain drawn in the last 0.2 s; a = its depth (bit 0 reverse-Z, bit 1 zero-to-one, bit 2 a
// depth Lens may read is shared, bit 3 it hazes its own distance). The trust texel (pass lens_far_probe) says whether that depth has proven itself:
// r 1 once it has, g easing from 0 to 1 after that.

int farFlags(vec4 p0) { return int(p0.a * 255.0 + 0.5); }

// the far renderer drew here: its depth isn't the cleared value (0 with reverse-Z, 1 without)
bool farDrew(float depth, int flags) {
    return (flags & 1) != 0 ? depth > 1.0e-6 : depth < 0.999999;
}

// far terrain covers this pixel, by a depth Lens trusts
bool farHit(float depth, int flags, vec4 trust) {
    return trust.r > 0.5 && farDrew(depth, flags);
}

// far terrain's view distance from its own projection (forward or reverse Z, built for 0..1 or -1..1 depth). The
// stored depth comes back to the projection's z through the device's own depth range: Distant Horizons builds a 0..1
// matrix even where the device maps -1..1 (OpenGL without clip control).
float farDistance(float depth, float zNear, float zFar, int flags, bool deviceZeroToOne) {
    bool reverse = (flags & 1) != 0, zeroToOne = (flags & 2) != 0;
    float z = deviceZeroToOne ? depth : depth * 2.0 - 1.0;
    if (zeroToOne) return reverse ? zNear * zFar / (z * (zFar - zNear) + zNear) : zNear * zFar / (zFar - z * (zFar - zNear));
    return reverse ? 2.0 * zFar * zNear / (z * (zFar - zNear) + (zFar + zNear))
                   : 2.0 * zFar * zNear / ((zFar + zNear) - z * (zFar - zNear));
}

// the same from the params (texel 15: its near and far planes), straight along the view
float farView(float depth, int flags, vec4 p15, bool deviceZeroToOne) {
    float zNear = (p15.r * 255.0 * 256.0 + p15.g * 255.0) / 16.0, zFar = p15.b * 255.0 * 256.0 + p15.a * 255.0;
    return farDistance(depth, max(zNear, 0.05), max(zFar, zNear + 1.0), flags, deviceZeroToOne);
}
