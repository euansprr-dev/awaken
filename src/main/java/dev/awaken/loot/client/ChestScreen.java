package dev.awaken.loot.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.awaken.loot.ChestLayout;
import dev.awaken.loot.Grade;
import dev.awaken.loot.LootNet;
import dev.awaken.signal.client.Glass;
import dev.awaken.signal.client.GuiCanvas;
import dev.awaken.signal.client.HudLook;
import dev.awaken.signal.client.UiCanvas;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * A graded chest's screen (SPEC §73.2): the prize in its own place, the chest's stacks under it, and below them the bag
 * they go to (the Satchel in a gate, your pockets outside one). A click takes a stack, a right-click one item, Space or
 * the button all of it with the prize last. The world stays in view and the game runs on. The server moves everything
 * and sends the chest back after each take; what the click shows at once is only the item leaving its place.
 */
public final class ChestScreen extends Screen {
    static final int W = ChestLayout.W, CELL = ChestLayout.CELL, COLS = ChestLayout.COLS, PAD = ChestLayout.PAD;
    private static final int WELL = 0x040A16;
    /** Ticks an item takes to fly to the bag, and the gap between flights when everything goes. */
    private static final int FLIGHT = 5, STAGGER = 1;

    private record Flight(ItemStack stack, int fromX, int fromY, int start) {}

    private final BlockPos pos;
    private final Grade grade;
    private List<ItemStack> items;
    private int prize;
    private List<ItemStack> carried;
    private int carriedStacks, stake;
    private boolean satchel, hint;
    /** The Heirloom that rose out of this chest and is the player's already: shown, never taken (SPEC §73.9). */
    private ItemStack kept = ItemStack.EMPTY;
    /** The Twice-Asked Coin can be asked now; and the tick its answer came, for the prize place's flash. */
    private boolean coin, askedCoin;
    private int answered = -1000;
    /** Places the click already emptied on this screen; the server's next list is the truth. */
    private final boolean[] gone = new boolean[64];
    private final List<Flight> flights = new ArrayList<>();
    private int x0, y0, h, rows, opened;
    private boolean closing;

    ChestScreen(LootNet.ChestView v) {
        super(Grade.of(v.grade()).title());
        this.pos = v.pos();
        this.grade = Grade.of(v.grade());
        take(v);
        this.opened = ChestViews.now();
    }

    BlockPos pos() {
        return pos;
    }

    /** The server's list after a take (or the first one). */
    void take(LootNet.ChestView v) {
        items = v.items();
        prize = v.prize();
        carried = v.carried();
        carriedStacks = v.carriedStacks();
        stake = v.stake();
        satchel = v.satchel();
        hint |= v.hint();
        if (!v.kept().isEmpty()) kept = v.kept();
        coin = v.coin();
        if (askedCoin) answered = ChestViews.now();
        askedCoin = false;
        java.util.Arrays.fill(gone, false);
        layout();
    }

    /** The server says nothing is left (or the moment broke off): close once the last flight has landed. */
    void shut() {
        closing = true;
    }

    // ---- layout -------------------------------------------------------------------------------------------------------

    private boolean hasPrize() {
        return grade.great() && prize >= 0 && prize < items.size();
    }

    /** The grid's places in order: every index but the prize's. */
    private int indexAt(int cell) {
        int n = -1;
        for (int i = 0; i < items.size(); i++) {
            if (i == prize && hasPrize()) continue;
            if (++n == cell) return i;
        }
        return -1;
    }

    private int gridCount() {
        return items.size() - (hasPrize() ? 1 : 0);
    }

    /** An Heirloom beside another prize stands in a row of its own; alone, it stands in the prize's place. */
    private boolean keptRow() {
        return !kept.isEmpty() && hasPrize();
    }

    private void layout() {
        rows = ChestLayout.rows(gridCount());
        h = ChestLayout.height(grade.great(), rows, staked(), hint, keptRow(), coin);
        x0 = (width - W) / 2;
        y0 = Math.max(2, (height - h) / 2);
    }

    @Override
    protected void init() {
        layout();
    }

    /** The line under the bag that says what dying costs is there only while something is at stake. */
    private boolean staked() {
        return satchel && stake > 0;
    }

    private int keptY() {
        return y0 + ChestLayout.HEAD;
    }

    private int prizeY() {
        return y0 + ChestLayout.HEAD + (keptRow() ? ChestLayout.KEPT : 0);
    }

    private int gridX() {
        return x0 + PAD;
    }

    private int gridY() {
        return prizeY() + (grade.great() ? ChestLayout.PRIZE : 0);
    }

    private int bagY() {
        return gridY() + rows * CELL + ChestLayout.BAG_HEAD;
    }

