package dev.awaken.loot;

import dev.awaken.Awaken;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.api.ArmsApi;
import dev.awaken.core.api.CoreApi;
import dev.awaken.core.api.EnchantApi;
import dev.awaken.core.api.PowerCoreHooks;
import dev.awaken.progression.Rank;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * What a chest's prize is (SPEC §73.5). Worn has none; Banded now and then a Fitting; Gilded always one; Horned always
 * one of the better table; Crowned two. Everything is drawn from the one {@code RandomSource} the chest hands over, so a
 * player's prize is the same however often it is asked before they open.
 */
final class Prizes {
    private Prizes() {}

    static final String[] RANKS = {"E", "D", "C", "B", "A", "S"};
    /** Banded: a Fitting this often. */
    static final double BANDED_FITTING = 0.08;
    /** Gilded, in percent: a Fitting, a page, a weapon with one Mark; the rest is a module or a relic. */
    static final int[] GILDED = {45, 20, 20};
    /** Horned, in percent: a weapon with two Marks, two Fittings, a page, a Power Core; the rest is an Heirloom. */
    static final int[] HORNED = {35, 25, 15, 15};
    /** The old relics a chest can hold (the left chests' six), and from rank C the Frame's modules beside them. */
    static final String[] RELICS = {"shepherds_lantern", "lumen_tonic", "wrens_hook", "caravan_writ", "herdcaller_horn", "pells_spurs"};

    static List<ItemStack> roll(ServerPlayer p, Grade g, String rank, String theme, RandomSource r) {
        return roll(p, g, rank, theme, r, true);
    }

    /** {@code heirlooms} false: for a prize that is handed over or laid in a plain container, where an Heirloom's place pays its weapon. */
    static List<ItemStack> roll(ServerPlayer p, Grade g, String rank, String theme, RandomSource r, boolean heirlooms) {
        List<ItemStack> out = new ArrayList<>(3);
        switch (g) {
            case WORN -> { }
            case BANDED -> {
                if (r.nextDouble() < BANDED_FITTING && fittings()) out.add(fitting(r));
            }
            case GILDED -> out.add(gilded(p, rank, theme, r));
            case HORNED -> out.addAll(horned(p, rank, theme, r, heirlooms, out));
            case CROWNED -> {
                out.add(heirloom(p, rank, theme, r, heirlooms, out));
                // the prize beside it is never a second Heirloom: one to a chest, so each has its own moment
                out.addAll(horned(p, rank, theme, r, false, out));
            }
        }
        out.removeIf(ItemStack::isEmpty);
        return out;
    }

    private static ItemStack gilded(ServerPlayer p, String rank, String theme, RandomSource r) {
        int x = r.nextInt(100);
        if (x < GILDED[0]) return fittings() ? fitting(r) : page(p, r);
        if (x < GILDED[0] + GILDED[1]) return page(p, r);
        if (x < GILDED[0] + GILDED[1] + GILDED[2]) return weapon(p, rank, theme, 1, r);
        return keepsake(rank, r);
    }

    private static List<ItemStack> horned(ServerPlayer p, String rank, String theme, RandomSource r, boolean heirlooms, List<ItemStack> beside) {
        int x = r.nextInt(100);
        if (x < HORNED[0]) return List.of(weapon(p, rank, theme, 2, r));
        if (x < HORNED[0] + HORNED[1]) return fittings() ? List.of(fitting(r), fitting(r)) : List.of(weapon(p, rank, theme, 2, r));
        if (x < HORNED[0] + HORNED[1] + HORNED[2]) return List.of(page(p, r));
        if (x < HORNED[0] + HORNED[1] + HORNED[2] + HORNED[3]) {
            ItemStack core = PowerCoreHooks.roll(rank(rank), r);
            return List.of(core.isEmpty() ? weapon(p, rank, theme, 2, r) : core);
        }
        return List.of(heirloom(p, rank, theme, r, heirlooms, beside));
    }

    /**
     * An Heirloom this player lacks (SPEC §73.9), never one that already lies {@code beside} it in the same chest; once
     * every one is owned, and wherever none may be given, a weapon with two Marks.
     */
    static ItemStack heirloom(ServerPlayer p, String rank, String theme, RandomSource r, boolean allowed, List<ItemStack> beside) {
        if (allowed) {
            List<Heirloom> not = new ArrayList<>(1);
            for (ItemStack s : beside) {
                Heirloom h = HeirloomItem.in(s);
                if (h != null) not.add(h);
            }
            ItemStack h = Heirlooms.lacking(p, r, not);
            if (!h.isEmpty()) return h;
        }
        return weapon(p, rank, theme, 2, r);
    }

