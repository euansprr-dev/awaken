package dev.awaken.variety;

import com.mojang.serialization.MapCodec;
import dev.awaken.core.api.RoadHooks;
import dev.awaken.core.api.TheLull;
import dev.awaken.finds.api.Monuments;
import dev.awaken.living.api.Regions;
import dev.awaken.terrain.api.CityBasin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.ExclusionZone;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Our ground, told to other mods' places the way Minecraft tells an outpost to keep off a village: as a structure set they
 * may not stand near ({@link ExclusionZone}). It is never a set of its own and places nothing. A chunk is ours where the
 * world's opening lies (the city, the road out of it, the Well, the Last Fire), round the far landing, and for what stands
 * on the land also at a settlement, a monument, a wonder, a laid road, and any of Minecraft's or our own places.
 *
 * <p>Asked on the world generation threads, only where one of their places would otherwise start, and it loads no chunk.
 * Monuments and wonders are found once and remembered by their own modules; on the server thread ({@code /locate}, a
 * treasure map) they aren't asked, since a first search can take seconds.
 */
final class KeepClear implements StructurePlacement {
    /** Round the world's centre nothing of another mod's starts: the opening is told by hand out to the Well (700). */
    static final int OPENING = 800;
    /** Round the far landing (SPEC §67). */
    static final int LANDING = 220;
    /** How many chunks off a settlement and any other place, and how many blocks off a monument's ground, a wonder and a road. */
    static final int SETTLEMENT_CHUNKS = 5, PLACE_CHUNKS = 2, MONUMENT = 24, WONDER = 40, ROAD = 10;
    /** The zone's own reach in chunks (its least): the chunks round the one asked about count as well. */
    private static final int ZONE = 1;

    private static final MapCodec<KeepClear> CODEC = MapCodec.unit(() -> new KeepClear(false));
    private static volatile @Nullable ServerLevel overworld;

    /** For a set that lies under the ground: only the opening and the landing are kept. */
    private final boolean deep;
    /** The zone the set had of its mod's own, or null. */
    private final @Nullable ExclusionZone own;
    private final Holder<StructureSet> asSet;

    KeepClear(boolean deep) {
        this(deep, null);
    }

    private KeepClear(boolean deep, @Nullable ExclusionZone own) {
        this.deep = deep;
        this.own = own;
        this.asSet = Holder.direct(new StructureSet(List.of(), this));
    }

    /** The overworld as it is made (null: the server stopped). */
    static void world(@Nullable ServerLevel level) {
        overworld = level;
    }

    /** Whether a placement already keeps clear. */
    static boolean on(AbstractSpreadingStructurePlacement p) {
        return p.exclusionZone.isPresent() && p.exclusionZone.get().otherSet().value().placement() instanceof KeepClear;
    }

    /** Makes a placement keep clear of our ground, and still of what its mod keeps it from. */
    void lay(AbstractSpreadingStructurePlacement p) {
        KeepClear k = p.exclusionZone.isEmpty() ? this : new KeepClear(deep, p.exclusionZone.get());
        p.exclusionZone = Optional.of(new ExclusionZone(k.asSet, ZONE));
    }

    @Override
    public boolean isStructureChunk(ChunkGeneratorStructureState state, int cx, int cz) {
        if (own != null && state.hasStructureChunkInRange(own.otherSet(), cx, cz, own.chunkCount())) return true;
        ServerLevel level = overworld;
        return level != null && level.getChunkSource().getGeneratorState() == state && ours(level, cx * 16 + 8, cz * 16 + 8);
    }

    private boolean ours(ServerLevel level, int x, int z) {
        if (CityBasin.reservedWithin(x, z, 32)) return true;
        // the first chunks of a new world are made before its regions are drawn: they are the opening's
        int[] centre = Regions.centreIfReady(level.getServer());
        if (centre == null || Math.hypot(x - centre[0], z - centre[1]) < OPENING) return true;
        BlockPos landing = TheLull.landing(level.getServer());
        if (landing != null && Math.hypot(x - landing.getX(), z - landing.getZ()) < LANDING) return true;
        if (deep) return false;
        if (RoadHooks.nearestRoad(level, new BlockPos(x, 64, z), ROAD).isPresent()) return true;
        if (Monuments.placeNear(level, x, z, PLACE_CHUNKS, SETTLEMENT_CHUNKS)) return true;
        return !level.getServer().isSameThread() && (Regions.wonderNear(level, x, z, WONDER) || Monuments.near(level, x, z, MONUMENT));
    }

    @Override
    public MapCodec<KeepClear> codec() {
        return CODEC;
    }
}
