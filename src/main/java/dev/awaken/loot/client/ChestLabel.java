package dev.awaken.loot.client;

import dev.awaken.loot.Grade;
import dev.awaken.loot.Heirloom;
import dev.awaken.loot.HeirloomState;
import dev.awaken.loot.GradedChestBlock;
import dev.awaken.signal.client.Glass;
import dev.awaken.signal.client.HudLook;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The chest's label (SPEC §73.2): while the crosshair is on a graded chest within five blocks, its name, its grade's
 * pips, and one line of what it is to you: yours to open, sealed and why, how much is left, emptied; and in company,
 * who has opened theirs. Beside the crosshair, so it never covers the chest. During your own opening it names the prize.
 */
public final class ChestLabel {
    private ChestLabel() {}

    private static final double REACH_SQ = 5.5 * 5.5;
    static final String KEY_LINE = "Crouch and use: turn the Old King's Key", CLEAR_LINE = "Break it to clear it away";
    private static @Nullable BlockPos shown;
    private static int since;

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;
        Font font = mc.font;
        int w = g.guiWidth(), h = g.guiHeight();
        ChestViews.Moment mine = ChestViews.mine();
        if (mine != null) {
            prize(g, font, mine, w, h, dt.getGameTimeDeltaPartialTick(false));
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            shown = null;
            return;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof GradedChestBlock) || mc.player.getEyePosition().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > REACH_SQ) {
            shown = null;
            return;
        }
        if (!pos.equals(shown)) {
            shown = pos.immutable();
            since = ChestViews.now();
        }
        ChestViews.read(pos);
        ChestViews.want(pos);
        Grade grade = GradedChestBlock.grade(state);
        ChestViews.State s = ChestViews.state(pos);
        String title = grade.title().getString();
        String pips = grade.level >= 2 ? grade.pips() : "";
        String word = grade.great() ? grade.word().getString() : "";
        List<String> lines = new ArrayList<>(3);
        int statusColour = Glass.TEXT;
        if (s == null) {
            lines.add("");
        } else if (!s.opened() && !s.sealed().isEmpty()) {
            lines.add("Sealed. " + s.sealed());
            statusColour = Glass.WARN;
            // the Old King's Key, while it is wound (SPEC §73.9)
            if (HeirloomState.ready(Heirloom.KEY)) lines.add(KEY_LINE);
        } else if (!s.opened()) {
            lines.add("Yours to open");
            statusColour = Glass.GOOD;
        } else if (s.left() > 0) {
            lines.add(s.left() + (s.left() == 1 ? " thing left" : " things left"));
            statusColour = Glass.AMBER;
        } else {
            lines.add("Emptied");
            statusColour = Glass.LABEL;
            if (s.breakable()) lines.add(CLEAR_LINE);
        }
        if (s != null) for (String name : s.others()) lines.add(name + " has opened theirs");

        String head = title + (pips.isEmpty() ? "" : "  " + pips) + (word.isEmpty() ? "" : "  " + word);
        int maxW = Math.min(190, w - 16); // a Crowned chest's whole head beside the crosshair at 427 wide
        int cw = Math.min(maxW, font.width(head));
        List<String> wrapped = new ArrayList<>();
        for (String l : lines) {
            if (l.isEmpty()) continue;
            for (var part : font.getSplitter().splitLines(l, maxW, net.minecraft.network.chat.Style.EMPTY)) wrapped.add(part.getString());
        }
        for (String l : wrapped) cw = Math.max(cw, Math.min(maxW, font.width(l)));
        int bw = cw + 12, bh = 8 + 10 + wrapped.size() * 10;
        // right of the crosshair and a little below; flipped when the window is too narrow for that
        int x = w / 2 + 14, y = h / 2 + 8;
        if (x + bw > w - 4) x = w / 2 - 14 - bw;
        x = Math.max(4, Math.min(x, Math.max(4, w - bw - 4)));
        y = Math.max(4, Math.min(y, Math.max(4, h - bh - 4)));
        float k = Math.clamp((ChestViews.now() - since + dt.getGameTimeDeltaPartialTick(false)) / 3F, 0F, 1F);
        HudLook.card(g, x, y, bw, bh, grade.colour, 0.92F * k, k, 0F);
        int tx = x + 6, ty = y + 5;
        HudLook.text(g, font, title, tx, ty, Glass.a(Glass.TITLE, k), false);
        int px = tx + font.width(title);
        if (!pips.isEmpty()) {
            HudLook.text(g, font, "  " + pips, px, ty, Glass.a(grade.colour, k), false);
            px += font.width("  " + pips);
        }
        if (!word.isEmpty() && px + font.width("  " + word) <= x + bw - 6) HudLook.text(g, font, "  " + word, px, ty, Glass.a(grade.colour, 0.9F * k), false);
        for (int i = 0; i < wrapped.size(); i++) {
            boolean status = i == 0;
            float pulse = status && s != null && !s.opened() && !s.sealed().isEmpty() && ChestViews.now() - s.told() < 12
                    ? 0.6F + 0.4F * (float) Math.abs(Math.sin((ChestViews.now() - s.told()) * 0.8)) : 1F;
            HudLook.text(g, font, wrapped.get(i), tx, ty + 11 + i * 10, Glass.a(status ? statusColour : Glass.LABEL, k * pulse), false);
        }
    }

    /** The prize beat: once it has risen, its name is written under the crosshair in the grade's colour. */
    private static void prize(GuiGraphicsExtractor g, Font font, ChestViews.Moment m, int w, int h, float partial) {
        if (m.prize().isEmpty()) return;
        float p = m.progress(partial);
        if (p < 0.8F) return;
        float k = Math.clamp((p - 0.8F) / 0.1F, 0F, 1F);
        Minecraft mc = Minecraft.getInstance();
        BlockState state = mc.level.getBlockState(m.pos());
        int colour = state.getBlock() instanceof GradedChestBlock ? GradedChestBlock.grade(state).colour : Glass.AMBER;
        String name = m.prize().getHoverName().getString();
        int maxW = Math.min(200, w - 16);
        if (font.width(name) > maxW) name = font.plainSubstrByWidth(name, maxW - font.width("…")) + "…";
        int bw = font.width(name) + 16, x = (w - bw) / 2, y = Math.min(h - 40, h / 2 + 26);
        HudLook.card(g, x, y, bw, 18, colour, 0.92F * k, k, 0F);
        HudLook.text(g, font, name, x + 8, y + 5, Glass.a(Glass.TITLE, k), false);
    }
}
