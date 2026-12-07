package dev.awaken.hall.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.awaken.armour.ArmourBonus;
import dev.awaken.armour.ArmourContent;
import dev.awaken.armour.ArmourForge;
import dev.awaken.armour.ArmourInlay;
import dev.awaken.armour.ArmourNow;
import dev.awaken.armour.ArmourSet;
import dev.awaken.armour.FittingStandBlockEntity;
import dev.awaken.armour.Forged;
import dev.awaken.armour.ForgeSong;
import dev.awaken.armour.client.ForgeClient;
import dev.awaken.armour.net.ArmourPayloads;
import dev.awaken.arms.ArmsArmoury;
import dev.awaken.core.api.GearCurve;
import dev.awaken.core.api.GearLive;
import dev.awaken.core.Forces;
import dev.awaken.core.api.Lasting;
import dev.awaken.gear.SetBonus;
import dev.awaken.hall.Compare;
import dev.awaken.hall.HallNet;
import dev.awaken.hearth.Upgrades;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.ArmorType;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One suit, close (SPEC §52): it steps off its terrace and stands turning, each piece named beside it; the same kind at
 * every rank on the left; on the right what the whole suit does, the piece you've picked and the real things it takes.
 */
final class SuitView extends CloseView {
    private static final int KEY_HERO = 7, KEY_LADDER = 8;
    private static final float CX = 598F, CY = 470F, MOST_SCALE = 400F, MOST_TALL = 830F;
    private static final int LADDER_X = 26, LADDER_TOP = 120, LADDER_BOTTOM = 848, RUNG = (LADDER_BOTTOM - LADDER_TOP) / 6, PORTRAIT = 88;
    private static final float X = Panel.X, RIGHT = Panel.RIGHT, TEXT_W = Panel.TEXT_W;
    private static final String[] PIECE = {"Helm", "Cuirass", "Greaves", "Boots"};
    private static final String[] ROLE = {"Light and quick. Armour that gets out of the way.", "Heavy. Takes the hit so you can stay in the fight.",
            "Thin, but your powers run hotter.", "Made for close work and clean counters.", "Taken from a Lord. Each one fights its own way."};
    /** Where each piece's name stands, and the point on the figure (model space) its line runs to. */
    private static final float[][] ZONE = {{838F, 196F}, {385F, 360F}, {838F, 560F}, {385F, 752F}};
    private static final float[][] ANCHOR = {{0F, -.25F, -.28F}, {0F, .32F, -.2F}, {0F, .92F, -.16F}, {0F, 1.38F, -.18F}};
    private static final float ZONE_W = 176F, ZONE_H = 64F;
    private static final int FORGE = 0, MEMORY = 1, TRACK = 2, UNTRACK = 3, LOOKS = 4, CHOOSE = 5, TAKE_ONE = 6, TAKE_ALL = 7;
    private static final float INLAY_SIZE = 52F, INLAY_STEP = 60F, PIECE_H = 46F;
    /** The catalyst chosen to inlay (its Force + 1; 0 none), kept between visits. */
    private static int inlay;

    /** Opened from a step on K > Tasks: the suits it offers are all you can move between, and Choose stands where Track would. */
    interface Choosing {
        boolean chosen(ArmourSet s);

        void choose(ArmourSet s);

        @Nullable ArmourSet step(ArmourSet s, int d);
    }

    private final @Nullable Runnable looks;
    private final @Nullable Choosing choosing;
    ArmourSet set;
    int slot;
    private final float fromX, fromY, fromS;
    private ArmourSet shown;
    private float morph = 1F, bob;
    private long heroVersion, ladderVersion;
    private Placed[] ladder = new Placed[0];
    private long ladderBuilt = -1;
    private ArmourPayloads.@Nullable Offers ladderOffers;
    private final Component[] letter = {Stage.blackletter("E"), Stage.blackletter("D"), Stage.blackletter("C"), Stage.blackletter("B"), Stage.blackletter("A"), Stage.blackletter("S")};

    // the panel: rebuilt only when what it reads changes
    private boolean dirty = true, builtChosen;
    private ArmourPayloads.@Nullable Offers built;
    private @Nullable Component name, pieceName;
    private float nameSize = 4F;
    private String eyebrow = "", madeCount = "", totals = "";
    private final Ledger ledger = new Ledger();
    private List<FormattedCharSequence> blurb = List.of(), why = List.of(), inlayLine = List.of();
    private final List<List<FormattedCharSequence>> special = new ArrayList<>(4), specialSmall = new ArrayList<>(4);
    private final List<Panel.Need> needs = new ArrayList<>(6);
    private int whyColour = Stage.LABEL;
    private Panel.@Nullable Act primary;
    private final List<Panel.Act> subs = new ArrayList<>(3);
    private boolean showInlay;
    private int modes;
    private final int[] states = new int[4];
    /** The pieces of this suit that stand on the stand you're at (SPEC §44.14). */
    private final boolean[] stands = new boolean[4];
    private String prevName = "", nextName = "";

    // what the last frame drew where
    private float primaryY0, primaryY1, subY0, subY1, inlayY = -1F;
    private final float[] subX0 = new float[3], subX1 = new float[3];
    private final Panel.Hold hold = new Panel.Hold();

