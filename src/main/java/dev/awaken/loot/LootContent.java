package dev.awaken.loot;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.awaken.Awaken;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/** What the loot module registers (SPEC §73). */
public final class LootContent {
    private LootContent() {}

    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Awaken.MODID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Awaken.MODID);
    static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Awaken.MODID);
    static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Awaken.MODID);
    static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, Awaken.MODID);
    static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Awaken.MODID);
    static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
            DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Awaken.MODID);

    /** Stands until the world ends, like the chests people left: a chest broken before everyone opened it would lose their share. */
    public static final DeferredBlock<GradedChestBlock> CHEST = BLOCKS.registerBlock("graded_chest", GradedChestBlock::new,
            p -> p.mapColor(MapColor.WOOD).strength(-1f, 3600000f).sound(SoundType.WOOD).noOcclusion()
                    .lightLevel(s -> Grade.of(s.getValue(GradedChestBlock.GRADE)).light));
    public static final DeferredItem<BlockItem> CHEST_ITEM = ITEMS.registerSimpleBlockItem(CHEST);
    public static final Supplier<BlockEntityType<GradedChestBlockEntity>> CHEST_BE = BLOCK_ENTITIES.register("graded_chest",
            () -> new BlockEntityType<>(GradedChestBlockEntity::new, CHEST.get()));

    /** The parts the renderer moves: a lid for each grade, the lit seam of the great three, a horn, a tine, the seal shard. Never obtainable. */
    public static final DeferredItem<Item>[] LIDS = parts("loot_lid_", 5);
    public static final DeferredItem<Item>[] SEAMS = parts("loot_seam_", 3);
    public static final DeferredItem<Item> HORN = ITEMS.registerSimpleItem("loot_horn");
    public static final DeferredItem<Item> TINE = ITEMS.registerSimpleItem("loot_tine");
    public static final DeferredItem<Item> SHARD = ITEMS.registerSimpleItem("loot_shard");

    /** A Fitting (SPEC §73.7): a weapon part that carries one Mark, named by its {@link #FITTING_MARK}. */
    public static final DeferredItem<Item> FITTING = ITEMS.registerItem("fitting", FittingItem::new, p -> p.stacksTo(1));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> FITTING_MARK =
            COMPONENTS.registerComponentType("fitting_mark", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    public static final Supplier<AttachmentType<LootRecord>> RECORD = ATTACHMENTS.register("loot_record",
            () -> AttachmentType.builder(() -> LootRecord.EMPTY).serialize(LootRecord.MAP_CODEC).copyOnDeath().build());

    /** An Heirloom as it rises out of its chest and stands in the Journal (SPEC §73.9), named by its {@link #HEIRLOOM_ID}. Never carried. */
    public static final DeferredItem<Item> HEIRLOOM = ITEMS.registerItem("heirloom", HeirloomItem::new, p -> p.stacksTo(1).fireResistant());
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> HEIRLOOM_ID =
            COMPONENTS.registerComponentType("heirloom_id", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));
    public static final Supplier<AttachmentType<HeirloomRecord>> HEIRLOOMS = ATTACHMENTS.register("loot_heirlooms",
            () -> AttachmentType.builder(() -> HeirloomRecord.EMPTY).serialize(HeirloomRecord.MAP_CODEC).copyOnDeath().build());

    /** The loot modifier that mends, tempers and stows away in other mods' chests (SPEC §73.8). */
    public static final Supplier<MapCodec<PackLoot>> PACK_LOOT = LOOT_MODIFIERS.register("pack_tables", () -> PackLoot.CODEC);

    public static final DeferredHolder<SoundEvent, SoundEvent> SND_OPEN = sound("loot.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_SEALED = sound("loot.sealed");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_GATHER = sound("loot.gather");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_HORNS = sound("loot.horns");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_LID = sound("loot.lid");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_PRIZE = sound("loot.prize");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_TAKE = sound("loot.take");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_HOARD = sound("loot.hoard");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_HUM = sound("loot.hum");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_FIT = sound("loot.fit");
    /** The hum as the Bellfounder's Ear hears it: the same recording, carried twice as far. */
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_HUM_FAR = sound("loot.hum_far");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_KEY = sound("loot.key");
    public static final DeferredHolder<SoundEvent, SoundEvent> SND_COIN = sound("loot.coin");

    @SuppressWarnings("unchecked")
    private static DeferredItem<Item>[] parts(String prefix, int n) {
        DeferredItem<Item>[] out = new DeferredItem[n];
        for (int i = 0; i < n; i++) out[i] = ITEMS.registerSimpleItem(prefix + (prefix.contains("seam") ? i + 3 : i + 1));
        return out;
    }

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(Awaken.id(name)));
    }

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ATTACHMENTS.register(modBus);
        SOUNDS.register(modBus);
        COMPONENTS.register(modBus);
        LOOT_MODIFIERS.register(modBus);
    }
}
