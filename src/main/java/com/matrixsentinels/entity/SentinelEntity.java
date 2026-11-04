package com.matrixsentinels.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * The Sentinel: a machine that scuttles over the ground on ten tentacle legs and swims through the air like a squid.
 * Whether it walks or flies is decided by its height above the floor (see {@link SentinelLimbs}), not by what it's doing.
 *
 * Server: steered flight ({@link SentinelMoveControl}) that follows the terrain while walking, patrol / swarm / hunt
 * goals and a melee strike. When three or more Sentinels are close together they become a swarm: they flock
 * (separation, alignment, cohesion, insect-like jitter), roam together in the air, share targets, and attack from
 * their own places around the prey, a couple at a time.
 * Client: {@link SentinelLimbs} plants the legs each tick; the model turns that into tentacle poses each frame.
 * Only two values are synced (hunting, target id) plus an entity event when it strikes.
 */
public class SentinelEntity extends Monster implements GeoEntity {

    // ── Tuning ──────────────────────────────────────────────────────────────

    /** Height of the entity's feet above the floor while walking, in blocks. All ten legs reach the floor from here. */
    public static final double WALK_HOVER = 0.3;
    /** Distance from the target (centre to centre) at which the Sentinel can strike, in blocks. */
    public static final double STRIKE_REACH = 2.1;
    public static final int STRIKE_COOLDOWN = 22;
    /** Length of the arm-strike animation, in ticks. */
    public static final int STRIKE_ANIM_TICKS = 10;
    private static final byte EVENT_STRIKE = 4;

    // Speeds in blocks per tick (x 20 = blocks per second). FLYING_SPEED is 1.0, so goals pass these directly.
    /** Patrolling on foot: 2.6 blocks/s, a walk. */
    public static final double WALK_SPEED = 0.13;
    /** Chasing on foot: 5.8 blocks/s, about a sprinting player. */
    public static final double RUN_SPEED = 0.29;
    /** A swarm cruising around: 7 blocks/s. */
    public static final double SWARM_SPEED = 0.35;
    /** Chasing in the air: 11 blocks/s. */
    public static final double AIR_SPEED = 0.55;
    /** Top speed when prey runs away fast: 20 blocks/s (72 km/h), roughly a player gliding with an Elytra. */
    public static final double AIR_MAX_SPEED = 1.0;

    /** Sentinels within this many blocks count as one swarm. */
    public static final double SWARM_RADIUS = 14.0;
    /** Swarm behaviour starts at this many Sentinels together (this one included). */
    public static final int SWARM_MIN = 3;
    /** Personal space inside a swarm, in blocks. */
    private static final double SEPARATION = 3.2;

    // ── Synced state ────────────────────────────────────────────────────────

