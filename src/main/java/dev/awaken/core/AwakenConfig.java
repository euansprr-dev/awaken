package dev.awaken.core;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

/** World gameplay config (SYNCED: stored per world, sent to clients). See docs/SPEC.md section 11. */
public final class AwakenConfig {
    public enum Difficulty { STORY, HUNTER, HARDLINE, HARDCORE }

    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.EnumValue<Difficulty> DIFFICULTY = B
            .comment("What a death costs. STORY keeps half your Satchel; HUNTER loses it and keeps your gear;",
                    "HARDLINE adds Grave Echoes everywhere and the Penalty Zone; HARDCORE follows vanilla hardcore.")
            .defineEnum("difficulty", Difficulty.HUNTER);

    public static final ModConfigSpec.DoubleValue STORY_LENGTH = B
            .comment("Story length. 0.5 is about 50 hours to Sovereign, 1.0 about 100, 1.5 about 150.")
            .defineInRange("storyLength", 1.0, 0.25, 3.0);

    public static final ModConfigSpec.BooleanValue PLAYTEST_MODE = B
            .comment("Playtest mode: every 15 minutes a small prompt asks what you're doing next and how fun it is.",
                    "Answers and events go to world/awaken/playtest.jsonl on this computer only.")
            .define("playtestMode", false);

    public static final ModConfigSpec.BooleanValue GEAR_CURVE = B
            .comment("The gear curve (SPEC §74): each rank's weapon hits about 40% harder than the last, monsters, powers and armour",
                    "moving with it, and weapons from D up carry their rank's gift. Off: every number as it was before it. Nothing is",
                    "written on items either way, so it can be turned off and on.")
            .define("gearCurve", true);

    static {
        B.push("features");
    }

