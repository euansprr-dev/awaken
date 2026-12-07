// AWAKEN, the fog made for Far Sight (SPEC §22 "One air to the horizon"): how much fog lies between the eye and a point
// while Far Sight draws land past the real chunks. The composite fogs the real chunks with this, Far Sight's shaders fog
// its land with it and drop the detail it hides by it, and dev.awaken.lens.LensFarFog is the same maths on the CPU, which
// decides what isn't drawn at all. Its numbers for the hour and the weather live there and nowhere else.
//
// What is still seen at a distance d is (1 + d / scale) ^ -step: every doubling of the distance takes the same share of
// what is left. So the land goes back in even steps, a ridge paler than the one before it all the way out, where an
// exponential has hidden everything a little way past where it starts to show. It starts as the Air's own haze does
// (much the same over the first hundred blocks), and goes by blocks, so no render distance moves it.
//
// It lies low: `low` of it in a layer that thins out over the first hills, the rest over the whole height of the land. A
// valley fills, a mountain's feet go before its peak, and from a height you look out over it. By the air along the line
// of sight, not by the point's own height, and slowly: over a tree it changes by a sixteenth of itself, so a tree stays
// one thing (Euan, 10 Nov: dark crowns on vanished trunks).
//
// The outer half of Far Sight's reach melts whole into the sky, so land never stops at an edge.
const float AIR_LOW = 0.55, AIR_LOW_HEIGHT = 85.0, AIR_HIGH_HEIGHT = 1200.0; // LensFarFog.LOW, LOW_HEIGHT, HIGH_HEIGHT
// (as thick as it gets: no thicker down a shaft or a deep pit)
const float AIR_DEEP = -24.0; // LensFarFog.DEEP

// over the ground, how far land this far off has melted into the sky
float airMelt(float ground, float end) {
    float m = clamp(2.0 * ground / max(end, 1.0) - 1.0, 0.0, 1.0);
    return m * m;
}

// the mean thickness of a layer that thins by e over `height`, between two heights
float airLayer(float from, float to, float height) {
    float x = (to - from) / height;
    return exp(-from / height) * (abs(x) < 1.0e-2 ? 1.0 - 0.5 * x : (1.0 - exp(-x)) / x);
}

// p: the point from the eye, so the distance is the straight line's, for a real block and a far one alike (the depth along
// the view is up to 1.7 times shorter at the screen's corners, and a cached slice of far land has another view's).
// far: x the curve's step, y its scale in blocks, z where Far Sight's land ends (blocks over the ground), w the eye's
// height over the fog's floor (LensFarFog.FLOOR over the sea).
float airBetween(vec3 p, vec4 far) {
    float from = max(far.w, AIR_DEEP), to = max(far.w + p.y, AIR_DEEP);
    float thick = mix(airLayer(from, to, AIR_HIGH_HEIGHT), airLayer(from, to, AIR_LOW_HEIGHT), AIR_LOW);
    float seen = exp2(-far.x * thick * log2(1.0 + max(length(p) - 4.0, 0.0) / far.y));
    return 1.0 - seen * (1.0 - airMelt(length(p.xz), far.z));
}