    SuitView(TerraceLayout.Fig from, int slot, @Nullable Runnable looks, @Nullable Choosing choosing) {
        this.looks = looks;
        this.choosing = choosing;
        this.set = from.set();
        this.shown = set;
        this.slot = slot >= 0 ? slot : firstUseful();
        this.fromX = from.x();
        this.fromY = from.cy();
        this.fromS = from.scale();
        this.yaw = -24F;
        this.vel = 10F;
    }

    private int firstUseful() {
        ArmourPayloads.Offers o = HallClient.suits;
        for (int want : new int[] {SuitState.READY, SuitState.SHORT, SuitState.OVER, SuitState.UNFOUND}) {
            for (int i = 0; i < 4; i++) if (SuitState.of(o, set, i) == want) return i;
        }
        return 1;
    }

    private void select(ArmourSet to) {
        if (to == set) return;
        HallSounds.rank();
        set = to;
        slot = firstUseful();
        dirty = true;
        ladderVersion++;
        hold.amount = 0F;
        if (morph >= 1F) morph = 0F;
    }

    private void pick(int newSlot) {
        slot = Math.floorMod(newSlot, 4);
        dirty = true;
        hold.amount = 0F;
    }

    @Override void step(int dc, int dt) {
        if (choosing != null) {
            ArmourSet to = choosing.step(set, dc);
            if (to != null) select(to);
            return;
        }
        TerraceLayout.Fig f = TerraceLayout.of(set);
        int tier = Math.clamp(f.tier() + dt, 0, HallNet.ROWS - 1), col = Math.floorMod(f.col() + dc, 5);
        if (tier == 0 && col == 4) col = dc > 0 ? 0 : 3; // E has no Lord-forged suit
        ArmourSet to = TerraceLayout.set(col, tier);
        if (to != null) select(to);
    }

    @Override float zoomX() {
        return fromX;
    }

    @Override float zoomY() {
        return fromY;
    }

    @Override int tier() {
        return set.rank.ordinal();
    }

    // ---- what it says -------------------------------------------------------------------------------------------------

    private void rebuild(Stage s, HallNet.Wall w) {
        ArmourPayloads.Offers o = HallClient.suits;
        boolean chosenNow = choosing != null && choosing.chosen(set); // the server's answer to Choose arrives a moment later
        if (!dirty && o == built && chosenNow == builtChosen) return;
        dirty = false;
        built = o;
        builtChosen = chosenNow;
        boolean hidden = SuitState.hidden(o, set);
        modes = 0;
        for (int i = 0; i < 4; i++) {
            states[i] = SuitState.of(o, set, i);
            ArmourPayloads.Offer one = SuitState.offer(o, set, i);
            stands[i] = one != null && (one.flags() & ArmourPayloads.ON_STAND) != 0;
            int mode = states[i] == SuitState.UNFOUND || states[i] == SuitState.NONE ? Placed.SHAPE
                    : !stands[i] && (states[i] == SuitState.SHORT || states[i] == SuitState.OVER) ? Placed.DIM : Placed.FULL;
            modes |= (i == slot ? mode | Placed.MARKED : mode) << i * 4;
        }
        name = Stage.blackletter(hidden ? "Unknown" : set.setName);
        nameSize = 4F;
        while (nameSize > 2F && s.titleWidth(name, nameSize) > TEXT_W) nameSize -= 1F;
        String rank = set.rank.label + " rank";
        eyebrow = hidden ? "Not found · " + rank : set.archetype.label + " · " + rank;
        blurb = s.wrap(hidden ? "A shape on the terraces, nothing more." : ROLE[TerraceLayout.column(set.archetype)], TEXT_W, 3F);

        totals = "";
        madeCount = "";
        ledger.clear();
        special.clear();
        specialSmall.clear();
        needs.clear();
        ArmorType piece = ForgeSong.PIECES[slot];
        ItemStack named = ArmourForge.make(set, piece);
        pieceName = Stage.blackletter(hidden || named.isEmpty() ? PIECE[slot] : named.getHoverName().getString());
        if (!hidden) {
            double armour = 0, tough = 0;
            for (ArmorType p : ForgeSong.PIECES) {
                ItemStack made = ArmourForge.make(set, p);
                armour += ArmourNow.armour(made, p.getSlot());
                tough += ArmourNow.toughness(made, p.getSlot());
            }
            totals = "Whole suit: " + Upgrades.number(armour) + " armour" + (tough > 0 ? ", " + Upgrades.number(tough) + " toughness" : "");
            madeCount = SuitState.count(o, set, SuitState.MADE) + " of 4 made";
            compare(s, piece);
            // the suit's own trick first, the rest as room allows
            List<String> say = new ArrayList<>(4);
            String twist = ArmourBonus.twist(set);
            if (twist != null) say.add("All four: " + twist + ".");
            for (ArmourBonus.Line l : ArmourBonus.lines(set)) {
                String line = (l.pieces() == SetBonus.HALF ? "Two pieces: " : "All four: ") + l.text() + ".";
                if (!say.contains(line)) say.add(line);
            }
            say.sort(java.util.Comparator.comparing(line -> line.startsWith("Two pieces"))); // the whole suit's line is the one that must show
            for (String one : say) {
                special.add(s.wrap(one, TEXT_W, 3F));
                specialSmall.add(s.wrap(one, TEXT_W, 2.5F));
            }
        }
        ArmourPayloads.Offer offer = SuitState.offer(o, set, slot);
        int state = states[slot];
        boolean showNeeds = offer != null && !hidden && state != SuitState.MADE;
        if (showNeeds) for (ArmourPayloads.Need n : offer.needs()) needs.add(Panel.need(s, !n.group().isEmpty(), n.group().isEmpty() ? n.icon() : n.group(), n.label(), n.have(), n.need(), Panel.across(offer.needs().size())));
        showInlay = offer != null && o != null && o.stand() && ForgeSong.inlays(set) && (state == SuitState.READY || state == SuitState.SHORT);
        inlayLine = !showInlay ? List.of() : s.wrap(inlay == 0 ? "No inlay. Pick a catalyst above." : ArmourInlay.line(Forces.Force.values()[inlay - 1]), TEXT_W, 3F);
        actions(s, w, o, offer, hidden, state);
        Stage.say(name.getString() + ". " + eyebrow + ". " + (pieceName == null ? "" : pieceName.getString() + ". ") + SuitState.word(state) + ".");
        TerraceLayout.Fig f = TerraceLayout.of(set);
        prevName = neighbourName(f, -1);
        nextName = neighbourName(f, 1);
    }

