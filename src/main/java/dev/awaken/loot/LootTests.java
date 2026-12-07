package dev.awaken.loot;

import dev.awaken.core.api.GearLive;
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
import net.minecraft.core.component.DataComponents;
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

    /**
     * The gear curve's rule for a weapon loot hands out or changes (SPEC §74.2): its numbers are the ones a new one of its
     * kind has, worked out live from its rank, with nothing of ours written on the stack beside them.
     */
    private static boolean unwritten(ItemStack weapon) {
        ItemStack plain = new ItemStack(weapon.getItem());
        return java.util.Objects.equals(weapon.get(DataComponents.ATTRIBUTE_MODIFIERS), plain.get(DataComponents.ATTRIBUTE_MODIFIERS))
                && GearLive.of(weapon).equals(GearLive.of(plain));
    }

    /** A player beside the test's chests who wants no opening moment: a use opens at once. */
    private static ServerPlayer player(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        BlockPos at = h.absolutePos(new BlockPos(0, 1, 2));
        p.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        Chests.MOMENT.put(p.getUUID(), 2);
        return p;
    }

    /** The same, owning every Heirloom already: a great chest's prize is then never one, and the old tests read their prizes as before. */
    private static ServerPlayer collector(GameTestHelper h) {
        ServerPlayer p = player(h);
        Heirlooms.resetTo(p, true);
        return p;
    }

    private static ResourceKey<LootTable> table(String id) {
        return ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(id));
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
            ServerPlayer p = collector(h), q = collector(h);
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
            ServerPlayer p = collector(h), q = collector(h);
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
            // the gear curve (SPEC §74.2): a chest's weapon is its rank's and a Fitting is a Mark, neither a number written on the item
            for (int r = 0; r < Prizes.RANKS.length; r++) {
                ItemStack w = dev.awaken.core.api.ArmsApi.marked(Prizes.RANKS[r], "", 2, RandomSource.create(40 + r));
                if (w.isEmpty()) continue;
                h.assertTrue(GearLive.rank(w) == r && unwritten(w), "a rank " + Prizes.RANKS[r] + " chest's weapon hits as its rank does and no harder: " + GearLive.hit(w));
            }
            h.assertTrue(unwritten(found) && unwritten(forged), "a Mark, found or fitted, puts no number on the weapon");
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
                int kept = ChestLayout.height(true, rows, true, true, true, true);
                h.assertTrue(kept <= 240 - 8, "with an Heirloom's row and the Coin's button, " + rows + " rows still fit: " + kept);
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
            // whoever else gives chests to each player (Lootr) is told every table we take: the listed, and a chest's own that nobody listed
            java.util.Set<Identifier> claimed = LootApi.claimedTables(level.getServer());
            h.assertTrue(claimed.contains(endCity) && claimed.contains(dungeon) && !claimed.contains(Identifier.withDefaultNamespace("entities/zombie"))
                    && !claimed.contains(dev.awaken.Awaken.id("chests/halo_cache")), "every chest table of another's that we take is named for whoever must leave it alone");
            int stamp = LootApi.claimStamp();
            PackTables.Entry listed = PackTables.put(dungeon, null);
            try {
                h.assertTrue(LootApi.claimStamp() != stamp, "a change to the list is told to whoever keeps a copy of the claim");
                h.assertTrue(LootApi.claimedTables(level.getServer()).contains(dungeon) == WorldChests.every(), "with every chest ours a chest's own table that nobody listed is named too");
            } finally {
                PackTables.put(dungeon, listed);
            }

            // our graded tables: every grade of every theme pays, and a better grade pays more
            ServerPlayer p = collector(h);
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

            // a rich table's plain chest takes our look, and with every chest ours (SPEC §73.10) a plain one's too; somebody's trap stays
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
            h.assertTrue(WorldChests.convert(level, poorChest) && Chests.at(level, poor) != null && Chests.at(level, poor).table.equals(dungeon.toString()),
                    "a dungeon's chest takes it too, and keeps its table");
            h.assertTrue(!WorldChests.convert(level, trapChest) && level.getBlockState(trap).is(Blocks.TRAPPED_CHEST), "a trapped chest stays somebody's trap");
            GradedChestBlockEntity c = Chests.at(level, rich);
            h.assertTrue(c != null && c.grade().level == WorldChests.lifted(3, rich, level.getSeed(), c.rank) && c.grade().level >= 3 && c.table.equals(endCity.toString()) && c.seed == 41L,
                    "Gilded, or a lucky one Horned, with its own table and seed kept: " + (c == null ? null : c.grade()));
            Chests.use(p, rich);
            Stash share = c.stash(p.getUUID());
            h.assertTrue(share != null && share.left() >= 2 && share.prize() >= 0, "it pays its own table to each player, with a prize of ours");
            h.succeed();
        });

        // Stage 5 (SPEC §73.9): an Heirloom is found once and kept, never carried; a Crowned chest holds one you lack
        AwakenTests.register("loot_heirloom_kept", 40, h -> {
            ServerPlayer p = player(h);
            h.assertTrue(Heirlooms.of(p).owned().isEmpty(), "a new player owns none");
            int all = Heirloom.values().length;
            for (int i = 0; i <= all; i++) {
                GradedChestBlockEntity c = chest(h, 5, i - 3, "");
                Chests.use(p, c.getBlockPos());
                Stash s = c.stash(p.getUUID());
                h.assertTrue(s != null && s.opened(), "Crowned chest " + i + " opens");
                h.assertTrue(Heirlooms.of(p).owned().size() == Math.min(all, i + 1), "chest " + i + " gave one they lacked, and never one twice: " + Heirlooms.of(p).owned());
                for (ItemStack st : s.items()) h.assertTrue(HeirloomItem.in(st) == null, "nothing of it lies in the share to be taken");
                h.assertTrue(s.prize() >= 0 && !s.items().get(s.prize()).isEmpty(), "the chest's other prize stands in the prize place");
            }
            h.assertTrue(count(p, LootContent.HEIRLOOM.get()) == 0, "none is ever in the bag");
            h.assertTrue(Heirlooms.of(p).keyWound() && Heirlooms.of(p).coinWound(), "the Key and the Coin are found wound");
            h.assertTrue(Heirlooms.lacking(p, RandomSource.create(3), List.of()).isEmpty(), "with every one owned there is none left to give");
            // one that reaches a bag some other way is theirs all the same, and leaves the bag
            ServerPlayer q = player(h);
            List<ItemStack> bag = new ArrayList<>(List.of(new ItemStack(Blocks.COBBLESTONE, 4), HeirloomItem.of(Heirloom.EAR)));
            h.assertTrue(Heirloom.EAR == HeirloomItem.in(Heirlooms.absorb(q, bag)) && bag.get(1).isEmpty() && bag.get(0).getCount() == 4 && Heirlooms.has(q, Heirloom.EAR),
                    "an Heirloom among other things is kept, and only it leaves");
            var ops = RegistryOps.create(NbtOps.INSTANCE, h.getLevel().registryAccess());
            HeirloomRecord back = HeirloomRecord.MAP_CODEC.codec().parse(ops, HeirloomRecord.MAP_CODEC.codec().encodeStart(ops, Heirlooms.of(p)).getOrThrow()).getOrThrow();
            h.assertTrue(back.owned().size() == all && back.keyWound() && back.coinWound(), "the record is saved and read back");
            h.succeed();
        });

        // the Old King's Key opens one sealed chest for one player; the Twice-Asked Coin draws a great chest's prize again; a Lord's fall winds both
        AwakenTests.register("loot_heirloom_key_coin", 40, h -> {
            LootApi.deed("test_key_deed", new LootApi.Deed() {
                @Override
                public boolean done(ServerPlayer player, ServerLevel level, BlockPos pos) {
                    return false;
                }

                @Override
                public Component line() {
                    return Component.literal("Ring the bell first.");
                }
            });
            GradedChestBlockEntity c = chest(h, 4, 0, "test_key_deed"), d = chest(h, 4, 2, "test_key_deed");
            ServerPlayer p = collector(h), q = player(h);
            Chests.use(p, c.getBlockPos());
            h.assertTrue(c.stash(p.getUUID()) == null && Heirlooms.of(p).keyWound() && Chests.sealedTo(p, c.getBlockPos()), "a plain use leaves it sealed and the Key wound");
            p.setShiftKeyDown(true);
            Chests.use(p, c.getBlockPos());
            Stash s = c.stash(p.getUUID());
            h.assertTrue(s != null && s.opened() && !Heirlooms.of(p).keyWound() && c.keyed(p.getUUID()) && !c.deedDone, "a crouched use turns the Key: open to them, the deed still undone");
            Chests.use(p, d.getBlockPos());
            h.assertTrue(d.stash(p.getUUID()) == null, "spent, it turns in no second seal");
            p.setShiftKeyDown(false);
            q.setShiftKeyDown(true);
            Chests.use(q, c.getBlockPos());
            h.assertTrue(c.stash(q.getUUID()) == null, "and the chest stays sealed to everyone else");

            // the Coin: only the prize changes, never to the same thing, once
            h.assertTrue(s.prize() >= 0 && Heirlooms.coinReady(p, c, s), "the Coin can be asked of a great chest nothing was taken from");
            List<ItemStack> before = new ArrayList<>();
            for (ItemStack st : s.items()) before.add(st.copy());
            take(p, c, LootNet.Ask.AGAIN, false);
            Stash after = c.stash(p.getUUID());
            h.assertTrue(after.prize() == s.prize() && after.items().size() == before.size(), "the share keeps its shape");
            for (int i = 0; i < before.size(); i++) {
                boolean same = ItemStack.matches(before.get(i), after.items().get(i));
                h.assertTrue(i == after.prize() ? !ItemStack.isSameItemSameComponents(before.get(i), after.items().get(i)) : same,
                        i == after.prize() ? "the prize is another thing: " + after.items().get(i) : "place " + i + " is as it was");
            }
            h.assertTrue(!Heirlooms.of(p).coinWound() && !Heirlooms.coinReady(p, c, after), "the Coin is spent");
            ItemStack second = after.items().get(after.prize()).copy();
            take(p, c, LootNet.Ask.AGAIN, false);
            h.assertTrue(ItemStack.matches(second, c.stash(p.getUUID()).items().get(after.prize())), "asked again, it answers nothing");
            Heirlooms.lordFell(p);
            Heirlooms.lordFell(q);
            h.assertTrue(Heirlooms.of(p).keyWound() && Heirlooms.of(p).coinWound() && !Heirlooms.of(q).keyWound(), "a Gate Lord's fall winds both again, for whoever owns them");
            h.succeed();
        });

        // the Second Strap saves the best prize of a fall, once a gate; the Fitter's Awl gives the old Fitting back; the Surveyor's Chalk remembers great chests left unopened
        AwakenTests.register("loot_heirloom_strap_awl_chalk", 40, h -> {
            ServerPlayer p = collector(h);
            ItemStack[] prizes = new ItemStack[2];
            carrying(() -> {
                GradedChestBlockEntity gilded = chest(h, 3, 0, ""), horned = chest(h, 4, 2, "");
                Heirlooms.runStarts(p);
                int k = 0;
                for (GradedChestBlockEntity c : List.of(gilded, horned)) {
                    Chests.use(p, c.getBlockPos());
                    Stash s = c.stash(p.getUUID());
                    prizes[k++] = s.items().get(s.prize()).copyWithCount(1);
                    take(p, c, LootNet.Ask.ALL, false);
                }
            });
            h.assertTrue(Heirlooms.of(p).runPrizes().size() == 2, "prizes taken into a Satchel are remembered: " + Heirlooms.of(p).runPrizes().size());
            List<ItemStack> satchel = new ArrayList<>(List.of(new ItemStack(Blocks.COBBLESTONE, 9), prizes[0].copy(), prizes[1].copy()));
            ItemStack held = LootApi.strapped(p, satchel);
            h.assertTrue(ItemStack.isSameItemSameComponents(held, prizes[1]) && Heirlooms.of(p).strapSpent(), "the Strap holds on to the Horned chest's prize: " + held);
            h.assertTrue(total(satchel) == 10 && LootApi.strapped(p, satchel).isEmpty(), "it leaves the Satchel, and the Strap is spent for this gate");
            Heirlooms.runStarts(p);
            h.assertTrue(LootApi.strapped(p, satchel).isEmpty() && !Heirlooms.of(p).strapSpent(), "a new gate: ready again, and with no prize of this gate in the Satchel it is not spent");

            // the Awl
            BlockPos anvil = h.absolutePos(new BlockPos(0, 1, 0));
            List<String> marks = dev.awaken.core.api.ArmsApi.markIds();
            ItemStack forged = new ItemStack(dev.awaken.core.api.ArmsApi.marked("E", "", 1, RandomSource.create(5)).getItem());
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, FittingItem.of(marks.get(0)));
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, forged);
            Fittings.at(p, anvil);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, FittingItem.of(marks.get(1)));
            Fittings.at(p, anvil);
            h.assertTrue(marks.get(1).equals(dev.awaken.core.api.ArmsApi.fitted(forged)) && marks.get(0).equals(FittingItem.mark(p.getMainHandItem())),
                    "with the Awl the new Fitting goes on at once and the old one comes back whole");
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(Heirlooms.lift(p, anvil) && dev.awaken.core.api.ArmsApi.fitted(forged).isEmpty() && marks.get(1).equals(FittingItem.mark(p.getMainHandItem())),
                    "and with the other hand empty it lifts the Fitting off");
            ServerPlayer q = player(h);
            q.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, forged);
            h.assertTrue(!Heirlooms.lift(q, anvil), "nobody lifts anything without the Awl");

            // the Chalk
            GradedChestBlockEntity great = chest(h, 4, 4, ""), low = chest(h, 2, 6, "");
            for (int i = 0; i < 2; i++) {
                Chests.ask(p, new LootNet.Ask(great.getBlockPos(), LootNet.Ask.LOOK, true));
                Chests.ask(p, new LootNet.Ask(low.getBlockPos(), LootNet.Ask.LOOK, true));
            }
            List<HeirloomRecord.Chalked> chalk = Heirlooms.of(p).chalk();
            h.assertTrue(chalk.size() == 1 && chalk.get(0).pos() == great.getBlockPos().asLong() && chalk.get(0).grade() == 4, "a great chest read and left is remembered once; a low one is not: " + chalk);
            Chests.use(p, great.getBlockPos());
            h.assertTrue(Heirlooms.of(p).chalk().isEmpty(), "opened, its mark goes");
            h.succeed();
        });

        // Stage 6 (SPEC §73.10): every unopened chest of vanilla's and the pack's is ours. The lift, both halves of a pair,
        // a chest under water, a mineshaft's cart; a barrel stays; a low chest everyone has opened can be cleared away
        AwakenTests.registerIsolated("loot_every_chest", 40, h -> {
            ServerLevel level = h.getLevel();
            BlockPos o = h.absolutePos(new BlockPos(0, 1, 0));
            AwakenTests.clearEntities(level, o.offset(-14, -4, -14), o.offset(14, 6, 14));
            h.assertTrue(WorldChests.every(), "every chest is ours unless the switch says otherwise");
            // the lift: about one Banded chest in twelve a grade better, one in a hundred two, more in richer land, never past Horned
            int[] up = new int[3];
            int far = 0;
            for (int i = 0; i < 20000; i++) {
                BlockPos at = new BlockPos(i * 7 - 600, 12 + i % 40, 900 - i * 13);
                int g = WorldChests.lifted(2, at, 99L, 0);
                h.assertTrue(g >= 2 && g <= 4 && g == WorldChests.lifted(2, at, 99L, 0), "a Banded chest is lifted two grades at most, the same every time it is asked");
                up[g - 2]++;
                if (WorldChests.lifted(2, at, 99L, 5) > 2) far++;
                h.assertTrue(WorldChests.lifted(3, at, 99L, 5) <= 4 && WorldChests.lifted(4, at, 99L, 5) == 4, "nothing of another's is lifted past Horned");
            }
            h.assertTrue(Math.abs(up[1] / 200.0 - 8) < 1.5 && Math.abs(up[2] / 200.0 - 1) < 0.6, "one grade up 8 in 100, two grades 1 in 100: " + up[1] / 200.0 + " and " + up[2] / 200.0);
            h.assertTrue(far > (up[1] + up[2]) * 17 / 10, "twice as often in rank S land: " + far + " to " + (up[1] + up[2]));

            var dungeon = table("minecraft:chests/simple_dungeon");
            int[] xs = {0, 2, 3, 5, 7};
            for (int x : xs) level.setBlock(o.offset(x, -1, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            // a barrel is part of somebody's room: it stays, table and all
            level.setBlock(o, Blocks.BARREL.defaultBlockState(), Block.UPDATE_CLIENTS);
            var barrel = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(o);
            barrel.setLootTable(table("minecraft:chests/village/village_plains_house"), 5L);
            h.assertTrue(!WorldChests.convert(level, barrel) && level.getBlockState(o).is(Blocks.BARREL) && barrel.getLootTable() != null, "a village's barrel stays a barrel with its table");
            // a double chest: two chests of ours, the right half a grade lower
            BlockPos left = o.offset(2, 0, 0), right = o.offset(3, 0, 0);
            var half = Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.NORTH);
            int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            level.setBlock(left, half.setValue(net.minecraft.world.level.block.ChestBlock.TYPE, net.minecraft.world.level.block.state.properties.ChestType.LEFT), quiet);
            level.setBlock(right, half.setValue(net.minecraft.world.level.block.ChestBlock.TYPE, net.minecraft.world.level.block.state.properties.ChestType.RIGHT), quiet);
            var leftChest = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(left);
            var rightChest = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(right);
            leftChest.setLootTable(dungeon, 11L);
            rightChest.setLootTable(dungeon, 12L);
            h.assertTrue(WorldChests.convert(level, rightChest) && WorldChests.convert(level, leftChest), "both halves of a pair convert");
            GradedChestBlockEntity l = Chests.at(level, left), r = Chests.at(level, right);
            h.assertTrue(l != null && r != null && r.grade() == Grade.WORN && !r.lifted && r.seed == 12L, "the right half stands a grade lower, never lucky: " + (r == null ? null : r.grade()));
            h.assertTrue(l.grade().level == WorldChests.lifted(2, left, level.getSeed(), l.rank) && l.lifted == l.grade().level > 2 && l.seed == 11L, "the left half is its table's grade, or a lucky one: " + l.grade());
            // under water it keeps its water
            BlockPos wet = o.offset(5, 0, 0);
            level.setBlock(wet, Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true), quiet);
            var wreck = (net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) level.getBlockEntity(wet);
            wreck.setLootTable(table("minecraft:chests/shipwreck_supply"), 13L);
            h.assertTrue(WorldChests.convert(level, wreck) && Chests.at(level, wet) != null && level.getBlockState(wet).getValue(GradedChestBlock.WATERLOGGED)
                    && level.getFluidState(wet).getType() == net.minecraft.world.level.material.Fluids.WATER, "a wreck's chest converts where it lies, water and all");
            // a mineshaft's cart becomes a chest on its rail, table and seed kept
            BlockPos rail = o.offset(7, 0, 0);
            level.setBlock(rail, Blocks.RAIL.defaultBlockState(), Block.UPDATE_CLIENTS);
            var cart = net.minecraft.world.entity.EntityTypes.CHEST_MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            cart.setContainerLootTable(table("minecraft:chests/abandoned_mineshaft"));
            cart.setContainerLootTableSeed(55L);
            cart.snapTo(rail.getX() + 0.5, rail.getY(), rail.getZ() + 0.5, 0, 0);
            level.addFreshEntity(cart);
            h.assertTrue(cart.getContainerLootTable() == null && cart.getPersistentData().getString(WorldChests.CART_TABLE).isPresent(), "the cart's table is taken off as it arrives, and written on it");
            WorldChests.carts(level.getServer());
            GradedChestBlockEntity shaft = Chests.at(level, rail);
            h.assertTrue(shaft != null && cart.isRemoved() && shaft.table.equals("minecraft:chests/abandoned_mineshaft") && shaft.seed == 55L
                    && shaft.grade().level == WorldChests.lifted(2, rail, level.getSeed(), shaft.rank), "the cart is a chest where it stood: " + (shaft == null ? null : shaft.grade()));
            h.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(o).inflate(12)).isEmpty(), "nothing spills in any of it");

            // a lucky chest pays more than its place's table: ours of the grade it was lifted to, on top
            ServerPlayer p = collector(h);
            level.setBlock(o.offset(0, 0, 3).below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(o.offset(0, 0, 3), LootApi.chest(3, Direction.NORTH), Block.UPDATE_CLIENTS);
            GradedChestBlockEntity lucky = Chests.at(level, o.offset(0, 0, 3));
            int plain = 0, more = 0;
            for (long seed = 1; seed <= 8; seed++) {
                lucky.setUp(Chests.WORLD, "minecraft:chests/village/village_mason", seed * 7919L, 0, "", "");
                lucky.lifted = false;
                plain += total(Chests.roll(p, lucky).items());
                lucky.lifted = true;
                more += total(Chests.roll(p, lucky).items());
            }
            h.assertTrue(more > plain + 8, "over eight chests a lucky one holds more: " + more + " to " + plain);

            // clearing away: a low chest, once everyone here has opened theirs; what is left falls out with a plain chest
            GradedChestBlockEntity low = chest(h, 2, 9, ""), great = chest(h, 3, 11, "");
            ServerPlayer q = player(h);
            h.assertTrue(!Chests.clearable(p, low.getBlockPos()), "not before they have opened it");
            Chests.use(p, low.getBlockPos());
            h.assertTrue(!Chests.clearable(p, low.getBlockPos()), "not while somebody here has not opened theirs");
            Chests.use(q, low.getBlockPos());
            h.assertTrue(Chests.clearable(p, low.getBlockPos()) && Chests.clearable(q, low.getBlockPos()), "when everyone has, anyone may");
            Chests.use(p, great.getBlockPos());
            Chests.use(q, great.getBlockPos());
            h.assertTrue(!Chests.clearable(p, great.getBlockPos()), "a Gilded chest never breaks");
            int inside = total(low.stash(p.getUUID()).items()) + total(low.stash(q.getUUID()).items()), fell = 0;
            Chests.cleared(level, low.getBlockPos());
            for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(low.getBlockPos()).inflate(3))) fell += item.getItem().getCount();
            h.assertTrue(inside > 0 && fell == inside + 1, "everything left in it falls out, and a plain chest: " + fell + " of " + inside);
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
