package dev.awaken.loot;

import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** The other mods' and vanilla's chest tables, graded (SPEC §73.8). Filled in by Stage 4. */
final class PackTables {
    private PackTables() {}

    static boolean on() {
        return false;
    }

    /** What an unopened chest with this table of another mod becomes: a graded chest for a rich one, null for the rest. */
    static WorldChests.@Nullable Rule promoted(Identifier table) {
        return null;
    }
}
