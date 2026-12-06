package dev.awaken.opening;

import dev.awaken.core.AwakenNet;
import dev.awaken.core.DirectorLog;
import dev.awaken.core.PlayDays;
import dev.awaken.core.api.CitizenHooks;
import dev.awaken.core.api.HoloBand;
import dev.awaken.opening.net.OpeningPayloads;
import dev.awaken.story.Story;
import dev.awaken.story.StoryProgress.Prologue;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Registry ceremony (SPEC §16.4; Euan, 2026-10-26: "they actually physically hand you the Holo band and the paper
 * to sign"). Bram walks you from the infirmary through the atrium to the Assessment Lens; it reads you (E); at the desk
 * you take the quill and sign the register in your own name, and it's stamped (the licence is yours); you're handed the
 * Holo band, which goes into your hands, not onto your wrist: the Holo stays dark until you open your inventory and put
 * it on the wrist slot. The desk is the registrar's (Morwen Greave, behind the counter from before you wake: Euan,
 * 2026-12-06): she has you sign, stamps it, hands you the band and, at the end, Ilse's letters; Bram stands on your
 * side of the desk and tells you the rest. It boots there; he explains it; "Go on, open it" (the K tip shows only now); the K menu, then the
 * Atlas with the run you made this morning (a proposal: SPEC §16.4); the first power; the first Directive; "The city is
 * yours." Steps that wait for you (the mark, the desk, the band, the wrist, K) wait; the rest run on the clock. Without
 * a client to play them (a test player) every waiting step moves on by itself.
 */
final class OpeningRegistry {
    private OpeningRegistry() {}

    static final int WALK = 0, READ = 1, SIGN = 2, BAND = 3, WEAR = 4, BOOT = 5, BRIEF = 6, OPEN = 7, STATUS = 8, ATLAS = 9,
            POWER = 10, DIRECTIVE = 11, YOURS = 12, LETTERS = 13;
    /** How long each clocked step plays, and the most a screen or a scene waits. */
    static final int READ_TICKS = 110, BRIEF_TICKS = 20 * 33, SCREEN_MAX = 20 * 75, DIRECTIVE_TICKS = 220, YOURS_TICKS = 140,
            LETTERS_OUT = 620,
            SCENE_MAX = 20 * 20, BOOT_MAX = 20 * 12;
    /** Close enough to the Lens to be read; to the desk to sign; to the registrar to take the band. */
    static final double MARK = 2.2, DESK = 2.0, HAND = 3.4;
    /** Bram walks on once you're this close to him; nudges you once you're this far behind. */
    static final double FOLLOW = 4.5, LAG = 9.0;
    /** Bram is on a point of his route this near it (flat): he goes on to the next. */
    static final double ARRIVE = 0.6;
    /** Who the citizens module stages (CitizenHooks: a named citizen, or the Association's registrar), and their names. */
    static final String BRAM = "bram", CLERK = "registrar", BRAM_NAME = "Bram", CLERK_NAME = "Morwen";
    /** A nudge again after this long (waiting for the desk, the band, the wrist, K). */
    static final int NUDGE = 20 * 30;

    /** One player's walk with Bram (transient: a relog plays the step again from where Bram stands). */
    private static final class Walk {
        long stepAt;
        /** The point of the route Bram is walking to (-1: not yet placed on it). */
        int wp = -1, nudges;
        long lagSince = -1, lastNudge, lastLine = -1000, lastClerk = -1000;
        boolean ahead, ready, stamped, sealed, archive;
    }

    private static final Map<UUID, Walk> WALKS = new HashMap<>();

    static void forget() {
        WALKS.clear();
    }

    private static Walk walk(ServerPlayer p) {
        return WALKS.computeIfAbsent(p.getUUID(), k -> {
            Walk w = new Walk();
            w.stepAt = OpeningDirector.now(p);
            return w;
        });
    }

    static {
        // the band going on is the wrist step's answer
        HoloBand.listen((p, worn) -> {
            if (worn && OpeningDirector.beat(p) == Prologue.REGISTRY && OpeningDirector.state(p).step == WEAR) step(p, BOOT);
        });
    }

