package dev.awaken.loot;

import dev.awaken.Awaken;
import dev.awaken.core.api.LootApi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * {@code /awaken loot census [chunks]} (SPEC §73.6): makes a square of land round a spot, a few chunks a tick, and counts
 * the chests in it by grade and by table, so placement can be tuned to numbers. With AWAKEN_LOOT_CENSUS=&lt;chunks&gt; in
 * its environment a dedicated dev server counts round the world's spawn into its log and stops, with no client.
 */
final class Census {
    /** How wide a strip a traveller sees chests in, and how fast they cover ground (blocks, blocks a second): the travel estimate's two numbers. */
    static final double STRIP = 96, SPEED = 6;
    private static final int PER_TICK = 2;
    private static final String ENV = System.getenv("AWAKEN_LOOT_CENSUS");
    private static @Nullable Census running;
    private static boolean envDone;

    private final ServerLevel level;
    private final int cx, cz, radius;
    private final Consumer<String> out;
    private final boolean halt;
    private int index;
    private final int[] grades = new int[6];
    private final Map<String, Integer> byTable = new TreeMap<>(), plain = new TreeMap<>();

    private Census(ServerLevel level, BlockPos centre, int radius, Consumer<String> out, boolean halt) {
        this.level = level;
        this.cx = centre.getX() >> 4;
        this.cz = centre.getZ() >> 4;
        this.radius = radius;
        this.out = out;
        this.halt = halt;
    }

    /** False when a count is already running. */
    static boolean start(ServerLevel level, BlockPos centre, int radius, Consumer<String> out) {
        if (running != null) return false;
        running = new Census(level, centre, radius, out, false);
        return true;
    }

    static void tick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        if (running == null && ENV != null && !envDone && server.isDedicatedServer() && dev.awaken.living.region.RegionService.mapIfReady(server) != null) {
            envDone = true;
            int r;
            try {
                r = Math.max(1, Math.min(48, Integer.parseInt(ENV.trim())));
            } catch (NumberFormatException bad) {
                r = 12;
            }
            ServerLevel overworld = server.overworld();
            running = new Census(overworld, overworld.getRespawnData().pos(), r, line -> Awaken.LOG.info("[loot] census {}", line), true);
        }
        Census c = running;
        if (c == null) return;
        int side = c.radius * 2 + 1;
        for (int i = 0; i < PER_TICK && c.index < side * side; i++, c.index++) c.count(c.cx - c.radius + c.index % side, c.cz - c.radius + c.index / side);
        if (c.index >= side * side) {
            running = null;
            for (String line : c.lines()) c.out.accept(line);
            if (c.halt) server.halt(false);
        }
    }

    static void reset() {
        running = null;
    }

    private void count(int x, int z) {
        LevelChunk chunk = level.getChunk(x, z);
        WorldChests.scan(level, chunk); // as a visit would find it
        for (BlockPos pos : chunk.getBlockEntitiesPos()) {
            BlockState s = chunk.getBlockState(pos);
            if (LootApi.isChest(s)) {
                grades[GradedChestBlock.grade(s).level]++;
                GradedChestBlockEntity c = Chests.at(level, pos);
                byTable.merge(c == null || c.table.isEmpty() ? "(built in)" : c.table, 1, Integer::sum);
                continue;
            }
            BlockEntity be = chunk.getBlockEntity(pos);
            if (be instanceof RandomizableContainerBlockEntity rc && rc.getLootTable() != null) plain.merge(rc.getLootTable().identifier().toString(), 1, Integer::sum);
        }
    }

    private List<String> lines() {
        int side = radius * 2 + 1;
        double km2 = side * side * 256 / 1_000_000.0;
        List<String> out = new ArrayList<>();
        out.add(String.format(Locale.ROOT, "%d chunks (%.2f km2) round %d %d in %s", side * side, km2, cx * 16 + 8, cz * 16 + 8, level.dimension().identifier()));
        StringBuilder g = new StringBuilder("graded chests:");
        for (Grade grade : Grade.values()) g.append(String.format(Locale.ROOT, " %s %d (%.1f a km2)", grade.id, grades[grade.level], grades[grade.level] / km2));
        out.add(g.toString());
        out.add("travel at " + (int) SPEED + " blocks a second, seeing " + (int) STRIP + " blocks across: a gilded or better " + every(grades[3] + grades[4] + grades[5], km2)
                + ", a horned or better " + every(grades[4] + grades[5], km2) + ", a crowned " + every(grades[5], km2));
        out.add("graded, by table: " + byTable);
        out.add("left as plain chests, by table: " + plain);
        return out;
    }

    /** "every 31 minutes": how long between chests of a kind for a traveller, from how many stand in the counted land. */
    private static String every(int n, double km2) {
        if (n == 0) return "never in this land";
        double perMinute = n / km2 * (STRIP / 1000.0) * (SPEED * 60 / 1000.0);
        return String.format(Locale.ROOT, "every %.0f minutes", 1 / perMinute);
    }
}
