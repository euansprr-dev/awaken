package dev.awaken.loot;

import dev.awaken.core.AwakenNet;
import dev.awaken.core.Later;
import dev.awaken.core.api.LootApi;
import dev.awaken.loot.GradedChestBlockEntity.Stash;
import dev.awaken.powers.Fx;
import dev.awaken.powers.fx.FxKind;
import dev.awaken.powers.fx.FxStyle;
import dev.awaken.signal.Signal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A graded chest on the server (SPEC §73.4). A player's share is rolled once, from the chest's seed and their id, when
 * they open it; every take is checked and moved here; what is left stays theirs and is fetched when they walk out of
 * the place alive.
 */
public final class Chests implements LootApi.Hooks {
    static final Chests INSTANCE = new Chests();
    /** The moment from the fourth of a grade on (0.9 s). */
    static final int SHORT = 18;
    /** How close you must stay to a chest whose screen you have open. */
    static final double REACH_SQ = 7 * 7;
    /** A Lord's weapon goes into a hoard that rose this recently. */
    static final int HOARD_WINDOW = 200;
    /** The chest's screen shows this many places at most (three rows of nine). */
    static final int PLACES = 27;
    public static final String HOARD = "hoard", GATE = "gate", WORLD = "world";

    /** Per ordinary gate cache, by gate rank E to S: Worn, Banded, Gilded, Horned, Crowned, in percent (SPEC §73.3). */
    static final double[][] ODDS = {
            {70, 24.7, 5, 0.3, 0}, {65, 27.5, 7, 0.5, 0}, {60, 29.65, 9.5, 0.8, 0.05},
            {55, 31.8, 12, 1.1, 0.1}, {50, 33.3, 15, 1.5, 0.2}, {45, 34.65, 18, 2.0, 0.35}};
    /** A Lord's hoard, by gate rank: Horned and Crowned in percent; Gilded otherwise. */
    static final double[][] HOARD_ODDS = {{12, 0}, {14, 0.5}, {16, 1}, {18, 1.5}, {20, 2.5}, {24, 4}};
    /** The two quiet rules: this many gates with no Horned chest, and with no Crowned one from rank C. */
    static final int DRY_HORNED = 5, DRY_CROWNED = 40;

    private record Opening(BlockPos pos, Stash share) {}

    private record Hoard(String dimension, BlockPos pos, long at) {}

    /** The Heirloom that rose out of the chest a player is at: theirs already, shown on its screen until they close it. */
    private record Kept(BlockPos pos, ItemStack stack, boolean shown) {}

    private static final Map<UUID, BlockPos> WATCHING = new HashMap<>();
    private static final Map<UUID, Opening> OPENING = new HashMap<>();
    private static final Map<UUID, Hoard> HOARDS = new HashMap<>();
    private static final Map<UUID, Kept> KEPT = new HashMap<>();
    /** When each player was last told why a chest will not break (the line is said once in a while, not on every swing). */
    private static final Map<UUID, Long> TOLD_BREAK = new HashMap<>();
    /** Each player's chosen moment (0 full, 1 short, 2 off), told by their client on joining. */
    static final Map<UUID, Integer> MOMENT = new HashMap<>();

    private Chests() {}

    static void resetAll() {
        WATCHING.clear();
        OPENING.clear();
        HOARDS.clear();
        MOMENT.clear();
        KEPT.clear();
        TOLD_BREAK.clear();
    }

    // ---- the chest ----------------------------------------------------------------------------------------------------

