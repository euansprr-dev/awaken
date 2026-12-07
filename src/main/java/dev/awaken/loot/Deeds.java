package dev.awaken.loot;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * What must be done before a great chest out in the world opens (SPEC §73.6). The chest names its deed; whoever owns the
 * place registers how it is checked and what the chest says while it is sealed. Once done for anyone, it is done: a
 * chest is sealed by the place, not by the player.
 */
public final class Deeds {
    private Deeds() {}

    public interface Deed {
        /** Whether the deed is done, asked when a player tries the chest. */
        boolean done(ServerPlayer player, GradedChestBlockEntity chest);

        /** The label's and the refusal's line: "Sealed: the keeper still walks." */
        Component line();
    }

    private static final Map<String, Deed> BY_ID = new HashMap<>();

    public static void register(String id, Deed deed) {
        BY_ID.put(id, deed);
    }

    /** The line this chest refuses with, or null when its deed is done (and remembered) or unknown. */
    static @Nullable Component sealed(ServerPlayer p, GradedChestBlockEntity c) {
        Deed d = BY_ID.get(c.deed);
        if (d == null) return null;
        if (d.done(p, c)) {
            c.deedDone = true;
            c.setChanged();
            return null;
        }
        return d.line();
    }
}