    public static final ModConfigSpec.BooleanValue GATES = B.define("gates", true);
    public static final ModConfigSpec.BooleanValue DESCENT = B.define("descent", true);
    public static final ModConfigSpec.BooleanValue LUCIDIUM = B.define("lucidium", true);
    public static final ModConfigSpec.BooleanValue VEIL = B.define("veil", true);
    public static final ModConfigSpec.BooleanValue ABOVE = B.define("above", true);
    public static final ModConfigSpec.BooleanValue HEARTH = B.define("hearth", true);
    public static final ModConfigSpec.BooleanValue STORY = B.define("story", true);
    public static final ModConfigSpec.BooleanValue ANOMALIES = B.comment("Rift tears, wandering gates and spirit processions near awakened players")
            .define("anomalies", true);
    public static final ModConfigSpec.BooleanValue LANDMARKS = B.comment("Landmark discovery, Now hints, Mira's landmark rumours and night markers over ruins")
            .define("landmarks", true);
    public static final ModConfigSpec.BooleanValue WARDS = B.comment("Precursor wards: blocks placed near Precursor sites crumble after 3 s and come back,",
                    "and a site's own walls can't be broken (SPEC §17)")
            .define("wards", true);
    public static final ModConfigSpec.BooleanValue FINDS = B.comment("Finds (SPEC 58): the small things to find and do in the overworld, in new chunks. Off: none are placed; ones already standing keep working.")
            .define("finds", true);
    public static final ModConfigSpec.BooleanValue WILDS = B.comment("The Wilds: how you arrived, the Horizon line, biome discoveries and sky-only rewards (SPEC §17)")
            .define("wilds", true);
    public static final ModConfigSpec.BooleanValue GATE_WORLDS = B.comment("Gate Worlds: new gates' floors become worlds of their theme (SPEC §38).",
                    "Off: new gates build rooms. Gates already made keep what they have.")
            .define("gateWorlds", true);
    public static final ModConfigSpec.BooleanValue GATE_REALMS = B.comment("Realms: new gates can be whole places instead of floors (SPEC §50.7).",
                    "Off: new gates are made as before. Realms already standing keep working.")
            .define("gateRealms", false);
    public static final ModConfigSpec.BooleanValue GATE_OPEN_LANDS = B.comment("Every open land, the older open floor worlds with no way laid through them too (SPEC §50.7 and §38.11).",
                    "Off: new gates are the dungeon runs, the places under a roof, the cave worlds and the open Realms (gateOpenRealms),",
                    "and a gate standing on any other open land that nobody has entered is made again. A gate someone has been in keeps what it is.")
            .define("gateOpenLands", false);
    public static final ModConfigSpec.BooleanValue GATE_BEATS = B.comment("Gates in Motion (SPEC §72): new rolled gates lay their ways, crossings and wells as beats,",
                    "short runs of slides, wall runs, mantles, hangs, ropes and swings, each proved by the body's own rules.",
                    "Off, or without the Runner's kit: new gates are made as before (plan version 2). Gates already made keep what they have.")
            .define("gateBeats", true);
    public static final ModConfigSpec.BooleanValue GATE_OPEN_REALMS = B.comment(
                    "Open Realms: the open lands that show you what to do (SPEC §50.9): a light over each Warden, seals on the Lord's",
                    "door, and a way with fights and climbs on it. Off, with gateOpenLands off too: no gate is an open land.")
            .define("gateOpenRealms", true);
    public static final ModConfigSpec.BooleanValue GATE_WORLDS_DEPTH = B.comment("Gate Worlds' depth: new gates' places get ground that rises and falls,",
                    "walls and roofs that change with height, and wild growth away from the way (SPEC §38.14).",
                    "Off: new gates are made as before it (content version 6). Gates already made keep what they have.")
            .define("gateWorldsDepth", true);
    public static final ModConfigSpec.BooleanValue LOOT_GATE_CHESTS = B.comment("Worth Opening, Stage 1 (SPEC §73.2): new gates hold graded chests that open a screen,",
                    "each player with their own contents, and a Lord's hoard rises as a chest.",
                    "Off: new gates are made with the one-click cache (content version 9). Gates already made keep what they have.")
            .define("lootGateChests", true);
    public static final ModConfigSpec.BooleanValue LOOT_WORLD_CHESTS = B.comment("Worth Opening, Stage 2 (SPEC §73.6): our own places' unopened chests become graded chests when their land loads.")
            .define("lootWorldChests", true);
    public static final ModConfigSpec.BooleanValue LOOT_FITTINGS = B.comment("Worth Opening, Stage 3 (SPEC §73.7): Fittings can be found, and fitted at the War Anvil.")
            .define("lootFittings", true);
    public static final ModConfigSpec.BooleanValue LOOT_PACK_TABLES = B.comment("Worth Opening, Stage 4 (SPEC §73.8): other mods' chests are graded, the broken and the too-rich ones pay a table of ours,",
                    "and any chest can carry one thing of ours.")
            .define("lootPackTables", true);
    public static final ModConfigSpec.BooleanValue LOOT_HEIRLOOMS = B.comment("Worth Opening, Stage 5 (SPEC §73.9): the rarest chests can hold an Heirloom.",
                    "Off: an Heirloom's place pays a weapon with two Marks, and the ones already found do nothing.")
            .define("lootHeirlooms", true);
    public static final ModConfigSpec.BooleanValue LOOT_EVERY_CHEST = B.comment("Worth Opening, Stage 6 (SPEC §73.10): every unopened chest and chest minecart of vanilla's and the other mods'",
                    "structures becomes a graded chest when its land loads, now and then a grade or two better than its place.",
                    "Off: only the rich ones do (Stage 4).")
            .define("lootEveryChest", true);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> GATE_WORLDS_OFF = B.comment(
                    "World ids new gates never pick, e.g. \"awaken:bell_crypt/sunken_belfry\"")
            .defineListAllowEmpty("gateWorldsOff", List.of(), () -> "", o -> o instanceof String);

    static {
        B.pop();
        B.push("tasks");
    }

    public static final ModConfigSpec.BooleanValue TASKS_CAP = B
            .comment("The Tasks page's short list: one row per line of work, three rows a tab, the rest under Later (SPEC 53).",
                    "Off shows every open step, as the page did before.")
            .define("cap", true);

    static {
        B.pop();
    }

    public static final ModConfigSpec SPEC = B.build();

    /** XP multiplier from the story length setting (shorter story = more XP). */
    public static double xpMultiplier() {
        return 1.0 / STORY_LENGTH.get();
    }

    /** Client-only preferences (CLIENT config). */
    public static final class Client {
        private static final ModConfigSpec.Builder C = new ModConfigSpec.Builder();
        public static final ModConfigSpec.BooleanValue CAMERA_SHAKE = C
                .comment("Screen shake on heavy hits.")
                .define("cameraShake", true);
        public static final ModConfigSpec.DoubleValue SIGNAL_TYPE_SPEED = C
                .comment("How fast Signal windows type their text (characters per tick).")
                .defineInRange("signalTypeSpeed", 3.0, 0.5, 50.0);
        public static final ModConfigSpec.BooleanValue AURA = C
                .comment("Show your rank aura.")
                .define("aura", true);

