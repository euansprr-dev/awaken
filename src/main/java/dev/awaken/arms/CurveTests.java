package dev.awaken.arms;

import dev.awaken.core.test.AwakenTests;
import dev.awaken.core.api.CoreApi;
import dev.awaken.core.api.CreatureTag;
import dev.awaken.core.api.CurveSaved;
import dev.awaken.core.api.GearCurve;
import dev.awaken.core.api.GearLive;
import dev.awaken.core.api.MobHooks;
import dev.awaken.core.api.MobRole;
import dev.awaken.gear.GearItems;
import dev.awaken.gear.HunterTier;
import dev.awaken.gear.Piece;
import dev.awaken.hearth.Upgrades;
import dev.awaken.powers.PowerMath;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.Optional;

/**
 * The gear curve (SPEC §74): a rank is a big step and nothing else is worth one, monsters, powers and allies moved with it so
 * a fight on your own level is the one it was, old items and old monsters come across, and what each rank does.
 */
final class CurveTests {
    private CurveTests() {}

    /** The ranks' own levels, and the Longsword's blow before the curve. */
    private static final int[] LEVELS = {5, 17, 35, 57, 85, 118};
    private static final double[] BEFORE = {6.5, 7.5, 8.5, 9.5, 10.5, 11.5};

    static void register() {
        AwakenTests.register("curve_ladder", 20, CurveTests::ladder);
        AwakenTests.register("curve_no_shortcut", 20, CurveTests::noShortcut);
        AwakenTests.register("curve_on_level", 40, CurveTests::onLevel);
        AwakenTests.register("curve_powers", 20, CurveTests::powers);
        AwakenTests.register("curve_convert", 20, CurveTests::convert);
        AwakenTests.register("curve_saved_monsters", 20, CurveTests::savedMonsters);
        AwakenTests.register("curve_finisher", 20, CurveTests::finisher);
        AwakenTests.register("curve_gift_throw", 60, CurveTests::throwing);
        AwakenTests.register("curve_gift_reach", 60, CurveTests::reach);
        AwakenTests.register("curve_gift_hanging", 60, CurveTests::hanging);
        AwakenTests.register("curve_gift_follow", 60, CurveTests::follow);
        AwakenTests.register("curve_gift_judgement", 60, CurveTests::judgement);
    }

    private static ItemStack weapon(int rank, String style) {
        return new ItemStack(ArmsItems.item(ArmsArmoury.PREFIX[rank] + "_" + style));
    }

