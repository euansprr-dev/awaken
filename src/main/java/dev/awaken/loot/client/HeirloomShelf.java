package dev.awaken.loot.client;

import dev.awaken.core.api.MapMarks;
import dev.awaken.loot.Grade;
import dev.awaken.loot.Heirloom;
import dev.awaken.loot.HeirloomItem;
import dev.awaken.loot.HeirloomRecord;
import dev.awaken.loot.HeirloomState;
import dev.awaken.progression.client.Catalogue;
import dev.awaken.progression.client.StatusSections;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the Heirlooms show outside their chest (SPEC §73.9). The Journal's HEIRLOOMS category keeps twelve places: one
 * you own stands there with its picture, its name, what it does and whether it is wound; one you lack is an empty place
 * with no name, like the six that do not exist yet. And the Surveyor's Chalk: the great chests you read and left shut
 * are marked on your map while you own it.
 */
final class HeirloomShelf {
    private HeirloomShelf() {}

    static void register() {
        Catalogue.fixed(StatusSections.Shelf.HEIRLOOMS, HeirloomShelf::slots);
        MapMarks.register(player -> {
            if (!HeirloomState.has(Heirloom.CHALK) || player.level().dimension() != Level.OVERWORLD) return List.of();
            List<HeirloomRecord.Chalked> chalk = HeirloomState.chalk();
            List<MapMarks.Mark> out = new ArrayList<>(chalk.size());
            for (HeirloomRecord.Chalked c : chalk) {
                Grade g = Grade.of(c.grade());
                out.add(new MapMarks.Mark(BlockPos.of(c.pos()), g.colour, g.title().getString() + ", unopened", false));
            }
            return out;
        });
    }

    private static List<Catalogue.Slot> slots() {
        List<Catalogue.Slot> out = new ArrayList<>(Heirloom.PLACES);
        for (Heirloom h : Heirloom.values()) {
            if (!HeirloomState.has(h)) {
                out.add(Catalogue.Slot.unknown());
                continue;
            }
            StringBuilder body = new StringBuilder(h.line).append("\n").append(h.rule);
            if (h.winds) body.append("\n").append(HeirloomState.ready(h) ? "It is wound." : "It is spent until a Gate Lord falls.");
            else if (h == Heirloom.STRAP) body.append("\n").append(HeirloomState.ready(h) ? "It is ready." : "It has held once this gate.");
            out.add(new Catalogue.Slot(h.name, true, body.toString(), HeirloomItem.of(h)));
        }
        while (out.size() < Heirloom.PLACES) out.add(Catalogue.Slot.unknown());
        return out;
    }
}
