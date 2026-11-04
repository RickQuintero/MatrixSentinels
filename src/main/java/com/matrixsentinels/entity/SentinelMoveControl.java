package com.matrixsentinels.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;

/**
 * Flight that steers the velocity toward the wanted position, every tick.
 *
 * Speed = speed modifier × FLYING_SPEED (1.0), so goals ask for an exact speed in blocks per tick
 * (see the speed constants in {@link SentinelEntity}). Velocity eases toward the desired one, which gives quick but
 * not instant insect-like acceleration. Swarm steering from {@link SentinelEntity#swarmSteer} is added on top.
 *
 * Ground mode ({@link SentinelEntity#setGroundMode}): the wanted height is replaced by "just above the floor here
 * (or just ahead)", so a walking Sentinel follows the terrain and its legs can always reach the ground.
 */
public class SentinelMoveControl extends MoveControl {

    /** Fraction of the gap between current and desired velocity closed each tick. */
    private static final double ACCEL = 0.22;
    /** Velocity kept per tick while idle. */
    private static final double IDLE_DRAG = 0.8;
    /** How many blocks away from the wanted point it starts slowing down. */
    private static final double BRAKE_DISTANCE = 2.0;

    private final SentinelEntity sentinel;

    public SentinelMoveControl(SentinelEntity sentinel) {
        super(sentinel);
        this.sentinel = sentinel;
    }

    @Override
    public void tick() {
        Vec3 v = mob.getDeltaMovement();
        mob.setZza(0);
        mob.setYya(0);
        if (operation != Operation.MOVE_TO) {
            mob.setDeltaMovement(v.scale(IDLE_DRAG).add(sentinel.swarmSteer(0.0)));
            return;
        }
        operation = Operation.WAIT;   // goals and navigation re-request every tick

        double speed = speedModifier * mob.getAttributeValue(Attributes.FLYING_SPEED);
        Vec3 to = new Vec3(wantedX - mob.getX(), wantedY - mob.getY(), wantedZ - mob.getZ());
        if (sentinel.isGroundMode()) {
            Double floorY = sentinel.walkingFloorY(to);
            to = new Vec3(to.x, floorY == null ? -0.5 : floorY + SentinelEntity.WALK_HOVER - mob.getY(), to.z);
        }
        double dist = to.length();
        Vec3 desired = dist < 1.0E-4 ? Vec3.ZERO
            : to.scale(Math.min(speed, speed * dist / BRAKE_DISTANCE) / dist);
        desired = desired.add(sentinel.swarmSteer(speed));

        Vec3 next = v.add(desired.subtract(v).scale(ACCEL));
        if (sentinel.isGroundMode()) {
            // Follow the terrain height directly (no easing), so it rises onto a step before bumping into it.
            next = new Vec3(next.x, Mth.clamp(to.y * 0.5, -0.5, 0.5), next.z);
        }
        mob.setDeltaMovement(next);
        mob.setSpeed((float) speed);

        if (desired.horizontalDistanceSqr() > 1.0E-4) {
            float yaw = (float) (Mth.atan2(desired.z, desired.x) * Mth.RAD_TO_DEG) - 90.0f;
            mob.setYRot(rotlerp(mob.getYRot(), yaw, 30.0f));
        }
    }
}