    static void tick(ServerPlayer p) {
        OpeningPlaces at = OpeningPlaces.get();
        if (at == null) {
            OpeningDirector.finish(p);
            return;
        }
        OpeningState st = OpeningDirector.state(p);
        Walk w = walk(p);
        long now = OpeningDirector.now(p);
        long age = now - w.stepAt;
        boolean client = AwakenNet.canReceive(p, OpeningPayloads.Scene.TYPE);
        boolean lead = lead(p);
        switch (st.step) {
            case WALK -> {
                if (age == 1) say(p, w, BRAM, "This way. No need to rush, nobody's timing you today.");
                if (lead) {
                    escort(p, at, w, now);
                    clerk(p, at, w, now, "read", "book");
                }
                if (p.tickCount % 5 == 0 && p.position().distanceTo(at.lensMark()) < MARK) {
                    say(p, w, BRAM, "Stand on that mark and look into the light. It won't hurt, it just reads you.");
                    step(p, READ);
                }
                // no client to walk it (a test player): Bram fetches you
                if (!client && age > 20 * 30) step(p, READ);
            }
            case READ -> {
                // he finishes his way to the Lens whether or not you waited for him
                if (lead) {
                    walkOn(p, at, w, now, OpeningPlaces.LENS_POINT, "hands_behind", "");
                    clerk(p, at, w, now, "read", "book");
                }
                if (age == READ_TICKS - 20) say(p, w, BRAM, "Rank E. That's where everyone starts, so don't take it personally.");
                if (age >= READ_TICKS) step(p, SIGN);
            }
            case SIGN -> {
                if (age == 10) say(p, w, BRAM, "This is Morwen. She keeps the register, so she'll look after you from here.");
                if (age == 50) say(p, w, CLERK, "Morning. Your name goes in the register, just there on the desk, and then you're a hunter.");
                if (w.stamped && !w.sealed) {
                    w.sealed = true;
                    say(p, w, CLERK, "There. That's you on the books.");
                }
                if (lead) {
                    toDesk(p, at, w, now, "hands_behind");
                    clerk(p, at, w, now, w.stamped ? "set_down" : "hands_behind", "");
                }
                if (w.ready || !client && age > 60 || age > SCREEN_MAX) {
                    giveLicence(p);
                    step(p, BAND);
                } else nudge(p, w, now, CLERK, "The register's on the desk in front of you. The quill is in the pot next to it.");
            }
            case BAND -> {
                if (age == 10) say(p, w, CLERK, "And this is for you. It's your Holo band.");
                if (lead) {
                    toDesk(p, at, w, now, "hands_behind");
                    // taken: her hand stays empty (the step moves on below)
                    clerk(p, at, w, now, w.ready ? "hands_behind" : "serve", w.ready ? "" : "holo_band");
                }
                if (w.ready || !client && age > 40 || age > SCREEN_MAX) {
                    if (!HoloBand.has(p)) HoloBand.give(p);
                    step(p, HoloBand.worn(p) ? BOOT : WEAR);
                } else nudge(p, w, now, CLERK, "Go on, take it.");
            }
            case WEAR -> {
                if (age == 1) say(p, w, CLERK, "Open your inventory and put it on your wrist. It'll feel cold for a second, then it settles.");
                if (lead) {
                    toDesk(p, at, w, now, "hands_behind");
                    clerk(p, at, w, now, "hands_behind", "");
                }
                if (!HoloBand.has(p)) HoloBand.give(p); // dropped it: the Association has spares
                if (HoloBand.worn(p)) step(p, BOOT);
                else if (!client && age > 20) HoloBand.wear(p);
                else nudge(p, w, now, CLERK, "There's a wrist slot next to you in your inventory. The band only works when you wear it there.");
            }
            case BOOT -> {
                if (lead) desk(p, at, w, now, "hands_behind", "hands_behind");
                if (w.ready || !client || age > BOOT_MAX) step(p, BRIEF);
            }
            case BRIEF -> {
                if (lead) desk(p, at, w, now, "", "hands_behind");
                if (age == 10) say(p, w, BRAM, "The band keeps track of everything about you: what you can do, what you've done, and what you've earned.");
                if (age == 140) say(p, w, BRAM, "You get better at whatever you practise. The more you run, the faster you get. The more you fight, the harder you hit.");
                // what a gate is, before what it does for you (SPEC §43.15)
                if (age == 280) say(p, w, BRAM, "A gate is a crack where the Deep pushes through, and everything inside it is made of the Deep. If nobody clears one, it breaks, and whatever's inside comes out. That's what hunters are for.");
                if (age == 500) say(p, w, BRAM, "Gates are how hunters get stronger. Every floor you clear makes you tougher, and once you've cleared enough, the Lens raises your rank.");
                if (age >= BRIEF_TICKS) step(p, OPEN);
            }
            case OPEN -> {
                if (age == 1) say(p, w, BRAM, "Go ahead and open it.");
                if (lead) desk(p, at, w, now, "hands_behind", "hands_behind");
                if (!HoloBand.worn(p)) step(p, WEAR); // took it off again
                else if (w.ready || !client || age > SCREEN_MAX) step(p, w.ready ? STATUS : ATLAS);
                else nudge(p, w, now, BRAM, "Try opening your band.");
            }
            case STATUS -> {
                if (age == 10) say(p, w, BRAM, "That's your band. Your status and your stats are on the first page, and the map is the last one. Press the same key to close it.");
                if (lead) desk(p, at, w, now, "hands_behind", "hands_behind");
                if (w.ready || !client || age > SCREEN_MAX) step(p, ATLAS);
            }
            case ATLAS -> {
                if (age == 14) say(p, w, BRAM, "Your band keeps a map too. It fills in as you explore, so for now it only shows the parts of the city you've run through.");
                if (lead) desk(p, at, w, now, "", "hands_behind");
                if (w.ready || !client || age > SCREEN_MAX) step(p, POWER);
            }
            case POWER -> {
                if (age == 1) {
                    say(p, w, BRAM, "Now it'll offer you your first power. Everyone gets one, so pick the one you think you'll actually use.");
                    OpeningModule.offerFirstPower(p);
                }
                if (lead) desk(p, at, w, now, "hands_behind", "hands_behind");
                if (!client || age >= SCREEN_MAX || age > 40 && OpeningModule.firstPowerChosen(p)) {
                    if (client) say(p, w, BRAM, "Try it out once you're outside. Not on me, please.");
                    step(p, DIRECTIVE);
                }
            }
            case DIRECTIVE -> {
                if (age == 40) {
                    OpeningModule.offerDirective(p);
                    say(p, w, BRAM, "Your first job for the Association is on your Tasks page: clear the first floor of a gate. Press K any time and it shows you what to do next.");
                }
                if (lead) desk(p, at, w, now, "", "hands_behind");
                if (age >= DIRECTIVE_TICKS) step(p, LETTERS);
            }
            case LETTERS -> {
                // what a hunter is for, and where to go first: the Last Fire, with letters the registrar hands you like the band
                if (age == 10) say(p, w, BRAM, "Oh, and one more thing. As a hunter, your job is to protect the city from whatever is out in the wilds, beyond the walls.");
                // the world rule and the goal, told once (SPEC §43.15): Ilse tells the rest at the Last Fire
                if (age == 160) say(p, w, BRAM, "The old bells keep the Deep down. It can't stand their sound. There used to be a hundred of them across the land, and back then you'd hear about a gate maybe once in your life.");
                if (age == 380) say(p, w, BRAM, "Eleven years ago they went quiet, and the gates have been coming ever since. This morning one opened inside the walls, right under the city's bells. They're ringing on their own now, and it isn't enough anymore.");
                if (age == LETTERS_OUT) say(p, w, BRAM, "Ilse keeps the last fire up the north road. Past it, it's only hunters. Take her the letters Morwen has for you, and she'll explain the rest.");
                if (age == LETTERS_OUT + 60) {
                    say(p, w, CLERK, "Here you are. Give these to Ilse when you get there.");
                    w.lastNudge = now; // a nudge only after a real wait
                }
                boolean out = age >= LETTERS_OUT && !w.ready;
                if (lead) desk(p, at, w, now, "hands_behind", out ? "serve" : "hands_behind", out ? "letters" : "");
                if (w.ready || !client && age > LETTERS_OUT + 20 || age > LETTERS_OUT + SCREEN_MAX) {
                    giveLetters(p);
                    step(p, YOURS);
                } else if (age > LETTERS_OUT + 60) nudge(p, w, now, CLERK, "Go on, take them.");
            }
            case YOURS -> {
                if (age == 1) say(p, w, BRAM, "That's everything. Your room at the Roost is still yours whenever you need to rest. Good luck out there.");
                if (lead) desk(p, at, w, now, "wave", "nod");
                if (age >= YOURS_TICKS) {
                    WALKS.remove(p.getUUID());
                    OpeningDirector.finish(p);
                }
            }
            default -> step(p, YOURS);
        }
    }

