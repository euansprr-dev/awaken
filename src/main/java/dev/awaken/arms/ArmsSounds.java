package dev.awaken.arms;

import dev.awaken.Awaken;
import dev.awaken.core.api.BodyMaterial;
import dev.awaken.core.api.Strikes;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/**
 * Arms' sounds (SPEC §25): the kit rendered by tools/art/specs/audio_arms.py, its sounds.json in src/main/merge/arms.
 * Which sound a blow makes is chosen here for both sides, so the fighter's own prediction and everyone else's world
 * hear the same thing.
 */
public final class ArmsSounds {
    private ArmsSounds() {}

    static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, Awaken.MODID);

    public static final DeferredHolder<SoundEvent, SoundEvent> SWISH_LIGHT = sound("swish_light");
    public static final DeferredHolder<SoundEvent, SoundEvent> SWISH_HEAVY = sound("swish_heavy");
    public static final DeferredHolder<SoundEvent, SoundEvent> SWISH_THRUST = sound("swish_thrust");
    // Swing Studio's: a blow that lands within a tick of its press, and the katana's own cut (SPEC §25 "Swing Studio")
    public static final DeferredHolder<SoundEvent, SoundEvent> SWISH_QUICK = sound("swish_quick");
    public static final DeferredHolder<SoundEvent, SoundEvent> SWISH_KATANA = sound("swish_katana");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_FLESH = sound("hit_flesh");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_FLESH_HEAVY = sound("hit_flesh_heavy");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_ARMOR = sound("hit_armor");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_BONE = sound("hit_bone");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_WOOD = sound("hit_wood");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_STONE = sound("hit_stone");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_SPIRIT = sound("hit_spirit");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_SLIME = sound("hit_slime");
    public static final DeferredHolder<SoundEvent, SoundEvent> DEFLECT = sound("deflect");
    /** The guard coming up, so you know it's raised before anything meets it. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GUARD_RAISE = sound("guard_raise");
    /** A shot deflected off the guard: a lighter, brighter ring than a blade's, and its ricochet whining away. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GLANCE = sound("glance");
    /** A shot blocked on the guard: the block's own sound, lighter (a smaller thing struck the steel). */
    public static final float SHOT_BLOCK_VOLUME = 0.8F, SHOT_BLOCK_PITCH = 1.2F;
    /** The thud under a block: nearly all of it is below 300 Hz, so small speakers lose it. */
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK = sound("block");
    /** What you hear of a block on any speakers: Minecraft's shield being struck, and steel (SPEC §47.3). */
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_STRUCK = named("guard.struck"), BLOCK_STEEL = named("guard.steel");
    public static final DeferredHolder<SoundEvent, SoundEvent> GUARD_BREAK = sound("guard_break");
    public static final DeferredHolder<SoundEvent, SoundEvent> BREAK = sound("break");
    public static final DeferredHolder<SoundEvent, SoundEvent> EXECUTION = sound("execution");
    public static final DeferredHolder<SoundEvent, SoundEvent> ART = sound("art");
    public static final DeferredHolder<SoundEvent, SoundEvent> PERFECT_DODGE = sound("perfect_dodge");
    public static final DeferredHolder<SoundEvent, SoundEvent> DODGE = sound("dodge");
    public static final DeferredHolder<SoundEvent, SoundEvent> CHARGE = sound("charge");
    public static final DeferredHolder<SoundEvent, SoundEvent> GLINT = sound("glint");
    public static final DeferredHolder<SoundEvent, SoundEvent> TELL_LIGHT = sound("tell_light");
    public static final DeferredHolder<SoundEvent, SoundEvent> TELL_HEAVY = sound("tell_heavy");
    public static final DeferredHolder<SoundEvent, SoundEvent> TELL_PERILOUS = sound("tell_perilous");
    public static final DeferredHolder<SoundEvent, SoundEvent> TELL_GRAB = sound("tell_grab");
    public static final DeferredHolder<SoundEvent, SoundEvent> HURT = sound("hurt");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEARTBEAT = sound("heartbeat");
    public static final DeferredHolder<SoundEvent, SoundEvent> HIT_BLUNT = sound("hit_blunt");
    /** A killing blow, over its impact; one more body in a sweep, a semitone higher each (SPEC §25 "Fight Feel"). */
    public static final DeferredHolder<SoundEvent, SoundEvent> KILL = sound("kill");
    public static final DeferredHolder<SoundEvent, SoundEvent> CLEAVE = sound("cleave");

    // Minecraft's own recordings, each named as an event in sounds.json so it follows the game's own variants (SPEC §25
    // "Weight in the Hand", stage 2; Euan 2026-11-09: built sounds read fake, his own game's recordings belong)
    static final DeferredHolder<SoundEvent, SoundEvent> STRONG = named("fight.strong"), CRIT = named("fight.crit"), KNOCK = named("fight.knock"),
            SWEEP = named("fight.sweep"), MACE = named("fight.mace"), MACE_HEAVY = named("fight.mace_heavy"), GOLEM = named("fight.golem"),
            BREEZE_HURT = named("fight.breeze_hurt"), BREEZE_DEFLECT = named("fight.breeze_deflect"), ANVIL = named("fight.anvil"),
            CROSSBOW_DRAW = named("fight.crossbow_draw"), CROSSBOW_LOCK = named("fight.crossbow_lock"), FLAP = named("fight.flap"),
            RASP = named("fight.rasp");
    /** What a weapon's rank does (RankGifts, SPEC §74.7), each from Minecraft's own recordings. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GIFT_THROW = named("gift.throw"), GIFT_THROWN = named("gift.thrown"), GIFT_REACH = named("gift.reach"),
            GIFT_CUT = named("gift.cut"), GIFT_FOLLOW = named("gift.follow"), GIFT_JUDGEMENT = named("gift.judgement");
    /** A blow that struck and did no harm (an invulnerable body): Minecraft's own weak attack. */
    public static final DeferredHolder<SoundEvent, SoundEvent> DULL = named("fight.dull");
    /** A blade glancing off stone or wood (the world's answer, stage 5): the block's own hit, as its own event so it can be levelled. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GLANCE_STONE = named("fight.stone"), GLANCE_WOOD = named("fight.wood");
    /** A weapon drawn, by its family (stage 4). */
    public static final DeferredHolder<SoundEvent, SoundEvent> DRAW_BLADE = named("fight.draw_blade"), DRAW_HAFT = named("fight.draw_haft"),
            DRAW_CHAIN = named("fight.draw_chain"), DRAW_GAUNTLETS = named("fight.draw_gauntlets"), DRAW_PRECURSOR = named("fight.draw_precursor");

    /** The clash's own recordings (SPEC §25 "The clash"): Minecraft's metal and what met the blade, each its own event. */
    static final DeferredHolder<SoundEvent, SoundEvent> TRIDENT_GROUND = named("fight.trident_ground"), MACE_GROUND = named("fight.mace_ground"),
            HEAVY_CORE = named("fight.heavy_core"), BONE = named("fight.bone"), BELL = named("fight.bell");

    /** One recording in a sound's mix: an event at its own level and pitch against the sound's. */
    public record Voice(java.util.function.Supplier<SoundEvent> sound, float volume, float pitch) {}

    /**
     * Off: every sound plays the 25 Oct kit's one event, as before the pass. Set by the fighter's own setting for what
     * they hear ({@code recordedSounds}); a server plays the mixes for those near either way.
     */
    public static volatile boolean recorded = true;

    private static volatile java.util.@Nullable Map<SoundEvent, Voice[]> mixes;

    /**
     * The mix a sound plays as (null: itself alone). Fourteen of the kit's sounds failed the audit: the hits on flesh and
     * armour, the blunt hit, the kill, the Execution and the hurt carry 80 to 98% of their energy below 300 Hz, which a
     * laptop's speakers don't play, and the parry, the glance, the charge, its glint, the cleave, the perfect dodge and the
     * spirit's hit hold the thin synthetic tone. Each is now Minecraft's own recordings, with the kit's low thump kept
     * quietly under the blows that had one. The levels are first values: the listening page
     * (tools/art/weapon_listen.py, its pick 1 for each row) is where they are judged.
     */
    public static Voice @Nullable [] mix(SoundEvent sound) {
        if (!recorded) return null;
        java.util.Map<SoundEvent, Voice[]> m = mixes;
        if (m == null) {
            m = new java.util.IdentityHashMap<>();
            m.put(HIT_FLESH.get(), new Voice[] {new Voice(STRONG, 1.0F, 1.0F), new Voice(HIT_FLESH, 0.45F, 1.0F)});
            m.put(HIT_FLESH_HEAVY.get(), new Voice[] {new Voice(CRIT, 1.0F, 0.85F), new Voice(KNOCK, 0.7F, 0.8F), new Voice(HIT_FLESH_HEAVY, 0.5F, 1.0F)});
            m.put(HIT_BLUNT.get(), new Voice[] {new Voice(MACE, 0.8F, 1.0F), new Voice(HIT_BLUNT, 0.5F, 1.0F)});
            m.put(HIT_ARMOR.get(), new Voice[] {new Voice(GOLEM, 0.9F, 1.2F), new Voice(STRONG, 0.6F, 1.0F)});
            m.put(HIT_SPIRIT.get(), new Voice[] {new Voice(BREEZE_HURT, 0.8F, 1.0F), new Voice(SWEEP, 0.6F, 1.2F)});
            m.put(HURT.get(), new Voice[] {new Voice(KNOCK, 0.9F, 0.8F), new Voice(HURT, 0.5F, 1.0F)});
            m.put(DEFLECT.get(), new Voice[] {new Voice(ANVIL, 0.45F, 1.6F), new Voice(BLOCK_STRUCK, 1.0F, 1.1F)});
            m.put(GLANCE.get(), new Voice[] {new Voice(BREEZE_DEFLECT, 0.9F, 1.0F)});
            m.put(CHARGE.get(), new Voice[] {new Voice(CROSSBOW_DRAW, 0.8F, 0.8F)});
            m.put(GLINT.get(), new Voice[] {new Voice(CROSSBOW_LOCK, 0.9F, 1.2F)});
            m.put(KILL.get(), new Voice[] {new Voice(CRIT, 1.0F, 0.8F), new Voice(KILL, 0.5F, 1.0F)});
            m.put(CLEAVE.get(), new Voice[] {new Voice(SWEEP, 1.0F, 1.0F)});
            m.put(EXECUTION.get(), new Voice[] {new Voice(MACE_HEAVY, 0.9F, 1.0F), new Voice(CRIT, 0.9F, 0.7F)});
            m.put(PERFECT_DODGE.get(), new Voice[] {new Voice(FLAP, 0.6F, 1.7F)});
            mixes = m;
        }
        return m.get(sound);
    }

    // ---- the clash (SPEC §25 "The clash"; Euan 2026-11-11 of today's parry: "a very small ding") ----------------------

    /** What met the blade in a clash: the boss's weapon when it holds one, else what its body is made of. */
    public enum Edge { STEEL, BELL, STONE, BONE, WOOD, SPIRIT, BEAST }

    /** Bodies that strike with a bell (the Ringer, the Bell Warden, the Toller): their clash rings. */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.entity.EntityType<?>> CLASH_BELL =
            net.minecraft.tags.TagKey.create(Registries.ENTITY_TYPE, Awaken.id("clash_bell"));

    /** What met the blade: a bell-armed body's bell, a held weapon's make, else the body's own material. Both sides. */
    public static Edge edge(@Nullable Entity by) {
        if (by == null) return Edge.STEEL;
        if (by.getType().builtInRegistryHolder().is(CLASH_BELL)) return Edge.BELL;
        if (by instanceof net.minecraft.world.entity.LivingEntity l) {
            net.minecraft.world.item.ItemStack held = l.getMainHandItem();
            if (!held.isEmpty() && (held.has(net.minecraft.core.component.DataComponents.WEAPON) || held.is(net.minecraft.tags.ItemTags.SWORDS)
                    || held.is(net.minecraft.tags.ItemTags.AXES))) {
                String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
                return path.startsWith("wooden_") ? Edge.WOOD : path.startsWith("stone_") ? Edge.STONE : Edge.STEEL;
            }
        }
        return switch (BodyMaterial.of(by)) {
            case ARMOR -> Edge.STEEL;
            case STONE -> Edge.STONE;
            case BONE -> Edge.BONE;
            case WOOD -> Edge.WOOD;
            case SPIRIT -> Edge.SPIRIT;
            case FLESH, SLIME -> Edge.BEAST;
        };
    }

    /** The highest pitch any layer of a clash plays at (Euan: the old parry was a small ding; his rule: no layer above 1.2). */
    public static final float CLASH_PITCH_MAX = 1.2F;

    private static volatile Voice[][] clashes;

    /**
     * A clash's recordings (null with the recorded sounds off: the first kit's parry alone): our steel meeting theirs by
     * size, lower and longer as it grows (an anvil landing, a trident or the mace on the ground, the shield's knock),
     * and what it met over it, lower as it grows. First picks; the listening page (tools/art/weapon_listen.py, rows
     * clash_*) is where Euan's ear replaces them.
     */
    public static Voice @Nullable [] clash(int size, Edge edge) {
        if (!recorded) return null;
        Voice[][] all = clashes;
        if (all == null) {
            all = new Voice[3 * Edge.values().length][];
            for (int z = 0; z < 3; z++) {
                Voice[] blade = switch (z) {
                    case ArmsRules.CLASH_LIGHT -> new Voice[] {new Voice(TRIDENT_GROUND, 1.0F, 1.0F), new Voice(ANVIL, 0.8F, 1.15F), new Voice(BLOCK_STRUCK, 0.8F, 1.0F)};
                    case ArmsRules.CLASH_HEAVY -> new Voice[] {new Voice(ANVIL, 1.0F, 0.9F), new Voice(MACE_GROUND, 0.8F, 1.0F), new Voice(BLOCK_STRUCK, 0.9F, 0.95F)};
                    default -> new Voice[] {new Voice(ANVIL, 1.0F, 0.8F), new Voice(MACE_HEAVY, 0.9F, 1.0F), new Voice(BLOCK_STRUCK, 0.9F, 0.85F)};
                };
                float low = z == ArmsRules.CLASH_LIGHT ? 1F : z == ArmsRules.CLASH_HEAVY ? 0.9F : 0.85F;
                for (Edge e : Edge.values()) {
                    Voice[] met = switch (e) {
                        case STEEL -> new Voice[] {new Voice(BLOCK_STEEL, 1.0F, low)};
                        case BELL -> new Voice[] {new Voice(BELL, 1.0F, low)};
                        case STONE -> new Voice[] {new Voice(HEAVY_CORE, 1.0F, low), new Voice(GLANCE_STONE, 0.6F, 0.8F * low)};
                        case BONE -> new Voice[] {new Voice(BONE, 1.0F, low)};
                        case WOOD -> new Voice[] {new Voice(GLANCE_WOOD, 1.0F, 0.9F * low)};
                        case SPIRIT -> new Voice[] {new Voice(BREEZE_DEFLECT, 0.8F, low)};
                        case BEAST -> new Voice[] {new Voice(KNOCK, 0.8F, 0.85F * low)};
                    };
                    Voice[] v = java.util.Arrays.copyOf(blade, blade.length + met.length);
                    System.arraycopy(met, 0, v, blade.length, met.length);
                    all[z * Edge.values().length + e.ordinal()] = v;
                }
            }
            clashes = all;
        }
        return all[Math.clamp(size, 0, 2) * Edge.values().length + edge.ordinal()];
    }

    /** A clash for those near (the fighter's own hands play theirs): its recordings, or the first kit's parry. */
    public static void playClash(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.@Nullable Player except, double x, double y, double z,
                                 int size, Edge edge) {
        Voice[] v = clash(size, edge);
        if (v == null) {
            level.playSound(except, x, y, z, DEFLECT.get(), net.minecraft.sounds.SoundSource.PLAYERS, 1F, 1F);
            return;
        }
        for (Voice one : v) level.playSound(except, x, y, z, one.sound().get(), net.minecraft.sounds.SoundSource.PLAYERS, one.volume(), one.pitch());
    }

    /** The Katana's drawn cut, over its swish: a rasp off the scabbard's mouth and a steel ring (stage 4). */
    public static final Voice[] DRAWN_CUT = {new Voice(RASP, 0.35F, 1.5F), new Voice(DRAW_BLADE, 0.7F, 1.45F)};

    /** A weapon's draw by its style's family: blades ring, hafted weapons knock, the chain rattles, gauntlets creak, the Precursor Arm wakes. */
    public static SoundEvent draw(String style) {
        return switch (style) {
            case Arms.AXE, Arms.MAUL, "spear", "glaive", "scythe", "warstaff" -> DRAW_HAFT.get();
            case "chainblade" -> DRAW_CHAIN.get();
            case "gauntlets" -> DRAW_GAUNTLETS.get();
            case "precursor" -> DRAW_PRECURSOR.get();
            default -> DRAW_BLADE.get();
        };
    }

    /** A draw's level and pitch by family (first values; the listening page's draws, pick 1). */
    public static float drawVolume(String style) {
        return "precursor".equals(style) ? 0.4F : 0.8F;
    }

    public static float drawPitch(String style) {
        return switch (style) {
            case Arms.AXE, Arms.MAUL, "spear", "glaive", "scythe", "warstaff" -> 0.8F;
            case "gauntlets" -> 0.8F;
            case "precursor" -> 1.8F;
            case "chainblade" -> 1.0F;
            case "rapier", "daggers" -> 1.5F;
            case "greatblade" -> 1.1F;
            default -> 1.3F;
        };
    }

    /** Plays a sound as its mix in the world for everyone near but {@code except} (the fighter hears their own client's copy). */
    public static void play(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.@Nullable Player except, double x, double y, double z,
                            SoundEvent sound, float volume, float pitch) {
        Voice[] mix = mix(sound);
        if (mix == null) {
            level.playSound(except, x, y, z, sound, net.minecraft.sounds.SoundSource.PLAYERS, volume, pitch);
            return;
        }
        for (Voice v : mix) level.playSound(except, x, y, z, v.sound().get(), net.minecraft.sounds.SoundSource.PLAYERS, volume * v.volume(), pitch * v.pitch());
    }

    /** From this damage multiplier a blow lands as a heavy one (the finishers, a heavy, a riposte). */
    static final float HEAVY_MOTION = 1.4F;
    private static final float SEMITONE = 1.0594631F;

    /** The blade through the air: the studio's sound for the move (FpSwings.swishSound) when it has one, else the row's. */
    public static SoundEvent swish(Archetype.MoveDef def, @Nullable String studio) {
        if ("quick".equals(studio)) return SWISH_QUICK.get();
        if ("katana".equals(studio)) return SWISH_KATANA.get();
        return swish(def);
    }

    /** The blade through the air. */
    public static SoundEvent swish(Archetype.MoveDef def) {
        return switch (def.swish()) {
            case LIGHT -> SWISH_LIGHT.get();
            case HEAVY -> SWISH_HEAVY.get();
            case THRUST -> SWISH_THRUST.get();
            case ART -> ART.get();
        };
    }

    /** Each rhythm step plays its swish a semitone higher, so a combo climbs. */
    public static float swishPitch(int cadence) {
        return (float) Math.pow(SEMITONE, cadence);
    }

    /** A blow by a blunt style (the Maul) lands blunt on every body but a spirit; any other style as its blade meets the body. */
    public static SoundEvent impact(Entity target, Archetype.@Nullable Move move, Archetype.@Nullable MoveDef def, @Nullable String style) {
        if (Arms.MAUL.equals(style) && move != Archetype.Move.EXECUTION && BodyMaterial.of(target) != BodyMaterial.SPIRIT) return HIT_BLUNT.get();
        if (shoves(def) && BodyMaterial.of(target) != BodyMaterial.SPIRIT) return SoundEvents.SHIELD_BLOCK.value(); // the shield's own recording: a shove lands on wood and iron, not an edge
        return impact(target, move, def);
    }

    private static boolean shoves(Archetype.@Nullable MoveDef def) {
        return def != null && def.swing() != null && def.swing().form().equals("bash");
    }

    /** The blade landing: an Execution is a blow of its own; any other is what the body is made of. */
    public static SoundEvent impact(Entity target, Archetype.@Nullable Move move, Archetype.@Nullable MoveDef def) {
        if (move == Archetype.Move.EXECUTION) return EXECUTION.get();
        return switch (BodyMaterial.of(target)) {
            case FLESH -> heavy(def) ? HIT_FLESH_HEAVY.get() : HIT_FLESH.get();
            case ARMOR -> HIT_ARMOR.get();
            case BONE -> HIT_BONE.get();
            case WOOD -> HIT_WOOD.get();
            case STONE -> HIT_STONE.get();
            case SPIRIT -> HIT_SPIRIT.get();
            case SLIME -> HIT_SLIME.get();
        };
    }

    /** A heavy blow on a body without a heavy sound of its own lands a little lower. */
    public static float impactPitch(Entity target, Archetype.@Nullable MoveDef def) {
        if (shoves(def)) return 0.72F; // lower than a block's: the whole body's behind it
        return heavy(def) && BodyMaterial.of(target) != BodyMaterial.FLESH ? 0.9F : 1.0F;
    }

    /** A kill drops by what falls: stone and slime low, bone, armour and a spirit higher. */
    public static float killPitch(Entity target) {
        return switch (BodyMaterial.of(target)) {
            case FLESH -> 1.0F;
            case ARMOR -> 1.06F;
            case BONE -> 1.12F;
            case WOOD -> 1.04F;
            case STONE -> 0.9F;
            case SPIRIT -> 1.2F;
            case SLIME -> 0.88F;
        };
    }

    /** The cleave's body {@code bodies} (2..4): a semitone higher for each body past the first. */
    public static float cleavePitch(int bodies) {
        return (float) Math.pow(SEMITONE, Math.max(1, Math.min(3, bodies - 1)));
    }

    private static boolean heavy(Archetype.@Nullable MoveDef def) {
        return def != null && def.motion() >= HEAVY_MOTION;
    }

    /** The sound of a creature telling a blow of this class (each class has one voice everywhere), or null for none. */
    static @Nullable SoundEvent tell(Strikes.Kind kind) {
        return switch (kind) {
            case LIGHT -> TELL_LIGHT.get();
            case HEAVY -> TELL_HEAVY.get();
            case PERILOUS -> TELL_PERILOUS.get();
            case GRAB -> TELL_GRAB.get();
            case NONE -> null;
        };
    }

    /** An event whose sounds name other recordings: outside "arms.", which the kit's writer (audio_arms.py) replaces. */
    private static DeferredHolder<SoundEvent, SoundEvent> named(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(Awaken.id(name)));
    }

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) {
        return SOUNDS.register("arms." + name, () -> SoundEvent.createVariableRangeEvent(Awaken.id("arms." + name)));
    }

    static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }
}
