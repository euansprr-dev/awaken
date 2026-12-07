package dev.awaken.loot;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.awaken.Awaken;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.api.CoreApi;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import org.jspecify.annotations.Nullable;

import java.io.Reader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Vanilla's and the other mods' chest tables, graded (SPEC §73.8). The list is data
 * ({@code data/awaken/loot/pack_tables.json}, made by {@code tools/loot/pack_tables.py} from what each table really pays):
 * a grade for every chest table, and for a few a treatment. A table we <i>mend</i> (still in 1.21's grammar, so 26.3
 * rolls it as single plain items) or <i>temper</i> (it hands out diamond gear by the armful) pays our table of its grade
 * and theme instead. Any listed chest can carry one thing of ours on top, the stowaway. A chest whose table is Gilded or
 * better takes our look when its land loads ({@link WorldChests}).
 */
final class PackTables {
    private PackTables() {}

    static final Identifier FILE = Awaken.id("loot/pack_tables.json");
    static final String KEEP = "keep", MEND = "mend", TEMPER = "temper";
    /** A Fitting stows away in this many chests of a hundred, by grade: 2 in a Worn one up to 15 in a Horned. */
    static final int[] STOWAWAY_FITTING = {2, 5, 10, 15, 15};
    /** Essence does in this many. */
    static final int[] STOWAWAY_ESSENCE = {40, 50, 60, 70, 70};