    static @Nullable GradedChestBlockEntity at(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof GradedChestBlock)) return null;
        // a chest set by section has no block entity until somebody asks
        BlockEntity be = level.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
        if (!(be instanceof GradedChestBlockEntity c)) return null;
        if (c.source.isEmpty()) resolve(level, c, false);
        return c;
    }

    /**
     * A chest built into the land carries nothing until somebody comes to it: the place that built it says what it
     * holds (a monument's heart). While no place answers (its heart may not be loaded yet) it counts as a chest of the
     * land's rank, guarded if it is a great one, and is asked again; once somebody uses it that is what it is for good
     * (SPEC §73.6).
     */
    private static void resolve(ServerLevel level, GradedChestBlockEntity c, boolean forGood) {
        if (LootApi.sideOf(level) != null) return;
        LootApi.Setup s = LootApi.setupAt(level, c.getBlockPos());
        if (s != null) {
            c.setUp(WORLD, s.table(), 0, s.rank(), s.theme(), s.deed());
            return;
        }
        c.rank = WorldChests.rankAt(level, c.getBlockPos());
        c.deed = c.grade().level >= 4 ? Deeds.GUARDED : "";
        if (forGood) c.setUp(WORLD, "", 0, c.rank, "", c.deed);
    }

    static LootRecord record(ServerPlayer p) {
        return p.getData(LootContent.RECORD);
    }

    private static String dim(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    private static String key(ServerLevel level, BlockPos pos) {
        return dim(level) + "|" + pos.asLong();
    }

    private static boolean opened(@Nullable Stash s) {
        return s != null && s.opened();
    }

    static void use(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.level();
        GradedChestBlockEntity c = at(level, pos);
        if (c == null || p.isSpectator()) return;
        if (c.source.isEmpty()) resolve(level, c, true);
        Opening o = OPENING.get(p.getUUID());
        if (o != null) {
            if (o.pos().equals(pos)) finish(p, pos); // use again: straight to the prize
            return;
        }
        Grade g = c.grade();
        if (!opened(c.stash(p.getUUID()))) {
            Component sealed = sealed(p, c);
            if (sealed != null && p.isShiftKeyDown() && Heirlooms.turnKey(p)) {
                // the Old King's Key (SPEC §73.9): open to them for good, whatever sealed it; everyone else still owes the deed
                c.key(p.getUUID());
                sealed = null;
                level.playSound(null, pos, LootContent.SND_KEY.get(), SoundSource.BLOCKS, 1F, 1F);
                Signal.toast(p, Component.literal("The Old King's Key turns. A Gate Lord's fall winds it again."));
            }
            if (sealed != null) {
                p.sendOverlayMessage(sealed);
                level.playSound(null, pos, LootContent.SND_SEALED.get(), SoundSource.BLOCKS, 0.9F, 1F);
                state(p, c);
                return;
            }
            Stash share = roll(p, c);
            int pref = MOMENT.getOrDefault(p.getUUID(), 0);
            if (g.great() && pref != 2) {
                int ticks = pref == 1 || record(p).seen(g) >= 3 ? SHORT : g.moment;
                ItemStack prize = share.prize() >= 0 ? share.items().get(share.prize()) : ItemStack.EMPTY;
                OPENING.put(p.getUUID(), new Opening(pos, share));
                AwakenNet.send(p, new LootNet.Moment(pos, ticks, prize, true));
                for (ServerPlayer other : level.players()) {
                    if (other != p && other.distanceToSqr(Vec3.atCenterOf(pos)) < 48 * 48) AwakenNet.send(other, new LootNet.Moment(pos, ticks, ItemStack.EMPTY, false));
                }
                level.playSound(null, pos, LootContent.SND_GATHER.get(), SoundSource.BLOCKS, 1F, 1F);
                if (g == Grade.CROWNED) Later.run(level.getServer(), Math.max(1, ticks / 5), () -> { if (opening(p, pos)) light(level, pos, g, FxKind.NOVA, 1.8, 0.9, 10); }); // the seal shard breaks
                if (g.level >= 4 && ticks > SHORT) Later.run(level.getServer(), ticks * 2 / 5, () -> { if (opening(p, pos)) level.playSound(null, pos, LootContent.SND_HORNS.get(), SoundSource.BLOCKS, 1F, 1F); });
                Later.run(level.getServer(), ticks * 3 / 5, () -> {
                    if (!opening(p, pos)) return;
                    level.playSound(null, pos, LootContent.SND_LID.get(), SoundSource.BLOCKS, 1F, 1F);
                    light(level, pos, g, FxKind.RING, 0.75, 0.9 + 0.2 * (g.level - 3), 12); // light spills from under the lid
                });
                Later.run(level.getServer(), ticks, () -> { if (opening(p, pos)) finish(p, pos); });
                return;
            }
            commit(p, c, share);
            level.playSound(null, pos, (g.great() ? LootContent.SND_LID : LootContent.SND_OPEN).get(), SoundSource.BLOCKS, 0.8F, 1F);
            if (share.prize() >= 0) level.playSound(null, pos, LootContent.SND_PRIZE.get(), SoundSource.BLOCKS, 1F, 1F);
        } else {
            lateInner(p, c);
        }
        show(p, c);
    }

    private static boolean opening(ServerPlayer p, BlockPos pos) {
        Opening o = OPENING.get(p.getUUID());
        return o != null && o.pos().equals(pos) && !p.isRemoved();
    }

    /** The moment's end: the share is theirs for good, the prize is named, the screen opens. */
    private static void finish(ServerPlayer p, BlockPos pos) {
        Opening o = OPENING.remove(p.getUUID());
        ServerLevel level = p.level();
        GradedChestBlockEntity c = at(level, pos);
        if (o == null || c == null || !p.isAlive() || p.distanceToSqr(Vec3.atCenterOf(pos)) > REACH_SQ) {
            AwakenNet.send(p, new LootNet.Shut(pos));
            return;
        }
        if (!opened(c.stash(p.getUUID()))) commit(p, c, o.share());
        level.playSound(null, pos, LootContent.SND_PRIZE.get(), SoundSource.BLOCKS, 1F, 1F);
        light(level, pos, c.grade(), FxKind.NOVA, 1.2, 0.7, 8);
        show(p, c);
    }

    /** A beat of the chest's own light, in its grade's colour (the house look; never a vanilla particle). */
    private static void light(ServerLevel level, BlockPos pos, Grade g, FxKind kind, double up, double scale, int ticks) {
        Fx.at(level, kind, FxStyle.NEUTRAL, new Vec3(pos.getX() + 0.5, pos.getY() + up, pos.getZ() + 0.5)).colour(0xFF000000 | g.colour).scale(scale).ticks(ticks).send();
    }

    private static @Nullable Component sealed(ServerPlayer p, GradedChestBlockEntity c) {
        if (c.keyed(p.getUUID())) return null;
        LootApi.Side side = LootApi.sideOf(p.level());
        if (side != null && !HOARD.equals(c.source)) return side.sealed(p, c.getBlockPos(), c.grade().level);
        return Deeds.sealed(p, c);
    }

    /** Whether the chest here is still shut to this player by its seal (where the Old King's Key would turn). */
    static boolean sealedTo(ServerPlayer p, BlockPos pos) {
        GradedChestBlockEntity c = at(p.level(), pos);
        return c != null && !opened(c.stash(p.getUUID())) && sealed(p, c) != null;
    }

    /** This player's share, from the chest's seed and their id alone: the same however often it is asked. */
    static Stash roll(ServerPlayer p, GradedChestBlockEntity c) {
        ServerLevel level = p.level();
        UUID id = p.getUUID();
        LootApi.Side side = LootApi.sideOf(level);
        long place = c.seed == 0 && side != null ? side.seed(p, c.getBlockPos()) * 0x9E3779B97F4A7C15L : 0;
        RandomSource r = RandomSource.create(c.seedOr() ^ place ^ id.getMostSignificantBits() * 31 ^ id.getLeastSignificantBits());
        Grade g = c.grade();
        List<ItemStack> items = new ArrayList<>();
        Stash owed = c.stash(id);
        int prize = -1;
        if (owed != null) {
            for (ItemStack s : owed.items()) items.add(s.copy());
            prize = owed.prize();
        }
        String rank = rankLabel(p, c), theme = themeId(p, c);
        if (HOARD.equals(c.source)) {
            // a hoard holds what the fall paid; only its prize is rolled here
        } else if (side != null) {
            for (ItemStack s : side.roll(p, c.getBlockPos(), g.level, r)) add(items, s);
        } else {
            Identifier tid = c.table.isEmpty() ? null : Identifier.tryParse(c.table);
            if (tid != null) {
                // another mod's table we mend or temper pays ours of its grade (SPEC §73.8); the chest adds its own essence and prize
                LootTable table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, PackTables.paying(tid)));
                LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(c.getBlockPos()))
                        .withParameter(LootContextParams.THIS_ENTITY, p).withLuck(p.getLuck()).create(LootContextParamSets.CHEST);
                List<ItemStack> rolled = PackTables.quietly(() -> table.getRandomItems(params, r));
                for (ItemStack s : rolled) add(items, s);
            }
            // a lucky chest (SPEC §73.10) holds more than its place's table: ours of the grade it was lifted to
            if (c.lifted && tid != null) {
                LootTable ours = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, PackTables.graded(g.level, PackTables.themeOf(tid, level))));
                LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(c.getBlockPos()))
                        .withParameter(LootContextParams.THIS_ENTITY, p).withLuck(p.getLuck()).create(LootContextParamSets.CHEST);
                for (ItemStack s : PackTables.quietly(() -> ours.getRandomItems(params, r))) add(items, s);
            }
            for (ItemStack s : Prizes.worldStacks(g, c.rank, r)) add(items, s);
        }
        List<ItemStack> prizes = new ArrayList<>(Prizes.roll(p, g, rank, theme, r));
        // an inner prize that opens to them now comes first: it is the better one, and the one shown
        boolean hadInner = owed != null && owed.inner();
        int inner = hadInner ? 0 : innerGrade(p, c);
        if (inner > 0) prizes.addAll(0, Prizes.roll(p, Grade.of(inner), rank, theme, innerRandom(p, c)));
        prizes.removeIf(ItemStack::isEmpty);
        Prizes.distinct(p, prizes, rank, theme, r);
        int room = PLACES - prizes.size();
        if (items.size() > room) items.subList(room, items.size()).clear();
        for (ItemStack s : prizes) {
            if (prize < 0) prize = items.size();
            items.add(s);
        }
        return new Stash(items, prize, true, hadInner || inner > 0);
    }

    private static String rankLabel(ServerPlayer p, GradedChestBlockEntity c) {
        LootApi.Side side = LootApi.sideOf(p.level());
        return side != null ? side.rankLabel(p, c.getBlockPos()) : Prizes.RANKS[Math.max(0, Math.min(5, c.rank))];
    }

    private static String themeId(ServerPlayer p, GradedChestBlockEntity c) {
        LootApi.Side side = LootApi.sideOf(p.level());
        return side != null ? side.themeId(p, c.getBlockPos()) : c.theme;
    }

    /** The grade of the inner prize this chest's deed opens to this player now (0: none, or no such deed). */
    private static int innerGrade(ServerPlayer p, GradedChestBlockEntity c) {
        if (c.deed.isEmpty() || LootApi.sideOf(p.level()) != null) return 0;
        LootApi.Deed d = LootApi.deedOf(c.deed);
        return d == null ? 0 : Math.max(0, Math.min(5, d.inner(p, p.level(), c.getBlockPos())));
    }

    private static RandomSource innerRandom(ServerPlayer p, GradedChestBlockEntity c) {
        UUID id = p.getUUID();
        return RandomSource.create(c.seedOr() * 31 + 0x1AAE5 ^ id.getMostSignificantBits() ^ id.getLeastSignificantBits() * 31);
    }

    /**
     * Coming back to a chest already opened, when its inner prize opens to them only now (they built their way up the
     * first time and took the line the second): it is added to what is left, and it is the prize.
     */
    private static void lateInner(ServerPlayer p, GradedChestBlockEntity c) {
        Stash s = c.stash(p.getUUID());
        if (!opened(s) || s.inner()) return;
        int inner = innerGrade(p, c);
        if (inner <= 0) return;
        List<ItemStack> prizes = new ArrayList<>(Prizes.roll(p, Grade.of(inner), Prizes.RANKS[Math.max(0, Math.min(5, c.rank))], c.theme, innerRandom(p, c)));
        // an Heirloom behind the inner seal is theirs at once, like any other: shown on the screen, never laid in a place
        ItemStack heirloom = Heirlooms.absorb(p, prizes);
        if (!heirloom.isEmpty()) KEPT.put(p.getUUID(), new Kept(c.getBlockPos().immutable(), heirloom, false));
        prizes.removeIf(ItemStack::isEmpty);
        List<ItemStack> items = new ArrayList<>(s.items());
        int prize = s.prize() >= 0 && s.prize() < items.size() && !items.get(s.prize()).isEmpty() ? s.prize() : -1, first = -1;
        for (ItemStack st : prizes) {
            int at = -1;
            for (int i = 0; at < 0 && i < items.size(); i++) if (items.get(i).isEmpty()) at = i;
            if (at < 0 && items.size() >= PLACES) break;
            if (at < 0) {
                at = items.size();
                items.add(st);
            } else {
                items.set(at, st);
            }
            if (first < 0) first = at;
        }
        ServerLevel level = p.level();
        if (first < 0) {
            if (heirloom.isEmpty()) return;
            // the Heirloom was all of it: the seal has given what it had
            c.put(p.getUUID(), new Stash(items, s.prize(), true, true));
            given(p, c);
            level.playSound(null, c.getBlockPos(), LootContent.SND_PRIZE.get(), SoundSource.BLOCKS, 1F, 1F);
            return;
        }
        c.put(p.getUUID(), new Stash(items, prize >= 0 ? prize : first, true, true));
        remembered(p, level, c);
        given(p, c);
        level.playSound(null, c.getBlockPos(), LootContent.SND_PRIZE.get(), SoundSource.BLOCKS, 1F, 1F);
        light(level, c.getBlockPos(), Grade.of(inner), FxKind.NOVA, 1.2, 0.7, 8);
    }

    private static void given(ServerPlayer p, GradedChestBlockEntity c) {
        LootApi.Deed d = LootApi.deedOf(c.deed);
        if (d != null) d.innerGiven(p, p.level(), c.getBlockPos());
    }

    /** In a place that carries things out (a gate), a chest holding something of theirs is remembered, to be fetched on the way out. */
    private static void remembered(ServerPlayer p, ServerLevel level, GradedChestBlockEntity c) {
        if (LootApi.sideOf(level) != null) remember(p, key(level, c.getBlockPos()));
    }

    /** Adds a stack to a share, topping up a matching one first, so a share reads as few full places as it can. */
    private static void add(List<ItemStack> items, ItemStack stack) {
        if (stack.isEmpty()) return;
        for (ItemStack s : items) {
            if (stack.isEmpty()) return;
            if (!s.isEmpty() && s.getCount() < s.getMaxStackSize() && ItemStack.isSameItemSameComponents(s, stack)) {
                int move = Math.min(stack.getCount(), s.getMaxStackSize() - s.getCount());
                s.grow(move);
                stack.shrink(move);
            }
        }
        if (!stack.isEmpty()) items.add(stack.copyAndClear());
    }

    private static void commit(ServerPlayer p, GradedChestBlockEntity c, Stash stash) {
        ServerLevel level = p.level();
        Stash before = c.stash(p.getUUID());
        stash = keeping(p, c.getBlockPos(), stash);
        c.put(p.getUUID(), stash);
        if (stash.inner() && (before == null || !before.inner())) given(p, c);
        p.setData(LootContent.RECORD, record(p).sawOne(c.grade(), HOARD.equals(c.source)));
        Heirlooms.openedChest(p, level, c.getBlockPos());
        // whoever watches for a chest's loot being made (a bastion's advancement) hears of it as from the chest that stood here
        Identifier made = c.table.isEmpty() || !WORLD.equals(c.source) ? null : Identifier.tryParse(c.table);
        if (made != null && before == null) net.minecraft.advancements.triggers.CriteriaTriggers.GENERATE_LOOT.trigger(p, ResourceKey.create(Registries.LOOT_TABLE, made));
        LootApi.Side side = LootApi.sideOf(level);
        // out in the world what you leave stays in the chest; nothing fetches it, so nothing is listed
        if (side != null && stash.left() > 0) remember(p, key(level, c.getBlockPos()));
        if (side != null) side.opened(p, c.getBlockPos());
        for (ServerPlayer other : level.players()) {
            if (other.distanceToSqr(Vec3.atCenterOf(c.getBlockPos())) < 48 * 48) state(other, c);
        }
    }

    /**
     * An Heirloom in a share is this player's from the moment the share is (SPEC §73.9): it leaves the share, so nothing
     * of it is ever taken or carried, and the screen shows it once as kept. The prize place goes to the next prize, if
     * the chest held another.
     */
    private static Stash keeping(ServerPlayer p, BlockPos pos, Stash stash) {
        boolean any = false;
        for (ItemStack s : stash.items()) any |= HeirloomItem.in(s) != null;
        if (!any) return stash;
        List<ItemStack> items = new ArrayList<>(stash.items().size());
        ItemStack shown = ItemStack.EMPTY;
        int prize = -1;
        boolean prizeWent = false;
        for (int i = 0; i < stash.items().size(); i++) {
            ItemStack s = stash.items().get(i);
            Heirloom h = HeirloomItem.in(s);
            if (h != null) {
                if (shown.isEmpty()) shown = s.copy();
                Heirlooms.grant(p, h);
                prizeWent |= i == stash.prize();
                continue;
            }
            // prizes lie last in a share, so what follows a prize that was an Heirloom is the chest's other prize
            if (i == stash.prize() || prizeWent && prize < 0 && i > stash.prize()) prize = items.size();
            items.add(s);
        }
        KEPT.put(p.getUUID(), new Kept(pos.immutable(), shown, false));
        return new Stash(items, prize, stash.opened(), stash.inner());
    }

    /** Opens, or redraws, this player's screen. */
    private static void show(ServerPlayer p, GradedChestBlockEntity c) {
        Stash s = c.stash(p.getUUID());
        if (!opened(s)) return;
        Kept kept = KEPT.get(p.getUUID());
        if (kept != null && !kept.pos().equals(c.getBlockPos())) kept = null;
        // a chest that held only an Heirloom still opens its screen once, to show what is now theirs
        if (s.left() == 0 && (kept == null || kept.shown())) {
            WATCHING.remove(p.getUUID());
            state(p, c);
            AwakenNet.send(p, new LootNet.Shut(c.getBlockPos()));
            return;
        }
        WATCHING.put(p.getUUID(), c.getBlockPos());
        LootApi.Side side = LootApi.sideOf(p.level());
        LootApi.Carried carried = side != null ? side.carried(p) : LootApi.Carried.NONE;
        LootRecord rec = record(p);
        boolean hint = !rec.toldTakeAll();
        if (hint) p.setData(LootContent.RECORD, rec.told());
        if (kept != null && !kept.shown()) KEPT.put(p.getUUID(), new Kept(kept.pos(), kept.stack(), true));
        AwakenNet.send(p, new LootNet.ChestView(c.getBlockPos(), c.grade().level, List.copyOf(s.items()), s.prize(),
                carried.last(), carried.stacks(), carried.stake(), side != null, hint,
                kept == null ? ItemStack.EMPTY : kept.stack(), Heirlooms.coinReady(p, c, s)));
        state(p, c);
    }

    /** The label's line and the lid for this player. */
    static void state(ServerPlayer p, GradedChestBlockEntity c) {
        Stash s = c.stash(p.getUUID());
        Component sealed = opened(s) ? null : sealed(p, c);
        List<String> others = new ArrayList<>();
        for (UUID id : c.openers()) {
            if (id.equals(p.getUUID()) || others.size() >= 3 || !opened(c.stash(id))) continue;
            ServerPlayer o = p.level().getServer().getPlayerList().getPlayer(id);
            if (o != null) others.add(o.getGameProfile().name());
        }
        AwakenNet.send(p, new LootNet.ChestState(c.getBlockPos(), opened(s) ? s.left() : -1, sealed == null ? "" : sealed.getString(), others,
                whyNot(p, c) == null));
    }

    static void ask(ServerPlayer p, LootNet.Ask a) {
        ServerLevel level = p.level();
        if (p.distanceToSqr(Vec3.atCenterOf(a.pos())) > 64 * 64) return;
        GradedChestBlockEntity c = at(level, a.pos());
        if (c == null) return;
        switch (a.index()) {
            case LootNet.Ask.LOOK -> {
                state(p, c);
                if (a.one()) Heirlooms.looked(p, c); // close enough to read its label
            }
            case LootNet.Ask.CLOSED -> {
                WATCHING.remove(p.getUUID());
                KEPT.remove(p.getUUID());
            }
            case LootNet.Ask.AGAIN -> askAgain(p, c);
            default -> take(p, c, a.index(), a.one());
        }
    }

    /** One place, or all of them with the prize last. Nothing moves unless this player has this chest's screen open and stands by it. */
    private static void take(ServerPlayer p, GradedChestBlockEntity c, int index, boolean one) {
        if (!p.isAlive() || !c.getBlockPos().equals(WATCHING.get(p.getUUID())) || p.distanceToSqr(Vec3.atCenterOf(c.getBlockPos())) > REACH_SQ) return;
        Stash s = c.stash(p.getUUID());
        if (!opened(s)) return;
        ServerLevel level = p.level();
        boolean moved = false;
        if (index == LootNet.Ask.ALL) {
            for (int i = 0; i < s.items().size(); i++) if (i != s.prize()) moved |= move(p, level, c, s, i, false);
            if (s.prize() >= 0 && s.prize() < s.items().size()) moved |= move(p, level, c, s, s.prize(), false);
        } else if (index >= 0 && index < s.items().size()) {
            moved = move(p, level, c, s, index, one);
        }
        if (!moved) {
            if (s.left() > 0 && LootApi.sideOf(level) == null) p.sendOverlayMessage(Component.translatable("awaken.loot.pockets_full"));
            return;
        }
        c.put(p.getUUID(), s);
        level.playSound(null, c.getBlockPos(), LootContent.SND_TAKE.get(), SoundSource.PLAYERS, 0.6F, 0.9F + p.getRandom().nextFloat() * 0.2F);
        if (s.left() == 0) forget(p, key(level, c.getBlockPos()));
        show(p, c);
    }

    /**
     * The Twice-Asked Coin (SPEC §73.9): before anything is taken from a great chest, its prize is drawn again. Only the
     * prize changes; it is never an Heirloom and never the same thing; the Coin is spent until a Lord falls.
     */
    private static void askAgain(ServerPlayer p, GradedChestBlockEntity c) {
        if (!p.isAlive() || !c.getBlockPos().equals(WATCHING.get(p.getUUID())) || p.distanceToSqr(Vec3.atCenterOf(c.getBlockPos())) > REACH_SQ) return;
        Stash s = c.stash(p.getUUID());
        if (!Heirlooms.coinReady(p, c, s)) return;
        ServerLevel level = p.level();
        ItemStack old = s.items().get(s.prize());
        UUID id = p.getUUID();
        RandomSource r = RandomSource.create(c.seedOr() * 0x2545F4914F6CDD1DL + 0xC01E ^ id.getMostSignificantBits() ^ id.getLeastSignificantBits() * 31);
        // a Crowned chest's first prize was its Heirloom; what stands in the prize place is of the Horned table
        Grade g = c.grade() == Grade.CROWNED ? Grade.HORNED : c.grade();
        ItemStack fresh = ItemStack.EMPTY;
        for (int tries = 0; tries < 12 && fresh.isEmpty(); tries++) {
            List<ItemStack> again = Prizes.roll(p, g, rankLabel(p, c), themeId(p, c), r, false);
            if (!again.isEmpty() && !ItemStack.isSameItemSameComponents(again.get(0), old)) fresh = again.get(0);
        }
        if (fresh.isEmpty()) return; // nothing else to give: the Coin stays wound
        s.items().set(s.prize(), fresh);
        c.put(id, s);
        Heirlooms.spendCoin(p);
        level.playSound(null, c.getBlockPos(), LootContent.SND_COIN.get(), SoundSource.BLOCKS, 1F, 1F);
        level.playSound(null, c.getBlockPos(), LootContent.SND_PRIZE.get(), SoundSource.BLOCKS, 0.9F, 1.12F);
        light(level, c.getBlockPos(), c.grade(), FxKind.NOVA, 1.2, 0.7, 8);
        show(p, c);
    }

    private static boolean move(ServerPlayer p, ServerLevel level, GradedChestBlockEntity c, Stash s, int i, boolean one) {
        ItemStack have = s.items().get(i);
        if (have.isEmpty()) return false;
        int before = have.getCount();
        ItemStack part = one ? have.split(1) : have.copyAndClear();
        ItemStack shown = i == s.prize() ? part.copy() : ItemStack.EMPTY;
        give(p, level, part);
        if (!shown.isEmpty() && part.isEmpty()) {
            LootApi.firePrizeTaken(p, shown);
            // into the Satchel: what the Second Strap may hold on to if they fall
            if (LootApi.sideOf(level) != null) Heirlooms.prizeTaken(p, shown, c.grade().level);
        }
        // pockets full outside a gate: what did not fit goes back where it lay
        if (!part.isEmpty()) {
            if (have.isEmpty()) have = part;
            else have.grow(part.getCount());
        }
        s.items().set(i, have.isEmpty() ? ItemStack.EMPTY : have);
        return have.isEmpty() || have.getCount() != before;
    }

    /** Moves what it can of {@code stack} to where this place carries things; what is left in {@code stack} did not fit. */
    private static void give(ServerPlayer p, ServerLevel level, ItemStack stack) {
        LootApi.Side side = LootApi.sideOf(level);
        if (side != null) {
            if (side.give(p, stack.copy())) stack.setCount(0);
            return;
        }
        p.getInventory().add(stack);
    }

    private static void remember(ServerPlayer p, String key) {
        LootRecord rec = record(p);
        if (rec.open().contains(key)) return;
        List<String> open = new ArrayList<>(rec.open());
        open.add(key);
        p.setData(LootContent.RECORD, rec.withOpen(open));
    }

    private static void forget(ServerPlayer p, String key) {
        LootRecord rec = record(p);
        if (!rec.open().contains(key)) return;
        List<String> open = new ArrayList<>(rec.open());
        open.remove(key);
        p.setData(LootContent.RECORD, rec.withOpen(open));
    }

    /** A hit: the screen closes at once, or the moment breaks off with the chest still shut. Nothing is lost either way. */
    static void hit(ServerPlayer p) {
        Opening o = OPENING.remove(p.getUUID());
        BlockPos w = WATCHING.remove(p.getUUID());
        if (o != null) AwakenNet.send(p, new LootNet.Shut(o.pos()));
        else if (w != null) AwakenNet.send(p, new LootNet.Shut(w));
        KEPT.remove(p.getUUID());
    }

    // ---- clearing a chest away (SPEC §73.10) ---------------------------------------------------------------------------

    /**
     * Why this player cannot break this chest now, or null when they can. A Worn or Banded chest out in the world can be
     * cleared away by somebody who has opened it once everyone here has opened theirs: nobody's share is lost with it. A
     * great chest and a gate's chest never break.
     */
    static @Nullable Component whyNot(ServerPlayer p, GradedChestBlockEntity c) {
        ServerLevel level = p.level();
        Grade g = c.grade();
        if (g.great()) return Component.literal("A ").append(g.title()).append(" never breaks.");
        if (LootApi.sideOf(level) != null || !WORLD.equals(c.source)) return Component.literal("This chest never breaks.");
        if (!opened(c.stash(p.getUUID()))) return Component.literal("Open it first. Then you can clear it away.");
        for (ServerPlayer o : level.getServer().getPlayerList().getPlayers()) {
            if (o != p && !o.isSpectator() && !opened(c.stash(o.getUUID()))) return Component.literal(o.getGameProfile().name() + " has not opened theirs yet.");
        }
        return null;
    }

    static boolean clearable(ServerPlayer p, BlockPos pos) {
        GradedChestBlockEntity c = at(p.level(), pos);
        return c != null && whyNot(p, c) == null;
    }

    /** A chest is being cleared away: whatever anybody left in it falls out, and a plain chest with it. */
    static void cleared(ServerLevel level, BlockPos pos) {
        GradedChestBlockEntity c = at(level, pos);
        if (c == null) return;
        for (Stash s : c.stashes()) {
            if (!s.opened()) continue;
            for (ItemStack st : s.items()) if (!st.isEmpty() && HeirloomItem.in(st) == null) Block.popResource(level, pos, st.copy());
        }
        Block.popResource(level, pos, new ItemStack(net.minecraft.world.item.Items.CHEST));
        for (ServerPlayer o : level.players()) {
            if (pos.equals(WATCHING.get(o.getUUID()))) {
                WATCHING.remove(o.getUUID());
                AwakenNet.send(o, new LootNet.Shut(pos));
            }
        }
    }

    /** Somebody strikes a chest that will not break: it says why, once in a while. */
    static void struck(ServerPlayer p, BlockPos pos) {
        if (p.hasInfiniteMaterials() || p.isSpectator()) return;
        ServerLevel level = p.level();
        GradedChestBlockEntity c = at(level, pos);
        if (c == null) return;
        Component why = whyNot(p, c);
        if (why == null) return;
        Long told = TOLD_BREAK.get(p.getUUID());
        if (told != null && level.getGameTime() - told < 60) return;
        TOLD_BREAK.put(p.getUUID(), level.getGameTime());
        p.sendOverlayMessage(why);
    }

    static void gone(Player p) {
        OPENING.remove(p.getUUID());
        WATCHING.remove(p.getUUID());
        HOARDS.remove(p.getUUID());
        MOMENT.remove(p.getUUID());
        KEPT.remove(p.getUUID());
        TOLD_BREAK.remove(p.getUUID());
    }

    // ---- LootApi.Hooks ------------------------------------------------------------------------------------------------

    @Override
    public BlockState chest(int grade, Direction facing) {
        return LootContent.CHEST.get().defaultBlockState().setValue(GradedChestBlock.GRADE, Math.max(1, Math.min(5, grade)))
                .setValue(GradedChestBlock.FACING, facing.getAxis().isHorizontal() ? facing : Direction.NORTH);
    }

    @Override
    public BlockEntity blockEntity(BlockPos pos, BlockState state) {
        return new GradedChestBlockEntity(pos, state);
    }

    @Override
    public boolean isChest(BlockState state) {
        return state.getBlock() instanceof GradedChestBlock;
    }

    @Override
    public int gateGrade(int rank, double unit, boolean vault) {
        double[] odds = ODDS[Math.max(0, Math.min(5, rank))];
        double x = unit * 100, acc = 0;
        int g = 1;
        // from the rare end, so the best grades keep their exact share whatever the float sum does
        for (int i = 4; i >= 1; i--) {
            acc += odds[i];
            if (x < acc) {
                g = i + 1;
                break;
            }
        }
        return vault ? Math.max(3, g) : g;
    }

    @Override
    public int hoardGrade(Collection<ServerPlayer> fighters, int rank, RandomSource random) {
        double[] odds = HOARD_ODDS[Math.max(0, Math.min(5, rank))];
        double x = random.nextDouble() * 100;
        int g = x < odds[1] ? 5 : x < odds[1] + odds[0] ? 4 : 3;
        for (ServerPlayer p : fighters) g = Math.max(g, lifted(record(p), rank));
        return g;
    }

    /** The grade the quiet rules promise this player's next hoard (0 for none). */
    static int lifted(LootRecord rec, int rank) {
        if (rank >= 2 && rec.dryCrowned() >= DRY_CROWNED) return 5;
        return rec.dryHorned() >= DRY_HORNED ? 4 : 0;
    }

    @Override
    public @Nullable BlockPos placeHoard(ServerLevel level, BlockPos pos, int grade, int rank, String theme) {
        BlockPos at = stand(level, pos);
        if (at == null) return null;
        Direction facing = Direction.SOUTH;
        Player near = level.getNearestPlayer(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 48, false);
        if (near != null) facing = Direction.getApproximateNearest(near.getX() - at.getX() - 0.5, 0, near.getZ() - at.getZ() - 0.5);
        level.setBlock(at, chest(grade, facing), Block.UPDATE_ALL);
        GradedChestBlockEntity c = at(level, at);
        if (c == null) return null;
        c.setUp(HOARD, "", level.getRandom().nextLong() | 1, rank, theme, "");
        level.playSound(null, at, LootContent.SND_HOARD.get(), SoundSource.BLOCKS, 1.4F, 1F);
        Grade g = Grade.of(grade);
        light(level, at, g, FxKind.PILLAR, 0.0, 3.0, 26);
        light(level, at, g, FxKind.RING, 0.1, 2.4, 16);
        return at.immutable();
    }

    /** Air over something to stand on, at or near {@code pos}: where a hoard can rise. */
    private static @Nullable BlockPos stand(ServerLevel level, BlockPos pos) {
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = 2; dy >= -4; dy--) {
                        BlockPos at = pos.offset(dx, dy, dz);
                        if (level.getBlockState(at).canBeReplaced() && level.getFluidState(at).isEmpty() && level.getBlockState(at.above()).canBeReplaced()
                                && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) return at;
                    }
                }
            }
        }
        return null;
    }

    @Override
    public void owe(ServerPlayer p, BlockPos chest, List<ItemStack> stacks) {
        ServerLevel level = p.level();
        GradedChestBlockEntity c = at(level, chest);
        if (c == null) return;
        Stash had = c.stash(p.getUUID());
        List<ItemStack> items = new ArrayList<>(had == null ? List.of() : had.items());
        for (ItemStack s : stacks) add(items, s.copy());
        c.put(p.getUUID(), new Stash(items, had == null ? -1 : had.prize(), opened(had)));
        remember(p, key(level, chest));
        HOARDS.put(p.getUUID(), new Hoard(dim(level), chest.immutable(), level.getGameTime()));
        state(p, c);
    }

    @Override
    public boolean intercept(ServerPlayer p, ItemStack prize) {
        ServerLevel level = p.level();
        Hoard h = HOARDS.get(p.getUUID());
        if (prize.isEmpty() || h == null || level.getGameTime() - h.at() > HOARD_WINDOW || !h.dimension().equals(dim(level))) return false;
        GradedChestBlockEntity c = at(level, h.pos());
        if (c == null) return false;
        Stash had = c.stash(p.getUUID());
        if (opened(had)) return false; // already looking inside: it goes to their hands as before
        List<ItemStack> items = new ArrayList<>(had == null ? List.of() : had.items());
        items.add(prize.copy());
        // the last weapon in is the one shown: a Lord's own outranks a Marked one, and comes later
        c.put(p.getUUID(), new Stash(items, items.size() - 1, false));
        remember(p, key(level, h.pos()));
        return true;
    }

    /** Takes this player's things out of the chests they are listed at in this dimension. {@code rule}: 0 all, 1 half of ordinary chests, 2 hoards only. */
    private static List<ItemStack> collect(ServerPlayer p, int rule) {
        ServerLevel level = p.level();
        LootRecord rec = record(p);
        String dim = dim(level) + "|";
        List<ItemStack> out = new ArrayList<>();
        List<String> keep = new ArrayList<>();
        int n = 0;
        for (String k : rec.open()) {
            if (!k.startsWith(dim)) {
                keep.add(k);
                continue;
            }
            GradedChestBlockEntity c;
            try {
                c = at(level, BlockPos.of(Long.parseLong(k.substring(dim.length()))));
            } catch (NumberFormatException e) {
                continue; // a key from a newer version: dropped
            }
            Stash s = c == null ? null : c.stash(p.getUUID());
            if (s == null) continue;
            boolean hoard = HOARD.equals(c.source);
            if (!s.opened()) s = roll(p, c); // owed and never opened: its prize comes too
            Heirlooms.absorb(p, s.items()); // an Heirloom is theirs, never a thing in the bag
            for (int i = 0; i < s.items().size(); i++) {
                ItemStack st = s.items().get(i);
                if (st.isEmpty()) continue;
                if (hoard || rule == 0 || rule == 1 && (n++ & 1) == 0) {
                    out.add(st);
                    if (i == s.prize()) LootApi.firePrizeTaken(p, st.copy());
                }
                s.items().set(i, ItemStack.EMPTY);
            }
            c.put(p.getUUID(), new Stash(s.items(), s.prize(), true));
            state(p, c);
        }
        if (keep.size() != rec.open().size()) p.setData(LootContent.RECORD, rec.withOpen(keep));
        BlockPos w = WATCHING.remove(p.getUUID());
        if (w != null) AwakenNet.send(p, new LootNet.Shut(w));
        OPENING.remove(p.getUUID());
        return out;
    }

    @Override
    public List<ItemStack> sweep(ServerPlayer p, boolean half) {
        return collect(p, half ? 1 : 0);
    }

    @Override
    public List<ItemStack> forfeit(ServerPlayer p) {
        return collect(p, 2);
    }

    @Override
    public void runStarts(ServerPlayer p) {
        p.setData(LootContent.RECORD, record(p).runStarts());
        Heirlooms.runStarts(p);
    }

    @Override
    public void gateCleared(ServerPlayer p, int hoardGrade) {
        LootRecord rec = record(p);
        p.setData(LootContent.RECORD, rec.gateCleared(Math.max(rec.runBest(), hoardGrade)));
        Heirlooms.lordFell(p);
    }

    @Override
    public ItemStack strapped(ServerPlayer p, List<ItemStack> satchel) {
        return Heirlooms.strapped(p, satchel);
    }

    @Override
    public boolean fitAt(ServerPlayer p, BlockPos anvil) {
        return Fittings.at(p, anvil);
    }

    @Override
    public boolean worldChests() {
        return WorldChests.on();
    }

    @Override
    public int gradeOf(Identifier table) {
        WorldChests.Rule ours = table.getNamespace().equals(dev.awaken.Awaken.MODID) ? WorldChests.ruleOf(table) : null;
        return ours != null ? ours.grade() : PackTables.gradeOf(table);
    }

    @Override
    public java.util.Set<Identifier> claimedTables(net.minecraft.server.MinecraftServer server) {
        return PackTables.claimed(server);
    }

    @Override
    public int claimStamp() {
        return PackTables.stamp();
    }

    @Override
    public boolean open(ServerPlayer p, BlockPos pos) {
        if (at(p.level(), pos) == null) return false;
        use(p, pos);
        return true;
    }

    @Override
    public ItemStack prize(ServerPlayer p, int grade, String rankLabel, String themeId, RandomSource random) {
        // handed straight to somebody: never an Heirloom, which only a chest's own moment gives
        List<ItemStack> prizes = Prizes.roll(p, Grade.of(grade), rankLabel, themeId, random, false);
        return prizes.isEmpty() ? ItemStack.EMPTY : prizes.get(0);
    }
}
