package dev.awaken.loot.client;

import dev.awaken.Awaken;
import dev.awaken.core.AwakenConfig;
import dev.awaken.core.api.FirstPerson;
import dev.awaken.loot.HeirloomState;
import dev.awaken.loot.LootContent;
import dev.awaken.loot.LootNet;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The loot module's client side (SPEC §73.2): the chest's renderer, its label, its screen, and what the server tells of each. */
public final class LootClient {
    private LootClient() {}

    /** The opening-moment setting last told to the server (-1: not yet). */
    private static int told = -1;

    public static void init(IEventBus modBus) {
        modBus.addListener(LootClient::onPayloads);
        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerBlockEntityRenderer(LootContent.CHEST_BE.get(), GradedChestRenderer::new));
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAbove(VanillaGuiLayers.CROSSHAIR, Awaken.id("loot_label"), ChestLabel::render));
        // your hand is on the lid: nothing sways the view through the moment
        FirstPerson.holdView(() -> ChestViews.mine() != null);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ClientTickEvent.Post.class, e -> tick());
        bus.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            ChestViews.clear();
            ChestHum.clear();
            HeirloomState.clear();
            told = -1;
        });
        HeirloomShelf.register();
    }

    private static void tick() {
        ChestViews.tick();
        ChestHum.tick();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        // tell the server how this player wants great chests to open, on joining and whenever the setting changes
        int want = AwakenConfig.Client.CHEST_MOMENT.get().ordinal();
        if (want != told) {
            told = want;
            ClientPacketDistributor.sendToServer(new LootNet.Pref(want));
        }
    }

    private static void onPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(LootNet.ChestState.TYPE, (msg, ctx) -> ChestViews.onState(msg));
        event.register(LootNet.Moment.TYPE, (msg, ctx) -> ChestViews.onMoment(msg));
        event.register(LootNet.HeirloomSync.TYPE, (msg, ctx) -> HeirloomState.accept(msg));
        event.register(LootNet.ChestView.TYPE, (msg, ctx) -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.gui.screen() instanceof ChestScreen open && open.pos().equals(msg.pos())) open.take(msg);
                else mc.gui.setScreen(new ChestScreen(msg));
            });
        });
        event.register(LootNet.Shut.TYPE, (msg, ctx) -> {
            ChestViews.onShut(msg);
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.gui.screen() instanceof ChestScreen open && open.pos().equals(msg.pos())) open.shut();
            });
        });
    }
}
