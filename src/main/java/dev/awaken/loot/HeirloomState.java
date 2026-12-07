package dev.awaken.loot;

import java.util.EnumSet;
import java.util.List;

/**
 * What this client was told of its own player's Heirlooms (SPEC §73.9). Plain data with no client classes in it, so the
 * chest's block and the anvil's listener can ask it on either side; on a server nothing ever writes here.
 */
public final class HeirloomState {
    private HeirloomState() {}

    private static volatile EnumSet<Heirloom> owned = EnumSet.noneOf(Heirloom.class);
    private static volatile boolean keyWound, coinWound, strapSpent;
    private static volatile List<HeirloomRecord.Chalked> chalk = List.of();
    /** Chests the server said are sealed to this player (the client's chest views write it): where a crouched use turns the Key. */
    public static final java.util.Set<net.minecraft.core.BlockPos> SEALED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static void accept(LootNet.HeirloomSync s) {
        EnumSet<Heirloom> o = EnumSet.noneOf(Heirloom.class);
        for (String id : s.owned()) {
            Heirloom h = Heirloom.of(id);
            if (h != null) o.add(h);
        }
        owned = o;
        keyWound = s.keyWound();
        coinWound = s.coinWound();
        strapSpent = s.strapSpent();
        List<HeirloomRecord.Chalked> c = new java.util.ArrayList<>(s.chalk().size());
        for (int i = 0; i < s.chalk().size() && i < s.chalkGrades().size(); i++) c.add(new HeirloomRecord.Chalked(s.chalk().get(i), s.chalkGrades().get(i)));
        chalk = List.copyOf(c);
    }

    public static void clear() {
        owned = EnumSet.noneOf(Heirloom.class);
        keyWound = coinWound = strapSpent = false;
        chalk = List.of();
        SEALED.clear();
    }

    public static boolean has(Heirloom h) {
        return owned.contains(h);
    }

    public static int count() {
        return owned.size();
    }

    /** Whether one that winds is ready; one that does not wind is always ready. */
    public static boolean ready(Heirloom h) {
        if (!has(h)) return false;
        return switch (h) {
            case KEY -> keyWound;
            case COIN -> coinWound;
            case STRAP -> !strapSpent;
            default -> true;
        };
    }

    public static List<HeirloomRecord.Chalked> chalk() {
        return chalk;
    }
}
