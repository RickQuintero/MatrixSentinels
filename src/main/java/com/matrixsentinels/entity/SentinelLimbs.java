package com.matrixsentinels.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The Sentinel's legs and its walk/fly mode. Runs on the client once per tick (so it's the same at any FPS) and is
 * owned by the entity, so it goes away with it.
 *
 * Mode: decided by height, not by what the Sentinel is doing. Close to the floor it walks and all ten tentacles are
 * legs planted on real blocks; high above the floor (or moving faster than legs could keep up) it flies and every
 * tentacle swims like a squid. {@link #fly} fades between the two, with hysteresis so it doesn't flicker.
 *
 * Legs: each tentacle has a home spot on a ring around the body (five per side, front to back). Every tick it looks
 * for floor under that spot, a little ahead of where the body is heading; if that's out of reach (a step, a drop) it
 * tries spots closer to the body. When the planted foot drifts too far it steps there in a short arc. Legs alternate
 * in two groups of five (every other leg around the ring), so half the feet are always down.
 *
 * "Model space" = GeckoLib runtime pixels: X mirrored compared to the .geo.json, model faces -Z, 16 px = 1 block.
 * The tentacle layout must match tools/gen_sentinel_model.py and the preview in tools/preview_model.py.
 */
public final class SentinelLimbs {

    // ── Layout (must match tools/gen_sentinel_model.py) ─────────────────────

    public static final int TENTACLES = 10;
    public static final int SEGMENTS = 7;
    public static final float SEGMENT_LENGTH = 5f;            // px
    public static final float TENTACLE_LENGTH = SEGMENTS * SEGMENT_LENGTH;
    public static final float COLLAR_Z = 10.5f;
    public static final float COLLAR_RADIUS = 4f;
    public static final float BODY_PIVOT_Y = 12f;

    /**
     * Home foot spot of each tentacle in model space (x, z). Tentacles keep to their own side; the ones rooted at the
     * sides of the collar take the front, the high ones the middle spots, the low ones the back, so no leg has to
     * reach across another.
     *   right side, front → back: t0, t1, t9, t2, t8      left side: t5, t4, t6, t3, t7
     */
    private static final float[][] HOME = {
        {15, -8}, {18, -1}, {15, 13}, {-15, 13}, {-18, -1},
        {-15, -8}, {-18, 6}, {-9, 20}, {9, 20}, {18, 6},
    };
    /**
     * Gait group: alternates along each side and across the body (right t0 t1 t9 t2 t8 = A B A B A,
     * left t5 t4 t6 t3 t7 = B A B A B), so every side always has feet down.
     */
    private static final int[] GROUP = {0, 1, 1, 0, 0, 1, 1, 1, 0, 0};
    /** Point the fallback search pulls footholds toward (model x, z): under the middle of the body. */
    private static final float PULL_X = 0f, PULL_Z = 4f;
    /** Fallback spots, as a fraction of the way out to the home spot; the last ones are almost under the body. */
    private static final float[] PULLS = {1.0f, 0.8f, 0.6f, 0.4f, 0.2f, 0.05f};

    // ── Walk / fly ──────────────────────────────────────────────────────────

    /** Feet within this height of the floor → walk. */
    private static final double WALK_HEIGHT = 1.0;
    /** Feet above this height → fly (between the two it keeps its current mode). */
    private static final double FLY_HEIGHT = 1.6;
    /** Horizontal speed (blocks/tick) above which legs can't keep up, so it flies even near the floor. */
    private static final double FLY_SPEED = 0.45;

    // ── Stepping ────────────────────────────────────────────────────────────

    private static final double STEP_TRIGGER = 0.4;    // drift before a leg wants to step, at walking pace
    private static final double STEP_FORCE = 1.2;      // extra drift that forces a step even out of turn
    private static final double STEP_HEIGHT = 0.3;
    private static final double MAX_LEAD = 0.7;        // how far ahead of the body (blocks) feet are placed
    private static final double MAX_REACH = (TENTACLE_LENGTH - 0.5) / 16.0;

    private final Leg[] legs = new Leg[TENTACLES];
    private boolean flying = true;
    private float fly = 1f, flyPrev = 1f;

    public SentinelLimbs() {
        for (int i = 0; i < TENTACLES; i++) legs[i] = new Leg();
    }

    private static final class Leg {
        @Nullable Vec3 planted;      // foot on the floor, world space
        @Nullable Vec3 from, to;     // current step
        int stepTick = -1;           // -1 = not stepping
        int stepTicks = 5;
        @Nullable Vec3 footPrev, foot;
        float weight, weightPrev;    // 0 = free tentacle, 1 = standing on its foot
    }

    // ── Tick ────────────────────────────────────────────────────────────────

    public void tick(SentinelEntity e) {
        // Real movement this tick (deltaMovement isn't reliable on the client for mobs).
        Vec3 vel = e.position().subtract(e.xo, e.yo, e.zo);
        double ground = vel.horizontalDistance();

        Double floor = e.distanceToFloor(FLY_HEIGHT + 1.0);
        if (!e.isAlive() || floor == null || floor > FLY_HEIGHT || ground > FLY_SPEED) {
            flying = true;
        } else if (floor < WALK_HEIGHT) {
            flying = false;
        }
        flyPrev = fly;
        fly = Mth.approach(fly, flying ? 1f : 0f, 0.15f);

        double trigger = STEP_TRIGGER + ground * 1.2;
        int stepTicks = Mth.clamp((int) Math.round(5 - ground * 9), 2, 5);
        Vec3 lead = new Vec3(vel.x, 0, vel.z).scale(stepTicks + 2);
        if (lead.length() > MAX_LEAD) lead = lead.normalize().scale(MAX_LEAD);

        for (int i = 0; i < TENTACLES; i++) {
            Leg leg = legs[i];
            leg.footPrev = leg.foot;
            leg.weightPrev = leg.weight;

            Vec3 wanted = flying ? null : findFoothold(e, i, lead);
            if (wanted == null) {
                leg.planted = null;
                leg.stepTick = -1;
            } else if (leg.planted == null) {
                leg.planted = wanted;            // grab the floor; weight fades in, so no visible snap
            } else if (leg.stepTick < 0) {
                double drift = leg.planted.distanceTo(wanted);
                if ((drift > trigger && !groupStepping(1 - GROUP[i])) || drift > STEP_FORCE + trigger) {
                    leg.from = leg.planted;
                    leg.to = wanted;
                    leg.stepTicks = stepTicks;
                    leg.stepTick = 0;
                }
            } else if (leg.to != null && leg.to.distanceTo(wanted) > 0.3) {
                leg.to = wanted;                 // retarget mid-step when the body turns or speeds up
            }

            if (leg.stepTick >= 0 && leg.from != null && leg.to != null) {
                leg.stepTick++;
                float t = Math.min(1f, leg.stepTick / (float) leg.stepTicks);
                double ease = t * t * (3 - 2 * t);
                leg.foot = leg.from.lerp(leg.to, ease).add(0, Math.sin(Math.PI * t) * STEP_HEIGHT, 0);
                if (t >= 1f) {
                    leg.planted = leg.to;
                    leg.stepTick = -1;
                }
            } else {
                leg.foot = leg.planted;
            }
            if (leg.footPrev == null) leg.footPrev = leg.foot;
            leg.weight = Mth.approach(leg.weight, leg.planted != null ? 1f : 0f, 0.34f);
        }
    }

    private boolean groupStepping(int group) {
        for (int i = 0; i < TENTACLES; i++) {
            if (GROUP[i] == group && legs[i].stepTick >= 0) return true;
        }
        return false;
    }

    /**
     * Floor under the leg's home spot (shifted by {@code lead} toward where the body is going). If that floor is out
     * of reach, try spots pulled in toward the body. Rays start just above a one-block step so legs can climb it.
     */
    @Nullable
    private Vec3 findFoothold(SentinelEntity e, int i, Vec3 lead) {
        Vec3 root = modelToWorld(rootX(i), rootY(i), COLLAR_Z, e.position(), e.yBodyRot);
        Vec3 base = e.position().add(lead);
        for (float pull : PULLS) {
            float mx = PULL_X + (HOME[i][0] - PULL_X) * pull;
            float mz = PULL_Z + (HOME[i][1] - PULL_Z) * pull;
            Vec3 spot = modelToWorld(mx, 0, mz, base, e.yBodyRot);
            Vec3 from = new Vec3(spot.x, e.getY() + 1.2, spot.z);
            BlockHitResult hit = e.level().clip(new ClipContext(from, from.add(0, -4.0, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
            if (hit.getType() != HitResult.Type.BLOCK) continue;
            if (hit.getLocation().y >= from.y - 1.0E-3) continue;   // ray started inside a wall: no floor here
            Vec3 foot = hit.getLocation().add(0, 0.02, 0);
            if (root.distanceTo(foot) <= MAX_REACH) return foot;
        }
        return null;
    }

    // ── Read by the model each frame ────────────────────────────────────────

    /** 0 while walking, 1 while flying, eased. */
    public float fly(float partialTick) {
        return Mth.lerp(partialTick, flyPrev, fly);
    }

    /** How much leg {@code i} is standing (0..1). */
    public float legWeight(int i, float partialTick) {
        Leg leg = legs[i];
        return Mth.lerp(partialTick, leg.weightPrev, leg.weight);
    }

    /** The leg's foot in world space for this frame, or null if it isn't standing. */
    @Nullable
    public Vec3 foot(int i, float partialTick) {
        Leg leg = legs[i];
        if (leg.foot == null) return null;
        Vec3 prev = leg.footPrev != null ? leg.footPrev : leg.foot;
        return prev.lerp(leg.foot, partialTick);
    }

    // ── Geometry helpers shared with the model ──────────────────────────────

    /** The four tentacles rooted at the top of the collar: they lash at prey when the Sentinel strikes. */
    public static boolean isStriker(int i) {
        return i >= 1 && i <= 4;
    }

    public static float rootX(int i) {
        return COLLAR_RADIUS * Mth.cos(i * Mth.TWO_PI / TENTACLES);
    }

    public static float rootY(int i) {
        return BODY_PIVOT_Y + COLLAR_RADIUS * Mth.sin(i * Mth.TWO_PI / TENTACLES);
    }

    /** Model space (px) → world, as GeckoLib renders it: rotate by (180° − body yaw) around Y, then /16. */
    public static Vec3 modelToWorld(double mx, double my, double mz, Vec3 origin, float bodyYaw) {
        double a = Math.toRadians(180.0 - bodyYaw);
        double c = Math.cos(a), s = Math.sin(a);
        return origin.add((mx * c + mz * s) / 16.0, my / 16.0, (-mx * s + mz * c) / 16.0);
    }

    /** World → model space (px); the inverse of {@link #modelToWorld}. */
    public static Vec3 worldToModel(Vec3 world, Vec3 origin, float bodyYaw) {
        double a = Math.toRadians(180.0 - bodyYaw);
        double c = Math.cos(a), s = Math.sin(a);
        double x = (world.x - origin.x) * 16.0, y = (world.y - origin.y) * 16.0, z = (world.z - origin.z) * 16.0;
        return new Vec3(x * c - z * s, y, x * s + z * c);
    }
}