    /** The client finished what only it can see end: the signature, the hand-over, the boot, the K menu, the Atlas. */
    static void onReady(ServerPlayer p, int n) {
        OpeningState st = OpeningDirector.state(p);
        if (OpeningDirector.beat(p) != Prologue.REGISTRY || st.step != n) return;
        Walk w = walk(p);
        switch (n) {
            case SIGN -> {
                if (!w.stamped) {
                    // the ink is down: the registrar stamps it, and the client shows the seal land
                    w.stamped = true;
                    return;
                }
                w.ready = true;
            }
            case BAND, LETTERS -> {
                if (p.position().distanceTo(clerkOr(p)) > HAND + 1.5) return;
                w.ready = true;
                // her hand is empty the moment yours closes on it
                OpeningPlaces at = OpeningPlaces.get();
                if (at != null && lead(p) && !anyOtherAt(p, n)) stageClerk(p, at, "hands_behind", "");
            }
            case BOOT, OPEN, STATUS, ATLAS -> w.ready = true;
            case POWER -> step(p, DIRECTIVE);
            default -> {}
        }
    }

    static void step(ServerPlayer p, int step) {
        OpeningState st = OpeningDirector.state(p);
        st.step = step;
        Walk w = walk(p);
        w.stepAt = OpeningDirector.now(p);
        w.ready = false;
        w.nudges = 0;
        w.lastNudge = w.stepAt;
        if (step != SIGN) w.stamped = w.sealed = false;
        OpeningDirector.sendScene(p);
        DirectorLog.log(p, "opening", "registry step " + step);
    }

