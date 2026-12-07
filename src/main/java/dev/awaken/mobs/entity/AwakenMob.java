package dev.awaken.mobs.entity;

import dev.awaken.Awaken;
import dev.awaken.core.Forces;
import dev.awaken.core.api.CoreApi;
import dev.awaken.core.api.MobRole;
import dev.awaken.mobs.MobScaling;
import dev.awaken.mobs.MobSounds;
import dev.awaken.mobs.MobTypes;
import dev.awaken.mobs.Mobs;
import dev.awaken.mobs.def.BoltKind;
import dev.awaken.mobs.def.Ability;
import dev.awaken.mobs.def.MobDef;
import dev.awaken.mobs.def.Model;
import dev.awaken.mobs.def.Tier;
import dev.awaken.mobs.def.Trait;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerBossEvent;
import dev.awaken.core.api.BossPlates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import dev.awaken.core.api.Strikes;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Base of every AWAKEN creature. The def (from the entity type) supplies stats, look and abilities; this class adds
 * SPEC scaling, roles, the Five Forces tags (VOLATILE explodes on death, ECHO gets up once, HAUNTED is a phasing
 * spirit, FROSTED and CHARGED change hits), telegraphed abilities and the passive traits. Kept cheap: simple goals,
 * nothing heavier than one small entity query every few ticks.
 */
public class AwakenMob extends Monster {
    public static final int F_HAUNTED = 1, F_FROSTED = 1 << 1, F_CHARGED = 1 << 2, F_VOLATILE = 1 << 3, F_ECHO = 1 << 4,
            F_RISEN = 1 << 5, F_FALLEN = 1 << 6, F_PHASED = 1 << 7, F_GUARDING = 1 << 8, F_CHARGING = 1 << 9,
            F_DECOY = 1 << 10, F_FUSING = 1 << 11, F_DORMANT = 1 << 12, F_DUEL = 1 << 13, F_HEAVY = 1 << 14,
            F_SPLIT_CHILD = 1 << 15,
            /** A boss beaten to its last point: it kneels and waits for the blow that ends it (SPEC §68.4). Never saved. */
            F_BEATEN = 1 << 16;
    /** Flags that are saved with the entity (the rest are recomputed). */
    // F_FALLEN: its rise is spent when it falls, so one saved mid-fall still has to get up (its ticks aren't saved: at once)
    private static final int SAVED_FLAGS = F_ECHO | F_RISEN | F_DECOY | F_DORMANT | F_SPLIT_CHILD | F_VOLATILE | F_HAUNTED | F_FALLEN;

