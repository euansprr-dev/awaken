package dev.awaken.gates.run;

import dev.awaken.core.AwakenConfig;
import dev.awaken.core.DirectorLog;
import dev.awaken.core.api.CoreApi;
import dev.awaken.core.api.MobRole;
import dev.awaken.gates.Claim;
import dev.awaken.gates.FloorState;
import dev.awaken.gates.GateRecord;
import dev.awaken.gates.GateRegistry;
import dev.awaken.gates.GateService;
import dev.awaken.gates.GateState;
import dev.awaken.gates.GatesRegistry;
import dev.awaken.gates.content.GatePlan;
import dev.awaken.gates.content.Modifier;
import dev.awaken.gates.content.Twist;
import dev.awaken.gates.net.GatePayloads;
import dev.awaken.gates.world.Cells;
import dev.awaken.gates.world.FloorLayout;
import dev.awaken.gates.world.GateLayout;
import dev.awaken.gates.world.Room;
import dev.awaken.progression.Counters;
import dev.awaken.progression.Curve;
import dev.awaken.progression.Perks;
import dev.awaken.progression.Progression;
import dev.awaken.progression.Rank;
import dev.awaken.signal.Signal;
import dev.awaken.signal.SignalWindow;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A player's run through a gate: entering, floors, the Satchel, clearing floors, extracting, the Lord, death and
 * coming back. Server thread only.
 */
public final class Runs {
    private Runs() {}

    public static final int FRACTURE_TICKS = 8 * 60 * 20;

    public static RunState run(ServerPlayer p) {
        return p.getData(GatesRegistry.RUN.get());
    }

    public static GateRecord gateOf(ServerPlayer p) {
        RunState r = run(p);
        return r.active() ? GateRegistry.get(p.level().getServer()).gate(r.gateId) : null;
    }

    static long now(MinecraftServer s) {
        return GateService.now(s);
    }

    /** XP one floor of this gate pays this player (SPEC section 2): below-rank gates ×0.3, above-rank more (SPEC §50.3). */
    public static double floorReward(ServerPlayer p, GateRecord g, int area, int floor) {
        if (run(p).riding) return riderReward(p, g, area, floor);
        int depth = area == 0 ? floor : (g.plan.is(Twist.GATE_WITHIN) ? g.plan.innerGateFloor() + floor : g.plan.floors() + floor);
        double r = Curve.floorReward(g.plan.rank(), depth);
        int above = g.plan.rank().ordinal() - Progression.rank(p).ordinal();
        return r * (above < 0 ? Curve.BELOW_RANK_FACTOR : 1 + Curve.ABOVE_RANK_PAY * above);
    }

    /**
     * What a floor pays someone riding along (SPEC §55): half, and never more than a gate of their own rank would pay,
     * so riding through a gate far above you can't carry you to the next rank.
     */
    private static double riderReward(ServerPlayer p, GateRecord g, int area, int floor) {
        int depth = area == 0 ? floor : (g.plan.is(Twist.GATE_WITHIN) ? g.plan.innerGateFloor() + floor : g.plan.floors() + floor);
        Rank own = Progression.rank(p);
        double r = Curve.floorReward(g.plan.rank().ordinal() > own.ordinal() ? own : g.plan.rank(), depth);
        if (g.plan.rank().ordinal() < own.ordinal()) r *= Curve.BELOW_RANK_FACTOR;
        return r * dev.awaken.core.api.RidingHooks.XP_SHARE;
    }

    static String claimId(GateRecord g, RunState run, String floorLabel, ServerPlayer p) {
        return Claim.id(g.id, floorLabel + (run.runIndex > 0 ? "#" + run.runIndex : ""), p.getUUID());
    }

    static String label(int area, int floor) {
        return area == 0 ? Integer.toString(floor) : "a" + floor;
    }

    private static boolean storyGate(GateRecord g) {
        return g.plan.ritual() || g.scripted;
    }

    /** Tells the client what's being crossed into (SPEC §50.5): the first floor's world if it has one, else the theme. */
    public static void crossing(ServerPlayer p, GateRecord g, boolean entering, int frozenMs) {
        var worlds = g.plan.worlds();
        var w = worlds.isEmpty() ? null : dev.awaken.gates.worlds.GateWorlds.get(worlds.get(0).world());
        String theme = g.plan.theme().displayName;
        var realm = dev.awaken.gates.realms.Realms.plan(g);
        String name = realm != null ? realm.bp().name() : w == null ? theme : w.name();
        String kicker = entering ? g.plan.rank().label + "-rank " + theme : "Back to the surface";
        String line = !entering ? "" : realm != null ? realm.bp().line() : w != null ? w.line() : "";
        dev.awaken.core.AwakenNet.send(p, new dev.awaken.gates.net.GatePayloads.Crossing(g.plan.theme().id, kicker, name, line, entering, frozenMs));
    }

    // ---- entering ---------------------------------------------------------------------------------------------------

    /**
     * The floor a player enters on: the first, or, coming back in to a party of theirs that is still inside a gate they
     * have been in before, the floor that party has reached (SPEC §70.3). -1 while that party is in a fight: the gate
     * waits for them to be clear of it. Realms and the story's gates always start at their start.
     */
    static int rejoinFloor(ServerPlayer p, GateRecord g) {
        if (!dev.awaken.core.api.FightsHooks.pair() || g.scripted || g.realm.isPresent() || !g.entries.containsKey(p.getUUID())) return 1;
        int floor = 1;
        boolean fighting = false;
        for (java.util.UUID u : g.inside) {
            ServerPlayer o = p.level().getServer().getPlayerList().getPlayer(u);
            if (o == null || o == p || !o.isAlive() || !dev.awaken.core.api.PartyHooks.sameParty(p, o)) continue;
            RunState r = run(o);
            if (r.gateId != g.id || r.area != 0) continue;
            if (r.floor > floor) floor = r.floor;
            fighting |= dev.awaken.powers.Powers.inCombat(o);
        }
        return floor > 1 && fighting ? -1 : floor;
    }

    /** With a party online: how each of you fights in here ("You: Full. Ana: Gentle."), else null (SPEC §70.4). */
    private static @org.jspecify.annotations.Nullable String partyFights(ServerPlayer p) {
        StringBuilder out = new StringBuilder();
        for (java.util.UUID id : dev.awaken.core.api.PartyHooks.members(p)) {
            ServerPlayer m = id.equals(p.getUUID()) ? null : p.level().getServer().getPlayerList().getPlayer(id);
            if (m != null) out.append(' ').append(m.getGameProfile().name()).append(dev.awaken.core.api.FightsHooks.gentle(m) ? ": Gentle." : ": Full.");
        }
        return out.isEmpty() ? null : "You: " + (dev.awaken.core.api.FightsHooks.gentle(p) ? "Gentle." : "Full.") + out;
    }

