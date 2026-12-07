package dev.awaken.hall.client;

import dev.awaken.hall.Compare;
import dev.awaken.hearth.Upgrades;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * This one and yours, on one scale (SPEC §52, "The compare"), the same for a suit's piece, a weapon and a pick: each
 * number a bar of segments, the piece's own solid, what you've added in gold on top, empty gold segments for the Temper this
 * one can still take. Green is what this one has over yours underneath; red only where it is simply the weaker piece.
 */
final class Ledger {
    /**
     * One number of both. {@code unit} is what a segment stands for; {@code whole} says the total only (a count of uses);
     * {@code room} what Temper can still add to the one that could be tempered; {@code up} and {@code down} how this one
     * differs, as in "it {has more armour} than yours but {has less toughness}".
     */
    record Measure(String head, double unit, boolean whole, Compare.@Nullable Part here, double room, Compare.@Nullable Part mine, String up, String down) {}

    private static final float X = Panel.X, RIGHT = Panel.RIGHT, LABEL_W = 124F, FIRST_W = 256F, GAP = 18F;
    private static final float HEAD = 22F, ROW = 32F, LINE = 22F, BAR_H = 16F;
    private static final int SOCKET = 0xFF1B2434, MINE = 0xFF7E95B4, MINE_TOP = 0xFFA9BDD8, HERE = 0xFFD3DEEF, HERE_TOP = 0xFFFFFFFF,
            GOOD_TOP = 0xFFC4F5D6, GOLD_TOP = 0xFFFFE6B8;
    private static final int MOST = 14, LEAST = 4;

    private final List<Measure> measures = new ArrayList<>(2);
    private String hereLabel = "", mineLabel = "", shows = "";
    private ItemStack hereIcon = ItemStack.EMPTY, mineIcon = ItemStack.EMPTY;
    private Compare.Verdict verdict = Compare.Verdict.SAME;
    private List<FormattedCharSequence> words = List.of();
    private final List<String> tip = new ArrayList<>(5);
    private float reveal = 1F;
    private boolean pointed;

    void clear() {
        measures.clear();
        words = List.of();
        tip.clear();
    }

    boolean isEmpty() {
        return measures.isEmpty();
    }

    /** The two rows. A row with no numbers (nothing worn, or you carry this very one) is left out. */
    void rows(List<Measure> of, String hereLabel, ItemStack hereIcon, String mineLabel, ItemStack mineIcon) {
        clear();
        measures.addAll(of);
        this.hereLabel = hereLabel;
        this.hereIcon = hereIcon;
        this.mineLabel = mineLabel;
        this.mineIcon = mineIcon;
        String key = hereIcon.getItem() + "/" + mineIcon.getItem();
        if (!key.equals(shows)) {
            shows = key;
            reveal = Stage.calm() ? 1F : 0F;
        }
        boolean both = of.getFirst().here() != null && of.getFirst().mine() != null;
        verdict = both ? Compare.verdict(here(), mine()) : Compare.Verdict.SAME;
    }

    private Compare.Part[] here() {
        Compare.Part[] out = new Compare.Part[measures.size()];
        for (int i = 0; i < out.length; i++) out[i] = measures.get(i).here();
        return out;
    }

    private Compare.Part[] mine() {
        Compare.Part[] out = new Compare.Part[measures.size()];
        for (int i = 0; i < out.length; i++) out[i] = measures.get(i).mine();
        return out;
    }

    /** Underneath, this one is simply the weaker piece: nothing to say about forging it well. */
    boolean weaker() {
        return verdict == Compare.Verdict.WORSE;
    }

    // ---- what it says -------------------------------------------------------------------------------------------------

    /**
     * How the two stand, in a sentence or two. {@code thing} "piece"; {@code how} why yours has more than it is, with the
     * gold word in braces ("you {tempered} it"); {@code then} a last sentence, or "".
     */
    String judged(String thing, String how, String then) {
        Compare.Part[] here = here(), mine = mine();
        double added = 0;
        for (Compare.Part p : mine) added += p.added();
        String line = switch (verdict) {
            case BETTER -> {
                if (!Compare.heldUpByAdding(here, mine)) yield "[A stronger " + thing + " than yours.]";
                boolean ahead = false;
                for (int i = 0; i < here.length; i++) ahead |= mine[i].total() > here[i].total() + .005;
                yield "[A stronger " + thing + ".] " + (ahead ? "Yours is only ahead because " : "Yours only keeps up because ") + how + ".";
            }
            case SAME -> added > .005 ? "Underneath, it's as strong as yours. Yours is ahead because " + how + "." : "As strong as the one you have.";
            case WORSE -> "!A weaker " + thing + " than yours.!";
            case MIXED -> {
                String up = "", down = "";
                for (Measure m : measures) {
                    double d = m.here().own() - m.mine().own();
                    if (d > .005 && up.isEmpty()) up = m.up();
                    if (d < -.005 && down.isEmpty()) down = m.down();
                }
                yield "It " + up + " than yours, but " + down + ".";
            }
        };
        return then.isEmpty() ? line : line + " " + then;
    }