    private int buttonY() {
        return bagY() + CELL + (staked() ? ChestLayout.STAKE : 0) + ChestLayout.BUTTON_GAP;
    }

    private int cellAt(double mx, double my) {
        if (mx < gridX() || my < gridY()) return -1;
        int c = (int) ((mx - gridX()) / CELL), r = (int) ((my - gridY()) / CELL);
        return c < COLS && r < rows ? r * COLS + c : -1;
    }

    private boolean overPrize(double mx, double my) {
        return hasPrize() && mx >= gridX() && mx < gridX() + 22 && my >= prizeY() && my < prizeY() + 22;
    }

    private boolean overButton(double mx, double my) {
        return mx >= x0 + PAD && mx < x0 + W - PAD && my >= buttonY() && my < buttonY() + ChestLayout.BUTTON;
    }

    private int coinY() {
        return buttonY() + ChestLayout.BUTTON + (ChestLayout.COIN - ChestLayout.BUTTON);
    }

    private boolean overCoin(double mx, double my) {
        return coin && mx >= x0 + PAD && mx < x0 + W - PAD && my >= coinY() && my < coinY() + ChestLayout.BUTTON;
    }

    private boolean overKept(double mx, double my) {
        if (kept.isEmpty()) return false;
        int y = keptRow() ? keptY() : prizeY();
        return mx >= gridX() && mx < x0 + W - PAD && my >= y && my < y + (keptRow() ? ChestLayout.KEPT - 2 : 22);
    }

    private ItemStack at(int index) {
        return index < 0 || index >= items.size() || index < gone.length && gone[index] ? ItemStack.EMPTY : items.get(index);
    }

