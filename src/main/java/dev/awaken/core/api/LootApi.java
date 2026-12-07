package dev.awaken.core.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Worth Opening (SPEC §73): graded chests, each player's own contents, and the finds inside. The loot module installs
 * {@link Hooks}; a place that owns chests (the gates) registers a {@link Side} that says what its chests hold, when one
 * is sealed and where taken things go.
 */
public final class LootApi {
    private LootApi() {}

    /** What a carried bag looks like under the chest: its last stacks, how many it holds, and the death line (0 none, 1 all lost, 2 half kept). */
    public record Carried(List<ItemStack> last, int stacks, int stake) {
        public static final Carried NONE = new Carried(List.of(), 0, 0);
    }

    /** A place's answers for the chests that stand in it. */
    public interface Side {
        boolean owns(ServerLevel level);

        /** The line a chest answers with while it is sealed for this player, or null when it opens. */
        @Nullable Component sealed(ServerPlayer player, BlockPos pos, int grade);

        /** The stacks this player finds in it (never the prize), rolled from {@code random} alone so a second look is the same. */
        List<ItemStack> roll(ServerPlayer player, BlockPos pos, int grade, RandomSource random);

        /** The place's rank, "E" to "S", for the prize. */
        String rankLabel(ServerPlayer player, BlockPos pos);

        /** The place's theme id (a gate's), or "" for none: a Marked weapon comes in that theme's home style. */
        String themeId(ServerPlayer player, BlockPos pos);

        /** A taken stack goes where this place carries things (the Satchel). False when it could not be taken. */
        boolean give(ServerPlayer player, ItemStack stack);

        Carried carried(ServerPlayer player);

        /** A player opened a chest here for the first time. */
        default void opened(ServerPlayer player, BlockPos pos) {}

        /** What the place adds to a chest's own seed (a gate's seed), so the same spot in another gate rolls differently. */
        default long seed(ServerPlayer player, BlockPos pos) { return 0; }
    }

    /**
     * What must be done before a chest out in the world opens (SPEC §73.6). The chest names its deed; whoever owns the
     * place registers how it is checked and what the chest says while it is sealed.
     */
    public interface Deed {
        /** Whether it is done for this player at this chest, asked when they look at it and when they try it. */
        boolean done(ServerPlayer player, ServerLevel level, BlockPos pos);

        /** The chest's line while it is sealed: "Sealed. Something near still guards it." */
        Component line();

        /** True: asked of each player every time (how they came here). False: once done for anyone, the chest stays open to all. */
        default boolean personal() { return false; }

        /**
         * The grade of an inner prize this chest gives this player now, beside its own (0: none). Asked each time they
         * open it until it has given them one: a climb cache's inner seal opens only to whoever the line carried.
         */
        default int inner(ServerPlayer player, ServerLevel level, BlockPos pos) { return 0; }

        default void innerGiven(ServerPlayer player, ServerLevel level, BlockPos pos) {}
    }

    /** What a chest that was built into the land holds: its loot table ("" for none), the place's rank 0 E to 5 S, a theme hint, its deed ("" for none). */
    public record Setup(String table, int rank, String theme, String deed) {}

    /** A place that builds graded chests into its land (a monument's heart) and answers for one the first time somebody comes to it. */
    public interface Place {
        @Nullable Setup at(ServerLevel level, BlockPos pos);
    }

    private static final java.util.Map<String, Deed> DEEDS = new java.util.HashMap<>();
    private static final List<Place> PLACES = new ArrayList<>();

    public static void deed(String id, Deed deed) {
        DEEDS.put(id, deed);
    }

    public static @Nullable Deed deedOf(String id) {
        return DEEDS.get(id);
    }

    public static void place(Place place) {
        PLACES.add(place);
    }

    /** What the place that built the chest at {@code pos} says it holds, or null when no place answers for it. */
    public static @Nullable Setup setupAt(ServerLevel level, BlockPos pos) {
        for (Place p : PLACES) {
            Setup s = p.at(level, pos);
            if (s != null) return s;
        }
        return null;
    }

