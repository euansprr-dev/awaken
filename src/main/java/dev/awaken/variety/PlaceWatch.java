package dev.awaken.variety;

import dev.awaken.core.DirectorLog;
import dev.awaken.core.Playtest;
import dev.awaken.progression.Progression;
import dev.awaken.signal.Finds;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Another mod's place counts like one of the land's own (SPEC §14.2): the first of each kind a player walks up to is a
 * discovery, told the way a landmark is. Once a second for each player, spread by who they are, as the landmarks look.
 */
final class PlaceWatch {
    private PlaceWatch() {}

    static final int PERIOD = 20, REACH = 6;
    /** A landmark pays 0.15 of a level; there are some forty kinds of these. */
    static final double DISCOVERY = 0.08;

    static void tick(MinecraftServer server) {
        // a GameTest calls check() itself: mock players from other tests must never collect places by accident
        if (!Kinds.any() || server instanceof GameTestServer) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers())
            if (Math.floorMod(server.getTickCount() + p.getUUID().hashCode(), PERIOD) == 7) check(p);
    }

    static boolean check(ServerPlayer p) {
        // never in our own worlds (a gate, a dream): only the overworld, the Nether and the End
        if (p.isSpectator() || !p.level().dimension().identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) return false;
        if (!Progression.profile(p).awakened() || !Finds.counts(p)) return false;
        Kinds.Kind k = Kinds.at(p.level(), p.blockPosition(), REACH);
        return k != null && k != Kinds.PLAIN && reach(p, k);
    }

    /** The first of its kind: a share of a level and a line in the Journal. */
    static boolean reach(ServerPlayer p, Kinds.Kind k) {
        if (!Progression.discover(p, "place/" + k.id(), DISCOVERY)) return false;
        Progression.markNewThing(p, k.name());
        Finds.tell(p, Finds.Find.of("landmark", "New place · " + k.name(), k.name(), k.found(), 0x9FE6D6, true));
        DirectorLog.log(p, "landmark", "walked up to " + k.id() + " (another mod's place): the first of its kind, a discovery");
        Playtest.log(p, "landmark", "kind", "place/" + k.id());
        return true;
    }
}
