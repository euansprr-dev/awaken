package dev.awaken.hall.client;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The side panel's parts, the same for a weapon and a suit: its frame, the real things a piece takes, the button you hold. */
final class Panel {
    private Panel() {}

    static final float X0 = 1020F, X1 = 1684F, Y0 = 30F, Y1 = 930F, X = X0 + 32F, RIGHT = X1 - 32F, TEXT_W = RIGHT - X;
    static final float HOLD_SECONDS = .6F;
    static final int FORGE_FIRE = 0xFFF2B35F;
    static final int NEEDS_ACROSS = 4;
    static final float NEED_W = TEXT_W / NEEDS_ACROSS, NEED_H = 128F;
    /** The line under the row of materials that says where one comes from. */
    static final float SOURCE_H = 106F;

    record Act(String label, int op, boolean hold, boolean enabled, int key) {}

    /** What goes into the forge: the real item (a group's members in turn, so you know any of them when you find it), the count, its name and where to find it. */
    record Need(ItemStack[] icons, String count, String name, List<FormattedCharSequence> nameLines, boolean ok, String source) {}

    /** Four to a row, but five or six share one rather than spend a second row a full panel can't afford. */
    static int across(int count) {
        return Math.clamp(count, NEEDS_ACROSS, 6);
    }

    /** A need by item or by tag id ("namespace:path"). */
    static Need need(Stage s, boolean tag, String id, String label, int have, int need) {
        return need(s, tag, id, label, have, need, NEEDS_ACROSS);
    }