    private static final EntityDataAccessor<Integer> DATA_FLAGS = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.INT);
    /** Remaining wind-up ticks of the current telegraph (0 = none). */
    private static final EntityDataAccessor<Integer> DATA_TELEGRAPH = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.INT);
    /** The class of the blow being told (core.api.Strikes.Kind ordinal; NONE between blows), for the tell's look. */
    private static final EntityDataAccessor<Byte> DATA_TELL = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.BYTE);
    /** Whom the blow being told is for: their entity id, or -1 for everyone in its way (SPEC §70.3). */
    private static final EntityDataAccessor<Integer> DATA_TELL_FOR = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.INT);
    /** Role ordinal (MobRole.Role) for visuals. */
    private static final EntityDataAccessor<Byte> DATA_ROLE = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.BYTE);
    /** Entity id of the player a MIMIC wears, -1 if none. */
    private static final EntityDataAccessor<Integer> DATA_MIMIC = SynchedEntityData.defineId(AwakenMob.class, EntityDataSerializers.INT);

    private static final Identifier FROST_SLOW = Awaken.id("mobs_frosted");
    private static final Identifier FRENZY_SPEED = Awaken.id("mobs_frenzy_speed");
    private static final Identifier FRENZY_POWER = Awaken.id("mobs_frenzy_power");

    private @Nullable MobDef def;
    protected @Nullable AbilityRunner abilities;
    /** Server: which blow of its string it is telling or throwing (0 the first), and whether that one ends the string (MobGoals.ToldMelee). */
    int blowAt;
    boolean blowLast = true;
    /** Server: a flier between the end of its dive's tell and the dive's end (it hit, or gave it up): MobGoals.FlyHunt. */
    boolean diving;
    protected @Nullable ServerBossEvent bar;
    /** Players tracking this mob. Its bar shows to the ones near its height: tracking ignores height, and a gate's
     *  floors are stacked 32 blocks apart, so a living Lord would otherwise show its bar on every floor above it. */
    private final Set<ServerPlayer> watchers = new HashSet<>();
    static final int BAR_STOREY = 24;

    private ItemStack stolen = ItemStack.EMPTY;
    int fleeTicks;
    @Nullable Player robbed;
    private int fallenTicks, fuseTicks, decoyTicks, hopCooldown, guardTicks, frenzyTicks, auraTicks, auraPulse, staggerTicks, groundedTicks;
    /** Where a herd's mind or a happening sends a flier through the air (not saved: they send it again), its pace and height. */
    private double leadX, leadZ, leadSpeed, leadHover;
    private int leadUntil;
    private float auraRadius, auraDamage;
    private BoltKind auraBolt = BoltKind.PLAIN;
    /** Its shots in another's look (SPEC §47.6: the Examiner throws your own power back), never with that look's effect. */
    private @Nullable BoltKind mirrorBolt;
    private @Nullable MobEffectInstance auraEffect;
    private boolean watched;
    /** A FUSE creature's burst while its fuse runs (shown on the ground, ended if the fuse stops). */
    private Carriers.@Nullable Carrier fuseBurst;
    @Nullable Vec3 heardPos;
    int heardTicks;
    private int quietTicks;
    /** Where it last saw or heard the player it fights, and for how long it has done neither (SPEC §47.11). */
    private @Nullable Vec3 seenAt;
    private int unseen;

    // client-side visuals
    private @Nullable AwLook look;
    /** Idle loop for models animated by keyframes (Breeze). */
    public final net.minecraft.world.entity.AnimationState idleAnim = new net.minecraft.world.entity.AnimationState();
    public float squish, oSquish;
    private boolean wasOnGround = true;

    public AwakenMob(EntityType<? extends AwakenMob> type, Level level) {
        super(type, level);
        MobDef d = def();
        this.xpReward = d.xp;
        if (d.flies()) {
            this.moveControl = new FlyerMoveControl(this);
            this.setNoGravity(true);
        }
        for (EquipmentSlot slot : EquipmentSlot.VALUES) setDropChance(slot, 0.0F);
        if (d.tier.isBoss() || d.tier == Tier.WARDEN) setPersistenceRequired();
        if (!level.isClientSide()) {
            int flags = 0;
            if (d.has(Trait.HAUNTED)) flags |= F_HAUNTED;
            if (d.has(Trait.RISES)) flags |= F_ECHO;
            if (d.has(Trait.FUSE)) flags |= F_VOLATILE;
            if (d.has(Trait.DORMANT)) flags |= F_DORMANT;
            entityData.set(DATA_FLAGS, flags);
            entityData.set(DATA_ROLE, (byte) d.tier.role.ordinal());
        }
    }

    public final MobDef def() {
        if (def == null) def = MobTypes.def(getType());
        return def;
    }

    // ---- setup -------------------------------------------------------------------------------------------------

    @Override
    protected PathNavigation createNavigation(Level level) {
        if (def().flies()) {
            FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
            nav.setCanOpenDoors(false);
            nav.setCanFloat(true);
            return nav;
        }
        return new GroundPathNavigation(this, level);
    }

    @Override
    protected void registerGoals() {
        MobDef d = def();
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MobGoals.Hold(this));
        if (d.has(Trait.STEALER)) goalSelector.addGoal(2, new MobGoals.Flee(this));
        if (d.has(Trait.SPIRIT_HUNTER)) goalSelector.addGoal(2, new MobGoals.SpiritHunt(this));
        if (d.flies()) {
            goalSelector.addGoal(3, new MobGoals.FlyHunt(this));
            goalSelector.addGoal(7, new MobGoals.FlyWander(this));
        } else {
            if (scriptedFight()) goalSelector.addGoal(3, new FightRunner.Engaged(this)); // its fight script moves it (SPEC §35.3)
            else if (d.has(Trait.RANGED)) goalSelector.addGoal(3, new MobGoals.KeepRange(this, 9.0F));
            else goalSelector.addGoal(3, new MobGoals.ToldMelee(this));
            goalSelector.addGoal(4, new MobGoals.SeekSound(this)); // to where it last heard or saw you (SPEC §47.11)
            if (d.tier.isBoss()) goalSelector.addGoal(5, new MoveTowardsRestrictionGoal(this, 1.0));
            goalSelector.addGoal(7, new WaterAvoidingRandomStrollGoal(this, 0.8));
        }
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 10.0F));
        goalSelector.addGoal(9, new RandomLookAroundGoal(this));
        if (d.has(Trait.FRIENDLY)) return;
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        if (d.has(Trait.NEUTRAL)) return;
        if (d.has(Trait.LISTENER)) targetSelector.addGoal(2, new MobGoals.HearTarget(this));
        // it notices only someone it sees or hears close by (SPEC §47.11): never through a wall
        else targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, false, false, (t, l) -> senses(t)));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(DATA_FLAGS, 0);
        b.define(DATA_TELEGRAPH, 0);
        b.define(DATA_TELL, (byte) Strikes.Kind.NONE.ordinal());
        b.define(DATA_TELL_FOR, -1);
        b.define(DATA_ROLE, (byte) 0);
        b.define(DATA_MIMIC, -1);
    }

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason reason, @Nullable SpawnGroupData data) {
        SpawnGroupData out = super.finalizeSpawn(level, difficulty, reason, data);
        MobDef d = def();
        d.gear.forEach((slot, item) -> setItemSlot(slot, gearStack(slot, item)));
        if (getData(CoreApi.MOB_ROLE.get()).role() == MobRole.Role.NONE) {
            // Spawn eggs and summons without a caller: use the theme's home rank.
            configure(d.theme.home.contentLevel, new MobRole(d.tier.role, d.theme.home.contentLevel, d.theme.id,
                    d.tier.isBoss() ? java.util.Optional.of(d.bossId()) : java.util.Optional.empty(), ""), Set.of());
        }
        if (d.tier.isBoss() || d.tier == Tier.WARDEN) setHomeTo(blockPosition(), d.arena);
        return out;
    }

    /**
     * What a creature holds is its look, never its strength: a held weapon's attack damage would be added to the def's
     * and then multiplied by the level scaling (SPEC §2), making three Lords 2-3x their numbers. Armour stays real.
     */
    static ItemStack gearStack(EquipmentSlot slot, net.minecraft.world.item.Item item) {
        ItemStack stack = new ItemStack(item);
        if (slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND) {
            stack.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
        }
        return stack;
    }

    /** Applies scaling, the role and any Forces tags. Called by the spawner after finalizeSpawn. */
    public void configure(int lv, MobRole role, Set<Forces.Tag> tags) {
        MobScaling.apply(this, lv, role, def().tier);
        entityData.set(DATA_ROLE, (byte) role.role().ordinal());
        // what the band reads (SPEC §21.1): the living module adds titles
        setData(CoreApi.CREATURE_TAG.get(), new dev.awaken.core.api.CreatureTag(Math.max(1, lv), tagKind(role.role()),
                role.role() == MobRole.Role.ELITE, dev.awaken.core.api.CreatureTag.of(this).title()));
        for (Forces.Tag t : tags) Forces.tag(this, t);
        syncForceTags();
        if (role.role() == MobRole.Role.WARDEN || role.role() == MobRole.Role.BOSS || role.role() == MobRole.Role.NIGHTMARE) {
            setPersistenceRequired();
            ensureBar();
        }
    }

    /** What kind of creature the band says this is, for its role (fauna and beasts say their own). */
    protected dev.awaken.core.api.CreatureTag.Kind tagKind(MobRole.Role role) {
        return switch (role) {
            case WARDEN -> dev.awaken.core.api.CreatureTag.Kind.WARDEN;
            case BOSS, BREAK, NIGHTMARE -> dev.awaken.core.api.CreatureTag.Kind.BOSS;
            case NONE, SPIRIT, RITUAL, ECHO -> dev.awaken.core.api.CreatureTag.Kind.NONE;
            default -> dev.awaken.core.api.CreatureTag.Kind.GATE;
        };
    }

    public MobRole role() {
        return getData(CoreApi.MOB_ROLE.get());
    }

    public int contentLevel() {
        return role().contentLevel();
    }

    // ---- flags ---------------------------------------------------------------------------------------------------

    void mirrorBolt(@Nullable BoltKind kind) {
        mirrorBolt = kind;
    }

    @Nullable BoltKind mirrorBolt() {
        return mirrorBolt;
    }

    public boolean flag(int f) {
        return (entityData.get(DATA_FLAGS) & f) != 0;
    }

    public void setFlag(int f, boolean on) {
        int v = entityData.get(DATA_FLAGS);
        int n = on ? v | f : v & ~f;
        if (n != v) entityData.set(DATA_FLAGS, n);
    }

    public int telegraphTicks() {
        return entityData.get(DATA_TELEGRAPH);
    }

    public void setTelegraph(int ticks, boolean heavy) {
        entityData.set(DATA_TELEGRAPH, Math.max(0, ticks));
        setFlag(F_HEAVY, heavy && ticks > 0);
        if (ticks <= 0) entityData.set(DATA_TELL, (byte) Strikes.Kind.NONE.ordinal());
    }

    /** Tells a blow of this class landing in {@code ticks} (SPEC §24): the wind-up, its look and its sound by class. */
    public void setTell(int ticks, Strikes.Kind kind) {
        setTell(ticks, kind, kind == Strikes.Kind.HEAVY || kind == Strikes.Kind.PERILOUS);
    }

    /** heavyLook: the bigger telegraph look (an ability's own heavy flag). */
    public void setTell(int ticks, Strikes.Kind kind, boolean heavyLook) {
        setTelegraph(ticks, heavyLook);
        entityData.set(DATA_TELL, (byte) (ticks > 0 ? kind : Strikes.Kind.NONE).ordinal());
        // a told blow is its target's to answer; whoever else is locked on sees a thin ring (SPEC §70.3)
        LivingEntity at = getTarget();
        int who = ticks > 0 && at != null ? at.getId() : -1;
        if (entityData.get(DATA_TELL_FOR) != who) entityData.set(DATA_TELL_FOR, who);
    }

    /** The blow being told reaches everyone in its way (a sweep, a burst, an ability): it is everyone's to answer. */
    public void tellAll() {
        if (entityData.get(DATA_TELL_FOR) != -1) entityData.set(DATA_TELL_FOR, -1);
    }

    /** Whom the blow being told is for (an entity id), -1 for everyone (both sides). */
    public int tellFor() {
        return entityData.get(DATA_TELL_FOR);
    }

    /**
     * The tell's sound: its class's one voice on every creature (Arms), or our own wind-up for an ability nobody can
     * answer (a summon, a heal); {@code pitch} colours only that wind-up.
     */
    public void playTell(Strikes.Kind kind, boolean heavy, float pitch) {
        SoundEvent voice = dev.awaken.arms.Arms.tellSound(kind);
        if (voice != null) playLevelSound(voice, 1.0F, 1.0F);
        else playLevelSound(heavy ? MobSounds.TELEGRAPH_HEAVY.get() : MobSounds.TELEGRAPH.get(), heavy ? 1.4F : 0.9F, pitch);
    }

    /** The class of the blow being told, NONE when no blow is (both sides). */
    public Strikes.Kind tellKind() {
        Strikes.Kind[] k = Strikes.Kind.values();
        return k[Math.max(0, Math.min(k.length - 1, entityData.get(DATA_TELL)))];
    }

    /**
     * Its stance broken (Arms' posture, SPEC §24): the wind-up in progress ends and it stands still for {@code ticks}.
     * Bosses stagger too; that is the point of breaking them.
     */
    public boolean stagger(int ticks) {
        if (!isAlive() || flag(F_DECOY)) return false;
        if (abilities != null) abilities.interrupt();
        setTelegraph(0, false);
        staggerTicks = Math.max(staggerTicks, ticks);
        getNavigation().stop();
        return true;
    }

    public boolean staggered() {
        return staggerTicks > 0;
    }

    /** Stands still and starts nothing for {@code ticks}, without ending what it is doing (a gate monster's opening, SPEC §60). */
    protected void holdStill(int ticks) {
        staggerTicks = Math.max(staggerTicks, ticks);
        getNavigation().stop();
    }

    /**
     * Brought down (SPEC §40): a normal or elite flier whose stance broke or whose dive was deflected drops out of the
     * air and stands open on the ground for {@code ticks}, then rises. A kit flier's fight script decides its own.
     */
    public boolean ground(int ticks) {
        if (!isAlive() || !def().flies() || scriptedFight() || flag(F_DECOY)) return false;
        if (def().tier != Tier.NORMAL && def().tier != Tier.ELITE) return false;
        stagger(ticks);
        groundedTicks = Math.max(groundedTicks, ticks);
        setNoGravity(false);
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.x * 0.3, Math.min(v.y, -0.35), v.z * 0.3);
        needsSync = true;
        return true;
    }

    public boolean grounded() {
        return groundedTicks > 0;
    }

    /**
     * Sent toward (x, z) through the air by a herd's mind or a happening (SPEC §41.4, "Fliers are led through the air") for
     * {@code ticks}, at a walker's pace {@code speed}. A path ends on the ground, so a flier sent down one dives into the
     * floor and rises again every leg (Euan 12 Nov, the dune rays): it is never sent on one. False for one that walks.
     */
    public boolean lead(double x, double z, double speed, int ticks) {
        if (!def().flies() || level().isClientSide()) return false;
        // it keeps the height it flies at (a ray's glide keeps its own)
        if (!led()) leadHover = Mth.clamp(getY() - FaunaMob.groundAt(level(), getX(), getZ()), 2.0, 6.0);
        leadX = x;
        leadZ = z;
        leadSpeed = speed;
        leadUntil = tickCount + ticks;
        getNavigation().stop();
        return true;
    }

    /** Whether it is being led somewhere (a glider's loop centres on the place: {@link FaunaGoals.Glide}). */
    public boolean led() {
        return leadUntil > tickCount;
    }

    double leadX() {
        return leadX;
    }

    double leadZ() {
        return leadZ;
    }

    double leadSpeed() {
        return leadSpeed;
    }

    /** Whether it follows its lead itself now: not fighting, held, brought down or ridden. A glider follows it in its own loop. */
    protected boolean followsLead() {
        return getTarget() == null && !grounded() && !isVehicle() && !isHeld();
    }

    /** Led: straight for the place, at the height it flies, with a slow sway; there, its own goals take over. */
    private void followLead() {
        if (!led() || !followsLead()) return;
        double dx = leadX - getX(), dz = leadZ - getZ(), d = Math.sqrt(dx * dx + dz * dz);
        if (d < 3.0) {
            leadUntil = 0;
            return;
        }
        // a point a few blocks along the way, never the place itself (it would reach it, halt and surge)
        double ux = dx / d, uz = dz / d, ahead = Math.min(d, 6.0);
        double sway = Mth.sin((tickCount + getId() * 13) * 0.06F) * Math.min(1.2, d * 0.2);
        double ax = getX() + ux * ahead - uz * sway, az = getZ() + uz * ahead + ux * sway;
        // over a drop it flies on rather than down into it
        double y = Math.max(FaunaMob.groundAt(level(), ax, az), getY() - leadHover - 2.0) + leadHover;
        getMoveControl().setWantedPosition(ax, Math.min(y, getY() + 1.5), az, Mth.clamp(leadSpeed * 0.5, 0.35, 1.1));
    }

    /**
     * Out of the air for {@code ticks}, whatever it is: a boss beaten to its last point comes down to be finished
     * (SPEC §68.4), where {@link #ground} leaves a kit flier to its own script.
     */
    protected void bringDown(int ticks) {
        if (!def().flies()) return;
        groundedTicks = Math.max(groundedTicks, ticks);
        setNoGravity(false);
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.x * 0.3, Math.min(v.y, -0.35), v.z * 0.3);
        needsSync = true;
    }

    public MobRole.Role syncedRole() {
        int i = entityData.get(DATA_ROLE);
        MobRole.Role[] r = MobRole.Role.values();
        return r[Math.max(0, Math.min(r.length - 1, i))];
    }

    public int mimicId() {
        return entityData.get(DATA_MIMIC);
    }

    /** Mirrors the core Forces bitmask into synced flags so the client can draw them. */
    public void syncForceTags() {
        boolean haunted = Forces.has(this, Forces.Tag.HAUNTED) || def().has(Trait.HAUNTED);
        setFlag(F_HAUNTED, haunted);
        setFlag(F_FROSTED, Forces.has(this, Forces.Tag.FROSTED));
        setFlag(F_CHARGED, Forces.has(this, Forces.Tag.CHARGED));
        setFlag(F_VOLATILE, Forces.has(this, Forces.Tag.VOLATILE) || def().has(Trait.FUSE));
        if (Forces.has(this, Forces.Tag.ECHO) || def().has(Trait.RISES)) setFlag(F_ECHO, true);
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            if (flag(F_FROSTED)) speed.addOrUpdateTransientModifier(new AttributeModifier(FROST_SLOW, -0.2, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            else speed.removeModifier(FROST_SLOW);
        }
    }

    /** Short-lived illusion: one hit pops it, it deals no damage, no loot, gone after a while. */
    public void makeDecoy(int ticks) {
        setFlag(F_DECOY, true);
        decoyTicks = ticks;
        setData(CoreApi.MOB_ROLE.get(), MobRole.NONE);
    }

    public boolean isDecoy() {
        return flag(F_DECOY);
    }

    /** A body caught inside a block: the way it is getting out, and how many looks it has been caught. */
    private Unwedge.@org.jspecify.annotations.Nullable Out wedgeOut;
    private int wedged;

    // ---- ticking -----------------------------------------------------------------------------------------------

    @Override
    public void tick() {
        if (def().has(Trait.NOCLIP)) noPhysics = true;
        super.tick();
        if (def().has(Trait.NOCLIP)) noPhysics = false;
        if (level().isClientSide()) clientTick();
    }

    private void clientTick() {
        idleAnim.startIfStopped(tickCount);
        oSquish = squish;
        if (onGround() && !wasOnGround) squish = -0.5F;
        else if (!onGround() && wasOnGround) squish = 1.0F;
        squish *= 0.6F;
        wasOnGround = onGround();
        if (tickCount % 4 == 0) {
            MobDef d = def();
            if (flag(F_FROSTED)) level().addParticle(ParticleTypes.SNOWFLAKE, getRandomX(0.6), getRandomY(), getRandomZ(0.6), 0, 0.02, 0);
            if (flag(F_CHARGED)) level().addParticle(ParticleTypes.ELECTRIC_SPARK, getRandomX(0.6), getRandomY(), getRandomZ(0.6), 0, 0.05, 0);
            if (flag(F_HAUNTED) && random.nextInt(3) == 0) level().addParticle(ParticleTypes.SOUL, getRandomX(0.5), getRandomY(), getRandomZ(0.5), 0, 0.02, 0);
            if (flag(F_RISEN) && random.nextInt(2) == 0) level().addParticle(ParticleTypes.SCULK_SOUL, getRandomX(0.5), getRandomY(), getRandomZ(0.5), 0, 0.03, 0);
            MobRole.Role r = syncedRole();
            if ((r == MobRole.Role.ELITE || r == MobRole.Role.WARDEN) && random.nextInt(3) == 0) {
                level().addParticle(new DustParticleOptions(d.glow, 1.0F), getRandomX(0.7), getRandomY(), getRandomZ(0.7), 0, 0.02, 0);
            }
            int tele = telegraphTicks();
            if (tele > 0) {
                level().addParticle(new DustParticleOptions(d.glow, flag(F_HEAVY) ? 1.6F : 1.0F), getRandomX(0.8), getY() + getBbHeight() * 0.8, getRandomZ(0.8), 0, 0.08, 0);
            }
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        MobDef d = def();
        if (!d.flies() && (tickCount + getId()) % 10 == 7) unwedge();
        if (wedgeOut != null && !Unwedge.step(this, wedgeOut.to(), wedgeOut.push())) wedgeOut = null;
        if (tickCount % 20 == 0) {
            syncForceTags();
            if (d.has(Trait.MIMIC)) updateMimic(level);
        }
        if (bar != null && (tickCount & 3) == 0) bar.setProgress(getHealth() / getMaxHealth());
        if (bar != null && tickCount % 10 == 0) refreshBarPlayers();
        if (flag(F_DECOY) && --decoyTicks <= 0) {
            poof(level);
            return;
        }
        if (flag(F_FALLEN)) {
            if (--fallenTicks <= 0) rise(level);
            return;
        }
        if (flag(F_DORMANT)) {
            if (tickCount % 10 == 0 && level.getNearestPlayer(this, 6.0) instanceof Player p && !p.isSpectator() && !p.isCreative()) wake(level);
            return;
        }
        if (d.has(Trait.WATCHED_FREEZE) && tickCount % 5 == 0) watched = isWatched(level);
        if (d.has(Trait.FUSE)) tickFuse(level);
        if (d.move() == Model.Move.HOP) tickHop();
        if (flag(F_HAUNTED)) tickPhasing(level);
        if (guardTicks > 0 && --guardTicks == 0) setFlag(F_GUARDING, false);
        if (staggerTicks > 0) staggerTicks--;
        if (groundedTicks > 0 && --groundedTicks == 0) {
            Vec3 v = getDeltaMovement();
            setDeltaMovement(v.x, 0.32, v.z); // up again
        }
        // a flier always flies unless brought down (a save taken while down comes back with gravity on)
        if (groundedTicks == 0 && d.flies() && !isNoGravity()) setNoGravity(true);
        followLead(); // after its goals and navigation: the lead decides where it flies while it lasts
        if (frenzyTicks > 0 && --frenzyTicks == 0) endFrenzy();
        if (auraTicks > 0) tickAura(level);
        if (fleeTicks > 0) fleeTicks--;
        if (heardTicks > 0 && --heardTicks == 0) heardPos = null;
        if (d.has(Trait.LISTENER) && getTarget() instanceof Player p) {
            // Blind hunters lose you when you go quiet.
            if (MobGoals.HearTarget.noisy(p)) quietTicks = 0;
            else if (++quietTicks > 60) { setTarget(null); quietTicks = 0; }
        } else {
            keepSight();
        }
        if (abilities == null) abilities = new AbilityRunner(this);
        if (getTarget() instanceof Player) FightWatch.fighting(level);
        long t0 = System.nanoTime();
        abilities.tick(level);
        FightWatch.abilities(System.nanoTime() - t0);
    }

    private void updateMimic(ServerLevel level) {
        LivingEntity t = getTarget();
        Player p = t instanceof Player tp ? tp : level.getNearestPlayer(this, 32.0);
        entityData.set(DATA_MIMIC, p == null ? -1 : p.getId());
    }

    private boolean isWatched(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.distanceToSqr(this) > 32 * 32) continue;
            Vec3 view = p.getViewVector(1.0F);
            Vec3 to = getEyePosition().subtract(p.getEyePosition());
            double len = to.length();
            if (len < 1.0E-3) return true;
            if (view.dot(to) / len > 0.86 && p.hasLineOfSight(this)) return true;
        }
        return false;
    }

    public boolean isWatchedNow() {
        return watched;
    }

    private void tickFuse(ServerLevel level) {
        LivingEntity t = getTarget();
        if (fuseTicks > 0) {
            fuseTicks++;
            setTelegraph(FUSE - fuseTicks, true);
            if (fuseTicks >= FUSE) {
                // its burst (the carrier shown since the fuse lit) goes off where it stood
                fuseTicks = 0;
                fuseBurst = null;
                setFlag(F_FUSING, false);
                if (def().has(Trait.DEATH_CLOUD)) deathCloud(level, 120, 0.3F);
                discard();
            } else if (t == null || distanceToSqr(t) > 7 * 7) {
                fuseTicks = 0;
                Carriers.end(fuseBurst);
                fuseBurst = null;
                setFlag(F_FUSING, false);
                setTelegraph(0, false);
            }
        } else if (t != null && distanceToSqr(t) < 2.6 * 2.6) {
            // it holds still while it swells (holdsStill), so its reach is drawn where it will go off; the hiss comes with it
            fuseTicks = 1;
            setFlag(F_FUSING, true);
            fuseBurst = burst(level, FUSE - 1);
        }
    }

    private void tickHop() {
        if (hopCooldown > 0) hopCooldown--;
        if (onGround() && hopCooldown <= 0 && !getNavigation().isDone()) {
            jumpFromGround();
            Vec3 look = Vec3.directionFromRotation(0, getYRot());
            setDeltaMovement(getDeltaMovement().add(look.x * 0.18, 0, look.z * 0.18));
            hopCooldown = 12 + random.nextInt(10);
        }
    }

    private void tickPhasing(ServerLevel level) {
        int cycle = (tickCount + getId() * 7) % 140;
        boolean phased = cycle >= 110;
        if (phased != flag(F_PHASED)) {
            setFlag(F_PHASED, phased);
            if (phased) level.sendParticles(ParticleTypes.SOUL, getX(), getY() + getBbHeight() * 0.5, getZ(), 6, 0.3, 0.5, 0.3, 0.02);
        }
    }

    void startGuard(int ticks) {
        guardTicks = ticks;
        setFlag(F_GUARDING, true);
    }

    void startFrenzy(int ticks) {
        frenzyTicks = ticks;
        AttributeInstance s = getAttribute(Attributes.MOVEMENT_SPEED);
        if (s != null) s.addOrUpdateTransientModifier(new AttributeModifier(FRENZY_SPEED, 0.35, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        AttributeInstance a = getAttribute(Attributes.ATTACK_DAMAGE);
        if (a != null) a.addOrUpdateTransientModifier(new AttributeModifier(FRENZY_POWER, 0.3, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private void endFrenzy() {
        AttributeInstance s = getAttribute(Attributes.MOVEMENT_SPEED);
        if (s != null) s.removeModifier(FRENZY_SPEED);
        AttributeInstance a = getAttribute(Attributes.ATTACK_DAMAGE);
        if (a != null) a.removeModifier(FRENZY_POWER);
    }

    void startAura(int pulses, float radius, float damage, BoltKind bolt, @Nullable MobEffectInstance effect) {
        auraTicks = pulses * 20;
        auraPulse = 0;
        auraRadius = radius;
        auraDamage = damage;
        auraBolt = bolt;
        auraEffect = effect;
    }

    private void tickAura(ServerLevel level) {
        auraTicks--;
        if (tickCount % 4 == 0) Telegraph.ring(level, position().add(0, 0.2, 0), auraRadius, 14, def().glow, false);
        if (++auraPulse >= 20) {
            auraPulse = 0;
            // each pulse is a wave rolling out to the aura's edge: jump it or dash through (SPEC §47.2)
            Carriers.wave(level, this, position(), 0.5F, auraRadius, auraDamage, auraBolt, auraEffect, 0);
        }
    }

    // ---- abilities a creature tells and lands in its own look (AbilityRunner keeps the choosing, timing and classes) ----

    /** Fills {@code marks} for an ability about to wind up (where it will land); false keeps the runner's own spots. */
    protected boolean abilityMarks(ServerLevel level, dev.awaken.mobs.def.Ability a, LivingEntity target, java.util.List<Vec3> marks) {
        return false;
    }

    /** Every tick of a wind-up ({@code left} of {@code total} ticks to go): true when the creature draws its own tell. */
    protected boolean abilityTell(ServerLevel level, dev.awaken.mobs.def.Ability a, int left, int total, Vec3 aim, java.util.List<Vec3> marks) {
        return false;
    }

    /** The blow itself (inside its Strikes class): true when the creature lands it its own way. */
    protected boolean abilityStrike(ServerLevel level, dev.awaken.mobs.def.Ability a, @Nullable LivingEntity target, Vec3 aim, java.util.List<Vec3> marks) {
        return false;
    }

    public boolean isHeld() {
        return flag(F_FALLEN) || flag(F_DORMANT) || flag(F_FUSING) || watched || staggerTicks > 0 || (abilities != null && abilities.holdsStill());
    }

    /** Whether its idle wandering waits (a named beast watching someone who walked into its territory). */
    protected boolean idleHeld() {
        return false;
    }

    @Nullable AbilityRunner runner() {
        return abilities;
    }

    /** The ability runner, made on first use (a kit boss's FightRunner fires abilities through it). */
    AbilityRunner abilityRunner() {
        if (abilities == null) abilities = new AbilityRunner(this);
        return abilities;
    }

    /** An ability of any phase by name, or null. */
    @Nullable Ability ability(String name) {
        return abilityRunner().find(name);
    }

    // ---- senses (SPEC §47.11) -----------------------------------------------------------------------------------------

    /**
     * Blocks it hears a player it can't see (one moving, swinging, struck or off the ground; a sneak is silent), a
     * hunter's ear further; ticks it keeps after someone it can neither see nor hear before it goes to look where they
     * were; ticks it looks there.
     */
    static final double HEAR = 4.0, HEAR_HUNTER = 12.0;
    static final int LOSE_TICKS = 60, SEARCH_TICKS = 200;

    /** Whether it knows where this one is now: it sees them, or it hears them close by. */
    public boolean senses(LivingEntity t) {
        if (getSensing().hasLineOfSight(t)) return true;
        double ear = def().has(Trait.HUNTER) ? HEAR_HUNTER : HEAR;
        return t instanceof Player p && MobGoals.HearTarget.noisy(p) && distanceToSqr(p) < ear * ear;
    }

    /**
     * A player it fights but neither sees nor hears for {@link #LOSE_TICKS}: it lets them go and walks to where it last
     * knew them, and looks about there. One it was set on without seeing (a room woken by a door) it knew from that
     * sound. A boss keeps you: its room is the fight (its shots still need a clear line, AbilityRunner).
     */
    private void keepSight() {
        if (!(getTarget() instanceof Player p)) {
            unseen = 0;
            seenAt = null;
            return;
        }
        if (senses(p)) {
            seenAt = p.position();
            unseen = 0;
            return;
        }
        if (seenAt == null) seenAt = p.position(); // set on them unseen: it heard where they were
        if (keepsTarget() || ++unseen < LOSE_TICKS) return;
        heardPos = seenAt;
        heardTicks = SEARCH_TICKS;
        unseen = 0;
        seenAt = null;
        setTarget(null);
    }

    /** Whether it keeps its target out of sight (a boss in its room). */
    protected boolean keepsTarget() {
        return def().tier.isBoss() || scriptedFight();
    }

    /** Whether a fight script drives this mob instead of the told melee (a kit boss, SPEC §35.3). */
    protected boolean scriptedFight() {
        return false;
    }

    /** Whether its fight script is playing a move now (a kit flier holds still for it). */
    boolean fightBusy() {
        return false;
    }

    // ---- damage ------------------------------------------------------------------------------------------------

    /** Health over vanilla's cap this body carries (Bodies.bulk): blows on it are divided by it. 1 for most. */
    public float bulk() {
        return dev.awaken.core.api.Bodies.bulk(this);
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (flag(F_DECOY)) {
            poof(level);
            return true;
        }
        if (flag(F_FALLEN) && !finishes(source) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        if (flag(F_DORMANT)) wake(level);
        boolean spirit = source.is(Forces.SPIRIT);
        if (flag(F_PHASED) && !spirit && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            level.sendParticles(ParticleTypes.SOUL, getX(), getY() + getBbHeight() * 0.5, getZ(), 4, 0.3, 0.4, 0.3, 0.01);
            return false;
        }
        float amount = damage / bulk();
        if (flag(F_HAUNTED)) amount *= spirit ? 1.5F : 0.75F;
        Entity attacker = source.getEntity();
        if (flag(F_GUARDING) && attacker instanceof LivingEntity la && source.getDirectEntity() == attacker) {
            amount *= 0.2F;
            guardTicks = 0;
            setFlag(F_GUARDING, false);
            playSound(net.minecraft.sounds.SoundEvents.SHIELD_BLOCK.value(), 1.0F, 0.8F);
            level.sendParticles(ParticleTypes.CRIT, getX(), getY() + getBbHeight() * 0.6, getZ(), 12, 0.4, 0.4, 0.4, 0.2);
            // the counter off a raised guard: the guard was its tell, and it lands as a LIGHT blow (deflect it, block it)
            if (distanceToSqr(la) < 16) Strikes.deliver(this, Strikes.Kind.LIGHT, () -> doHurtTarget(level, la));
        }
        if (def().has(Trait.REFLECT) && !flag(F_FALLEN) && source.getDirectEntity() instanceof Projectile p && p.getOwner() != this && random.nextFloat() < 0.6F) {
            p.setDeltaMovement(p.getDeltaMovement().scale(-1.0));
            p.setOwner(this);
            playSound(net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, 1.0F, 1.6F);
            return false;
        }
        boolean hurt = super.hurtServer(level, source, amount);
        if (hurt && bar != null) bar.setProgress(getHealth() / getMaxHealth());
        return hurt;
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        if (flag(F_DECOY) || def().has(Trait.FUSE)) {
            swingForAttack(net.minecraft.world.InteractionHand.MAIN_HAND);
            return false;
        }
        boolean hit = super.doHurtTarget(level, target);
        if (!hit || !(target instanceof LivingEntity lt)) return hit;
        MobDef d = def();
        if (d.has(Trait.IGNITE)) lt.igniteForSeconds(Abilities.BURN_SECONDS);
        if (d.has(Trait.POISON_TOUCH)) lt.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0), this);
        if (d.has(Trait.SLOW_TOUCH)) lt.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1), this);
        if (d.has(Trait.WITHER_TOUCH)) lt.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0), this);
        if (flag(F_FROSTED)) {
            lt.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1), this);
            lt.setTicksFrozen(Math.min(lt.getTicksRequiredToFreeze() + 40, lt.getTicksFrozen() + 60));
        }
        if (flag(F_CHARGED)) {
            float extra = (float) getAttributeValue(Attributes.ATTACK_DAMAGE) * 0.25F;
            lt.damageCooldownTime = 0;
            lt.hurtServer(level, damageSources().source(Forces.CHARGE, this), extra);
            lt.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 10, 4), this);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, lt.getX(), lt.getY() + lt.getBbHeight() * 0.5, lt.getZ(), 10, 0.3, 0.5, 0.3, 0.2);
        }
        if (d.has(Trait.STEALER) && lt instanceof ServerPlayer sp && stolen.isEmpty()) steal(sp);
        return hit;
    }

    private void steal(ServerPlayer sp) {
        var inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(CoreApi.ESSENCE_SHARD.get())) {
                stolen = s.split(Math.min(s.getCount(), 1 + random.nextInt(3)));
                inv.setChanged();
                break;
            }
        }
        robbed = sp;
        fleeTicks = 200;
        setTarget(null);
        playSound(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 1.0F, 1.4F);
        sp.sendOverlayMessage(Component.translatable(stolen.isEmpty() ? "awaken.mobs.pickpocket.empty" : "awaken.mobs.pickpocket.stole"));
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return !(target instanceof AwakenMob) && dev.awaken.core.api.GateHooks.mayTarget(this, target) && super.canAttack(target);
    }

    @Override
    protected boolean considersEntityAsAlly(Entity other) {
        return other instanceof AwakenMob || super.considersEntityAsAlly(other);
    }

    // ---- death, rising, volatility -------------------------------------------------------------------------------

    /** Ticks an echoing creature lies fallen before it gets up (a kit body times its reassembly to end on it). */
    public static final int FALL_TICKS = 50;

    private boolean canRise() {
        return flag(F_ECHO) && !flag(F_RISEN) && !flag(F_DECOY) && !Forces.hasRisen(this);
    }

    /** What a body lying fallen can't shrug off: somebody's blow. Fire, a fall, a poison's tick and its own kind's blasts pass over it. */
    private static boolean finishes(DamageSource source) {
        return source.getEntity() instanceof LivingEntity by && !(by instanceof AwakenMob);
    }

    /** What's left in a body lying fallen: one real blow ends it. */
    protected float fallenHealth() {
        return 1.0F;
    }

    @Override
    public void die(DamageSource source) {
        if (!isRemoved() && !dead && level() instanceof ServerLevel sl && canRise()) {
            // Echoing: fall, then get up once at half health. No death event, no loot until the real death, and a blow
            // while it lies is that death (SPEC §47.16): the rise is spent now, so nothing brings it back a second way.
            setHealth(fallenHealth());
            setFlag(F_FALLEN, true);
            fallenTicks = FALL_TICKS;
            Forces.markRisen(this);
            damageCooldownTime = 0; // the blow that felled it set this: the next one lands at once
            guardTicks = 0;
            setFlag(F_GUARDING, false);
            setFlag(F_PHASED, false);
            setTarget(null);
            getNavigation().stop();
            sl.sendParticles(ParticleTypes.SOUL, getX(), getY() + 0.5, getZ(), 12, 0.4, 0.3, 0.4, 0.02);
            playSound(MobSounds.RISE.get(), 1.0F, 0.7F);
            return;
        }
        super.die(source);
        if (dead && level() instanceof ServerLevel sl) {
            // a flier killed in the air falls in its death throes and lies on the ground, never hangs there (SPEC §47.12);
            // dead, its server step no longer turns this back on, and a kit boss's script decides its own fall
            if (def().flies() && isNoGravity() && !isInWater() && !scriptedFight()) setNoGravity(false);
            onDied(sl, source);
            if (bar != null) bar.removeAllPlayers();
        }
    }

    /** Server, once, after a real death. */
    protected void onDied(ServerLevel level, DamageSource source) {
        MobDef d = def();
        // a Volatile body bursts once (SPEC §47.14): its reach shows where it fell and fills to the blast; a fuse that was
        // already running keeps its own
        boolean volatileBody = Forces.has(this, Forces.Tag.VOLATILE) || d.has(Trait.FUSE);
        if (volatileBody && fuseBurst == null && role().role() != MobRole.Role.BOSS && !flag(F_DECOY)) burst(level, dev.awaken.core.api.FairShare.BURST_FUSE);
        fuseBurst = null;
        if (d.has(Trait.DEATH_CLOUD)) deathCloud(level, 100, 0.25F);
        if (d.has(Trait.DEATH_SHARDS)) Abilities.nova(level, this, 8, d.theme.bolt, 0.6F, null);
        if (d.has(Trait.SPLITS) && !flag(F_SPLIT_CHILD)) split(level);
    }

    /**
     * The spores a body leaves where it fell (SPEC §47.2): a field you can see, harmless for its first half second and
     * small enough to step out of; its pulses sting, with no poison (a field never carries an effect).
     */
    private void deathCloud(ServerLevel level, int life, float pulse) {
        Hazards.cloud(level, this, position(), Carriers.FIELD_MAX, life, (float) getAttributeValue(Attributes.ATTACK_DAMAGE) * pulse, BoltKind.SPORE, null,
                Carriers.FIELD_SAFE);
        Carriers.field(level, this, position(), Carriers.FIELD_MAX, life + Carriers.FIELD_SAFE);
    }

    private void split(ServerLevel level) {
        for (int i = 0; i < 2; i++) {
            AwakenMob child = (AwakenMob) getType().create(level, EntitySpawnReason.MOB_SUMMONED);
            if (child == null) continue;
            child.snapTo(getX() + (i == 0 ? -0.6 : 0.6), getY() + 0.2, getZ(), getYRot(), 0);
            child.setFlag(F_SPLIT_CHILD, true);
            MobRole r = role();
            child.configure(r.contentLevel(), new MobRole(MobRole.Role.NORMAL, r.contentLevel(), r.theme(), java.util.Optional.empty(), ""), Set.of());
            AttributeInstance sc = child.getAttribute(Attributes.SCALE);
            if (sc != null) sc.addOrReplacePermanentModifier(new AttributeModifier(Awaken.id("mobs_split"), -0.45, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            AttributeInstance hp = child.getAttribute(Attributes.MAX_HEALTH);
            if (hp != null) hp.addOrReplacePermanentModifier(new AttributeModifier(Awaken.id("mobs_split_health"), -0.6, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            child.setHealth(child.getMaxHealth());
            child.setPersistenceRequired();
            child.settle(); // ±0.6 from the parent, and a scaled body of its own: it may not fit there
            level.addFreshEntity(child);
        }
    }

    private void rise(ServerLevel level) {
        setFlag(F_FALLEN, false);
        setFlag(F_RISEN, true);
        setHealth(getMaxHealth() * 0.5F);
        level.sendParticles(ParticleTypes.SCULK_SOUL, getX(), getY() + 1.0, getZ(), 16, 0.4, 0.6, 0.4, 0.05);
        playSound(MobSounds.RISE.get(), 1.2F, 1.1F);
    }

    /** A dormant creature wakes (a player near, or struck). Overridable: the seep heart wakes with a moment of its own. */
    protected void wake(ServerLevel level) {
        if (!flag(F_DORMANT)) return;
        setFlag(F_DORMANT, false);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + getBbHeight() * 0.6, getZ(), 20, 0.5, 0.6, 0.5, 0.1);
        playSound(MobSounds.TELEGRAPH_HEAVY.get(), 1.0F, 1.4F);
    }

    void poof(ServerLevel level) {
        level.sendParticles(ParticleTypes.POOF, getX(), getY() + getBbHeight() * 0.5, getZ(), 10, 0.3, 0.5, 0.3, 0.02);
        playSound(net.minecraft.sounds.SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.8F, 1.4F);
        discard();
    }

    /** A FUSE creature's fuse, in ticks (vanilla's creeper's). */
    static final int FUSE = 30;

    /**
     * This body's burst {@code fuse} ticks from now (SPEC §47.14): its reach (its blast power x 2, an elite's wider) drawn
     * on the ground at once, one blast scaled to its rank when it fills. Volatile bodies and FUSE creatures alike.
     */
    Carriers.Carrier burst(ServerLevel level, int fuse) {
        boolean elite = role().role() == MobRole.Role.ELITE;
        float power = def().blast * (elite ? dev.awaken.core.api.FairShare.BURST_ELITE_REACH : 1.0F);
        return Carriers.burst(level, this, position(), getBbHeight() * 0.4F, power, dev.awaken.core.api.FairShare.burstPeak(role().contentLevel(), elite), fuse);
    }

    @Override
    protected boolean shouldDropLoot(ServerLevel level) {
        return !flag(F_DECOY) && super.shouldDropLoot(level);
    }

    @Override
    public boolean shouldDropExperience() {
        return !flag(F_DECOY) && super.shouldDropExperience();
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        if (!stolen.isEmpty()) {
            spawnAtLocation(level, stolen);
            stolen = ItemStack.EMPTY;
        }
        if (killedByPlayer) Mobs.eliteCoreDrop(level, this, source);
    }

    // ---- bars ----------------------------------------------------------------------------------------------------

    private Component barName() {
        return syncedRole() == MobRole.Role.WARDEN ? getDisplayName().copy().append(" · Warden") : getDisplayName();
    }

    protected void ensureBar() {
        if (bar != null || level().isClientSide()) return;
        bar = new ServerBossEvent(Mth.createInsecureUUID(random), barName(), def().barColor,
                role().role() == MobRole.Role.BOSS ? def().tier.overlay() : BossEvent.BossBarOverlay.PROGRESS);
        bar.setProgress(getHealth() / getMaxHealth());
        if (role().role() == MobRole.Role.BOSS) bar.setDarkenScreen(def().tier == Tier.FINAL || def().tier == Tier.SOVEREIGN);
        barVisible(true);
    }

    protected void barVisible(boolean visible) {
        if (bar != null) bar.setVisible(visible);
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        if (bar == null && (syncedRole() == MobRole.Role.WARDEN || syncedRole() == MobRole.Role.BOSS || syncedRole() == MobRole.Role.NIGHTMARE)) ensureBar();
        watchers.add(player);
        if (bar != null && sameStorey(player)) bar.addPlayer(player);
        if (bar != null) bindPlate(player);
    }

    /** Ties this mob's bar to it for the player's Boss Plate (SPEC §35.1): its kind, phase marks and glow. */
    protected void bindPlate(ServerPlayer player) {
        if (bar == null) return;
        MobDef d = def();
        float[] marks = new float[Math.max(0, d.phases.size() - 1)];
        for (int i = 1; i < d.phases.size(); i++) marks[i - 1] = d.phases.get(i).below();
        BossPlates.bind(player, bar.getId(), getId(), syncedRole() == MobRole.Role.WARDEN ? BossPlates.Kind.WARDEN : BossPlates.Kind.LORD, marks, d.glow);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        watchers.remove(player);
        if (bar != null) bar.removePlayer(player);
    }

    private boolean sameStorey(ServerPlayer p) {
        return Math.abs(p.getY() - getY()) <= BAR_STOREY && dev.awaken.core.api.GateHooks.showsBossBar(this, p);
    }

    private void refreshBarPlayers() {
        for (ServerPlayer p : watchers) {
            boolean near = sameStorey(p), has = bar.getPlayers().contains(p);
            if (near && !has) bar.addPlayer(p);
            else if (!near && has) bar.removePlayer(p);
        }
    }

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        if (bar != null) bar.setName(barName());
    }

    public @Nullable ServerBossEvent bar() {
        return bar;
    }

    // ---- misc behaviour ----------------------------------------------------------------------------------------

    @Override
    public boolean removeWhenFarAway(double distSqr) {
        return !def().tier.isBoss() && def().tier != Tier.WARDEN && super.removeWhenFarAway(distSqr) && !Watched.now(this);
    }

    /**
     * Before it is in the world (SPEC "Fliers find their way", §39.12): a body that doesn't fit where it was put (the scaled body
     * of a beast placed by its type's box, an elite grown a size) moves to the nearest place it fits, a big flier to
     * open air with room for its wings. Nobody has seen it yet, so this is no teleport.
     */
    public void settle() {
        if (noPhysics || def().has(Trait.NOCLIP)) return;
        refreshDimensions(); // the scaled body from its first tick, not the type's box
        Vec3 at = position();
        if (def().flies()) {
            if (FlightRoom.big(this) && !FlightRoom.free(this)) {
                Vec3 up = FlightRoom.roomAbove(this, at.x, at.y, at.z);
                if (up != null) {
                    setPos(up);
                    return;
                }
            }
            for (int lift = 0; lift <= 6; lift++) {
                if (FlightRoom.passes(this, at.x, at.y + lift, at.z, 0.05)) {
                    if (lift > 0) setPos(at.x, at.y + lift, at.z);
                    return;
                }
            }
            return;
        }
        if (fitsAt(at.x, at.y, at.z)) return;
        // a walker: up over a carpet or a bush, else a step or three aside onto the same ground
        for (double lift : SETTLE_LIFTS) {
            if (fitsAt(at.x, at.y + lift, at.z)) {
                setPos(at.x, at.y + lift, at.z);
                return;
            }
        }
        for (int r = 1; r <= 3; r++) {
            for (int i = 0; i < 8; i++) {
                double a = i * Mth.TWO_PI / 8, x = at.x + Mth.cos((float) a) * r, z = at.z + Mth.sin((float) a) * r;
                for (int dy = 0; dy <= 1; dy++) {
                    if (fitsAt(x, at.y + dy, z) && !level().noBlockCollision(this, getDimensions(getPose()).makeBoundingBox(x, at.y + dy - 0.5, z).deflate(0.05, 0, 0.05))) {
                        setPos(x, at.y + dy, z);
                        return;
                    }
                }
            }
        }
    }

    private static final double[] SETTLE_LIFTS = {0.07, 0.5, 1.0, 2.0};

    private boolean fitsAt(double x, double y, double z) {
        return level().noBlockCollision(this, getDimensions(getPose()).makeBoundingBox(x, y, z).deflate(1.0E-4));
    }

    /**
     * A body caught inside a block (one saved there, or put there by something that didn't check its scaled body) for a
     * second walks out, or pushes through the leaves (Unwedge). Fliers have their own way; what is held, or hung, is left be.
     */
    private void unwedge() {
        if (wedgeOut != null || noPhysics || isNoGravity() || isVehicle() || isPassenger() || def().has(Trait.NOCLIP) || meantToBeInBlocks()) return;
        if (!Unwedge.inside(this)) {
            wedged = 0;
            return;
        }
        if (++wedged < 2) return;
        wedged = 0;
        wedgeOut = Unwedge.wayOut(this, false, 0.05, false);
    }

    protected boolean meantToBeInBlocks() {
        return false;
    }

    /** Through the binoculars a creature is as big on screen as one this much nearer: the distance it stops drawing at scales too. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double zoom = dev.awaken.core.api.CameraHooks.zoom();
        return super.shouldRenderAtSqrDistance(zoom > 1.0 ? distance / (zoom * zoom) : distance);
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource damageSource) {
        return !def().flies() && super.causeFallDamage(fallDistance, damageModifier, damageSource);
    }

    @Override
    protected void checkFallDamage(double ya, boolean onGround, BlockState onState, BlockPos pos) {
        if (!def().flies()) super.checkFallDamage(ya, onGround, onState, pos);
    }

    @Override
    public boolean fireImmune() {
        return def().has(Trait.FIRE_IMMUNE) || super.fireImmune();
    }

    @Override
    public boolean isPushable() {
        return !def().tier.isBoss() && super.isPushable();
    }

    @Override
    public boolean canUsePortal(boolean ignorePassenger) {
        return !def().tier.isBoss() && super.canUsePortal(ignorePassenger);
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return flag(F_DORMANT) || flag(F_FALLEN) ? null : def().model.voice.ambient;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return def().model.voice.hurt;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return def().model.voice.death;
    }

    @Override
    public float getVoicePitch() {
        float s = Math.max(0.35F, getScale());
        return Mth.clamp((float) (1.0 / Math.sqrt(s)), 0.5F, 1.6F) * (0.95F + random.nextFloat() * 0.1F);
    }

    @Override
    public int getAmbientSoundInterval() {
        return def().tier.isBoss() ? 160 : 240;
    }

    public void playLevelSound(SoundEvent sound, float volume, float pitch) {
        level().playSound(null, getX(), getY(), getZ(), sound, SoundSource.HOSTILE, volume, pitch);
    }

    // ---- save ----------------------------------------------------------------------------------------------------

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putInt("awaken_flags", entityData.get(DATA_FLAGS) & SAVED_FLAGS);
        out.putInt("awaken_decoy", decoyTicks);
        if (!stolen.isEmpty()) out.store("awaken_stolen", ItemStack.CODEC, stolen);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        int saved = in.getIntOr("awaken_flags", entityData.get(DATA_FLAGS) & SAVED_FLAGS);
        entityData.set(DATA_FLAGS, (entityData.get(DATA_FLAGS) & ~SAVED_FLAGS) | saved);
        decoyTicks = in.getIntOr("awaken_decoy", 0);
        stolen = in.read("awaken_stolen", ItemStack.CODEC).orElse(ItemStack.EMPTY);
        entityData.set(DATA_ROLE, (byte) role().role().ordinal());
        if (bar != null) bar.setName(barName());
    }

    // ---- client look ---------------------------------------------------------------------------------------------

    /** The look {@link #look} filled last, without filling it again (null before it is first drawn). */
    public @Nullable AwLook lastLook() {
        return look;
    }

    /** Fills and returns this entity's reusable look (client render thread). */
    public AwLook look(float partialTicks) {
        AwLook l = look;
        if (l == null) look = l = new AwLook();
        MobDef d = def();
        int flags = entityData.get(DATA_FLAGS);
        int tint = d.tint, kit = 0xFFFFFF;
        if ((flags & F_FROSTED) != 0) { tint = mix(tint, 0xBFE8FF, 0.45F); kit = mix(kit, 0xBFE8FF, 0.45F); }
        if ((flags & F_CHARGED) != 0) { tint = mix(tint, 0xE6F4FF, 0.3F); kit = mix(kit, 0xE6F4FF, 0.3F); }
        if ((flags & F_RISEN) != 0) { tint = mix(tint, 0x9AA8D0, 0.35F); kit = mix(kit, 0x9AA8D0, 0.35F); }
        boolean haunted = (flags & F_HAUNTED) != 0 || (flags & F_DECOY) != 0;
        float alpha = 1.0F;
        if (haunted) {
            alpha = (flags & F_PHASED) != 0 ? 0.25F + 0.1F * Mth.sin((tickCount + partialTicks) * 0.8F) : 0.62F;
            tint = mix(tint, 0xB8C4FF, 0.35F);
            kit = mix(kit, 0xB8C4FF, 0.35F);
        }
        l.translucent = haunted;
        l.tint = ((int) (alpha * 255) << 24) | (tint & 0xFFFFFF);
        l.kitTint = ((int) (alpha * 255) << 24) | (kit & 0xFFFFFF);
        int tele = entityData.get(DATA_TELEGRAPH);
        l.telegraph = tele > 0 ? Math.min(1.0F, tele / 20.0F) : 0.0F;
        float pulse = 0.5F + 0.5F * Mth.sin((tickCount + partialTicks) * (tele > 0 ? 0.9F : 0.12F));
        MobRole.Role r = syncedRole();
        float base = r == MobRole.Role.BOSS || r == MobRole.Role.WARDEN ? 0.8F : r == MobRole.Role.ELITE ? 0.7F : 0.45F;
        l.glow = tele > 0 ? 0.7F + 0.3F * pulse : (flags & F_DORMANT) != 0 ? 0.05F : base + 0.2F * pulse;
        l.flash = ((flags & F_VOLATILE) != 0 && deathTime > 0) || (flags & F_FUSING) != 0;
        l.swell = (flags & F_FUSING) != 0 ? 1.0F - Math.min(1.0F, tele / 30.0F) : 0.0F;
        l.mimic = entityData.get(DATA_MIMIC);
        l.squish = Mth.lerp(partialTicks, oSquish, squish);
        l.upsideDown = d.has(Trait.UPSIDE_DOWN);
        l.fallen = (flags & F_FALLEN) != 0;
        l.hurt = hurtTime > 0 && hurtDuration > 0 ? Math.max(0.0F, (hurtTime - partialTicks) / hurtDuration) : 0.0F;
        l.aggressive = isAggressive();
        return l;
    }

    private static int mix(int a, int b, float t) {
        int r = (int) Mth.lerp(t, (a >> 16) & 255, (b >> 16) & 255);
        int g = (int) Mth.lerp(t, (a >> 8) & 255, (b >> 8) & 255);
        int bl = (int) Mth.lerp(t, a & 255, b & 255);
        return (r << 16) | (g << 8) | bl;
    }
}
