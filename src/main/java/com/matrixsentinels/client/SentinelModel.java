package com.matrixsentinels.client;

import com.matrixsentinels.MatrixSentinels;
import com.matrixsentinels.entity.SentinelEntity;
import com.matrixsentinels.entity.SentinelLimbs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

/**
 * Poses the Sentinel every frame. Nothing is keyframed:
 *  - the body bobs and pitches with its climb or dive,
 *  - free tentacles swim with a travelling wave (calm while walking, a fast squid swim while flying),
 *  - walking: all ten tentacles reach their planted feet with inverse kinematics ({@link TentacleIK}),
 *  - on a strike, the four top tentacles lash at the target over the body and the mandibles open.
 */
public class SentinelModel extends GeoModel<SentinelEntity> {

    private static final ResourceLocation MODEL = id("geo/sentinel.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/sentinel.png");
    private static final ResourceLocation ANIMATION = id("animations/sentinel.animation.json");

    private static final int N = SentinelLimbs.SEGMENTS;
    /** How far above the line to the prey the arms aim during a strike, in px. */
    private static final float STRIKE_LIFT = 8f;

    private final float[] freeA = new float[N], freeB = new float[N];
    private final float[] ikA = new float[N], ikB = new float[N];
    private final float[] baseA = new float[N], baseB = new float[N];
    private final Vector3f root = new Vector3f();

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MatrixSentinels.MOD_ID, path);
    }

    @Override public ResourceLocation getModelResource(SentinelEntity e) { return MODEL; }
    @Override public ResourceLocation getTextureResource(SentinelEntity e) { return TEXTURE; }
    @Override public ResourceLocation getAnimationResource(SentinelEntity e) { return ANIMATION; }

    @Override
    public void setCustomAnimations(SentinelEntity e, long instanceId, AnimationState<SentinelEntity> state) {
        super.setCustomAnimations(e, instanceId, state);
        GeoBone body = getAnimationProcessor().getBone("body");
        if (body == null) return;

        float pt = state.getPartialTick();
        float time = e.tickCount + pt;
        SentinelLimbs limbs = e.limbs();
        float fly = limbs.fly(pt);                        // 0 walking, 1 flying (decided by height)
        float strike = e.getStrikeProgress(pt);
        float lash = Mth.sin(strike * Mth.PI);           // 0 → 1 → 0 over the strike

        // ── Body: bob, and tilt with the climb or dive ──
        float bob = Mth.sin(time * 0.11f) * (0.8f - 0.4f * fly);
        float climb = (float) (e.getY() - e.yo);             // real vertical speed; deltaMovement lags on the client
        float pitch = Mth.clamp(-climb * 2.5f, -0.35f, 0.35f) * (0.3f + 0.7f * fly)
            - lash * 0.25f;
        body.setPosY(bob);
        body.setRotX(pitch);
        Quaternionf bodyRot = new Quaternionf().rotationX(pitch);

        for (String side : new String[]{"mandible_left", "mandible_right"}) {
            GeoBone m = getAnimationProcessor().getBone(side);
            if (m != null) {
                float open = 0.12f + 0.5f * lash + 0.05f * Mth.sin(time * 0.3f);
                m.setRotY(side.endsWith("left") ? -open : open);
            }
        }

        // ── Frame of reference for world-space targets (same as the renderer) ──
        Vec3 origin = new Vec3(Mth.lerp(pt, e.xOld, e.getX()), Mth.lerp(pt, e.yOld, e.getY()), Mth.lerp(pt, e.zOld, e.getZ()));
        float yaw = Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot);
        Entity target = lash > 0.01f ? e.getSyncedTarget() : null;

        for (int i = 0; i < SentinelLimbs.TENTACLES; i++) {
            freePose(i, time, fly, e.isAlive());
            // Root of this tentacle after the body's bob and pitch.
            root.set(SentinelLimbs.rootX(i), SentinelLimbs.rootY(i) - SentinelLimbs.BODY_PIVOT_Y, SentinelLimbs.COLLAR_Z);
            bodyRot.transform(root);
            root.add(0, SentinelLimbs.BODY_PIVOT_Y + bob, 0);

            // 1) Walking: every tentacle reaches for its planted foot, faded in by how firmly it stands.
            float[] a = freeA, b = freeB;
            float w = limbs.legWeight(i, pt);
            Vec3 foot = w > 0.001f ? limbs.foot(i, pt) : null;
            if (foot != null) {
                Vec3 g = SentinelLimbs.worldToModel(foot, origin, yaw);
                TentacleIK.solve(root, bodyRot, new Vector3f((float) g.x, (float) g.y, (float) g.z),
                    freeA, freeB, ikA, ikB, SentinelLimbs.SEGMENT_LENGTH);
                blend(freeA, freeB, ikA, ikB, w);
                a = ikA;
                b = ikB;
            }

            // 2) Striking: the four top tentacles let go and lash at the prey, arcing over the body.
            if (target != null && SentinelLimbs.isStriker(i)) {
                Vec3 g = SentinelLimbs.worldToModel(target.position().add(0, target.getBbHeight() * 0.55, 0), origin, yaw);
                Vector3f goal = new Vector3f((float) g.x, (float) g.y, (float) g.z);
                Vector3f v = goal.sub(root, new Vector3f());
                float max = SentinelLimbs.TENTACLE_LENGTH * 0.85f;
                if (v.length() > max) v.normalize().mul(max);
                goal.set(root).add(v).add(0, STRIKE_LIFT, 0);
                System.arraycopy(a, 0, baseA, 0, N);
                System.arraycopy(b, 0, baseB, 0, N);
                TentacleIK.solve(root, bodyRot, goal, baseA, baseB, ikA, ikB, SentinelLimbs.SEGMENT_LENGTH);
                blend(baseA, baseB, ikA, ikB, lash);
                a = ikA;
                b = ikB;
            }

            for (int s = 0; s < N; s++) {
                GeoBone seg = getAnimationProcessor().getBone("t" + i + "_" + s);
                if (seg == null) continue;
                seg.setRotX(a[s]);
                seg.setRotY(b[s]);
            }
        }
    }

    /** out = from + (out − from) × w, per segment; the Y rotation takes the short way round. */
    private static void blend(float[] fromA, float[] fromB, float[] outA, float[] outB, float w) {
        for (int s = 0; s < N; s++) {
            outA[s] = fromA[s] + (outA[s] - fromA[s]) * w;
            outB[s] = fromB[s] + Mth.wrapDegrees((outB[s] - fromB[s]) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * w;
        }
    }

    /**
     * Free-swimming pose: each tentacle spreads out from the collar and a wave travels down it.
     * {@code fly} = 0: a leg with no footing hangs down reaching for the ground; 1: the fast squid swim (tucked, lashing).
     * Rotation X bends down (+) or up (−), rotation Y swings toward +X (+). Rest (0, 0) points straight back.
     */
    private void freePose(int i, float time, float fly, boolean alive) {
        float angle = i * Mth.TWO_PI / SentinelLimbs.TENTACLES;
        float side = Mth.cos(angle), up = Mth.sin(angle);
        float speed = 0.16f + 0.2f * fly;
        float amp = alive ? 0.09f + 0.13f * fly : 0.02f;
        for (int s = 0; s < N; s++) {
            float phase = time * speed - s * 0.75f + i * 0.9f;
            float a = amp * Mth.sin(phase);
            float b = amp * 0.8f * Mth.cos(phase * 0.9f + i);
            if (s == 0) {
                float spread = 1f - 0.55f * fly;                // tuck in to swim fast
                float swim = (0.22f - 0.45f * up) * spread;     // flying: fan out from the collar
                float reach = 0.85f;                            // walking without footing: hang down toward the ground
                a += reach + (swim - reach) * fly;
                b += 0.5f * side * spread;
            } else {
                a += 0.12f * (1f - fly);                       // and curl in a little at the tips
            }
            if (!alive) a += 0.25f;                            // limp when dead
            freeA[s] = a;
            freeB[s] = b;
        }
    }
}
