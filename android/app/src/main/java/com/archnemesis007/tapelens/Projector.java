package com.archnemesis007.tapelens;

/**
 * 4x4 matrix helpers and 3D→screen projection, column-major (Android's Matrix and
 * ARCore's Camera both hand out column-major arrays). Pure Java, no Android imports,
 * so it is unit-tested on the JVM by tools/test-native.sh.
 */
public final class Projector {

    private Projector() {
    }

    /** out = a * b, both column-major 4x4. */
    public static void multiply(float[] out, float[] a, float[] b) {
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[col * 4 + k];
                }
                out[col * 4 + row] = sum;
            }
        }
    }

    /** Column-major transform of the point (x, y, z, 1); writes x, y, z, w into out. */
    public static void transform(float[] out, float[] m, float x, float y, float z) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
        out[3] = m[3] * x + m[7] * y + m[11] * z + m[15];
    }

    /**
     * Projects a world point to screen pixels. Returns false when the point is behind
     * the camera (or on the w=0 plane), in which case out is untouched.
     */
    public static boolean toScreen(float[] mvp, float x, float y, float z,
                                   int width, int height, float[] outXY) {
        float[] clip = new float[4];
        transform(clip, mvp, x, y, z);
        if (clip[3] <= 1e-6f) {
            return false;
        }
        float ndcX = clip[0] / clip[3];
        float ndcY = clip[1] / clip[3];
        outXY[0] = (ndcX + 1f) * 0.5f * width;
        outXY[1] = (1f - ndcY) * 0.5f * height;
        return true;
    }

    /** Same as {@link #toScreen} but also reports normalised device depth in [-1, 1]. */
    public static boolean project(float[] mvp, float x, float y, float z,
                                  int width, int height, float[] outXY, float[] outNdcZ) {
        float[] clip = new float[4];
        transform(clip, mvp, x, y, z);
        if (clip[3] <= 1e-6f) {
            return false;
        }
        float ndcX = clip[0] / clip[3];
        float ndcY = clip[1] / clip[3];
        outXY[0] = (ndcX + 1f) * 0.5f * width;
        outXY[1] = (1f - ndcY) * 0.5f * height;
        if (outNdcZ != null) {
            outNdcZ[0] = clip[2] / clip[3];
        }
        return true;
    }

    /** Rotates (0, 1, 0) by the quaternion and returns the resulting Y — used to spot floors. */
    public static float upAxisY(float qx, float qy, float qz, float qw) {
        // v' = q * v * q^-1 for v = (0,1,0); only the Y component is needed.
        return 1f - 2f * (qx * qx + qz * qz);
    }
}