    /** Sets the words: {braces} are gold (what Temper is drawn in), [brackets] green, !marks! red. */
    void say(Stage s, String text) {
        MutableComponent out = Component.empty();
        StringBuilder run = new StringBuilder();
        int colour = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int opens = c == '{' ? Stage.LANTERN : c == '[' ? Stage.GOOD : c == '!' && colour == 0 ? Stage.BAD : 0;
            boolean closes = colour != 0 && (c == '}' || c == ']' || c == '!');
            if (opens == 0 && !closes) {
                run.append(c);
                continue;
            }
            add(out, run, colour);
            colour = closes ? 0 : opens;
        }
        add(out, run, colour);
        words = text.isEmpty() ? List.of() : s.font.split(out, (int) (Panel.TEXT_W / s.snap(2F)));
    }

    private static void add(MutableComponent out, StringBuilder run, int colour) {
        if (run.isEmpty()) return;
        MutableComponent part = Component.literal(run.toString());
        if (colour != 0) part.setStyle(Style.EMPTY.withColor(colour & 0xFFFFFF));
        out.append(part);
        run.setLength(0);
    }

    /** A paragraph of the card that shows while the pointer is on the compare. */
    void note(String paragraph) {
        if (!paragraph.isEmpty()) tip.add(paragraph);
    }

    /** Yours, number by number: what it is, and what has been added. */
    void noteYours(String name) {
        if (measures.isEmpty() || measures.getFirst().mine() == null) return;
        StringBuilder b = new StringBuilder(name).append(": ");
        boolean first = true;
        for (Measure m : measures) {
            Compare.Part p = m.mine();
            if (!first) b.append("; ");
            first = false;
            String head = m.head().toLowerCase(java.util.Locale.ROOT);
            if (m.whole() || Math.abs(p.added()) < .005) b.append(head).append(' ').append(number(p.total(), m.whole()));
            else b.append(head).append(' ').append(number(p.own(), false)).append(" of its own").append(p.added() > 0 ? " and " : " less ")
                    .append(number(Math.abs(p.added()), false)).append(p.added() > 0 ? " added" : "");
        }
        tip.add(b.append('.').toString());
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------

    private int rows() {
        if (measures.isEmpty()) return 0;
        Measure m = measures.getFirst();
        return (m.here() != null ? 1 : 0) + (m.mine() != null ? 1 : 0);
    }

    float height() {
        return measures.isEmpty() ? 0F : HEAD + rows() * ROW + 8F;
    }

    float wordsHeight() {
        return words.isEmpty() ? 0F : words.size() * LINE + 4F;
    }

    /** Draws it with its top at y, the words under it if asked; returns the y below. */
    float draw(Stage s, float y, boolean withWords, float mx, float my, boolean live, float dt) {
        pointed = false;
        if (measures.isEmpty()) return y;
        reveal = Math.min(1F, reveal + dt / .35F);
        float u = 1F - reveal, grown = 1F - u * u * u;
        float h = height() + (withWords ? wordsHeight() : 0F);
        if (live && mx >= X - 8F && mx < RIGHT + 8F && my >= y - 4F && my < y + h - 4F) {
            pointed = true;
            s.fill(X - 8F, y - 4F, RIGHT + 8F, y + h - 4F, 0x222A3A56);
        }
        float colX = X + LABEL_W, rowY = y + HEAD;
        boolean hasHere = measures.getFirst().here() != null, hasMine = measures.getFirst().mine() != null;
        if (hasHere) label(s, hereLabel, hereIcon, rowY, Stage.TITLE);
        if (hasMine) label(s, mineLabel, mineIcon, hasHere ? rowY + ROW : rowY, Stage.LABEL);
        for (int i = 0; i < measures.size(); i++) {
            Measure m = measures.get(i);
            float colW = measures.size() == 1 ? RIGHT - colX : i == 0 ? FIRST_W : RIGHT - colX;
            float numberW = i == 0 ? 94F : 112F, barW = colW - numberW - 8F;
            s.text(m.head(), colX, y, 2F, Stage.EDGE);

            double most = 0;
            if (hasHere) most = Math.max(m.here().own(), m.here().total() + m.room());
            if (hasMine) most = Math.max(most, Math.max(m.mine().own(), m.mine().total() + (hasHere ? 0 : m.room())));
            double unit = m.unit();
            while (Math.ceil(most / unit) > MOST) unit *= 2;
            int cells = (int) Math.max(LEAST, Math.ceil(most / unit - 1e-6));
            Bar bar = new Bar(colX, barW / cells, cells, unit, grown);

            if (hasHere) {
                float top = rowY + 7F;
                Compare.Part p = m.here();
                bar.sockets(s, top);
                double under = hasMine ? Math.min(p.own(), m.mine().own()) : p.own();
                bar.solid(s, top, 0, Math.min(under, p.total()), HERE, HERE_TOP);
                if (hasMine) bar.solid(s, top, under, p.own(), Stage.GOOD, GOOD_TOP);
                if (p.added() > 0) bar.solid(s, top, p.own(), p.total(), Stage.LANTERN, GOLD_TOP);
                // a weaker piece shows only how far short it falls: Temper slots there would muddle the red
                if (verdict != Compare.Verdict.WORSE) bar.hollow(s, top, p.total(), p.total() + m.room(), Stage.LANTERN);
                if (hasMine && verdict == Compare.Verdict.WORSE) bar.hollow(s, top, p.own(), m.mine().own(), Stage.BAD);
                int colour = !hasMine ? Stage.TITLE : p.own() > m.mine().own() + .005 ? Stage.GOOD
                        : verdict == Compare.Verdict.WORSE && p.own() < m.mine().own() - .005 ? Stage.BAD : Stage.TITLE;
                number(s, m, p, colX + barW + 8F, rowY, colour);
            }
            if (hasMine) {
                float ry = hasHere ? rowY + ROW : rowY, top = ry + 7F;
                Compare.Part p = m.mine();
                bar.sockets(s, top);
                bar.solid(s, top, 0, Math.min(p.own(), p.total()), MINE, MINE_TOP);
                if (p.added() > 0) bar.solid(s, top, p.own(), p.total(), Stage.LANTERN, GOLD_TOP);
                else if (p.added() < 0) bar.hollow(s, top, p.total(), p.own(), MINE);
                if (!hasHere) bar.hollow(s, top, p.total(), p.total() + m.room(), Stage.LANTERN);
                number(s, m, p, colX + barW + 8F, ry, Stage.LABEL);
            }
            colX += colW + GAP;
        }
        float below = y + height();
        if (withWords) {
            for (FormattedCharSequence line : words) {
                s.text(line, X, below - 4F, 2F, Stage.LABEL);
                below += LINE;
            }
            below += words.isEmpty() ? 0F : 4F;
        }
        return below;
    }

    /** The card by the pointer; drawn after everything else, since it takes a stratum of its own. */
    void tip(Stage s, float mx, float my) {
        if (pointed && !tip.isEmpty()) Panel.tip(s, tip, mx, my);
    }

    private static void label(Stage s, String label, ItemStack icon, float y, int colour) {
        Panel.icon(s, icon, X, y + 1F, 1.75F);
        s.fitted(label, X + 38F, y + 8F, LABEL_W - 46F, 2F, colour, -1);
    }

    /** "3" with "+1" in gold after it, on one baseline. */
    private static void number(Stage s, Measure m, Compare.Part p, float x, float y, int colour) {
        boolean added = Math.abs(p.added()) >= .005;
        if (m.whole()) {
            s.text(number(p.total(), true), x, y + 4F, 3F, p.added() > .005 ? Stage.LANTERN : colour);
            return;
        }
        String own = number(p.own(), false);
        s.text(own, x, y + 4F, 3F, colour);
        if (!added) return;
        String more = (p.added() > 0 ? "+" : "-") + number(Math.abs(p.added()), false);
        s.text(more, x + s.width(own, 3F) + 6F, y + 4F + 7F * (s.snap(3F) - s.snap(2F)), 2F, p.added() > 0 ? Stage.LANTERN : Stage.DIM);
    }

    private static String number(double v, boolean whole) {
        return whole ? String.format(java.util.Locale.ROOT, "%,d", Math.round(v)) : Upgrades.number(v);
    }

    /** A row of segments; a value fills it from the left, part of a segment for part of a unit. */
    private record Bar(float x, float cell, int cells, double unit, float grown) {
        void sockets(Stage s, float y) {
            for (int i = 0; i < cells; i++) s.fill(x + i * cell, y, x + (i + 1) * cell - 2F, y + BAR_H, SOCKET);
        }

        void solid(Stage s, float y, double from, double to, int colour, int top) {
            for (int i = 0; i < cells; i++) {
                float a = at(i, from), b = at(i, to);
                if (b - a < .5F) continue;
                s.fill(a, y, b, y + BAR_H, colour);
                s.fill(a, y, b, y + 3F, top);
            }
        }

        /** An empty place: its edge in the colour, a breath of it inside. */
        void hollow(Stage s, float y, double from, double to, int colour) {
            for (int i = 0; i < cells; i++) {
                float a = at(i, from), b = at(i, to);
                if (b - a < 1.5F) continue;
                s.fill(a, y, b, y + BAR_H, Stage.argb(colour, .14F));
                s.outline(a, y, b, y + BAR_H, 2, Stage.argb(colour, .75F));
            }
        }

        /** Where a value falls within segment i. */
        private float at(int i, double value) {
            double f = Math.clamp(value * grown / unit - i, 0, 1);
            return x + i * cell + (float) f * (cell - 2F);
        }
    }
}
