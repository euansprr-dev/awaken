package dev.awaken.variety;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.awaken.Awaken;
import dev.awaken.core.api.Ready;
import dev.awaken.variety.api.Variety;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Other mods' places told apart the way a person would (SPEC §14.2): several hundred structures, some forty kinds
 * ({@code awaken:variety/kinds.json}, written by {@code tools/terrain/variety.py}). Worked out once as a server starts.
 */
public final class Kinds {
    private Kinds() {}

    /** Read from our own jar: the Journal lists the kinds on a client that never sees the server's data packs. */
    private static final String FILE = "/datapacks/variety/data/awaken/variety/kinds.json";

    /** A kind of place: its name as a person would say it, what the find says, its item on the Journal's wall, and the structures that are one. */
    public record Kind(String id, String name, String found, Identifier icon, List<String> places) {
        /** The player's counter for having found one. */
        public String counter() {
            return "awaken:discovered/place/" + id;
        }
    }

    /** No kind of place, but somebody else's all the same (a lamp post, a log pile). */
    static final Kind PLAIN = new Kind("", "", "", Identifier.withDefaultNamespace("air"), List.of());

    private record Table(List<String> plain, List<Kind> kinds) {}

    private static @Nullable Table table;

    private static Map<Structure, Kind> of = Map.of();

    private static Table table() {
        if (table != null) return table;
        try (var in = Kinds.class.getResourceAsStream(FILE)) {
            JsonObject o = JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)).getAsJsonObject();
            List<Kind> kinds = new ArrayList<>();
            for (var e : o.getAsJsonArray("kinds")) {
                JsonObject k = e.getAsJsonObject();
                kinds.add(new Kind(k.get("id").getAsString(), k.get("name").getAsString(), k.get("found").getAsString(),
                        Identifier.parse(k.get("icon").getAsString()), strings(k.getAsJsonArray("places"))));
            }
            table = new Table(strings(o.getAsJsonArray("plain")), List.copyOf(kinds));
        } catch (IOException | RuntimeException e) {
            Awaken.LOG.error("[variety] {} can't be read: no kinds of place", FILE, e);
            table = new Table(List.of(), List.of());
        }
        return table;
    }

    /** Every kind, in the table's order. */
    public static List<Kind> all() {
        return table().kinds();
    }

    static void read(MinecraftServer server) {
        Map<Structure, Kind> out = new IdentityHashMap<>();
        for (Holder.Reference<Structure> s : server.registryAccess().lookupOrThrow(Registries.STRUCTURE).listElements().toList()) {
            Identifier id = s.key().identifier();
            if (Variety.foreign(id)) out.put(s.value(), kind(id.toString()));
        }
        of = out;
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>(a.size());
        a.forEach(e -> out.add(e.getAsString()));
        return List.copyOf(out);
    }

    /** The kind of place a structure ("mvs:oak_well") is. */
    static Kind kind(String structure) {
        if (!Places.matches(table().plain(), structure)) for (Kind k : all()) if (Places.matches(k.places(), structure)) return k;
        return PLAIN;
    }

    static void clear() {
        of = Map.of();
    }

    static boolean any() {
        return !of.isEmpty();
    }

    /** Whether a place of another mod's reaches a spot's chunk but the chunk it starts in isn't here yet, so {@link #at} can't say. */
    static boolean unsure(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = of.isEmpty() ? null : Ready.chunkAt(level, pos.getX(), pos.getZ());
        if (chunk == null) return !of.isEmpty();
        for (Map.Entry<Structure, LongSet> e : chunk.getAllReferences().entrySet())
            if (of.containsKey(e.getKey())) for (long ref : e.getValue()) if (Ready.chunk(level, ChunkPos.getX(ref), ChunkPos.getZ(ref)) == null) return true;
        return false;
    }

    /**
     * What kind of other mods' place a spot lies in or within {@code reach} of ({@link #PLAIN} for one with no kind), or
     * null for none. Looks at the structure references of the one chunk it lies in (a map lookup; most chunks hold none) and
     * loads nothing.
     */
    static @Nullable Kind at(ServerLevel level, BlockPos pos, int reach) {
        LevelChunk chunk = of.isEmpty() ? null : Ready.chunkAt(level, pos.getX(), pos.getZ());
        if (chunk == null) return null;
        Kind found = null;
        for (Map.Entry<Structure, LongSet> e : chunk.getAllReferences().entrySet()) {
            Kind k = of.get(e.getKey());
            if (k == null) continue;
            for (long ref : e.getValue()) {
                LevelChunk home = Ready.chunk(level, ChunkPos.getX(ref), ChunkPos.getZ(ref));
                StructureStart s = home == null ? null : home.getStartForStructure(e.getKey());
                if (s == null || !s.isValid() || !s.getBoundingBox().inflatedBy(reach).isInside(pos)) continue;
                if (k != PLAIN) return k;
                found = k;
            }
        }
        return found;
    }
}