    private String neighbourName(TerraceLayout.Fig f, int d) {
        if (choosing != null) {
            ArmourSet to = choosing.step(set, d);
            return to == null ? "" : to.setName;
        }
        int col = Math.floorMod(f.col() + d, f.tier() == 0 ? 4 : 5);
        return TerraceLayout.kind(col);
    }

    /** This piece against the one you wear there, each as what it is and what you've added to it (SPEC §52, "The compare"). */
    private void compare(Stage s, ArmorType piece) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        EquipmentSlot equip = piece.getSlot();
        ItemStack worn = player.getItemBySlot(equip), made = ArmourForge.make(set, piece);
        if (made.isEmpty()) return;
        // one standing on this stand is the very thing you'd put on, Temper and all
        ItemStack stood = stands[slot] ? onStand() : ItemStack.EMPTY;
        ItemStack here = stood.isEmpty() ? made : stood;
        boolean wearing = stood.isEmpty() && !worn.isEmpty() && worn.is(made.getItem());
        boolean bare = worn.isEmpty();

        int mine = Upgrades.temperOf(worn), now = Upgrades.temperOf(here);
        // empty gold: what a good forging gives (or what yours has, if you've taken it further)
        int levels = Math.max(0, Math.max(ForgeSong.Quality.FLAWLESS.temper, mine) - (wearing ? mine : now));
        Compare.Part[] a = wearing ? null : parts(here, equip), b = bare ? null : parts(worn, equip);
        boolean curve = GearCurve.on();
        // from C up a rank's armour is mostly its health (SPEC §74.4); under that the second number is toughness, as it was
        boolean hearts = curve && ((a == null ? 0 : a[2].total()) > 0 || (b == null ? 0 : b[2].total()) > 0);
        int two = hearts ? 2 : 1;
        ledger.rows(List.of(
                new Ledger.Measure("Armour", 1, false, a == null ? null : a[0], curve ? 0 : levels * GearLive.TEMPER_ARMOUR_BEFORE, b == null ? null : b[0], "has more armour", "less armour"),
                new Ledger.Measure(hearts ? "Health" : "Toughness", hearts ? 1 : .5, false, a == null ? null : a[two], curve ? 0 : levels * GearLive.TEMPER_TOUGHNESS_BEFORE, b == null ? null : b[two],
                        hearts ? "gives more health" : "has more toughness", hearts ? "less health" : "less toughness")),
                stood.isEmpty() ? "This one" : "On stand", wearing ? ItemStack.EMPTY : here, "Yours", bare ? ItemStack.EMPTY : worn);

        boolean forgeable = stood.isEmpty() && states[slot] != SuitState.MADE;
        String forging = !forgeable || ledger.weaker() ? "" : "Forge it well and it comes out {tempered}" + (mine > 0 ? " too." : ".");
        if (!bare && Lasting.wornOut(worn)) forging = "Yours is worn out, so it only gives half until it's mended.";
        if (wearing) {
            ledger.say(s, "You're wearing this one. " + (mine > 0 ? "It's at {Temper " + Upgrades.roman(mine) + "}." : "{Temper} can still make it stronger."));
        } else if (bare) {
            ledger.say(s, "[You have nothing on there, so it's all gain.]" + (forging.isEmpty() ? "" : " " + forging));
        } else {
            Forged story = worn.get(ArmourContent.FORGED.get());
            String how = mine > 0 ? "you {tempered} it" : story != null && story.inlayForce() == Forces.Force.FROST ? "of its {inlay}" : "of what's been added to it";
            // a worn piece's Temper is no armour: it takes a share off every blow, so it's said, not drawn in the bars
            boolean says = curve && mine > now && forging.isEmpty() | mine > ForgeSong.Quality.FLAWLESS.temper;
            ledger.say(s, ledger.judged("piece", how, says ? "Yours also has {Temper " + Upgrades.roman(mine) + "}: " + Upgrades.temperGives(worn) + "." : forging));
        }