        /** How the System speaks: V2 = toasts, choice cards, story lines (default); CLASSIC = the old big window. */
        public enum SystemStyle { V2, CLASSIC }

        public static final ModConfigSpec.EnumValue<SystemStyle> SYSTEM_STYLE = C
                .comment("V2: small toasts, choice cards and story lines. CLASSIC: the old centre window (rollback).")
                .defineEnum("systemStyle", SystemStyle.V2);
        public static final ModConfigSpec.BooleanValue NOW_TRACKER = C
                .comment("Show the Now line: top left, where you're going (the destination you chose on the map, or where your",
                        "current task sends you), with its compass. Nothing when you're not going anywhere.")
                .define("nowTracker", true);
        /** Off by default since 2026-10-27 (SPEC §27.11): a new key, so the old "horizonLine = true" in a saved file is dropped. */
        public static final ModConfigSpec.BooleanValue HORIZON_LINE = C
                .comment("Show the Horizon line under the Now line: the nearest place worth exploring, and now and then one you",
                        "can't reach yet.")
                .define("horizonLineShown", false);
        /** How much the System tells you unasked (SPEC §26). */
        public enum Notifications { MINIMAL, STANDARD, GUIDED }

        public static final ModConfigSpec.EnumValue<Notifications> NOTIFICATIONS = C
                .comment("How much the System tells you unasked. STANDARD: decisions, danger and what you earned, spaced out;",
                        "small finds go quietly to the Journal (K). MINIMAL: only decisions, danger and firsts. GUIDED: small finds",
                        "show too, with shorter gaps.")
                .defineEnum("notifications", Notifications.STANDARD);
        public static final ModConfigSpec.BooleanValue TIPS = C
                .comment("Just-in-time tips: a short line in your own keys the first time something comes up, gone when you do it,",
                        "never more than a few times. Counts are kept in config/awaken-tips.json (delete it to see them again).")
                .define("tips", true);
        public static final ModConfigSpec.DoubleValue SYSTEM_SCALE = C
                .comment("Size of System cards, story lines and the Now tracker (toasts stay vanilla-sized).")
                .defineInRange("systemScale", 1.0, 0.75, 1.5);
        public static final ModConfigSpec.BooleanValue SKIP_EXPERIMENTAL_WARNING = C
                .comment("Answer vanilla's \"experimental settings\" prompt for you. AWAKEN's dimensions come from data packs,",
                        "which vanilla calls experimental; the prompt otherwise blocks every new world.")
                .define("skipExperimentalWarning", true);
        public static final ModConfigSpec.BooleanValue LENS_IN_SCENES = C
                .comment("Story scenes (the awakening's ritual, the black and the tear) turn Lens on for their length even when",
                        "Lens is off, like a cutscene, and hand the frame back after. Never while an Iris shaderpack is on.")
                .define("lensInScenes", true);
        /**
         * AWAKEN's own light layer (dev.awaken.lens): OFF, SWIFT (horizon haze and soft bloom), LITE (the Air's sky, fog,
         * clouds and rays with no shadow work, SPEC §22 "Lite"), CINEMATIC (Lens 2: sun shadows, contact shadows, AO,
         * filmic light, light shafts) or ULTRA (the same at higher quality, SPEC §22).
         */
        public enum LensLook { OFF, SWIFT, LITE, CINEMATIC, ULTRA, VFX }

