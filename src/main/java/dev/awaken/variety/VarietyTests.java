package dev.awaken.variety;

import dev.awaken.core.test.AwakenTests;
import dev.awaken.living.api.Regions;
import dev.awaken.variety.api.Variety;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The variety mods' rules (SPEC §14.2), tried without the mods: the test server has none of them. */
final class VarietyTests {
    private VarietyTests() {}

    static void register() {
        AwakenTests.register("variety_places_are_rare", 20, VarietyTests::rare);
        AwakenTests.register("variety_kinds_are_whole", 20, VarietyTests::kinds);
        AwakenTests.register("variety_places_keep_clear", 40, VarietyTests::clear);
    }

    private static void rare(GameTestHelper h) {
        // a set every 10 chunks is 39 a square kilometre: brought to 2 by a frequency of about a twentieth
        float f = Places.thinned(1F, 10, 2);
        h.assertTrue(Math.abs(f * 1_000_000 / (160 * 160) - 2) < 0.01, "two a square kilometre: " + f);
        h.assertTrue(Places.thinned(0.1F, 40, 5) == 0.1F, "never denser than its mod has it");
        h.assertTrue(Places.thinned(1F, 10, 0) == 0F, "none at all");
        Map<String, Double> caps = Places.read(h.getLevel().getServer());
        h.assertTrue(caps.size() > 50, "the table is read: " + caps.size());
        h.assertTrue(Places.cap(caps, Identifier.parse("mvs:floating_islands")) == 0, "a set's own number before its mod's");
        h.assertTrue(Places.cap(caps, Identifier.parse("mvs:anything_else")) > 0, "its mod's for the rest");
        h.assertTrue(Places.cap(caps, Identifier.parse("some_mod:place")) == null, "a mod that isn't in the table keeps its own");
        h.assertTrue(!Variety.foreign(Identifier.parse("awaken:settlement")) && !Variety.foreign(Identifier.parse("minecraft:villages"))
                && Variety.foreign(Identifier.parse("mvs:oak_well")), "whose place is whose");
        h.succeed();
    }

    private static void kinds(GameTestHelper h) {
        Set<String> ids = new HashSet<>(), names = new HashSet<>();
        for (Kinds.Kind k : Kinds.all()) {
            h.assertTrue(ids.add(k.id()) && names.add(k.name()), "written twice: " + k.id());
            h.assertTrue(!k.found().isBlank() && !k.places().isEmpty(), k.id() + " has its words and its places");
            h.assertTrue(BuiltInRegistries.ITEM.containsKey(k.icon()), k.id() + "'s item exists: " + k.icon());
        }
        h.assertTrue(ids.size() >= 35, "the table is read: " + ids.size());
        Map<String, String> some = Map.of("mvs:oak_well", "well", "explorify:watchtower/taiga", "tower", "mns:crimson_lava_well", "nether_ruin",
                "graveyard:overrun_taiga_village", "dead_village", "mos:ship_wreck_oak", "sunken_ship", "formationsoverworld:small_house", "house",
                "mvs:small_oak_lantern", "", "some_mod:thing", "");
        some.forEach((place, kind) -> h.assertTrue(Kinds.kind(place).id().equals(kind), place + " is " + Kinds.kind(place).id() + ", not " + kind));
        h.succeed();
    }

    private static void clear(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var gs = level.getChunkSource().getGeneratorState();
        var p = new RandomSpreadStructurePlacement(8, 4, RandomSpreadType.LINEAR, 12345);
        new KeepClear(false).lay(p);
        h.assertTrue(KeepClear.on(p), "it keeps clear");
        var zone = p.exclusionZone.orElseThrow();
        int[] c = Regions.centreIfReady(level.getServer());
        h.assertTrue(c != null, "the regions are drawn");
        h.assertTrue(gs.hasStructureChunkInRange(zone.otherSet(), c[0] >> 4, c[1] >> 4, zone.chunkCount()), "nothing of theirs at the world's opening");
        // under the ground only the opening is kept, so far from it a set may stand
        var deep = new RandomSpreadStructurePlacement(8, 4, RandomSpreadType.LINEAR, 12345);
        new KeepClear(true).lay(deep);
        var under = deep.exclusionZone.orElseThrow();
        h.assertTrue(!gs.hasStructureChunkInRange(under.otherSet(), (c[0] >> 4) + 4000, (c[1] >> 4) + 4000, 1), "but far from it they may");
        // a second set of rules keeps the first: what the mod keeps its place from still counts
        new KeepClear(true).lay(deep);
        var both = deep.exclusionZone.orElseThrow();
        h.assertTrue(both != under && gs.hasStructureChunkInRange(both.otherSet(), c[0] >> 4, c[1] >> 4, 1), "a zone of its own is kept");
        h.succeed();
    }
}
