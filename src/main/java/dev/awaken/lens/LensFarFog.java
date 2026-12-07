package dev.awaken.lens;

/**
 * The fog made for Far Sight (SPEC §22 "One air to the horizon"): its numbers, all of them here, and its maths on the CPU.
 * What is still seen at a distance d is {@code (1 + d / scale) ^ -step}: every doubling of the distance takes the same
 * share of what is left, so the land goes back in even steps to the horizon. Lens works out the step and the scale for the
 * hour and the weather ({@link #curve}) and hands them to the composite and to Far Sight; the shaders' side is
 * lens_far_fog.glsl, which keeps the layers' numbers too (the test lens_far_fog holds the two together). Pure maths, no
 * client classes.
 *
 * <p>To change how it looks: a larger step takes more at every distance and most far off; a larger scale clears the near
 * land. {@code /awaken lens farfog <number>} tries a thickness in play (it brings everything that many times nearer).
 */
public final class LensFarFog {
    private LensFarFog() {}

    /**
     * The curve by the hour and in rain: each its step, then its scale in blocks. {@code LAND_DAY}: the day in a land with a
     * sky of its own, whose fog is its own colour; the overworld's is thicker, for its blue (Euan, 7 Dec: "a bit stronger").
     */
    private static final float[] DAY = {0.72f, 118f}, LAND_DAY = {0.555f, 130f}, DUSK = {0.70f, 95f}, NIGHT = {0.62f, 110f}, RAIN = {0.80f, 85f};

    /** How much of the fog lies in the low layer, and over how many blocks of height each layer thins by e. */
    public static final float LOW = 0.55f, LOW_HEIGHT = 85f, HIGH_HEIGHT = 1200f;
    /** The fog's floor over the sea, where it is whole, and how far under it the fog still thickens. */
    public static final float FLOOR = 12f, DEEP = -24f;

    /**
     * Detail follows the fog: where it has hidden the first of these the land's blocks start to give way to their average,
     * and by the second they have (farsight_terrain.fsh, and the pieces drawn without them at all). The trees go from the
     * third of it to the second too, one here and one there: never later than the blocks, whose end takes it they are gone.
     * By clear day each is later: the fog is thicker then, and a blue hill stands out against the pale sky, so its trees
     * stand as far out as they did before it was (1,000 to 2,100 blocks on low land).
     */
    private static final float[] HIDES = {0.62f, 0.80f, 0.70f}, HIDES_DAY = {0.70f, 0.88f, 0.80f};

    /** Those four now, into {@code out}: the blocks from and to, the trees from and to. {@code blue}: {@link LensAir#blue}. */
    public static void detail(float blue, float[] out) {
        for (int i = 0; i < 3; i++) out[i] = mix(HIDES[i], HIDES_DAY[i], blue);
        out[3] = out[1];
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /**
     * The curve now, into {@code out} at {@code at}: its step, then its scale. {@code sunY}: the sun's height (under the
     * horizon by night). {@code land}: whether the sky is the land's own. {@code grade}: the player's grade's haze over 1,
     * halved. {@code thick}: 1 as built.
     */
    public static void curve(float sunY, float rain, boolean land, float grade, float thick, float[] out, int at) {
        float day = LensAir.day(sunY), dusk = LensAir.dusk(sunY);
        float[] clear = land ? LAND_DAY : DAY;
        for (int i = 0; i < 2; i++) out[at + i] = mix(mix(mix(NIGHT[i], clear[i], day), DUSK[i], dusk), RAIN[i], rain);
        out[at + 1] /= (1f + 2f * grade) * thick;
    }

    /** The mean thickness of a layer that thins by e over {@code height}, between two heights over the floor. */
    private static double layer(float from, float to, float height) {
        double x = (to - from) / height;
        return Math.exp(-from / height) * (Math.abs(x) < 1.0e-2 ? 1.0 - 0.5 * x : (1.0 - Math.exp(-x)) / x);
    }

    /**
     * How much fog lies on a point (0..1), lens_far_fog.glsl's airBetween: {@code dist} blocks off in a straight line,
     * {@code ground} over the ground, {@code up} above the eye; {@code end} where Far Sight's land ends, {@code eye} the
     * eye's height over the fog's floor. A higher or a nearer point never has more, so for a box its nearest distance
     * (as both) with its top gives the least fog anywhere on it.
     */
    public static float amount(float step, float scale, float end, float eye, float dist, float ground, float up) {
        float from = Math.max(eye, DEEP), to = Math.max(eye + up, DEEP);
        double thick = mix((float) layer(from, to, HIGH_HEIGHT), (float) layer(from, to, LOW_HEIGHT), LOW);
        double seen = Math.pow(1.0 + Math.max(dist - 4f, 0f) / scale, -step * thick);
        float m = Math.clamp(2f * ground / Math.max(end, 1f) - 1f, 0f, 1f);
        return (float) (1.0 - seen * (1.0 - m * m));
    }
}
