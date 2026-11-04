package com.matrixsentinels.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Hunt the target.
 *
 * Alone: if the prey stands on something and isn't moving faster than a sprint, the Sentinel runs at it on its legs
 * ({@link SentinelEntity#RUN_SPEED}) and stops just short to strike. Otherwise it flies at it
 * ({@link SentinelEntity#AIR_SPEED}, faster if the prey is fast, up to {@link SentinelEntity#AIR_MAX_SPEED}),
 * aiming where the prey is going.
 *
 * In a swarm: each member holds its own place in a loose ring above and around the prey, and only two at a time
 * break off to dive in and strike, then return to their place. That keeps the swarm spread out and churning
 * instead of piling onto one point.
 */
public class SentinelHuntGoal extends Goal {

    private static final int MAX_LEAD_TICKS = 12;
    private static final double STAND_OFF = 1.3;     // stop this far short of a grounded target and reach with the arms
    private static final int MAX_DIVERS = 2;
    private static final int DIVE_TIMEOUT = 50;
    private static final double RING_RADIUS = 6.0;

    private final SentinelEntity sentinel;
    private Vec3 lastTargetPos = Vec3.ZERO;
    private Vec3 targetVel = Vec3.ZERO;
    private int pathIn;
    private int cooldown;
    private int diveTicks;

    public SentinelHuntGoal(SentinelEntity sentinel) {
        this.sentinel = sentinel;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = sentinel.getTarget();
        return target != null && target.isAlive() && sentinel.canAttack(target);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse() && sentinel.isWithinRestriction(sentinel.getTarget().blockPosition());
    }

    @Override
    public void start() {
        sentinel.setAggressive(true);
        lastTargetPos = sentinel.getTarget().position();
        targetVel = Vec3.ZERO;
        pathIn = 0;
        cooldown = 10 + sentinel.getRandom().nextInt(30);   // staggers a swarm's first strikes
    }

    @Override
    public void stop() {
        sentinel.setAggressive(false);
        sentinel.setDiving(false);
        sentinel.setGroundMode(false);
        sentinel.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = sentinel.getTarget();
        if (target == null) return;

        // How fast the prey really moves (velocity isn't reliable for players or entities riding ships).
        Vec3 pos = target.position();
        targetVel = targetVel.lerp(pos.subtract(lastTargetPos), 0.3);
        lastTargetPos = pos;
        double targetSpeed = targetVel.length();

        Vec3 chest = pos.add(0, target.getBbHeight() * 0.6, 0);
        Vec3 centre = sentinel.position().add(0, sentinel.getBbHeight() * 0.5, 0);
        double dist = centre.distanceTo(chest);
        double half = sentinel.getBbHeight() * 0.5;
        double airSpeed = Mth.clamp(targetSpeed * 1.15, SentinelEntity.AIR_SPEED, SentinelEntity.AIR_MAX_SPEED);
        Vec3 ahead = chest.add(targetVel.scale(Math.min(MAX_LEAD_TICKS, dist / airSpeed)));

        sentinel.getLookControl().setLookAt(target, 30.0f, 30.0f);
        boolean seen = sentinel.getSensing().hasLineOfSight(target);
        if (cooldown > 0) cooldown--;

        boolean swarm = sentinel.inSwarm();
        if (sentinel.isDiving() && --diveTicks <= 0) {     // missed: go back to its place and try again later
            sentinel.setDiving(false);
            cooldown = 15;
        }
        if (swarm && !sentinel.isDiving() && cooldown == 0 && sentinel.divingNeighbours() < MAX_DIVERS) {
            sentinel.setDiving(true);
            diveTicks = DIVE_TIMEOUT;
        }

        Vec3 aim;
        double speed;
        boolean onFoot = false;
        if (swarm && !sentinel.isDiving()) {
            aim = ahead.add(sentinel.slotOffset(RING_RADIUS, 1.5, 4.5)).subtract(0, half, 0);
            speed = airSpeed;
        } else if (!swarm && target.onGround() && targetSpeed < SentinelEntity.RUN_SPEED * 1.2) {
            Vec3 flat = new Vec3(chest.x - sentinel.getX(), 0, chest.z - sentinel.getZ());
            double d = flat.length();
            Vec3 stop = d > STAND_OFF ? flat.scale((d - STAND_OFF) / d) : Vec3.ZERO;
            aim = new Vec3(sentinel.getX() + stop.x, target.getY(), sentinel.getZ() + stop.z);
            speed = SentinelEntity.RUN_SPEED;
            onFoot = true;
        } else {
            aim = ahead.add(0, 0.6 - half, 0);
            speed = airSpeed;
        }
        sentinel.setGroundMode(onFoot);

        if (seen) {
            sentinel.getNavigation().stop();
            sentinel.getMoveControl().setWantedPosition(aim.x, aim.y, aim.z, speed);
        } else if (--pathIn <= 0) {
            pathIn = 10;
            sentinel.getNavigation().moveTo(aim.x, aim.y, aim.z, speed);
        }

        boolean mayStrike = !swarm || sentinel.isDiving();
        if (mayStrike && cooldown == 0 && seen && dist <= SentinelEntity.STRIKE_REACH) {
            sentinel.doHurtTarget(target);
            sentinel.setDiving(false);
            cooldown = swarm ? SentinelEntity.STRIKE_COOLDOWN + 20 + sentinel.getRandom().nextInt(30)
                             : SentinelEntity.STRIKE_COOLDOWN;
        }
    }
}