    /** Whether new land gets graded chests built into it (the world chests' switch, SPEC §73.6). */
    public static boolean worldChests() {
        return hooks != null && hooks.worldChests();
    }

    /**
     * The grade, 1 Worn to 5 Crowned, of a chest that holds this loot table: one of our own places', or one of vanilla's
     * and the other mods' that the pack list grades (SPEC §73.8). 0 for a table nobody graded.
     */
    public static int gradeOf(Identifier table) {
        return hooks == null ? 0 : hooks.gradeOf(table);
    }

    /**
     * Every table of vanilla's and the other mods' whose unopened chests take our look when their land loads: with
     * {@code lootEveryChest} on every chest's own table, listed or not (and its chest minecarts, SPEC §73.10), else the
     * listed Gilded and better ones (SPEC §73.8). Whoever else gives a chest to each player on its own must leave these
     * alone, or the two race for it. Our own tables are not named: they are every table of mod id {@code awaken}.
     */
    public static Set<Identifier> claimedTables(MinecraftServer server) {
        return hooks == null ? Set.of() : hooks.claimedTables(server);
    }

    /**
     * Changes whenever {@link #claimedTables} may answer differently (the data was read again, a switch was turned). A
     * few field reads, so whoever keeps a copy can ask every tick.
     */
    public static int claimStamp() {
        return hooks == null ? 0 : hooks.claimStamp();
    }

    /**
     * A War Anvil was used (SPEC §73.7). True when the player held a Fitting, so the use was the fitting and nothing
     * else: the Fitting's Mark went onto the forged weapon in their other hand, or they were told why not.
     */
    public static boolean fitAt(ServerPlayer player, BlockPos anvil) {
        return hooks != null && hooks.fitAt(player, anvil);
    }

    /** The same as the player using the chest at {@code pos}: false when no graded chest stands there. */
    public static boolean open(ServerPlayer player, BlockPos pos) {
        return hooks != null && hooks.open(player, pos);
    }

    public interface Hooks {
        BlockState chest(int grade, Direction facing);

        BlockEntity blockEntity(BlockPos pos, BlockState state);

        boolean isChest(BlockState state);

        int gateGrade(int rank, double unit, boolean vault);

        int hoardGrade(Collection<ServerPlayer> fighters, int rank, RandomSource random);

        @Nullable BlockPos placeHoard(ServerLevel level, BlockPos pos, int grade, int rank, String theme);

        void owe(ServerPlayer player, BlockPos chest, List<ItemStack> stacks);

        boolean intercept(ServerPlayer player, ItemStack prize);

        List<ItemStack> sweep(ServerPlayer player, boolean half);

        List<ItemStack> forfeit(ServerPlayer player);

        void runStarts(ServerPlayer player);

        void gateCleared(ServerPlayer player, int hoardGrade);

        default ItemStack strapped(ServerPlayer player, List<ItemStack> satchel) { return ItemStack.EMPTY; }

        ItemStack prize(ServerPlayer player, int grade, String rankLabel, String themeId, RandomSource random);

        boolean worldChests();

        boolean fitAt(ServerPlayer player, BlockPos anvil);

        boolean open(ServerPlayer player, BlockPos pos);

        int gradeOf(Identifier table);

        Set<Identifier> claimedTables(MinecraftServer server);

        int claimStamp();
    }

    private static @Nullable Hooks hooks;
    private static final List<Side> SIDES = new ArrayList<>();
    private static final List<java.util.function.BiConsumer<ServerPlayer, ItemStack>> PRIZE_TAKEN = new ArrayList<>();

    /**
     * Hears each prize as it leaves its chest for the player's hands or bag: whoever made the thing can say what it is
     * (Arms tells a Lord's weapon's Art then, not when it was put in).
     */
    public static void prizeTaken(java.util.function.BiConsumer<ServerPlayer, ItemStack> listener) {
        PRIZE_TAKEN.add(listener);
    }

