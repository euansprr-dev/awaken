package dev.awaken.core.api;

import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;

/**
 * What the rest of the game may ask of Arms about patterns (docs/arms-progression/PLAN.md §4 "Public API"): which styles
 * a fighter knows, teaching one, and Hale's issue. Arms installs it at start; before that, and with Arms absent, nothing
 * is known and nothing is taught. Never reach into the arms package for these.
 */
public final class ArmsApi {
    private ArmsApi() {}

    /** Arms' side of the API. */
    public interface Hooks {
        /** Whether this fighter has the style's pattern (the Longsword is everyone's). */
        boolean knows(ServerPlayer player, String style);

        /** Teaches the style: it is known at once and its Blueprint goes into the pack. False if it was already known. */
        boolean learn(ServerPlayer player, String style, String source);

        /** Whether Hale's issue is waiting for this fighter. */
        boolean issuePending(ServerPlayer player);

        /** Opens the pick of a first weapon on the fighter's screen. */
        void openIssue(ServerPlayer player);

        /** Whether the fighter has taken the Association's issue (Hale shows the rack to those who have). */
        boolean issueTaken(ServerPlayer player);

        /** Whether Hale owes this fighter a free Raise and something they carry can take it now (SPEC §74.6). */
        default boolean raiseReady(ServerPlayer player) { return false; }

        /** Talking to Hale with a weapon he could raise for free in hand: he asks. True when he did. */
        default boolean raiseTalk(ServerPlayer player) { return false; }

        /** Opens the Armoury at Hale's rack. */
        void openRack(ServerPlayer player);

        /** A gate creature spawned: on the main gate's first floor the first elite or the third creature becomes the bearer of the gate's pattern. */
        void gateSpawn(net.minecraft.world.entity.LivingEntity mob, String gateKey, int area, int floor, boolean elite);

        /** This creature carries its theme's pattern (a riftborn camp's heart), claimed once per fighter under the key. */
        void markBearer(net.minecraft.world.entity.LivingEntity mob, String claimKey);

        /** The Lord's hoard carries the gate's pattern for a fighter who never downed the bearer. */
        void lordPattern(ServerPlayer player, String gateKey, String themeId);

        /** What a gate's card says of the pattern its first floor carries, or null (known, or none). */
        @org.jspecify.annotations.Nullable String patternLine(ServerPlayer player, String themeId);

        /** A chain of the living module ended: the person who teaches a style at its end pays it. */
        void questDone(ServerPlayer player, String chain);

        /** A left chest opened: teaches the first early-found style the fighter doesn't know. False when they know them all. */
        boolean leftChestPattern(ServerPlayer player);

        /** A fighter in a main gate's Lord room: their roll for Spoils, a Marked weapon of the Lord's style (docs/arms-progression/PLAN.md §3.7). */
        void lordSpoils(ServerPlayer player, String rankLabel, String themeId);

        /** A Lord spawned: it holds its own Lord-forged weapon in its hand, glinting, so you can see what you fight for. */
        void lordWields(net.minecraft.world.entity.LivingEntity lord);

        /** Places a Pattern Stand: its make ("rack", "lectern", "plinth", "bier"), facing, and the pattern its rank's band draws by the structure's seed. False if nothing could be placed. */
        boolean placeStand(net.minecraft.world.level.LevelAccessor level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction facing, String kind, String rankLabel, long seed);

        /** The rank label ("E" to "S") of a level, by the plate bands. */
        String rankOfLevel(int level);

        /** The patterns a village smith sells this fighter: two of the village's rank, drawn by its seed, never one they know. */
        java.util.List<VillageOffer> villagePatterns(ServerPlayer player, long seed, int landLevel);

        /** The smith's pattern was bought: it is known at once. */
        void villageBought(ServerPlayer player, String style);

        /** Found rather than made (SPEC §45.5): a Marked weapon from a Lord's spoils, or a Lord-forged one. Enchanting gives it room for three. */
        default boolean found(net.minecraft.world.item.ItemStack stack) { return false; }

        /** Hale's rack stands beside him (two racks that hang the Wildhide weapons and open his Armoury): placed if there is none near, true when one stands. */
        boolean placeHaleRack(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos hale);

        /**
         * A found weapon for a chest's prize (SPEC §73.5): of that rank, in the theme's home style ("" or an unknown theme
         * for any style of the rank), with one or two Marks drawn from {@code random}. Empty when none can be made.
         */
        default net.minecraft.world.item.ItemStack marked(String rankLabel, String themeId, int marks, net.minecraft.util.RandomSource random) {
            return net.minecraft.world.item.ItemStack.EMPTY;
        }

        /** Every Mark's id, in the file's order (a Fitting carries one). */
        default java.util.List<String> markIds() { return java.util.List.of(); }

        /** A Mark's name ("" for an unknown one). */
        default String markName(String markId) { return ""; }

        /** What a Mark does, in a line ("On a deflect: 10 posture to the attacker"). */
        default String markLine(String markId) { return ""; }

        /** Whether a Fitting can go on this weapon (SPEC §73.7): one of ours that was forged, not found. */
        default boolean fits(net.minecraft.world.item.ItemStack weapon) { return false; }

        /** The Mark a Fitting gave this weapon, or "". */
        default String fitted(net.minecraft.world.item.ItemStack weapon) { return ""; }

        /** Fits the Mark: the weapon carries it, alone, in place of one fitted before. False when it can't ({@link #fits}). */
        default boolean fit(net.minecraft.world.item.ItemStack weapon, String markId) { return false; }

