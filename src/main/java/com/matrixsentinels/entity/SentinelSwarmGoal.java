package com.matrixsentinels.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Swarm roaming: three or more Sentinels close together fly around the area as one group.
 *
 * The swarm's leader (lowest id) picks where the swarm goes: a spot 14–26 blocks away, a few blocks above the
 * ground, turning left or right from its last heading so the swarm wanders instead of pacing back and forth.
 * Every member flies to its own place in a loose, slowly churning formation around that spot
 * ({@link SentinelEntity#slotOffset}), so no two aim at the same point; flocking in the move control keeps them
 * apart, matches their headings and adds jitter.
 */
public class SentinelSwarmGoal extends Goal {

    private static final double FORMATION_RADIUS = 5.5;
    private static final double MIN_CLEARANCE = 3.0;     // blocks above the ground while roaming

    private final SentinelEntity sentinel;
    private float heading = Float.NaN;                    // leader only: direction the swarm last headed

    public SentinelSwarmGoal(SentinelEntity sentinel) {
        this.sentinel = sentinel;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        return sentinel.getTarget() == null && sentinel.inSwarm();
    }

    @Override
    public void start() {
        sentinel.setGroundMode(false);
        sentinel.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        SentinelEntity leader = sentinel.swarmLeader();
        if (leader == sentinel) {
            sentinel.tickSwarmGoal();
            Vec3 goal = sentinel.swarmGoal();
            if (goal == null || sentinel.swarmGoalTicks() <= 0 || sentinel.swarmCentre().distanceTo(goal) < 4.0) {
                pickNextGoal();
            }
        }

        Vec3 goal = leader.swarmGoal() != null ? leader.swarmGoal() : sentinel.swarmCentre().add(0, MIN_CLEARANCE, 0);
        Vec3 aim = goal.add(sentinel.slotOffset(FORMATION_RADIUS, -1.5, 1.5));

        // Keep clear of the ground under it, so the swarm flows over hills instead of into them.
        Double floor = sentinel.distanceToFloor(MIN_CLEARANCE + 1.0);
        if (floor != null && aim.y < sentinel.getY() + (MIN_CLEARANCE - floor)) {
            aim = new Vec3(aim.x, sentinel.getY() + (MIN_CLEARANCE - floor), aim.z);
        }
        sentinel.getMoveControl().setWantedPosition(aim.x, aim.y, aim.z, SentinelEntity.SWARM_SPEED);
    }

    /** Leader: choose the swarm's next spot, turning up to ~90° from the last heading. */
    private void pickNextGoal() {
        Vec3 centre = sentinel.swarmCentre();
        if (Float.isNaN(heading)) heading = sentinel.getRandom().nextFloat() * Mth.TWO_PI;
        heading += (sentinel.getRandom().nextFloat() * 2 - 1) * 1.6f;
        double distance = 14 + sentinel.getRandom().nextDouble() * 12;
        double x = centre.x + Mth.cos(heading) * distance;
        double z = centre.z + Mth.sin(heading) * distance;

        Vec3 from = new Vec3(x, centre.y + 16, z);
        BlockHitResult hit = sentinel.level().clip(new ClipContext(from, from.add(0, -40, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, sentinel));
        double y = hit.getType() == HitResult.Type.BLOCK
            ? hit.getLocation().y + MIN_CLEARANCE + 1 + sentinel.getRandom().nextDouble() * 5
            : centre.y;
        sentinel.setSwarmGoal(new Vec3(x, y, z), 160 + sentinel.getRandom().nextInt(80));
    }
}
