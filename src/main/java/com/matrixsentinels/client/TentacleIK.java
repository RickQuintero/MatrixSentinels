package com.matrixsentinels.client;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * FABRIK solver for one tentacle, producing GeckoLib bone rotations.
 *
 * Bones are chained (each segment is the child of the previous one), GeckoLib applies rotations Z, Y then X,
 * and every segment rests pointing along +Z. So a segment with rotations (a, b) points along
 * Ry(b)·Rx(a)·(0,0,1) = (cos a·sin b, −sin a, cos a·cos b) in its parent's frame.
 *
 * The solve starts from the current free-swimming pose, so the leg changes shape smoothly, and lifts the middle
 * joints a little each pass so legs arch upward like a spider's instead of buckling under the body.
 */
public final class TentacleIK {

    private static final int ITERATIONS = 8;
    private static final float ARCH = 1.6f;      // px of upward bias on the middle joints per pass
    private static final float TOLERANCE = 0.05f;

    private TentacleIK() {}

    /**
     * @param root      first joint, model space (px)
     * @param parentRot rotation of the bone the tentacle hangs from (the body)
     * @param target    where the tip should go, model space (px)
     * @param startA    rotations X of the starting pose (read only)
     * @param startB    rotations Y of the starting pose (read only)
     * @param outA      solved rotations X
     * @param outB      solved rotations Y
     */
    public static void solve(Vector3f root, Quaternionf parentRot, Vector3f target,
                             float[] startA, float[] startB, float[] outA, float[] outB, float segLen) {
        int n = startA.length;
        Vector3f[] j = new Vector3f[n + 1];

        // Joints of the starting pose (forward kinematics).
        Quaternionf q = new Quaternionf(parentRot);
        j[0] = new Vector3f(root);
        for (int s = 0; s < n; s++) {
            q.mul(new Quaternionf().rotationY(startB[s]).rotateX(startA[s]));
            Vector3f dir = q.transform(new Vector3f(0, 0, 1));
            j[s + 1] = new Vector3f(j[s]).add(dir.mul(segLen));
        }

        float total = n * segLen;
        Vector3f toTarget = new Vector3f(target).sub(root);
        if (toTarget.length() >= total * 0.999f) {
            // Out of reach: point straight at it.
            toTarget.normalize();
            for (int s = 1; s <= n; s++) j[s].set(toTarget).mul(segLen * s).add(root);
        } else {
            Vector3f tmp = new Vector3f();
            for (int it = 0; it < ITERATIONS; it++) {
                for (int s = 1; s < n; s++) j[s].y += ARCH * Mth.sin(Mth.PI * s / n) / (it + 1);
                // Backward: from the tip to the root.
                j[n].set(target);
                for (int s = n - 1; s >= 0; s--) {
                    tmp.set(j[s]).sub(j[s + 1]).normalize().mul(segLen);
                    j[s].set(j[s + 1]).add(tmp);
                }
                // Forward: from the root back to the tip.
                j[0].set(root);
                for (int s = 0; s < n; s++) {
                    tmp.set(j[s + 1]).sub(j[s]).normalize().mul(segLen);
                    j[s + 1].set(j[s]).add(tmp);
                }
                if (j[n].distance(target) < TOLERANCE) break;
            }
        }

        // Joint positions → local bone rotations.
        q.set(parentRot);
        Vector3f d = new Vector3f();
        for (int s = 0; s < n; s++) {
            d.set(j[s + 1]).sub(j[s]).normalize();
            q.transformInverse(d);
            float a = (float) -Math.asin(Mth.clamp(d.y, -1f, 1f));
            float b = (float) Math.atan2(d.x, d.z);
            outA[s] = a;
            outB[s] = b;
            q.mul(new Quaternionf().rotationY(b).rotateX(a));
        }
    }
}
