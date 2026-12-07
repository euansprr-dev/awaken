package dev.awaken.core.api;

import dev.awaken.Awaken;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Creatures saved before the gear curve (SPEC §74.3). A level's health and damage are permanent modifiers, so a creature in
 * a chunk from last week carries last week's numbers; it is moved to this world's as it loads, its share of health kept, and
 * moved back if the setting is turned off. Only on joining the level, so a fight under way never changes.
 */
public final class CurveSaved {
    private CurveSaved() {}

    /** Persistent-data key: the curve a creature was scaled on; absent, the one before. */
    private static final String KEY = "awaken_curve";
    private static final int NOW = 1;

    private record Kept(Holder<Attribute> attribute, Identifier id, boolean health) {}

    private static final Kept[] KEPT = {
            new Kept(Attributes.MAX_HEALTH, Awaken.id("mobs_level_health"), true), new Kept(Attributes.ATTACK_DAMAGE, Awaken.id("mobs_level_damage"), false),
            new Kept(Attributes.MAX_HEALTH, Awaken.id("living_level_health"), true), new Kept(Attributes.ATTACK_DAMAGE, Awaken.id("living_level_damage"), false),
            new Kept(Attributes.MAX_HEALTH, Awaken.id("level_health"), true), new Kept(Attributes.ATTACK_DAMAGE, Awaken.id("level_damage"), false)};

    /** Whoever scales a creature to a level says so here. */
    public static void mark(LivingEntity e) {
        if (GearCurve.on()) e.getPersistentData().putInt(KEY, NOW);
        else e.getPersistentData().remove(KEY);
    }

    public static void onJoin(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof LivingEntity living && !(living instanceof Player)) move(living);
    }

    /** Brings a creature scaled on the other curve to this one; nothing for one already on it. */
    public static void move(LivingEntity e) {
        boolean on = GearCurve.on(), was = e.getPersistentData().getIntOr(KEY, 0) == NOW;
        if (on == was) return;
        int level = Bodies.level(e);
        if (level <= 0) return;
        double health = GearCurve.step(level, on) / GearCurve.step(level, was);
        MobRole.Role role = MobRole.of(e).role();
        double damage = GearCurve.damageStep(level, role, on) / GearCurve.damageStep(level, role, was);
        float share = e.getHealth() / Math.max(1F, e.getMaxHealth());
        boolean moved = false;
        for (Kept k : KEPT) {
            AttributeInstance a = e.getAttribute(k.attribute);
            AttributeModifier m = a == null ? null : a.getModifier(k.id);
            if (m == null) continue;
            a.addOrReplacePermanentModifier(new AttributeModifier(k.id, (1 + m.amount()) * (k.health ? health : damage) - 1, m.operation()));
            moved = true;
        }
        if (!moved) return;
        mark(e);
        if (e.isAlive()) e.setHealth(Math.max(0.5F, e.getMaxHealth() * share));
    }
}
