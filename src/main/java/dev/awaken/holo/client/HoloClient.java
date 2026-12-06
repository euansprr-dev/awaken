package dev.awaken.holo.client;

import com.google.common.reflect.TypeToken;
import dev.awaken.core.api.UiHooks;
import dev.awaken.holo.HoloKind;
import dev.awaken.holo.HoloNet;
import dev.awaken.holo.ui.HoloTimeline;
import dev.awaken.progression.client.ProgressionClient;
import dev.awaken.progression.client.StatusScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.PlayerModelType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Holo UI, client half (docs/modules/holo.md): System panels as real 3D objects that trail your view, the K menu
 * unfolding from a band on your wrist, the wrist other players see, and the calm HUD. One frame:
 * <ol>
 *   <li>level extract: view facts ({@link ViewMath}), springs, timelines and panel placement; the demo records;</li>
 *   <li>GUI extract: HUD layers sway and the tier-1 ones fade when idle ({@link HudMotion}, {@link CalmHud}); an open
 *       {@link HoloStatusScreen} records its panel, an opening {@link HoloInventoryScreen} its 3D face;</li>
 *   <li>level render: {@link HoloRender} replays the panels in the always-on-top phase;</li>
 *   <li>hand pass: {@link Wrist} draws the raised forearm and its band.</li>
 * </ol>
 */
public final class HoloClient {
    private HoloClient() {}

    private static final HoloPanel DEMO = new HoloPanel(0);
    private static final HoloPanel STATUS = new HoloPanel(1);
    /** The inventory's 3D face: unfolds from the wrist onto the flat screen's rectangle and hands over to it. */
    private static final HoloPanel INVENTORY = new HoloPanel(2, HoloTimeline.INVENTORY_SPEED);
    private static final List<HoloRender.Draw> DRAWS = List.of(new HoloRender.Draw(DEMO), new HoloRender.Draw(STATUS),
            new HoloRender.Draw(INVENTORY));
    private static int demoMode;
    private static long lastNanos, frame;
    private static HoloKind sent = HoloKind.NONE;
    private static final Vector3f WRIST = new Vector3f();

