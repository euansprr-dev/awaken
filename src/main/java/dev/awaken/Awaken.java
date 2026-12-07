package dev.awaken;

import com.mojang.logging.LogUtils;
import dev.awaken.above.AboveModule;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.CoreModule;
import dev.awaken.descent.DescentModule;
import dev.awaken.gates.GatesModule;
import dev.awaken.hearth.HearthModule;
import dev.awaken.lucidium.LucidiumModule;
import dev.awaken.mobs.MobsModule;
import dev.awaken.powers.PowersModule;
import dev.awaken.progression.ProgressionModule;
import dev.awaken.signal.SignalModule;
import dev.awaken.story.StoryModule;
import dev.awaken.veil.VeilModule;
import dev.awaken.world.WorldModule;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/** AWAKEN: one home, four directions. Wires every module; each module registers its own content. */
@Mod(Awaken.MODID)
public final class Awaken {
    public static final String MODID = "awaken";
    public static final Logger LOG = LogUtils.getLogger();

    public Awaken(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SYNCED, AwakenConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, AwakenConfig.Client.SPEC);
        CoreModule.init(modBus);
        SignalModule.init(modBus);
        ProgressionModule.init(modBus);
        PowersModule.init(modBus);
        MobsModule.init(modBus);
        GatesModule.init(modBus);
        DescentModule.init(modBus);
        LucidiumModule.init(modBus);
        VeilModule.init(modBus);
        AboveModule.init(modBus);
        HearthModule.init(modBus);
        StoryModule.init(modBus);
        WorldModule.init(modBus);
        dev.awaken.gear.GearModule.init(modBus);
        dev.awaken.body.BodyModule.init(modBus);
        dev.awaken.core.audio.AudioModule.init(modBus);
        dev.awaken.compat.CompatModule.init(modBus);
        dev.awaken.terrain.TerrainModule.init(modBus);
        dev.awaken.city.CityModule.init(modBus);
        dev.awaken.citizens.CitizensModule.init(modBus);
        dev.awaken.opening.OpeningModule.init(modBus);
        dev.awaken.holo.HoloModule.init(modBus);
        dev.awaken.farsight.FarSightModule.init(modBus);
        dev.awaken.wilds.WildsModule.init(modBus);
        dev.awaken.living.LivingModule.init(modBus);
        dev.awaken.lens.LensModule.init(modBus);
        dev.awaken.anims.AnimsModule.init(modBus);
        dev.awaken.atlas.AtlasModule.init(modBus);
        dev.awaken.arms.ArmsModule.init(modBus);
        dev.awaken.tasks.TasksModule.init(modBus); // before trails: a pin leads the card over a followed trail
        dev.awaken.trails.TrailsModule.init(modBus);
        dev.awaken.wildlife.WildlifeModule.init(modBus);
        dev.awaken.delve.DelveModule.init(modBus);
        dev.awaken.village.VillageModule.init(modBus);
        dev.awaken.ground.GroundModule.init(modBus);
        dev.awaken.caves.CavesModule.init(modBus);
        dev.awaken.binoculars.BinocularsModule.init(modBus);
        dev.awaken.aim.AimModule.init(modBus);
        dev.awaken.kin.KinModule.init(modBus);
        dev.awaken.fault.FaultModule.init(modBus);
        dev.awaken.bigday.BigDayModule.init(modBus);
        dev.awaken.bells.BellModule.init(modBus);
        dev.awaken.armour.ArmourModule.init(modBus);
        dev.awaken.enchant.EnchantModule.init(modBus);
        dev.awaken.hall.HallModule.init(modBus);
        dev.awaken.storage.StorageModule.init(modBus);
        dev.awaken.shaping.ShapingModule.init(modBus);
        dev.awaken.together.TogetherModule.init(modBus);
        dev.awaken.frontier.FrontierModule.init(modBus);
        dev.awaken.finds.FindsModule.init(modBus);
        dev.awaken.loot.LootModule.init(modBus);
        dev.awaken.variety.VarietyModule.init(modBus);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MODID, path);
    }
}