    public static boolean enter(ServerPlayer p, GateRecord g) {
        MinecraftServer server = p.level().getServer();
        dev.awaken.core.api.TipHooks.done(p, dev.awaken.Awaken.id("first/gate"));
        ServerLevel gl = GateService.gateLevel(server);
        if (gl == null || !AwakenConfig.GATES.get()) return false;
        RunState cur = run(p);
        if (cur.active()) {
            if (cur.gateId != g.id) Signal.toast(p, Component.literal("You're still inside another gate."));
            return false;
        }
        if (!g.state.enterable() || !g.interiorReady) {
            Signal.toast(p, Component.literal(g.state == GateState.BUILDING ? "The gate is still forming." : "The gate won't open."));
            return false;
        }
        if (g.scripted) {
            var refused = dev.awaken.core.api.StoryHooks.refusesScriptedGate(p, Integer.toString(g.id));
            if (refused.isPresent()) {
                Signal.toast(p, Component.literal(refused.get()));
                return false;
            }
            if (dev.awaken.core.api.RidingHooks.bonded(p)) {
                Signal.toast(p, Component.literal("This gate is one to walk on your own. Let go of the thread first."));
                return false;
            }
        }
        // coming back in to a party still inside (SPEC §70.3): to the floor they've reached, once they're clear of a fight
        int rejoin = rejoinFloor(p, g);
        if (rejoin < 0) {
            Signal.toast(p, Component.literal("Your party is in a fight in there. The gate will take you back in to them once they're clear of it."));
            return false;
        }
        boolean rider = dev.awaken.core.api.RidingHooks.rider(p);
        if (rider && dev.awaken.gates.Gates.hasRider(g.id)) {
            Signal.toast(p, Component.literal("Someone is already riding along in this gate. It only holds one."));
            return false;
        }
        RunState run = new RunState();
        run.riding = rider;
        run.gateId = g.id;
        run.area = 0;
        run.floor = rejoin;
        run.startedAt = now(server);
        run.runIndex = g.entries.merge(p.getUUID(), 1, Integer::sum) - 1;
        run.scoutedAtEntry = p.getData(GatesRegistry.MEMORY.get()).scouted.contains(g.id);
        if (!g.plan.ritual()) p.getData(GatesRegistry.MEMORY.get()).sawTheme(g.plan.theme().id); // the bag (SPEC §50.2): going in is what counts
        p.setData(GatesRegistry.RUN.get(), run);
        dev.awaken.core.api.LootApi.runStarts(p);
        g.party.add(p.getUUID());
        g.inside.add(p.getUUID());
        if (g.inside.size() > 1) company(server, g);
        GateService.setState(server, g, GateState.ACTIVE);
        GateRegistry.get(server).setDirty();
        BlockPos e = GateService.entrance(g, 0, rejoin);
        // the first floor's level: the open sky's when it's an open land
        ServerLevel to = GateService.levelOf(server, g, 0, rejoin);
        if (to == null) to = gl;
        if (!storyGate(g)) crossing(p, g, true, -1);
        p.teleport(new TeleportTransition(to, GateService.center(e), Vec3.ZERO, GateService.entranceYaw(g, 0, rejoin), 0F,
                TeleportTransition.PLAY_PORTAL_SOUND));
        to.playSound(null, e, GatesRegistry.SND_ENTER.get(), SoundSource.PLAYERS, 1F, 1F);
        GatePlan plan = g.plan;
        if (g.realm.isPresent()) {
            p.getData(GatesRegistry.MEMORY.get()).sawRealm(g.realm.get().blueprint());
            DirectorLog.log(p, "gate", "entered the Realm " + g.realm.get().blueprint() + " in gate " + g.id + " (run " + run.runIndex + ")");
            arrive(p, g, 0, 1);
            return true;
        }
        if (plan.ritual()) {
            // the story's hall: no floors, no Shrine, nothing to plan for. The story speaks from here on.
            Signal.send(p, SignalWindow.builder(SignalWindow.Kind.GATE, Component.literal(plan.theme().displayName))
                    .body(Component.literal("Doors stand open ahead. Something beyond them is very still."))
                    .footer(Component.literal("Go through.")).priority(4).ttl(20 * 8).build());
            DirectorLog.log(p, "gate", "entered the ritual gate " + g.id + " (run " + run.runIndex + ")");
            arrive(p, g, 0, 1);
            return true;
        }
        var w = SignalWindow.builder(SignalWindow.Kind.GATE, Component.literal(plan.rank().label + "-rank · " + plan.theme().displayName))
                .row("Floor", rejoin + " of " + plan.floors())
                .row("Layout", plan.layout().displayName + " · " + plan.layout().hint);
        if (!plan.modifiers().isEmpty()) w.row("Modifiers", String.join(", ", plan.modifiers().stream().map(m -> m.displayName).toList()));
        String twistLine = Twists.entryLine(plan);
        String echoLine = Modifiers.entryLine(plan);
        if (twistLine != null || echoLine != null) {
            var body = Component.empty();
            if (twistLine != null) body.append(Component.literal(twistLine).withStyle(plan.is(Twist.RED_GATE) ? ChatFormatting.RED : ChatFormatting.WHITE));
            if (echoLine != null) body.append(Component.literal((twistLine != null ? " " : "") + echoLine).withStyle(ChatFormatting.WHITE));
            w.body(body);
        }
        String fights = partyFights(p);
        if (fights != null) w.row("Fights", fights);
        w.footer(Component.literal(plan.friendly() ? "No one here wants to fight you." : "Find the Rest Shrine."));
        Signal.send(p, w.priority(4).ttl(20 * 8).build());
        DirectorLog.log(p, "gate", "entered gate " + g.id + " (run " + run.runIndex + ")");
        arrive(p, g, 0, rejoin);
        return true;
    }

    /** Two or more inside at once: nobody's run in this gate is a solo run any more. */
    static void company(MinecraftServer server, GateRecord g) {
        for (java.util.UUID u : g.inside) {
            ServerPlayer o = server.getPlayerList().getPlayer(u);
            if (o != null && run(o).gateId == g.id) run(o).company = true;
        }
    }

