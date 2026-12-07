package dev.awaken.loot.client;

import dev.awaken.loot.LootContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The low hum of a Horned or Crowned chest you have not opened (SPEC §73.2): heard within eight blocks, one chest at a
 * time, the nearest. One of Minecraft's own recordings looped and pitched down. It stops when you open the chest.
 */
final class ChestHum {
    private ChestHum() {}

    private static final double START_SQ = 8 * 8, STOP_SQ = 10 * 10;
    /** Great chests the renderer drew lately, still lit for this viewer: where, and the tick last seen. */
    private static final Map<BlockPos, Integer> LIT = new HashMap<>();
    private static @Nullable Loop playing;

    /** The renderer saw a Horned or Crowned chest that is still shut and lit for this viewer. */
    static void lit(BlockPos pos) {
        if (LIT.size() > 64) LIT.clear();
        LIT.put(pos.immutable(), ChestViews.now());
    }

    static void clear() {
        LIT.clear();
        if (playing != null) playing.end();
        playing = null;
    }

    static void tick() {
        int now = ChestViews.now();
        if (now % 10 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            clear();
            return;
        }
        if (playing != null) {
            Integer seen = LIT.get(playing.pos);
            ChestViews.State s = ChestViews.state(playing.pos);
            boolean gone = seen == null || now - seen > 60 || s != null && s.opened()
                    || mc.player.distanceToSqr(playing.pos.getX() + 0.5, playing.pos.getY() + 0.5, playing.pos.getZ() + 0.5) > STOP_SQ;
            if (gone) playing.end();
            if (gone || playing.isStopped() || !mc.getSoundManager().isActive(playing)) playing = null;
        }
        BlockPos nearest = null;
        double best = START_SQ;
        for (Iterator<Map.Entry<BlockPos, Integer>> it = LIT.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Integer> e = it.next();
            if (now - e.getValue() > 60) {
                it.remove();
                continue;
            }
            ChestViews.State s = ChestViews.state(e.getKey());
            if (s != null && s.opened()) continue;
            double d = mc.player.distanceToSqr(e.getKey().getX() + 0.5, e.getKey().getY() + 0.5, e.getKey().getZ() + 0.5);
            if (d < best) {
                best = d;
                nearest = e.getKey();
            }
        }
        if (playing == null && nearest != null) {
            playing = new Loop(nearest);
            mc.getSoundManager().play(playing);
        }
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final BlockPos pos;
        private boolean ending;

        Loop(BlockPos pos) {
            super(LootContent.SND_HUM.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.pos = pos;
            this.looping = true;
            this.delay = 0;
            this.volume = 0.01F;
            this.pitch = 1F;
            this.x = pos.getX() + 0.5;
            this.y = pos.getY() + 0.5;
            this.z = pos.getZ() + 0.5;
        }

        void end() {
            ending = true;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            // it swells in over a second and lets go over half of one
            volume = ending ? volume - 0.1F : Math.min(1F, volume + 0.05F);
            if (volume <= 0F) stop();
        }
    }
}