        if (!bare) ledger.noteYours(worn.getHoverName().getString() + (mine > 0 ? ", Temper " + Upgrades.roman(mine) : ""));
        if (curve && !bare && mine > 0) ledger.note("Its Temper gives you " + Upgrades.temperGives(worn) + ".");
        if (hearts) ledger.note("Toughness: " + (a == null ? "" : Upgrades.number(a[1].total()) + (bare ? "" : " against ")) + (bare ? "" : Upgrades.number(b[1].total()) + " on yours") + ".");
        ledger.note(Upgrades.temperWhat(made));
        ledger.note("Forging it well gives it some from the start: Fine is Temper I, Masterwork II, Flawless III.");
        ledger.note("A Forge at your Hearth can take it further, up to " + Upgrades.roman(Upgrades.MAX_TEMPER) + ".");
        if (!bare && !wearing && worn.isEnchanted()) ledger.note("Yours is enchanted. A new one comes without.");
    }

    /** A worn piece's armour, toughness and health: its own, what's on it, and half of both once it's worn out. */
    private static Compare.Part[] parts(ItemStack stack, EquipmentSlot equip) {
        Compare.Part armour = Compare.of(stack, Attributes.ARMOR, equip, 0), tough = Compare.of(stack, Attributes.ARMOR_TOUGHNESS, equip, 0);
        Forged story = stack.get(ArmourContent.FORGED.get());
        if (story != null && story.inlayForce() == Forces.Force.FROST) tough = tough.plus(ArmourInlay.FROST_TOUGHNESS);
        double share = Lasting.wornOut(stack) ? Lasting.WORN_OUT_SHARE : 1;
        // a rank's health isn't halved by wear
        return new Compare.Part[] {armour.times(share), tough.times(share), Compare.of(stack, Attributes.MAX_HEALTH, equip, 0)};
    }

    private ItemStack onStand() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(HallClient.standPos()) instanceof FittingStandBlockEntity stand ? stand.suit(slot) : ItemStack.EMPTY;
    }

    private void actions(Stage s, HallNet.Wall w, ArmourPayloads.@Nullable Offers o, ArmourPayloads.@Nullable Offer offer, boolean hidden, int state) {
        primary = null;
        subs.clear();
        whyColour = Stage.LABEL;
        String line = "";
        boolean atStand = o != null && o.stand();
        boolean byHand = ForgeSong.byHand(set);
        String place = o == null ? "" : byHand ? o.hand() : o.place();
        boolean tracked = SuitState.tracked(o, set);
        if (hidden) {
            line = patternWhere();
        } else if (state == SuitState.MADE) {
            line = SuitState.count(o, set, SuitState.MADE) == 4 ? "You have the whole suit." : "You have this piece.";
            whyColour = Stage.GOOD;
            if (looks != null) subs.add(new Panel.Act("Your looks", LOOKS, false, true, InputConstants.KEY_L));
        } else if (state == SuitState.OVER) {
            line = set.setName + " opens at level " + ArmsArmoury.LEVEL[set.rank.ordinal()] + ". You are level " + w.level() + ".";
        } else if (!atStand) {
            line = "Take this to a Fitting Stand to make it.";
        } else {
            String busy = HallClient.busy;
            boolean can = offer != null && (offer.flags() & ArmourPayloads.CAN) != 0 && busy == null;
            String piece = PIECE[slot].toLowerCase(Locale.ROOT);
            primary = new Panel.Act("forge the " + piece, FORGE, true, can, 0);
            if (offer != null && (offer.flags() & ArmourPayloads.FROM_MEMORY) != 0)
                subs.add(new Panel.Act("From memory", MEMORY, false, can, InputConstants.KEY_M));
            ArmourSet held = TerraceView.held(o);
            if (busy != null) line = busy + " is forging here. Come back when the piece is done, or help at the anvil while it's shaped.";
            // a stand builds one suit at a time (SPEC §44.14): while another stands on it, this one waits
            else if (held != null && held != set) line = "This stand is holding " + held.setName + ". Take it off the stand and you can build this one here.";
            else if (stands[slot]) {
                line = "Your " + piece + (slot >= 2 ? " are" : " is") + " on the stand.";
                whyColour = Stage.LANTERN;
            } else if (state == SuitState.SHORT) line = stillNeeds(offer);
            else if (!place.isEmpty()) line = place;
        }
        if (choosing != null) {
            boolean on = choosing.chosen(set);
            subs.add(0, new Panel.Act(on ? "Your choice" : "Choose this one", CHOOSE, false, !on, InputConstants.KEY_RETURN));
        } else if (!hidden && state != SuitState.MADE) {
            // with the stand's two actions beside it the row is tight: the shorter word for letting a track go
            String stop = atStand && TerraceView.held(o) == set ? "Untrack" : "Stop tracking";
            subs.add(0, new Panel.Act(tracked ? stop : "Track it", tracked ? UNTRACK : TRACK, false, true, dev.awaken.holo.ui.StageKeys.TRACK));
        }
        // what stands on the stand is taken from the suit itself: this piece, or all of it. The stand is free for another
        // suit once the last piece is off (Euan, 11 Nov; it was a line in the corner of the terraces).
        if (atStand && TerraceView.held(o) == set && subs.size() < 3) {
            int n = TerraceView.stood(o);
            if (stands[slot]) subs.add(new Panel.Act("Take it", TAKE_ONE, false, true, 0));
            if (n > 0 && (n > 1 || !stands[slot]) && subs.size() < 3) subs.add(new Panel.Act(n == 1 ? "Take it off" : "Take all " + n, TAKE_ALL, false, true, 0));
        }
        why = line.isEmpty() ? List.of() : s.wrap(line, TEXT_W, 3F);
    }

    private String patternWhere() {
        return set.archetype == dev.awaken.armour.Archetype.LORD
                ? "You haven't found this pattern. A " + set.rank.label + "-rank gate's Lord carries it."
                : "You haven't found this pattern. " + set.rank.label + "-rank gate creatures carry the patterns: the strong ones sometimes, their Lords always.";
    }

    private static String stillNeeds(ArmourPayloads.@Nullable Offer offer) {
        if (offer == null) return "";
        List<String> parts = new ArrayList<>(3);
        for (ArmourPayloads.Need n : offer.needs()) {
            if (n.have() < n.need()) {
                String label = n.label();
                int cut = label.indexOf(" (");
                parts.add(n.need() - n.have() + " more " + (cut > 0 ? label.substring(0, cut) : label));
            }
        }
        return parts.isEmpty() ? "" : "Still needs " + String.join(", ", parts) + ".";
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------

    @Override void draw(Stage s, HallNet.Wall w, float dt, float time, double mouseX, double mouseY) {
        rebuild(s, w);
        float e = eased(), mx = s.sx(mouseX), my = s.sy(mouseY);
        int glow = Stage.RANK[set.rank.ordinal()];
        s.glow(CX, CY, 720F, 620F, glow, .30F * e);
        s.glow(CX, CY, 170F, 620F, glow, .28F * e);
        hero(s, dt, time);
        if (fly <= .15F) return;
        float slide = (1F - e) * (1F - e);
        s.g.nextStratum();
        drawZones(s, slide, mx, my);
        if (choosing == null) drawLadder(s, -180F * slide);
        drawPanel(s, 720F * slide, mx, my, dt, time);
        drawFoot(s, slide);
    }

    private float heroScale() {
        float[] b = TerraceLayout.bounds(shown);
        return Math.min(MOST_SCALE, MOST_TALL / Math.max(.5F, b[1] - b[0]));
    }

    /** Stage y for the figure's middle, so the whole of it, horns and all, is centred. */
    private float heroMid(float scale) {
        float[] b = TerraceLayout.bounds(shown);
        return CY + (.5F - (b[0] + b[1]) / 2F) * scale;
    }

    private void hero(Stage s, float dt, float time) {
        spin(dt);
        if (morph < 1F) {
            morph = Math.min(1F, morph + dt / .3F);
            if (morph >= .5F) shown = set;
        } else {
            shown = set;
        }
        bob = (float) Math.sin(time * .9F) * 5F;
        float e = eased(), aim = heroScale(), size = fromS + (aim - fromS) * e, mid = heroMid(aim);
        float alpha = morph >= 1F ? 1F : morph < .5F ? 1F - morph * 2F : morph * 2F - 1F;
        float shownYaw = -24F + (yaw + 24F) * (closing ? e : Math.min(1F, fly * 3F));
        heroVersion++;
        Placed p = Placed.suit(shown, fromX + (CX - fromX) * e, fromY + (mid + bob - fromY) * e, 0F, size, shownYaw, -4F, shown == set ? modes : Placed.all(Placed.FULL), alpha);
        s.g.submitPictureInPictureRenderState(new PicState(KEY_HERO, 0, 0, Stage.W, Stage.H, s.rps, heroVersion, new Placed[] {p},
                RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA, -1, s.g.pose()));
    }

    private void drawZones(Stage s, float slide, float mx, float my) {
        var g = s.g;
        float scale = heroScale(), mid = heroMid(scale) + bob;
        float r = (float) Math.toRadians(yaw), c = (float) Math.cos(r), sn = (float) Math.sin(r);
        for (int i = 0; i < 4; i++) {
            float zx = ZONE[i][0] + (i % 2 == 0 ? 80F : -80F) * slide, zy = ZONE[i][1];
            boolean left = i % 2 == 1, on = i == slot;
            boolean over = fly >= 1F && zoneAt(mx, my) == i;
            float[] a = ANCHOR[i];
            float ax = CX + (a[0] * c + a[2] * sn) * scale, ay = mid + (a[1] - .5F) * scale;
            float lx = left ? zx + 6F : zx - 6F, ly = zy + 16F;
            int colour = on ? Stage.EDGE : 0x667FC3FF;
            s.ray(lx, ly, ax, ay, on ? 2F : 1F, colour);
            s.fill(ax - 4F, ay - 4F, ax + 4F, ay + 4F, on ? Stage.EDGE : 0x887FC3FF);
            int title = on ? Stage.LANTERN : over ? Stage.TITLE : Stage.LABEL;
            String word = stands[i] ? "On the stand" : SuitState.word(states[i]);
            int wordColour = stands[i] ? Stage.LANTERN : SuitState.colour(states[i]);
            float wide = Math.max(s.width(PIECE[i], 3F), s.width(word, 2F)), boxX = left ? zx - wide - 8F : zx - 8F;
            s.fill(boxX, zy - 6F, boxX + wide + 16F, zy + 54F, 0xB8060A12); // a wide pauldron can turn under the label
            if (left) {
                s.right(PIECE[i], zx, zy, 3F, title);
                s.right(word, zx, zy + 32F, 2F, wordColour);
            } else {
                s.text(PIECE[i], zx, zy, 3F, title);
                s.text(word, zx, zy + 32F, 2F, wordColour);
            }
        }
        g.nextStratum();
    }

    private int zoneAt(float x, float y) {
        for (int i = 0; i < 4; i++) {
            float zx = i % 2 == 1 ? ZONE[i][0] - ZONE_W : ZONE[i][0];
            if (x >= zx && x < zx + ZONE_W && y >= ZONE[i][1] - 6F && y < ZONE[i][1] - 6F + ZONE_H) return i;
        }
        return -1;
    }

    private static float rungY(int t) {
        return LADDER_BOTTOM - RUNG * (t + .5F);
    }

    private void drawLadder(Stage s, float dx) {
        var g = s.g;
        ArmourPayloads.Offers o = HallClient.suits;
        g.pose().pushMatrix().translate(dx, 0F);
        if (ladderBuilt != ladderVersion || ladderOffers != o) buildLadder(o);
        g.submitPictureInPictureRenderState(new PicState(KEY_LADDER, 0, LADDER_TOP, LADDER_X + PORTRAIT + 8, LADDER_BOTTOM, s.rps, ladderVersion + (o == null ? 0 : o.hashCode()), ladder,
                RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA, -1, g.pose()));
        g.nextStratum();
        int col = TerraceLayout.of(set).col(), at = set.rank.ordinal();
        for (int t = 0; t < HallNet.ROWS; t++) {
            if (TerraceLayout.set(col, t) == null) continue;
            float y = rungY(t);
            int colour = 0xFF000000 | Stage.RANK[t];
            s.title(letter[t], LADDER_X + PORTRAIT + 6F, y - 26F, 2F, t == at ? colour : Stage.argb(Stage.RANK[t], .55F));
            if (t == at) s.fill(LADDER_X - 14F, y - 40F, LADDER_X - 10F, y + 40F, colour);
        }
        g.pose().popMatrix();
    }

    private void buildLadder(ArmourPayloads.@Nullable Offers o) {
        ladderBuilt = ladderVersion;
        ladderOffers = o;
        int col = TerraceLayout.of(set).col(), at = set.rank.ordinal();
        List<Placed> out = new ArrayList<>(6);
        for (int t = 0; t < HallNet.ROWS; t++) {
            ArmourSet other = TerraceLayout.set(col, t);
            if (other == null) continue;
            boolean hidden = SuitState.hidden(o, other);
            float scale = PORTRAIT * .96F / 2F / Math.max(1F, (TerraceLayout.bounds(other)[1] - TerraceLayout.bounds(other)[0]) / 2F);
            out.add(Placed.suit(other, LADDER_X + PORTRAIT / 2F, rungY(t), 0F, scale, -24F, -4F, Placed.all(hidden ? Placed.SHAPE : Placed.FULL), t == at ? 1F : .78F));
        }
        ladder = out.toArray(new Placed[0]);
    }

    private void drawPanel(Stage s, float dx, float mx, float my, float dt, float time) {
        var g = s.g;
        g.pose().pushMatrix().translate(dx, 0F);
        Panel.frame(s);
        g.nextStratum();
        int colour = 0xFF000000 | Stage.RANK[set.rank.ordinal()];
        float y = Panel.Y0 + 22F;
        s.text(eyebrow, X, y, 3F, colour);
        s.right(madeCount, RIGHT, y, 3F, Stage.LABEL);
        y += 36F;
        float wide = s.titleWidth(name, nameSize);
        s.glow(X + wide / 2F, y + 12F * nameSize, wide / 2F + 40F, 22F * nameSize, Stage.RANK[set.rank.ordinal()], .22F);
        s.title(name, X, y, nameSize, Stage.TITLE);
        y += 26F * nameSize + 4F;
        if (totals.isEmpty() || special.isEmpty()) y = Panel.lines(s, blurb, y, 2, Stage.LABEL) + 12F;
        if (!totals.isEmpty()) {
            s.fitted(totals, X, y, TEXT_W, 3F, Stage.EDGE, -1);
            y += 36F;
        }

        float bottom = Panel.Y1 - 22F, subTop = bottom - 36F;
        boolean hasSubs = !subs.isEmpty();
        float primaryTop = (hasSubs ? subTop - 12F : bottom) - 60F;
        float actionTop = primary != null ? primaryTop : hasSubs ? subTop : bottom;
        float whyTop = actionTop - 8F - why.size() * 30F;

        // A full panel always keeps what the suit does, the compare's bars, what it takes and the inlay's squares. The rest
        // comes in as there's room: the compare's words, what an inlay would give, the second bonus, where a material comes
        // from, and last a reason the red counts already give.
        // with an inlay chosen its own line is needed, so a line that only says which Forge you're at can go too
        boolean whyCanGo = states[slot] == SuitState.SHORT || (showInlay && inlay > 0 && primary != null && primary.enabled());
        float needRow = needs.isEmpty() ? 0F : Panel.needsHeight(needs.size()) - Panel.SOURCE_H;
        float lineH = inlayLine.size() * 30F;
        float must = (pieceName == null ? 0F : PIECE_H) + ledger.height() + needRow + (showInlay ? INLAY_SIZE + 12F + (inlay > 0 ? lineH : 0F) : 0F);
        float limit = whyCanGo || why.isEmpty() ? actionTop - 6F : whyTop - 4F;
        List<List<FormattedCharSequence>> bonus = special;
        float step = 30F;
        if (!bonus.isEmpty() && y + bonus.getFirst().size() * step + 6F + must > limit) {
            bonus = specialSmall;
            step = 25F;
        }
        float room = limit - y - must - (bonus.isEmpty() ? 0F : bonus.getFirst().size() * step + 6F);
        boolean showWords = ledger.wordsHeight() <= room;
        if (showWords) room -= ledger.wordsHeight();
        boolean showInlayLine = showInlay && (inlay > 0 || lineH <= room);
        if (showInlayLine && inlay == 0) room -= lineH;
        int paragraphs = Math.min(1, bonus.size());
        while (paragraphs < bonus.size() && bonus.get(paragraphs).size() * step + 4F <= room) room -= bonus.get(paragraphs++).size() * step + 4F;
        boolean hint = !needs.isEmpty() && Panel.SOURCE_H <= room;
        if (hint) room -= Panel.SOURCE_H;
        boolean showWhy = !why.isEmpty() && (!whyCanGo || why.size() * 30F + 4F <= room);

        float bonusSize = bonus == special ? 3F : 2.5F;
        for (int i = 0; i < paragraphs; i++) {
            for (FormattedCharSequence line : bonus.get(i)) {
                s.text(line, X, y, bonusSize, Stage.TITLE);
                y += step;
            }
            y += 4F;
        }
        y += 6F;

        // the piece you've picked, named as the thing itself, and under it how it stands against yours
        if (pieceName != null) s.title(pieceName, X, y + 2F, 2F, Stage.LANTERN);
        y += PIECE_H;
        y = ledger.draw(s, y, showWords, mx, my, fly >= 1F, dt);

        int pointed = -1;
        if (!needs.isEmpty()) {
            pointed = Panel.needs(s, "What it takes", needs, y, mx, my, fly >= 1F, time, hint);
            y += needRow + (hint ? Panel.SOURCE_H : 0F);
        }
        float belowNeeds = y;

        inlayY = -1F;
        if (showInlay) {
            inlayY = y;
            drawInlay(s, y, mx, my, showInlayLine);
        }

        if (showWhy) Panel.lines(s, why, whyTop, why.size(), whyColour);
        primaryY0 = primaryTop;
        primaryY1 = primaryTop + 60F;
        if (primary != null) {
            Panel.Act a = primary;
            boolean can = a.enabled() && fly >= 1F;
            boolean over = can && mx >= X && mx < RIGHT && my >= primaryY0 && my < primaryY1;
            if (hold.draw(s, primaryY0, primaryY1, Panel.holdLabel(a.label()), a.enabled(), can, holdKey || holdMouse, over, dt)) {
                holdKey = holdMouse = false;
                fire(a);
            }
        } else hold.amount = 0F;
        subY0 = subTop;
        subY1 = bottom;
        float x = X;
        for (int i = 0; i < subs.size() && i < subX0.length; i++) {
            Panel.Act a = subs.get(i);
            String cap = a.key() == dev.awaken.holo.ui.StageKeys.TRACK ? "T" : "";
            float capW = cap.isEmpty() ? 0F : 38F;
            float w = s.width(a.label(), 3F) + 24F + capW;
            subX0[i] = x;
            subX1[i] = x + w;
            boolean over = fly >= 1F && a.enabled() && mx >= x && mx < x + w && my >= subY0 && my < subY1;
            if (over) s.fill(x, subY0, x + w, subY1, 0x552A3A56);
            s.outline(x, subY0, x + w, subY1, 2, a.enabled() ? 0xA07FC3FF : 0x602A3446);
            if (!cap.isEmpty()) s.key(cap, x + 10F, subY0 + 4F);
            s.text(a.label(), x + 12F + capW, subY0 + 7F, 3F, a.enabled() ? Stage.TITLE : Stage.DIM);
            x += w + 14F;
        }
        if (!hint && pointed >= 0) Panel.sourceTip(s, needs.get(pointed), belowNeeds);
        ledger.tip(s, mx, my);
        g.pose().popMatrix();
    }

    /** Which catalysts you hold: the none-square, then one for each Force, shown as the real items. */
    private void drawInlay(Stage s, float y, float mx, float my, boolean line) {
        if (inlay > 0 && have(inlay) <= 0) {
            inlay = 0;
            dirty = true;
        }
        s.text("Inlay", X, y + 14F, 3F, Stage.EDGE);
        float x = inlayX();
        for (int k = 0; k <= Forces.Force.values().length; k++) {
            float sx = x + k * INLAY_STEP;
            boolean sel = k == inlay, open = k == 0 || have(k) > 0;
            boolean over = fly >= 1F && open && mx >= sx && mx < sx + INLAY_SIZE && my >= y && my < y + INLAY_SIZE;
            s.fill(sx, y, sx + INLAY_SIZE, y + INLAY_SIZE, over ? 0xCC141C2A : 0xA0080B12);
            s.outline(sx, y, sx + INLAY_SIZE, y + INLAY_SIZE, 2, sel ? Stage.LANTERN : 0xFF2A3446);
            if (k == 0) {
                s.centre("-", sx + INLAY_SIZE / 2F, y + 14F, 3F, sel ? Stage.TITLE : Stage.DIM);
            } else {
                Panel.icon(s, new ItemStack(ArmourInlay.catalyst(Forces.Force.values()[k - 1])), sx + 2F, y + 2F, 3F);
                if (!open) s.right("0", sx + INLAY_SIZE - 3F, y + INLAY_SIZE - 22F, 2F, Stage.BAD); // drawn in full, so you know it when you find it
            }
        }
        if (line) Panel.lines(s, inlayLine, y + INLAY_SIZE + 6F, inlayLine.size(), inlay == 0 ? Stage.DIM : ArmourInlay.colour(Forces.Force.values()[inlay - 1]));
    }

    private static float inlayX() {
        return X + 96F;
    }

    private static int have(int k) {
        var player = Minecraft.getInstance().player;
        var item = ArmourInlay.catalyst(Forces.Force.values()[k - 1]);
        if (player == null || item == Items.AIR) return 0;
        return player.isCreative() ? 99 : player.getInventory().countItem(item);
    }

    private void drawFoot(Stage s, float slide) {
        float y = 916F + 60F * slide;
        s.hint("Esc", "Back", 40F, y);
        s.text("< " + prevName, 250F, y, 3F, Stage.LABEL);
        s.hint("Drag", "Turn it", 545F, y);
        s.right(nextName + " >", 1000F, y, 3F, Stage.LABEL);
    }

    // ---- input --------------------------------------------------------------------------------------------------------

    @Override boolean click(float x, float y) {
        if (fly < 1F) return false;
        if (x >= 30F && x < 220F && y >= 906F && y < 946F) {
            closing = true;
            return true;
        }
        if (y >= 906F && y < 946F) {
            if (x >= 250F && x < 430F) {
                step(-1, 0);
                return true;
            }
            if (x >= 840F && x < 1004F) {
                step(1, 0);
                return true;
            }
        }
        int zone = zoneAt(x, y);
        if (zone >= 0) {
            pick(zone);
            return true;
        }
        if (choosing == null && x >= 0F && x < LADDER_X + PORTRAIT + 60F && y >= LADDER_TOP && y < LADDER_BOTTOM) {
            int t = Math.clamp((int) ((LADDER_BOTTOM - y) / RUNG), 0, HallNet.ROWS - 1);
            ArmourSet other = TerraceLayout.set(TerraceLayout.of(set).col(), t);
            if (other != null) select(other);
            return true;
        }
        if (primary != null && primary.enabled() && x >= X && x < RIGHT && y >= primaryY0 && y < primaryY1) {
            if (HallConfig.clickToCommit()) fire(primary);
            else holdMouse = true;
            return true;
        }
        if (y >= subY0 && y < subY1) {
            for (int i = 0; i < subs.size() && i < subX0.length; i++) {
                Panel.Act a = subs.get(i);
                if (x >= subX0[i] && x < subX1[i]) {
                    if (a.enabled()) fire(a);
                    return true;
                }
            }
        }
        if (inlayY >= 0F && y >= inlayY && y < inlayY + INLAY_SIZE && x >= inlayX()) {
            int k = (int) ((x - inlayX()) / INLAY_STEP);
            if (k <= Forces.Force.values().length && (k == 0 || have(k) > 0) && inlay != k) {
                inlay = k;
                dirty = true;
            }
            return true;
        }
        return x >= Panel.X0;
    }

    @Override boolean key(int key) {
        if (key == dev.awaken.holo.ui.StageKeys.NEXT) {
            pick(slot + 1);
            return true;
        }
        for (Panel.Act a : subs) {
            if (a.key() == key) {
                if (a.enabled()) fire(a);
                return true;
            }
        }
        return false;
    }

    @Override void space(boolean down) {
        if (down && HallConfig.clickToCommit()) {
            if (primary != null && primary.enabled() && fly >= 1F) fire(primary);
            return;
        }
        holdKey = down;
    }

    private void fire(Panel.Act a) {
        ArmourPayloads.Offers o = HallClient.suits;
        switch (a.op()) {
            case FORGE, MEMORY -> {
                if (o == null || !o.stand()) return;
                ForgeClient.forge(o.pos(), a.op() == FORGE ? ArmourPayloads.START : ArmourPayloads.MEMORY, set.ordinal() * 4 + slot, ForgeSong.inlays(set) ? inlay : 0);
            }
            case TAKE_ONE, TAKE_ALL -> {
                if (o == null || !o.stand()) return;
                // slot + 1 takes that piece; 0 takes everything on the stand. The server answers with what the stand offers now.
                ForgeClient.send(o.pos(), ArmourPayloads.TAKE, a.op() == TAKE_ONE ? slot + 1 : 0, 0F, 0F);
                dirty = true;
            }
            case TRACK -> ClientPacketDistributor.sendToServer(new HallNet.Ask(HallNet.TRACK, set.id, HallClient.standPos()));
            case UNTRACK -> ClientPacketDistributor.sendToServer(new HallNet.Ask(HallNet.UNTRACK, set.id, HallClient.standPos()));
            case LOOKS -> {
                if (looks != null) looks.run();
            }
            case CHOOSE -> {
                if (choosing != null) {
                    HallSounds.rank();
                    choosing.choose(set);
                    dirty = true;
                }
            }
            default -> {}
        }
    }
}