    // ---- Bram and the registrar ---------------------------------------------------------------------------------------

    /** One player stages Bram and the registrar (the first in the Registry): a party follows him together. */
    private static boolean lead(ServerPlayer p) {
        for (ServerPlayer o : p.level().getServer().getPlayerList().getPlayers()) {
            if (OpeningDirector.beat(o) == Prologue.REGISTRY) return o == p;
        }
        return true;
    }

    /**
     * The walk: Bram goes on to the next point of his route once he's on this one and you're close behind him; lag and
     * he waits and turns ("Still with me?"). He never skips a point (cutting a corner to catch up took him straight at
     * a door's jamb, where he stuck: Euan, 2026-12-06). Run on ahead of him and he doesn't wait for you at his points,
     * and says once that he'll catch up.
     */
    private static void escort(ServerPlayer p, OpeningPlaces at, Walk w, long now) {
        Vec3[] way = at.route();
        int goal = OpeningPlaces.LENS_POINT;
        Vec3 bram = bram(p);
        Vec3 me = p.position();
        seat(at, w, bram, me, goal, true);
        Vec3 target = way[w.wp];
        boolean there = bram == null || flat(bram, target) < ARRIVE;
        double toBram = bram == null ? me.distanceTo(target) : me.distanceTo(bram);
        // you're further along than he is: he walks on without waiting at his points
        double mine = me.distanceTo(at.lensMark()), his = (bram == null ? target : bram).distanceTo(at.lensMark());
        boolean ahead = mine + 2 < his;
        if (mine + 6 < his && !w.ahead) {
            w.ahead = true;
            say(p, w, BRAM, "Go on ahead if you like. It's the room at the far end, and I'll catch you up.");
        }
        boolean moved = false;
        if (w.wp < goal && there && (ahead || toBram < FOLLOW)) {
            w.wp++;
            moved = true;
        }
        if (toBram > LAG && there && !ahead) {
            if (w.lagSince < 0) w.lagSince = now;
            if (now - w.lagSince > 60 && now - w.lastNudge > 20 * 12) {
                w.lastNudge = now;
                say(p, w, BRAM, w.nudges++ % 2 == 0 ? "Still with me?" : "Take your time. I'll wait.");
            }
        } else w.lagSince = -1;
        // a new point goes out at once (no pause at each one); otherwise renewed every half second
        if (moved || now % 10 == 1) {
            Vec3 t = way[w.wp];
            boolean waiting = there && !moved;
            // waiting, he turns to you; walking, the way he walks
            float yaw = waiting ? yawTo(t, me) : yawTo(bram == null ? t : bram, t);
            stage(p, BRAM, t, yaw, waiting ? (now - w.lastLine < 60 ? "talk" : "hands_behind") : "", "");
        }
        if (w.wp >= 2 && !w.archive && !w.ahead && now - w.lastLine > 80) {
            // the atrium, past the archive's door
            w.archive = true;
            say(p, w, BRAM, "A gate opened inside the city walls, right under the bells. The archive has been up all night trying to work out how.");
        }
    }