    /** Puts the player on a floor (already teleported there): resets the floor clock and wakes the floor. */
    static void arrive(ServerPlayer p, GateRecord g, int area, int floor) {
        MinecraftServer server = p.level().getServer();
        RunState run = run(p);
        run.area = area;
        run.floor = floor;
        run.floorStartedAt = now(server);
        run.damageFloor = 0;
        run.killXpFloor = 0;
        run.noise = 0;
        if (g.realm.isPresent()) {
            dev.awaken.gates.realms.RealmLive.arrive(p, g);
            GateRegistry.get(server).setDirty();
            Hud.send(p);
            return;
        }
        FloorLayout f = GateLayout.of(g.plan).floor(area, floor);
        FloorState fs = g.floor(area, floor);
        ServerLevel gl = GateService.levelOf(server, f);
        if (!fs.entered()) {
            fs.enteredAt = now(server);
            if (gl != null && f != null) Rooms.floorFirstEntered(gl, g, f);
        }
        if (gl != null && f != null) {
            Where at = Where.at(server, p.blockPosition());
            if (at != null && at.room() != null) Rooms.prepareAround(gl, g, f, at.room());
        }
        Modifiers.applyTo(p, g);
        Twists.arrive(p, g, run, f);
        if (area == 0 && floor < g.plan.floors()) GateService.pregenFloor(server, g, 0, floor + 1);
        if (area == 1 && floor == 1) GateService.pregenFloor(server, g, 1, 2);
        RigDirector.sendScene(p);
        dev.awaken.gates.worlds.WorldsLive.arrive(p, g, f);
        if ((floor > 1 || area == 1) && (f == null || f.world.isEmpty())) { // a world floor's title card says it instead
            Signal.toast(p, Component.literal((area == 1 ? (g.plan.is(Twist.GATE_WITHIN) ? "Inner gate · " : "Second gate · ") : "")
                    + "Floor " + floor + (f != null && f.bossFloor ? " · the Lord waits" : "")));
        }
        GateRegistry.get(server).setDirty();
        Hud.send(p);
    }

    // ---- ticking ----------------------------------------------------------------------------------------------------

