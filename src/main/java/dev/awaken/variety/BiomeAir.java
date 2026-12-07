package dev.awaken.variety;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.common.world.ModifiableBiomeInfo;

/**
 * {@code awaken:biome_air} (SPEC §14.2): sets a biome's environment attributes over its own. For another mod's lands whose mist
 * is drawn by its own hook on the near chunks: as an attribute the game blends it at the edges, and Lens and Far Sight know it.
 */
public record BiomeAir(HolderSet<Biome> biomes, EnvironmentAttributeMap attributes) implements BiomeModifier {
    public static final MapCodec<BiomeAir> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Biome.LIST_CODEC.fieldOf("biomes").forGetter(BiomeAir::biomes),
            EnvironmentAttributeMap.CODEC.fieldOf("attributes").forGetter(BiomeAir::attributes)).apply(i, BiomeAir::new));

    @Override
    public void modify(RegistryAccess registries, Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
        if (phase == Phase.MODIFY && biomes.contains(biome)) builder.getAttributes().putAll(attributes);
    }

    @Override
    public MapCodec<? extends BiomeModifier> codec() {
        return CODEC;
    }
}
