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

    /**
     * Inverts a 4x4 column-major matrix (Gauss-Jordan with partial pivoting).
     * Returns false if the matrix is singular.
     */
    public static boolean invert(float[] out, float[] m) {
        double[][] a = new double[4][8];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                a[row][col] = m[col * 4 + row];
            }
            a[row][row + 4] = 1.0;
        }
        for (int col = 0; col < 4; col++) {
            int pivot = col;
            for (int row = col + 1; row < 4; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(a[pivot][col]) < 1e-9) {
                return false;
            }
            if (pivot != col) {
                double[] swap = a[pivot];
                a[pivot] = a[col];
                a[col] = swap;
            }
            double divisor = a[col][col];
            for (int c = 0; c < 8; c++) {
                a[col][c] /= divisor;
            }
            for (int row = 0; row < 4; row++) {
                if (row == col) {
                    continue;
                }
                double factor = a[row][col];
                if (factor == 0.0) {
                    continue;
                }
                for (int c = 0; c < 8; c++) {
                    a[row][c] -= factor * a[col][c];
                }
            }
        }
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                out[col * 4 + row] = (float) a[row][col + 4];
            }
        }
        return true;
    }

    /**
     * Takes a point in clip space (ndcX, ndcY, ndcZ, w = 1) through an inverse projection and
     * writes camera-space x, y, z. This is how a tap pixel becomes a ray.
     */
    public static boolean unproject(float[] inverse, float ndcX, float ndcY, float ndcZ,
                                    float[] out3) {
        float[] v = new float[4];
        transform(v, inverse, ndcX, ndcY, ndcZ);
        if (Math.abs(v[3]) < 1e-9f) {
            return false;
        }
        out3[0] = v[0] / v[3];
        out3[1] = v[1] / v[3];
        out3[2] = v[2] / v[3];
        return true;
    }

    /** Dot product of two 3-vectors. */
    public static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    /** Distance between two 3-vectors. */
    public static float distance3(float[] a, float[] b) {
        float dx = a[0] - b[0];
        float dy = a[1] - b[1];
        float dz = a[2] - b[2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Triangulation: the closest approach of two rays, which is how a point found in two views
     * becomes a distance. Writes the midpoint of the shortest connecting segment into outPoint and
     * returns the angle between the rays in radians — or -1 when the rays are parallel, in which
     * case there is no triangle and nothing can be said.
     *
     * The baseline (distance between the two origins) is known from the camera pose, so the answer
     * is in metres without measuring how far the phone was moved.
     */
    public static float intersectRays(float[] originA, float[] dirA,
                                      float[] originB, float[] dirB, float[] outPoint) {
        float[] w = {originA[0] - originB[0], originA[1] - originB[1], originA[2] - originB[2]};
        float b = dot(dirA, dirB);
        float d = dot(dirA, w);
        float e = dot(dirB, w);
        float denom = 1f - b * b;
        if (denom < 1e-6f) {
            return -1f;
        }
        float alongA = (b * e - d) / denom;
        float alongB = (e - b * d) / denom;
        float[] pointA = {originA[0] + alongA * dirA[0],
                originA[1] + alongA * dirA[1],
                originA[2] + alongA * dirA[2]};
        float[] pointB = {originB[0] + alongB * dirB[0],
                originB[1] + alongB * dirB[1],
                originB[2] + alongB * dirB[2]};
        outPoint[0] = (pointA[0] + pointB[0]) * 0.5f;
        outPoint[1] = (pointA[1] + pointB[1]) * 0.5f;
        outPoint[2] = (pointA[2] + pointB[2]) * 0.5f;
        float dot = Math.max(-1f, Math.min(1f, b));
        return (float) Math.acos(dot);
    }

    /** Rotates a vector by a unit quaternion (x, y, z, w). */
    public static void rotate(float[] q, float x, float y, float z, float[] out3) {
        float qx = q[0];
        float qy = q[1];
        float qz = q[2];
        float qw = q[3];
        float tx = 2f * (qy * z - qz * y);
        float ty = 2f * (qz * x - qx * z);
        float tz = 2f * (qx * y - qy * x);
        out3[0] = x + qw * tx + (qy * tz - qz * ty);
        out3[1] = y + qw * ty + (qz * tx - qx * tz);
        out3[2] = z + qw * tz + (qx * ty - qy * tx);
    }

    /** Rotates (0, 1, 0) by the quaternion and returns the resulting Y — used to spot floors. */
    public static float upAxisY(float qx, float qy, float qz, float qw) {
        // v' = q * v * q^-1 for v = (0,1,0); only the Y component is needed.
        return 1f - 2f * (qx * qx + qz * qz);
    }
}