    /** The loot module's: a prize was taken. */
    public static void firePrizeTaken(ServerPlayer player, ItemStack prize) {
        for (var l : PRIZE_TAKEN) l.accept(player, prize);
    }

    public static void install(Hooks h) {
        hooks = h;
    }

    public static void side(Side s) {
        SIDES.add(s);
    }

    public static @Nullable Side sideOf(ServerLevel level) {
        for (Side s : SIDES) if (s.owns(level)) return s;
        return null;
    }

    /** A graded chest's block state (grade 1 Worn to 5 Crowned). Whoever sets it by section must also set {@link #blockEntity}. */
    public static BlockState chest(int grade, Direction facing) {
        return hooks.chest(grade, facing);
    }

    public static BlockEntity blockEntity(BlockPos pos, BlockState state) {
        return hooks.blockEntity(pos, state);
    }

    public static boolean isChest(BlockState state) {
        return hooks != null && hooks.isChest(state);
    }

    /** A gate cache's grade from the gate's rank (0 E to 5 S) and a number in [0, 1) hashed from its place (SPEC §73.3). A vault's is Gilded at least. */
    public static int gateGrade(int rank, double unit, boolean vault) {
        return hooks.gateGrade(rank, unit, vault);
    }

    /** A Lord's hoard's grade: Gilded at least, by rank, lifted by the bad-luck rules of whoever fought (SPEC §73.3). */
    public static int hoardGrade(Collection<ServerPlayer> fighters, int rank, RandomSource random) {
        return hooks.hoardGrade(fighters, rank, random);
    }

    /** Stands a hoard chest at or near {@code pos} (air over something to stand on) and says where; null when it could not. */
    public static @Nullable BlockPos placeHoard(ServerLevel level, BlockPos pos, int grade, int rank, String theme) {
        return hooks == null ? null : hooks.placeHoard(level, pos, grade, rank, theme);
    }

    /** These stacks are this player's in that chest, owed: fetched when they walk out alive even if they never open it. */
    public static void owe(ServerPlayer player, BlockPos chest, List<ItemStack> stacks) {
        hooks.owe(player, chest, stacks);
    }

    /** A weapon a Lord's fall gives goes into the hoard that just rose for this player, as its prize. False: no hoard, give it as before. */
    public static boolean intercept(ServerPlayer player, ItemStack prize) {
        return hooks != null && hooks.intercept(player, prize);
    }

    /**
     * Everything left in chests this player opened in this dimension, and everything owed, taken out and returned:
     * walking out alive, or banking the bag. {@code half}: the Story death rule, half of what ordinary chests held.
     */
    public static List<ItemStack> sweep(ServerPlayer player, boolean half) {
        return hooks == null ? List.of() : hooks.sweep(player, half);
    }

    /**
     * Dying: what was left in the place's chests is lost with the carried bag. What a Lord's hoard held was won when the
     * Lord fell, so it is returned instead.
     */
    public static List<ItemStack> forfeit(ServerPlayer player) {
        return hooks == null ? List.of() : hooks.forfeit(player);
    }

    public static void runStarts(ServerPlayer player) {
        if (hooks != null) hooks.runStarts(player);
    }

    public static void gateCleared(ServerPlayer player, int hoardGrade) {
        if (hooks != null) hooks.gateCleared(player, hoardGrade);
    }

    /**
     * The player fell in a gate (SPEC §73.9, the Second Strap). Called before the Satchel is lost: if the Strap holds, the
     * best prize they took into {@code satchel} this gate is taken out of that list and returned, to be kept; else empty.
     */
    public static ItemStack strapped(ServerPlayer player, List<ItemStack> satchel) {
        return hooks == null ? ItemStack.EMPTY : hooks.strapped(player, satchel);
    }

    /** A prize of that grade for this player (SPEC §73.5); empty for a grade that has none this time. */
    public static ItemStack prize(ServerPlayer player, int grade, String rankLabel, String themeId, RandomSource random) {
        return hooks.prize(player, grade, rankLabel, themeId, random);
    }
}