    /** {@code across} as {@link #across} gives it for the whole row: the name wraps to its cell. */
    static Need need(Stage s, boolean tag, String id, String label, int have, int need, int across) {
        Identifier nid = Identifier.parse(id);
        List<ItemStack> icons = new ArrayList<>(1);
        String name = label;
        if (tag) {
            // vanilla names few of its tags ("tag.item.minecraft.logs" has no words): the path, plainly, as "Logs"
            String key = "tag.item." + nid.getNamespace() + "." + nid.getPath();
            if (name.isEmpty()) name = Language.getInstance().has(key) ? Language.getInstance().getOrDefault(key) : plain(nid.getPath());
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, nid))) icons.add(new ItemStack(h.value()));
        } else {
            Item it = BuiltInRegistries.ITEM.getValue(nid);
            ItemStack stack = new ItemStack(it);
            icons.add(stack);
            if (name.isEmpty()) name = it.getName(stack).getString();
        }
        boolean ok = have >= need;
        String key = tag ? "awaken.source.tag." + nid.getPath()
                : nid.getPath().endsWith("_blueprint") ? "awaken.source.blueprint" : "awaken.source." + nid.getNamespace() + "." + nid.getPath();
        String source = Language.getInstance().has(key) ? Language.getInstance().getOrDefault(key) : "";
        return new Need(icons.toArray(new ItemStack[0]), Math.min(have, need) + "/" + need, name, s.wrap(name, TEXT_W / across - 8F, 2F), ok, source);
    }

    private static String plain(String path) {
        String words = path.replace('_', ' ');
        return words.isEmpty() ? words : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    static float needsHeight(int count) {
        int across = across(count), rows = (count + across - 1) / across;
        return count == 0 ? 0F : 34F + NEED_H * rows + SOURCE_H;
    }

    /** Draws the row of what it takes under its heading; returns the need the pointer is on, or -1. */
    static int needs(Stage s, String heading, List<Need> needs, float y, float mx, float my, boolean live, float time) {
        return needs(s, heading, needs, y, mx, my, live, time, true);
    }

    /** {@code hint} false leaves out the line under the row, for a panel too full to keep it: see {@link #sourceTip}. */
    static int needs(Stage s, String heading, List<Need> needs, float y, float mx, float my, boolean live, float time, boolean hint) {
        int hover = -1;
        s.text(heading, X, y, 3F, Stage.EDGE);
        y += 34F;
        float top = y;
        int across = across(needs.size());
        float cell = TEXT_W / across;
        for (int i = 0; i < needs.size(); i++) {
            Need n = needs.get(i);
            float cx = X + (i % across) * cell, cy = top + (i / across) * NEED_H, mid = cx + cell / 2F;
            if (live && mx >= cx && mx < cx + cell && my >= cy && my < cy + NEED_H) hover = i;
            if (n.icons.length > 0) icon(s, n.icons[(int) (time / 1.2F) % n.icons.length], mid - 32F, cy, 4F);
            s.centre(n.count, mid, cy + 68F, 3F, n.ok ? Stage.GOOD : Stage.BAD);
            for (int l = 0; l < Math.min(2, n.nameLines.size()); l++) {
                FormattedCharSequence line = n.nameLines.get(l);
                s.text(line, mid - s.font.width(line) * s.snap(2F) / 2F, cy + 94F + l * 18F, 2F, n.ok ? Stage.LABEL : Stage.TITLE);
            }
        }
        y = top + (needs.size() + across - 1) / across * NEED_H;
        Need shown = !hint ? null : hover >= 0 ? needs.get(hover) : firstShort(needs);
        if (shown != null) lines(s, s.wrap(shown.source.isEmpty() ? shown.name : shown.source, TEXT_W, 3F), y + 14F, 3, Stage.DIM);
        return hover;
    }

    /** Where the material you point at comes from, over whatever is below the row. Drawn last: it takes a stratum of its own. */
    static void sourceTip(Stage s, Need n, float y) {
        if (n.source.isEmpty()) return;
        List<FormattedCharSequence> text = s.wrap(n.source, TEXT_W, 3F);
        float y1 = y + text.size() * 30F + 20F;
        s.g.nextStratum();
        s.fill(X - 12F, y, RIGHT + 12F, y1, 0xF80A0E16);
        s.outline(X - 12F, y, RIGHT + 12F, y1, 2, 0x707FC3FF);
        lines(s, text, y + 10F, text.size(), Stage.LABEL);
    }

    /** A card by the pointer: the whole sentences behind something said shortly, a paragraph apiece. */
    static void tip(Stage s, List<String> paragraphs, float mx, float my) {
        List<List<FormattedCharSequence>> wrapped = new ArrayList<>(paragraphs.size());
        float tw = 0F, th = 18F - 8F;
        for (String p : paragraphs) {
            List<FormattedCharSequence> lines = s.wrap(p, 520F, 2F);
            wrapped.add(lines);
            for (FormattedCharSequence l : lines) tw = Math.max(tw, s.font.width(l) * s.snap(2F));
            th += lines.size() * 21F + 8F;
        }
        // to the left of the pointer when the right has no room, so it never runs off the sheet
        float tx = mx + 18F + tw + 34F > Stage.W ? Math.max(8F, mx - tw - 42F) : mx + 18F, ty = Math.max(8F, Math.min(my + 20F, Stage.H - th - 8F));
        s.g.nextStratum();
        s.fill(tx, ty, tx + tw + 24F, ty + th, 0xF50F1724);
        s.outline(tx, ty, tx + tw + 24F, ty + th, 1, 0x997FC3FF);
        float y = ty + 10F;
        for (List<FormattedCharSequence> lines : wrapped) {
            for (FormattedCharSequence l : lines) {
                s.text(l, tx + 12F, y, 2F, Stage.TITLE);
                y += 21F;
            }
            y += 8F;
        }
    }

    private static Need firstShort(List<Need> needs) {
        for (Need n : needs) if (!n.ok) return n;
        return null;
    }

    static void frame(Stage s) {
        s.fill(X0, Y0, X1, Y1, 0xE60A0E16);
        s.outline(X0, Y0, X1, Y1, 2, 0x707FC3FF);
        s.fill(X0, Y0, X0 + 64F, Y0 + 3F, Stage.EDGE);
        s.fill(X0, Y0, X0 + 3F, Y0 + 64F, Stage.EDGE);
        s.fill(X1 - 64F, Y1 - 3F, X1, Y1, Stage.EDGE);
        s.fill(X1 - 3F, Y1 - 64F, X1, Y1, Stage.EDGE);
    }

    /** The item itself, as your inventory draws it: {@code n} sheet pixels to one of its 16. */
    static void icon(Stage s, ItemStack icon, float x, float y, float n) {
        if (icon.isEmpty()) return;
        float size = s.snap(n);
        s.g.pose().pushMatrix().translate(x, y).scale(size, size);
        s.g.item(icon, 0, 0);
        s.g.pose().popMatrix();
    }

    static float lines(Stage s, List<FormattedCharSequence> text, float y, int most, int colour) {
        for (int i = 0; i < Math.min(most, text.size()); i++) {
            s.text(text.get(i), X, y, 3F, colour);
            y += 30F;
        }
        return y;
    }

    /** The action a piece is made with: hold to commit, or a click where that setting is on. */
    static final class Hold {
        float amount;

        /** Draws the button; true on the frame the hold completes. */
        boolean draw(Stage s, float y0, float y1, String label, boolean enabled, boolean can, boolean pressed, boolean over, float dt) {
            return draw(s, X, RIGHT, y0, y1, label, enabled, can, pressed, over, dt);
        }

        boolean draw(Stage s, float x0, float x1, float y0, float y1, String label, boolean enabled, boolean can, boolean pressed, boolean over, float dt) {
            boolean fired = false;
            if (!HallConfig.clickToCommit() && pressed && can) {
                int was = (int) (amount * 3F);
                amount += dt / HOLD_SECONDS;
                if ((int) (amount * 3F) > was && amount < 1F) HallSounds.rising((int) (amount * 3F));
                if (amount >= 1F) {
                    amount = 0F;
                    fired = true;
                }
            } else {
                amount = Math.max(0F, amount - dt * 4F);
            }
            s.fill(x0, y0, x1, y1, enabled ? (over ? 0xFF241A10 : 0xFF16120D) : 0xFF10141C);
            if (amount > 0F) {
                float end = x0 + (x1 - x0) * amount;
                s.fill(x0, y0, end, y1, 0xFFB23A08);
                s.fill(Math.max(x0, end - 40F), y0, end, y1, 0xFFFF8A28);
                s.fill(Math.max(x0, end - 6F), y0, end, y1, 0xFFFFF0C0);
            }
            s.outline(x0, y0, x1, y1, 3, enabled ? FORGE_FIRE : 0xFF2A3446);
            s.centre(label, (x0 + x1) / 2F, y0 + (y1 - y0) / 2F - 12F, 3F, enabled ? 0xFFFFE9C4 : Stage.DIM);
            return fired;
        }
    }

    /** "forge it" as the button says it: "Hold to forge it", or "Forge it" where one click does. */
    static String holdLabel(String action) {
        return HallConfig.clickToCommit() ? action.substring(0, 1).toUpperCase(Locale.ROOT) + action.substring(1) : "Hold to " + action;
    }
}
