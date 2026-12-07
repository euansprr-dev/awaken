package dev.awaken.core.api;

import dev.awaken.Awaken;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.Equippable;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Gear's numbers, worked out when they're asked for (SPEC §74.2): from what the item is, how far it was tempered and how
 * often raised, by the gear curve as it stands. Nothing finished is written on a stack, so every piece ever made (worn, in a
 * chest, on a stand) has today's numbers, and the setting {@code gearCurve} off gives the old ones back. Both sides read
 * the same: {@link #of} for anyone showing a piece, the attribute event for what it does in the hand.
 */
public final class GearLive {
    private GearLive() {}

    /**
     * What one of our items is worth: a weapon's attack damage over the player's 1 (0 for what isn't one), its rank, and
     * whether it's armour. Implemented by the item's class.
     */
    public interface Ranked {
        /** Its rank as it stands, 0 (E) to 5 (S), raises counted. */
        int rank(ItemStack stack);

        /** Its attack damage over the player's 1 as the curve stands, no Temper; below 0 to keep the item's own number. */
        default double damage(ItemStack stack) {
            return -1;
        }
    }

    /** Temper's own modifiers, and the ones a Raise used to write ({@code raise_1}, {@code raise_2}): never kept on a stack. */
    public static final Identifier TEMPER = Awaken.id("temper");
    private static final String RAISE = "raise_";
    private static final String HEALTH = "armour_health.";

    /** What Temper gave before the curve: damage to a weapon, armour and toughness to a piece, a level. */
    public static final double TEMPER_DAMAGE_BEFORE = 1.0, TEMPER_ARMOUR_BEFORE = 0.5, TEMPER_TOUGHNESS_BEFORE = 0.25;

    /** A vanilla axe's blow as its tooltip says it: one over the same metal's sword (it stood two metals above it). */
    private static final Map<Item, Integer> AXES = Map.of(Items.WOODEN_AXE, 5, Items.GOLDEN_AXE, 5, Items.STONE_AXE, 6, Items.COPPER_AXE, 6,
            Items.IRON_AXE, 7, Items.DIAMOND_AXE, 8, Items.NETHERITE_AXE, 9);

    private static @Nullable DataComponentType<Integer> temperType;

    /** The Forge's Temper on a stack, read by its id: the component is the hearth's. */
    @SuppressWarnings("unchecked")
    public static int temper(ItemStack stack) {
        if (temperType == null) temperType = (DataComponentType<Integer>) BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(TEMPER);
        Integer v = temperType == null ? null : stack.get(temperType);
        return v == null ? 0 : v;
    }

    public static @Nullable EquipmentSlot armourSlot(ItemStack stack) {
        Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? eq.slot() : null;
    }

    /** A piece's numbers as they stand, before wear halves them (SPEC §68.1): what a screen shows. */
    public static ItemAttributeModifiers of(ItemStack stack) {
        ItemAttributeModifiers own = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        List<ItemAttributeModifiers.Entry> set = changes(stack, own.modifiers());
        if (set == null) return own;
        List<ItemAttributeModifiers.Entry> out = new ArrayList<>(own.modifiers().size() + set.size());
        for (ItemAttributeModifiers.Entry e : own.modifiers()) {
            if (stale(e)) continue;
            ItemAttributeModifiers.Entry put = e;
            for (ItemAttributeModifiers.Entry s : set) if (s.matches(e.attribute(), e.modifier().id())) put = s;
            out.add(put);
        }
        for (ItemAttributeModifiers.Entry s : set) if (!out.contains(s)) out.add(s);
        return new ItemAttributeModifiers(List.copyOf(out));
    }

    /** Before wear is reckoned: the stack's own list, corrected to what it is worth now. */
    public static void onAttributes(ItemAttributeModifierEvent e) {
        List<ItemAttributeModifiers.Entry> set = changes(e.getItemStack(), e.getDefaultModifiers().modifiers());
        if (set == null) return;
        for (ItemAttributeModifiers.Entry m : e.getDefaultModifiers().modifiers()) {
            if (stale(m)) {
                e.removeIf(GearLive::stale);
                break;
            }
        }
        for (ItemAttributeModifiers.Entry s : set) e.replaceModifier(s.attribute(), s.modifier(), s.slot());
    }

    private static boolean stale(ItemAttributeModifiers.Entry e) {
        Identifier id = e.modifier().id();
        return id.equals(TEMPER) || id.getNamespace().equals(Awaken.MODID) && id.getPath().startsWith(RAISE);
    }

    /** What to put on the list (over the same modifier where it stands), or null when the stack's own list is right as it is. */
    private static @Nullable List<ItemAttributeModifiers.Entry> changes(ItemStack stack, List<ItemAttributeModifiers.Entry> own) {
        if (stack.isEmpty()) return null;
        Item item = stack.getItem();
        Ranked ranked = item instanceof Ranked r ? r : null;
        Integer axe = ranked == null ? AXES.get(item) : null;
        int temper = temper(stack);
        if (ranked == null && temper == 0 && (axe == null || !GearCurve.on())) return null;
        // a list emptied on purpose is a look and no strength (a creature's weapon, a pattern's): it stays so
        if (own.isEmpty() && ranked != null) return null;

        EquipmentSlot armour = armourSlot(stack);
        List<ItemAttributeModifiers.Entry> out = new ArrayList<>(3);
        if (armour != null) {
            EquipmentSlotGroup at = EquipmentSlotGroup.bySlot(armour);
            double health = ranked == null ? 0 : GearCurve.pieceHealth(ranked.rank(stack));
            // each slot its own id: the same id on two worn pieces would leave only one of them counting
            if (health > 0) add(out, Attributes.MAX_HEALTH, Awaken.id(HEALTH + armour.getName()), health, at);
            if (temper > 0 && !GearCurve.on()) {
                add(out, Attributes.ARMOR, TEMPER, TEMPER_ARMOUR_BEFORE * temper, at);
                add(out, Attributes.ARMOR_TOUGHNESS, TEMPER, TEMPER_TOUGHNESS_BEFORE * temper, at);
            }
            return out;
        }
        double damage = axe != null && GearCurve.on() ? axe - 1 : ranked == null ? -1 : ranked.damage(stack);
        if (damage >= 0) add(out, Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID, damage, EquipmentSlotGroup.MAINHAND);
        else for (ItemAttributeModifiers.Entry e : own) if (e.matches(Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID)) damage = e.modifier().amount();
        if (temper > 0) {
            add(out, Attributes.ATTACK_DAMAGE, TEMPER, GearCurve.on() ? (1 + Math.max(0, damage)) * GearCurve.TEMPER_WEAPON * temper
                    : TEMPER_DAMAGE_BEFORE * temper, EquipmentSlotGroup.MAINHAND);
        }
        return out;
    }

    private static void add(List<ItemAttributeModifiers.Entry> out, Holder<Attribute> attribute, Identifier id, double amount, EquipmentSlotGroup at) {
        out.add(new ItemAttributeModifiers.Entry(attribute, new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE), at));
    }

    /** Takes off a stack's own list what earlier builds wrote there (Temper, a Raise); another mod's modifiers stay. */
    public static void clean(ItemStack stack) {
        ItemAttributeModifiers own = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (own == null || own.modifiers().stream().noneMatch(GearLive::stale)) return;
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, new ItemAttributeModifiers(own.modifiers().stream().filter(e -> !stale(e)).toList()));
    }

    /** A weapon's blow as its tooltip says it, the player's 1 counted and its Temper not. */
    public static double hit(ItemStack stack) {
        double hit = 1;
        for (ItemAttributeModifiers.Entry e : of(stack).modifiers()) {
            if (e.matches(Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID)) hit += e.modifier().amount();
        }
        return hit;
    }

    /** A weapon's rank, 0 (E) to 5 (S): ours by what it is, anything else by how hard it hits (stone E, diamond D). */
    public static int rank(ItemStack stack) {
        return stack.getItem() instanceof Ranked r ? r.rank(stack) : GearCurve.rankOf(hit(stack));
    }

    /** The share of a blow this piece's Temper takes off it; a worn-out piece gives half. */
    public static double softens(ItemStack piece) {
        if (!GearCurve.on()) return 0;
        int t = temper(piece);
        return t == 0 ? 0 : GearCurve.TEMPER_ARMOUR * t * (Lasting.wornOut(piece) ? Lasting.WORN_OUT_SHARE : 1);
    }

    /** The same for everything worn. */
    public static double softens(LivingEntity who) {
        return softens(who.getItemBySlot(EquipmentSlot.HEAD)) + softens(who.getItemBySlot(EquipmentSlot.CHEST))
                + softens(who.getItemBySlot(EquipmentSlot.LEGS)) + softens(who.getItemBySlot(EquipmentSlot.FEET));
    }

    /** The health worn armour adds by its rank (the curve's, not a set's own bonus). */
    public static double wornHealth(LivingEntity who) {
        var a = who.getAttribute(Attributes.MAX_HEALTH);
        if (a == null) return 0;
        double sum = 0;
        for (AttributeModifier m : a.getModifiers()) {
            if (m.id().getNamespace().equals(Awaken.MODID) && m.id().getPath().startsWith(HEALTH)) sum += m.amount();
        }
        return sum;
    }

    // ---- copies of a player (a mirror's shade, the Descent's shadow) -----------------------------------------------------

    /** How much harder this weapon hits than it did: 1 for a vanilla one. */
    private static double weaponStep(ItemStack stack) {
        return stack.getItem() instanceof Ranked r && r.damage(stack) > 0 ? GearCurve.rankStep(r.rank(stack)) : 1.0;
    }

    /** The health a copy of this player has: theirs without their armour's, moved as their own weapon was, so it falls in as many blows as it did. */
    public static double copyHealth(LivingEntity who) {
        return (who.getMaxHealth() - wornHealth(who)) * weaponStep(who.getMainHandItem());
    }

    /**
     * The base damage of a copy that also holds the player's weapon (which adds its own): {@code share} of the player's blow
     * and the weapon's, as it was before the curve, moved by what a monster of this level is.
     */
    public static double copyDamage(LivingEntity who, double share, int level) {
        ItemStack held = who.getMainHandItem();
        double weapon = hit(held) - 1;
        double whole = (who.getAttributeValue(Attributes.ATTACK_DAMAGE) * share + weapon) / weaponStep(held) * GearCurve.damageStep(level);
        return Math.max(1, whole - weapon);
    }
}
