package dev.awaken.loot;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A player's Heirlooms (SPEC §73.9), kept across death: which they own, whether the Key and the Coin are wound, whether
 * the Strap has held this gate, the prizes taken into the Satchel this gate (what the Strap chooses from), and the
 * great chests of the overworld they looked at and left (what the Chalk marks, the last {@link #CHALKED}).
 */
public record HeirloomRecord(int schemaVersion, List<String> owned, boolean keyWound, boolean coinWound, boolean strapSpent,
                             List<RunPrize> runPrizes, List<Chalked> chalk) {
    public static final int SCHEMA = 1, CHALKED = 64, RUN_PRIZES = 32;

    /** A prize taken out of a chest in the gate you are in, and its chest's grade. */
    public record RunPrize(ItemStack stack, int grade) {
        static final Codec<RunPrize> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.CODEC.fieldOf("stack").forGetter(RunPrize::stack),
                Codec.INT.fieldOf("grade").forGetter(RunPrize::grade)).apply(i, RunPrize::new));
    }

    /** A great chest left unopened: its packed position and its grade. */
    public record Chalked(long pos, int grade) {
        static final Codec<Chalked> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Chalked::pos),
                Codec.INT.fieldOf("grade").forGetter(Chalked::grade)).apply(i, Chalked::new));
    }

    public static final HeirloomRecord EMPTY = new HeirloomRecord(SCHEMA, List.of(), false, false, false, List.of(), List.of());
    public static final MapCodec<HeirloomRecord> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("schemaVersion", SCHEMA).forGetter(HeirloomRecord::schemaVersion),
            Codec.STRING.listOf().optionalFieldOf("owned", List.of()).forGetter(HeirloomRecord::owned),
            Codec.BOOL.optionalFieldOf("keyWound", false).forGetter(HeirloomRecord::keyWound),
            Codec.BOOL.optionalFieldOf("coinWound", false).forGetter(HeirloomRecord::coinWound),
            Codec.BOOL.optionalFieldOf("strapSpent", false).forGetter(HeirloomRecord::strapSpent),
            RunPrize.CODEC.listOf().optionalFieldOf("runPrizes", List.of()).forGetter(HeirloomRecord::runPrizes),
            Chalked.CODEC.listOf().optionalFieldOf("chalk", List.of()).forGetter(HeirloomRecord::chalk)).apply(i, HeirloomRecord::new));

    public boolean has(Heirloom h) {
        return owned.contains(h.id);
    }

    public HeirloomRecord found(Heirloom h) {
        if (has(h)) return this;
        List<String> o = new ArrayList<>(owned);
        o.add(h.id);
        return new HeirloomRecord(SCHEMA, List.copyOf(o), keyWound || h == Heirloom.KEY, coinWound || h == Heirloom.COIN, strapSpent, runPrizes, chalk);
    }

    public HeirloomRecord wound(boolean key, boolean coin) {
        return new HeirloomRecord(SCHEMA, owned, key, coin, strapSpent, runPrizes, chalk);
    }

    public HeirloomRecord strap(boolean spent, List<RunPrize> prizes) {
        return new HeirloomRecord(SCHEMA, owned, keyWound, coinWound, spent, List.copyOf(prizes), chalk);
    }

    public HeirloomRecord chalked(List<Chalked> c) {
        return new HeirloomRecord(SCHEMA, owned, keyWound, coinWound, strapSpent, runPrizes, List.copyOf(c));
    }
}
