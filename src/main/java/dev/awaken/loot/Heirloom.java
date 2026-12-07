package dev.awaken.loot;

import dev.awaken.Awaken;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The Heirlooms (SPEC §73.9): named things of the old world that only the rarest chests hold. Each is found once by
 * each player and kept for good, never carried; each does one thing no forge can make, and none of it is weapon power.
 * Six exist; the Journal keeps twelve places. Their words live here, as the unlock title needs them on both sides.
 */
public enum Heirloom {
    KEY("old_kings_key", true, "The Old King's Key",
            "Opens one sealed chest without its deed. A Gate Lord's fall winds it again.",
            "Crouch and use a sealed chest to open it",
            "Crouch and use a sealed chest and it opens for you alone. One turn; a Gate Lord's fall winds it again. "
                    + "A climb's inner prize still wants the climb, and a monument still wants its work."),
    STRAP("second_strap", false, "The Second Strap",
            "If you fall in a gate, the best prize in your Satchel comes out with you. Once a gate.",
            "Fall in a gate and your best prize comes out with you",
            "A prize is what rose out of a Gilded chest or better. The best one still in your Satchel is kept, the latest "
                    + "if two are alike. With no prize in the Satchel it does nothing and is not spent."),
    EAR("bellfounders_ear", false, "The Bellfounder's Ear",
            "You hear a great chest's hum from twice as far.",
            "Great chests hum from twice as far",
            "A Horned or Crowned chest you have not opened hums from sixteen blocks away, not eight."),
    AWL("fitters_awl", false, "The Fitter's Awl",
            "A Fitting you take off a weapon comes away whole.",
            "Crouch and use a War Anvil to lift a Fitting off",
            "Fit a new Fitting where one sits and the old one comes back to your hand. Crouch and use a War Anvil with a "
                    + "fitted weapon in one hand and nothing in the other, and its Fitting comes off."),
    CHALK("surveyors_chalk", false, "The Surveyor's Chalk",
            "Great chests you have found and left are marked on your map.",
            "Great chests you leave shut are marked on your map",
            "A Gilded chest or better in the overworld, once you have read its label and left it shut, is marked on your "
                    + "map until you open it. The last 64 are kept."),
    COIN("twice_asked_coin", true, "The Twice-Asked Coin",
            "Before you take anything from a great chest, ask again: its prize is drawn anew. A Gate Lord's fall winds it again.",
            "Ask a great chest again before you take anything",
            "A button on the chest's screen while nothing is taken. Only the prize changes, never the stacks, and never a "
                    + "Lord's hoard. One asking; a Gate Lord's fall winds it again.");

    /** The places the Journal keeps: the six that exist and six that do not yet. */
    public static final int PLACES = 12;

    public final String id;
    /** Used up by its one use and wound again by a Gate Lord's fall. */
    public final boolean winds;
    /** Its name, what the game says of it in one sentence, the unlock title's line, and its rule in full for the Journal. */
    public final String name, line, how, rule;

    Heirloom(String id, boolean winds, String name, String line, String how, String rule) {
        this.id = id;
        this.winds = winds;
        this.name = name;
        this.line = line;
        this.how = how;
        this.rule = rule;
    }

    public Component title() {
        return Component.literal(name);
    }

    public Identifier unlock() {
        return Awaken.id("heirloom_" + id);
    }

    public static @Nullable Heirloom of(@Nullable String id) {
        for (Heirloom h : values()) if (h.id.equals(id)) return h;
        return null;
    }
}
