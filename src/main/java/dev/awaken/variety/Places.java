package dev.awaken.variety;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.awaken.Awaken;
import dev.awaken.variety.api.Variety;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Where other mods' places stand (SPEC §14.2). Each of their sets is made as rare as {@code awaken:variety/places.json}
 * says ({@code tools/terrain/variety.py}: how many a square kilometre holds at most, by set or by mod), and every one of
 * them keeps clear of our ground ({@link KeepClear}). Done once, as a server is about to start and before its levels are
 * made, on the registries that world loaded, so nothing is left behind for the next world.
 */
public final class Places {
    private Places() {}

    static final Identifier FILE = Awaken.id("variety/places.json");

    static void apply(MinecraftServer server) {
        Map<String, Double> caps = read(server);
        KeepClear land = new KeepClear(false), deep = new KeepClear(true);
        int thinned = 0, clear = 0;
        for (Holder.Reference<StructureSet> set : server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).listElements().toList()) {
            if (!Variety.foreign(set) || !(set.value().placement() instanceof AbstractSpreadingStructurePlacement p) || KeepClear.on(p)) continue;
            Double cap = cap(caps, set.key().identifier());
            if (cap != null && p instanceof RandomSpreadStructurePlacement spread) {
                float f = thinned(p.frequency, spread.spacing(), cap);
                if (f < p.frequency) thinned++;
                p.frequency = f;
            }
            (under(set.value()) ? deep : land).lay(p);
            clear++;
        }
        if (clear > 0) Awaken.LOG.info("[variety] {} sets of places from other mods: {} made rarer, all clear of ours", clear, thinned);
    }

    /** A set's own number, else its mod's, else null: as the mod has it. */
    static @Nullable Double cap(Map<String, Double> caps, Identifier set) {
        Double own = caps.get(set.toString());
        return own != null ? own : caps.get(set.getNamespace());
    }

    /** The frequency that leaves at most {@code cap} tries a square kilometre, never more than the mod's own. */
    static float thinned(float frequency, int spacing, double cap) {
        double side = spacing * 16 / 1000.0, base = frequency / (side * side);
        return base <= cap ? frequency : (float) (frequency * cap / base);
    }

    /**
     * The steps of what lies under the ground. The raw one is how Alex's Caves hollows its cave lands out, with a start every
     * two to six chunks: asked about our monuments and roads they took the full look all the time, and were left solid under them.
     */
    private static final Set<GenerationStep.Decoration> UNDER = EnumSet.of(GenerationStep.Decoration.RAW_GENERATION,
            GenerationStep.Decoration.UNDERGROUND_STRUCTURES, GenerationStep.Decoration.UNDERGROUND_DECORATION, GenerationStep.Decoration.STRONGHOLDS);

    /** Whether all a set's structures lie under the ground. */
    private static boolean under(StructureSet set) {
        for (var e : set.structures()) if (!UNDER.contains(e.structure().value().step())) return false;
        return !set.structures().isEmpty();
    }

    static Map<String, Double> read(MinecraftServer server) {
        Map<String, Double> out = new HashMap<>();
        JsonObject o = json(server, FILE);
        if (o != null) o.getAsJsonObject("per_km2").asMap().forEach((k, v) -> out.put(k, v.getAsDouble()));
        return out;
    }

    /** A file of the variety pack, or null (and a line in the log) where it can't be read. */
    static @Nullable JsonObject json(MinecraftServer server, Identifier file) {
        Optional<net.minecraft.server.packs.resources.Resource> r = server.getResourceManager().getResource(file);
        if (r.isEmpty()) return null;
        try (var in = r.get().openAsReader()) {
            return JsonParser.parseReader(in).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            Awaken.LOG.error("[variety] {} can't be read", file, e);
            return null;
        }
    }

    /** Glob over "namespace:path" ({@code *} is any run of letters), the kinds' table's. */
    static boolean matches(String glob, String id) {
        String[] parts = glob.split("\\*", -1);
        if (parts.length == 1) return glob.equals(id);
        if (!id.startsWith(parts[0]) || id.length() < parts[0].length()) return false;
        int at = parts[0].length();
        for (int i = 1; i < parts.length - 1; i++) {
            int f = id.indexOf(parts[i], at);
            if (f < 0) return false;
            at = f + parts[i].length();
        }
        String last = parts[parts.length - 1];
        return id.length() - last.length() >= at && id.endsWith(last);
    }

    static boolean matches(List<String> globs, String id) {
        for (String g : globs) if (matches(g, id)) return true;
        return false;
    }
}