    /**
     * Bram on along his route to point {@code goal} without waiting for anyone (the Lens has you, or the desk does),
     * then there facing you with {@code act} (talking while a line is fresh).
     */
    private static void walkOn(ServerPlayer p, OpeningPlaces at, Walk w, long now, int goal, String act, String prop) {
        Vec3[] way = at.route();
        Vec3 bram = bram(p);
        seat(at, w, bram, p.position(), goal, false);
        boolean moved = false;
        if (w.wp < goal && flat(bram, way[w.wp]) < ARRIVE) {
            w.wp++;
            moved = true;
        }
        if (!moved && now % 10 != 1) return;
        Vec3 t = way[w.wp];
        boolean there = w.wp == goal && flat(bram, t) < ARRIVE;
        String a = there ? (act.isEmpty() && now - w.lastLine < 60 ? "talk" : act) : "";
        stage(p, BRAM, t, there || bram == null ? yawTo(t, p.position()) : yawTo(bram, t), a, there ? prop : "");
    }

    /** Bram to his place at the desk, on your side of it (round the south of the mark, never round the counter). */
    private static void toDesk(ServerPlayer p, OpeningPlaces at, Walk w, long now, String act) {
        walkOn(p, at, w, now, at.route().length - 1, act, "");
    }

    /** Both at the desk: Bram on your side with his act, the registrar behind it with hers. */
    private static void desk(ServerPlayer p, OpeningPlaces at, Walk w, long now, String bramAct, String clerkAct) {
        desk(p, at, w, now, bramAct, clerkAct, "");
    }

    private static void desk(ServerPlayer p, OpeningPlaces at, Walk w, long now, String bramAct, String clerkAct, String clerkProp) {
        toDesk(p, at, w, now, bramAct);
        clerk(p, at, w, now, clerkAct, clerkProp);
    }

    /**
     * Where Bram is on his route the first time (a relog after a restart, a jump to a beat, a skip of the walk): walking
     * to the end of the leg he's nearest, or with no body yet, where he'll be put (by you on the walk, else the goal).
     * Past the goal (a jump back), he's placed again.
     */
    private static void seat(OpeningPlaces at, Walk w, @Nullable Vec3 bram, Vec3 me, int goal, boolean walking) {
        if (w.wp >= 0 && w.wp <= goal) return;
        Vec3[] way = at.route();
        if (bram == null) {
            w.wp = walking ? Math.min(goal, nearestLeg(way, me, goal)) : goal;
            return;
        }
        w.wp = nearestLeg(way, bram, goal);
    }