    private static final EntityDataAccessor<Boolean> DATA_HUNTING =
        SynchedEntityData.defineId(SentinelEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_TARGET_ID =
        SynchedEntityData.defineId(SentinelEntity.class, EntityDataSerializers.INT);

    // ── Runtime state ───────────────────────────────────────────────────────

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final SentinelLimbs limbs = new SentinelLimbs();
    private List<SentinelEntity> neighbours = List.of();   // server: refreshed every few ticks
    private boolean groundMode;                             // server: set by the active goal
    private boolean diving;                                 // server: committed to a strike run
    @Nullable private Vec3 swarmGoal;                       // server: where the swarm heads (used on the leader)
    private int swarmGoalTicks;
    private int strikeAnim;
    private int strikeAnimPrev;

    public SentinelEntity(EntityType<? extends SentinelEntity> type, Level level) {
        super(type, level);
        this.moveControl = new SentinelMoveControl(this);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 40.0)
            .add(Attributes.ATTACK_DAMAGE, 6.0)
            .add(Attributes.ARMOR, 4.0)
            .add(Attributes.MOVEMENT_SPEED, RUN_SPEED)
            .add(Attributes.FLYING_SPEED, 1.0)      // speeds are absolute, see the constants above
            .add(Attributes.FOLLOW_RANGE, 48.0)
            .add(Attributes.KNOCKBACK_RESISTANCE, 0.4);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_HUNTING, false);
        builder.define(DATA_TARGET_ID, -1);
    }

    // ── AI ──────────────────────────────────────────────────────────────────

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new SentinelHuntGoal(this));
        this.goalSelector.addGoal(4, new SentinelSwarmGoal(this));
        this.goalSelector.addGoal(5, new SentinelPatrolGoal(this));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16.0f));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers(SentinelEntity.class));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    /** The whole machine is the head: it faces its prey while hunting, otherwise the way it moves (or looks, when still). */
    @Override
    protected BodyRotationControl createBodyControl() {
        return new BodyRotationControl(this) {
            @Override
            public void clientTick() {
                SentinelEntity s = SentinelEntity.this;
                boolean moving = s.getDeltaMovement().horizontalDistanceSqr() > 0.0004;
                float want = moving && !s.isHunting() ? s.getYRot() : s.yHeadRot;
                s.yBodyRot = Mth.approachDegrees(s.yBodyRot, want, 15.0f);
            }
        };
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if ((tickCount + getId()) % 4 == 0) {
            neighbours = level().getEntitiesOfClass(SentinelEntity.class, getBoundingBox().inflate(SWARM_RADIUS),
                s -> s != this && s.isAlive());
        }
        LivingEntity target = getTarget();
        boolean hunting = target != null && target.isAlive();
        entityData.set(DATA_HUNTING, hunting);
        entityData.set(DATA_TARGET_ID, hunting ? target.getId() : -1);
        if (hunting && tickCount % 10 == 0) {
            alertSwarm(target);
        }
        if (!hunting && getNavigation().isDone() && !inSwarm()) {
            settleToWalkHeight();
        }
    }

    /** One Sentinel that sees prey tells the rest of its swarm. */
    private void alertSwarm(LivingEntity target) {
        if (!inSwarm()) return;
        for (SentinelEntity n : neighbours) {
            if (n.getTarget() == null && n.canAttack(target)) n.setTarget(target);
        }
    }

    /** While idle and alone, drift down (or up) until the feet hover just above the floor so the legs can reach it. */
    private void settleToWalkHeight() {
        Double floor = distanceToFloor(4.0);
        Vec3 v = getDeltaMovement();
        if (floor == null) {
            setDeltaMovement(v.x, Math.max(v.y - 0.06, -0.5), v.z);
        } else if (floor > WALK_HOVER + 0.2) {
            setDeltaMovement(v.x, Math.max(v.y - 0.05, -0.3), v.z);
        } else if (floor < WALK_HOVER - 0.12) {
            setDeltaMovement(v.x, Math.min(v.y + 0.04, 0.2), v.z);
        }
    }

    /** Distance from the feet straight down to the first solid block, or null if nothing within {@code max}. */
    @Nullable
    public Double distanceToFloor(double max) {
        Vec3 from = position().add(0, 0.05, 0);
        BlockHitResult hit = level().clip(new ClipContext(from, from.add(0, -max, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.BLOCK ? from.y - hit.getLocation().y : null;
    }

    /**
     * Floor height to walk at: the higher of the floor right here and the floor a block ahead in {@code heading},
     * so it rises onto a step before bumping into it. Null when there's no floor within 4 blocks (a cliff edge).
     */
    @Nullable
    public Double walkingFloorY(Vec3 heading) {
        Double here = floorYAt(getX(), getZ());
        Vec3 flat = new Vec3(heading.x, 0, heading.z);
        if (flat.lengthSqr() < 1.0E-4) return here;
        Vec3 ahead = position().add(flat.normalize().scale(0.9));
        Double there = floorYAt(ahead.x, ahead.z);
        if (here == null) return there;
        return there == null ? here : Math.max(here, there);
    }

    @Nullable
    private Double floorYAt(double x, double z) {
        Vec3 from = new Vec3(x, getY() + 1.3, z);
        BlockHitResult hit = level().clip(new ClipContext(from, from.add(0, -5.3, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getLocation().y >= from.y - 1.0E-3) return null;
        return hit.getLocation().y;
    }

    // ── Swarm ───────────────────────────────────────────────────────────────

    /** True when enough Sentinels are close together to act as a swarm (server side). */
    public boolean inSwarm() {
        return neighbours.size() + 1 >= SWARM_MIN;
    }

    /** Centre of this Sentinel's swarm, or its own position when it's alone. */
    public Vec3 swarmCentre() {
        if (neighbours.isEmpty()) return position();
        Vec3 sum = position();
        for (SentinelEntity n : neighbours) sum = sum.add(n.position());
        return sum.scale(1.0 / (neighbours.size() + 1));
    }

    /** The swarm member with the lowest id decides where the swarm goes. */
    public SentinelEntity swarmLeader() {
        SentinelEntity leader = this;
        for (SentinelEntity n : neighbours) if (n.getId() < leader.getId()) leader = n;
        return leader;
    }

    @Nullable public Vec3 swarmGoal() { return swarmGoal; }
    public int swarmGoalTicks() { return swarmGoalTicks; }
    public void setSwarmGoal(@Nullable Vec3 goal, int ticks) { swarmGoal = goal; swarmGoalTicks = ticks; }
    public void tickSwarmGoal() { if (swarmGoalTicks > 0) swarmGoalTicks--; }

    /**
     * This Sentinel's own place in a formation around a point: spread round the circle by the golden angle, so every
     * member gets a different spot, and drifting slowly so the formation keeps churning instead of freezing.
     */
    public Vec3 slotOffset(double radius, double minUp, double maxUp) {
        int id = getId();
        double spin = (id % 2 == 0 ? 1 : -1) * 0.012 * tickCount;
        double angle = id * 2.39996 + spin;
        double r = radius * (0.7 + 0.3 * Math.sin(tickCount * 0.021 + id * 1.7));
        double up = minUp + (maxUp - minUp) * (0.5 + 0.5 * Math.sin(tickCount * 0.033 + id * 0.9));
        return new Vec3(Math.cos(angle) * r, up, Math.sin(angle) * r);
    }

    public boolean isDiving() { return diving; }
    public void setDiving(boolean diving) { this.diving = diving; }

    public boolean isGroundMode() { return groundMode; }
    public void setGroundMode(boolean groundMode) { this.groundMode = groundMode; }

    /** How many swarm-mates are diving at the prey right now. */
    public int divingNeighbours() {
        int n = 0;
        for (SentinelEntity s : neighbours) if (s.isDiving()) n++;
        return n;
    }

    /**
     * Flocking velocity added on top of whatever the goal wants:
     * separation (strong, keeps each one out of the others' space), alignment (match the group's heading),
     * cohesion (only pulls in stragglers far from the centre) and a little insect jitter.
     * Separation applies whenever another Sentinel is too close; the rest only in a swarm.
     */
    public Vec3 swarmSteer(double speed) {
        if (neighbours.isEmpty()) return Vec3.ZERO;
        Vec3 separation = Vec3.ZERO, heading = Vec3.ZERO;
        for (SentinelEntity n : neighbours) {
            Vec3 away = position().subtract(n.position());
            double d = away.length();
            if (d < 1.0E-3) {   // exactly on top of each other: split along an id-based direction
                away = new Vec3(getId() % 2 == 0 ? 1 : -1, 0.2, getId() % 3 - 1);
            }
            if (d < SEPARATION) separation = separation.add(away.normalize().scale((SEPARATION - d) / SEPARATION));
            heading = heading.add(n.getDeltaMovement());
        }
        Vec3 steer = separation.scale(0.32);
        if (!inSwarm()) return steer;

        heading = heading.scale(1.0 / neighbours.size()).subtract(getDeltaMovement());
        Vec3 toCentre = swarmCentre().subtract(position());
        double far = toCentre.length() - 7.0;
        Vec3 cohesion = far > 0 ? toCentre.normalize().scale(Math.min(0.1, far * 0.02)) : Vec3.ZERO;

        double t = tickCount * 0.3 + getId() * 7.31;
        double amp = 0.03 + 0.12 * Math.min(speed, 0.6);
        Vec3 jitter = new Vec3(Math.sin(t) + 0.5 * Math.sin(t * 2.3), 0.7 * Math.sin(t * 1.7 + 1.1),
            Math.cos(t * 1.3) + 0.5 * Math.cos(t * 3.1)).scale(amp * 0.5);

        return steer.add(heading.scale(0.1)).add(cohesion).add(jitter);
    }

    // ── Movement ────────────────────────────────────────────────────────────

    @Override
    public boolean isNoGravity() {
        return isAlive();   // falls when it dies
    }

    @Override
    public void travel(Vec3 input) {
        if (!isAlive() || isInWater() || isInLava() || !isControlledByLocalInstance()) {
            super.travel(input);
            return;
        }
        // SentinelMoveControl sets the velocity directly; here we only move (with collisions) and bleed a little energy.
        move(MoverType.SELF, getDeltaMovement());
        setDeltaMovement(getDeltaMovement().scale(0.98));
        calculateEntityAnimation(false);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    // ── Combat ─────────────────────────────────────────────────────────────

    @Override
    public boolean doHurtTarget(Entity target) {
        level().broadcastEntityEvent(this, EVENT_STRIKE);
        playSound(SoundEvents.PHANTOM_BITE, 1.0f, 0.6f);
        return super.doHurtTarget(target);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_STRIKE) {
            strikeAnim = STRIKE_ANIM_TICKS;
        } else {
            super.handleEntityEvent(id);
        }
    }

    // ── Client tick ─────────────────────────────────────────────────────────

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            strikeAnimPrev = strikeAnim;
            if (strikeAnim > 0) strikeAnim--;
            limbs.tick(this);
        }
    }

    /** Tentacles reach well outside the hitbox, so don't cull the model while they're still on screen. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(2.5);
    }

    // ── Accessors ──────────────────────────────────────────────────────────

    public boolean isHunting() {
        return entityData.get(DATA_HUNTING);
    }

    @Nullable
    public Entity getSyncedTarget() {
        int id = entityData.get(DATA_TARGET_ID);
        return id < 0 ? null : level().getEntity(id);
    }

    /** Strike animation progress, 0 (idle) to 1 (just struck), interpolated for rendering. */
    public float getStrikeProgress(float partialTick) {
        return Mth.lerp(partialTick, strikeAnimPrev, strikeAnim) / STRIKE_ANIM_TICKS;
    }

    public SentinelLimbs limbs() {
        return limbs;
    }

    // ── Sounds (vanilla placeholders until the mod has its own) ────────────

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.BEACON_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.IRON_GOLEM_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 1.4f + (random.nextFloat() - 0.5f) * 0.2f;
    }

    // ── GeckoLib ───────────────────────────────────────────────────────────

    /** No keyframe animations: every pose is procedural (see the client model). */
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
