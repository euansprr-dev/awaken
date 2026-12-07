package dev.awaken.loot.client;

import dev.awaken.loot.GradedChestBlock;
import dev.awaken.loot.HeirloomState;
import dev.awaken.loot.LootNet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * What this player's client knows of the graded chests round it (SPEC §73.4): whether each is unopened, sealed, holding
 * something or emptied for them, and the opening moments in play. The server says; nothing here is decided. Time is
 * counted in whole client ticks ({@link #tick}); a renderer adds the frame's partial tick.
 */
public final class ChestViews {
    private ChestViews() {}

    /** One chest for this player. {@code left} -1: not opened. {@code changed}: the tick its lid last moved. */
    public record State(int left, String sealed, List<String> others, int changed, int told, boolean breakable) {
        public boolean opened() {
            return left >= 0;
        }
    }

    /** An opening moment: whose, how long, and the prize that rises at its end (empty for someone else's). */
    public record Moment(BlockPos pos, int start, int ticks, ItemStack prize, boolean mine) {
        public float progress(float partial) {
            return Math.clamp((now - start + partial) / Math.max(1, ticks), 0F, 1F);
        }

        /** The prize beat rings a little past the moment's end, while the screen comes up. */
        boolean over() {
            return now - start > ticks + 12;
        }
    }

    private static final Map<BlockPos, State> STATES = new HashMap<>();
    private static final Map<BlockPos, Integer> ASKED = new HashMap<>();
    /** Chests whose label this player read, and when the server was last told so (the Surveyor's Chalk remembers them). */
    private static final Map<BlockPos, Integer> READ = new HashMap<>();
    private static final Map<BlockPos, Moment> MOMENTS = new HashMap<>();
    private static int now;
    /** How long a lid takes to swing when there is no moment (Worn and Banded: a quarter second). */
    static final int SWING = 5;
    /** Ask again about a chest this long after the last answer, while it is in view. */
    private static final int STALE = 100;

    public static int now() {
        return now;
    }

    static void tick() {
        now++;
        if (MOMENTS.isEmpty()) return;
        for (Iterator<Moment> it = MOMENTS.values().iterator(); it.hasNext(); ) if (it.next().over()) it.remove();
    }

    static void clear() {
        STATES.clear();
        ASKED.clear();
        READ.clear();
        MOMENTS.clear();
        GradedChestBlock.CLEARABLE.clear();
        HeirloomState.SEALED.clear();
    }

    public static @Nullable State state(BlockPos pos) {
        return STATES.get(pos);
    }

    public static @Nullable Moment moment(BlockPos pos) {
        return MOMENTS.get(pos);
    }

    /** This player's own moment in play, if any (the view is held still through it). */
    public static @Nullable Moment mine() {
        for (Moment m : MOMENTS.values()) if (m.mine() && now - m.start() <= m.ticks()) return m;
        return null;
    }

    /** A chest is in view or under the crosshair: ask the server what it is to this player, now and then. */
    public static void want(BlockPos pos) {
        Integer asked = ASKED.get(pos);
        if (asked != null && now - asked < STALE) return;
        if (Minecraft.getInstance().getConnection() == null) return;
        if (ASKED.size() > 512) ASKED.clear();
        ASKED.put(pos.immutable(), now);
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos.immutable(), LootNet.Ask.LOOK, false));
    }

    /** The label is on screen for this chest: the server hears that it was read, now and then. */
    static void read(BlockPos pos) {
        Integer told = READ.get(pos);
        if (told != null && now - told < STALE * 6) return;
        if (Minecraft.getInstance().getConnection() == null) return;
        if (READ.size() > 512) READ.clear();
        READ.put(pos.immutable(), now);
        ASKED.put(pos.immutable(), now);
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos.immutable(), LootNet.Ask.LOOK, true));
    }

    static void onState(LootNet.ChestState s) {
        State was = STATES.get(s.pos());
        boolean moved = was == null ? s.left() >= 0 : was.opened() != (s.left() >= 0);
        // a chest first heard of already open was opened some other day: its lid stands open, it does not swing
        int changed = was == null ? now - 1000 : moved ? now : was.changed();
        if (STATES.size() > 512) {
            STATES.clear();
            GradedChestBlock.CLEARABLE.clear();
            HeirloomState.SEALED.clear();
        }
        STATES.put(s.pos(), new State(s.left(), s.sealed(), s.others(), changed, now, s.breakable()));
        // the block asks this when the hand starts on it: the server still decides whether it breaks
        if (s.breakable()) GradedChestBlock.CLEARABLE.add(s.pos().immutable());
        else GradedChestBlock.CLEARABLE.remove(s.pos());
        // and where a crouched use with the Key wound must reach the chest whatever is in hand
        if (s.left() < 0 && !s.sealed().isEmpty()) HeirloomState.SEALED.add(s.pos().immutable());
        else HeirloomState.SEALED.remove(s.pos());
        ASKED.put(s.pos(), now);
    }

    static void onMoment(LootNet.Moment m) {
        MOMENTS.put(m.pos(), new Moment(m.pos(), now, m.ticks(), m.prize(), m.mine()));
    }

    static void onShut(LootNet.Shut s) {
        Moment m = MOMENTS.get(s.pos());
        if (m != null && m.mine() && now - m.start() < m.ticks()) MOMENTS.remove(s.pos()); // broken off: the chest stays shut
    }

    /**
     * How far this player sees the lid lifted, 0 shut to 1 open: through their own moment it lifts in its third beat;
     * else it stands as their own state says, swinging for a quarter second when that changes.
     */
    public static float lid(BlockPos pos, float partial) {
        Moment m = MOMENTS.get(pos);
        State s = STATES.get(pos);
        if (m != null && m.mine() && (s == null || !s.opened() || now - m.start() <= m.ticks() + 2)) {
            float p = m.progress(partial);
            return ease(Math.clamp((p - 0.55F) / 0.25F, 0F, 1F));
        }
        if (s == null || !s.opened()) return 0F;
        return ease(Math.clamp((now - s.changed() + partial) / SWING, 0F, 1F));
    }

    static float ease(float t) {
        float u = 1 - t;
        return 1 - u * u * u;
    }
}
