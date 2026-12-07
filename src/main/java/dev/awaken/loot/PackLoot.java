package dev.awaken.loot;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

import java.util.Optional;

/**
 * The one loot modifier of ours (SPEC §73.8; {@code data/awaken/loot_modifiers/pack_tables.json}): NeoForge hands it every
 * table's loot once the table has rolled, and {@link PackTables} mends, tempers or adds a stowaway where the table is a
 * chest's. It is a map lookup for everything else.
 */
public final class PackLoot extends LootModifier {
    public static final MapCodec<PackLoot> CODEC = RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, PackLoot::new));

    public PackLoot(Optional<Holder<LootItemCondition>> condition, int priority) {
        super(condition, priority);
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }

    @Override
    protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
        return PackTables.apply(loot, context);
    }
}