        public static final ModConfigSpec.EnumValue<LensLook> LENS = C
                .comment("Lens, AWAKEN's light layer: OFF, SWIFT (haze, bloom and a look for each dimension; built for 120 fps),",
                        "LITE (adds Lens's own sky, far fog, block clouds, night sky and sun rays, with no shadows: the look of",
                        "the air at the least cost, for a laptop), CINEMATIC (adds sun shadows, ambient occlusion, warm and cool",
                        "light and light shafts; 90+ fps), ULTRA",
                        "(the same at higher quality; 60+ fps) or VFX (Lens stays off and ImmersiveVFX draws instead; without",
                        "that mod it reads as SWIFT). It steps aside while an Iris shaderpack is on.")
                .defineEnum("lens", LensLook.SWIFT);
        public static final ModConfigSpec.BooleanValue LENS_TEMPORAL = C
                .comment("Lens 2 (Cinematic and Ultra) spreads its clouds and light over frames: each pixel's clouds are worked out one",
                        "frame in four and its light every other frame, the rest carried forward from the frames before (still and",
                        "slow views look the same; a fast turn settles in a few frames). Off: every pixel every frame.")
                .define("lensTemporal", true);
        public static final ModConfigSpec.BooleanValue LENS_AIR = C
                .comment("The Air (Cinematic and Ultra): Lens's own sky, a far fog of the sky's own colour that takes the land into",
                        "it, soft clouds in the game's own block shapes (drawn whatever the Clouds video setting says), stronger",
                        "sunlight against deeper shade, and shadows on the textures' pixel grid. Off: Lens as it was before.")
                .define("lensAir", true);
        public static final ModConfigSpec.ConfigValue<String> LENS_GRADE = C
                .comment("Lens's grade: your choice of colour and atmosphere over every place's own look. \"awaken\" is the look as",
                        "built; \"vivid\" has an azure sky, bright greens, warm light and a paler haze. The Look page steps through",
                        "them. A grade is a file, assets/<namespace>/lens_grade/<id>.json, so a resource pack can add its own.")
                .define("lensGrade", "awaken");
        public static final ModConfigSpec.BooleanValue LENS_SUN_PASS = C
                .comment("The Sun Pass (Cinematic and Ultra): shadows from a map of the blocks near you, so a shadow is the block's",
                        "own shape and the sun comes in under trees, through doorways and under arches. Off: the height-map shadows.")
                .define("lensSunPass", true);
        public static final ModConfigSpec.BooleanValue LENS_TILES = C
                .comment("Lens's passes as Apple's (tile-based) GPUs want them: no depth buffers, separate clears or reloads of the frame",
                        "between its passes. The picture is the same; it saves memory traffic. Off: exactly as the game does it.")
                .define("lensTiles", true);

        /** Far Sight, AWAKEN's own far terrain (dev.awaken.farsight, SPEC §20): how far it draws. */
        public enum FarSight { OFF, NEAR, FULL }

        public static final ModConfigSpec.EnumValue<FarSight> FAR_SIGHT = C
                .comment("Far Sight, AWAKEN's own far terrain past your render distance: mountains, forests and air to the horizon.",
                        "FULL draws to 16 km, NEAR to 4 km, OFF none. Single-player worlds; it steps aside while Distant Horizons",
                        "is installed.")
                .defineEnum("farSight", FarSight.FULL);
        public static final ModConfigSpec.BooleanValue TURBO_CHUNK_PACING = C
                .comment("When chunks leave the view, take them out of the renderer a few a frame and not all in one (a whole row",
                        "leaving at once, flying, made that frame late). Nothing drawn changes. Needs Sodium; off: Sodium frees them",
                        "exactly as its own code does.")
                .define("turboChunkPacing", true);
        public static final ModConfigSpec.BooleanValue FAR_SIGHT_WATER_EDGES = C
                .comment("While Far Sight draws, leave out the water walls at the edge of the loaded chunks (thin pale lines over the",
                        "far sea after a teleport or in fast flight). Needs Sodium; off: water meshes exactly as Sodium's.")
                .define("farSightWaterEdges", true);
        public static final ModConfigSpec.BooleanValue FAR_SIGHT_HORIZON = C
                .comment("While you stand still, Far Sight draws the land past about 500 m once into a panorama and reuses it each",
                        "frame (the same picture, a few ms of GPU back). Moving, it draws everything as before. Off: always as before.")
                .define("farSightHorizon", true);
        public static final ModConfigSpec.IntValue FAR_SIGHT_NEAR = C
                .comment("With Far Sight on (single player, the overworld), the real chunks past this many are drawn by City Sight from",
                        "its own lighter meshes instead of Sodium; the world still loads and simulates to your render distance.",
                        "0: Sodium draws to your render distance, as before. Experimental: City Sight's meshes leave out caves",
                        "under overhangs, which then show as holes.")
                .defineInRange("farSightNear", 0, 0, 32);
        /** How a great chest opens (SPEC §73.2). */
        public enum ChestMoment { FULL, SHORT, OFF }

        public static final ModConfigSpec.EnumValue<ChestMoment> CHEST_MOMENT = C
                .comment("How a Gilded, Horned or Crowned chest opens. FULL: the whole moment the first three times of each grade, short after.",
                        "SHORT: always the short one. OFF: the lid swings and the screen opens at once. The prize is shown either way.")
                .defineEnum("chestMoment", ChestMoment.FULL);
        public static final ModConfigSpec SPEC = C.build();

        private Client() {}
    }

    private AwakenConfig() {}
}
