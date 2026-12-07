package dev.awaken.variety;

import dev.awaken.Awaken;
import noobanidus.mods.lootr.common.api.config.LootrCommonConfig;

import java.util.List;

/**
 * Lootr gives each player their own find in a chest. Ours are told once and share themselves (a monument's relic, a left
 * pattern, a gate's chest, FairShare), so Lootr leaves our loot tables and our worlds alone, whatever its config file says.
 * Our structures are also in its own tag ({@code lootr:blacklist}, written by {@code tools/terrain/variety.py}).
 */
final class LootrBridge {
    private LootrBridge() {}

    static void leaveOurs() {
        for (List<String> l : List.of(LootrCommonConfig.Restrictions.lootTableModidBlacklist, LootrCommonConfig.Restrictions.modidDimensionBlacklist))
            if (!l.contains(Awaken.MODID)) l.add(Awaken.MODID);
    }
}