    /** Every style, every rank 33 to 47% over the last (its blow is to a quarter point), and Wildhide where stone stands. */
    private static void ladder(GameTestHelper h) {
        for (Archetypes.Loaded style : Archetypes.all()) {
            for (int r = 1; r < 6; r++) {
                if (ArmsItems.item(ArmsArmoury.PREFIX[r] + "_" + style.id()) == null || ArmsItems.item(ArmsArmoury.PREFIX[r - 1] + "_" + style.id()) == null) continue;
                double step = GearLive.hit(weapon(r, style.id())) / GearLive.hit(weapon(r - 1, style.id()));
                h.assertTrue(step > 1.33 && step < 1.47, style.id() + " " + ArmsArmoury.TIERS[r] + " is " + step + " times the rank under it");
            }
        }
        h.assertTrue(GearLive.hit(weapon(0, "longsword")) == 5 && GearLive.hit(weapon(5, "longsword")) == 27, "the Longsword runs from a stone sword's blow to 27");
        h.assertTrue(GearLive.rank(new ItemStack(net.minecraft.world.item.Items.STONE_SWORD)) == 0 && GearLive.rank(new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD)) == 1,
                "a vanilla sword stands by its blow: stone E, diamond D");
        h.assertTrue(GearLive.hit(new ItemStack(net.minecraft.world.item.Items.DIAMOND_AXE)) == 8, "a vanilla axe is one over its metal's sword");
        h.succeed();
    }

    /** A Lord-forged weapon at Temper VI, the best a rank can be, is still under the next rank's plain one; armour the same. */
    private static void noShortcut(GameTestHelper h) {
        for (int r = 0; r < 5; r++) {
            double best = ArmsNumbers.lordForged(GearCurve.hit(r)) * (1 + 6 * GearCurve.TEMPER_WEAPON);
            h.assertTrue(best < GearCurve.hit(r + 1), "rank " + r + " at its best " + best + " against the next rank's " + GearCurve.hit(r + 1));
        }
        ItemStack[] suit = new ItemStack[4];
        double soft = 0;
        for (int i = 0; i < 4; i++) {
            suit[i] = GearItems.stack(HunterTier.B, Piece.ARMOUR[i]);
            Upgrades.applyTemper(suit[i], 6);
            soft += GearLive.softens(suit[i]);
        }
        h.assertTrue(Math.abs(soft - 0.18) < 1e-6, "a whole suit at VI takes 18% off a blow, got " + soft);
        h.assertTrue((1 - soft) > 20.0 / (20 + 4 * GearCurve.pieceHealth(4)) * 0.9, "which is less than a rank's armour is worth in health");
        h.succeed();
    }

    /** The same monster at a rank's level, hit by that rank's sword, loses the share it lost before (within 5%). */
    private static void onLevel(GameTestHelper h) {
        for (int r = 0; r < 6; r++) {
            int lv = LEVELS[r];
            double str = 1 + 0.025 * 0.42 * 3 * (lv - 1);
            double now = share(h, lv, GearCurve.hit(r) * str, true), was = share(h, lv, BEFORE[r] * str, false);
            h.assertTrue(Math.abs(now / was - 1) < 0.06, "level " + lv + ": a blow takes " + now + " of it, took " + was);
        }
        h.succeed();
    }

    private static double share(GameTestHelper h, int lv, double blow, boolean on) {
        try {
            GearCurve.force(on);
            Zombie z = EntityTypes.ZOMBIE.create(h.getLevel(), EntitySpawnReason.COMMAND);
            MobHooks.scale(z, lv, new MobRole(MobRole.Role.NONE, lv, "", Optional.empty(), ""));
            z.getAttribute(Attributes.MAX_HEALTH).addOrReplacePermanentModifier(new AttributeModifier(dev.awaken.Awaken.id("test_big"), 9, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            z.setHealth(z.getMaxHealth());
            float before = z.getHealth();
            z.hurtServer(h.getLevel(), h.getLevel().damageSources().generic(), 0.001F);
            z.damageCooldownTime = 0;
            z.setHealth(before);
            z.hurtServer(h.getLevel(), h.getLevel().damageSources().cactus(), (float) blow);
            double lost = (before - z.getHealth()) / before; // of the bar: past vanilla's 1024 the blow is already divided by the bulk
            z.discard();
            return lost;
        } finally {
            GearCurve.force(null);
        }
    }

    /** A power with its rank's Focus takes the share of a monster it took; what a caster sends to fight stands as many blows. */
    private static void powers(GameTestHelper h) {
        for (int r = 0; r < 6; r++) {
            int lv = LEVELS[r];
            double now = PowerMath.levelScale(lv) * (1 + GearCurve.focus(r, 0)) / GearCurve.health(lv), ally = PowerMath.allyScale(lv) / GearCurve.damage(lv);
            double was, allyWas;
            try {
                GearCurve.force(false);
                was = PowerMath.levelScale(lv) * (1 + GearCurve.focus(r, 0)) / GearCurve.health(lv);
                allyWas = PowerMath.allyScale(lv) / GearCurve.damage(lv);
            } finally {
                GearCurve.force(null);
            }
            h.assertTrue(Math.abs(now / was - 1) < 0.05, "powers at level " + lv + ": " + now + " against " + was);
            h.assertTrue(Math.abs(ally / allyWas - 1) < 0.01, "allies at level " + lv + ": " + ally + " against " + allyWas);
        }
        h.assertTrue(GearCurve.focus(5, 0) / GearCurve.focus(4, 0) > 1.2, "a Focus of the next rank is felt");
        h.succeed();
    }

    /** A weapon saved with the old Temper and Raise written onto it reads by the new numbers, loses nothing else, and reads the old ones with the setting off. */
    private static void convert(GameTestHelper h) {
        ItemStack plain = new ItemStack(ArmsItems.item("hive_regent_daggers")), old = plain.copy();
        old.set(DataComponents.CUSTOM_NAME, Component.literal("Ashfang"));
        String mark = Marks.all().getFirst().id();
        Marks.put(old, Marks.Instance.EMPTY.withMark(mark));
        Upgrades.applyTemper(old, 3);
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt(ArmsRaise.RAISED, 1);
        old.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        // as an item written before the curve carries them
        old.set(DataComponents.ATTRIBUTE_MODIFIERS, old.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
                .withModifierAdded(Attributes.ATTACK_DAMAGE, new AttributeModifier(GearLive.TEMPER, 3, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .withModifierAdded(Attributes.ATTACK_DAMAGE, new AttributeModifier(dev.awaken.Awaken.id("raise_1"), 1, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .withModifierAdded(Attributes.MOVEMENT_SPEED, new AttributeModifier(net.minecraft.resources.Identifier.fromNamespaceAndPath("othermod", "swift"), 0.01, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND));
        double own = GearLive.hit(old), want = own * 1.12;
        for (int twice = 0; twice < 2; twice++) {
            h.assertTrue(Math.abs(blow(old) - want) < 1e-5 && own > GearLive.hit(plain), "raised and at Temper III it hits " + want + ", got " + blow(old));
            h.assertTrue(GearLive.of(old).modifiers().stream().anyMatch(m -> m.modifier().id().getNamespace().equals("othermod")), "another mod's modifier stays");
            h.assertTrue(old.getHoverName().getString().equals("Ashfang") && Marks.of(old).marks().contains(mark) && Upgrades.temperOf(old) == 3 && ArmsRaise.raised(old) == 1, "its name, Mark, Temper and Raise stay");
            GearLive.clean(old);
        }
        try {
            GearCurve.force(false);
            double was = ArmsItems.of(old.getItem()).was() + 1 + 1 + 3;
            h.assertTrue(Math.abs(blow(old) - was) < 1e-5, "with the setting off it hits as it did: " + was + ", got " + blow(old));
        } finally {
            GearCurve.force(null);
        }
        h.succeed();
    }

    /** The whole blow as the game's own event gives it, the player's 1 counted. */
    private static double blow(ItemStack stack) {
        double[] sum = {1};
        stack.forEachModifier(net.minecraft.world.entity.EquipmentSlot.MAINHAND, (a, m) -> {
            if (a.equals(Attributes.ATTACK_DAMAGE)) sum[0] += m.amount();
        });
        return sum[0];
    }

    /** A monster scaled before the curve is moved as it loads, once, its share of health kept; and back with the setting off. */
    private static void savedMonsters(GameTestHelper h) {
        try {
            Zombie z = EntityTypes.ZOMBIE.create(h.getLevel(), EntitySpawnReason.COMMAND);
            GearCurve.force(false);
            MobHooks.scale(z, 57, new MobRole(MobRole.Role.ELITE, 57, "", Optional.empty(), ""));
            float was = z.getMaxHealth();
            double hit = z.getAttributeValue(Attributes.ATTACK_DAMAGE);
            z.setHealth(was * 0.5F);
            GearCurve.force(true);
            CurveSaved.move(z);
            float now = z.getMaxHealth();
            h.assertTrue(Math.abs(now / was - 14 / 9.5) < 0.01 && Math.abs(z.getHealth() / now - 0.5) < 0.01, "moved with its half kept: " + was + " to " + now + ", at " + z.getHealth());
            CurveSaved.move(z);
            h.assertTrue(z.getMaxHealth() == now && z.getAttributeValue(Attributes.ATTACK_DAMAGE) > hit, "once");
            GearCurve.force(false);
            CurveSaved.move(z);
            h.assertTrue(Math.abs(z.getMaxHealth() - was) < 0.05, "and back: " + z.getMaxHealth() + " against " + was);
            z.discard();
        } finally {
            GearCurve.force(null);
        }
        h.succeed();
    }

    private static void finisher(GameTestHelper h) {
        h.assertTrue(GearCurve.finisher(1, 1) == 1F && GearCurve.finisher(2, 1) == 1.3F && GearCurve.finisher(5, 1) == 1.6F && GearCurve.finisher(0, 1) == 0.85F
                && GearCurve.finisher(0, 4) == 0.7F, "a finisher by the weapon's rank against the boss's");
        ItemStack e = weapon(0, "longsword");
        Upgrades.applyTemper(e, 6);
        h.assertTrue(GearLive.rank(e) == 0 && GearCurve.rankAt(17) == 1 && GearCurve.rankAt(150) == 5, "Temper never moves a weapon's rank");
        h.assertTrue(GearCurve.bossRank(10) == 0 && GearCurve.bossRank(17) == 1 && GearCurve.bossRank(100) == 4 && GearCurve.bossRank(135) == 5, "a Proving counts as the rank it takes you out of");
        h.succeed();
    }

    // ---- what each rank does (SPEC §74.7) -------------------------------------------------------------------------------

    /** A fighter facing +z with a longsword of this rank, its blow given by hand (a mock player's item never applies). */
    private static ServerPlayer fighter(GameTestHelper h, int rank) {
        ServerPlayer p = ArmsTests.fighter(h, 1.5, 0.5, 0F);
        p.setItemInHand(InteractionHand.MAIN_HAND, weapon(rank, "longsword"));
        p.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(10);
        return p;
    }

    /** The chain's last blow, and what it leaves, for {@code after} ticks. */
    private static void lastBlow(ServerPlayer p) {
        ArmsState s = ArmsServer.state(p);
        Archetypes.Loaded style = Arms.styleOf(p.getMainHandItem());
        ArmsServer.begin(p, s, style, Archetype.Move.STRIKE_3, 2, 0, ArmsServer.now(p), 1);
        ArmsTests.runActive(p);
        RankGifts.swung(p, s, style.move(Archetype.Move.STRIKE_3));
    }

    private static LivingEntity zombie(GameTestHelper h, double x, double z, float health) {
        return ArmsTests.put(h, EntityTypes.ZOMBIE, x, z, health);
    }

    private static void throwing(GameTestHelper h) {
        ServerPlayer e = fighter(h, 0);
        LivingEntity first = zombie(h, 1.5, 2.4, 100);
        lastBlow(e);
        h.assertTrue(first.getDeltaMovement().horizontalDistance() < 0.8, "an E weapon only knocks it back: " + first.getDeltaMovement());
        first.discard();
        ArmsServer.clear(e);
        h.getLevel().getServer().getPlayerList().remove(e);

        ServerPlayer p = fighter(h, 1);
        LivingEntity thrown = zombie(h, 1.5, 2.4, 100), far = zombie(h, 1.5, 5.6, 100);
        lastBlow(p);
        h.assertTrue(thrown.getDeltaMovement().z > 0.8 && far.getHealth() == 100, "a D one throws it: " + thrown.getDeltaMovement());
        thrown.setPos(far.getX(), far.getY(), far.getZ() - 0.5); // a still body never flies on its own: put it where it goes
        RankGifts.tick();
        float lost = 100 - far.getHealth();
        float blow = 10 * Arms.styleOf(p.getMainHandItem()).move(Archetype.Move.STRIKE_3).motion();
        h.assertTrue(Math.abs(lost - blow * RankGifts.THROW_SHARE) < blow * 0.05, "what it hits takes a quarter of the blow: " + lost + " of " + blow);
        RankGifts.tick();
        h.assertTrue(100 - far.getHealth() == lost, "once");
        // an elite is only shaken
        LivingEntity elite = zombie(h, 1.5, 2.4, 100);
        thrown.discard();
        elite.setData(CoreApi.CREATURE_TAG.get(), new CreatureTag(17, CreatureTag.Kind.MONSTER, true, ""));
        ArmsServer.clear(p);
        lastBlow(p);
        h.assertTrue(elite.getDeltaMovement().horizontalDistance() < 0.8, "an elite isn't thrown: " + elite.getDeltaMovement());
        RankGifts.clear();
        ArmsTests.done(h, p);
    }

    private static void reach(GameTestHelper h) {
        ServerPlayer p = fighter(h, 2);
        LivingEntity near = zombie(h, 1.5, 2.4, 100), past = zombie(h, 1.5, 5.4, 100), aside = zombie(h, 4.8, 5.4, 100);
        near.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1); // it stays, so only the cut reaches past it
        lastBlow(p);
        float struck = 100 - near.getHealth();
        for (int i = 0; i < 6; i++) RankGifts.tick();
        h.assertTrue(100 - near.getHealth() == struck, "what the blade struck isn't cut again");
        h.assertTrue(Math.abs(100 - past.getHealth() - struck * RankGifts.CUT_SHARE) < struck * 0.05, "past the blade it takes 40%: " + (100 - past.getHealth()) + " of " + struck);
        h.assertTrue(aside.getHealth() == 100, "nothing off its line");
        LivingEntity late = zombie(h, 1.5, 4.6, 100);
        RankGifts.tick();
        h.assertTrue(late.getHealth() == 100, "and a C weapon's cut is gone once it has run");
        RankGifts.clear();
        ArmsTests.done(h, p);
    }

    private static void hanging(GameTestHelper h) {
        ServerPlayer p = fighter(h, 3);
        lastBlow(p);
        for (int i = 0; i < 8; i++) RankGifts.tick();
        LivingEntity[] in = new LivingEntity[4];
        int cut = 0;
        for (int i = 0; i < 4; i++) {
            in[i] = zombie(h, 1.5, 4.6, 100);
            RankGifts.tick();
            if (in[i].getHealth() < 100) cut++;
        }
        h.assertTrue(cut == RankGifts.CUT_BODIES && in[3].getHealth() == 100, "the first three to walk in are cut, got " + cut);
        ArmsServer.clear(p);
        for (LivingEntity z : in) z.discard();
        lastBlow(p);
        for (int i = 0; i < RankGifts.CUT_TICKS + 2; i++) RankGifts.tick();
        LivingEntity late = zombie(h, 1.5, 4.6, 100);
        RankGifts.tick();
        h.assertTrue(late.getHealth() == 100, "and it's gone after a second and a half");
        RankGifts.clear();
        ArmsTests.done(h, p);
    }

    private static void follow(GameTestHelper h) {
        ServerPlayer p = fighter(h, 4);
        LivingEntity weak = zombie(h, 1.5, 2.4, 2), next = zombie(h, 1.5, 5.0, 100), far = zombie(h, 5.5, 5.5, 100);
        ArmsState s = ArmsServer.state(p);
        Archetypes.Loaded style = Arms.styleOf(p.getMainHandItem());
        ArmsServer.begin(p, s, style, Archetype.Move.STRIKE_1, 0, 0, ArmsServer.now(p), 1);
        ArmsTests.runActive(p);
        float blow = 10 * style.move(Archetype.Move.STRIKE_1).motion();
        h.assertTrue(weak.isDeadOrDying() && Math.abs(100 - next.getHealth() - (blow - 2)) < 0.3, "what was left over goes into the nearest: " + (100 - next.getHealth()) + " of " + blow);
        h.assertTrue(far.getHealth() == 100, "into one, once");
        RankGifts.clear();
        ArmsTests.done(h, p);
    }

    private static void judgement(GameTestHelper h) {
        ServerPlayer p = fighter(h, 5);
        LivingEntity low = zombie(h, 1.5, 2.4, 140);
        low.setData(CoreApi.CREATURE_TAG.get(), new CreatureTag(85, CreatureTag.Kind.MONSTER, false, ""));
        lastBlow(p);
        h.assertTrue(low.isDeadOrDying(), "an ordinary monster of a lower rank ends: " + low.getHealth());
        for (boolean elite : new boolean[]{false, true}) {
            ArmsServer.clear(p);
            RankGifts.clear();
            LivingEntity t = zombie(h, 1.5, 2.4, 140);
            t.setData(CoreApi.CREATURE_TAG.get(), new CreatureTag(elite ? 85 : 118, CreatureTag.Kind.MONSTER, elite, ""));
            lastBlow(p);
            h.assertTrue(t.isAlive() && t.getHealth() > 100, elite ? "an elite only takes the blow" : "one of its own rank only takes the blow");
            t.discard();
        }
        RankGifts.clear();
        ArmsTests.done(h, p);
    }
}
