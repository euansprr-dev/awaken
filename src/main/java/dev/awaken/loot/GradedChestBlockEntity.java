package dev.awaken.loot;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a graded chest keeps (SPEC §73.4): where its contents come from, and each player's own share once they have
 * opened it. Nothing here is sent to clients; a player's view of a chest goes by payload ({@link LootNet}). Never ticks.
 */
public final class GradedChestBlockEntity extends BlockEntity {
    public static final int SCHEMA = 1;

    /**
     * One player's share: the stacks (a taken one is empty), which of them is the prize, and whether they have opened
     * the chest. A share that is not opened yet is owed: a Lord's hoard holds it for them from the moment the Lord falls.
     * {@code inner}: the chest's inner prize has been given to them (a climb cache's, SPEC §73.6).
     */
    public record Stash(List<ItemStack> items, int prize, boolean opened, boolean inner) {
        static final Codec<Stash> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.OPTIONAL_CODEC.listOf().fieldOf("items").forGetter(Stash::items),
                Codec.INT.optionalFieldOf("prize", -1).forGetter(Stash::prize),
                Codec.BOOL.optionalFieldOf("opened", true).forGetter(Stash::opened),
                Codec.BOOL.optionalFieldOf("inner", false).forGetter(Stash::inner)).apply(i, Stash::new));

        public Stash(List<ItemStack> items, int prize, boolean opened) {
            this(items, prize, opened, false);
        }

        public int left() {
            int n = 0;
            for (ItemStack s : items) if (!s.isEmpty()) n++;
            return n;
        }
    }

    /**
     * Saved whole. {@code source} names who fills it ("gate", "world", "hoard"), {@code table} a loot table for the
     * world's chests, {@code rank} the place's rank (0 E to 5 S), {@code theme} the place's theme or style hint, and
     * {@code deed} what must be done before a great chest opens ("" for none). {@code keyed}: the players the Old King's
     * Key opened it for, whatever its deed (SPEC §73.9). {@code lifted}: a lucky chest, a grade or two better than its
     * place's table, which pays our table of its grade on top (SPEC §73.10).
     */
    record Saved(int schemaVersion, String source, String table, long seed, int rank, String theme, String deed, boolean deedDone, Map<String, Stash> stashes,
                 List<String> keyed, boolean lifted) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("schemaVersion", SCHEMA).forGetter(Saved::schemaVersion),
                Codec.STRING.optionalFieldOf("source", "world").forGetter(Saved::source),
                Codec.STRING.optionalFieldOf("table", "").forGetter(Saved::table),
                Codec.LONG.optionalFieldOf("seed", 0L).forGetter(Saved::seed),
                Codec.INT.optionalFieldOf("rank", 0).forGetter(Saved::rank),
                Codec.STRING.optionalFieldOf("theme", "").forGetter(Saved::theme),
                Codec.STRING.optionalFieldOf("deed", "").forGetter(Saved::deed),
                Codec.BOOL.optionalFieldOf("deedDone", false).forGetter(Saved::deedDone),
                Codec.unboundedMap(Codec.STRING, Stash.CODEC).optionalFieldOf("stashes", Map.of()).forGetter(Saved::stashes),
                Codec.STRING.listOf().optionalFieldOf("keyed", List.of()).forGetter(Saved::keyed),
                Codec.BOOL.optionalFieldOf("lifted", false).forGetter(Saved::lifted)).apply(i, Saved::new));
    }

    String source = "";
    String table = "";
    long seed;
    int rank;
    String theme = "";
    String deed = "";
    boolean deedDone;
    boolean lifted;
    private final Map<UUID, Stash> stashes = new HashMap<>();
    private final java.util.Set<UUID> keyed = new java.util.HashSet<>();

    public GradedChestBlockEntity(BlockPos pos, BlockState state) {
        super(LootContent.CHEST_BE.get(), pos, state);
    }

    public Grade grade() {
        return GradedChestBlock.grade(getBlockState());
    }

    /** Set once by whoever places it; a chest nobody set up fills as a gate's or the world's by where it stands. */
    public void setUp(String source, String table, long seed, int rank, String theme, String deed) {
        this.source = source;
        this.table = table;
        this.seed = seed;
        this.rank = rank;
        this.theme = theme;
        this.deed = deed;
        setChanged();
    }

    public @Nullable Stash stash(UUID player) {
        return stashes.get(player);
    }

    void put(UUID player, Stash stash) {
        stashes.put(player, stash);
        setChanged();
    }

    /** The Old King's Key turned in it for this player: no deed seals it to them again. */
    void key(UUID player) {
        if (keyed.add(player)) setChanged();
    }

    boolean keyed(UUID player) {
        return keyed.contains(player);
    }

    /** Every share, for a chest that is being cleared away. */
    java.util.Collection<Stash> stashes() {
        return stashes.values();
    }

    /** Everyone who has opened it, for the label's "Mira has opened hers". */
    java.util.Set<UUID> openers() {
        return stashes.keySet();
    }

    /** The seed a chest nobody set up rolls from: its place, so it is the same on every visit. */
    long seedOr() {
        return seed != 0 ? seed : worldPosition.asLong() * 0x9E3779B97F4A7C15L + 0x51ED;
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        Map<String, Stash> m = new HashMap<>();
        stashes.forEach((k, v) -> m.put(k.toString(), new Stash(new ArrayList<>(v.items()), v.prize(), v.opened(), v.inner())));
        List<String> k = new ArrayList<>(keyed.size());
        for (UUID id : keyed) k.add(id.toString());
        out.store("loot", Saved.CODEC, new Saved(SCHEMA, source, table, seed, rank, theme, deed, deedDone, m, k, lifted));
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        stashes.clear();
        keyed.clear();
        in.read("loot", Saved.CODEC).ifPresent(s -> {
            source = s.source();
            table = s.table();
            seed = s.seed();
            rank = s.rank();
            theme = s.theme();
            deed = s.deed();
            deedDone = s.deedDone();
            lifted = s.lifted();
            for (String id : s.keyed()) {
                try {
                    keyed.add(UUID.fromString(id));
                } catch (IllegalArgumentException ignored) {
                    // not a player's id: dropped
                }
            }
            s.stashes().forEach((k, v) -> {
                try {
                    stashes.put(UUID.fromString(k), new Stash(new ArrayList<>(v.items()), v.prize(), v.opened(), v.inner()));
                } catch (IllegalArgumentException ignored) {
                    // a key that is no player's id: dropped
                }
            });
        });
    }
}
