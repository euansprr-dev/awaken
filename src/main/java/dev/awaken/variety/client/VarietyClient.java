package dev.awaken.variety.client;

import dev.awaken.progression.Progression;
import dev.awaken.progression.client.Catalogue;
import dev.awaken.progression.client.StatusSections;
import dev.awaken.variety.Kinds;
import dev.awaken.variety.api.Variety;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.ArrayList;
import java.util.List;

/** The variety mods on the client (SPEC §14.2): their kinds of place on the Journal's wall, and bodies that move like ours. */
public final class VarietyClient {
    private VarietyClient() {}

    public static void init(IEventBus modBus) {
        // the structure mods come together, so any of these stands for them
        if (Variety.loaded("moogs_structures") || Variety.loaded("explorify") || Variety.loaded("graveyard"))
            Catalogue.more(StatusSections.Shelf.PLACES, VarietyClient::places);
        // last, and after theirs (neoforge.mods.toml): the last one to register a creature's renderer draws it
        if (Variety.loaded("variantsandventures"))
            modBus.addListener(EventPriority.LOWEST, EntityRenderersEvent.RegisterRenderers.class, VariantBodies::register);
    }

    private static List<Catalogue.Slot> places() {
        var p = Minecraft.getInstance().player;
        List<Catalogue.Slot> out = new ArrayList<>(Kinds.all().size());
        for (Kinds.Kind k : Kinds.all())
            out.add(p != null && Progression.profile(p).counter(k.counter()) > 0
                    ? new Catalogue.Slot(k.name(), true, k.found() + ".", new ItemStack(BuiltInRegistries.ITEM.getValue(k.icon())))
                    : Catalogue.Slot.unknown());
        return out;
    }
}
