package dev.awaken.variety;

import com.mojang.serialization.MapCodec;
import dev.awaken.Awaken;
import dev.awaken.variety.api.Variety;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The variety mods (SPEC §14.2) made part of our world: their lands lie among ours, their places are rare and keep clear of
 * ours, the first of each kind is a discovery, nobody lives in them, and the creatures that don't fit stay out. Everything
 * here does nothing when the mods aren't there.
 */
public final class VarietyModule {
    private VarietyModule() {}

    /** Biome placement of Biomes O' Plenty's and Nyctophobia's lands, behind the feature flag of the same name: new worlds only. */
    public static final String LANDS_PACK = "mod/awaken:datapacks/awakened_variety";

    private static final DeferredRegister<MapCodec<? extends BiomeModifier>> BIOME_MODIFIERS =
            DeferredRegister.create(NeoForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS, Awaken.MODID);

    static {
        BIOME_MODIFIERS.register("biome_air", () -> BiomeAir.CODEC);
    }

    public static void init(IEventBus modBus) {
        BIOME_MODIFIERS.register(modBus);
        modBus.addListener(AddPackFindersEvent.class, e -> {
            e.addPackFinders(Awaken.id("datapacks/variety"), PackType.SERVER_DATA, Component.literal("Awaken: the variety mods"), PackSource.BUILT_IN,
                    true, Pack.Position.TOP);
            if (Variety.loaded("biomesoplenty") || Variety.loaded("nyctophobia"))
                e.addPackFinders(Awaken.id("datapacks/awakened_variety"), PackType.SERVER_DATA, Component.literal("Awakened Variety"), PackSource.BUILT_IN,
                        false, Pack.Position.TOP);
        });
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ServerAboutToStartEvent.class, e -> {
            Kinds.read(e.getServer());
            Places.apply(e.getServer());
            if (Variety.loaded("lootr")) {
                LootrBridge.leaveOurs();
                LootrBridge.keepOff(e.getServer());
            }
        });
        bus.addListener(LevelEvent.Load.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
            KeepClear.world(level);
            if (Variety.loaded("alexscaves") && Variety.loaded("lithostitched")) AlexsCavesBridge.seed(level);
        });
        bus.addListener(ServerStoppedEvent.class, e -> {
            KeepClear.world(null);
            Kinds.clear();
            Quiet.clear();
            if (Variety.loaded("lootr")) LootrBridge.release();
        });
        bus.addListener(EntityJoinLevelEvent.class, Quiet::join);
        // as the tick starts, ahead of whatever Lootr changes at its end
        if (Variety.loaded("lootr")) bus.addListener(ServerTickEvent.Pre.class, e -> LootrBridge.keepOff(e.getServer()));
        bus.addListener(ServerTickEvent.Post.class, e -> {
            PlaceWatch.tick(e.getServer());
            Quiet.tick(e.getServer());
        });
        VarietyTests.register();
    }
}