        /** Takes the fitted Mark off again (SPEC §73.9, the Fitter's Awl): the weapon is as it was forged. False when none is fitted. */
        default boolean unfit(net.minecraft.world.item.ItemStack weapon) { return false; }
    }

    /** One pattern on a village smith's rack: the style, its Blueprint to hand over, and its price in emeralds (before standing). */
    public record VillageOffer(String style, net.minecraft.world.item.ItemStack blueprint, int emeralds) {}

    private static Hooks hooks;
    private static BiConsumer<ServerPlayer, String> speech = (p, line) -> {};

    public static void install(Hooks h) {
        hooks = h;
    }

    public static boolean knows(ServerPlayer player, String style) {
        return hooks != null && hooks.knows(player, style);
    }

    public static boolean learn(ServerPlayer player, String style, String source) {
        return hooks != null && hooks.learn(player, style, source);
    }

    public static boolean issuePending(ServerPlayer player) {
        return hooks != null && hooks.issuePending(player);
    }

    public static void openIssue(ServerPlayer player) {
        if (hooks != null) hooks.openIssue(player);
    }

    public static boolean issueTaken(ServerPlayer player) {
        return hooks != null && hooks.issueTaken(player);
    }

    public static boolean raiseReady(ServerPlayer player) {
        return hooks != null && hooks.raiseReady(player);
    }

    public static boolean raiseTalk(ServerPlayer player) {
        return hooks != null && hooks.raiseTalk(player);
    }

    public static void openRack(ServerPlayer player) {
        if (hooks != null) hooks.openRack(player);
    }

    public static void gateSpawn(net.minecraft.world.entity.LivingEntity mob, String gateKey, int area, int floor, boolean elite) {
        if (hooks != null) hooks.gateSpawn(mob, gateKey, area, floor, elite);
    }

    public static void markBearer(net.minecraft.world.entity.LivingEntity mob, String claimKey) {
        if (hooks != null) hooks.markBearer(mob, claimKey);
    }

    public static void lordPattern(ServerPlayer player, String gateKey, String themeId) {
        if (hooks != null) hooks.lordPattern(player, gateKey, themeId);
    }

    public static @org.jspecify.annotations.Nullable String patternLine(ServerPlayer player, String themeId) {
        return hooks == null ? null : hooks.patternLine(player, themeId);
    }

    public static void questDone(ServerPlayer player, String chain) {
        if (hooks != null) hooks.questDone(player, chain);
    }

    public static boolean leftChestPattern(ServerPlayer player) {
        return hooks != null && hooks.leftChestPattern(player);
    }

    public static void lordSpoils(ServerPlayer player, String rankLabel, String themeId) {
        if (hooks != null) hooks.lordSpoils(player, rankLabel, themeId);
    }

    public static void lordWields(net.minecraft.world.entity.LivingEntity lord) {
        if (hooks != null) hooks.lordWields(lord);
    }

    public static boolean placeStand(net.minecraft.world.level.LevelAccessor level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction facing, String kind, String rankLabel, long seed) {
        return hooks != null && hooks.placeStand(level, pos, facing, kind, rankLabel, seed);
    }

    /** Whether this weapon was found rather than made (Marked, or Lord-forged). */
    public static boolean found(net.minecraft.world.item.ItemStack stack) {
        return hooks != null && !stack.isEmpty() && hooks.found(stack);
    }

    public static String rankOfLevel(int level) {
        return hooks == null ? "E" : hooks.rankOfLevel(level);
    }

    public static java.util.List<VillageOffer> villagePatterns(ServerPlayer player, long seed, int landLevel) {
        return hooks == null ? java.util.List.of() : hooks.villagePatterns(player, seed, landLevel);
    }

    public static void villageBought(ServerPlayer player, String style) {
        if (hooks != null) hooks.villageBought(player, style);
    }

    public static boolean placeHaleRack(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos hale) {
        return hooks != null && hooks.placeHaleRack(level, hale);
    }

    public static net.minecraft.world.item.ItemStack marked(String rankLabel, String themeId, int marks, net.minecraft.util.RandomSource random) {
        return hooks == null ? net.minecraft.world.item.ItemStack.EMPTY : hooks.marked(rankLabel, themeId, marks, random);
    }

    public static java.util.List<String> markIds() {
        return hooks == null ? java.util.List.of() : hooks.markIds();
    }

    public static String markName(String markId) {
        return hooks == null ? "" : hooks.markName(markId);
    }

    public static String markLine(String markId) {
        return hooks == null ? "" : hooks.markLine(markId);
    }

    public static boolean fits(net.minecraft.world.item.ItemStack weapon) {
        return hooks != null && !weapon.isEmpty() && hooks.fits(weapon);
    }

    public static String fitted(net.minecraft.world.item.ItemStack weapon) {
        return hooks == null || weapon.isEmpty() ? "" : hooks.fitted(weapon);
    }

    public static boolean fit(net.minecraft.world.item.ItemStack weapon, String markId) {
        return hooks != null && !weapon.isEmpty() && hooks.fit(weapon, markId);
    }

    public static boolean unfit(net.minecraft.world.item.ItemStack weapon) {
        return hooks != null && !weapon.isEmpty() && hooks.unfit(weapon);
    }

    /** The living module says what people say ("Hale: ...") on screen; arms asks it to, without knowing how. */
    public static void speaking(BiConsumer<ServerPlayer, String> s) {
        speech = s;
    }

    public static void say(ServerPlayer player, String line) {
        speech.accept(player, line);
    }
}
