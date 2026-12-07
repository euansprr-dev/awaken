package dev.awaken.loot;

import net.minecraft.network.chat.Component;

/** The five grades of chest (SPEC §73.2): a body name for what you see, a familiar word for what it means. */
public enum Grade {
    WORN(1, "worn", 0x8D9197, 0, 0),
    BANDED(2, "banded", 0xC98A4B, 0, 0),
    GILDED(3, "gilded", 0xF2C94C, 3, 24),
    HORNED(4, "horned", 0xB98CFF, 6, 48),
    CROWNED(5, "crowned", 0xFF8A5C, 9, 64);

    public final int level;
    public final String id;
    /** The seam's light and the label's colour. */
    public final int colour;
    /** Block light given off (the seam), so Lens and the day lightmap show it from afar. */
    public final int light;
    /** The opening moment's full length in ticks (0: the lid just swings). */
    public final int moment;

    Grade(int level, String id, int colour, int light, int moment) {
        this.level = level;
        this.id = id;
        this.colour = colour;
        this.light = light;
        this.moment = moment;
    }

    public static Grade of(int level) {
        return values()[Math.max(1, Math.min(5, level)) - 1];
    }

    /** A chest with a prize slot and an opening moment. */
    public boolean great() {
        return level >= 3;
    }

    /** "Horned Chest". */
    public Component title() {
        return Component.translatable("awaken.loot.grade." + id);
    }

    /** "Epic". Worn and Banded say only their name. */
    public Component word() {
        return Component.translatable("awaken.loot.word." + id);
    }

    public String pips() {
        return "◆".repeat(level);
    }
}