    public static void init(IEventBus modBus) {
        HoloConfig.register();
        STATUS.w = HoloStatusScreen.W;
        STATUS.h = HoloStatusScreen.H;
        STATUS.anchor = HoloPanel.Anchor.WRIST;
        INVENTORY.w = InventoryLook.W;
        INVENTORY.h = InventoryLook.H;
        INVENTORY.anchor = HoloPanel.Anchor.WRIST;
        INVENTORY.handsOver = true;
        modBus.addListener(RegisterRenderPipelinesEvent.class, HoloPipelines::onRegister);
        dev.awaken.signal.client.HudLook.install(HoloGuiLook.INSTANCE);
        // the clear screen (SPEC §40.6): every layer asks the director how strongly it shows
        dev.awaken.core.api.HudState.install(HudDirector.INSTANCE);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent e) -> e.registerAbove(
                net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, HudDirector.VITALS, Vitals::render));
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent e) -> e.registerAbove(
                net.neoforged.neoforge.client.gui.VanillaGuiLayers.TAB_LIST, Glance.LAYER, Glance::render));
        modBus.addListener(RegisterClientPayloadHandlersEvent.class, HoloClient::onPayloads);
        modBus.addListener(RegisterRenderStateModifiersEvent.class,
                e -> e.registerEntityModifier(new TypeToken<EntityRenderer<Entity, EntityRenderState>>() {}, HoloOthers::modify));
        modBus.addListener(EntityRenderersEvent.AddLayers.class, HoloClient::onLayers);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ExtractLevelRenderStateEvent.class, HoloClient::onExtract);
        bus.addListener(SubmitCustomGeometryEvent.class, HoloRender::submit);
        bus.addListener(SubmitCustomGeometryEvent.class, HoloWorld::submit);
        // HIGH: replaces both hands before Lucidium (NORMAL) and CastAnims (LOW), which then don't run
        bus.addListener(EventPriority.HIGH, RenderHandEvent.class, Wrist::onHand);
        dev.awaken.core.api.FirstPerson.handsAway = Wrist::away;
        // push last, pop first: nothing after us can cancel the layer and strand the translate
        bus.addListener(EventPriority.LOWEST, RenderGuiLayerEvent.Pre.class, HudMotion::pre);
        // the K menu is worked with the cursor; the crosshair would only sit on the panel's edge
        // the shared key table is plain numbers so the tests can read it: they must be the game's own (SPEC §57.11)
        if (!dev.awaken.holo.ui.StageKeys.matches(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, com.mojang.blaze3d.platform.InputConstants.KEY_TAB,
                com.mojang.blaze3d.platform.InputConstants.KEY_Q, com.mojang.blaze3d.platform.InputConstants.KEY_E, com.mojang.blaze3d.platform.InputConstants.KEY_T,
                com.mojang.blaze3d.platform.InputConstants.KEY_X, com.mojang.blaze3d.platform.InputConstants.KEY_Z, com.mojang.blaze3d.platform.InputConstants.KEY_RETURN,
                com.mojang.blaze3d.platform.InputConstants.KEY_SPACE)) {
            throw new IllegalStateException("holo.ui.StageKeys is out of step with the game's key codes");
        }
        // an item's name and lines in the band's glass, wherever the band's look is on (SPEC §57.9): the game's own tooltip,
        // on the two sprites of the style awaken:glass. A stack that brings its own style keeps it.
        bus.addListener(net.neoforged.neoforge.client.event.RenderTooltipEvent.Texture.class, e -> {
            if (e.getOriginalTexture() == null && !dev.awaken.core.api.HudState.classic()) e.setTexture(GLASS_TIP);
        });
        bus.addListener(RenderGuiLayerEvent.Pre.class, e -> {
            if (e.getName().equals(net.neoforged.neoforge.client.gui.VanillaGuiLayers.CROSSHAIR)
                    && (Minecraft.getInstance().gui.screen() instanceof HoloStatusScreen || Minecraft.getInstance().gui.screen() instanceof BandStage)) e.setCanceled(true);
        });
        bus.addListener(EventPriority.HIGHEST, RenderGuiLayerEvent.Post.class, HudMotion::post);
        bus.addListener(EventPriority.LOWEST, RenderGuiEvent.Post.class, HudMotion::endFrame);
        bus.addListener(ClientTickEvent.Pre.class, e -> Wrist.tickStart(wristClosing()));
        bus.addListener(ClientTickEvent.Post.class, e -> onTick());
        bus.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class, HudDirector.INSTANCE::onKey);
        bus.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> reset());
        bus.addListener(ClientPlayerNetworkEvent.LoggingIn.class, e -> HoloPipelines.recheck());
        bus.addListener(ClientPlayerNetworkEvent.Clone.class, e -> HoloOthers.clear());
        // E opens the holo inventory in vanilla's place (same screen class underneath, so every container behaviour holds)
        bus.addListener(ScreenEvent.Opening.class, HoloClient::onScreenOpening);
        bus.addListener(PlaySoundEvent.class, HoloAudio::onPlaySound);
        // reported each frame (UiHooks.setFocus); other sources (the Atlas) report beside it
        ProgressionClient.installStatusOpener(HoloClient::statusScreen);
        dev.awaken.progression.client.StatusSections.installCues(HoloAudio::cue); // the band's page, spend, confirm, undo
        WristSlot.init();
    }

    private static void onPayloads(RegisterClientPayloadHandlersEvent e) {
        e.register(HoloNet.Relay.TYPE, (msg, ctx) -> HoloOthers.onRelay(msg));
        e.register(HoloNet.Demo.TYPE, (msg, ctx) -> demo(msg.mode()));
    }

    private static void onLayers(EntityRenderersEvent.AddLayers e) {
        for (PlayerModelType type : e.getSkins()) {
            AvatarRenderer<?> r = e.getPlayerRenderer(type);
            if (r != null) addLayer(r, type);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void addLayer(AvatarRenderer r, PlayerModelType type) {
        r.addLayer(new HoloOthers.Layer(r, type));
    }

    // ---- what K opens ---------------------------------------------------------------------------------------------

    /** The K menu on a page: holo when chosen and the shaders loaded, otherwise the flat screen. */
    public static Screen statusScreen(dev.awaken.progression.client.StatusSections.Tab page, String... focus) {
        // the stage (SPEC §57) unless the old band is asked for; it draws solid where the holo shaders didn't load
        if (!HoloConfig.classicBand) return new BandStage(page, focus);
        if (HoloConfig.statusStyle == HoloConfig.StatusStyle.HOLO && HoloPipelines.ok()) return new HoloStatusScreen(page, focus);
        return new StatusScreen(page, focus);
    }

    static final net.minecraft.resources.Identifier GLASS_TIP = dev.awaken.Awaken.id("glass");

    /** Whether K opens the stage (SPEC §57) rather than the old band: a screen that folds into a place asks first. */
    public static boolean stage() {
        return !HoloConfig.classicBand;
    }

    /**
     * Whether a screen is the band K opens: the stage (SPEC §57), or the old holo or flat band. Every "has the band been
     * opened" check asks here (the Registry's OPEN and STATUS, the starter cards' swap, the first/band tip), so a new
     * band screen can't be missed by one of them again (SPEC §16.4: the stage left "Open your band" up for good).
     */
    public static boolean isBand(@Nullable Screen sc) {
        return sc instanceof BandStage || sc instanceof HoloStatusScreen || sc instanceof StatusScreen;
    }

    static HoloPanel statusPanel() {
        return STATUS;
    }

    /** The panel the wrist belongs to right now (the K menu, the inventory's 3D face, or the wrist demo). */
    static HoloPanel wristPanel() {
        if (STATUS.timeline.active()) return STATUS;
        if (INVENTORY.timeline.active()) return INVENTORY;
        if (DEMO.anchor == HoloPanel.Anchor.WRIST && DEMO.timeline.active()) return DEMO;
        return null;
    }

    static void openStatusPanel() {
        // the old band's own shape: beside you, trailing your view (the stage lands the same panel on the screen)
        STATUS.onScreen = false;
        STATUS.handsOver = false;
        STATUS.w = HoloStatusScreen.W;
        STATUS.h = HoloStatusScreen.H;
        if (!STATUS.timeline.active()) {
            Minecraft mc = Minecraft.getInstance();
            var cam = mc.gameRenderer.mainCamera();
            STATUS.spring.reset(cam.yRot(), cam.xRot());
        }
        openOnWrist(STATUS, INVENTORY, false);
    }

    static void closeStatusPanel() {
        closeIntoWrist(STATUS, false);
    }

    /** The band's stage opened (or was laid out again): its plate's rectangle on the screen, in GUI pixels (SPEC §57). */
    static void openStagePanel(int x, int y, int w, int h) {
        STATUS.w = w;
        STATUS.h = h;
        STATUS.handsOver = true;
        STATUS.landOn(x, y);
        openOnWrist(STATUS, INVENTORY, false);
    }

    static void closeStagePanel() {
        closeIntoWrist(STATUS, false);
    }

    static HoloPanel inventoryPanel() {
        return INVENTORY;
    }

    /** The holo inventory opened (or was laid out again): its rectangle on the screen, in GUI pixels. */
    static void openInventoryPanel(int x, int y, int w, int h) {
        INVENTORY.w = w;
        INVENTORY.h = h;
        INVENTORY.landOn(x, y);
        openOnWrist(INVENTORY, STATUS, true);
    }

    static void closeInventoryPanel() {
        closeIntoWrist(INVENTORY, true);
    }

    /** One forearm at a time: a panel opening stops the other one's fold at once. Sounds only on a real open. */
    private static void openOnWrist(HoloPanel p, HoloPanel other, boolean inventory) {
        if (other.timeline.active()) other.timeline.stop();
        boolean fresh = !p.timeline.active() || p.timeline.closing();
        p.timeline.hold(false);
        p.timeline.open();
        if (fresh) HoloAudio.open(inventory);
    }

    /** Folds a panel back into the band; the hands are vanilla's again from the next tick. */
    private static void closeIntoWrist(HoloPanel p, boolean inventory) {
        p.timeline.hold(false);
        boolean was = p.timeline.active() && !p.timeline.closing();
        p.timeline.close();
        if (!was) return;
        Wrist.handsBack();
        HoloAudio.close(inventory);
    }

    /** Whether E opens the holo inventory: chosen, and the projected look is drawing (its GUI shaders compiled). */
    static boolean holoInventory() {
        // (the look is dark while the band is off the wrist: then E opens vanilla's inventory, where you put it on)
        return HoloConfig.inventoryStyle == HoloConfig.InventoryStyle.HOLO && HoloGuiLook.INSTANCE.enabled();
    }

    /** Vanilla's survival inventory becomes the holo one; creative, other containers and other mods' screens stay. */
    private static void onScreenOpening(ScreenEvent.Opening e) {
        Screen next = e.getNewScreen();
        if (next == null || next.getClass() != InventoryScreen.class || !holoInventory()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.hasInfiniteMaterials()) return;
        e.setNewScreen(new HoloInventoryScreen(mc.player));
    }

    private static boolean wristClosing() {
        HoloPanel w = wristPanel();
        return w != null && w.anchor == HoloPanel.Anchor.WRIST && w.timeline.closing();
    }

    static void pressFlash(double x, double y) {
        STATUS.flashX = (float) x;
        STATUS.flashY = (float) y;
        STATUS.flashMs = 0;
    }

    static List<HoloRender.Draw> draws() {
        return DRAWS;
    }

    static long frame() {
        return frame;
    }

    private static double focus() {
        float f = Math.max(STATUS.timeline.focus(), INVENTORY.timeline.focus());
        if (DEMO.anchor == HoloPanel.Anchor.WRIST) f = Math.max(f, DEMO.timeline.focus());
        return Math.max(f, HoloTimeline.easeInOut(readFocus));
    }

    private static final Object FOCUS_OWNER = new Object();

    /** A projected reading screen (the first-power choice) is open: 0..1, eased over 300 ms each way. */
    private static float readFocus;

    private static void easeReadFocus(float dt) {
        boolean reading = Minecraft.getInstance().gui.screen() instanceof dev.awaken.signal.client.ReadingScreen
                && dev.awaken.signal.client.HudLook.holo();
        readFocus = reading ? Math.min(1f, readFocus + dt / 0.3f) : Math.max(0f, readFocus - dt / 0.3f);
    }

    // ---- per tick and per frame -----------------------------------------------------------------------------------

    private static void onTick() {
        HoloConfig.refresh();
        STATUS.sizeStep = HoloConfig.bandSize.step; // the Band size setting (SPEC §30.6)
        CalmHud.tick();
        Glance.tick();
        HudDirector.INSTANCE.tick();
        HoloBoot.tick();
        Minecraft m0 = Minecraft.getInstance();
        // the band came off with the K menu open: the menu has nothing to stand on
        if (m0.player != null && !dev.awaken.core.api.HoloBand.worn(m0.player)
                && isBand(m0.gui.screen())) m0.gui.setScreen(null);
        Wrist.tickEnd(wristClosing());
        // tell the server which panel the wrist shows (it relays to whoever can see us, at most 4 a second)
        HoloKind want = HoloScene.mapOpen() ? HoloKind.MAP : opening(STATUS) ? HoloKind.STATUS : opening(INVENTORY) ? HoloKind.INVENTORY
                : DEMO.anchor == HoloPanel.Anchor.WRIST && opening(DEMO) ? HoloKind.STATUS : HoloKind.NONE;
        Minecraft mc = Minecraft.getInstance();
        if (want != sent && mc.getConnection() != null && mc.getConnection().hasChannel(HoloNet.State.TYPE)) {
            ClientPacketDistributor.sendToServer(new HoloNet.State(want.id));
            sent = want;
        }
    }

    private static boolean opening(HoloPanel p) {
        return p.timeline.active() && !p.timeline.closing();
    }

    private static void onExtract(ExtractLevelRenderStateEvent e) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0.016f : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        frame++;
        CameraRenderState cam = e.getRenderState().cameraRenderState;
        ViewMath.update(cam);
        HudMotion.update(cam.yRot, cam.xRot, dt);
        CalmHud.frame(dt * 1000f);
        HudDirector.INSTANCE.frame(dt * 1000f);
        Glance.frame(dt * 1000f);
        HoloOthers.advance(dt * 1000f);
        easeReadFocus(dt);
        UiHooks.setFocus(FOCUS_OWNER, (float) focus());
        boolean reduced = HoloConfig.reducedMotion;
        if (demoMode != 0) HoloDemo.record(DEMO);
        for (HoloRender.Draw d : DRAWS) {
            HoloPanel p = d.p;
            p.timeline.advance(dt * 1000f);
            if (p.flashMs >= 0) p.flashMs += dt * 1000f;
            if (p.flashMs > 400) p.flashMs = -1;
            p.spring.follow(cam.yRot, cam.xRot, dt, reduced);
            if (!HoloRender.visible(p)) {
                p.drawn = false;
                continue;
            }
            p.thirdPerson = !Minecraft.getInstance().options.getCameraType().isFirstPerson();
            p.animate(reduced);
            float grow = p.anchor == HoloPanel.Anchor.WRIST ? p.timeline.grow(reduced) : 1f;
            wristView(p, WRIST);
            p.place(grow, WRIST);
        }
        if (demoMode == 2 && !DEMO.timeline.active()) demoMode = 0;
    }

    /** Just above the wrist device, as a point in the level's view space (the hand pass has its own field of view). */
    private static void wristView(HoloPanel p, Vector3f out) {
        Minecraft mc = Minecraft.getInstance();
        int side = mc.player != null && mc.player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? 1 : -1;
        Wrist.emitter(Math.min(1f, p.timeline.arm()), side, out);
        float k = ViewMath.tanY / ViewMath.tanYHand;
        out.x *= k;
        out.y *= k;
    }

    // ---- demo and autopilot ---------------------------------------------------------------------------------------

    static void demo(int mode) {
        demoMode = mode;
        if (mode == 0) {
            DEMO.timeline.hold(false);
            if (DEMO.anchor == HoloPanel.Anchor.VIEW) {
                DEMO.timeline.stop();
                DEMO.anchor = HoloPanel.Anchor.WRIST;
            } else {
                DEMO.timeline.close();
            }
            return;
        }
        if (mode == 2) {
            Minecraft mc = Minecraft.getInstance();
            var cam = mc.gameRenderer.mainCamera();
            DEMO.spring.reset(cam.yRot(), cam.xRot());
        }
        HoloDemo.show(DEMO, mode);
    }

    /**
     * Autopilot {@code holo ...} lines: {@code demo 0|1|2}, {@code at <ms>} (freeze the open panel's timeline at a
     * moment along the K menu's choreography; the inventory plays it 2.5× faster), {@code run}, {@code close},
     * {@code hud off|subtle|full}, {@code log}; {@code inv open|click <slot> [shift]|book|close|style holo|vanilla|auto}
     * (E's screen, a click on a menu slot or the recipe key through its input path, closing it, its style),
     * {@code fade on|off|idle} (the tier-1 HUD fade, {@code idle}: as if nothing had happened for a while).
     */
    public static String autopilot(String args) {
        String[] a = args.trim().split("\\s+");
        HoloPanel p = STATUS.timeline.active() ? STATUS : INVENTORY.timeline.active() ? INVENTORY : DEMO;
        switch (a[0]) {
            case "demo" -> demo(Integer.parseInt(a[1]));
            case "at" -> {
                p.timeline.seek(Float.parseFloat(a[1]));
                p.timeline.hold(true);
            }
            case "run" -> p.timeline.hold(false);
            case "close" -> {
                p.timeline.hold(false);
                Minecraft mc = Minecraft.getInstance();
                if (p == STATUS) mc.gui.setScreen(null);
                else if (p == INVENTORY && mc.player != null) mc.player.closeContainer();
                else p.timeline.close();
            }
            case "wrist" -> { // wrist [shift|pick]: a click on the wrist slot of the open inventory, as a player's;
                // pick: the band picked up from wherever it is in the inventory
                if (a.length > 1 && a[1].equals("pick")) return WristSlot.devPickBand();
                return WristSlot.devClickWrist(a.length > 1 && a[1].equals("shift"));
            }
            case "inv" -> {
                Minecraft mc = Minecraft.getInstance();
                switch (a[1]) {
                    case "open" -> { // what E does (Minecraft.handleKeybinds); the Opening swap decides holo or vanilla
                        if (mc.player == null) return "no player";
                        mc.gui.setScreen(new InventoryScreen(mc.player));
                        return "opened " + mc.gui.screen().getClass().getSimpleName();
                    }
                    case "click" -> { // click <menu slot> [shift]: through the screen's own input path
                        if (mc.gui.screen() instanceof InventoryScreen plain && !(plain instanceof HoloInventoryScreen)) {
                            return WristSlot.devClickSlot(plain, Integer.parseInt(a[2]), a.length > 3 && a[3].equals("shift"));
                        }
                        if (!(mc.gui.screen() instanceof HoloInventoryScreen inv)) return "no holo inventory";
                        return inv.autopilotClick(Integer.parseInt(a[2]), a.length > 3 && a[3].equals("shift"));
                    }
                    case "book" -> {
                        if (!(mc.gui.screen() instanceof HoloInventoryScreen inv)) return "no holo inventory";
                        return inv.autopilotBook();
                    }
                    case "close" -> { // vanilla's own close, holo or not (E and Esc do the same)
                        if (mc.player != null) mc.player.closeContainer();
                    }
                    case "style" -> {
                        HoloConfig.forcedInventory = a[2].equals("auto") ? null
                                : HoloConfig.InventoryStyle.valueOf(a[2].toUpperCase(java.util.Locale.ROOT));
                        HoloConfig.refresh();
                    }
                    default -> {
                        return "unknown holo inv line: " + args;
                    }
                }
            }
            case "fade" -> {
                switch (a[1]) {
                    case "idle" -> CalmHud.idleNow();
                    case "auto" -> HoloConfig.forcedHudFade = null;
                    default -> HoloConfig.forcedHudFade = a[1].equals("on");
                }
                HoloConfig.refresh();
                return String.format(java.util.Locale.ROOT, "hud fade %s alpha=%.2f", HoloConfig.hudFade ? "on" : "off", CalmHud.alpha());
            }
            case "screen" -> { // screen clear|clear_crosshair|classic|auto: the clear screen's setting, for tours
                HoloConfig.forcedScreen = a[1].equals("auto") ? null
                        : dev.awaken.core.api.HudState.Screen.valueOf(a[1].toUpperCase(java.util.Locale.ROOT));
                HoloConfig.refresh();
                return "screen " + HoloConfig.screen;
            }
            case "fight" -> { // fight on|off: as if a fight had just started (or ended long ago)
                HudDirector.INSTANCE.forceFight(a[1].equals("on"));
                return "fighting " + HudDirector.INSTANCE.fighting();
            }
            case "hud" -> {
                HoloConfig.forcedHudMotion = HoloConfig.HudMotion.valueOf(a[1].toUpperCase(java.util.Locale.ROOT));
                HoloConfig.refresh();
            }
            case "classic" -> { // classic on|off|auto: the K menu as it was before the stage (SPEC §57)
                HoloConfig.forcedClassicBand = a[1].equals("auto") ? null : a[1].equals("on");
                HoloConfig.refresh();
            }
            case "peek" -> HoloOthers.peekSelf = a[1].equals("on");
            case "glow" -> HoloRender.glowOn = a[1].equals("on");
            case "tex" -> HoloDemo.showTexture = a[1].equals("on");
            case "style" -> { // style holo|flat|auto: the projected look on or off (K menu, System cards, first power)
                HoloConfig.forcedStyle = a[1].equals("auto") ? null : HoloConfig.StatusStyle.valueOf(a[1].toUpperCase(java.util.Locale.ROOT));
                HoloConfig.refresh();
            }
            case "arm" -> Wrist.forcedSkin = switch (a[1]) {
                case "slim" -> net.minecraft.client.resources.DefaultPlayerSkin.get(new java.util.UUID(0, 6));
                case "wide" -> net.minecraft.client.resources.DefaultPlayerSkin.get(new java.util.UUID(0, 15));
                default -> null;
            };
            case "clicktab" -> {
                // click a tab through the real input path: project its centre to the screen, then click there
                if (!(Minecraft.getInstance().gui.screen() instanceof HoloStatusScreen screen)) return "no holo screen";
                float[] gui = new float[2];
                if (!screen.tabCentreOnScreen(Integer.parseInt(a[1]), gui)) return "tab not on screen";
                var ev = new net.minecraft.client.input.MouseButtonEvent(gui[0], gui[1], new net.minecraft.client.input.MouseButtonInfo(1, 0));
                screen.mouseClicked(ev, false);
                return String.format(java.util.Locale.ROOT, "clicked %.1f,%.1f -> tab %s", gui[0], gui[1], screen.tab());
            }
            case "log" -> {
                org.joml.Vector3f c = new org.joml.Vector3f();
                p.pose.transformPosition(p.w / 2f, p.h / 2f, 0, c);
                return String.format(java.util.Locale.ROOT, "hud dx=%.2f dy=%.2f lag=%.2f/%.2f ppu=%d t=%.0f sx=%.3f sy=%.3f grow=%.2f edges=%.2f "
                        + "glass=%.2f beam=%.2f wrist=%s centre(world-rel)=%s anchor=%s", HudMotion.dx(), HudMotion.dy(),
                        p.spring.yaw(), p.spring.pitch(), p.ppu, p.timeline.ms(), p.sx, p.sy, p.timeline.grow(HoloConfig.reducedMotion),
                        p.edgeAlpha, p.glassAlpha, p.beam, WRIST, c, p.anchor)
                        + (p.onScreen ? landing(p) : "");
            }
            default -> {
                return "unknown holo line: " + args;
            }
        }
        return "ok";
    }

    /** Where a landed panel's corners project, against the flat screen's rectangle (they should agree to a pixel). */
    private static String landing(HoloPanel p) {
        float[] a = new float[2], b = new float[2];
        boolean ok = p.project(0, 0, a) & p.project(p.w, p.h, b);
        return String.format(java.util.Locale.ROOT, " landed=%.2f fade=%.2f corners %s(%.2f,%.2f)-(%.2f,%.2f) screen (%.1f,%.1f)-(%.1f,%.1f)",
                p.timeline.landed(), p.fade, ok ? "" : "unprojected ", a[0], a[1], b[0], b[1], p.screenX, p.screenY,
                p.screenX + p.w, p.screenY + p.h);
    }

    private static void reset() {
        UiHooks.setFocus(FOCUS_OWNER, 0f);
        HoloOthers.clear();
        HoloScene.reset();
        demoMode = 0;
        DEMO.timeline.hold(false);
        DEMO.timeline.close();
        sent = HoloKind.NONE;
        CalmHud.reset();
        HudDirector.INSTANCE.reset();
        Vitals.reset();
        Glance.reset();
        HoloBoot.reset();
    }
}
