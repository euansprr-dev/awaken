package dev.awaken.variety.api;

import dev.awaken.Awaken;
import dev.awaken.terrain.api.BiomeTable;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.neoforged.fml.ModList;

import java.util.Set;

/** The variety mods (SPEC §14.2) for other modules: whose place is whose, and which of their creatures do what. */
public final class Variety {
    private Variety() {}

    /** Grazers of theirs that run in the wild's herds, and the very big ones, which stand a few together. */
    public static final TagKey<EntityType<?>> HERDS = creatures("herds"), HERDS_LARGE = creatures("herds_large");
    /** Hunters of theirs that trail a herd in their own land; animals of theirs that carry their land's level. */
    public static final TagKey<EntityType<?>> PACKS = creatures("packs"), LEVELLED = creatures("levelled");

    public static TagKey<EntityType<?>> creatures(String name) {
        return TagKey.create(Registries.ENTITY_TYPE, Awaken.id("variety/" + name));
    }

    /**
     * Minecraft's, ours, and Fish of Thieves', whose sea posts were in the pack a day before the variety mods: monuments
     * already step round them, so they stay as they are or a monument would move in a world made in between.
     */
    private static final Set<String> KNOWN = Set.of(Identifier.DEFAULT_NAMESPACE, Awaken.MODID, "fishofthieves");

    /** Whether a place is another mod's: not Minecraft's (nor a mod's take on one of its sets) and not ours. */
    public static boolean foreign(Identifier id) {
        return !KNOWN.contains(id.getNamespace());
    }

    /**
     * Whether a structure set is another mod's. Those keep clear of our ground and Minecraft's places
     * ({@code variety.KeepClear}), so nothing of ours asks about them: some three hundred sets would leave a monument
     * nowhere to stand.
     */
    public static boolean foreign(Holder<StructureSet> set) {
        return set.unwrapKey().map(k -> foreign(k.identifier())).orElse(false);
    }

    /**
     * Whether a biome is this vanilla one, or another mod's that stands in for it (SPEC §15, the table's modded rows). For
     * rules that name a biome because no tag says it; an Awakened biome has its own rows and answers as before.
     */
    public static boolean like(Holder<Biome> b, ResourceKey<Biome> vanilla) {
        return b.is(vanilla) || b.unwrapKey().map(k -> foreign(k.identifier())).orElse(false) && vanilla.equals(BiomeTable.archetype(b));
    }

    /** An Alex's Caves land: a whole world of its own, air and all, that nothing of ours dresses. */
    public static boolean ownWorld(Holder<Biome> b) {
        return b.unwrapKey().map(k -> k.identifier().getNamespace().equals("alexscaves")).orElse(false);
    }

    public static boolean loaded(String mod) {
        return ModList.get().isLoaded(mod);
    }
}
