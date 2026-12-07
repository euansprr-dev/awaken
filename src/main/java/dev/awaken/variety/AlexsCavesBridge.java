package dev.awaken.variety;

import com.github.alexmodguy.alexscaves.server.level.biome.MultiNoiseBiomeSourceAccessor;
import dev.awaken.Awaken;
import dev.worldgen.lithostitched.impl.worldgen.biomeinjector.internal.InjectorBiomeSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Alex's Caves lays its cave lands by the world's seed, which it writes on the overworld's biome source as the level is made.
 * Lithostitched (which lays our lands) wraps that source in its own, and the wrapper isn't one Alex's Caves knows, so the seed
 * never arrived and none of its caves were anywhere. This writes it on the source underneath. Only loaded when both are there.
 */
final class AlexsCavesBridge {
    private AlexsCavesBridge() {}

    static void seed(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD || !(level.getChunkSource().getGenerator().getBiomeSource() instanceof InjectorBiomeSource s)) return;
        boolean told = false;
        for (Object source : new Object[]{s.rootDelegate(), s.directDelegate()}) {
            if (!(source instanceof MultiNoiseBiomeSourceAccessor a)) continue;
            a.setLastSampledSeed(level.getSeed());
            a.setLastSampledDimension(Level.OVERWORLD);
            told = true;
        }
        Awaken.LOG.info("[variety] Alex's Caves: {}", told ? "the world's seed reaches its caves" : "its biome source isn't under Lithostitched's, left alone");
    }
}