    private int left() {
        int n = 0;
        for (int i = 0; i < items.size(); i++) if (!at(i).isEmpty()) n++;
        return n;
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        // the world stays in view
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        super.extractRenderState(g, mx, my, a);
        float k = Math.clamp((ChestViews.now() - opened + a) / 3F, 0F, 1F);
        HudLook.card(g, x0, y0, W, h, grade.colour, k, k, 0F);
        UiCanvas c = GuiCanvas.of(g);

        // the head: the chest's name, its pips and what the grade means
        String title = grade.title().getString();
        HudLook.text(g, font, title, x0 + PAD, y0 + 6, Glass.a(Glass.TITLE, k), false);
        String right = grade.level >= 2 ? grade.pips() : "";
        if (!right.isEmpty()) HudLook.text(g, font, right, x0 + W - PAD - font.width(right), y0 + 6, Glass.a(grade.colour, k), false);

        ItemStack hovered = ItemStack.EMPTY;

        // an Heirloom beside another prize: its own row, lit in the Crowned chest's colour, nothing to take
        if (keptRow()) {
            int kx = gridX(), ky = keptY();
            boolean over = overKept(mx, my);
            c.fill(kx + 1, ky + 1, kx + 19, ky + 19, Glass.a(WELL, 0.62F * k));
            c.outline(kx, ky, 20, 20, Glass.a(Grade.CROWNED.colour, 0.9F * k));
            HudLook.glow(g, kx, ky, 20, 20, Grade.CROWNED.colour, (over ? 0.8F : 0.45F) * k);
            if (k > 0.5F) g.item(kept, kx + 2, ky + 2);
            HudLook.text(g, font, clip(kept.getHoverName().getString(), W - 2 * PAD - 26), kx + 25, ky + 2, Glass.a(Glass.TITLE, k), false);
            HudLook.text(g, font, ChestLayout.KEPT_TAG, kx + 25, ky + 12, Glass.a(Grade.CROWNED.colour, 0.85F * k), false);
            if (over) hovered = kept;
        }

        // the prize, in its own place
        if (grade.great() && !kept.isEmpty() && !hasPrize()) {
            // the Heirloom was the prize: it stands where the prize would, and is theirs already
            int px = gridX(), py = prizeY();
            boolean over = overKept(mx, my);
            c.fill(px + 1, py + 1, px + 21, py + 21, Glass.a(WELL, 0.62F * k));
            c.outline(px, py, 22, 22, Glass.a(Grade.CROWNED.colour, 0.9F * k));
            HudLook.glow(g, px, py, 22, 22, Grade.CROWNED.colour, (over ? 0.9F : 0.5F) * k);
            if (k > 0.5F) g.item(kept, px + 3, py + 3);
            HudLook.text(g, font, clip(kept.getHoverName().getString(), W - 2 * PAD - 28), px + 27, py + 3, Glass.a(Glass.TITLE, k), false);
            HudLook.text(g, font, ChestLayout.KEPT_TAG, px + 27, py + 13, Glass.a(Grade.CROWNED.colour, 0.85F * k), false);
            if (over) hovered = kept;
        } else if (grade.great()) {
            int px = gridX(), py = prizeY();
            ItemStack p = hasPrize() ? at(prize) : ItemStack.EMPTY;
            boolean over = overPrize(mx, my) && !p.isEmpty();
            c.fill(px + 1, py + 1, px + 21, py + 21, Glass.a(WELL, 0.62F * k));
            c.outline(px, py, 22, 22, Glass.a(grade.colour, (p.isEmpty() ? 0.3F : 0.9F) * k));
            // the Coin's answer: the place flashes once as the new prize lands
            float flash = Math.clamp(1F - (ChestViews.now() - answered + a) / 14F, 0F, 1F);
            if (flash > 0F) HudLook.glow(g, px - 2, py - 2, 26, 26, 0xFFFFFF, flash * k);
            if (!p.isEmpty()) {
                HudLook.glow(g, px, py, 22, 22, grade.colour, (over ? 0.9F : 0.5F) * k);
                if (k > 0.5F) {
                    g.item(p, px + 3, py + 3 - (over ? 1 : 0));
                    g.itemDecorations(font, p, px + 3, py + 3 - (over ? 1 : 0));
                }
                String name = clip(p.getHoverName().getString(), W - 2 * PAD - 28);
                HudLook.text(g, font, name, px + 27, py + 3, Glass.a(Glass.TITLE, k), false);
                HudLook.text(g, font, ChestLayout.prizeTag(grade.word().getString()), px + 27, py + 13, Glass.a(grade.colour, 0.85F * k), false);
                if (over) hovered = p;
            } else {
                HudLook.text(g, font, ChestLayout.PRIZE_TAKEN, px + 27, py + 8, Glass.a(Glass.LABEL, 0.6F * k), false);
            }
        }

        // the chest's places
        int over = cellAt(mx, my);
        for (int i = 0; i < COLS * rows; i++) {
            int x = gridX() + (i % COLS) * CELL + 1, y = gridY() + (i / COLS) * CELL + 1;
            c.fill(x, y, x + 16, y + 16, Glass.a(WELL, 0.58F * k));
            c.outline(x - 1, y - 1, 18, 18, Glass.a(Glass.EDGE, 0.22F * k));
            c.hLine(x, x + 15, y, Glass.a(Glass.EDGE, 0.12F * k));
            ItemStack st = at(indexAt(i));
            if (st.isEmpty()) continue;
            boolean on = over == i;
            if (on) {
                hovered = st;
                c.fill(x, y, x + 16, y + 16, Glass.a(Glass.EDGE, 0.26F * k));
                HudLook.glow(g, x - 1, y - 1, 18, 18, Glass.EDGE, 0.6F * k);
            }
            if (k > 0.5F) {
                g.item(st, x, y - (on ? 1 : 0));
                g.itemDecorations(font, st, x, y - (on ? 1 : 0));
            }
        }

        // the bag it all goes to
        int by = bagY();
        String bag = satchel ? ChestLayout.SATCHEL : ChestLayout.POCKETS;
        HudLook.text(g, font, bag, x0 + PAD, by - 10, Glass.a(Glass.EDGE, k), false);
        if (satchel) HudLook.text(g, font, ChestLayout.count(carriedStacks), x0 + PAD + font.width(bag) + 6, by - 10, Glass.a(Glass.LABEL, 0.85F * k), false);
        if (staked()) HudLook.text(g, font, ChestLayout.stake(stake), x0 + PAD, by + CELL + 2, Glass.a(stake == 1 ? Glass.WARN : Glass.AMBER, 0.9F * k), false);
        List<ItemStack> strip = satchel ? carried : hotbar();
        int overBag = my >= by && my < by + CELL && mx >= gridX() ? (int) ((mx - gridX()) / CELL) : -1;
        for (int i = 0; i < COLS; i++) {
            int x = gridX() + i * CELL + 1, y = by + 1;
            c.fill(x, y, x + 16, y + 16, Glass.a(WELL, 0.4F * k));
            c.outline(x - 1, y - 1, 18, 18, Glass.a(Glass.EDGE, 0.14F * k));
            if (i >= strip.size() || strip.get(i).isEmpty()) continue;
            if (k > 0.5F) {
                g.item(strip.get(i), x, y);
                g.itemDecorations(font, strip.get(i), x, y);
            }
            if (overBag == i) hovered = strip.get(i);
        }

        // take it all
        int ty = buttonY();
        boolean any = left() > 0;
        if (k > 0.5F) Glass.button(c, font, ChestLayout.TAKE_ALL, x0 + PAD, ty, W - 2 * PAD, ChestLayout.BUTTON, overButton(mx, my) && any, any, grade.great() ? grade.colour : Glass.EDGE);
        // the Twice-Asked Coin, only while it can be asked: nothing taken yet, and the Coin wound
        if (coin && k > 0.5F) Glass.button(c, font, ChestLayout.ASK_AGAIN, x0 + PAD, coinY(), W - 2 * PAD, ChestLayout.BUTTON, overCoin(mx, my), true, Grade.CROWNED.colour);
        if (hint) HudLook.centered(g, font, ChestLayout.HINT_LINE, x0 + W / 2, ty + ChestLayout.BUTTON + (coin ? ChestLayout.COIN : 0) + 3, Glass.a(Glass.LABEL, 0.8F * k), false);

        // what is in the air
        int now = ChestViews.now();
        for (Flight f : flights) {
            float t = Math.clamp((now - f.start() + a) / FLIGHT, 0F, 1F);
            if (t <= 0F || t >= 1F) continue;
            float e = t * t * (3 - 2 * t);
            int tx = gridX() + Math.min(COLS - 1, Math.max(0, satchel ? Math.min(carried.size(), COLS - 1) : 4)) * CELL + 1, tyy = by + 1;
            g.item(f.stack(), Math.round(f.fromX() + (tx - f.fromX()) * e), Math.round(f.fromY() + (tyy - f.fromY()) * e));
        }

        if (!hovered.isEmpty()) g.setTooltipForNextFrame(font, hovered, mx, my);
    }