    static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            RunState run = run(p);
            if (!run.active()) continue;
            if ((t + p.getId()) % 10 != 0) continue;
            tickPlayer(server, p, run, t);
        }
    }

    static void tickPlayer(MinecraftServer server, ServerPlayer p, RunState run, int t) {
        GateRecord g = GateRegistry.get(server).gate(run.gateId);
        if (g == null || g.state == GateState.RELEASED) {
            lost(p, run, "The gate collapsed behind you. Your Satchel came with you.");
            return;
        }
        if (!GateService.inGate(p)) {
            if (p.isAlive()) lost(p, run, "You were pulled out of the gate. Your Satchel came with you.");
            return;
        }
        if (g.realm.isPresent()) {
            dev.awaken.gates.realms.RealmLive.tickPlayer(server, p, run, g, t);
            return;
        }
        ServerLevel gl = (ServerLevel) p.level();
        Where w = Where.at(server, p.blockPosition());
        if (w == null || w.gate().id != g.id || w.floor() == null) {
            // fell out of the dungeon (or noclip): put them back at the floor's entrance
            if (p.getY() < Cells.floorY(6) - 40 || w == null || w.gate().id != g.id) {
                BlockPos e = GateService.entrance(g, run.area, run.floor);
                ServerLevel back = GateService.levelOf(server, g, run.area, run.floor);
                p.teleportTo(back != null ? back : gl, e.getX() + 0.5, e.getY(), e.getZ() + 0.5, Set.of(), p.getYRot(), p.getXRot(), true);
            }
            return;
        }
        if (w.area() != run.area || w.floorNo() != run.floor) arrive(p, g, w.area(), w.floorNo());
        FloorLayout f = w.floor();
        // at the bars of a room your party is sealed in: you're let through (SPEC "Together")
        if (Rooms.admitAtBars(gl, p, g, f)) return;
        Room r = w.room();
        if (r != null) {
            Rooms.prepareAround(gl, g, f, r);
            Rooms.enter(gl, p, g, f, r, w.x(), w.z());
            dev.awaken.gates.worlds.WorldLive.enter(gl, p, g, f, r);
            if (r.id == f.end && !f.bossFloor) floorCleared(p, g, run, f);
        }
        Modifiers.tickPlayer(p, g, run, f, r);
        Twists.tickPlayer(p, g, run, f, r);
        if (((t + p.getId()) / 10) % 2 == 0) Hud.send(p);
    }

    /** Per gate, once a second: pressure, rising water, collapse, twist actors, room bookkeeping. */
    static void tickGates(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        List<ServerLevel> levels = GateService.levels(server);
        if (levels.isEmpty()) return;
        for (GateRecord g : List.copyOf(GateRegistry.get(server).all())) {
            if (g.state != GateState.ACTIVE && !(g.state == GateState.CLEARED && !g.inside.isEmpty())) continue;
            if (g.realm.isPresent()) continue; // a Realm's own life is RealmLive's; none of the floors' clocks apply
            // each level's players (an open land's are under the sky): every tick groups them by their floor
            for (ServerLevel gl : levels) {
                Pressure.tick(gl, g);
                Modifiers.tickGate(gl, g);
                Twists.tickGate(gl, g);
            }
        }
    }

    // ---- floors -----------------------------------------------------------------------------------------------------

    static void floorCleared(ServerPlayer p, GateRecord g, RunState run, FloorLayout f) {
        if (run.clearedFloor(f.area, f.floor)) return;
        MinecraftServer server = p.level().getServer();
        run.cleared.add(f.area + ":" + f.floor);
        if (!g.floorsPaid.add(p.getUUID() + " " + f.area + ":" + f.floor)) {
            // walked back through a floor you already cleared: the shrine is open and mends you, it pays nothing twice
            GateRegistry.get(server).setDirty();
            Modifiers.allowHeal(p);
            p.heal(p.getMaxHealth() * 0.3F);
            Signal.toast(p, Component.literal("Floor " + f.floor + " · already cleared. The shrine is open."));
            return;
        }
        GateRegistry.get(server).setDirty();
        run.floorsCleared++;
        dev.awaken.gates.worlds.WorldsLive.cleared(p, f);
        double reward = floorReward(p, g, f.area, f.floor);
        double bonus = reward * (1 - Curve.KILL_SHARE);
        run.satchelXp += bonus;
        if (f.plannedMobs == 0) {
            // no monsters to pay the kill share (Friendly, Hollow): it lands now
            Progression.grantXp(p, reward * Curve.KILL_SHARE, Progression.XpSource.GATE_KILL);
        }
        Progression.count(p, Counters.FLOORS_CLEARED);
        Progression.count(p, Counters.FLOOR_STREAK_NO_EARLY_EXTRACT);
        GateMemory mem = p.getData(GatesRegistry.MEMORY.get());
        if (f.area == 0 && f.floor > mem.comfortFloor()) Progression.count(p, "awaken:floors_pushed_past_comfort");
        long took = now(server) - run.floorStartedAt;
        mem.echoFloorTicks = took;
        mem.echoFloorRooms = Math.max(1, f.criticalPath().size());
        Twists.floorCleared(p, g, run, f, took);
        float heal = p.getMaxHealth() * 0.3F;
        Modifiers.allowHeal(p);
        p.heal(heal);
        p.level().playSound(null, p.blockPosition(), GatesRegistry.SND_SHRINE.get(), SoundSource.PLAYERS, 1F, 1F);
        dev.awaken.core.audio.AudioCues.play(p, dev.awaken.core.audio.Cue.SHRINE);
        boolean red = g.plan.is(Twist.RED_GATE) && !g.bossDead;
        Signal.send(p, SignalWindow.builder(SignalWindow.Kind.NOTICE, Component.literal("Floor " + f.floor + " cleared"))
                .row("Satchel XP", "+" + Math.round(bonus) + "  (carrying " + Math.round(run.satchelXp) + ")")
                .row("Satchel", Satchel.count(run.satchel) + " stack" + (Satchel.count(run.satchel) == 1 ? "" : "s") + " (press E to see them)")
                .body(Component.literal(red ? "The exit is sealed. Only the Seal remains."
                        : "Rest at the Shrine to carry it out, or break the Seal and go deeper."))
                .ttl(20 * 7).build());
        DirectorLog.log(p, "gate", "floor " + label(f.area, f.floor) + " of gate " + g.id + " cleared in " + took / 20 + " s");
        Hud.send(p);
    }

    /** Through the Seal: one floor deeper (main → next floor; second/inner gate floor 1 → 2). */
    public static void descend(ServerPlayer p) {
        RunState run = run(p);
        GateRecord g = gateOf(p);
        if (g == null) return;
        if (!run.clearedFloor(run.area, run.floor)) {
            Signal.toast(p, Component.literal("The Seal won't break until the floor is yours."));
            return;
        }
        int next = run.floor + 1;
        FloorLayout f = GateLayout.of(g.plan).floor(run.area, next);
        if (f == null) return;
        ServerLevel gl = (ServerLevel) p.level();
        BlockPos e = GateService.entrance(g, run.area, next);
        gl.playSound(null, p.blockPosition(), GatesRegistry.SND_SEAL.get(), SoundSource.PLAYERS, 1F, 1F);
        dev.awaken.gates.worlds.WorldsLive.journey(p, f);
        // the next floor may stand under the open sky (or come back from it): its own level
        ServerLevel to = GateService.levelOf(p.level().getServer(), f);
        p.teleportTo(to != null ? to : gl, e.getX() + 0.5, e.getY(), e.getZ() + 0.5, Set.of(), GateService.entranceYaw(g, run.area, next), 0F, true);
        if (run.area == 0 && next > p.getData(GatesRegistry.MEMORY.get()).comfortFloor()) {
            DirectorLog.log(p, "gate", "deeper than your usual (" + p.getData(GatesRegistry.MEMORY.get()).comfortFloor() + ")");
        }
        arrive(p, g, run.area, next);
    }

    // ---- leaving ----------------------------------------------------------------------------------------------------

    /** Rest Shrine → Extract: claim the Satchel and walk out of the gate mouth. */
    public static void extract(ServerPlayer p, boolean force) {
        RunState run = run(p);
        GateRecord g = gateOf(p);
        if (g == null) return;
        if (!force && g.plan.is(Twist.RED_GATE) && !g.bossDead) {
            Signal.toast(p, Component.literal("The exit is sealed. Only the Lord's death opens it."));
            return;
        }
        if (!force && !run.clearedFloor(run.area, run.floor)) return;
        bankSatchel(p, g, run, label(run.area, run.floor), "extract", "");
        GateMemory mem = p.getData(GatesRegistry.MEMORY.get());
        if (run.area == 0) mem.extractedAt(run.floor);
        boolean early = !(run.area == 0 && run.floor >= g.plan.floors());
        if (early) Progression.setCounter(p, Counters.FLOOR_STREAK_NO_EARLY_EXTRACT, 0);
        finishedGate(p, g, run);
        endRun(p, g, true);
        Claims.deliver(p);
    }

    /** Moves the whole Satchel into a PENDING claim (loot moves; nothing is copied). */
    static boolean bankSatchel(ServerPlayer p, GateRecord g, RunState run, String floorLabel, String kind, String note) {
        // what you left in chests you opened, and what a hoard holds for you, comes with the Satchel (SPEC §73.4)
        List<ItemStack> left = dev.awaken.core.api.LootApi.sweep(p, false);
        for (ItemStack s : left) Spoils.toSatchel(p, run, s);
        if (!left.isEmpty() && note.isEmpty()) note = "From chests you left: " + left.size() + (left.size() == 1 ? " thing." : " things.");
        if (run.satchel.isEmpty() && run.satchelXp <= 0) return true;
        List<ItemStack> items = Satchel.drain(run.satchel);
        double xp = run.satchelXp;
        run.satchelXp = 0;
        Claim c = new Claim(claimId(g, run, floorLabel, p), p.getUUID(), g.id, items, xp, kind, note);
        if (!Claims.write(p, c)) {
            // already claimed under this id: hold it for you rather than put it back into a run that may be ending
            keepRefused(p, items, xp, kind);
            return false;
        }
        return true;
    }

    /** Keeps a Realm player's Satchel safe where they stand (a Waystone, SPEC §50.7). */
    public static void bankHere(ServerPlayer p, GateRecord g, String where) {
        RunState run = run(p);
        bankSatchel(p, g, run, where + "@" + now(p.level().getServer()), "extract", "");
    }

    /** A claim whose id was already used: its loot is held for you and its XP granted now, never lost with the run. */
    private static void keepRefused(ServerPlayer p, List<ItemStack> items, double xp, String kind) {
        for (ItemStack s : items) Spoils.hold(p, s);
        if (xp > 0) Progression.grantXp(p, xp, "boss".equals(kind) ? Progression.XpSource.GATE_BOSS : Progression.XpSource.GATE_FLOOR);
    }

    /** Things that happen once a run ends well (extracted or the Lord fell): Day's End, twists seen. */
    static void finishedGate(ServerPlayer p, GateRecord g, RunState run) {
        Claims.countGateToday(p);
        GateMemory mem = p.getData(GatesRegistry.MEMORY.get());
        if (g.plan.twist() != Twist.NONE && mem.countTwist(g.id)) Progression.count(p, Counters.TWISTS_SEEN);
    }

    /** Walking into the exit portal after the Lord: bank whatever was picked up since, and leave. */
    public static void exitPortal(ServerPlayer p) {
        RunState run = run(p);
        GateRecord g = gateOf(p);
        if (g == null) return;
        // a Realm's arch is always the way home (SPEC §50.7): the Satchel comes with you whenever you take it
        boolean realm = g.realm.isPresent();
        if (!(g.bossDead || g.annexBossDead || realm)) return;
        bankSatchel(p, g, run, "exit", "extract", "");
        if (realm && !g.bossDead) finishedGate(p, g, run);
        endRun(p, g, true);
        Claims.deliver(p);
    }

    /** Ends the run; {@code teleport} sends the player out of the gate mouth. */
    public static void endRun(ServerPlayer p, GateRecord g, boolean teleport) {
        MinecraftServer server = p.level().getServer();
        dev.awaken.core.api.RidingHooks.leftRun(p); // a bond ends with the run (SPEC §55)
        Modifiers.removeFrom(p);
        Twists.leave(p, g);
        p.setData(GatesRegistry.RUN.get(), RunState.none());
        RigDirector.leave(p);
        if (teleport && p.isAlive()) {
            ServerLevel over = server.overworld();
            BlockPos out = g != null && g.structurePlaced ? g.mouth() : over.getRespawnData().pos();
            float yaw = g == null ? 0 : (g.axis == 0 ? 0F : -90F);
            // out once the land at the mouth is made (SPEC §28.9, "Arrivals"); the gate lets go of you either way
            dev.awaken.core.api.Passage.go(p, over, out.getX() + 0.5, out.getZ() + 0.5, () -> {
                BlockPos to = g != null && g.structurePlaced ? out
                        : over.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, out);
                if (g != null && !storyGate(g)) crossing(p, g, false, -1);
                p.teleport(new TeleportTransition(over, GateService.center(to), Vec3.ZERO, yaw, 0F, TeleportTransition.PLAY_PORTAL_SOUND));
                over.playSound(null, to, GatesRegistry.SND_EXIT.get(), SoundSource.PLAYERS, 1F, 1F);
                leftGate(server, p, g);
            }, () -> leftGate(server, p, g));
        } else {
            leftGate(server, p, g);
        }
    }

    /** The gate lets go of a player whose run ended, once they're out of it. */
    private static void leftGate(MinecraftServer server, ServerPlayer p, GateRecord g) {
        // only after you are out: a cleared gate can't be released while you still stand in its cell
        if (g != null) {
            g.inside.remove(p.getUUID());
            if (g.inside.isEmpty()) {
                ServerLevel gl = GateService.gateLevel(server);
                if (gl != null) Rooms.unsealAll(gl, g);
                if (g.state == GateState.ACTIVE) GateService.setState(server, g, GateState.OPEN);
                else if (g.state == GateState.CLEARED) GateService.release(server, g);
            }
            GateRegistry.get(server).setDirty();
        }
        Hud.clear(p);
        if (g != null) GatePayloads.syncBeaconsAround(server, g.pos);
    }

    /** The run's gate is gone (or you were pulled out): keep the Satchel, send you home. */
    static void lost(ServerPlayer p, RunState run, String why) {
        MinecraftServer server = p.level().getServer();
        GateRecord g = GateRegistry.get(server).gate(run.gateId);
        for (ItemStack s : dev.awaken.core.api.LootApi.sweep(p, false)) Spoils.toSatchel(p, run, s); // chests you left things in (SPEC §73.4)
        if (!run.satchel.isEmpty() || run.satchelXp > 0) {
            List<ItemStack> items = Satchel.drain(run.satchel);
            Claim c = new Claim(run.gateId + ":lost" + run.runIndex + "-" + run.startedAt + ":" + p.getUUID(), p.getUUID(), run.gateId,
                    items, run.satchelXp, "recover", why);
            if (!Claims.write(p, c)) keepRefused(p, items, run.satchelXp, "recover");
            run.satchelXp = 0;
        }
        DirectorLog.log(p, "gate", "run in gate " + run.gateId + " ended: " + why);
        boolean inGate = GateService.inGate(p);
        if (g != null) endRun(p, g, inGate);
        else {
            Modifiers.removeFrom(p);
            p.setData(GatesRegistry.RUN.get(), RunState.none());
            Hud.clear(p);
            if (inGate) {
                ServerLevel over = server.overworld();
                BlockPos home = over.getRespawnData().pos();
                // home once its land is made (SPEC §28.9, "Arrivals")
                dev.awaken.core.api.Passage.go(p, over, home.getX() + 0.5, home.getZ() + 0.5, () -> {
                    BlockPos to = over.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, home);
                    p.teleport(new TeleportTransition(over, GateService.center(to), Vec3.ZERO, 0F, 0F, TeleportTransition.PLAY_PORTAL_SOUND));
                });
            }
        }
        Claims.deliver(p);
    }

    // ---- the Lord ---------------------------------------------------------------------------------------------------

    /** The Gate Lord (or the second gate's Lord, or the inner gate's keeper) fell. Everyone on that floor claims. */
    public static void lordDefeated(ServerLevel level, GateRecord g, FloorLayout f, LivingEntity lord, ServerPlayer killer) {
        MinecraftServer server = level.getServer();
        boolean main = f.area == 0;
        if (main) {
            if (g.bossDead) return;
            g.bossDead = true;
            g.clearedAt = now(server);
            GateService.setState(server, g, GateState.CLEARED);
            // it fell with nobody inside (fire, poison, a burst): nobody will walk out to release it
            if (g.inside.isEmpty()) dev.awaken.core.Later.run(server, 1, () -> GateService.release(server, g));
        } else {
            if (g.annexBossDead) return;
            g.annexBossDead = true;
        }
        boolean realm = g.realm.isPresent();
        Room arena = realm ? null : f.room(f.end);
        if (!realm) Rooms.lock(level, g, f, arena, false);
        long t = now(server);
        // from version 10 the hoard rises as a chest where the Lord stood, and holds each fighter's share (SPEC §73.2)
        BlockPos hoard = null;
        int hoardGrade = 0;
        if (g.plan.contentVersion() >= GatePlan.CHESTS_VERSION && !g.plan.ritual()) {
            List<ServerPlayer> fighters = new ArrayList<>();
            for (ServerPlayer p : level.players()) {
                RunState run = run(p);
                if (run.gateId == g.id && (realm || run.area == f.area && run.floor == f.floor)) fighters.add(p);
            }
            BlockPos at = lord != null ? lord.blockPosition() : killer != null ? killer.blockPosition() : fighters.isEmpty() ? null : fighters.get(0).blockPosition();
            if (at != null && !fighters.isEmpty()) {
                hoardGrade = dev.awaken.core.api.LootApi.hoardGrade(fighters, g.plan.rank().ordinal(), level.getRandom());
                hoard = dev.awaken.core.api.LootApi.placeHoard(level, at, hoardGrade, g.plan.rank().ordinal(), f.theme.id);
                if (hoard == null) hoardGrade = 0;
            }
        }
        for (ServerPlayer p : level.players()) {
            RunState run = run(p);
            if (run.gateId != g.id || !realm && (run.area != f.area || run.floor != f.floor)) continue;
            claimLord(p, g, run, f, killer == p, t, hoard, hoardGrade);
            // the Sky Leviathan's trial: the Lord fell, the sky is theirs (SPEC §17.18)
            if (main && g.plan.skybornTrial() && !run.riding) dev.awaken.core.api.TrialHooks.done(p, dev.awaken.core.api.TrialHooks.SKYBORN, 0, 0);
        }
        if (realm) dev.awaken.gates.realms.RealmLive.lordFell(level, g);
        else Twists.lordDefeated(level, g, f, arena);
        GateRegistry.get(server).setDirty();
    }

    private static void claimLord(ServerPlayer p, GateRecord g, RunState run, FloorLayout f, boolean killer, long t, @org.jspecify.annotations.Nullable BlockPos hoardChest, int hoardGrade) {
        boolean main = f.area == 0;
        GatePlan plan = g.plan;
        run.cleared.add(f.area + ":" + f.floor);
        // a Realm has no floors to pay as you go: the Lord pays what the Wardens haven't already
        double reward = g.realm.isPresent() ? dev.awaken.gates.realms.RealmLive.pool(p, g) * (1 - dev.awaken.gates.realms.RealmLive.banked(p.level().getServer(), g))
                : floorReward(p, g, f.area, f.floor);
        run.satchelXp += reward * (1 - Curve.KILL_SHARE);
        GateMemory mem = p.getData(GatesRegistry.MEMORY.get());
        boolean pity = mem.bossesSinceCore >= 3;
        List<ItemStack> hoard = Loot.boss(plan.rank(), f.theme, p.getRandom(), plan.has(Modifier.FORTUNE), pity,
                Progression.perk(p, Perks.LOOT_BONUS));
        boolean core = hoard.stream().anyMatch(Loot::isPowerCore);
        mem.bossesSinceCore = core ? 0 : mem.bossesSinceCore + 1;
        if (hoardChest == null) for (ItemStack s : hoard) Spoils.toSatchel(p, run, s);
        // first clear (SPEC §50.3): half the whole gate's floors again, once for each theme and rank
        double first = 0;
        if (main && !g.scripted && !plan.ritual() && !plan.leaperTrial() && !plan.skybornTrial() && mem.firstClear(plan.theme().id, plan.rank().label)) {
            for (int floor = 1; floor <= plan.floors(); floor++) first += Curve.FIRST_CLEAR * floorReward(p, g, 0, floor);
        }
        // the XP lands here and now, level by level (SPEC §50.4); the loot still goes home with you
        double landing = run.satchelXp + first;
        run.satchelXp = 0;
        bankSatchel(p, g, run, label(f.area, f.floor), "boss", "");
        // the hoard is theirs from now: in the chest to open, and fetched when they walk out if they never do
        if (hoardChest != null) dev.awaken.core.api.LootApi.owe(p, hoardChest, hoard);
        if (main) dev.awaken.core.api.LootApi.gateCleared(p, hoardGrade);
        LordPay.start(p, landing);
        if (main) {
            dev.awaken.core.api.ArmsApi.lordSpoils(p, plan.rank().label, plan.theme().id); // Spoils: a weapon of the Lord's style, by rank (docs/arms-progression/PLAN.md §3.7)
            dev.awaken.core.api.ArmsApi.lordPattern(p, g.key(), plan.theme().id);
        } // the Lord's hoard carries the pattern when the bearer wasn't downed
        Progression.count(p, Counters.FLOORS_CLEARED);
        if (main && run.riding) {
            finishedGate(p, g, run); // a rider's clear earns no rank credit and sets no records (SPEC §55); the counters refuse them too
        } else if (main) {
            Progression.count(p, Counters.GATES_CLEARED);
            if (run.damageFloor <= 0) Progression.count(p, Counters.BOSS_FLOORS_NO_DAMAGE);
            if (run.damageRun <= 0) Progression.count(p, Counters.GATES_NO_HIT);
            // bosses_killed / bosses_killed_unarmed are counted by the mobs module for every boss, Gate Lords included
            if (plan.is(Twist.RED_GATE)) Progression.setCounter(p, "awaken:latent/red_gate_cleared", 1);
            if (!run.scoutedAtEntry && t - run.startedAt <= 20 * 60 * 20) Progression.setCounter(p, "awaken:gate_cleared_unscouted_fast", 1);
            // solo: nobody else was inside with you at any point of this run (the party set only ever grows)
            if (!run.company && !Twists.echoesSeen(g)) Progression.count(p, "awaken:gates_solo_no_echo");
            mem.twistStreak = plan.twist() != Twist.NONE ? mem.twistStreak + 1 : 0;
            if (mem.twistStreak >= 3) Progression.setCounter(p, "awaken:latent/three_twists_row", 1);
            if (mem.themesCleared.add(plan.theme().id)) Progression.markNewThing(p, "gate theme " + plan.theme().displayName);
            String moment = plan.theme().displayName + " " + plan.rank().label + "-rank cleared"
                    + (run.damageRun <= 0 ? ", no hits" : run.damageFloor <= 0 ? ", Lord untouched" : "")
                    + " in " + (t - run.startedAt) / 1200 + " min";
            if (run.damageRun <= 0 || plan.twist() != Twist.NONE || plan.rank().ordinal() > Progression.rank(p).ordinal()) Progression.bestMoment(p, moment);
            finishedGate(p, g, run);
        } else if (plan.is(Twist.DOUBLE_GATE) && !run.riding) {
            Progression.setCounter(p, "awaken:latent/double_gate_cleared", 1);
            Progression.bestMoment(p, "Survived a Double Gate (" + plan.theme().displayName + ")");
        }
        p.level().playSound(null, p.blockPosition(), GatesRegistry.SND_CLEARED.get(), SoundSource.PLAYERS, 1.2F, 1F);
        String title = main ? "Gate cleared" : plan.is(Twist.DOUBLE_GATE) ? "The second gate falls" : "The inner gate is quiet";
        var cleared = SignalWindow.builder(SignalWindow.Kind.GATE, Component.literal(title))
                .row("Lord", main ? Rooms.capital(plan.theme().bossName) : "the keeper")
                .row("Claimed", "the Satchel and the hoard");
        if (landing > 0) cleared.row("XP", "+" + Math.round(landing));
        if (first > 0) cleared.row("First time here", "+" + Math.round(first) + " of that");
        Signal.send(p, cleared
                .body(Component.literal(main && plan.is(Twist.DOUBLE_GATE) ? "A wall cracks open behind the Lord's throne..."
                        : main ? "The way out is open." : "A way back opens."))
                .priority(6).ttl(20 * 9).build());
        Hud.send(p);
    }

    // ---- death ------------------------------------------------------------------------------------------------------

    /** HIGH priority: runs before other death listeners so Cheat Death can cancel the death. */
    static void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        RunState run = run(p);
        if (!run.active()) return;
        MinecraftServer server = p.level().getServer();
        GateRecord g = GateRegistry.get(server).gate(run.gateId);
        if (Progression.perk(p, Perks.CHEAT_DEATH_PER_GATE) > 0 && !run.cheatDeathUsed) {
            e.setCanceled(true);
            run.cheatDeathUsed = true;
            Modifiers.allowHeal(p);
            p.setHealth(Math.max(1F, p.getMaxHealth() * 0.4F));
            p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 3));
            p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
            Signal.toast(p, Component.literal("Nothing can touch you. Not yet."));
            DirectorLog.log(p, "gate", "cheat death used in gate " + run.gateId);
            return;
        }
        if (g != null && dev.awaken.core.api.FightsHooks.goesDown(p)) {
            // someone of their party still stands on this floor: down, to be lifted, not dead yet (SPEC §70.3)
            e.setCanceled(true);
            return;
        }
        AwakenConfig.Difficulty diff = dev.awaken.core.api.FightsHooks.deathCost(p); // Story's rules on Gentle (SPEC §70.4)
        if (g != null && run.riding) {
            // past the thread's reach, so nothing caught them (SPEC §55): they go home, but riders never lose the Satchel
            bankSatchel(p, g, run, "r" + label(run.area, run.floor), "recover", "You were too far from your partner for the thread to catch you. You kept what you carried.");
            stashGear(p);
            DirectorLog.log(p, "gate", "fell riding along in gate " + run.gateId + ", out of the thread's reach: no loss");
            endRun(p, g, false);
            return;
        }
        if (g != null && g.scripted) {
            // the story's first gate is where you learn: dying here keeps your Satchel and leaves no Fracture
            bankSatchel(p, g, run, "f" + label(run.area, run.floor), "recover", "The first gate is forgiving. You kept what you carried.");
            stashGear(p);
            DirectorLog.log(p, "gate", "died in the story's first gate on floor " + label(run.area, run.floor) + ": no loss");
            endRun(p, g, false);
            return;
        }
        if (g != null && dev.awaken.above.Above.consumeCloneSave(p)) {
            // The Clone Vat grew a body for you: the whole Satchel comes back with it (the claim window says so).
            bankSatchel(p, g, run, "c" + label(run.area, run.floor), "clone", "");
        }
        // the Second Strap (SPEC §73.9): the best prize taken this gate leaves the Satchel before the Satchel is lost
        ItemStack strapped = g == null ? ItemStack.EMPTY : dev.awaken.core.api.LootApi.strapped(p, run.satchel);
        List<ItemStack> kept = satchelOnDeath(run, diff);
        if (!strapped.isEmpty()) {
            kept = new ArrayList<>(kept);
            kept.add(0, strapped);
        }
        // what you left in chests goes the Satchel's way (Story keeps half); a fallen Lord's hoard was already won (SPEC §73.4)
        List<ItemStack> fromChests = diff == AwakenConfig.Difficulty.STORY ? dev.awaken.core.api.LootApi.sweep(p, true) : dev.awaken.core.api.LootApi.forfeit(p);
        if (!fromChests.isEmpty()) {
            kept = new ArrayList<>(kept);
            kept.addAll(fromChests);
        }
        if (g != null && (!kept.isEmpty() || (diff == AwakenConfig.Difficulty.STORY && run.satchelXp > 0))) {
            double xp = diff == AwakenConfig.Difficulty.STORY ? run.satchelXp * 0.5 : 0;
            if (!Claims.write(p, new Claim(claimId(g, run, "d" + label(run.area, run.floor), p), p.getUUID(), g.id, kept, xp, diff == AwakenConfig.Difficulty.STORY ? "death" : "kept",
                    (strapped.isEmpty() ? "" : "The Second Strap held on to your " + strapped.getHoverName().getString() + ". ")
                            + (diff == AwakenConfig.Difficulty.STORY ? "Story mode: half of what you carried is yours."
                            : strapped.isEmpty() || !fromChests.isEmpty() ? "The Lord's hoard was already yours." : "")))) keepRefused(p, kept, xp, "death");
        }
        run.satchelXp = 0;
        if (diff != AwakenConfig.Difficulty.STORY) Progression.fracture(p, FRACTURE_TICKS);
        if (g != null) {
            FloorLayout f = GateLayout.of(g.plan).floor(run.area, run.floor);
            if (f != null && f.bossFloor) Progression.addInsight(p, g.plan.lordId());
        }
        stashGear(p);
        DirectorLog.log(p, "gate", "died in gate " + run.gateId + " on floor " + label(run.area, run.floor) + " (" + diff + ")");
        endRun(p, g, false);
    }

    /** What the Satchel leaves you on death: STORY keeps half, every other difficulty keeps nothing. Empties the Satchel. */
    public static List<ItemStack> satchelOnDeath(RunState run, AwakenConfig.Difficulty diff) {
        if (diff == AwakenConfig.Difficulty.STORY) return Satchel.keepHalf(run.satchel);
        run.satchel.clear();
        return List.of();
    }

    /** Your gear survives a gate death: it is held aside before the inventory would drop, and returned on respawn. */
    static void stashGear(ServerPlayer p) {
        Inventory inv = p.getInventory();
        List<GearStash.Slot> slots = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) slots.add(new GearStash.Slot(i, s.copy()));
        }
        inv.clearContent();
        p.setData(GatesRegistry.STASH.get(), new GearStash(slots, p.experienceLevel, p.experienceProgress, p.totalExperience));
        p.experienceLevel = 0;
        p.experienceProgress = 0;
        p.totalExperience = 0;
    }

    static void restoreGear(ServerPlayer p) {
        GearStash s = p.getData(GatesRegistry.STASH.get());
        if (s.isEmpty()) return;
        Inventory inv = p.getInventory();
        for (GearStash.Slot slot : s.slots()) {
            ItemStack st = slot.stack().copy();
            if (slot.index() < inv.getContainerSize() && inv.getItem(slot.index()).isEmpty()) inv.setItem(slot.index(), st);
            else Spoils.give(p, st);
        }
        p.experienceLevel = s.xpLevel();
        p.experienceProgress = s.xpProgress();
        p.totalExperience = s.xpTotal();
        p.setData(GatesRegistry.STASH.get(), GearStash.EMPTY);
        Signal.toast(p, Component.literal("Your gear came back with you."));
    }

    static void onRespawn(ServerPlayer p) {
        restoreGear(p);
        Claims.deliver(p);
    }

    static void onLogin(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        RunState run = run(p);
        if (run.active()) {
            GateRecord g = GateRegistry.get(server).gate(run.gateId);
            if (g == null || g.state == GateState.RELEASED || g.state == GateState.BROKEN || !GateService.inGate(p)) {
                lost(p, run, "The gate collapsed behind you. Your Satchel came with you.");
            } else if (run.riding) {
                // a thread doesn't survive either of you leaving (SPEC §55): out safely rather than alone and unprotected
                lost(p, run, "The thread let go while you were away, so you've been brought out. Your Satchel came with you.");
            } else {
                g.inside.add(p.getUUID());
                if (g.inside.size() > 1) company(server, g);
                GateRegistry.get(server).setDirty();
                // the floor's clock stood still while you were away: no backlog of pressure waves on return
                if (run.leftAt >= 0) {
                    long away = Math.max(0, now(server) - run.leftAt);
                    run.floorStartedAt += away;
                    run.leftAt = -1;
                }
                Modifiers.applyTo(p, g);
                RigDirector.sendScene(p);
                // the Inverted disguise doesn't survive a logout (puppets are never saved): put it back on
                if (g.plan.is(Twist.INVERTED)) {
                    FloorLayout f = GateLayout.of(g.plan).floor(run.area, run.floor);
                    if (f != null) Twists.spawnPuppet(p, g, f);
                }
                Hud.send(p);
            }
        } else if (GateService.inGate(p) && !p.isCreative() && !p.isSpectator()) {
            // standing in a gate with no run (a cell that was cleaned up): bring them home
            ServerLevel over = server.overworld();
            BlockPos home = over.getRespawnData().pos();
            // home once its land is made (SPEC §28.9, "Arrivals")
            dev.awaken.core.api.Passage.go(p, over, home.getX() + 0.5, home.getZ() + 0.5, () -> {
                BlockPos to = over.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, home);
                p.teleport(new TeleportTransition(over, GateService.center(to), Vec3.ZERO, 0F, 0F, TeleportTransition.DO_NOTHING));
                Signal.toast(p, Component.literal("The gate you were in is gone."));
            });
        }
        if (p.isAlive()) restoreGear(p);
        Claims.deliver(p);
    }

    // ---- kills and pickups ------------------------------------------------------------------------------------------

    /** Kill XP: 40% of the floor reward split across the floor's planned monsters, granted live, capped at that 40%. */
    static void onKill(ServerPlayer p, GateRecord g, LivingEntity dead, MobRole role) {
        RunState run = run(p);
        if (run.gateId != g.id) return;
        run.kills++;
        FloorLayout f = GateLayout.of(g.plan).floor(run.area, run.floor);
        if (f == null) return;
        boolean realm = g.realm.isPresent();
        double budget = (realm ? dev.awaken.gates.realms.RealmLive.pool(p, g) : floorReward(p, g, run.area, run.floor)) * Curve.KILL_SHARE;
        int units = realm ? dev.awaken.gates.realms.RealmLive.units(g) : Math.max(1, xpUnits(f));
        int weight = switch (role.role()) {
            case ELITE -> 2;
            case WARDEN -> 4;
            default -> 1;
        };
        double give = Math.min(budget / units * weight, budget - run.killXpFloor);
        if (give > 0) {
            run.killXpFloor += give;
            Progression.grantXp(p, give, Progression.XpSource.GATE_KILL);
        }
        if (role.role() == MobRole.Role.ELITE || role.role() == MobRole.Role.WARDEN) {
            boolean bias = Progression.minutesSinceNewThing(p) > 20;
            for (ItemStack s : Loot.elite(g.plan.rank(), f.theme, p.getRandom(), g.plan.has(Modifier.FORTUNE), bias)) {
                String name = s.getHoverName().getString();
                boolean core = Loot.isPowerCore(s);
                Spoils.toSatchel(p, run, s);
                if (core) Signal.toast(p, Component.literal("+ " + name + " (in your Satchel)"));
            }
        }
    }

    /** Monsters the kill share is split across: everything on the main path, half of what's off it. */
    static int xpUnits(FloorLayout f) {
        List<Integer> path = f.criticalPath();
        double u = 0;
        for (Room r : f.rooms) {
            double w = r.normals + r.wave2Normals + 2.0 * (r.elites + r.wave2Elites);
            u += path.contains(r.id) ? w : w * 0.5;
        }
        return (int) Math.ceil(u);
    }

    /** Everything you pick up inside a gate goes to the Satchel (except what you dropped yourself). */
    static void onPickup(ItemEntityPickupEvent.Pre e) {
        if (!(e.getPlayer() instanceof ServerPlayer p)) return;
        RunState run = run(p);
        if (!run.active() || !GateService.inGate(p)) return;
        ItemEntity item = e.getItemEntity();
        if (item.hasPickUpDelay() || (item.getTarget() != null && !item.getTarget().equals(p.getUUID()))) return;
        if (item.getOwner() == p) return;
        ItemStack stack = item.getItem();
        int count = stack.getCount();
        e.setCanPickup(TriState.FALSE);
        Spoils.toSatchel(p, run, stack); // the Satchel never refuses (SPEC §13, "Gate spoils")
        p.take(item, count);
        item.discard();
    }

    /** Public API: put loot straight into the Satchel (it never refuses). Returns what is left: empty in a run. */
    public static ItemStack satchelAdd(ServerPlayer p, ItemStack stack) {
        RunState run = run(p);
        if (!run.active()) return stack;
        Spoils.toSatchel(p, run, stack);
        return stack;
    }

    static Rank rankOf(GateRecord g) {
        return g.plan.rank();
    }

    static void placeBlock(ServerLevel level, BlockPos p, net.minecraft.world.level.block.state.BlockState s) {
        level.setBlock(p, s, Block.UPDATE_ALL);
    }

    static boolean inOverworld(ServerPlayer p) {
        return p.level().dimension() == Level.OVERWORLD;
    }

    static ItemStack shard(int n) {
        return new ItemStack(CoreApi.ESSENCE_SHARD.get(), n);
    }
}