    /** A chest never holds two Heirlooms (its own prize and an inner seal's could each be one): a second one's place pays its weapon. */
    static void distinct(ServerPlayer p, List<ItemStack> prizes, String rank, String theme, RandomSource r) {
        boolean one = false;
        for (int i = 0; i < prizes.size(); i++) {
            if (HeirloomItem.in(prizes.get(i)) == null) continue;
            if (one) prizes.set(i, weapon(p, rank, theme, 2, r));
            one = true;
        }
    }

    static boolean fittings() {
        try {
            return AwakenConfig.LOOT_FITTINGS.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    static ItemStack fitting(RandomSource r) {
        List<String> ids = ArmsApi.markIds();
        if (ids.isEmpty()) return ItemStack.EMPTY;
        return FittingItem.of(ids.get(r.nextInt(ids.size())));
    }

    private static ItemStack page(ServerPlayer p, RandomSource r) {
        ItemStack page = EnchantApi.foundPage(p, r.nextLong(), "Found in a chest");
        return page.isEmpty() ? new ItemStack(coreShard(), 2) : page;
    }

    private static ItemStack weapon(ServerPlayer p, String rank, String theme, int marks, RandomSource r) {
        ItemStack w = ArmsApi.marked(rank, theme, marks, r);
        return w.isEmpty() ? page(p, r) : w;
    }

    /** A module or a relic: one of the six old relics, and from rank C as often one of the Frame's modules. */
    private static ItemStack keepsake(String rank, RandomSource r) {
        List<Item> pool = new ArrayList<>();
        for (String id : RELICS) {
            Item it = item(id);
            if (it != Items.AIR) pool.add(it);
        }
        if (rank(rank).ordinal() >= 2 && r.nextBoolean()) {
            List<Item> modules = new ArrayList<>();
            for (Identifier id : BuiltInRegistries.ITEM.keySet()) {
                if (id.getNamespace().equals(Awaken.MODID) && id.getPath().startsWith("frame_module_")) modules.add(BuiltInRegistries.ITEM.getValue(id));
            }
            modules.sort(java.util.Comparator.comparing(i -> BuiltInRegistries.ITEM.getKey(i).getPath())); // the registry's order is not ours to lean on
            if (!modules.isEmpty()) pool = modules;
        }
        return pool.isEmpty() ? new ItemStack(coreShard(), 2) : new ItemStack(pool.get(r.nextInt(pool.size())));
    }

    /** A few blocks of the old world's stone or bronze lie in a low chest this often, Worn and Banded: something to build with (SPEC §73.10). */
    static final double[] OLDEN = {0.15, 0.30};

    private static ItemStack olden(RandomSource r, int grade) {
        Item it = item(r.nextInt(3) == 0 ? "olden_bronze" : "olden_stone");
        return it == Items.AIR ? new ItemStack(CoreApi.ESSENCE_SHARD.get()) : new ItemStack(it, 2 + grade * 2 + r.nextInt(4));
    }

    /** What a chest of ours out in the world holds beyond its table, by grade: essence, and from Gilded a Core Shard's chance. */
    static List<ItemStack> worldStacks(Grade g, int rank, RandomSource r) {
        List<ItemStack> out = new ArrayList<>(3);
        switch (g) {
            case WORN -> {
                out.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 1 + r.nextInt(2))); // never an empty chest
                if (r.nextDouble() < OLDEN[0]) out.add(olden(r, 1));
            }
            case BANDED -> {
                out.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 2 + r.nextInt(3) + rank));
                if (r.nextDouble() < OLDEN[1]) out.add(olden(r, 2));
            }
            case GILDED -> {
                out.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 4 + r.nextInt(5) + rank));
                if (r.nextDouble() < 0.35) out.add(new ItemStack(coreShard()));
            }
            case HORNED -> {
                out.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 8 + r.nextInt(7) + rank * 2));
                out.add(new ItemStack(coreShard(), 1 + r.nextInt(2)));
            }
            case CROWNED -> {
                out.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 14 + r.nextInt(7) + rank * 2));
                out.add(new ItemStack(coreShard(), 2 + r.nextInt(2)));
            }
        }
        return out;
    }

    static Rank rank(String label) {
        for (Rank r : Rank.values()) if (r.label.equals(label)) return r;
        return Rank.E;
    }

    static Item coreShard() {
        Item it = item("core_shard");
        return it == Items.AIR ? CoreApi.ESSENCE_SHARD.get() : it;
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Awaken.id(path));
    }
}