    /** The end of the route's leg (up to {@code goal}) nearest {@code to}; 0 when it's nearest the first point. */
    static int nearestLeg(Vec3[] way, Vec3 to, int goal) {
        int best = 0;
        double bestD = flat(to, way[0]);
        for (int k = 1; k <= Math.min(goal, way.length - 1); k++) {
            Vec3 a = way[k - 1], b = way[k];
            double dx = b.x - a.x, dz = b.z - a.z, len2 = dx * dx + dz * dz;
            double t = len2 < 1e-9 ? 1 : Math.clamp(((to.x - a.x) * dx + (to.z - a.z) * dz) / len2, 0, 1);
            double ex = a.x + dx * t - to.x, ez = a.z + dz * t - to.z, d = Math.sqrt(ex * ex + ez * ez);
            if (d < bestD - 1e-6) {
                bestD = d;
                best = k;
            }
        }
        return best;
    }

    /** Flat distance (a body on a point stands a step above or below it on a slab, a carpet). Null: there. */
    private static double flat(@Nullable Vec3 a, Vec3 b) {
        if (a == null) return 0;
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * The registrar at her desk, facing you (your side of it, until you're in the room), with her act and what she
     * holds out; renewed every half second. A friend still to be handed a band: she holds one out for them too.
     */
    private static void clerk(ServerPlayer p, OpeningPlaces at, Walk w, long now, String act, String prop) {
        if (now % 10 != 1) return;
        if (prop.isEmpty() && anyOtherAt(p, BAND)) {
            prop = "holo_band";
            act = "serve";
        }
        stageClerk(p, at, act.equals("hands_behind") && now - w.lastClerk < 60 ? "talk" : act, prop);
    }

    private static void stageClerk(ServerPlayer p, OpeningPlaces at, String act, String prop) {
        Vec3 desk = at.clerkDesk();
        Vec3 look = at.inRegistry(p.position()) ? p.position() : at.deskStand();
        stage(p, CLERK, desk, yawTo(desk, look), act, prop);
    }

    /**
     * Before anyone is up (the infirmary): the registrar is put at her desk with the register open, so she's there
     * when you walk in. Nobody in the Registry yet: whoever's in it stages her.
     */
    static void readyDesk(ServerPlayer p) {
        OpeningPlaces at = OpeningPlaces.get();
        if (at == null || OpeningDirector.now(p) % 10 != 1) return;
        for (ServerPlayer o : p.level().getServer().getPlayerList().getPlayers()) {
            if (OpeningDirector.beat(o) == Prologue.REGISTRY) return;
        }
        stageClerk(p, at, "read", "book");
    }

    private static boolean anyOtherAt(ServerPlayer p, int step) {
        for (ServerPlayer o : p.level().getServer().getPlayerList().getPlayers()) {
            if (o != p && OpeningDirector.beat(o) == Prologue.REGISTRY && OpeningDirector.state(o).step == step) return true;
        }
        return false;
    }

    private static void stage(ServerPlayer p, String who, @Nullable Vec3 at, float yaw, String act, String prop) {
        CitizenHooks.stage(p.level().getServer().overworld(), who, at, yaw, act, prop);
    }

    private static @Nullable Vec3 bram(ServerPlayer p) {
        return CitizenHooks.where(p.level().getServer().overworld(), BRAM);
    }

    /** Bram where he stands, else at his place at the desk. */
    private static Vec3 bramOr(ServerPlayer p) {
        Vec3 b = bram(p);
        OpeningPlaces at = OpeningPlaces.get();
        return b != null ? b : at != null ? at.bramDesk() : p.position();
    }

    /** The registrar's hand-over spot: her body if it's here, else behind the desk. */
    private static Vec3 clerkOr(ServerPlayer p) {
        Vec3 c = CitizenHooks.where(p.level().getServer().overworld(), CLERK);
        OpeningPlaces at = OpeningPlaces.get();
        return c != null ? c : at != null ? at.clerkDesk() : p.position();
    }

    /** The opening is over: Bram and the registrar go back to their day (unless someone else still has them). */
    static void release(ServerPlayer p) {
        WALKS.remove(p.getUUID());
        for (ServerPlayer o : p.level().getServer().getPlayerList().getPlayers()) {
            if (o != p && OpeningDirector.beat(o) == Prologue.REGISTRY) return; // someone else still has them
        }
        stage(p, BRAM, null, 0F, "", "");
        stage(p, CLERK, null, 0F, "", "");
    }

    /** Minecraft's yaw from one spot looking at another. */
    static float yawTo(Vec3 from, Vec3 to) {
        return (float) (Mth.atan2(-(to.x - from.x), to.z - from.z) * Mth.RAD_TO_DEG);
    }

    /** A nudge when you've kept them waiting (every 30 s, at most three times). */
    private static void nudge(ServerPlayer p, Walk w, long now, String who, String line) {
        if (now - w.lastNudge < NUDGE || w.nudges >= 3) return;
        w.lastNudge = now;
        w.nudges++;
        say(p, w, who, line);
    }

    /** A line from Bram or the registrar, drawn as speech where they stand. */
    static void say(ServerPlayer p, Walk w, String who, String line) {
        long now = OpeningDirector.now(p);
        boolean clerk = who.equals(CLERK);
        if (clerk) w.lastClerk = now;
        else w.lastLine = now;
        Vec3 where = (clerk ? clerkOr(p) : bramOr(p)).add(0, 1.8, 0);
        AwakenNet.send(p, new OpeningPayloads.Cue(OpeningPayloads.CUE_LINE, where, 0F, 20 * 3 + line.length() * 2,
                (clerk ? CLERK_NAME : BRAM_NAME) + "|" + line));
    }

    // ---- the letters ------------------------------------------------------------------------------------------------

    /** Bram's letters for Ilse (SPEC §27.6), into the pack once; the first thread's errand carries them to the camp. */
    static void giveLetters(ServerPlayer p) {
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(dev.awaken.Awaken.id("ilse_letters"));
        if (item == net.minecraft.world.item.Items.AIR || p.getInventory().contains(new ItemStack(item))) return;
        p.getInventory().placeItemBackInInventory(new ItemStack(item), net.minecraft.util.Prediction.SERVER_ONLY);
    }

    // ---- the licence -------------------------------------------------------------------------------------------------

    /** The Hunter's Licence, E-rank, signed in your name (once). */
    static void giveLicence(ServerPlayer p) {
        if (!Story.markSeen(p, "opening:licence")) return;
        ItemStack s = new ItemStack(OpeningModule.LICENCE.get());
        s.set(DataComponents.ITEM_NAME, Component.literal("Hunter's Licence · E-Rank"));
        long day = PlayDays.current(p.level().getServer());
        Style grey = Style.EMPTY.withColor(0xA8B4C4).withItalic(false);
        Style ink = Style.EMPTY.withColor(0x9EB6D8).withItalic(true);
        s.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("Hunter Association of Carillon").withStyle(grey),
                Component.literal("Signed: " + p.getPlainTextName()).withStyle(ink),
                Component.literal("Rank E · day " + (day + 1) + " · witnessed: Bram").withStyle(grey))));
        CompoundTag tag = new CompoundTag();
        tag.putString("awaken", "licence");
        tag.putString("holder", p.getUUID().toString());
        tag.putString("signed", p.getPlainTextName());
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        // into the pack, not the hand: the band goes into your hand next
        var inv = p.getInventory();
        for (int i = net.minecraft.world.entity.player.Inventory.SELECTION_SIZE; i < net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE && !s.isEmpty(); i++) {
            if (inv.getItem(i).isEmpty()) {
                inv.setItem(i, s);
                s = ItemStack.EMPTY;
            }
        }
        if (!s.isEmpty() && !p.addItem(s) && !s.isEmpty()) p.drop(s, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }
}
