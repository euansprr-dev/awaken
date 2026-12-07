package dev.awaken.arms;

import dev.awaken.Awaken;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import dev.awaken.arms.net.ArmsPayloads;
import dev.awaken.core.api.CreatureTag;
import dev.awaken.core.api.MobRole;
import dev.awaken.core.api.Strikes;
import dev.awaken.core.test.AwakenTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import dev.awaken.progression.Rank;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Arms' rules and their server path (SPEC §25): the chain and its rhythm, the arc, the damage stack intact, the guard's
 * answers, the latency grace, the dodge's evade and perfect ticks, stances that break, and the world switch.
 */
final class ArmsTests {
    private ArmsTests() {}

    static void register() {
        AwakenTests.register("arms_timeline", 20, ArmsTests::timeline);
        AwakenTests.register("arms_defence_rules", 20, ArmsTests::defenceRules);
        AwakenTests.register("arms_kneel_full", 20, ArmsTests::kneelFull);
        AwakenTests.register("arms_strike_arc", 60, ArmsTests::strikeArc);
        HitNowTests.register(); // SPEC §47.1: the client's sweep and the server's
        WeightTests.register(); // SPEC §25 "Weight in the Hand": the blow's direction, the hands' word, the layers, walls, grass
        AwakenTests.register("arms_damage_stack", 60, ArmsTests::damageStack);
        AwakenTests.register("arms_deflect", 60, ArmsTests::deflect);
        AwakenTests.register("arms_deflect_latency", 80, ArmsTests::deflectLatency);
        AwakenTests.register("arms_dodge", 60, ArmsTests::dodge);
        AwakenTests.register("arms_watched", 60, ArmsTests::watched);
        AwakenTests.register("arms_posture_break", 60, ArmsTests::postureBreak);
        AwakenTests.register("arms_kill_switch", 40, ArmsTests::killSwitch);
        AwakenTests.register("arms_sounds", 20, ArmsTests::sounds);
        AwakenTests.register("arms_stance_rules", 20, ArmsTests::stanceRules);
        AwakenTests.register("arms_clips", 20, ArmsTests::clips);
        AwakenTests.register("arms_third_person", 20, ArmsTests::thirdPerson);
        AwakenTests.register("arms_art", 60, ArmsTests::art);
        AwakenTests.register("arms_plunge", 60, ArmsTests::plungeTest);
        AwakenTests.register("arms_assets", 20, ArmsTests::assets);
        AwakenTests.register("arms_hand_pose", 20, ArmsTests::handPose);
        AwakenTests.register("arms_style_traits", 20, ArmsTests::styleTraits);
        AwakenTests.register("arms_weave", 40, ArmsTests::weave);
        AwakenTests.register("arms_lord_forged", 40, ArmsTests::lordForged);
        AwakenTests.register("arms_mastery", 20, ArmsTests::mastery);
        AwakenTests.register("arms_fp_swings", 20, ArmsTests::fpSwings);
        AwakenTests.register("arms_grip", 20, ArmsTests::grip);
        AwakenTests.register("arms_marks", 40, ArmsTests::marks);
        AwakenTests.register("arms_forge", 20, ArmsTests::forge);
        AwakenTests.register("arms_tap_or_hold", 40, ArmsTests::tapOrHold);
        AwakenTests.register("arms_chain_follows", 20, ArmsTests::chainFollows);
        AwakenTests.register("arms_dagger_click", 40, ArmsTests::daggerClick);
        AwakenTests.register("arms_attack_key", 20, ArmsTests::attackKey);
        AwakenTests.register("arms_strikes_things", 40, ArmsTests::strikesThings);
        AwakenTests.register("arms_untold_parry", 40, ArmsTests::untoldParry);
        AwakenTests.register("arms_clash", 60, ArmsTests::clash);
        AwakenTests.register("arms_shots", 80, ArmsTests::shots);
        AwakenTests.register("arms_sources", 20, ArmsTests::sources);
    }

