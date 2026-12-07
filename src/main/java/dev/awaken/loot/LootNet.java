package dev.awaken.loot;

import dev.awaken.Awaken;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/** The chest's messages (SPEC §73.4). The server decides everything; the client asks and is shown. */
public final class LootNet {
    private LootNet() {}

    /**
     * The chest screen: this player's stacks (an empty one was taken), which is the prize, and the bag below. Sent to open
     * it and after every take. {@code kept}: the Heirloom that rose out of it and is theirs already (shown, never taken).
     * {@code coin}: the Twice-Asked Coin can be asked of this chest now.
     */
    public record ChestView(BlockPos pos, int grade, List<ItemStack> items, int prize, List<ItemStack> carried, int carriedStacks, int stake, boolean satchel, boolean hint,
                            ItemStack kept, boolean coin)
            implements CustomPacketPayload {
        public static final Type<ChestView> TYPE = new Type<>(Awaken.id("loot_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ChestView> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ChestView::pos, ByteBufCodecs.VAR_INT, ChestView::grade,
                ItemStack.OPTIONAL_LIST_STREAM_CODEC, ChestView::items, ByteBufCodecs.VAR_INT, ChestView::prize,
                ItemStack.OPTIONAL_LIST_STREAM_CODEC, ChestView::carried, ByteBufCodecs.VAR_INT, ChestView::carriedStacks,
                ByteBufCodecs.VAR_INT, ChestView::stake, ByteBufCodecs.BOOL, ChestView::satchel, ByteBufCodecs.BOOL, ChestView::hint,
                ItemStack.OPTIONAL_STREAM_CODEC, ChestView::kept, ByteBufCodecs.BOOL, ChestView::coin, ChestView::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * What the label and the lid show this player: things left (-1 unopened), the sealed line ("" open), who else has
     * opened theirs, and whether they could clear the chest away now (SPEC §73.10).
     */
    public record ChestState(BlockPos pos, int left, String sealed, List<String> others, boolean breakable) implements CustomPacketPayload {
        public static final Type<ChestState> TYPE = new Type<>(Awaken.id("loot_state"));
        public static final StreamCodec<ByteBuf, ChestState> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ChestState::pos, ByteBufCodecs.VAR_INT, ChestState::left, ByteBufCodecs.STRING_UTF8, ChestState::sealed,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), ChestState::others, ByteBufCodecs.BOOL, ChestState::breakable, ChestState::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The opening moment begins: {@code ticks} long, {@code prize} rising at its end. {@code mine} false: someone else's, seen from outside (no prize). */
    public record Moment(BlockPos pos, int ticks, ItemStack prize, boolean mine) implements CustomPacketPayload {
        public static final Type<Moment> TYPE = new Type<>(Awaken.id("loot_moment"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Moment> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Moment::pos, ByteBufCodecs.VAR_INT, Moment::ticks, ItemStack.OPTIONAL_STREAM_CODEC, Moment::prize,
                ByteBufCodecs.BOOL, Moment::mine, Moment::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The screen closes or the moment breaks off (a hit, too far away). */
    public record Shut(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Shut> TYPE = new Type<>(Awaken.id("loot_shut"));
        public static final StreamCodec<ByteBuf, Shut> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Shut::pos, Shut::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client asks: what is this chest to me (looked at), take a slot ({@code index} -1 all, {@code one} a single item), I
     * closed the screen (-2), or ask the Twice-Asked Coin for another prize (-4).
     */
    public record Ask(BlockPos pos, int index, boolean one) implements CustomPacketPayload {
        public static final int ALL = -1, CLOSED = -2, LOOK = -3, AGAIN = -4;
        public static final Type<Ask> TYPE = new Type<>(Awaken.id("loot_ask"));
        public static final StreamCodec<ByteBuf, Ask> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Ask::pos, ByteBufCodecs.VAR_INT, Ask::index, ByteBufCodecs.BOOL, Ask::one, Ask::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The client's chosen opening moment (0 full, 1 short, 2 off), told on joining and when it changes. */
    public record Pref(int moment) implements CustomPacketPayload {
        public static final Type<Pref> TYPE = new Type<>(Awaken.id("loot_pref"));
        public static final StreamCodec<ByteBuf, Pref> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Pref::moment, Pref::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * This player's Heirlooms (SPEC §73.9), on joining and whenever one changes: which they own, whether the Key and the
     * Coin are wound, whether the Strap has held this gate, and the great chests the Chalk marks (packed places, grades).
     */
    public record HeirloomSync(List<String> owned, boolean keyWound, boolean coinWound, boolean strapSpent, List<Long> chalk, List<Integer> chalkGrades)
            implements CustomPacketPayload {
        public static final Type<HeirloomSync> TYPE = new Type<>(Awaken.id("loot_heirlooms"));
        public static final StreamCodec<ByteBuf, HeirloomSync> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(16)), HeirloomSync::owned, ByteBufCodecs.BOOL, HeirloomSync::keyWound,
                ByteBufCodecs.BOOL, HeirloomSync::coinWound, ByteBufCodecs.BOOL, HeirloomSync::strapSpent,
                ByteBufCodecs.LONG.apply(ByteBufCodecs.list(HeirloomRecord.CHALKED)), HeirloomSync::chalk,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(HeirloomRecord.CHALKED)), HeirloomSync::chalkGrades, HeirloomSync::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar r = e.registrar("1");
        r.playToClient(ChestView.TYPE, ChestView.STREAM_CODEC);
        r.playToClient(ChestState.TYPE, ChestState.STREAM_CODEC);
        r.playToClient(Moment.TYPE, Moment.STREAM_CODEC);
        r.playToClient(Shut.TYPE, Shut.STREAM_CODEC);
        r.playToClient(HeirloomSync.TYPE, HeirloomSync.STREAM_CODEC);
        r.playToServer(Ask.TYPE, Ask.STREAM_CODEC, (a, ctx) -> Chests.ask((ServerPlayer) ctx.player(), a));
        r.playToServer(Pref.TYPE, Pref.STREAM_CODEC, (a, ctx) -> Chests.MOMENT.put(ctx.player().getUUID(), Math.max(0, Math.min(2, a.moment()))));
    }
}
