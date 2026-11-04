package com.matrixsentinels.entity;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Patrol, for a Sentinel on its own: walk to a random spot on the floor nearby. Ground mode makes the move control
 * follow the terrain just above the floor, so all ten legs stay on the ground.
 * Works in caves and tunnels too, because it finds the floor with a ray instead of the surface heightmap.
 */
public class SentinelPatrolGoal extends Goal {

    private static final int RANGE = 10;

    private final SentinelEntity sentinel;

    public SentinelPatrolGoal(SentinelEntity sentinel) {
        this.sentinel = sentinel;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        return sentinel.getTarget() == null
            && !sentinel.inSwarm()
            && sentinel.getNavigation().isDone()
            && sentinel.getRandom().nextInt(reducedTickDelay(50)) == 0
            && pickSpot();
    }

    @Override
    public boolean canContinueToUse() {
        return sentinel.getTarget() == null && !sentinel.inSwarm() && sentinel.getNavigation().isInProgress();
    }

    @Override
    public void start() {
        sentinel.setGroundMode(true);
    }

    @Override
    public void stop() {
        sentinel.setGroundMode(false);
    }

    private boolean pickSpot() {
        for (int attempt = 0; attempt < 6; attempt++) {
            double x = sentinel.getX() + (sentinel.getRandom().nextDouble() * 2 - 1) * RANGE;
            double z = sentinel.getZ() + (sentinel.getRandom().nextDouble() * 2 - 1) * RANGE;
            Vec3 from = new Vec3(x, sentinel.getY() + 3, z);
            BlockHitResult hit = sentinel.level().clip(new ClipContext(from, from.add(0, -9, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, sentinel));
            if (hit.getType() != HitResult.Type.BLOCK || !sentinel.level().getFluidState(hit.getBlockPos()).isEmpty()) {
                continue;
            }
            double y = hit.getLocation().y + SentinelEntity.WALK_HOVER;
            if (sentinel.getNavigation().moveTo(x, y, z, SentinelEntity.WALK_SPEED)) {
                return true;
            }
        }
        return false;
    }
}
