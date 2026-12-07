package dev.awaken.finds;

import dev.awaken.Awaken;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.api.Sources;
import dev.awaken.finds.kit.Props;
import dev.awaken.finds.sets.AllSets;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Finds (SPEC §58, "Over Every Hill"): 144 kinds of small thing to find and do in the overworld, in eighteen sets,
 * placed from the seed with quiet land between them. See {@link Kind}, {@link Sites}, {@link FindHeartBlockEntity}.
 */
public final class FindsModule {
    private FindsModule() {}

    /** Props too heavy to run with. */
    public static final TagKey<Item> HEAVY = TagKey.create(Registries.ITEM, Awaken.id("finds/heavy"));

    public static boolean on() {
        try {
            return AwakenConfig.FINDS.get();
        } catch (IllegalStateException notLoadedYet) {
            return true;
        }
    }

    public static void init(IEventBus modBus) {
        FindsContent.init(modBus);
        Props.init(modBus);
        dev.awaken.finds.kit.Olden.init(modBus);
        Relics.init(modBus);
        AllSets.init();
        Kinds.seal();
        FindsEvents.init(NeoForge.EVENT_BUS);
        // a monument may hang a bough or a clump of leaves on purpose: what its scene built stays (SPEC §12, "Trees")
        dev.awaken.core.api.Trees.keep((level, chunk) -> {
            int x0 = chunk.getMinBlockX(), z0 = chunk.getMinBlockZ();
            var sites = Sites.near(level, x0, z0, x0 + 15, z0 + 15, 0);
            if (sites.isEmpty()) return null;
            return (x, y, z) -> {
                for (Site s : sites) {
                    var own = Sites.scene(level, s).blocks().get(net.minecraft.core.BlockPos.asLong(x - s.x(), y - s.y(), z - s.z()));
                    if (own != null && dev.awaken.core.api.Trees.part(own)) return true;
                }
                return false;
            };
        });
        FindsCommands.init();
        FindsJournal.init();
        FindsGoals.register();
        Reward.registerHeart();
        FindsTests.init();
        Sources.declare("found at a find out in the world (finds.Reward), or picked up there", Props.ids());
        Sources.neverHeld("the world places it under a find; it has no item", "find_heart");
        Sources.declare("the masonry of the old world's monuments: mined from one (finds.kit.Olden)", dev.awaken.finds.kit.Olden.ids());
        Sources.declare("the relic of a monument, taken from its plinth (finds.Relics)", Relics.ids());
    }
}
