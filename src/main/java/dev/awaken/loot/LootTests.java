package dev.awaken.loot;

import dev.awaken.core.api.LootApi;
import dev.awaken.core.test.AwakenTests;
import dev.awaken.gates.GateLiveTests;
import dev.awaken.gates.GateRecord;
import dev.awaken.gates.content.GatePlan;
import dev.awaken.gates.content.Layout;
import dev.awaken.gates.content.Theme;
import dev.awaken.gates.content.Twist;
import dev.awaken.gates.run.Runs;
import dev.awaken.gates.world.Cells;
import dev.awaken.gates.world.FloorLayout;
import dev.awaken.gates.world.GateLayout;
import dev.awaken.gates.world.GatePainter;
import dev.awaken.gates.world.Room;
import dev.awaken.loot.GradedChestBlockEntity.Stash;
import dev.awaken.signal.ui.SignalText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** One test per mechanism of Worth Opening (SPEC §73, "Tests"). Each runs inside one tick. */
final class LootTests {
    private LootTests() {}

    /** A graded chest on a floor of the test's own, set up as a chest out in the world (no table: the grade's own stacks). */
    private static GradedChestBlockEntity chest(GameTestHelper h, int grade, int dx, String deed) {
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(dx, 1, 0));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(at, LootApi.chest(grade, Direction.NORTH), Block.UPDATE_CLIENTS);
        GradedChestBlockEntity c = Chests.at(level, at);
        h.assertTrue(c != null, "a graded chest stands with its block entity");
        c.setUp(Chests.WORLD, "", 0x5EED00L + grade * 31L + dx, 0, "", deed);
        return c;
    }

    /** While set, the test's level is a place that carries things out, like a gate: leftovers are listed and fetched. */
    private static boolean carrying;

    private static void carrying(Runnable body) {
        carrying = true;
        try {
            body.run();
        } finally {
            carrying = false;
        }
    }

    private static final LootApi.Side TEST_SIDE = new LootApi.Side() {
        @Override
        public boolean owns(ServerLevel level) {
            return carrying;
        }

        @Override
        public Component sealed(ServerPlayer player, BlockPos pos, int grade) {
            return null;
        }

        @Override
        public List<ItemStack> roll(ServerPlayer player, BlockPos pos, int grade, RandomSource random) {
            List<ItemStack> out = new ArrayList<>();
            out.add(new ItemStack(Blocks.COBBLESTONE, 3 + random.nextInt(5)));
            out.add(new ItemStack(Blocks.OAK_PLANKS, 2 + random.nextInt(5)));
            if (grade >= 3) out.add(new ItemStack(Blocks.IRON_BLOCK, 1 + random.nextInt(3)));
            return out;
        }

        @Override
        public String rankLabel(ServerPlayer player, BlockPos pos) {
            return "E";
        }

        @Override
        public String themeId(ServerPlayer player, BlockPos pos) {
            return "";
        }

        @Override
        public boolean give(ServerPlayer player, ItemStack stack) {
            return player.getInventory().add(stack);
        }

        @Override
        public LootApi.Carried carried(ServerPlayer player) {
            return LootApi.Carried.NONE;
        }
    };

    /** A player beside the test's chests who wants no opening moment: a use opens at once. */
    private static ServerPlayer player(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        BlockPos at = h.absolutePos(new BlockPos(0, 1, 2));
        p.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        Chests.MOMENT.put(p.getUUID(), 2);
        return p;
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private static int total(List<ItemStack> stacks) {
        int n = 0;
        for (ItemStack s : stacks) n += s.getCount();
        return n;
    }

    private static void take(ServerPlayer p, GradedChestBlockEntity c, int index, boolean one) {
        Chests.ask(p, new LootNet.Ask(c.getBlockPos(), index, one));
    }

    static void register() {
        LootApi.side(TEST_SIDE);
        // Stage 0 (SPEC §73.1): every loot table of ours is read by the game. One written in the old grammar is dropped
        // whole at load, so the chest it fills is empty: each file must be there as a table, and our chests must pay.
        AwakenTests.register("loot_grammar", 40, h -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            FileToIdConverter files = FileToIdConverter.registry(Registries.LOOT_TABLE);
            var tables = server.reloadableRegistries().lookup().lookup(Registries.LOOT_TABLE).orElseThrow();
            List<String> missing = new ArrayList<>();
            int all = 0, chests = 0, paid = 0;
            ServerPlayer p = h.makeMockServerPlayerInLevel();
            for (Identifier file : files.listMatchingResourcesFromNamespace(server.getResourceManager(), "awaken").keySet()) {
                Identifier id = files.fileToId(file);
                all++;
                var table = tables.get(ResourceKey.create(Registries.LOOT_TABLE, id));
                if (table.isEmpty()) {
                    if (missing.size() < 12) missing.add(id.toString());
                    continue;
                }
                if (table.get().value().getParamSet() != LootContextParamSets.CHEST) continue;
                chests++;
                LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO)))
                        .withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.CHEST);
                RandomSource r = RandomSource.create(id.hashCode());
                boolean any = false;
                for (int i = 0; i < 12 && !any; i++) any = !table.get().value().getRandomItems(params, r).isEmpty();
                if (any) paid++;
            }
            h.assertTrue(all > 500, "our loot tables are found as resources: " + all);
            h.assertTrue(missing.isEmpty(), "every loot table file of ours loads as a table; dropped: " + missing);
            h.assertTrue(chests > 20 && paid >= chests * 9 / 10, "our chest tables pay something: " + paid + " of " + chests);
            // the old grammar's keys are skipped without an error: a count is then never set. So counts are read here.
            LootTable halo = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, dev.awaken.Awaken.id("chests/halo_cache")));
            LootParams at = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO)))
                    .withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.CHEST);
            int most = 0;
            RandomSource r = RandomSource.create(73);
            for (int i = 0; i < 10; i++) for (ItemStack st : halo.getRandomItems(at, r)) most = Math.max(most, st.getCount());
            h.assertTrue(most >= 2, "a chest table's counts are set (a stack of more than one): " + most);
            Block slab = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(dev.awaken.Awaken.id("hive_floor_slab"));
            var doubled = slab.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.DOUBLE);
            int dropped = total(doubled.getDrops(new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO)))
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)));
            h.assertTrue(dropped == 2, "a double slab drops two: " + dropped);
            h.succeed();
        });

        // each player's share of a chest is their own: one prize each, and one emptying it leaves the other's whole
        AwakenTests.register("loot_chest_per_player", 40, h -> {
            carrying(() -> {
                GradedChestBlockEntity c = chest(h, 3, 0, "");
                ServerPlayer a = player(h), b = player(h);
                Chests.use(a, c.getBlockPos());
                Chests.use(b, c.getBlockPos());
                Stash sa = c.stash(a.getUUID()), sb = c.stash(b.getUUID());
                h.assertTrue(sa != null && sb != null && sa.opened() && sb.opened(), "both have opened it");
                h.assertTrue(sa.prize() >= 0 && !sa.items().get(sa.prize()).isEmpty() && sb.prize() >= 0 && !sb.items().get(sb.prize()).isEmpty(),
                        "a Gilded chest holds a prize for each");
                int left = sb.left();
                take(a, c, LootNet.Ask.ALL, false);
                h.assertTrue(c.stash(a.getUUID()).left() == 0, "one took everything of theirs");
                h.assertTrue(c.stash(b.getUUID()).left() == left, "the other's share is untouched: " + c.stash(b.getUUID()).left() + " of " + left);
                h.assertTrue(Chests.record(a).seen(Grade.GILDED) == 1 && Chests.record(a).open().isEmpty(), "the record counts the opening and lists nothing left");
                h.assertTrue(Chests.record(b).open().size() == 1, "the other's leftovers are listed for the fetch");
            });
            h.succeed();
        });

        // a right-click takes one item, a click a stack, Space everything; nothing moves without the screen open
        AwakenTests.register("loot_take_one_and_all", 40, h -> {
            GradedChestBlockEntity c = chest(h, 2, 0, "");
            ServerPlayer p = player(h);
            take(p, c, LootNet.Ask.ALL, false);
            h.assertTrue(c.stash(p.getUUID()) == null, "nothing is taken from a chest that was never opened");
            Chests.use(p, c.getBlockPos());
            Stash s = c.stash(p.getUUID());
            h.assertTrue(s != null && s.left() > 0, "a Banded chest holds something");
            ItemStack first = s.items().get(0).copy();
            int had = first.getCount();
            h.assertTrue(had >= 2, "its first place holds a stack: " + first);
            take(p, c, 0, true);
            h.assertTrue(count(p, first.getItem()) == 1 && c.stash(p.getUUID()).items().get(0).getCount() == had - 1, "one item moved");
            take(p, c, LootNet.Ask.CLOSED, false);
            take(p, c, 0, false);
            h.assertTrue(count(p, first.getItem()) == 1, "with the screen closed nothing moves");
            Chests.use(p, c.getBlockPos());
            take(p, c, LootNet.Ask.ALL, false);
            h.assertTrue(c.stash(p.getUUID()).left() == 0 && count(p, first.getItem()) == had, "take all empties it into the pockets");
            take(p, c, 0, false);
            h.assertTrue(count(p, first.getItem()) == had, "an emptied place gives nothing twice");
            h.succeed();
        });

        // what you leave in chests you opened comes with you when you walk out alive
        AwakenTests.register("loot_left_fetched_on_exit", 40, h -> {
            carrying(() -> {
                GradedChestBlockEntity c = chest(h, 3, 0, ""), d = chest(h, 2, 2, "");
                ServerPlayer p = player(h);
                Chests.use(p, c.getBlockPos());
                Chests.use(p, d.getBlockPos());
                int inside = total(c.stash(p.getUUID()).items()) + total(d.stash(p.getUUID()).items());
                h.assertTrue(Chests.record(p).open().size() == 2, "both chests are listed while they hold something");
                List<ItemStack> fetched = LootApi.sweep(p, false);
                h.assertTrue(total(fetched) == inside && inside > 0, "everything left is fetched: " + total(fetched) + " of " + inside);
                h.assertTrue(c.stash(p.getUUID()).left() == 0 && d.stash(p.getUUID()).left() == 0 && Chests.record(p).open().isEmpty(), "and the chests are empty for them");
                h.assertTrue(LootApi.sweep(p, false).isEmpty(), "nothing is fetched twice");
            });
            h.succeed();
        });

        // dying loses what ordinary chests still held (Story keeps half); a Lord's hoard was won when the Lord fell
        AwakenTests.register("loot_lost_on_death", 40, h -> {
            carrying(() -> {
                ServerLevel level = h.getLevel();
                GradedChestBlockEntity c = chest(h, 2, 0, "");
                ServerPlayer p = player(h);
                BlockPos floor = h.absolutePos(new BlockPos(3, 0, 0));
                level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                BlockPos hoardAt = LootApi.placeHoard(level, floor.above(), 3, 0, "");
                h.assertTrue(hoardAt != null, "a hoard rises where there is room");
                LootApi.owe(p, hoardAt, List.of(new ItemStack(Blocks.GOLD_BLOCK, 5)));
                GradedChestBlockEntity hoard = Chests.at(level, hoardAt);
                h.assertTrue(hoard.stash(p.getUUID()) != null && !hoard.stash(p.getUUID()).opened(), "its share is owed before it is opened");
                Chests.use(p, c.getBlockPos());
                h.assertTrue(c.stash(p.getUUID()).left() > 0, "the ordinary chest holds something");
                List<ItemStack> kept = LootApi.forfeit(p);
                int gold = 0;
                for (ItemStack s : kept) if (s.is(Blocks.GOLD_BLOCK.asItem())) gold += s.getCount();
                h.assertTrue(gold == 5, "the hoard's share comes back: " + kept);
                h.assertTrue(kept.stream().anyMatch(s -> !s.is(Blocks.GOLD_BLOCK.asItem())), "with the prize it never showed");
                h.assertTrue(c.stash(p.getUUID()).left() == 0 && hoard.stash(p.getUUID()).left() == 0, "the ordinary chest's leftovers are gone");
                // Story: half of an ordinary chest's stacks
                GradedChestBlockEntity e = chest(h, 4, 5, "");
                Chests.use(p, e.getBlockPos());
                int stacks = e.stash(p.getUUID()).left();
                List<ItemStack> half = LootApi.sweep(p, true);
                h.assertTrue(stacks >= 2 && half.size() == (stacks + 1) / 2, "Story keeps half the stacks: " + half.size() + " of " + stacks);
            });
            h.succeed();
        });

        // a share is rolled once from the chest and the player, and is saved as it was left
        AwakenTests.register("loot_reopen_same_after_relog", 40, h -> {
            GradedChestBlockEntity c = chest(h, 4, 0, "");
            ServerPlayer p = player(h);
            Stash one = Chests.roll(p, c), two = Chests.roll(p, c);
            h.assertTrue(one.items().size() == two.items().size() && one.prize() == two.prize(), "asked twice, the same share");
            for (int i = 0; i < one.items().size(); i++) {
                h.assertTrue(ItemStack.isSameItem(one.items().get(i), two.items().get(i)) && one.items().get(i).getCount() == two.items().get(i).getCount(), "place " + i + " the same");
            }
            Chests.use(p, c.getBlockPos());
            take(p, c, 0, false);
            Stash left = c.stash(p.getUUID());
            var ops = RegistryOps.create(NbtOps.INSTANCE, h.getLevel().registryAccess());
            Stash back = Stash.CODEC.parse(ops, Stash.CODEC.encodeStart(ops, left).getOrThrow()).getOrThrow();
            h.assertTrue(back.opened() && back.prize() == left.prize() && back.items().size() == left.items().size() && back.items().get(0).isEmpty(),
                    "saved and read back: the taken place stays empty");
            for (int i = 0; i < left.items().size(); i++) h.assertTrue(ItemStack.matches(left.items().get(i), back.items().get(i)), "saved place " + i + " the same");
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()).items().get(0).isEmpty() && Chests.record(p).seen(Grade.HORNED) == 1, "a second look rolls nothing new");
            h.succeed();
        });

        // a great chest out in the world stays shut until its place's deed is done; then it is done for everyone
        AwakenTests.register("loot_sealed_until_deed", 40, h -> {
            AtomicBoolean done = new AtomicBoolean();
            LootApi.deed("test_deed", new LootApi.Deed() {
                @Override
                public boolean done(ServerPlayer player, ServerLevel level, BlockPos pos) {
                    return done.get();
                }

                @Override
                public Component line() {
                    return Component.literal("Ring the bell first.");
                }
            });
            GradedChestBlockEntity c = chest(h, 4, 0, "test_deed");
            ServerPlayer p = player(h), q = player(h);
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()) == null, "sealed: nothing is rolled");
            done.set(true);
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()) != null && c.deedDone, "the deed done, it opens and remembers");
            done.set(false);
            Chests.use(q, c.getBlockPos());
            h.assertTrue(c.stash(q.getUUID()) != null, "and stays open for whoever comes after");
            h.succeed();
        });

        // Stage 2 (SPEC §73.6): an unopened chest of ours becomes a graded chest that keeps its table; an opened one stays
        AwakenTests.registerIsolated("loot_world_chest_converts", 40, h -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(0, 1, 0)), used = h.absolutePos(new BlockPos(2, 1, 0));
            AwakenTests.clearEntities(level, at.offset(-14, -4, -14), at.offset(14, 6, 14));
            var table = ResourceKey.create(Registries.LOOT_TABLE, dev.awaken.Awaken.id("chests/halo_cache"));
            for (BlockPos pos : List.of(at, used)) {
                level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(pos, Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.EAST), Block.UPDATE_CLIENTS);
            }
            var fresh = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(at);
            var opened = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(used);
            fresh.setLootTable(table, 77L);
            opened.setItem(0, new ItemStack(Blocks.DIRT, 3)); // somebody has been here: no table left, their things inside
            h.assertTrue(WorldChests.convert(level, fresh), "the unopened chest converts");
            h.assertTrue(!WorldChests.convert(level, opened) && level.getBlockState(used).is(Blocks.CHEST) && opened.getItem(0).getCount() == 3,
                    "a chest somebody opened stays as it is");
            GradedChestBlockEntity c = Chests.at(level, at);
            h.assertTrue(c != null && c.grade() == Grade.HORNED && level.getBlockState(at).getValue(GradedChestBlock.FACING) == Direction.EAST,
                    "a halo cache becomes a Horned chest facing as it did");
            h.assertTrue(c.table.equals("awaken:chests/halo_cache") && c.seed == 77L && Deeds.GUARDED.equals(c.deed), "it keeps its table and seed, and a great chest is guarded");
            h.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(3)).isEmpty(), "nothing spills in the change");
            // guarded: it stays shut while something hostile stands near, and opens when nothing does
            ServerPlayer p = player(h), q = player(h);
            var guard = h.spawnWithNoFreeWill(net.minecraft.world.entity.EntityTypes.ZOMBIE, new BlockPos(3, 1, 3));
            Chests.use(p, at);
            h.assertTrue(c.stash(p.getUUID()) == null, "guarded: sealed while a zombie stands near");
            guard.discard();
            Chests.use(p, at);
            Chests.use(q, at);
            Stash sp = c.stash(p.getUUID()), sq = c.stash(q.getUUID());
            h.assertTrue(sp != null && sq != null && sp.left() >= 3 && sq.left() >= 3, "each player has a share of the table: " + (sp == null ? -1 : sp.left()));
            h.assertTrue(sp.prize() >= 0 && sq.prize() >= 0, "and a Horned prize of their own");
            h.assertTrue(Chests.record(p).open().isEmpty(), "out in the world what is left stays in the chest: nothing is listed for a fetch");
            take(p, c, LootNet.Ask.ALL, false);
            h.assertTrue(c.stash(p.getUUID()).left() == 0 && !p.getInventory().isEmpty(), "taken things go to the player's own pockets");
            h.assertTrue(c.stash(q.getUUID()).left() == sq.left(), "and the other's share waits");
            h.succeed();
        });

        // a place answers for a chest it built into its land; an inner prize opens only when its deed says so, once
        AwakenTests.register("loot_place_and_inner_prize", 40, h -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(0, 1, 0));
            AtomicBoolean byLine = new AtomicBoolean();
            int[] given = {0};
            LootApi.deed("test_inner", new LootApi.Deed() {
                @Override
                public boolean done(ServerPlayer player, ServerLevel l, BlockPos pos) {
                    return true;
                }

                @Override
                public Component line() {
                    return Component.literal("It opens to a climb.");
                }

                @Override
                public boolean personal() {
                    return true;
                }

                @Override
                public int inner(ServerPlayer player, ServerLevel l, BlockPos pos) {
                    return byLine.get() ? 4 : 0;
                }

                @Override
                public void innerGiven(ServerPlayer player, ServerLevel l, BlockPos pos) {
                    given[0]++;
                }
            });
            LootApi.place((l, pos) -> l == level && pos.equals(at) ? new LootApi.Setup("", 2, "", "test_inner") : null);
            level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(at, LootApi.chest(3, Direction.NORTH), Block.UPDATE_CLIENTS);
            GradedChestBlockEntity c = Chests.at(level, at);
            h.assertTrue(c != null && Chests.WORLD.equals(c.source) && c.rank == 2 && "test_inner".equals(c.deed), "the place that built it says what it is");
            ServerPlayer p = player(h), q = player(h);
            Chests.use(p, at);
            Stash first = c.stash(p.getUUID());
            int had = first.left();
            h.assertTrue(first.opened() && !first.inner() && given[0] == 0, "built their way up: the chest opens, the inner prize does not");
            byLine.set(true);
            Chests.use(p, at);
            Stash second = c.stash(p.getUUID());
            h.assertTrue(second.inner() && second.left() > had && given[0] == 1, "back by the line: the inner prize joins what was left");
            Chests.use(p, at);
            h.assertTrue(c.stash(p.getUUID()).left() == second.left() && given[0] == 1, "and never twice");
            Chests.use(q, at);
            Stash other = c.stash(q.getUUID());
            h.assertTrue(other.inner() && given[0] == 2 && other.prize() >= 0, "a climber the line carried the first time finds it in their share at once");
            h.succeed();
        });

        // Stage 3 (SPEC §73.7): a Fitting's Mark goes onto a forged weapon held in the other hand; a found weapon takes none
        AwakenTests.register("loot_fitting_fits", 40, h -> {
            ServerPlayer p = player(h);
            BlockPos anvil = h.absolutePos(new BlockPos(0, 1, 0));
            List<String> marks = dev.awaken.core.api.ArmsApi.markIds();
            h.assertTrue(marks.size() >= 2, "Arms knows its Marks");
            ItemStack found = dev.awaken.core.api.ArmsApi.marked("E", "", 1, RandomSource.create(5));
            h.assertTrue(!found.isEmpty() && !dev.awaken.core.api.ArmsApi.fits(found), "a found weapon keeps its Marks and takes no Fitting");
            ItemStack forged = new ItemStack(found.getItem());
            h.assertTrue(dev.awaken.core.api.ArmsApi.fits(forged), "the same weapon forged plain takes one");
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, FittingItem.of(marks.get(0)));
            h.assertTrue(Fittings.at(p, anvil) && p.getMainHandItem().getItem() instanceof FittingItem, "with nothing in the other hand it says so and keeps the Fitting");
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, found);
            h.assertTrue(Fittings.at(p, anvil) && p.getMainHandItem().getItem() instanceof FittingItem, "a found weapon in the other hand: refused, the Fitting kept");
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, forged);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL); // a mock player is creative, and creative keeps its Fitting
            h.assertTrue(Fittings.at(p, anvil), "a Fitting in hand is the whole use");
            h.assertTrue(marks.get(0).equals(dev.awaken.core.api.ArmsApi.fitted(forged)) && p.getMainHandItem().isEmpty() && Chests.record(p).fitted() == 1,
                    "the weapon carries the Mark, the Fitting is used up, the record counts it");
            // a second Fitting takes the first one's place, after the anvil has asked
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, FittingItem.of(marks.get(1)));
            Fittings.at(p, anvil);
            h.assertTrue(marks.get(0).equals(dev.awaken.core.api.ArmsApi.fitted(forged)) && !p.getMainHandItem().isEmpty(), "the first use only says the old Mark would be lost");
            Fittings.at(p, anvil);
            h.assertTrue(marks.get(1).equals(dev.awaken.core.api.ArmsApi.fitted(forged)) && p.getMainHandItem().isEmpty(), "the second fits the new one in its place");
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(!Fittings.at(p, anvil), "with no Fitting in hand the anvil is the anvil");
            h.succeed();
        });

        // a great chest opens with its moment: a hit breaks it off with the chest still shut, a second use skips to the prize
        AwakenTests.register("loot_moment_breaks_on_hit", 40, h -> {
            GradedChestBlockEntity c = chest(h, 3, 0, "");
            ServerPlayer p = player(h);
            Chests.MOMENT.put(p.getUUID(), 0);
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()) == null, "through the moment the chest is not opened yet");
            Chests.hit(p);
            h.assertTrue(c.stash(p.getUUID()) == null && Chests.record(p).seen(Grade.GILDED) == 0, "a hit breaks it off: still shut");
            Chests.use(p, c.getBlockPos());
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()) != null && c.stash(p.getUUID()).opened(), "use again skips to the prize: opened");
            h.succeed();
        });

        // the two quiet rules (SPEC §73.3): five gates without a Horned chest, forty from rank C without a Crowned one
        AwakenTests.register("loot_pity_horned", 20, h -> {
            ServerPlayer p = player(h);
            RandomSource r = RandomSource.create(7);
            LootRecord rec = LootRecord.EMPTY;
            for (int i = 0; i < Chests.DRY_HORNED; i++) rec = rec.gateCleared(3);
            h.assertTrue(rec.dryHorned() == Chests.DRY_HORNED && Chests.lifted(rec, 0) == 4, "five gates dry: the next hoard is Horned");
            p.setData(LootContent.RECORD, rec);
            for (int i = 0; i < 40; i++) h.assertTrue(Chests.INSTANCE.hoardGrade(List.of(p), 0, r) >= 4, "the lifted hoard is Horned at least");
            rec = rec.gateCleared(4);
            h.assertTrue(rec.dryHorned() == 0 && rec.dryCrowned() == Chests.DRY_HORNED + 1, "a Horned chest ends the first count, not the second");
            for (int i = rec.dryCrowned(); i < Chests.DRY_CROWNED; i++) rec = rec.gateCleared(4);
            h.assertTrue(Chests.lifted(rec, 2) == 5 && Chests.lifted(rec, 1) == 0, "forty dry: Crowned from rank C, not below");
            h.assertTrue(rec.gateCleared(5).dryCrowned() == 0, "a Crowned chest ends the second count");
            // the grades by rank add up as written
            int[] seen = new int[6];
            for (int i = 0; i < 20000; i++) seen[Chests.INSTANCE.gateGrade(5, (i + 0.5) / 20000.0, false)]++;
            for (int g = 1; g <= 5; g++) {
                h.assertTrue(Math.abs(seen[g] / 200.0 - Chests.ODDS[5][g - 1]) < 0.02, "rank S, grade " + g + ": " + seen[g] / 200.0 + "% of " + Chests.ODDS[5][g - 1]);
            }
            h.assertTrue(Chests.INSTANCE.gateGrade(0, 0.99, true) == 3 && Chests.INSTANCE.gateGrade(0, 0.99, false) == 1, "a vault's chest is Gilded at least");
            h.succeed();
        });

        // in a gate (SPEC §73.2): the caches of a new gate are graded chests, an old gate keeps its caches, and what you
        // take from a chest goes into the Satchel
        AwakenTests.registerIsolated("loot_gate_chest", 100, h -> {
            ServerLevel level = h.getLevel();
            GatePlan plan = null;
            FloorLayout floor = null;
            for (long seed = 737300; seed < 737340 && floor == null; seed++) {
                GatePlan candidate = GateLiveTests.plan(seed, Theme.BELL_CRYPT, Layout.LABYRINTH, Twist.NONE, 0);
                FloorLayout f = GateLayout.of(candidate).floor(0, 1);
                for (Room r : f.rooms) {
                    if (r.feature(Room.FeatureKind.CACHE) != null) {
                        plan = candidate;
                        floor = f;
                        break;
                    }
                }
            }
            h.assertTrue(floor != null, "a first floor with a cache among forty seeds");
            int[] now = painted(plan, floor), old = painted(new GatePlan(plan.seed(), GatePlan.CHESTS_VERSION - 1, plan.rank(), plan.theme(), plan.layout(),
                    plan.modifiers(), plan.twist(), plan.floors(), plan.boss(), plan.annexTheme(), plan.annexRule()), floor);
            h.assertTrue(now[0] > 0 && now[1] == 0, "a new gate's caches are graded chests: " + now[0] + " chests, " + now[1] + " caches");
            h.assertTrue(old[0] == 0 && old[1] == now[0], "a gate from before keeps its caches: " + old[0] + " chests, " + old[1] + " caches");
            GateLiveTests.useTestLevel(level);
            ServerPlayer p = null;
            GateRecord g = null;
            try {
                g = GateLiveTests.standUp(h, plan, 0, 1);
                p = GateLiveTests.player(h);
                Chests.MOMENT.put(p.getUUID(), 2);
                h.assertTrue(Runs.enter(p, g), "entered");
                BlockPos at = p.blockPosition().above(2);
                level.setBlock(at, LootApi.chest(2, Direction.NORTH), Block.UPDATE_CLIENTS);
                GradedChestBlockEntity c = Chests.at(level, at);
                h.assertTrue(c != null, "a chest in the gate");
                int before = Runs.run(p).satchel.size();
                Chests.use(p, at);
                Stash s = c.stash(p.getUUID());
                h.assertTrue(s != null && s.left() > 0, "a gate's chest holds the cache's roll");
                take(p, c, LootNet.Ask.ALL, false);
                h.assertTrue(c.stash(p.getUUID()).left() == 0 && Runs.run(p).satchel.size() > before, "taken into the Satchel: " + Runs.run(p).satchel.size());
                level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            } finally {
                GateLiveTests.teardown(level, p, g);
            }
            h.succeed();
        });

        // the chest screen at the smallest window anyone plays in (427 by 240, GUI scale 9): every fixed line inside its
        // width, every arrangement inside the height
        AwakenTests.register("loot_screen_fits", 20, h -> {
            int inner = ChestLayout.W - 2 * ChestLayout.PAD;
            for (String line : ChestLayout.lines()) h.assertTrue(SignalText.approxWidth(line) <= inner, "'" + line + "' fits " + inner + ": " + SignalText.approxWidth(line));
            for (Grade g : Grade.values()) {
                // the name on the left, the pips on the right, a gap between; under the prize's name, the grade's word
                String head = g.id + " Chest" + "  " + g.pips();
                h.assertTrue(SignalText.approxWidth(head) <= inner, "the head of a " + g.id + " chest fits: " + SignalText.approxWidth(head));
                h.assertTrue(SignalText.approxWidth(ChestLayout.prizeTag("Legendary")) <= inner - 27, "the prize's tag fits beside its slot");
            }
            h.assertTrue(ChestLayout.W <= 427 - 16, "the screen is narrower than the window");
            for (int rows = 2; rows <= 3; rows++) {
                int tall = ChestLayout.height(true, rows, true, true);
                h.assertTrue(tall <= 240 - 8, "the tallest arrangement with " + rows + " rows fits the window: " + tall);
            }
            h.assertTrue(ChestLayout.rows(18) == 2 && ChestLayout.rows(19) == 3 && Chests.PLACES - 1 <= 3 * ChestLayout.COLS, "a share always has a place for every stack");
            h.succeed();
        });

        // vanilla's and the pack's chest tables, graded (SPEC §73.8): the list loads and every table in it is there when
        // its mod is; a mended table pays ours of its grade and theme; a rich one's plain chest takes our look
        AwakenTests.registerIsolated("loot_pack_tables", 40, h -> {
            ServerLevel level = h.getLevel();
            var loot = level.getServer().reloadableRegistries();
            var all = PackTables.all();
            h.assertTrue(all.size() > 200, "the pack list loads: " + all.size());
            List<String> gone = new ArrayList<>();
            int checked = 0, paidByOurs = 0;
            for (var en : all.entrySet()) {
                Identifier id = en.getKey();
                PackTables.Entry e = en.getValue();
                if (e.ours()) {
                    paidByOurs++;
                    if (loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, PackTables.ours(e))) == LootTable.EMPTY && gone.size() < 12) gone.add(PackTables.ours(e) + " for " + id);
                }
                boolean there = id.getNamespace().equals("minecraft") ? !e.pack() : net.neoforged.fml.ModList.get().isLoaded(id.getNamespace());
                if (!there) continue;
                checked++;
                if (loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id)) == LootTable.EMPTY && gone.size() < 12) gone.add(id.toString());
            }
            h.assertTrue(checked >= 50 && gone.isEmpty(), "every listed table is there when its mod is, and every table of ours that pays for one: " + checked + " " + gone);
            h.assertTrue(paidByOurs >= 60, "the broken and the too-rich tables are named: " + paidByOurs);
            Identifier bastion = Identifier.withDefaultNamespace("chests/bastion_treasure"), endCity = Identifier.withDefaultNamespace("chests/end_city_treasure"),
                    dungeon = Identifier.withDefaultNamespace("chests/simple_dungeon"), mason = Identifier.withDefaultNamespace("chests/village/village_mason");
            h.assertTrue(LootApi.gradeOf(bastion) == 4 && LootApi.gradeOf(dungeon) == 2 && LootApi.gradeOf(dev.awaken.Awaken.id("chests/halo_cache")) == 4
                    && LootApi.gradeOf(Identifier.withDefaultNamespace("entities/zombie")) == 0, "a table's grade can be asked");
            h.assertTrue(LootApi.promotedTables().contains(endCity) && !LootApi.promotedTables().contains(dungeon), "the rich tables are named for whoever must leave them alone");

            // our graded tables: every grade of every theme pays, and a better grade pays more
            ServerPlayer p = player(h);
            Vec3 here = Vec3.atCenterOf(h.absolutePos(new BlockPos(0, 1, 2)));
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, here).withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.CHEST);
            RandomSource r = RandomSource.create(0x9A4DEDL);
            for (String theme : List.of("land", "nether", "sea")) {
                int[] stacks = new int[6];
                for (int g = 1; g <= 5; g++) {
                    LootTable t = loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, dev.awaken.Awaken.id("graded/" + g + "_" + theme)));
                    int least = 99;
                    for (int i = 0; i < 30; i++) {
                        int n = t.getRandomItems(params, r).size();
                        stacks[g] += n;
                        least = Math.min(least, n);
                    }
                    h.assertTrue(least >= 2, "a " + theme + " table of grade " + g + " never pays under two stacks: " + least);
                }
                h.assertTrue(stacks[5] > stacks[3] && stacks[3] > stacks[1], theme + ": a better grade pays more stacks");
            }

            // mend: with a table named for mending, its roll is ours of that grade and theme, and whoever opens it finds the grade's prize
            LootTable masons = loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, mason));
            PackTables.Entry was = PackTables.put(mason, new PackTables.Entry(3, PackTables.MEND, "sea", false, false));
            try {
                boolean theirs = false, sea = false, prize = false;
                for (int i = 0; i < 30; i++) {
                    for (ItemStack s : masons.getRandomItems(params, r)) {
                        theirs |= s.is(net.minecraft.world.item.Items.CLAY_BALL) || s.is(net.minecraft.world.item.Items.FLOWER_POT)
                                || s.is(net.minecraft.world.item.Items.SMOOTH_STONE) || s.is(net.minecraft.world.item.Items.STONE_BRICKS);
                        sea |= s.is(net.minecraft.world.item.Items.PRISMARINE_SHARD) || s.is(net.minecraft.world.item.Items.PRISMARINE_CRYSTALS)
                                || s.is(net.minecraft.world.item.Items.COOKED_COD) || s.is(net.minecraft.world.item.Items.DRIED_KELP);
                        prize |= s.is(LootContent.FITTING.get());
                    }
                }
                h.assertTrue(!theirs && sea, "a mended table pays ours of its grade and theme, nothing of its own");
                h.assertTrue(prize, "and a Gilded one holds a prize for whoever opens it");
            } finally {
                PackTables.put(mason, was);
            }

            // a rich table's plain chest takes our look; a plain one's stays, and so does somebody's trap
            BlockPos rich = h.absolutePos(new BlockPos(0, 1, 0)), poor = h.absolutePos(new BlockPos(2, 1, 0)), trap = h.absolutePos(new BlockPos(4, 1, 0));
            AwakenTests.clearEntities(level, rich.offset(-14, -4, -14), rich.offset(14, 6, 14));
            for (BlockPos pos : List.of(rich, poor, trap)) {
                level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(pos, (pos == trap ? Blocks.TRAPPED_CHEST : Blocks.CHEST).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            var richChest = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(rich);
            var poorChest = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(poor);
            var trapChest = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(trap);
            richChest.setLootTable(ResourceKey.create(Registries.LOOT_TABLE, endCity), 41L);
            poorChest.setLootTable(ResourceKey.create(Registries.LOOT_TABLE, dungeon), 42L);
            trapChest.setLootTable(ResourceKey.create(Registries.LOOT_TABLE, endCity), 43L);
            h.assertTrue(WorldChests.convert(level, richChest), "an end city's chest takes our look");
            h.assertTrue(!WorldChests.convert(level, poorChest) && level.getBlockState(poor).is(Blocks.CHEST), "a dungeon's chest stays a chest");
            h.assertTrue(!WorldChests.convert(level, trapChest) && level.getBlockState(trap).is(Blocks.TRAPPED_CHEST), "a trapped chest stays somebody's trap");
            GradedChestBlockEntity c = Chests.at(level, rich);
            h.assertTrue(c != null && c.grade() == Grade.GILDED && c.table.equals(endCity.toString()) && c.seed == 41L, "Gilded, with its own table and seed kept");
            Chests.use(p, rich);
            Stash share = c.stash(p.getUUID());
            h.assertTrue(share != null && share.left() >= 2 && share.prize() >= 0, "it pays its own table to each player, with a prize of ours");
            h.succeed();
        });

        // the stowaway (SPEC §73.8): a chest of vanilla's can carry one thing of ours on top of its own; a graded chest's own roll takes nothing on
        AwakenTests.register("loot_stowaway", 40, h -> {
            ServerLevel level = h.getLevel();
            Identifier dungeon = Identifier.withDefaultNamespace("chests/simple_dungeon");
            h.assertTrue(PackTables.gradeOf(dungeon) == 2, "a dungeon's chest is listed Banded");
            LootTable table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, dungeon));
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO))).create(LootContextParamSets.CHEST);
            RandomSource r = RandomSource.create(0x570AAL);
            Item essence = dev.awaken.core.api.CoreApi.ESSENCE_SHARD.get(), fitting = LootContent.FITTING.get();
            int n = 600, withEssence = 0, withFitting = 0;
            for (int i = 0; i < n; i++) {
                boolean e = false, f = false;
                for (ItemStack s : table.getRandomItems(params, r)) {
                    e |= s.is(essence);
                    f |= s.is(fitting);
                }
                if (e) withEssence++;
                if (f) withFitting++;
            }
            h.assertTrue(withEssence > n * 38 / 100 && withEssence < n * 62 / 100, "essence stows away in about half of a Banded chest's rolls: " + withEssence + " of " + n);
            h.assertTrue(withFitting >= 8 && withFitting <= 70, "a Fitting in about one of twenty: " + withFitting + " of " + n);
            int quiet = PackTables.quietly(() -> {
                int k = 0;
                for (int i = 0; i < 200; i++) for (ItemStack s : table.getRandomItems(params, r)) if (s.is(essence) || s.is(fitting)) k++;
                return k;
            });
            h.assertTrue(quiet == 0, "a graded chest's own roll of the table takes nothing on: " + quiet);
            h.succeed();
        });
    }

    /** Paints a floor into nothing and counts what stands where its caches are: graded chests, old caches. */
    private static int[] painted(GatePlan plan, FloorLayout f) {
        GateLayout l = GateLayout.of(plan);
        int[] n = new int[2];
        int cell = 0;
        for (int gx = -1; gx <= f.w; gx++) {
            for (int gz = -1; gz <= f.h; gz++) {
                int cx = (Cells.originX(cell) >> 4) + f.originSlotX + gx, cz = (Cells.originZ(cell) >> 4) + f.originSlotZ + gz;
                GatePainter.paint(l, cell, cx, cz, (x, y, z, s) -> {
                    if (!f.paints(y)) return;
                    if (LootApi.isChest(s)) n[0]++;
                    else if (s.is(dev.awaken.gates.GatesRegistry.CACHE.get())) n[1]++;
                }, f.sky);
            }
        }
        return n;
    }
}