    private List<ItemStack> hotbar() {
        List<ItemStack> out = new ArrayList<>(9);
        if (minecraft != null && minecraft.player != null) for (int i = 0; i < 9; i++) out.add(minecraft.player.getInventory().getItem(i));
        return out;
    }

    private String clip(String s, int w) {
        if (font.width(s) <= w) return s;
        return font.plainSubstrByWidth(s, w - font.width("…")) + "…";
    }

    // ---- taking -------------------------------------------------------------------------------------------------------

    private void fly(int index, int delay) {
        ItemStack st = at(index);
        if (st.isEmpty()) return;
        int fx, fy;
        if (index == prize && hasPrize()) {
            fx = gridX() + 3;
            fy = prizeY() + 3;
        } else {
            int cell = 0;
            for (int i = 0; i < index; i++) if (!(i == prize && hasPrize())) cell++;
            fx = gridX() + (cell % COLS) * CELL + 1;
            fy = gridY() + (cell / COLS) * CELL + 1;
        }
        flights.add(new Flight(st.copy(), fx, fy, ChestViews.now() + delay));
    }

    private void ask(int index, boolean one) {
        if (at(index).isEmpty()) return;
        if (!one || at(index).getCount() == 1) {
            fly(index, 0);
            if (index < gone.length) gone[index] = true;
        }
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos, index, one));
        click(1.15F);
    }

    private void askCoin() {
        if (!coin) return;
        coin = false; // one asking: the button goes at once, and the server's answer redraws the chest
        askedCoin = true;
        layout();
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos, LootNet.Ask.AGAIN, false));
        click(1.3F);
    }

    private void all() {
        if (left() == 0) {
            if (!kept.isEmpty()) onClose(); // only the Heirloom was here, and it is theirs already
            return;
        }
        int d = 0;
        for (int i = 0; i < items.size(); i++) {
            if (i == prize && hasPrize() || at(i).isEmpty()) continue;
            fly(i, d);
            d += STAGGER;
            if (i < gone.length) gone[i] = true;
        }
        if (hasPrize() && !at(prize).isEmpty()) {
            fly(prize, d + 2); // the prize last
            if (prize < gone.length) gone[prize] = true;
        }
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos, LootNet.Ask.ALL, false));
        click(0.95F);
    }

    private void click(float pitch) {
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.35F));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean leftBtn = event.button() == InputConstants.MOUSE_BUTTON_LEFT, rightBtn = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (leftBtn || rightBtn) {
            if (overPrize(event.x(), event.y())) {
                ask(prize, rightBtn);
                return true;
            }
            int cell = cellAt(event.x(), event.y());
            if (cell >= 0) {
                int index = indexAt(cell);
                if (index >= 0) ask(index, rightBtn);
                return true;
            }
            if (leftBtn && overButton(event.x(), event.y())) {
                all();
                return true;
            }
            if (leftBtn && overCoin(event.x(), event.y())) {
                askCoin();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) {
            all();
            return true;
        }
        if (minecraft != null && minecraft.options.keyInventory.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        int now = ChestViews.now();
        flights.removeIf(f -> now - f.start() >= FLIGHT);
        if (closing && flights.isEmpty()) onClose();
    }

    @Override
    public void removed() {
        super.removed();
        ClientPacketDistributor.sendToServer(new LootNet.Ask(pos, LootNet.Ask.CLOSED, false));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