    /**
     * Every ingredient of every Hunter gear and Arms recipe says where it comes from (docs/arms-progression/PLAN.md §3.5):
     * it is in sources.json (so the file isn't stale), and it has a creature that drops it or a hand-written line in the
     * lang file. A new material can't ship without saying where it comes from.
     */
    static void sources(GameTestHelper h) {
        var recipes = h.getLevel().getServer().getRecipeManager().getRecipes();
        int checked = 0;
        for (var r : recipes) {
            if (!r.id().identifier().getNamespace().equals(Awaken.MODID)) continue;
            String group = r.value().group();
            if (!group.startsWith("awaken_hunter_") && !group.startsWith("awaken_arms_")) continue;
            for (var ing : r.value().placementInfo().ingredients()) {
                ing.items().map(net.minecraft.core.Holder::value).forEach(item -> {
                    Identifier id = BuiltInRegistries.ITEM.getKey(item);
                    h.assertTrue(ArmsSources.isIngredient(id), id + " is an ingredient of " + r.id().identifier() + " but not in sources.json: run python3 tools/arms/sources.py");
                });
            }
            checked++;
        }
        // weapons and Hunter blades are forged at a War Anvil (SPEC §46.7): their parts are its cost table's
        for (var e : dev.awaken.arms.anvil.AnvilCosts.table().entrySet()) {
            for (var part : e.getValue()) {
                java.util.List<Identifier> items = new java.util.ArrayList<>();
                // a vanilla tag (a pick's #minecraft:logs) is any tree: sources.json lists only what has to be hunted for
                if (part.kind().equals("tag") && !part.id().startsWith(Awaken.MODID + ":")) continue;
                if (part.kind().equals("tag")) {
                    BuiltInRegistries.ITEM.getTagOrEmpty(net.minecraft.tags.TagKey.create(Registries.ITEM, Identifier.parse(part.id())))
                            .forEach(hold -> items.add(BuiltInRegistries.ITEM.getKey(hold.value())));
                } else items.add(Identifier.parse(part.id()));
                for (Identifier id : items) h.assertTrue(ArmsSources.isIngredient(id), id + " is a part of " + e.getKey() + " at the War Anvil but not in sources.json: run python3 tools/arms/sources.py");
            }
            checked++;
        }
        // Hunter armour is forged at a Fitting Stand (SPEC §44.4), weapons, blades and picks at a War Anvil: 6 gear pieces keep recipes
        h.assertTrue(checked >= 132, "the gear recipes and the War Anvil's costs were read (6 gear pieces, 96 weapons, 6 blades and 24 picks): " + checked);
        java.util.Set<String> lang = new java.util.HashSet<>();
        try (var in = ArmsTests.class.getResourceAsStream("/assets/awaken/lang/en_us.json")) {
            h.assertTrue(in != null, "the merged lang file is on the classpath");
            var json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            lang.addAll(json.keySet());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        for (Identifier id : ArmsSources.ingredients()) {
            if (ArmsItems.blueprintStyle(BuiltInRegistries.ITEM.getValue(id)) != null) continue; // a Blueprint's tooltip is built from ArmsHomes
            h.assertTrue(lang.contains(ArmsSources.langKey(id)) || !ArmsSources.creatures(id).isEmpty(),
                    id + " says where it comes from: a creature that drops it (sources.json) or a line " + ArmsSources.langKey(id));
        }
        for (Archetypes.Loaded style : Archetypes.all()) {
            if (style.id().equals(Arms.LONGSWORD)) continue;
            h.assertTrue(ArmsHomes.of(style.id()) != null, style.id() + " has a home in style_homes.json");
            h.assertTrue(ArmsItems.blueprintItem(style.id()) != null, style.id() + " has a Blueprint");
        }
        for (var e : ArmsData.WEAPONS) h.assertTrue(e.tier() != null, e.id());
        for (net.minecraft.world.item.Item item : BuiltInRegistries.ITEM) {
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (id.getNamespace().equals(Awaken.MODID) && id.getPath().endsWith("_blade")) h.assertTrue(ArmsSources.blade(id) != null, id + " has its made-from line");
        }
        h.succeed();
    }

    /** At most this many triangle corners in one weapon (6,000 triangles: a few weapons in view cost what a mob does). */
    static final int MESH_BUDGET = 18_000;

    /**
     * Every generated weapon: registered with its row's numbers, fighting and guarding with its style, its recipe
     * loaded, its files on the classpath, its hands drawn by the weapon renderer; its mesh read by the game's own reader,
     * inside the item box, within budget, its normals whole and its texels in the albedo half (tools/art/specs/
     * arms_weapons.py checks the look before writing).
     */
    static void assets(GameTestHelper h) {
        h.assertTrue(ArmsItems.ALL.size() == ArmsData.WEAPONS.size(), "an item per row");
        for (ArmsData.Weapon w : ArmsData.WEAPONS) {
            ItemStack stack = new ItemStack(ArmsItems.ALL.get(ArmsData.WEAPONS.indexOf(w)).get());
            h.assertTrue(ArmsItems.of(stack.getItem()) == w, w.id() + " knows its row");
            h.assertTrue(Arms.styleOf(stack) == Archetypes.get(w.style()) && Arms.guards(stack), w.id() + " fights and guards as a " + w.style());
            double damage = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers().stream()
                    .filter(m -> m.attribute().is(Attributes.ATTACK_DAMAGE)).mapToDouble(m -> m.modifier().amount()).sum();
            h.assertTrue(Math.abs(damage - w.damage()) < 1e-4 && stack.getMaxDamage() == w.durability() && stack.getRarity() == w.rarity(),
                    w.id() + " carries its row's damage, uses and rarity");
            var tag = switch (w.style()) {
                case Arms.AXE -> ItemTags.AXES;
                case Arms.MAUL -> ItemTags.MACE_ENCHANTABLE;
                case Arms.SPEAR -> ItemTags.SPEARS;
                default -> ItemTags.SWORDS;
            };
            h.assertTrue(stack.is(tag), w.id() + " is in " + tag.location() + " to vanilla (its enchantments)");
            var recipe = ResourceKey.create(Registries.RECIPE, Awaken.id(w.id()));
            h.assertTrue(h.getLevel().getServer().getRecipeManager().byKey(recipe).isEmpty(), w.id() + " has no grid recipe (SPEC §46.7)");
            boolean costed = dev.awaken.arms.anvil.AnvilCosts.of(w.id()) != null;
            if (LordForged.byWeapon(w.id()) != null) h.assertTrue(!costed, w.id() + " only drops (a Lord-forged weapon isn't forged at the anvil)");
            else h.assertTrue(costed, w.id() + " has its War Anvil cost");
            for (String file : new String[]{"items/" + w.id() + ".json", "models/item/" + w.id() + ".json", "models/item/" + w.id() + "_in_hand.json",
                    "textures/item/arms/" + w.id() + ".png", "textures/item/arms/" + w.id() + "_icon.png", "arms/weapons/" + w.id() + ".mesh"}) {
                h.assertTrue(ArmsTests.class.getResource("/assets/awaken/" + file) != null, w.id() + ": " + file + " is on the classpath");
            }
            com.google.gson.JsonObject fallback = json("/assets/awaken/items/" + w.id() + ".json").getAsJsonObject("model").getAsJsonObject("fallback");
            com.google.gson.JsonObject special = fallback.getAsJsonObject("model");
            String drawn = w.style().equals("shieldblade") ? w.id() + "_blade" : w.id(); // its hands draw the sword and the shield apart
            h.assertTrue("awaken:weapon".equals(special.get("type").getAsString()) && drawn.equals(special.get("weapon").getAsString()),
                    w.id() + ": the hands draw it with the weapon renderer");
            WeaponMesh mesh;
            try (var in = ArmsTests.class.getResourceAsStream("/assets/awaken/arms/weapons/" + w.id() + ".mesh")) {
                mesh = WeaponMesh.read(in);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(w.id() + ": its mesh doesn't read: " + ex.getMessage(), ex);
            }
            h.assertTrue(mesh.vertices() <= MESH_BUDGET, w.id() + ": " + mesh.vertices() + " corners (at most " + MESH_BUDGET + ")");
            float[] b = mesh.bounds();
            h.assertTrue(b[0] >= -1 && b[1] >= -1 && b[2] >= -1 && b[3] <= 2 && b[4] <= 2 && b[5] <= 2, w.id() + ": the mesh leaves the item box");
            for (int i = 0; i < mesh.vertices(); i++) {
                float nx = mesh.normal()[i * 3] / 127F, ny = mesh.normal()[i * 3 + 1] / 127F, nz = mesh.normal()[i * 3 + 2] / 127F;
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                float u = mesh.uv()[i * 2], v = mesh.uv()[i * 2 + 1];
                if (len < 0.9F || len > 1.1F || u < 0 || u > 0.5F || v < 0 || v > 1) {
                    h.fail(w.id() + ": corner " + i + " has a broken normal or a texel outside the albedo");
                }
            }
            for (WeaponMesh.Anchor a : mesh.anchors()) h.assertTrue(a.radius() > 0, w.id() + ": a glow with no size");
            // the light that lifts off it: each stream a kind, a rate, a spread, its line on the weapon
            float[] bb = mesh.bounds();
            for (WeaponMesh.Stream st : mesh.streams()) {
                h.assertTrue(st.kind() >= WeaponMesh.EMBER && st.kind() <= WeaponMesh.MOTE && st.rate() > 0 && st.radius() > 0,
                        w.id() + ": a stream with no kind, rate or spread");
                for (int k = 0; k < st.count(); k++) {
                    for (int c = 0; c < 3; c++) {
                        float v = st.points()[k * 3 + c];
                        h.assertTrue(v >= bb[c] - 0.05F && v <= bb[3 + c] + 0.05F, w.id() + ": a stream's point off the weapon");
                    }
                }
            }
            boolean high = w.tier().equals("B") || w.tier().equals("A") || w.tier().equals("S");
            h.assertTrue(high == !mesh.streams().isEmpty(), w.id() + ": light lifts off the high blades (B, A, S) and only them");
        }
        h.succeed();
    }

    private static com.google.gson.JsonObject json(String path) {
        try (var in = ArmsTests.class.getResourceAsStream(path)) {
            return com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** A heavy held through to full charge with the meter full is the Art: the meter spent, its wave reaching past any heavy. */
    static void art(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        LivingEntity far = put(h, EntityTypes.ZOMBIE, 1.5, 6.0, 200);
        Archetype.Charge c = longsword().move(Archetype.Move.HEAVY).charge().orElseThrow();
        ArmsState s = ArmsServer.state(p);
        long now = ArmsServer.now(p);
        // not full: a held-through heavy is only a heavy
        s.resonance = ArmsRules.RESONANCE_MAX - 1;
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1));
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_CHARGE, 0F, 0F, -1));
        s.chargeStart = now - (c.max() - c.min());
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_RELEASE, 0F, 0F, -1));
        h.assertTrue(s.move == Archetype.Move.HEAVY, "short of a full meter, it's a heavy (" + s.move + ")");
        s.clearMove();
        // full: the Art, and the meter is spent
        s.resonance = ArmsRules.RESONANCE_MAX;
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1));
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_CHARGE, 0F, 0F, -1));
        s.chargeStart = now - (c.max() - c.min());
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_RELEASE, 0F, 0F, -1));
        h.assertTrue(s.move == Archetype.Move.ART && s.resonance == 0, "held through with the meter full: the Art, the meter spent (" + s.move + ", " + s.resonance + ")");
        Archetype.MoveDef def = longsword().move(Archetype.Move.ART);
        h.assertTrue(longsword().move(Archetype.Move.HEAVY).reach() + 0.3 < far.distanceTo(p), "a heavy wouldn't reach it");
        for (int i = 0; i < def.active(); i++) ArmsServer.sweep(p, s, def, s.moveStart + def.windup() + i);
        h.assertTrue(far.getHealth() < 200, "the Art's wave rolls out and strikes it " + String.format("%.1f", far.distanceTo(p)) + " blocks off");
        done(h, p);
    }

    /** A strike in a fall arms a Plunge; it lands all round where the fighter comes down, harder the further the fall. */
    static void plungeTest(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 1.5, 0F);
        LivingEntity behind = put(h, EntityTypes.ZOMBIE, 1.5, -0.5, 200);
        ArmsState s = ArmsServer.state(p);
        p.setOnGround(false);
        p.fallDistance = 1;
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1));
        h.assertTrue(s.plungeSeq < 0, "a hop is no Plunge (it's the chain's strike)");
        s.clearMove();
        p.fallDistance = 4;
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1));
        h.assertTrue(s.plungeSeq == 2 && s.move == null, "in a fall the strike arms a Plunge and waits for the ground");
        p.setOnGround(true);
        ArmsServer.plunge(p, s, ArmsServer.now(p));
        h.assertTrue(s.move == Archetype.Move.PLUNGE && Math.abs(s.plungePower - ArmsRules.plungePower(4)) < 1e-4, "it lands as the Plunge, powered by the fall");
        runActive(p);
        float dealt = 200 - behind.getHealth();
        float expect = 7F * longsword().move(Archetype.Move.PLUNGE).motion() * ArmsRules.plungePower(4);
        h.assertTrue(Math.abs(dealt - expect) < 0.6F, "all round, even behind, by the fall: dealt " + dealt + ", expected " + expect);
        h.assertTrue(ArmsRules.plungePower(10) > ArmsRules.plungePower(4) && ArmsRules.plungePower(100) <= 2.8F, "further falls land harder, to a cap");
        done(h, p);
    }

    /** A body's weapon is turned as first person turns it at every moment of every move, in either arm, its elbow drawn or not (ThirdPose). */
    static void thirdPerson(GameTestHelper h) {
        float rad = (float) Math.PI / 180F;
        var first = new ThirdPose.Display(new org.joml.Quaternionf().rotationXYZ(0, -90 * rad, 25 * rad), new org.joml.Vector3f(1.13F, 3.2F, 1.13F).div(16F), 0.68F);
        var third = new ThirdPose.Display(new org.joml.Quaternionf().rotationXYZ(0, -90 * rad, 55 * rad), new org.joml.Vector3f(0F, 4F, 0.5F).div(16F), 0.85F);
        var hold = new ThirdPose.Hold(first, third, new org.joml.Vector3f(ThirdPose.GRIP), new float[0]); // no shape: nothing to keep out of the body
        ThirdPose pose = new ThirdPose();
        org.joml.Vector3f d = new org.joml.Vector3f();
        org.joml.Quaternionf q = new org.joml.Quaternionf(), want = new org.joml.Quaternionf(), got = new org.joml.Quaternionf();
        for (Archetypes.Loaded a : Archetypes.all()) {
            FpSwings.Style st = FpSwings.style(a.id());
            for (Archetype.Move m : a.moves().keySet()) {
                FpSwings.Clip c = FpSwings.clip(st, m);
                h.assertTrue(c != null && c.size() > 0, a.id() + " " + m + " has first-person keys, and so a third person");
                for (int i = 0; i < c.size() * 4; i++) {
                    int side = (i & 1) == 0 ? 1 : -1;
                    boolean bent = (i & 2) == 0;
                    FpSwings.sample(st, m, i / 4 * FpSwings.dt(), true, d, q);
                    ThirdPose.Arm arm = side > 0 ? pose.right : pose.left;
                    (side > 0 ? pose.left : pose.right).hold = null;
                    arm.hold = hold;
                    arm.placed = true;
                    arm.at.set(side * (0.56F + d.x), -0.52F + d.y, -0.72F + d.z);
                    arm.turn.set(q.x, side * q.y, side * q.z, q.w);
                    pose.solve(side, bent, 0F, 0F, 0F);
                    want.set(0F, 0F, 1F, 0F).mul(arm.turn).mul(first.turn()); // the view's, in the model's frame
                    got.set(arm.arm).rotateX(arm.bend).rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI).mul(third.turn()).mul(arm.item); // as the body draws it
                    h.assertTrue(Math.abs(Math.abs(want.dot(got)) - 1) < 1e-3F, a.id() + " " + m + " at " + i / 4 * FpSwings.dt() + ": the body's weapon is turned as the hands' (" + want.dot(got) + ")");
                    h.assertTrue(arm.posed && arm.bend <= 0F && arm.bend >= -2.3F && (bent || arm.bend == 0F), a.id() + " " + m + ": an elbow that bends the way one does (" + arm.bend + ")");
                }
            }
        }
        h.succeed();
    }

    /** Every move has its third-person clip in the generated file, each with a bent twin; held ones loop, the rest end. */
    static void clips(GameTestHelper h) {
        com.google.gson.JsonObject anims;
        try (var in = ArmsTests.class.getResourceAsStream("/" + ArmsClips.FILE)) {
            h.assertTrue(in != null, ArmsClips.FILE + " is on the classpath");
            anims = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("animations");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        for (Archetype.Move m : longsword().moves().keySet()) {
            String c = ArmsClips.of(m);
            h.assertTrue(c != null && ArmsClips.ALL.contains(c), m + " has a clip");
        }
        // every style's every move resolves to a clip in the file, its own on its own row (tools/art/specs/arms_moves.py)
        for (Archetypes.Loaded st : Archetypes.all()) {
            for (Archetype.Move m : st.moves().keySet()) {
                String c = ArmsClips.of(st.def().id(), m);
                h.assertTrue(c != null && anims.has(c) && anims.has(c + "_bent"), st.def().id() + " " + m + ": its clip " + c + " is in the file");
            }
            // its held draw: its own (the pose its heavy is loosed from) or the shared one, looping, with its settle
            String draw = ArmsClips.charge(st.def().id());
            for (String name : new String[]{draw, draw + "_bent"}) {
                var a = anims.getAsJsonObject(name);
                h.assertTrue(a != null && a.has("loop") && ArmsClips.loops(draw) && anims.has(draw + "_end"), st.def().id() + "'s draw " + name + " loops, and settles");
            }
        }
        for (String base : ArmsClips.ALL) {
            for (String name : new String[]{base, base + "_bent"}) {
                h.assertTrue(anims.has(name), name + " is missing from " + ArmsClips.FILE);
                var a = anims.getAsJsonObject(name);
                boolean loops = a.has("loop") && a.get("loop").getAsBoolean();
                h.assertTrue(loops == ArmsClips.loops(base), name + (loops ? " loops but should end" : " should loop"));
            }
        }
        h.assertTrue(ArmsClips.dodge(180).equals(ArmsClips.DODGE_BACK) && ArmsClips.dodge(90).equals(ArmsClips.DODGE_RIGHT)
                && ArmsClips.dodge(-90).equals(ArmsClips.DODGE_LEFT), "a dodge's clip follows its way");
        h.succeed();
    }

    /** A stance drains by one rule on both sides; a focus holds while looked at. */
    /**
     * The swing on Hands' view layer lands the blade exactly where Arms' own transform put it: for poses across every
     * move's range (both hands), the view move then the rest place equals the hand moved, rolled and tilted about itself.
     */
    static void handPose(GameTestHelper h) {
        float[] m = new float[6];
        float worst = 0;
        for (int side = -1; side <= 1; side += 2) {
            for (float roll = -150; roll <= 150; roll += 37.5F) {
                for (float tilt = -40; tilt <= 60; tilt += 25) {
                    float hx = side * 0.56F, hy = -0.52F, hz = -0.72F, dx = side * 0.31F, dy = 0.22F, dz = -0.18F;
                    HandPose.viewMove(hx, hy, hz, dx, dy, dz, side * roll, tilt, m);
                    org.joml.Matrix4f want = new org.joml.Matrix4f().translate(hx + dx, hy + dy, hz + dz)
                            .rotateZ((float) Math.toRadians(side * roll)).rotateX((float) Math.toRadians(-tilt));
                    org.joml.Matrix4f got = new org.joml.Matrix4f().translate(m[0], m[1], m[2])
                            .rotateX((float) Math.toRadians(m[3])).rotateY((float) Math.toRadians(m[4])).rotateZ((float) Math.toRadians(m[5]))
                            .translate(hx, hy, hz);
                    for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) worst = Math.max(worst, Math.abs(want.get(c, r) - got.get(c, r)));
                }
            }
        }
        h.assertTrue(worst < 1e-4F, "the view move reproduces the hand's pose (worst element off by " + worst + ")");
        HandPose.viewMove(0.56F, -0.52F, -0.72F, 0, 0, 0, 0, 0, m);
        for (float v : m) h.assertTrue(Math.abs(v) < 1e-6F, "at rest the view move adds nothing");
        h.succeed();
    }

    /**
     * Weaves: 36 distinct names; in the beat after an opening a cast costs 30% less, weaves, and is remembered once;
     * the opening is spent; past the beat nothing weaves.
     */
    static void weave(GameTestHelper h) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int o = ArmsWeaves.DEFLECT; o <= ArmsWeaves.RHYTHM; o++) {
            for (dev.awaken.powers.PowerType.Family f : dev.awaken.powers.PowerType.Family.values()) ids.add(ArmsWeaves.id(o, f));
        }
        h.assertTrue(ids.size() == 36, "36 Weaves, each its own name (" + ids.size() + ")");
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        ArmsState s = ArmsServer.state(p);
        long now = ArmsServer.now(p);
        h.assertTrue(ArmsWeaves.INSTANCE.costScale(p) == 1F, "outside a beat a cast costs what it costs");
        ArmsWeaves.open(p, s, ArmsWeaves.DEFLECT, now, -1);
        h.assertTrue(Math.abs(ArmsWeaves.INSTANCE.costScale(p) - ArmsWeaves.COST) < 1e-6, "in the beat after a deflect it costs 30% less");
        ArmsWeaves.INSTANCE.cast(p, "ENERGY", "HEAT", 1);
        h.assertTrue(p.getData(ArmsContent.MEMORY).weaves().contains("ember_riposte"), "a deflect and a Heat power: Ember Riposte, remembered");
        h.assertTrue(ArmsWeaves.INSTANCE.costScale(p) == 1F && s.opening == 0, "the opening is spent");
        ArmsWeaves.open(p, s, ArmsWeaves.DODGE, now - ArmsWeaves.WINDOW - 1, -1);
        int found = ArmsWeaves.found(p);
        ArmsWeaves.INSTANCE.cast(p, "SHADOW", null, 1);
        h.assertTrue(ArmsWeaves.found(p) == found, "past the beat nothing weaves");
        h.succeed();
    }

    /** Lord-forged: fifteen weapons with their rows, the pity, the reveal to the hand and a Lord's move as the Art. */
    static void lordForged(GameTestHelper h) {
        h.assertTrue(LordForged.ALL.size() == 15, "one for each Gate Lord (" + LordForged.ALL.size() + ")");
        java.util.Set<String> styles = new java.util.HashSet<>();
        for (LordForged.Forged f : LordForged.ALL) {
            ArmsData.Weapon w = ArmsData.WEAPONS.stream().filter(x -> x.id().equals(f.weapon())).findFirst().orElse(null);
            h.assertTrue(w != null && ArmsItems.item(f.weapon()) != null, f.weapon() + " has its row and item");
            h.assertTrue(Archetypes.get(w.style()) != null && w.style().equals(f.weapon().substring(f.weapon().lastIndexOf('_') + 1)),
                    f.weapon() + " fights in its style");
            styles.add(w.style());
            h.assertTrue(LordForged.byBoss("awaken:" + f.lord()) == f, f.lord() + " gives it");
        }
        h.assertTrue(styles.size() == 15, "fifteen Lords, fifteen styles (" + styles.size() + ")");
        h.assertTrue(!LordForged.falls(0, 0.9F) && LordForged.falls(0, 0.1F), "a 35% roll");
        h.assertTrue(LordForged.falls(LordForged.PITY - 1, 0.99F), "certain on the third Lord without one");
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        LordForged.Forged bell = LordForged.byWeapon("bell_warden_maul");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        LordForged.reveal(p, new ItemStack(ArmsItems.item(bell.weapon())), bell);
        h.assertTrue(LordForged.held(p) == bell, "the reveal puts it in the empty hand");
        var zombie = h.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new BlockPos(1, 1, 4));
        float before = zombie.getHealth();
        LordForged.unleash(p, bell);
        h.assertTrue(zombie.getHealth() < before && zombie.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS),
                "the Grand Peal strikes what's near and slows it");
        // a Lord's death with the pity due: the weapon comes on the next tick, never inside the death (the kill is
        // tallied first, unarmed while the hand is empty; mobs_boss_kill_counts_and_pity)
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.setData(ArmsContent.MEMORY, p.getData(ArmsContent.MEMORY).withLordsWithout(LordForged.PITY - 1));
        var saint = h.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new BlockPos(3, 1, 4));
        saint.setData(dev.awaken.core.api.CoreApi.MOB_ROLE, new dev.awaken.core.api.MobRole(dev.awaken.core.api.MobRole.Role.BOSS, 5, "",
                java.util.Optional.of("awaken:root_saint"), ""));
        LordForged.onDeath(new net.neoforged.neoforge.event.entity.living.LivingDeathEvent(saint, p.damageSources().playerAttack(p)));
        h.assertTrue(p.getMainHandItem().isEmpty(), "the hand is still empty while the death is tallied");
        h.runAfterDelay(2, () -> {
            h.assertTrue(LordForged.held(p) == LordForged.byWeapon("root_saint_warstaff"), "the next tick it is in the hand");
            h.assertTrue(p.getData(ArmsContent.MEMORY).lordsWithout() == 0, "and the pity starts again");
            h.succeed();
        });
    }

    /**
     * The lab's first-person swings (FpSwings, tools/art/anim_lab.py): keys for every style's every move, each ending
     * at rest, but a pair's strike the other hand's follows, which waits where it drew back to, still, from the earliest
     * press to its end (Swing Studio round 9: with no press the rest blend takes it home, as it does the idle hand); on
     * the hit tick a slash's hand is turned well off its rest, not slid (the old wave); and the view move of any turn is
     * exactly the hand turned about its own place (as HandPose's roll-and-tilt one).
     */
    static void fpSwings(GameTestHelper h) {
        org.joml.Vector3f d = new org.joml.Vector3f(), w = new org.joml.Vector3f();
        org.joml.Quaternionf q = new org.joml.Quaternionf(), qw = new org.joml.Quaternionf();
        for (Archetypes.Loaded a : Archetypes.all()) {
            FpSwings.Style st = FpSwings.style(a.id());
            h.assertTrue(st != null, a.id() + " has its swings");
            java.util.List<Archetype.Move> chain = new java.util.ArrayList<>(a.chain());
            chain.addAll(a.masteryChain());
            for (var e : a.moves().entrySet()) {
                Archetype.MoveDef def = e.getValue();
                if (def.swing() == null) continue;
                h.assertTrue(FpSwings.sample(st, e.getKey(), 0, true, d, q), a.id() + " " + e.getKey() + " has keys");
                FpSwings.sample(st, e.getKey(), def.total() + 1, true, d, q);
                int i = chain.indexOf(e.getKey());
                FpSwings.Hand mine = FpSwings.hand(st, e.getKey());
                if (e.getKey() == Archetype.Move.HEAVY) { // loosed from the hold, it still has to cross before it lands (SPEC §25 "The hit on the blade")
                    float lands = FpSwings.lands(st, e.getKey(), def);
                    h.assertTrue(lands > 0 && lands < def.activeEnd(), a.id() + "'s heavy lands as its weapon crosses, inside its active ticks (" + lands + ")");
                }
                FpSwings.Hand next = i >= 0 && i + 1 < chain.size() ? FpSwings.hand(st, chain.get(i + 1)) : null;
                boolean waits = next != null && def.hasCadence() && mine != FpSwings.Hand.BOTH && next != FpSwings.Hand.BOTH && next != mine;
                if (waits && FpSwings.idle(st, chain.get(i + 1), 0, true, w, qw)) {
                    // it waits still where it drew back to; the next strike's idle hand sets off from there
                    FpSwings.sample(st, e.getKey(), def.cadence().get(0), true, w, qw);
                    h.assertTrue(w.distance(d) < 1e-3F && Math.abs(Math.abs(qw.dot(q)) - 1) < 1e-3F,
                            a.id() + " " + e.getKey() + " waits still from the earliest press to its end");
                } else if (mine == FpSwings.Hand.OFF && FpSwings.offStance(st, w, qw) || FpSwings.stance(st, true, w, qw)) { // a hand-keyed style rests in its stance (SPEC §25 "Hand-keyed moves"), a shield in its own
                    h.assertTrue(w.distance(d) < 1e-3F && Math.abs(Math.abs(qw.dot(q)) - 1) < 1e-3F, a.id() + " " + e.getKey() + " ends in its stance");
                } else {
                    h.assertTrue(d.length() < 1e-3F && Math.abs(Math.abs(q.w) - 1) < 1e-3F, a.id() + " " + e.getKey() + " ends at rest");
                }
                if (st.stance() != null) { // a hand-keyed move kicks along its own blade (SPEC §25 "The hit on the blade")
                    float[] kick = FpSwings.kick(st, e.getKey());
                    boolean nod = kick != null && kick[0] == 0 && kick[1] > 0; // a stab's, in a touch
                    boolean along = kick != null && Math.abs(Math.hypot(kick[0], kick[1]) - 1) < 0.01; // a cut's, a unit
                    h.assertTrue(nod || along, a.id() + " " + e.getKey() + " kicks along its blade");
                }
                // the third-person clips' wrist (the lab's; the game poses bodies from these keys, ThirdPose): home by the clip's end, and from the hand's rest unless loosed from a
                // held draw (no wind-up: it starts as the charge held it)
                float len = FpSwings.wristLength(st, e.getKey());
                // a hand-keyed style's chain strike after the first starts where the one before left the wrist
                boolean carried = st.stance() != null && i > 0;
                for (boolean left : new boolean[]{false, true}) {
                    for (boolean straight : new boolean[]{false, true}) { // with Bendable Cuboids' elbows and without
                        for (boolean faced : new boolean[]{false, true}) { // and a one-faced weapon's turned keys
                            for (float t : def.windup() > 0 && !carried ? new float[]{0, len} : new float[]{len}) {
                                if (FpSwings.wrist(st, e.getKey(), left, straight, faced, t, q)) {
                                    h.assertTrue(Math.abs(Math.abs(q.w) - 1) < 1e-3F, a.id() + " " + e.getKey() + "'s wrist starts and ends square"
                                            + (straight ? " (straight arms)" : "") + (faced ? " (one-faced)" : ""));
                                }
                            }
                        }
                    }
                }
                // first person, a one-faced weapon's turn in the fist (WeaponRenderer): at most a half turn, home by the end
                FpSwings.Clip clip = st.moves().get(e.getKey());
                if (clip != null && clip.turn().length > 0) {
                    h.assertTrue(clip.turn().length == clip.size(), a.id() + " " + e.getKey() + " has a turn a key");
                    for (float u : clip.turn()) h.assertTrue(Math.abs(u) <= 1.0001F, a.id() + " " + e.getKey() + " turns at most half round");
                    h.assertTrue(Math.abs(FpSwings.turn(st, e.getKey(), 0)) < 1e-3F && Math.abs(FpSwings.turn(st, e.getKey(), def.total() + 1)) < 1e-3F,
                            a.id() + " " + e.getKey() + "'s turn in the fist starts and ends square");
                }
            }
            if (a.id().equals("spear")) { // a haft is held down it in third person: the wrist turns it there (arms_holds.grip3)
                org.joml.Vector3f g = FpSwings.grip3("gatewrought_spear");
                h.assertTrue(g != null && Math.abs(g.x - g.y) < 1e-4F && g.x < 3F / 16F, "the spear is held down its haft in third person: " + g);
                h.assertTrue(FpSwings.grip3("gatewrought_katana") == null, "a sword is held at its grip");
            }
            if (a.id().equals("katana")) { // a single edge turned over to chop, as the forehand cuts with it (the lab's audit)
                h.assertTrue(FpSwings.wristLength(st, Archetype.Move.STRIKE_3) > 0, "the katana's chop turns its edge into the blow in third person");
            }
            Archetype.MoveDef s1 = a.move(Archetype.Move.STRIKE_1);
            if (s1 != null && s1.windup() > 0 && s1.swing().from().size() < 4) {
                FpSwings.sample(st, Archetype.Move.STRIKE_1, s1.windup(), true, d, q);
                float turned = (float) Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(q.w))));
                h.assertTrue(turned > 15F, a.id() + "'s first strike turns the blade into the cut on its hit (" + turned + " degrees)");
            }
        }
        // a one-sided head (SPEC §25 "One-faced heads"; Euan 2026-11-11, the Toll "facing the wrong way and hitting with the
        // wrong end"): its own turns; the Toll, its mouth the other side from the forged mauls' front face, turned over in
        // third person's hold too; and its bell mouth (its design's -x, the item's upper left) away from the eye in either
        // first-person hand, as the engine applies the hold (ItemTransform.apply: rotationXYZ, a left hand's y and z turned back)
        h.assertTrue(FpSwings.faced3("bell_warden_maul") && FpSwings.flipped3("bell_warden_maul"),
                "the Toll strikes with its bell's one face (fp_swings faced3), turned over in third person (flipped3)");
        for (String hook : new String[]{"beastbound_chainblade", "veilwoven_chainblade", "lantern_broker_chainblade"}) {
            h.assertTrue(FpSwings.faced3(hook), hook + " cuts with its hook's inside only (fp_swings faced3)");
        }
        com.google.gson.JsonObject display = json("/assets/awaken/models/item/bell_warden_maul_in_hand.json").getAsJsonObject("display");
        for (String side : new String[]{"firstperson_righthand", "firstperson_lefthand"}) {
            com.google.gson.JsonArray r = display.getAsJsonObject(side).getAsJsonArray("rotation");
            float k = side.endsWith("lefthand") ? -1F : 1F;
            org.joml.Vector3f mouth = new org.joml.Quaternionf().rotationXYZ((float) Math.toRadians(r.get(0).getAsFloat()),
                    k * (float) Math.toRadians(r.get(1).getAsFloat()), k * (float) Math.toRadians(r.get(2).getAsFloat()))
                    .transform(new org.joml.Vector3f(-1F, 1F, 0F).normalize());
            h.assertTrue(mouth.z < -0.5F, "the Toll's bell mouth faces away from the eye in " + side + " (" + mouth + ")");
        }
        float[] m = new float[6];
        float[] old = new float[6];
        float worst = 0;
        for (float roll = -150; roll <= 150; roll += 50) {
            for (float tilt = -40; tilt <= 60; tilt += 50) {
                q.identity().rotateZ((float) Math.toRadians(roll)).rotateX((float) Math.toRadians(-tilt));
                HandPose.viewMove(0.56F, -0.52F, -0.72F, 0.2F, 0.1F, -0.1F, q, m);
                HandPose.viewMove(0.56F, -0.52F, -0.72F, 0.2F, 0.1F, -0.1F, roll, tilt, old);
                org.joml.Matrix4f a = viewMatrix(m), b = viewMatrix(old);
                for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) worst = Math.max(worst, Math.abs(a.get(c, r) - b.get(c, r)));
            }
        }
        h.assertTrue(worst < 1e-3F, "a turn's view move matches the roll-and-tilt one (off by " + worst + ")");
        h.succeed();
    }

    /**
     * The arms that hold a weapon (FirstPerson.View's grips, drawn by Hands): unset, a view is untouched (nothing moves,
     * no arm); set, it asks for the arm; cleared each frame, it is untouched again. Every style knows where its hand
     * closes, near vanilla's resting hand.
     */
    static void grip(GameTestHelper h) {
        dev.awaken.core.api.FirstPerson.View v = new dev.awaken.core.api.FirstPerson.View();
        h.assertTrue(!v.moved() && v.gripMain[3] == 0 && v.gripOff[3] == 0, "an untouched view has no grip and moves nothing");
        dev.awaken.core.api.FirstPerson.View.fist(v.gripMain, 1F, 0.5F, -0.5F, -0.7F);
        h.assertTrue(v.moved() && v.gripMain[3] == 1F && Math.abs(v.gripMain[0] - 0.5F) < 1e-6, "a set grip asks for the arm");
        h.assertTrue(v.fistMain[3] == 0 && !v.hideMain, "a grip is not a fist: the held item still draws");
        v.clear();
        h.assertTrue(!v.moved() && v.gripMain[3] == 0, "cleared each frame");
        for (Archetypes.Loaded a : Archetypes.all()) {
            FpSwings.Style st = FpSwings.style(a.id());
            h.assertTrue(st != null && st.hand().length() < 0.45F, a.id() + " knows where its hand closes (" + (st == null ? "none" : st.hand()) + ")");
        }
        h.succeed();
    }

    private static org.joml.Matrix4f viewMatrix(float[] m) {
        return new org.joml.Matrix4f().translate(m[0], m[1], m[2]).rotateX((float) Math.toRadians(m[3]))
                .rotateY((float) Math.toRadians(m[4])).rotateZ((float) Math.toRadians(m[5]));
    }

    /** Mastery: kills raise a style's step; step I carries the chain's finisher into its mastery strike. */
    static void mastery(GameTestHelper h) {
        h.assertTrue(ArmsMastery.step(0) == 0 && ArmsMastery.step(ArmsMastery.KILLS[0]) == 1 && ArmsMastery.step(100_000) == 5, "five steps from kills");
        Archetypes.Loaded a = longsword();
        Archetype.MoveDef s3 = a.move(Archetype.Move.STRIKE_3);
        long link = 100 + s3.windup() + s3.active() + ArmsRules.MASTERY_LINK;
        ArmsRules.Decision plain = ArmsRules.tap(a, Archetype.Move.STRIKE_3, 100, 2, 2, link, 0);
        h.assertTrue(plain == null || plain.move() == Archetype.Move.STRIKE_1, "unmastered, the finisher ends the chain");
        ArmsRules.Decision on = ArmsRules.tap(a, Archetype.Move.STRIKE_3, 100, 2, 2, link, 1);
        h.assertTrue(on != null && on.move() == Archetype.Move.STRIKE_4 && on.step() == 3 && on.cadence() == 3,
                "mastered, a press after the finisher's blow is the mastery strike, still in full rhythm (" + on + ")");
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        h.assertTrue(ArmsMastery.step(p, a) == 0, "a fresh fighter has no mastery");
        h.assertTrue(ArmsMastery.count(p, a, ArmsMastery.KILLS[1]) == 2 && ArmsMastery.step(p, a) == 2, "kills count and are remembered");
        h.assertTrue(ArmsMastery.slipcutBonus(2) > 0 && ArmsMastery.deflect(2) == 1F && ArmsMastery.artAt(5) < ArmsRules.RESONANCE_MAX,
                "II a longer Slipcut, III the charged deflect, V the Art at 80%");
        h.succeed();
    }

    /** Marks: 48 rows, every trigger with every effect; a weapon's Marks act on their trigger; found weapons carry them. */
    static void marks(GameTestHelper h) {
        h.assertTrue(Marks.all().size() == 48, "48 Marks (" + Marks.all().size() + ")");
        java.util.Set<String> pairs = new java.util.HashSet<>();
        for (Marks.Mark m : Marks.all()) pairs.add(m.trigger() + "/" + m.effect());
        h.assertTrue(pairs.size() == 48, "each trigger with each effect once");
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        ItemStack sword = p.getMainHandItem();
        sword.set(ArmsContent.INSTANCE.get(), Marks.Instance.EMPTY.withMark("weight").withMark("leech").withMark("bite"));
        h.assertTrue(Marks.of(sword).marks().size() == Marks.MAX_MARKS, "at most two Marks");
        var zombie = h.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new BlockPos(1, 1, 3));
        p.hurtServer(h.getLevel(), p.damageSources().generic(), 6F);
        float hp = p.getHealth();
        Marks.fire(p, Marks.Trigger.HIT, zombie);
        Posture post = zombie.getExistingDataOrNull(ArmsContent.POSTURE);
        h.assertTrue(post != null && post.value > 0, "Weight: a hit's posture");
        h.assertTrue(p.getHealth() > hp, "Leech: a hit heals");
        Marks.fire(p, Marks.Trigger.DEFLECT, zombie);
        var bytes = Marks.Instance.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, Marks.of(sword)).getOrThrow();
        h.assertTrue(Marks.Instance.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, bytes).getOrThrow().equals(Marks.of(sword)), "the component round-trips");
        ItemStack found = MarkedDrops.roll(Rank.C.contentLevel, h.getLevel().getRandom());
        ArmsData.Weapon row = ArmsItems.of(found.getItem());
        h.assertTrue(row != null && row.tier().equals("C") && !Marks.of(found).marks().isEmpty(), "an Elite's weapon: its rank's tier, with a Mark");
        LordForged.Forged bell = LordForged.byWeapon("bell_warden_maul");
        h.assertTrue(Marks.of(LordForged.stack(bell, ArmsItems.item(bell.weapon()))).marks().contains("rebuke"), "a Lord-forged weapon carries its Lord's Mark");
        h.succeed();
    }

    /** The Forge: attunement for its price, priming both ways; a Blueprint drawn, and the grid gives it back. */
    static void forge(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ArmsItems.item("wildhide_glaive")));
        Item heat = ArmsForge.catalystItem(dev.awaken.core.Forces.Force.HEAT);
        h.assertTrue(heat != Items.AIR, "Heat's catalyst (Sunshard) is registered");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(heat));
        h.assertTrue(!ArmsForge.attune(p, dev.awaken.core.Forces.Force.HEAT), "nothing to pay with: no attunement (creative "
                + p.isCreative() + ", essence " + ArmsForge.count(p, dev.awaken.core.api.CoreApi.ESSENCE_SHARD.get()) + ")");
        for (ArmsForge.Cost c : ArmsForge.attunePrice(dev.awaken.core.Forces.Force.HEAT)) {
            if (c.item() != heat) p.getInventory().add(new ItemStack(c.item(), c.n()));
        }
        h.assertTrue(ArmsForge.attune(p, dev.awaken.core.Forces.Force.HEAT), "with its price, it attunes");
        h.assertTrue(ArmsForge.attunement(p) == dev.awaken.core.Forces.Force.HEAT && p.getOffhandItem().isEmpty(), "attuned to Heat, the catalyst spent");
        ArmsState s = ArmsServer.state(p);
        long now = ArmsServer.now(p);
        var zombie = h.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new BlockPos(1, 1, 3));
        ArmsForge.landed(p, s, zombie, now, false);
        h.assertTrue(ArmsWeaves.INSTANCE.costScale(p) < 1F, "an attuned hit makes the next power cheaper");
        ArmsWeaves.INSTANCE.cast(p, "ENERGY", "HEAT", 1);
        h.assertTrue(ArmsWeaves.INSTANCE.costScale(p) == 1F, "the cast spends it");
        h.assertTrue(ArmsForge.bladePrimed(p, s, now) && !ArmsForge.bladePrimed(p, s, now), "a Heat power primes the next blow, once");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        for (ArmsForge.Cost c : ArmsForge.blueprintPrice()) p.getInventory().add(new ItemStack(c.item(), c.n()));
        h.assertTrue(ArmsForge.drawBlueprint(p, "glaive") && ArmsForge.owns(p, "glaive"), "a Glaive Blueprint drawn");
        Item bp = ArmsItems.BLUEPRINTS.get("glaive").get();
        h.assertTrue(bp.getCraftingRemainder(new ItemStack(bp)) == null, "a Blueprint goes into nothing now (SPEC §46.7): it teaches when used");
        h.assertTrue(!ArmsItems.BLUEPRINTS.containsKey(Arms.LONGSWORD) && ArmsItems.BLUEPRINTS.size() == 15, "every style but the Longsword has one");
        h.succeed();
    }

    /** The Daggers' backstab and the Katana's draw cut: their rules and their rows. */
    static void styleTraits(GameTestHelper h) {
        h.assertTrue(ArmsRules.behind(0F, 180F) && ArmsRules.behind(90F, -60F), "a striker at its back, or well round it, is behind");
        h.assertTrue(!ArmsRules.behind(0F, 0F) && !ArmsRules.behind(0F, 100F), "ahead of it, or at its side, is not");
        Archetypes.Loaded daggers = Archetypes.get("daggers"), katana = Archetypes.get("katana");
        h.assertTrue(daggers != null && daggers.def().traits().backstab() > 1.5F, "the Daggers strike harder from behind");
        h.assertTrue(katana != null && katana.def().traits().drawIdle() > 0, "the Katana has a draw cut");
        Archetype.Traits t = katana.def().traits();
        h.assertTrue(ArmsRules.drawn(t, Archetype.Move.STRIKE_1, t.drawIdle()), "the first strike after it rested is drawn");
        h.assertTrue(!ArmsRules.drawn(t, Archetype.Move.STRIKE_1, t.drawIdle() - 1), "not before it has rested");
        h.assertTrue(!ArmsRules.drawn(t, Archetype.Move.STRIKE_2, 1000), "and only the chain's first strike");
        h.assertTrue(!ArmsRules.drawn(longsword().def().traits(), Archetype.Move.STRIKE_1, 1000), "a Longsword draws nothing");
        h.assertTrue(Archetypes.get("scythe").def().traits().spirit() > 1F, "the Scythe cuts spirits deeper");
        h.assertTrue(Archetypes.get("chainblade").def().traits().pull() > 0F, "the Chain-blade reels them in");
        h.assertTrue(Archetypes.get("warstaff").def().traits().energy() > 0F, "the War-staff's blows charge power energy");
        h.assertTrue(Archetypes.get("precursor").def().traits().reachPerStep() > 0F, "the Precursor Arm's blade grows with the chain");
        h.assertTrue(Archetypes.get("gauntlets").def().traits().riposteThrow() > 0F, "the Gauntlets' riposte throws");
        h.assertTrue(Archetypes.all().size() == 16, "sixteen styles, as PLAN §4.5 (" + Archetypes.all().size() + ")");
        h.succeed();
    }

    static void stanceRules(GameTestHelper h) {
        h.assertTrue(ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS, false) == 20, "untouched for its idle time: nothing drains yet");
        h.assertTrue(Math.abs(ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS + 20, false) - (20 - 20 * ArmsRules.POSTURE_REGEN)) < 1e-4,
                "then it drains at its rate");
        h.assertTrue(ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS + 20, true) < ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS + 20, false),
                "a Lord's stance comes back faster");
        h.assertTrue(ArmsRules.drained(5, 10_000, false) == 0, "never below empty");
        Posture p = new Posture();
        p.value = 20;
        p.max = 40;
        p.lastHitAt = 100;
        p.settle(100 + ArmsRules.POSTURE_IDLE_TICKS + 20, false);
        h.assertTrue(Math.abs(p.value - ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS + 20, false)) < 1e-4, "the server's settle is the same rule");
        p.settle(100 + ArmsRules.POSTURE_IDLE_TICKS + 20, false);
        h.assertTrue(Math.abs(p.value - ArmsRules.drained(20, ArmsRules.POSTURE_IDLE_TICKS + 20, false)) < 1e-4, "and never drains the same time twice");
        float was = p.value;
        p.held = true;
        p.settle(100 + ArmsRules.POSTURE_IDLE_TICKS * 20, false);
        h.assertTrue(p.value == was, "held (a duel body fighting), none drains however long (SPEC §47.3)");
        h.assertTrue(ArmsRules.lookedAt(170, -170) && !ArmsRules.lookedAt(90, 0), "the focus is looked at within 60 degrees, across the wrap");
        h.succeed();
    }

    /** A blow sounds like what it meets and how hard it lands; every class of tell has its one voice. */
    static void sounds(GameTestHelper h) {
        Archetypes.Loaded a = longsword();
        Archetype.MoveDef s1 = a.move(Archetype.Move.STRIKE_1), heavy = a.move(Archetype.Move.HEAVY), exec = a.move(Archetype.Move.EXECUTION);
        h.assertTrue(ArmsSounds.swish(s1) == ArmsSounds.SWISH_LIGHT.get() && ArmsSounds.swish(heavy) == ArmsSounds.SWISH_HEAVY.get()
                && ArmsSounds.swish(a.move(Archetype.Move.STRIKE_4)) == ArmsSounds.SWISH_THRUST.get(), "cuts, the heavy and the thrust each have their swish");
        h.assertTrue(ArmsSounds.swishPitch(2) > ArmsSounds.swishPitch(1) && ArmsSounds.swishPitch(0) == 1F, "the rhythm climbs a semitone a step");
        LivingEntity zombie = put(h, EntityTypes.ZOMBIE, 1, 1, 20);
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_FLESH.get(), "a cut into a zombie is flesh");
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.HEAVY, heavy) == ArmsSounds.HIT_FLESH_HEAVY.get(), "a heavy into it lands heavy");
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.EXECUTION, exec) == ArmsSounds.EXECUTION.get(), "an Execution is its own blow");
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.STRIKE_1, s1, Arms.MAUL) == ArmsSounds.HIT_BLUNT.get(), "a maul lands blunt");
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.STRIKE_1, s1, Arms.AXE) == ArmsSounds.HIT_FLESH.get(), "an axe cuts as a blade");
        zombie.getAttribute(Attributes.ARMOR).setBaseValue(15);
        h.assertTrue(ArmsSounds.impact(zombie, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_ARMOR.get(), "plate worn over flesh rings as armour");
        LivingEntity skeleton = put(h, EntityTypes.SKELETON, 2, 1, 20), golem = put(h, EntityTypes.IRON_GOLEM, 3, 1, 20),
                slime = put(h, EntityTypes.SLIME, 1, 3, 20), vex = put(h, EntityTypes.VEX, 2, 3, 20);
        h.assertTrue(ArmsSounds.impact(skeleton, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_BONE.get(), "a skeleton is bone");
        h.assertTrue(ArmsSounds.impact(golem, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_STONE.get(), "a golem is stone and iron");
        h.assertTrue(ArmsSounds.impact(slime, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_SLIME.get(), "a slime is slime");
        h.assertTrue(ArmsSounds.impact(vex, Archetype.Move.STRIKE_1, s1) == ArmsSounds.HIT_SPIRIT.get(), "a vex is a spirit");
        h.assertTrue(ArmsSounds.impactPitch(golem, heavy) < 1F && ArmsSounds.impactPitch(zombie, s1) == 1F, "a heavy on a hard body lands lower");
        for (Strikes.Kind k : Strikes.Kind.values()) {
            h.assertTrue((Arms.tellSound(k) == null) == (k == Strikes.Kind.NONE), k + ": every class of blow has its tell's voice");
        }
        for (LivingEntity e : new LivingEntity[]{zombie, skeleton, golem, slime, vex}) e.discard();
        h.succeed();
    }

    static Archetypes.Loaded longsword() {
        Archetypes.Loaded a = Archetypes.get(Arms.LONGSWORD);
        if (a == null) throw new IllegalStateException("no longsword in the timing table");
        return a;
    }

    // ---- pure rules -------------------------------------------------------------------------------------------------

    /**
     * The attack key and the fight window (SPEC §40 "One press is one press"; Euan 2026-10-29: "I can't use a normal axe
     * to break trees because it charges the hit like an attack"). Chopping a tree: a swing into the leaves or the air
     * strikes but means no fight, so the next press on a log mines it; a mining hold keeps mining over the leaves, a
     * strike's hold stays the strike over a log. A press after a blow, or at a creature in reach, strikes a block for the
     * window. A sword at the ground swings. Every fighting axe and sword cuts what the rule leaves to vanilla.
     */
    static void attackKey(GameTestHelper h) {
        double reach = ArmsRules.markReach(longsword());
        long fight = -1000, t = 0;
        h.assertTrue(ArmsRules.attack(false, false, t - fight, false) == ArmsRules.Attack.STRIKE, "a press at the leaves swings");
        h.assertTrue(!ArmsRules.meansFight(false, false, Double.POSITIVE_INFINITY, reach), "and with no creature meant, opens no fight");
        t = 6;
        h.assertTrue(ArmsRules.attack(false, false, t - fight, true) == ArmsRules.Attack.MINE, "so the next press on a log chops it");
        h.assertTrue(ArmsRules.attack(false, true, t - fight, false) == ArmsRules.Attack.MINE, "a chop held on over the leaves keeps mining");
        h.assertTrue(ArmsRules.attack(true, false, t - fight, true) == ArmsRules.Attack.HELD, "a strike held on over a log stays the strike");
        h.assertTrue(!ArmsRules.meansFight(false, false, reach + 4, reach), "a mark beyond reach (a cow across the field) is no fight");
        h.assertTrue(ArmsRules.meansFight(false, false, reach - 0.5, reach) && ArmsRules.meansFight(true, false, 30, reach)
                && ArmsRules.meansFight(false, true, Double.POSITIVE_INFINITY, reach), "the mark in reach, a lock or a creature under the crosshair is");
        fight = 10;
        t = 20;
        h.assertTrue(ArmsRules.attack(false, false, t - fight, true) == ArmsRules.Attack.STRIKE, "a press on a log right after a hit strikes");
        t = fight + ArmsRules.FIGHT_TICKS + 1;
        h.assertTrue(ArmsRules.attack(false, false, t - fight, true) == ArmsRules.Attack.MINE, "and once the fight is over, chops again");
        h.assertTrue(ArmsRules.attack(false, false, 10_000, false) == ArmsRules.Attack.STRIKE, "a sword at the ground swings, never mines");
        int axes = 0, swords = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack st = new ItemStack(item);
            if (Arms.styleOf(item) == null) continue;
            if (st.is(ItemTags.AXES)) {
                axes++;
                h.assertTrue(st.getDestroySpeed(Blocks.OAK_LOG.defaultBlockState()) > 1F && st.getDestroySpeed(Blocks.OAK_PLANKS.defaultBlockState()) > 1F,
                        item + " cuts logs and planks faster than a hand");
            }
            if (st.is(ItemTags.SWORDS)) {
                swords++;
                h.assertTrue(st.getDestroySpeed(Blocks.COBWEB.defaultBlockState()) > 1F && st.getDestroySpeed(Blocks.BAMBOO.defaultBlockState()) > 1F,
                        item + " cuts webs and bamboo faster than a hand");
            }
        }
        h.assertTrue(axes > 0 && swords > 0, "plain axes and swords fight (" + axes + " axes, " + swords + " swords)");
        h.succeed();
    }

    static void timeline(GameTestHelper h) {
        Archetypes.Loaded a = longsword();
        Archetype.MoveDef s1 = a.move(Archetype.Move.STRIKE_1);
        h.assertTrue(s1 != null && s1.hasCadence() && s1.windup() == 2 && s1.active() == 2, "strike 1 is 2 + 2 with a cadence window");
        ArmsRules.Decision idle = ArmsRules.tap(a, null, 0, -1, 0, 100, 0);
        h.assertTrue(idle != null && idle.move() == Archetype.Move.STRIKE_1 && idle.startAt() == 100, "idle: the chain starts at once");
        int c0 = s1.cadence().get(0), c1 = s1.cadence().get(1);
        ArmsRules.Decision onBeat = ArmsRules.tap(a, Archetype.Move.STRIKE_1, 100, 0, 0, 100 + c0, 0);
        h.assertTrue(onBeat != null && onBeat.move() == Archetype.Move.STRIKE_2 && onBeat.cadence() == 1 && onBeat.startAt() == 100 + c0,
                "a press in the window: strike 2 now, one rhythm step");
        ArmsRules.Decision mash = ArmsRules.tap(a, Archetype.Move.STRIKE_1, 100, 0, 2, 100 + c0 - 2, 0);
        h.assertTrue(mash != null && mash.cadence() == 0 && mash.startAt() == 100 + c0, "a press just early is buffered to the window and loses the rhythm");
        h.assertTrue(ArmsRules.tap(a, Archetype.Move.STRIKE_1, 100, 0, 0, 100, 0) == null, "a press far ahead of the window counts for nothing");
        ArmsRules.Decision late = ArmsRules.tap(a, Archetype.Move.STRIKE_1, 100, 0, 2, 100 + c1 + 2, 0);
        h.assertTrue(late != null && late.move() == Archetype.Move.STRIKE_2 && late.cadence() == 0, "a late press continues the chain without the rhythm");
        ArmsRules.Decision gone = ArmsRules.tap(a, Archetype.Move.STRIKE_1, 100, 0, 2, 100 + s1.total() + a.def().late(), 0);
        h.assertTrue(gone != null && gone.move() == Archetype.Move.STRIKE_1, "long after: the chain starts again");
        Archetype.MoveDef fin = a.move(Archetype.Move.STRIKE_3);
        ArmsRules.Decision after = ArmsRules.tap(a, Archetype.Move.STRIKE_3, 100, 2, 3, 100 + fin.total(), 0);
        h.assertTrue(after != null && after.move() == Archetype.Move.STRIKE_1, "after the finisher the chain starts again");
        ArmsRules.Decision mastered = ArmsRules.tap(a, Archetype.Move.STRIKE_3, 100, 2, 3, 100 + fin.total(), 1);
        h.assertTrue(mastered != null && mastered.move() == Archetype.Move.STRIKE_4, "mastered, the finisher's recovery carries on into the mastery strike");
        h.assertTrue(Math.abs(ArmsRules.motion(s1, 3, false) - s1.motion() * 1.24F) < 1e-4, "three rhythm steps: +24%");
        Archetype.MoveDef heavy = a.move(Archetype.Move.HEAVY);
        h.assertTrue(heavy != null && heavy.charge().isPresent() && heavy.charge().get().perfect(heavy.charge().get().glint())
                && heavy.charge().get().perfect(heavy.charge().get().max()) && !heavy.charge().get().perfect(heavy.charge().get().glint() - 1),
                "the glint is the full charge: a release on it or any time after is the full blow, never before it");
        h.assertTrue(ArmsRules.recovery(s1, a, a.def().baseSpeed() * 2) < s1.recovery() && ArmsRules.recovery(s1, a, a.def().baseSpeed()) == s1.recovery(),
                "faster arms recover sooner");
        h.succeed();
    }

    /** SPEC §68.6: against a kneeling body every heavy is full at its min. */
    static void kneelFull(GameTestHelper h) {
        for (Archetypes.Loaded a : Archetypes.all()) {
            Archetype.MoveDef heavy = a.move(Archetype.Move.HEAVY);
            if (heavy == null || heavy.charge().isEmpty()) continue;
            Archetype.Charge c = heavy.charge().get();
            h.assertTrue(ArmsRules.fullAt(c, false) == c.glint(), a.id() + ": a charge is full at its glint");
            h.assertTrue(ArmsRules.fullAt(c, true) == c.min(), a.id() + ": against a kneeling body, full the moment it is a charge");
            Archetype.MoveDef exec = a.move(Archetype.Move.EXECUTION);
            // press to hit on a kneel: the charge's min, the release, the Execution's windup
            int pressToHit = c.min() + 1 + (exec == null ? 0 : exec.windup());
            h.assertTrue(pressToHit + 20 <= ArmsRules.BROKEN_TICKS_LORD, a.id() + ": a heavy begun as a Lord kneels lands with time to spare ("
                    + pressToHit + " ticks of " + ArmsRules.BROKEN_TICKS_LORD + ")");
        }
        h.succeed();
    }

    static void defenceRules(GameTestHelper h) {
        Archetype.Guard g = longsword().def().guard();
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 0, 0, false, true) == ArmsRules.Answer.DEFLECT, "the raise's first tick deflects");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, g.deflect() - 1, 0, 0, false, true) == ArmsRules.Answer.DEFLECT, "the window's last tick deflects");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, g.deflect(), 0, 0, false, true) == ArmsRules.Answer.BLOCK, "after the window: a block");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.HEAVY, g.deflect() + 4, 0, 0, false, true) == ArmsRules.Answer.GUARD_BREAK, "a heavy breaks a held guard");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.HEAVY, 1, 0, 0, false, true) == ArmsRules.Answer.DEFLECT, "a heavy can be deflected");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.PERILOUS, 0, 0, 0, false, true) == ArmsRules.Answer.PASS, "a perilous blow passes any guard");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 0, 0, true, true) == ArmsRules.Answer.BLOCK, "locked out: a spammed raise only blocks");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 0, 0, false, false) == ArmsRules.Answer.PASS, "a blow from behind passes the guard");
        // the grace: a raise that arrived after the blow, within the grace, still deflects as the player saw it
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 2, 2, false, true) == ArmsRules.Answer.DEFLECT, "held 2 ticks, grace 2: a deflect");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 3, 2, false, true) == ArmsRules.Answer.BLOCK, "beyond the grace: a block");
        // why a guard only blocked, for the ring's word (SPEC §68.6)
        h.assertTrue(ArmsRules.missWhy(g, g.deflect() + 2, 0, 0, false, false) == ArmsRules.MISS_EARLY, "raised too early");
        h.assertTrue(ArmsRules.missWhy(g, 1, 0, 0, true, false) == ArmsRules.MISS_TOO_SOON, "raised again too soon: the lockout");
        h.assertTrue(ArmsRules.missWhy(g, g.deflect() + 2, 0, 0, true, false) == ArmsRules.MISS_EARLY, "locked out, but early anyway");
        h.assertTrue(ArmsRules.missWhy(g, 0, 3, 2, false, false) == ArmsRules.MISS_LATE, "raised after the blow, past the grace");
        h.assertTrue(ArmsRules.grace(20) == 0 && ArmsRules.grace(150) == 2 && ArmsRules.grace(300) == 3 && ArmsRules.grace(900) == ArmsRules.GRACE_MAX,
                "grace: none near, 2 ticks at 150 ms, capped at 3");
        Archetype.Dodge d = longsword().def().dodge();
        double run = 0;
        for (int t = 0; t < d.ticks(); t++) run += ArmsRules.dodgeSpeed(d, t);
        h.assertTrue(Math.abs(run - d.distance()) < 1e-6, "the dodge covers its distance: " + run);
        h.assertTrue(ArmsRules.dodgeSpeed(d, 0) > ArmsRules.dodgeSpeed(d, d.ticks() - 1), "a fast start easing out");
        h.assertTrue(ArmsRules.evades(d, d.evade() - 1, Strikes.Kind.PERILOUS) && !ArmsRules.evades(d, d.evade(), Strikes.Kind.LIGHT)
                && !ArmsRules.evades(d, 0, Strikes.Kind.NONE), "evade ticks, nothing after, never a fall or fire");
        h.assertTrue(ArmsRules.perfect(d, d.perfect() - 1) && !ArmsRules.perfect(d, d.perfect()), "perfect ticks");
        h.assertTrue(ArmsRules.postureMax(CreatureTag.NONE, MobRole.Role.BOSS) == ArmsRules.POSTURE_LORD
                && ArmsRules.postureMax(CreatureTag.NONE, MobRole.Role.ELITE) == ArmsRules.POSTURE_ELITE
                && ArmsRules.postureMax(CreatureTag.NONE, MobRole.Role.NONE) == ArmsRules.POSTURE_NORMAL, "stances by role");
        h.assertTrue(ArmsRules.capExecution(500, 1000, 0.08F, true, false, 1F) == 150 && ArmsRules.capExecution(20, 1000, 0.08F, true, false, 1F) == 100
                        && ArmsRules.capExecution(500, 1000, 0.08F, false, false, 1F) == 500, "an Execution takes 10-15% of a Lord (SPEC §47.3)");
        h.assertTrue(ArmsRules.capExecution(500, 1000, 0.08F, true, true, 1F) == 100 && ArmsRules.capExecution(20, 1000, 0.08F, true, true, 1F) == 70,
                "and 7-10% of a duel body, which breaks twice as often (SPEC §47.3)");
        h.assertTrue(Math.abs(ArmsRules.capExecution(500, 1000, 0.08F, true, true, 1.3F) - 130) < 1e-3 && Math.abs(ArmsRules.capExecution(5, 1000, 0.08F, true, true, 0.85F) - 59.5F) < 1e-3,
                "more with a weapon a rank over it, less with one under (SPEC §74.3)");
        h.assertTrue(ArmsRules.focusTurn(20, 0) == ArmsRules.FOCUS_TURN && ArmsRules.focusTurn(90, 0) == 0, "soft focus turns at most 15°, only near");
        h.succeed();
    }

    // ---- the server path --------------------------------------------------------------------------------------------

    static ServerPlayer fighter(GameTestHelper h, double x, double z, float yaw) {
        for (int bx = -3; bx <= 6; bx++) for (int bz = -3; bz <= 6; bz++) {
            h.setBlock(new BlockPos(bx, 0, bz), Blocks.STONE);
            for (int y = 1; y <= 3; y++) h.setBlock(new BlockPos(bx, y, bz), Blocks.AIR);
        }
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.markClientLoaded();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        // a mock player never ticks, so its held item's modifiers never apply: give it the diamond sword's 7 by hand
        p.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(7);
        Vec3 v = h.absoluteVec(new Vec3(x, 1, z));
        p.snapTo(v.x, v.y, v.z, yaw, 0F);
        p.setYHeadRot(yaw);
        p.setOnGround(true);
        p.removeEffect(MobEffects.SLOWNESS);
        return p;
    }

    static <T extends Mob> T put(GameTestHelper h, net.minecraft.world.entity.EntityType<T> type, double x, double z, float health) {
        T m = type.create(h.getLevel(), EntitySpawnReason.COMMAND);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        m.setHealth(health);
        m.getAttribute(Attributes.ARMOR).setBaseValue(0);
        Vec3 v = h.absoluteVec(new Vec3(x, 1, z));
        m.snapTo(v.x, v.y, v.z, 180F, 0F);
        m.setNoAi(true);
        h.getLevel().addFreshEntity(m);
        return m;
    }

    static void done(GameTestHelper h, ServerPlayer... ps) {
        for (ServerPlayer p : ps) {
            ArmsServer.clear(p);
            h.getLevel().getServer().getPlayerList().remove(p);
        }
        h.succeed();
    }

    /** Runs a move's active ticks on the server's clock, as the player tick would. */
    static void runActive(ServerPlayer p) {
        ArmsState s = ArmsServer.state(p);
        if (s.move == null || s.style == null) return;
        Archetype.MoveDef def = s.style.move(s.move);
        for (int i = 0; i < def.active(); i++) ArmsServer.sweep(p, s, def, ArmsServer.now(p));
    }

    /** The aimed creature is struck at the move's multiplier; a hostile in the arc too; nothing behind or friendly. */
    static void strikeArc(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F); // facing +z
        LivingEntity aimed = put(h, EntityTypes.PIG, 1.5, 2.3, 200);
        LivingEntity side = put(h, EntityTypes.ZOMBIE, 2.6, 2.0, 200);
        LivingEntity behind = put(h, EntityTypes.ZOMBIE, 1.5, -1.6, 200);
        LivingEntity calm = put(h, EntityTypes.COW, 0.4, 2.0, 200);
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, aimed.getId()));
        ArmsState s = ArmsServer.state(p);
        h.assertTrue(s.move == Archetype.Move.STRIKE_1, "a tap starts strike 1, was " + s.move);
        runActive(p);
        float want = 7F * longsword().move(Archetype.Move.STRIKE_1).motion();
        h.assertTrue(Math.abs(200 - aimed.getHealth() - want) < 0.05, "the aimed pig takes 7 x 0.9 = " + want + ", took " + (200 - aimed.getHealth()));
        h.assertTrue(side.getHealth() < 200, "a hostile in the arc is struck too");
        h.assertTrue(behind.getHealth() == 200, "nothing behind is struck");
        h.assertTrue(calm.getHealth() == 200, "a calm creature in the arc is left alone (only the aimed one is struck)");
        // the same move never strikes twice
        float was = aimed.getHealth();
        runActive(p);
        h.assertTrue(aimed.getHealth() == was, "one hit per creature per move");
        done(h, p);
    }

    /**
     * A press held into a charge never strikes on the way, on any weapon: its strike starts on the press but waits at its
     * hit unseen (the hands are on the draw, ChargeDraw), and the charge takes its place; a charge held long past full goes
     * only when let go. A tap lands its strike on time, and with no word from the client at all the strike lands at the
     * charge's mark plus {@link ArmsServer#HOLD_WAIT}.
     */
    static void chainFollows(GameTestHelper h) {
        Archetypes.Loaded a = longsword();
        ArmsRules.Decision restart = new ArmsRules.Decision(Archetype.Move.STRIKE_1, 0, 100, 0);
        ArmsRules.Decision carried = ArmsRules.follow(a, restart, 1, 0, 12, 0);
        h.assertTrue(carried.step() == 1 && carried.move() == Archetype.Move.STRIKE_2 && carried.startAt() == 100, "the client's chain counts on a window's edge");
        h.assertTrue(ArmsRules.follow(a, restart, 2, 0, 12, 0) == restart, "but it can't skip a strike");
        h.assertTrue(ArmsRules.follow(a, restart, 1, 0, ArmsRules.CHAIN_SLACK + 1, 0) == restart, "or carry on long after the chain ended");
        h.assertTrue(ArmsRules.follow(a, new ArmsRules.Decision(Archetype.Move.STRIKE_2, 1, 100, 0), 0, 0, 12, 0).step() == 0, "starting again is always allowed");
        h.assertTrue(ArmsRules.follow(a, null, 1, 0, 12, 0) == null, "a press far too early still counts for nothing");
        h.assertTrue(ArmsRules.follow(a, restart, -1, 0, 12, 0) == restart, "no claim, the server's own");
        for (int i = 0; i < a.chain().size(); i++) h.assertTrue(ArmsRules.stepOf(a, a.chain().get(i)) == i, "strike " + i + " knows its place");
        h.assertTrue(ArmsRules.stepOf(a, Archetype.Move.HEAVY) == -1, "a heavy is no chain strike");
        // the server plays what the hands play: never a strike they don't show, never one dropped that they do
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        ArmsState s = ArmsServer.state(p);
        long t0 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, Archetype.Move.STRIKE_1.ordinal()));
        h.assertTrue(s.move == Archetype.Move.STRIKE_1 && s.moveStart == t0 && s.buffered == null, "the hands' first strike starts");
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, ArmsPayloads.CLAIM_NOTHING));
        h.assertTrue(s.move == Archetype.Move.STRIKE_1 && s.moveStart == t0 && s.buffered == null, "a press the hands counted for nothing starts nothing");
        int window = a.move(Archetype.Move.STRIKE_1).cadence().get(0);
        h.assertTrue(window > a.def().buffer(), "this press must be too early for the server's own read");
        ArmsServer.onPress(p, new ArmsPayloads.Press(3, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, Archetype.Move.STRIKE_2.ordinal()));
        h.assertTrue(s.buffered != null && s.buffered.move() == Archetype.Move.STRIKE_2 && s.buffered.startAt() == t0 + window,
                "a strike the hands began isn't dropped, however early it looks here, and still waits for its window");
        ArmsServer.onPress(p, new ArmsPayloads.Press(4, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, ArmsPayloads.CLAIM_AGAIN));
        h.assertTrue(s.buffered != null && s.bufferedSeq == 4 && s.buffered.step() == 1, "the queued strike pressed again stays one strike, on its newest press");
        s.buffered = null;
        ArmsServer.onPress(p, new ArmsPayloads.Press(5, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, ArmsPayloads.CLAIM_AGAIN));
        h.assertTrue(s.buffered == null && s.move == Archetype.Move.STRIKE_1 && s.moveSeq == 5, "and once begun here it doesn't start the strike after it");
        s.clearMove();
        s.deflectAt = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(6, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, Archetype.Move.STRIKE_1.ordinal()));
        h.assertTrue(s.move == Archetype.Move.STRIKE_1, "a riposte the hands didn't play isn't played");
        s.clearMove();
        s.deflectAt = Long.MIN_VALUE / 2;
        ArmsServer.onPress(p, new ArmsPayloads.Press(7, ArmsPayloads.PRESS_STRIKE, 0F, 0F, -1, Archetype.Move.RIPOSTE.ordinal()));
        h.assertTrue(s.move == null && s.buffered == null, "nor one the server can't grant, and no strike goes in its place");
        h.succeed();
    }

    static void tapOrHold(GameTestHelper h) {
        for (Archetypes.Loaded a : Archetypes.all()) {
            if (ArmsServer.chargeable(a)) h.assertTrue(ArmsRules.waitsOnHold(a.id()), a.id() + "'s held press waits, never landing its strike first");
        }
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        LivingEntity pig = put(h, EntityTypes.PIG, 1.5, 2.3, 200);
        ArmsState s = ArmsServer.state(p);
        Archetype.MoveDef s1 = longsword().move(Archetype.Move.STRIKE_1);
        Archetype.Charge c = longsword().move(Archetype.Move.HEAVY).charge().orElseThrow();
        // held: strike 1 starts at once, then waits at its hit until the hold turns into the charge
        long t0 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        h.assertTrue(s.move == Archetype.Move.STRIKE_1 && s.waitHit, "the press starts strike 1 at once, its hit waiting on the press");
        h.assertTrue(s.waitSeen, "and nobody near is shown it yet (no swing, swish or clip for a press that may be a hold)");
        for (int t = 0; t < c.min(); t++) ArmsServer.moveTick(p, s, t0 + t);
        h.assertTrue(pig.getHealth() == 200, "held to the charge's mark: no strike landed first (took " + (200 - pig.getHealth()) + ")");
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_CHARGE, 0F, 0F, -1));
        h.assertTrue(s.move == null && s.chargeSeq == 1 && !s.waitSeen, "the hold becomes the charge, the waiting strike dropped unshown (" + s.move + ")");
        // held ten seconds past full: still charging (nothing goes at the max); it goes on the release
        s.chargeStart = ArmsServer.now(p) - 200;
        h.assertTrue(s.move == null && s.chargeStart != ArmsState.NO_CHARGE, "still held at full charge");
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_RELEASE, 0F, 0F, pig.getId()));
        h.assertTrue(s.move == Archetype.Move.HEAVY, "let go: the heavy (" + s.move + ")");
        runActive(p);
        h.assertTrue(pig.getHealth() < 200, "the released heavy strikes");
        // a tap: the strike lands at its hit, on the tick an unheld strike would
        s.clearMove();
        pig.setHealth(200);
        long t1 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_TAP, 0F, 0F, -1));
        h.assertTrue(!s.waitHit && !s.waitSeen, "a tap: the strike goes on, shown to everyone near");
        int landed = -1;
        for (int t = 0; t < s1.activeEnd() && landed < 0; t++) {
            ArmsServer.moveTick(p, s, t1 + t);
            if (pig.getHealth() < 200) landed = t;
        }
        h.assertTrue(landed == s1.windup(), "a tap's strike lands at its wind-up's end, " + s1.windup() + " ticks in (landed at " + landed + ")");
        // no word from the client: the strike never waits past the charge's mark and a little
        s.clearMove();
        pig.setHealth(200);
        long t2 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(3, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        int limit = c.min() + ArmsServer.HOLD_WAIT;
        landed = -1;
        for (int t = 0; t <= limit + s1.active() && landed < 0; t++) {
            ArmsServer.moveTick(p, s, t2 + t);
            if (pig.getHealth() < 200) landed = t;
        }
        h.assertTrue(landed == limit, "unanswered, the waiting strike lands " + limit + " ticks in (landed at " + landed + ")");
        done(h, p);
    }

    /**
     * A dagger's press waits like every weapon's (SPEC §25 "Tap or hold"; Euan 2026-11-09, undoing the 2026-11-02 strike on
     * the click): held to the charge's mark no stab lands and none is shown, and let go it lands on the next tick.
     */
    static void daggerClick(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ArmsItems.item("gatewrought_daggers")));
        LivingEntity pig = put(h, EntityTypes.PIG, 1.5, 2.3, 200);
        ArmsState s = ArmsServer.state(p);
        Archetypes.Loaded daggers = Archetypes.get("daggers");
        Archetype.MoveDef s1 = daggers.move(Archetype.Move.STRIKE_1);
        Archetype.Charge c = daggers.move(Archetype.Move.HEAVY).charge().orElseThrow();
        long t0 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        h.assertTrue(s.move == Archetype.Move.STRIKE_1 && s.waitHit && s.waitSeen, "a dagger's press starts strike 1 unseen, waiting on the press");
        for (int t = 0; t < c.min(); t++) ArmsServer.moveTick(p, s, t0 + t);
        h.assertTrue(pig.getHealth() == 200, "held to the charge's mark, no stab landed first (took " + (200 - pig.getHealth()) + ")");
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_CHARGE, 0F, 0F, -1));
        h.assertTrue(s.move == null && s.chargeSeq == 1 && s.chargeStart != ArmsState.NO_CHARGE, "the hold becomes the charge, the stab dropped unshown");
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_RELEASE, 0F, 0F, pig.getId()));
        h.assertTrue(s.move == Archetype.Move.HEAVY, "let go: the heavy (" + s.move + ")");
        s.clearMove();
        s.chargeStart = ArmsState.NO_CHARGE;
        pig.setHealth(200);
        long t1 = ArmsServer.now(p);
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        for (int t = 0; t <= s1.windup() + 1; t++) ArmsServer.moveTick(p, s, t1 + t);
        h.assertTrue(pig.getHealth() == 200 && s.waitHit, "still down past its wind-up, it waits");
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_TAP, 0F, 0F, -1));
        ArmsServer.moveTick(p, s, t1 + s1.windup() + 2);
        h.assertTrue(pig.getHealth() < 200, "let go, the stab lands on the next tick");
        done(h, p);
    }

    /**
     * What isn't alive but takes a blow is struck by a styled weapon as vanilla's attack strikes it (Euan 2026-10-26: a
     * rift's core broke only to bare hands): the aimed core loses a hit through the player's attack, a core in the arc
     * too (#awaken:struck_by_sweeps), and a boat only when it is the one aimed. An owned core closes at zero on that same
     * attack (anomaly_rift_close_pays_once); these have no anomaly, so a core collapses on its first hit.
     */
    static void strikesThings(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F); // facing +z
        dev.awaken.world.anomaly.RiftEntity core = core(h, 1.5, 2.2);
        dev.awaken.world.anomaly.RiftEntity side = core(h, 2.7, 2.0);
        net.minecraft.world.entity.vehicle.boat.Boat boat = EntityTypes.OAK_BOAT.create(h.getLevel(), EntitySpawnReason.COMMAND);
        Vec3 b = h.absoluteVec(new Vec3(0.3, 1, 2.0));
        boat.snapTo(b.x, b.y, b.z, 0F, 0F);
        h.getLevel().addFreshEntity(boat);
        int hits = core.hitsLeft();
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, core.getId()));
        runActive(p);
        h.assertTrue(core.hitsLeft() == hits - 1, "the aimed core takes the styled strike: " + hits + " → " + core.hitsLeft());
        h.assertTrue(side.hitsLeft() == hits - 1, "a core in the arc is struck too: " + hits + " → " + side.hitsLeft());
        h.assertTrue(core.closing(), "with no anomaly behind it, the struck core collapses");
        h.assertTrue(!boat.isRemoved() && boat.getDamage() == 0, "a boat in the arc, not aimed: left alone");
        ArmsServer.state(p).clearMove();
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, boat.getId()));
        runActive(p);
        h.assertTrue(boat.isRemoved(), "aimed, the boat breaks as vanilla's blow breaks it");
        core.discard();
        side.discard();
        done(h, p);
    }

    static dev.awaken.world.anomaly.RiftEntity core(GameTestHelper h, double x, double z) {
        dev.awaken.world.anomaly.RiftEntity e = dev.awaken.world.anomaly.AnomalyContent.RIFT.get().create(h.getLevel(), EntitySpawnReason.COMMAND);
        Vec3 v = h.absoluteVec(new Vec3(x, 1, z));
        e.snapTo(v.x, v.y, v.z, 0F, 0F);
        h.getLevel().addFreshEntity(e);
        return e;
    }

    /**
     * A blow with no wind-up to read (a zombie's, a spider's) deflects over a wider window and pays less for it; a told
     * one (an iron golem's, any of ours) keeps the tight window. Shots and players are never untold.
     */
    static void untoldParry(GameTestHelper h) {
        Archetype.Guard g = longsword().def().guard();
        int w = g.deflect(), u = w + ArmsRules.UNTOLD_DEFLECT;
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, w, 0, 0, false, true, false) == ArmsRules.Answer.BLOCK, "told: past its window, a block");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, u - 1, 0, 0, false, true, true) == ArmsRules.Answer.DEFLECT, "untold: still a deflect " + (u - 1) + " ticks after the raise");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, u, 0, 0, false, true, true) == ArmsRules.Answer.BLOCK, "untold: its window ends too");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 3, 2, false, true, true) == ArmsRules.Answer.BLOCK, "the grace is the same: a raise late past it blocks");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.LIGHT, 0, 0, 0, true, true, true) == ArmsRules.Answer.BLOCK, "a spammed raise stays locked out");
        h.assertTrue(ArmsRules.guard(g, Strikes.Kind.PERILOUS, 0, 0, 0, false, true, true) == ArmsRules.Answer.PASS, "a perilous blow passes either way");
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        ServerPlayer q = fighter(h, 4.5, 0.5, 0F);
        Mob z = put(h, EntityTypes.ZOMBIE, 1.5, 1.9, 60);
        Mob golem = put(h, EntityTypes.IRON_GOLEM, 4.5, 2.2, 100);
        Mob skeleton = put(h, EntityTypes.SKELETON, -1.5, 4.5, 60);
        var src = h.getLevel().damageSources();
        var arrow = EntityTypes.ARROW.create(h.getLevel(), EntitySpawnReason.COMMAND);
        h.assertTrue(Arms.untold(src.mobAttack(z)), "a zombie's blow is untold");
        h.assertTrue(!Arms.untold(src.mobAttack(golem)), "an iron golem's is told (#awaken:told_melee)");
        h.assertTrue(!Arms.untold(src.arrow(arrow, skeleton)), "a shot is never untold");
        h.assertTrue(!Arms.untold(src.playerAttack(q)), "nor a player's blow");
        // the reward: an untold deflect pays UNTOLD_REWARD of a told one
        z.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(6);
        float untoldGain = deflectGain(h, p, z), toldGain = deflectGain(h, q, golem);
        h.assertTrue(toldGain > 0 && Math.abs(untoldGain - toldGain * ArmsRules.UNTOLD_REWARD) < 1e-3,
                "an untold deflect pays " + ArmsRules.UNTOLD_REWARD + " of a told one: " + untoldGain + " vs " + toldGain);
        done(h, p, q);
    }

    /**
     * The clash (SPEC §25 "The clash"): a deflect is answered by the size of the blow it turned aside (a light one, a heavy
     * one, the one that broke its stance), each size bigger than the last and the deflect before it kept for the switch;
     * its metal by what met the blade, no layer pitched above 1.2 (Euan 2026-11-11: "a very small ding").
     */
    static void clash(GameTestHelper h) {
        h.assertTrue(ArmsRules.clashSize(Strikes.Kind.LIGHT, false) == ArmsRules.CLASH_LIGHT && ArmsRules.clashSize(Strikes.Kind.HEAVY, false) == ArmsRules.CLASH_HEAVY
                && ArmsRules.clashSize(Strikes.Kind.LIGHT, true) == ArmsRules.CLASH_BREAK && ArmsRules.clashSize(Strikes.Kind.HEAVY, true) == ArmsRules.CLASH_BREAK,
                "a broken stance outranks a heavy, a heavy a light");
        ArmsRules.Clash was = ArmsRules.TODAY;
        h.assertTrue(was.freezeMs() == 100 && was.kickPitch() == 1.8F && was.kickRoll() == 1.2F && was.fov() == -0.035F && was.fovTicks() == 9
                && was.light() == 0F && was.shakeTicks() == 0 && ArmsRules.clash(-1) == was, "the switch off keeps the deflect before it");
        for (int z = ArmsRules.CLASH_LIGHT; z <= ArmsRules.CLASH_BREAK; z++) {
            ArmsRules.Clash c = ArmsRules.clash(z);
            h.assertTrue(c.freezeMs() > was.freezeMs() && c.kickPitch() > was.kickPitch() && c.fov() < was.fov() && c.shakeTicks() > was.shakeTicks()
                    && c.light() >= was.light(), "size " + z + " is bigger than the one before: " + c);
            h.assertTrue(c.edges() == (z == ArmsRules.CLASH_BREAK), "only a broken stance flashes the frame's edges");
            for (ArmsSounds.Edge e : ArmsSounds.Edge.values()) {
                ArmsSounds.Voice[] v = ArmsSounds.clash(z, e);
                h.assertTrue(v != null && v.length >= 3, "size " + z + " on " + e + " has its metal and what it met");
                for (ArmsSounds.Voice one : v) {
                    // guard.steel's own recordings already play at 1.2
                    float max = one.sound() == ArmsSounds.BLOCK_STEEL ? 1F : ArmsSounds.CLASH_PITCH_MAX;
                    h.assertTrue(one.pitch() <= max, "size " + z + " on " + e + ": a layer pitched to " + one.pitch());
                }
            }
            was = c;
        }
        // what met the blade
        Mob bare = put(h, EntityTypes.ZOMBIE, -2.5, 4.5, 60);
        h.assertTrue(ArmsSounds.edge(bare) == ArmsSounds.Edge.BEAST, "a bare zombie's blow is a body's");
        bare.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        h.assertTrue(ArmsSounds.edge(bare) == ArmsSounds.Edge.STEEL, "with an iron sword it is steel");
        bare.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_AXE));
        h.assertTrue(ArmsSounds.edge(bare) == ArmsSounds.Edge.WOOD, "with a wooden axe, wood");
        h.assertTrue(ArmsSounds.edge(put(h, EntityTypes.IRON_GOLEM, -2.5, 2.5, 100)) == ArmsSounds.Edge.STONE, "an iron golem's fist rings as its body");
        Identifier ringer = Awaken.id("proving_ringer");
        h.assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(ringer) && BuiltInRegistries.ENTITY_TYPE.getValue(ringer).builtInRegistryHolder().is(ArmsSounds.CLASH_BELL),
                "the Ringer strikes with a bell (#awaken:clash_bell)");
        // three real deflects: a light blow, a heavy one, and a light one on a stance one short of breaking
        ServerPlayer light = fighter(h, 1.5, 0.5, 0F), heavy = fighter(h, 3.5, 0.5, 0F), breaker = fighter(h, 5.5, 0.5, 0F);
        Mob zl = put(h, EntityTypes.ZOMBIE, 1.5, 1.9, 60), zh = put(h, EntityTypes.ZOMBIE, 3.5, 1.9, 60), zb = put(h, EntityTypes.ZOMBIE, 5.5, 1.9, 60);
        Posture stance = ArmsServer.posture(zb);
        stance.value = stance.max - 1;
        stance.lastHitAt = ArmsServer.now(zb); // just struck: nothing drains before the deflect
        deflectBy(h, light, zl, Strikes.Kind.LIGHT);
        deflectBy(h, heavy, zh, Strikes.Kind.HEAVY);
        deflectBy(h, breaker, zb, Strikes.Kind.LIGHT);
        h.assertTrue(ArmsServer.state(light).lastClash == ArmsRules.CLASH_LIGHT, "a light blow turned aside is the light clash: " + ArmsServer.state(light).lastClash);
        h.assertTrue(ArmsServer.state(heavy).lastClash == ArmsRules.CLASH_HEAVY, "a heavy one is the heavy clash: " + ArmsServer.state(heavy).lastClash);
        h.assertTrue(ArmsServer.posture(zb).broken(ArmsServer.now(breaker)) && ArmsServer.state(breaker).lastClash == ArmsRules.CLASH_BREAK,
                "the deflect that broke its stance is the biggest: " + ArmsServer.state(breaker).lastClash);
        done(h, light, heavy, breaker);
    }

    /** Raises p's guard and lets {@code by} strike it on the raise's first tick with a blow of {@code kind}: it is deflected. */
    private static void deflectBy(GameTestHelper h, ServerPlayer p, Mob by, Strikes.Kind kind) {
        raise(p);
        float hp = p.getHealth();
        Strikes.deliver(by, kind, () -> by.doHurtTarget(h.getLevel(), p));
        h.assertTrue(ArmsServer.state(p).raiseDeflected && p.getHealth() == hp, kind + " blow on the raise is deflected");
    }

    /** Raises p's guard, lets {@code by} strike it on the raise's first tick, and returns the Resonance the deflect paid. */
    private static float deflectGain(GameTestHelper h, ServerPlayer p, Mob by) {
        p.startUsingItem(InteractionHand.MAIN_HAND);
        ArmsServer.onUseStart(new net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start(p, p.getMainHandItem(), InteractionHand.MAIN_HAND, 72000));
        ArmsState s = ArmsServer.state(p);
        float was = s.resonance;
        float hp = p.getHealth();
        Strikes.deliver(by, Strikes.Kind.LIGHT, () -> by.doHurtTarget(h.getLevel(), p));
        h.assertTrue(s.raiseDeflected && p.getHealth() == hp, by.getType().getDescription().getString() + "'s blow on the raise is deflected");
        return s.resonance - was;
    }

    /**
     * A shot meets the guard (SPEC §25 "Shots"): in the raise's window it glances off (no damage, nothing stuck in the
     * fighter, the arrow knocked away and no riposte opened); after it the guard blocks it (it stops on the blade, and
     * only its share comes through); from behind it lands and sticks. Every weapon that fights with a style raises a
     * guard, and a fireball is a shot to answer.
     */
    static void shots(GameTestHelper h) {
        for (Item weapon : new Item[]{Items.IRON_SWORD, Items.IRON_AXE, Items.MACE, ArmsTests.item("wildhide_daggers"), ArmsTests.item("gatewrought_spear"),
                ArmsTests.item("beastbound_warstaff"), ArmsTests.item("beastbound_twinblades"), ArmsTests.item("wildhide_glaive")}) {
            h.assertTrue(Arms.guards(new ItemStack(weapon)), BuiltInRegistries.ITEM.getKey(weapon) + " raises a guard");
        }
        var src = h.getLevel().damageSources();
        Mob skeleton = put(h, EntityTypes.SKELETON, -3.5, 6.5, 40);
        var fireball = EntityTypes.SMALL_FIREBALL.create(h.getLevel(), EntitySpawnReason.COMMAND);
        h.assertTrue(ArmsServer.kind(src.fireball(fireball, skeleton)) == Strikes.Kind.LIGHT, "a fireball is a shot to answer, not fire passing through");
        h.assertTrue(ArmsServer.kind(src.explosion(fireball, skeleton)) == Strikes.Kind.PERILOUS, "its blast is still perilous");
        ServerPlayer deflecter = fighter(h, -1.5, 0.5, 0F);
        ServerPlayer blocker = fighter(h, 1.5, 0.5, 0F);
        ServerPlayer behind = fighter(h, 4.5, 0.5, 0F);
        for (ServerPlayer p : new ServerPlayer[]{deflecter, blocker, behind}) {
            // a far plot's skeleton hits five times as hard; no shot may kill, or the full measure is capped
            p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
            p.setHealth(400);
            raise(p);
        }
        ArmsServer.state(blocker).lockedOut = true; // a raise after one that deflected nothing can only block
        float hp = deflecter.getHealth();
        Arrow ahead = loose(h, skeleton, deflecter, 4.5), blocked = loose(h, skeleton, blocker, 4.5);
        loose(h, skeleton, behind, -4.5);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(ArmsServer.state(deflecter).raiseDeflected && blocker.getHealth() < hp && behind.getHealth() < hp,
                "every shot has met its fighter")).thenIdle(1).thenExecute(() -> {
            ArmsState s = ArmsServer.state(deflecter);
            h.assertTrue(deflecter.getHealth() == hp && deflecter.getArrowCount() == 0, "a shot in the raise's window glances off: no damage (took "
                    + (hp - deflecter.getHealth()) + "), nothing stuck");
            h.assertTrue(ahead.isAlive() && ahead.getZ() > deflecter.getZ() + 0.5 && ahead.getDeltaMovement().z > 0, "the arrow is knocked off the blade, back the way it came");
            h.assertTrue(ArmsServer.now(deflecter) - s.deflectAt > 12, "a shot deflected opens no riposte (there's no one in reach)");
            float full = hp - behind.getHealth(), through = hp - blocker.getHealth();
            h.assertTrue(behind.getArrowCount() == 1, "from behind the guard, the shot lands and sticks (" + full + ")");
            // the Longsword's share, once: a creature's level scales the shot, never the share again
            h.assertTrue(Math.abs(through - full * 0.3F) < 1.01F && blocker.getArrowCount() == 0, "after the window the guard blocks it: "
                    + through + " of " + full + " comes through (30%), nothing sticks");
            h.assertTrue(blocked.isAlive() && blocked.getZ() > blocker.getZ() + 0.3, "the blocked arrow drops off the blade in front");
            done(h, deflecter, blocker, behind);
        });
    }

    private static void raise(ServerPlayer p) {
        p.startUsingItem(InteractionHand.MAIN_HAND);
        ArmsServer.onUseStart(new net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start(p, p.getMainHandItem(), InteractionHand.MAIN_HAND, 72000));
    }

    /** An arrow from {@code dz} blocks ahead of {@code at} (behind when negative), at its chest, shot by {@code by}. */
    private static Arrow loose(GameTestHelper h, Mob by, ServerPlayer at, double dz) {
        Vec3 chest = at.position().add(0, 1.3, 0);
        Arrow a = new Arrow(h.getLevel(), chest.x, chest.y, chest.z + dz, new ItemStack(Items.ARROW), null);
        a.setOwner(by);
        a.shoot(0, 0.05, -dz, 3.0F, 0F);
        h.getLevel().addFreshEntity(a);
        return a;
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Awaken.id(id));
    }

    /** Every listener after the Arms stage still applies: the momentum hit's +30% from a slide-speed run. */
    static void damageStack(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        LivingEntity pig = put(h, EntityTypes.PIG, 1.5, 2.3, 200);
        p.setSprinting(true);
        p.setKnownMovement(new Vec3(0, 0, 0.45));
        ArmsServer.onPress(p, new ArmsPayloads.Press(1, ArmsPayloads.PRESS_STRIKE, 0F, 0F, pig.getId()));
        runActive(p);
        float base = 7F * longsword().move(Archetype.Move.STRIKE_1).motion();
        float dealt = 200 - pig.getHealth();
        h.assertTrue(dealt > base * 1.25F, "the momentum hit still adds its share on an Arms strike: " + dealt + " vs " + base);
        // and vanilla's own attack never resolves for an Arms weapon
        float before = pig.getHealth();
        pig.damageCooldownTime = 0;
        p.attack(pig);
        h.assertTrue(pig.getHealth() == before, "a vanilla attack with an Arms weapon does nothing (the moves strike)");
        done(h, p);
    }

    /** A blow in the raise's first ticks is deflected: no damage, the attacker's stance takes it; a perilous one lands. */
    static void deflect(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        Mob z = put(h, EntityTypes.ZOMBIE, 1.5, 1.9, 60);
        z.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(6);
        p.startUsingItem(InteractionHand.MAIN_HAND);
        ArmsServer.onUseStart(new net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start(p, p.getMainHandItem(), InteractionHand.MAIN_HAND, 72000));
        h.assertTrue(p.isBlocking(), "a sword raises a guard at once (the blocking component, no delay)");
        float hp = p.getHealth();
        Strikes.deliver(z, Strikes.Kind.LIGHT, () -> z.doHurtTarget(h.getLevel(), p));
        h.assertTrue(p.getHealth() == hp, "a LIGHT blow on the raise is deflected: no damage (took " + (hp - p.getHealth()) + ")");
        h.assertTrue(Arms.posture(z) > 0, "the attacker's stance took the deflect");
        ArmsState s = ArmsServer.state(p);
        h.assertTrue(s.raiseDeflected && ArmsServer.now(p) - s.deflectAt <= 1, "the deflect is remembered (the riposte opens)");
        // the riposte: the next tap is the riposte
        p.stopUsingItem();
        ArmsServer.onPress(p, new ArmsPayloads.Press(2, ArmsPayloads.PRESS_STRIKE, 0F, 0F, z.getId()));
        h.assertTrue(s.move == Archetype.Move.RIPOSTE, "a tap right after a deflect is a riposte, was " + s.move);
        // a perilous blow passes the guard
        p.startUsingItem(InteractionHand.MAIN_HAND);
        z.damageCooldownTime = 0;
        p.damageCooldownTime = 0;
        hp = p.getHealth();
        Strikes.deliver(z, Strikes.Kind.PERILOUS, () -> p.hurtServer(h.getLevel(), h.getLevel().damageSources().mobAttack(z), 4F));
        h.assertTrue(p.getHealth() < hp, "a PERILOUS blow passes any guard");
        done(h, p);
    }

    /** At 150 ms a blow on an unguarded fighter waits out the grace; a guard raised in it still deflects. */
    static void deflectLatency(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        Mob z = put(h, EntityTypes.ZOMBIE, 1.5, 1.9, 60);
        z.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(6);
        ArmsServer.state(p).testGrace = ArmsRules.grace(150);
        float hp = p.getHealth();
        Strikes.deliver(z, Strikes.Kind.LIGHT, () -> z.doHurtTarget(h.getLevel(), p));
        h.assertTrue(p.getHealth() == hp && ArmsServer.holds(p) == 1, "the blow is held for the grace, not landed");
        // the press arrives a tick later: the guard rises, the held blow meets it on the next server tick
        p.startUsingItem(InteractionHand.MAIN_HAND);
        ArmsServer.onUseStart(new net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start(p, p.getMainHandItem(), InteractionHand.MAIN_HAND, 72000));
        h.startSequence().thenIdle(2).thenExecute(() -> {
            h.assertTrue(ArmsServer.holds(p) == 0, "the held blow was landed");
            h.assertTrue(p.getHealth() == hp, "and deflected by the guard raised inside the grace (took " + (hp - p.getHealth()) + ")");
            h.assertTrue(ArmsServer.state(p).raiseDeflected, "counted as a deflect");
            // no guard at all: the blow lands once its grace is over
            p.stopUsingItem();
            z.damageCooldownTime = 0;
            p.damageCooldownTime = 0;
            Strikes.deliver(z, Strikes.Kind.LIGHT, () -> z.doHurtTarget(h.getLevel(), p));
        }).thenIdle(ArmsRules.grace(150) + 1).thenExecute(() -> {
            h.assertTrue(p.getHealth() < hp, "unanswered, it lands after the grace");
            done(h, p);
        });
    }

    /** What a foe can see of Arms (SPEC §48.1): a heavy being held, a blow's recovery, a dodge. Never a press on its own. */
    static void watched(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        ArmsState s = ArmsServer.state(p);
        long now = ArmsServer.now(p);
        s.style = longsword();
        h.assertTrue(ArmsServer.watched(p) == 0, "nothing to see yet");
        s.chargeStart = now;
        h.assertTrue(ArmsServer.watched(p) == dev.awaken.core.api.Watch.HEAVY, "a heavy being held shows");
        s.chargeStart = ArmsState.NO_CHARGE;
        Archetype.MoveDef light = longsword().move(Archetype.Move.STRIKE_1);
        s.move = Archetype.Move.STRIKE_1;
        s.moveStart = now;
        s.moveEnd = now + light.activeEnd() + 8;
        h.assertTrue(ArmsServer.watched(p) == 0, "a blow that's still swinging isn't a recovery");
        s.moveStart = now - light.activeEnd();
        h.assertTrue(ArmsServer.watched(p) == dev.awaken.core.api.Watch.RECOVERY, "past its last active tick it is");
        s.clearMove();
        ArmsServer.onDodge(p, new ArmsPayloads.Dodge(1, -1F, 0F, p.getX(), p.getY(), p.getZ()));
        h.assertTrue((ArmsServer.watched(p) & dev.awaken.core.api.Watch.DODGE) != 0, "a dodge shows");
        done(h, p);
    }

    /** The dodge's first ticks evade a blow; the first of them are perfect and slow the attacker alone. */
    static void dodge(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        Mob z = put(h, EntityTypes.ZOMBIE, 1.5, 1.9, 60);
        z.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(6);
        ArmsServer.onDodge(p, new ArmsPayloads.Dodge(1, -1F, 0F, p.getX(), p.getY(), p.getZ()));
        ArmsState s = ArmsServer.state(p);
        h.assertTrue(s.dodgeAt == ArmsServer.now(p), "the dodge was accepted");
        float hp = p.getHealth();
        Strikes.deliver(z, Strikes.Kind.PERILOUS, () -> z.doHurtTarget(h.getLevel(), p));
        h.assertTrue(p.getHealth() == hp, "a blow on the dodge's first tick is evaded");
        h.assertTrue(ArmsServer.slowed(z), "a perfect dodge slows the attacker");
        Archetype.Dodge d = longsword().def().dodge();
        h.assertTrue(s.dodgeCharges == d.charges() - 1, "a charge spent");
        ArmsServer.onDodge(p, new ArmsPayloads.Dodge(2, 1F, 0F, p.getX(), p.getY(), p.getZ()));
        h.assertTrue(s.dodgeCharges == d.charges() - 1, "no second dodge while one is running");
        h.startSequence().thenIdle(d.evade() + 1).thenExecute(() -> {
            z.damageCooldownTime = 0;
            p.damageCooldownTime = 0;
            Strikes.deliver(z, Strikes.Kind.LIGHT, () -> z.doHurtTarget(h.getLevel(), p));
            h.assertTrue(p.getHealth() < hp, "after the evade ticks a blow lands");
            // a dodge far from where the server saw the feet is refused
            int before = s.dodgeCharges;
            ArmsServer.onDodge(p, new ArmsPayloads.Dodge(3, 1F, 0F, p.getX() + 5, p.getY(), p.getZ()));
            h.assertTrue(s.dodgeCharges == before, "a dodge claimed from somewhere else is refused");
            done(h, p);
        });
    }

    /** A full stance breaks: the creature staggers, it can't break again at once, and a heavy on it is an Execution. */
    static void postureBreak(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        Mob z = put(h, EntityTypes.ZOMBIE, 1.5, 2.0, 400);
        Posture post = ArmsServer.posture(z);
        h.assertTrue(post.max == ArmsRules.POSTURE_NORMAL, "a plain zombie holds " + ArmsRules.POSTURE_NORMAL + ", holds " + post.max);
        ArmsServer.addPosture(z, ArmsRules.POSTURE_NORMAL - 1, p);
        h.assertTrue(!Arms.broken(z), "one short of full: not broken");
        ArmsServer.addPosture(z, 1, p);
        h.assertTrue(Arms.broken(z) && z.hasEffect(MobEffects.SLOWNESS), "full: broken, and it staggers");
        h.assertTrue(post.value == 0, "a broken stance starts again from nothing");
        // a heavy on a broken creature is an Execution
        ArmsState s = ArmsServer.state(p);
        s.aimed = z.getId();
        Archetypes.Loaded a = longsword();
        ArmsServer.heavy(p, s, a, a.move(Archetype.Move.HEAVY), 10, ArmsServer.now(p), 5);
        h.assertTrue(s.move == Archetype.Move.EXECUTION, "a heavy on a broken creature is an Execution, was " + s.move);
        // it can't break again for a while
        post.brokenUntil = 0;
        ArmsServer.addPosture(z, ArmsRules.POSTURE_NORMAL, p);
        h.assertTrue(!Arms.broken(z), "no second Break inside the cooldown");
        // idle stances drain
        Posture q = new Posture();
        q.max = 20;
        q.value = 10;
        q.lastHitAt = 0;
        q.settle(ArmsRules.POSTURE_IDLE_TICKS + 20, false);
        h.assertTrue(Math.abs(q.value - (10 - 20 * ArmsRules.POSTURE_REGEN)) < 1e-4, "a stance left alone drains after 2 s");
        q.settle(ArmsRules.POSTURE_IDLE_TICKS + 20, false);
        h.assertTrue(Math.abs(q.value - (10 - 20 * ArmsRules.POSTURE_REGEN)) < 1e-4, "and never drains twice for the same time");
        done(h, p);
    }

    /** Off: vanilla melee everywhere, the Arms stage stands aside. */
    static void killSwitch(GameTestHelper h) {
        ServerPlayer p = fighter(h, 1.5, 0.5, 0F);
        LivingEntity pig = put(h, EntityTypes.PIG, 1.5, 2.3, 200);
        ArmsConfig.enabledOverride = false;
        try {
            h.assertTrue(!Arms.fights(p), "off: Arms runs no one's melee");
            p.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(1024);
            p.attack(pig);
            h.assertTrue(Math.abs(200 - pig.getHealth() - 7F) < 0.05, "off: vanilla's attack deals the sword's 7, dealt " + (200 - pig.getHealth()));
            p.startUsingItem(InteractionHand.MAIN_HAND);
            h.assertTrue(!p.isUsingItem(), "off: a sword raises no guard, as in vanilla");
        } finally {
            ArmsConfig.enabledOverride = null;
        }
        h.assertTrue(Arms.fights(p), "on again");
        p.startUsingItem(InteractionHand.MAIN_HAND);
        h.assertTrue(p.isUsingItem() && p.isBlocking(), "on: the sword's guard rises");
        p.stopUsingItem();
        done(h, p);
    }
}
