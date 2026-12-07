package dev.awaken.loot;

import dev.awaken.core.api.LootApi;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * What must be done before a chest out in the world opens (SPEC §73.6). The chest names its deed; whoever owns the
 * place registers it with {@link LootApi#deed}. A place's deed, once done for anyone, is done: the chest remembers. A
 * personal deed (how you came here) is asked of each player every time.
 */
public final class Deeds {
    private Deeds() {}

    /** A great chest nobody gave a deed is guarded: it opens when nothing hostile is left within this many blocks. */
    public static final String GUARDED = "guarded";
    static final int GUARD_REACH = 12;

    static void register() {
        LootApi.deed(GUARDED, new LootApi.Deed() {
            @Override
            public boolean done(ServerPlayer player, ServerLevel level, BlockPos pos) {
                return level.getEntities(player, new AABB(pos).inflate(GUARD_REACH, 6, GUARD_REACH), e -> e instanceof Enemy && e.isAlive()).isEmpty();
            }

            @Override
            public Component line() {
                return Component.translatable("awaken.loot.sealed.guarded");
            }

            @Override
            public boolean personal() {
                return true; // whatever comes back guards it again
            }
        });
    }

    /** The line this chest refuses this player with, or null when it opens to them. */
    static @Nullable Component sealed(ServerPlayer p, GradedChestBlockEntity c) {
        if (c.deed.isEmpty()) return null;
        LootApi.Deed d = LootApi.deedOf(c.deed);
        if (d == null) return null;
        if (!d.personal() && c.deedDone) return null;
        if (d.done(p, p.level(), c.getBlockPos())) {
            if (!d.personal()) {
                c.deedDone = true;
                c.setChanged();
            }
            return null;
        }
        return d.line();
    }
}
