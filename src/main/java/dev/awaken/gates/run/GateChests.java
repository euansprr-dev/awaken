package dev.awaken.gates.run;

import dev.awaken.core.api.LootApi;
import dev.awaken.gates.FloorState;
import dev.awaken.gates.GateRecord;
import dev.awaken.gates.GateService;
import dev.awaken.gates.content.Modifier;
import dev.awaken.gates.content.Theme;
import dev.awaken.gates.net.GatePayloads.SpoilsView;
import dev.awaken.gates.world.Room;
import dev.awaken.progression.Perks;
import dev.awaken.progression.Progression;
import dev.awaken.progression.Rank;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The gates' answers for the graded chests that stand in them (SPEC §73.2): a vault's chest is sealed until its runes
 * agree, a chest's stacks are the cache's roll by its grade, and what you take goes into the Satchel under the stake.
 */
public final class GateChests implements LootApi.Side {
    /** The Satchel's last stacks shown under the chest. */
    static final int SHOWN = 9;

    @Override
    public boolean owns(ServerLevel level) {
        return GateService.isGateLevel(level);
    }

    private static @Nullable GateRecord gate(ServerPlayer p, @Nullable Where w) {
        return w != null ? w.gate() : Runs.gateOf(p);
    }

    @Override
    public @Nullable Component sealed(ServerPlayer p, BlockPos pos, int grade) {
        Where w = Where.at(p.level().getServer(), pos);
        if (w == null || w.room() == null) return null;
        FloorState fs = w.gate().floor(w.area(), w.floorNo());
        if (w.room().type == Room.Type.PUZZLE && w.room().feature(Room.FeatureKind.VAULT_CACHE) != null && !fs.puzzlesSolved.contains(w.room().id)) {
            return Component.translatable("awaken.loot.sealed.vault");
        }
        if (grade >= 4) {
            // a great chest is earned: the room's fight first (a cavern's zones are keyed past its room's id)
            for (int k : fs.living.values()) if (k == w.room().id || (k >> 8) == w.room().id + 1) return Component.translatable("awaken.loot.sealed.fight");
        }
        return null;
    }

    @Override
    public List<ItemStack> roll(ServerPlayer p, BlockPos pos, int grade, RandomSource r) {
        Where w = Where.at(p.level().getServer(), pos);
        GateRecord g = gate(p, w);
        Rank rank = g != null ? g.plan.rank() : Rank.E;
        Theme theme = w != null && w.floor() != null ? w.floor().theme : g != null ? g.plan.theme() : Theme.BELL_CRYPT;
        return Loot.graded(rank, theme, r, grade, g != null && g.plan.has(Modifier.FORTUNE), Progression.perk(p, Perks.LOOT_BONUS));
    }

    @Override
    public String rankLabel(ServerPlayer p, BlockPos pos) {
        GateRecord g = gate(p, Where.at(p.level().getServer(), pos));
        return g != null ? g.plan.rank().label : Rank.E.label;
    }

    @Override
    public String themeId(ServerPlayer p, BlockPos pos) {
        Where w = Where.at(p.level().getServer(), pos);
        GateRecord g = gate(p, w);
        return w != null && w.floor() != null ? w.floor().theme.id : g != null ? g.plan.theme().id : "";
    }

    @Override
    public long seed(ServerPlayer p, BlockPos pos) {
        GateRecord g = gate(p, Where.at(p.level().getServer(), pos));
        return g != null ? g.plan.seed() : 0;
    }

    @Override
    public boolean give(ServerPlayer p, ItemStack stack) {
        RunState run = Runs.run(p);
        if (run.active()) Spoils.toSatchel(p, run, stack);
        else Spoils.give(p, stack); // no run (a game master's look round): pockets, then held for you
        return true;
    }

    @Override
    public LootApi.Carried carried(ServerPlayer p) {
        RunState run = Runs.run(p);
        GateRecord g = run.active() ? Runs.gateOf(p) : null;
        if (g == null || g.plan.ritual()) return LootApi.Carried.NONE;
        List<ItemStack> last = new ArrayList<>(SHOWN);
        for (int i = Math.max(0, run.satchel.size() - SHOWN); i < run.satchel.size(); i++) {
            if (!run.satchel.get(i).isEmpty()) last.add(run.satchel.get(i).copy());
        }
        int line = Spoils.deathLine(p, g);
        // once the Lord is down nothing here is at stake any more
        int stake = g.bossDead ? 0 : line == SpoilsView.DEATH_ALL ? 1 : line == SpoilsView.DEATH_HALF ? 2 : 0;
        return new LootApi.Carried(last, Satchel.count(run.satchel), stake);
    }

    @Override
    public void opened(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.level();
        Where w = Where.at(level.getServer(), pos);
        if (w != null && w.floor() != null) dev.awaken.gates.worlds.WorldLive.progress(level, w.gate(), w.floor());
        Hud.send(p);
    }
}