    /**
     * One table: its grade, its treatment, the theme of the table of ours that pays in its place, whether it is rolled
     * by something that is not a chest (a vault: mended, never given a stowaway or a prize), and whether a pack mod put it
     * in Minecraft's own namespace (so it is only there when that mod is).
     */
    record Entry(int grade, String treat, String theme, boolean loose, boolean pack) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(1, 5).fieldOf("grade").forGetter(Entry::grade),
                Codec.STRING.optionalFieldOf("treat", KEEP).forGetter(Entry::treat),
                Codec.STRING.optionalFieldOf("theme", "land").forGetter(Entry::theme),
                Codec.BOOL.optionalFieldOf("loose", false).forGetter(Entry::loose),
                Codec.BOOL.optionalFieldOf("pack", false).forGetter(Entry::pack)).apply(i, Entry::new));

        /** Pays a table of ours in place of its own. */
        boolean ours() {
            return treat.equals(MEND) || treat.equals(TEMPER);
        }
    }

    record File(int schemaVersion, Map<String, Entry> tables) {
        static final Codec<File> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("schemaVersion").forGetter(File::schemaVersion),
                Codec.unboundedMap(Codec.STRING, Entry.CODEC).fieldOf("tables").forGetter(File::tables)).apply(i, File::new));
    }

    private static final Set<String> THEMES = Set.of("land", "nether", "sea");
    private static final Entry NONE = new Entry(1, KEEP, "land", true, false), WORN = new Entry(1, KEEP, "land", false, false);
    private static final WorldChests.Rule[] PROMOTED = {WorldChests.Rule.of(3), WorldChests.Rule.of(4), WorldChests.Rule.of(5)};

    private static volatile Map<Identifier, Entry> tables = Map.of();
    /** What a table that is not listed turned out to be: a chest's own (Worn) or not. Loot rolls on the server thread. */
    private static final Map<Identifier, Entry> GUESSED = new HashMap<>();
    /** Above zero while a graded chest rolls a table for its own share: it adds its own essence and prize. */
    private static int quiet;
    /** Goes up each time the list is read again or changed: how a kept copy of {@link #claimed} is known to be stale. */
    private static volatile int version;

    static boolean on() {
        try {
            return AwakenConfig.LOOT_PACK_TABLES.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    static Map<Identifier, Entry> all() {
        return tables;
    }

    static @Nullable Entry of(Identifier table) {
        return tables.get(table);
    }

    /** The grade of a listed table, 0 for one that is not. */
    static int gradeOf(Identifier table) {
        Entry e = tables.get(table);
        return e == null ? 0 : e.grade();
    }

    /** What an unopened chest with this table of another mod becomes: a graded chest for a rich one, null for the rest. */
    static WorldChests.@Nullable Rule promoted(Identifier table) {
        Entry e = tables.get(table);
        return e == null || e.grade() < 3 || e.loose() || !on() ? null : PROMOTED[e.grade() - 3];
    }

    private static final WorldChests.Rule[] ANY = {WorldChests.Rule.of(1), WorldChests.Rule.of(2), WorldChests.Rule.of(3), WorldChests.Rule.of(4), WorldChests.Rule.of(4)};

    /**
     * With every chest ours (SPEC §73.10): what an unopened chest with this table becomes. A listed table makes a chest
     * of its grade (never Crowned: that is ours alone); one nobody listed makes a Worn chest when it is plainly a chest's
     * own, which only a level can tell. Null for a table that is not a chest's.
     */
    static WorldChests.@Nullable Rule any(Identifier table, @Nullable ServerLevel level) {
        if (!on()) return null;
        Entry e = tables.get(table);
        if (e == null && level != null) e = seen(table, level);
        return e == null || e.loose() ? null : ANY[e.grade() - 1];
    }

    /**
     * Every table of vanilla's and the other mods' whose unopened chest takes our look, for whoever else gives chests to
     * each player (Lootr) to leave alone. With every chest ours: the listed ones, and each one nobody listed that is
     * plainly a chest's own (read as {@link #seen} reads it, from every table the server holds). Else the listed Gilded
     * and better. Our own tables are not in it: they are every table of mod id {@code awaken}.
     */
    static Set<Identifier> claimed(MinecraftServer server) {
        Set<Identifier> out = new HashSet<>();
        if (!on()) return out;
        boolean every = WorldChests.every();
        Map<Identifier, Entry> listed = tables;
        listed.forEach((id, e) -> {
            if ((every || e.grade() >= 3) && !e.loose()) out.add(id);
        });
        if (every) server.reloadableRegistries().lookup().lookup(Registries.LOOT_TABLE).ifPresent(all -> all.listElements().forEach(t -> {
            Identifier id = t.key().identifier();
            if (!listed.containsKey(id) && !id.getNamespace().equals(Awaken.MODID) && chestName(id) && t.value().getParamSet() == LootContextParamSets.CHEST) out.add(id);
        }));
        return out;
    }

    /** Changes whenever {@link #claimed} may answer differently: the list was read again (with every data reload), or a switch was turned. */
    static int stamp() {
        return version << 2 | (WorldChests.every() ? 2 : 0) | (on() ? 1 : 0);
    }

    /** Our table that pays in place of a mended or tempered one. */
    static Identifier ours(Entry e) {
        return graded(e.grade(), e.theme());
    }

    /** Our graded table of a grade and a theme ("land", "nether", "sea"; anything else is the land's). */
    static Identifier graded(int grade, String theme) {
        return Awaken.id("graded/" + Math.max(1, Math.min(5, grade)) + "_" + (THEMES.contains(theme) ? theme : "land"));
    }

    /** The theme a table's chest pays in: the list's for a listed table, else by where it stands. */
    static String themeOf(Identifier table, ServerLevel level) {
        Entry e = tables.get(table);
        if (e != null) return e.theme();
        return level.dimension() == net.minecraft.world.level.Level.NETHER ? "nether" : "land";
    }

    /** The table a graded chest rolls for a chest that held this one: ours where we mend or temper, else its own. */
    static Identifier paying(Identifier table) {
        Entry e = on() ? tables.get(table) : null;
        return e != null && e.ours() ? ours(e) : table;
    }

    /** A graded chest rolls a table for its own share: nothing is added to it here. */
    static <T> T quietly(java.util.function.Supplier<T> roll) {
        quiet++;
        try {
            return roll.get();
        } finally {
            quiet--;
        }
    }

    // ---- the list ---------------------------------------------------------------------------------------------------------

    static void addReload(AddServerReloadListenersEvent e) {
        e.addListener(Awaken.id("loot_pack_tables"), (ResourceManagerReloadListener) PackTables::load);
    }

    /** Every pack's copy of the file, the lowest first: a data pack on top can grade a table again or add its own. */
    static void load(ResourceManager manager) {
        Map<Identifier, Entry> out = new HashMap<>();
        for (Resource res : manager.getResourceStack(FILE)) {
            try (Reader r = res.openAsReader()) {
                File f = File.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(r)).getOrThrow();
                if (f.schemaVersion() != 1) {
                    Awaken.LOG.warn("[loot] {} in {} has schema {}: skipped", FILE, res.sourcePackId(), f.schemaVersion());
                    continue;
                }
                f.tables().forEach((k, v) -> {
                    Identifier id = Identifier.tryParse(k);
                    if (id != null && !id.getNamespace().equals(Awaken.MODID)) out.put(id, v);
                });
            } catch (Exception ex) {
                Awaken.LOG.warn("[loot] {} in {} could not be read: {}", FILE, res.sourcePackId(), ex.toString());
            }
        }
        tables = Map.copyOf(out);
        GUESSED.clear();
        version++;
        Awaken.LOG.info("AWAKEN graded {} chest tables of vanilla and the pack", out.size());
    }

    /** For a test: one table's entry set or (null) taken out, and what stood there before. */
    static @Nullable Entry put(Identifier table, @Nullable Entry e) {
        Map<Identifier, Entry> next = new HashMap<>(tables);
        Entry before = e == null ? next.remove(table) : next.put(table, e);
        tables = Map.copyOf(next);
        version++;
        return before;
    }

    // ---- what a roll of another's table becomes ---------------------------------------------------------------------------

    /** The listed entry; for a table nobody listed, Worn when it is plainly a chest's own, else null. */
    private static @Nullable Entry seen(Identifier id, ServerLevel level) {
        Entry e = tables.get(id);
        if (e != null) return e;
        Entry g = GUESSED.get(id);
        if (g == null) {
            g = guess(id, level);
            GUESSED.put(id, g);
        }
        return g == NONE ? null : g;
    }

    private static Entry guess(Identifier id, ServerLevel level) {
        if (!chestName(id)) return NONE;
        LootTable t = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
        return t.getParamSet() == LootContextParamSets.CHEST ? WORN : NONE;
    }

    /** Whether a table nobody listed is named as a chest's own: a vault's reward and a pool are not, whatever they roll as. */
    private static boolean chestName(Identifier id) {
        String path = id.getPath();
        return path.contains("chest") && !path.contains("/reward") && !path.contains("/vault") && !path.contains("/pools/");
    }

    /**
     * The loot modifier's work, after any table has rolled ({@link PackLoot}). Our own tables and anything that is not a
     * chest's pass through. A mended or tempered table's loot is ours of its grade; where the chest could not take our
     * look (a double chest, one under water) and somebody opens it, the grade's prize is in it too. Then the stowaway.
     */
    @SuppressWarnings("deprecation") // the raw roll: this is already inside the modifiers' turn
    static ObjectArrayList<ItemStack> apply(ObjectArrayList<ItemStack> loot, LootContext ctx) {
        Identifier id = ctx.getQueriedLootTableId();
        if (quiet > 0 || id.getNamespace().equals(Awaken.MODID) || !on()) return loot;
        ServerLevel level = ctx.getLevel();
        Entry e = seen(id, level);
        if (e == null) return loot;
        RandomSource r = ctx.getRandom();
        boolean prize = false;
        if (e.ours()) {
            LootTable table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, ours(e)));
            if (table != LootTable.EMPTY) {
                loot.clear();
                table.getRandomItemsRaw(ctx, LootTable.createStackSplitter(level, loot::add));
            }
            if (!e.loose() && e.grade() >= 3 && ctx.getOptional(LootContextParams.THIS_ENTITY) instanceof ServerPlayer p) {
                Vec3 origin = ctx.getOptional(LootContextParams.ORIGIN);
                BlockPos pos = origin == null ? p.blockPosition() : BlockPos.containing(origin);
                // the two halves of a double chest each roll: the prize is in the left one
                BlockState state = level.isLoaded(pos) ? level.getBlockState(pos) : null;
                if (state == null || !state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) != ChestType.RIGHT) {
                    // into a plain container anyone can empty: never an Heirloom, which is found by one player in a chest's own moment
                    List<ItemStack> prizes = Prizes.roll(p, Grade.of(e.grade()), Prizes.RANKS[WorldChests.rankAt(level, pos)], "", r, false);
                    loot.addAll(prizes);
                    prize = !prizes.isEmpty();
                }
            }
        }
        if (!e.loose()) stowaway(loot, e.grade(), prize, r);
        return loot;
    }

    /** One thing of ours on top of a chest's own: essence often, now and then a Fitting (never beside a prize). */
    static void stowaway(List<ItemStack> loot, int grade, boolean prize, RandomSource r) {
        int g = Math.max(1, Math.min(5, grade)) - 1;
        if (r.nextInt(100) < STOWAWAY_ESSENCE[g]) loot.add(new ItemStack(CoreApi.ESSENCE_SHARD.get(), 1 + g + r.nextInt(2)));
        if (!prize && Prizes.fittings() && r.nextInt(100) < STOWAWAY_FITTING[g]) {
            ItemStack fitting = Prizes.fitting(r);
            if (!fitting.isEmpty()) loot.add(fitting);
        }
    }
}
