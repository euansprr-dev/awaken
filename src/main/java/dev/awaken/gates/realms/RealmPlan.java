package dev.awaken.gates.realms;

import dev.awaken.progression.Rank;

/**
 * A Realm with its seed: the blueprint, the rank and the land drawn from them. Pure and immutable (SPEC §50.7). The version
 * is saved with the gate, so a land drawn before a change is drawn the same way for as long as the gate stands: 2 gives the
 * open lands their designed ways, stones to jump along and country that leans to the way (SPEC §50.9, 12 Nov). 3 gives the
 * rolled gates their beats: ways, crossings and wells laid as runs of moves (SPEC §72), given to a new gate only while
 * gateBeats is on and the Runner's kit is in the game ({@link Realms#planVersion}). 4 gives every slide a real run-up
 * (SPEC §72.2, 7 Dec). 5 gives the Sporewells their walls: one stone, cut back into hollows and buttresses, and the fungus
 * standing out of it (SPEC §50.9 "Walls"); every other land is drawn at 5 exactly as at 4.
 */
public record RealmPlan(String id, Blueprint bp, Rank rank, long seed, int version, Land land) {
    public static final int CURRENT_VERSION = 5;
    /** The version before the beats (SPEC §72): what a new gate gets with gateBeats off or without the Runner's kit. */
    public static final int BEFORE_BEATS = 2;
    /** The version that gave what you slide into a run-up and a way out (SPEC §72.2): before it a slide gate had two cells of each. */
    public static final int RUN_UPS = 4;
    /** The version from which a kind that has been given the wall rules (SPEC §50.9 "Walls") is drawn by them. */
    public static final int WALLS = 5;
    /** The version that fixed the open lands (SPEC §50.9): one drawn before it comes back as the land Euan didn't enjoy. */
    public static final int OPEN_LANDS_FIXED = 2;

    public static RealmPlan of(String id, Blueprint bp, Rank rank, long seed, int version) {
        return new RealmPlan(id, bp, rank, seed, version, LandPrograms.make(new Land.Ctx(bp, id, rank, seed, version)));
    }
}
