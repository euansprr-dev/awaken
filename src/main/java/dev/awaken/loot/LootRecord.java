package dev.awaken.loot;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * What a player's luck and habits with chests have been (SPEC §73.4), kept across death. {@code dryHorned} and
 * {@code dryCrowned} count gates cleared since a Horned-or-better and a Crowned chest; {@code runBest} is the best
 * grade opened in the gate they are in; {@code seen} counts openings by grade (the moment plays in full the first
 * three times); {@code open} lists chests still holding something of theirs, as "dimension|packed position";
 * {@code hoards} and {@code fitted} count Lords' hoards opened and Fittings fitted (the Tasks page's steps).
 */
public record LootRecord(int schemaVersion, int dryHorned, int dryCrowned, int runBest, List<Integer> seen, List<String> open, boolean toldTakeAll,
                         int hoards, int fitted) {
    public static final int SCHEMA = 1;
    public static final LootRecord EMPTY = new LootRecord(SCHEMA, 0, 0, 0, List.of(0, 0, 0, 0, 0), List.of(), false, 0, 0);
    public static final MapCodec<LootRecord> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("schemaVersion", SCHEMA).forGetter(LootRecord::schemaVersion),
            Codec.INT.optionalFieldOf("dryHorned", 0).forGetter(LootRecord::dryHorned),
            Codec.INT.optionalFieldOf("dryCrowned", 0).forGetter(LootRecord::dryCrowned),
            Codec.INT.optionalFieldOf("runBest", 0).forGetter(LootRecord::runBest),
            Codec.INT.listOf().optionalFieldOf("seen", List.of(0, 0, 0, 0, 0)).forGetter(LootRecord::seen),
            Codec.STRING.listOf().optionalFieldOf("open", List.of()).forGetter(LootRecord::open),
            Codec.BOOL.optionalFieldOf("toldTakeAll", false).forGetter(LootRecord::toldTakeAll),
            Codec.INT.optionalFieldOf("hoards", 0).forGetter(LootRecord::hoards),
            Codec.INT.optionalFieldOf("fitted", 0).forGetter(LootRecord::fitted)).apply(i, LootRecord::new));

    public int seen(Grade g) {
        return g.level - 1 < seen.size() ? seen.get(g.level - 1) : 0;
    }

    /** Chests of that grade or better opened so far. */
    public int seenFrom(Grade g) {
        int n = 0;
        for (int i = g.level - 1; i < seen.size(); i++) n += seen.get(i);
        return n;
    }

    public LootRecord sawOne(Grade g, boolean hoard) {
        List<Integer> s = new ArrayList<>(List.of(0, 0, 0, 0, 0));
        for (int i = 0; i < 5 && i < seen.size(); i++) s.set(i, seen.get(i));
        s.set(g.level - 1, s.get(g.level - 1) + 1);
        return new LootRecord(SCHEMA, dryHorned, dryCrowned, Math.max(runBest, g.level), List.copyOf(s), open, toldTakeAll, hoards + (hoard ? 1 : 0), fitted);
    }

    public LootRecord withOpen(List<String> o) {
        return new LootRecord(SCHEMA, dryHorned, dryCrowned, runBest, seen, List.copyOf(o), toldTakeAll, hoards, fitted);
    }

    public LootRecord told() {
        return new LootRecord(SCHEMA, dryHorned, dryCrowned, runBest, seen, open, true, hoards, fitted);
    }

    public LootRecord fittedOne() {
        return new LootRecord(SCHEMA, dryHorned, dryCrowned, runBest, seen, open, toldTakeAll, hoards, fitted + 1);
    }

    /** A gate cleared: the two dry counts move by the best chest of the run (the hoard included), and the run starts over. */
    public LootRecord gateCleared(int best) {
        return new LootRecord(SCHEMA, best >= 4 ? 0 : dryHorned + 1, best >= 5 ? 0 : dryCrowned + 1, 0, seen, open, toldTakeAll, hoards, fitted);
    }

    public LootRecord runStarts() {
        return new LootRecord(SCHEMA, dryHorned, dryCrowned, 0, seen, open, toldTakeAll, hoards, fitted);
    }
}
