package com.archnemesis007.tapelens;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * All the measuring logic, deliberately free of Android imports so it can be exercised
 * on a plain JVM (see tools/test-native.sh).
 *
 * Units: world metres for lengths (ARCore's unit), square metres for area, degrees for
 * angle. Formatting to metric/imperial happens here too.
 */
public final class MeasureEngine {

    public static final int HEIGHT = 0;
    public static final int DISTANCE = 1;
    public static final int PATH = 2;
    public static final int AREA = 3;
    public static final int ANGLE = 4;

    public static final String[] MODE_NAMES = {"Height", "Distance", "Path", "Area", "Angle"};

    private static final float M_PER_INCH = 0.0254f;
    private static final float SQFT_PER_SQM = 10.7639104f;

    private final List<float[]> points = new ArrayList<float[]>();
    private final List<Boolean> horizontal = new ArrayList<Boolean>();
    private int mode = HEIGHT;
    private boolean imperial;

    /**
     * Device calibration: every length is multiplied by this before it is shown. 1.0 is
     * untouched; measuring 100 cm on a real 101 cm object wants 1.01. Areas scale squared,
     * angles are left alone.
     */
    private float scale = 1f;

    /* ---------------------------- state ---------------------------- */

    public int mode() {
        return mode;
    }

    public void setMode(int newMode) {
        mode = newMode;
        clear();
    }

    public String modeName() {
        return MODE_NAMES[mode];
    }

    public boolean imperial() {
        return imperial;
    }

    public void setImperial(boolean value) {
        imperial = value;
    }

    public void toggleImperial() {
        imperial = !imperial;
    }

    public void setScale(float value) {
        // Anything outside 0.9..1.1 is a typo, not a calibration — refuse it.
        scale = (value >= 0.9f && value <= 1.1f) ? value : 1f;
    }

    public float scale() {
        return scale;
    }

    public int count() {
        return points.size();
    }

    public float[] point(int index) {
        return points.get(index);
    }

    public List<float[]> pointsView() {
        return points;
    }

    public void clear() {
        points.clear();
        horizontal.clear();
    }

    public void undo() {
        if (!points.isEmpty()) {
            points.remove(points.size() - 1);
            horizontal.remove(horizontal.size() - 1);
        }
    }

    public void applyAnchorPosition(int index, float x, float y, float z) {
        if (index >= 0 && index < points.size()) {
            float[] p = points.get(index);
            p[0] = x;
            p[1] = y;
            p[2] = z;
        }
    }

    /** Adds a point. Returns false when the mode refuses it (e.g. a wall as the floor). */
    public boolean addPoint(float x, float y, float z, boolean isHorizontal) {
        if (pointsAllowed() <= points.size()) {
            return false;
        }
        if (mode == HEIGHT && points.isEmpty() && !isHorizontal) {
            return false;
        }
        if (mode == ANGLE && points.size() >= 3) {
            return false;
        }
        points.add(new float[]{x, y, z});
        horizontal.add(isHorizontal);
        return true;
    }

    /** How many points this mode accepts before it is done. */
    public int pointsAllowed() {
        switch (mode) {
            case HEIGHT:
            case DISTANCE:
            case AREA:
                return 2;
            case ANGLE:
                return 3;
            case PATH:
            default:
                return 16;
        }
    }

    public int minimumPoints() {
        return mode == ANGLE ? 3 : 2;
    }

    public boolean complete() {
        return points.size() >= minimumPoints();
    }

    public boolean isFull() {
        return points.size() >= pointsAllowed();
    }

    /** HEIGHT wants the floor first — the UI shows a different hint for it. */
    public boolean wantsFloorNow() {
        return mode == HEIGHT && points.isEmpty();
    }

    /* ---------------------------- maths ---------------------------- */

    public static float distance(float[] a, float[] b) {
        float dx = b[0] - a[0];
        float dy = b[1] - a[1];
        float dz = b[2] - a[2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static float verticalGap(float[] a, float[] b) {
        return Math.abs(b[1] - a[1]);
    }

    public static float pathLength(List<float[]> pts) {
        float total = 0f;
        for (int i = 1; i < pts.size(); i++) {
            total += distance(pts.get(i - 1), pts.get(i));
        }
        return total;
    }

    /** Rectangle footprint of two opposite corners, measured on the horizontal plane. */
    public static float rectangleArea(float[] a, float[] b) {
        return Math.abs(b[0] - a[0]) * Math.abs(b[2] - a[2]);
    }

    /** Angle at {@code vertex}, in degrees, between the rays to {@code a} and {@code b}. */
    public static float angleDegrees(float[] a, float[] vertex, float[] b) {
        float[] v1 = {a[0] - vertex[0], a[1] - vertex[1], a[2] - vertex[2]};
        float[] v2 = {b[0] - vertex[0], b[1] - vertex[1], b[2] - vertex[2]};
        float dot = v1[0] * v2[0] + v1[1] * v2[1] + v1[2] * v2[2];
        float n1 = (float) Math.sqrt(v1[0] * v1[0] + v1[1] * v1[1] + v1[2] * v1[2]);
        float n2 = (float) Math.sqrt(v2[0] * v2[0] + v2[1] * v2[1] + v2[2] * v2[2]);
        if (n1 < 1e-6f || n2 < 1e-6f) {
            return 0f;
        }
        float cos = Math.max(-1f, Math.min(1f, dot / (n1 * n2)));
        return (float) Math.toDegrees(Math.acos(cos));
    }

    /**
     * The number the big readout shows. Metres for lengths, square metres for area,
     * degrees for angle — the same units {@link #format} expects.
     */
    public float value() {
        float raw = valueOf(mode, points);
        if (mode == AREA) {
            return raw * scale * scale;
        }
        if (mode == ANGLE) {
            return raw;
        }
        return raw * scale;
    }

    public static float valueOf(int mode, List<float[]> pts) {
        int n = pts.size();
        switch (mode) {
            case HEIGHT:
                return n >= 2 ? verticalGap(pts.get(0), pts.get(1)) : 0f;
            case DISTANCE:
                return n >= 2 ? distance(pts.get(0), pts.get(1)) : 0f;
            case PATH:
                return n >= 2 ? pathLength(pts) : 0f;
            case AREA:
                return n >= 2 ? rectangleArea(pts.get(0), pts.get(1)) : 0f;
            case ANGLE:
                return n >= 3 ? angleDegrees(pts.get(0), pts.get(1), pts.get(2)) : 0f;
            default:
                return 0f;
        }
    }

    /* --------------------------- formatting --------------------------- */

    public String formatted() {
        return format(mode, value(), imperial);
    }

    public static String format(int mode, float value, boolean imperial) {
        if (mode == AREA) {
            return imperial
                    ? fixed(value * SQFT_PER_SQM, 2) + " ft\u00B2"
                    : fixed(value, 2) + " m\u00B2";
        }
        if (mode == ANGLE) {
            return fixed(value, 1) + "\u00B0";
        }
        if (mode == HEIGHT) {
            return heightText(value, imperial);
        }
        return lengthText(value, imperial);
    }

    /** Heights are always shown in cm (metric) — "172.4 cm", never "1.72 m". */
    public static String heightText(float metres, boolean imperial) {
        if (imperial) {
            return feetInches(metres);
        }
        return fixed(metres * 100f, 1) + " cm";
    }

    public static String lengthText(float metres, boolean imperial) {
        if (imperial) {
            return feetInches(metres);
        }
        if (Math.abs(metres) < 1f) {
            return fixed(metres * 100f, 1) + " cm";
        }
        return fixed(metres, 2) + " m";
    }

    public static String feetInches(float metres) {
        float inches = metres / M_PER_INCH;
        int feet = (int) Math.floor(inches / 12f);
        float rest = inches - feet * 12f;
        if (feet <= 0) {
            return fixed(rest, 1) + "\u2033";
        }
        return feet + "\u2032 " + fixed(rest, 1) + "\u2033";
    }

    /** Secondary line under the big number: what else the same points tell you. */
    public String subtitle() {
        if (!complete()) {
            return "";
        }
        switch (mode) {
            case HEIGHT: {
                float span = distance(points.get(0), points.get(1));
                return "floor \u2192 crown \u00B7 " + lengthText(span, imperial) + " apart";
            }
            case DISTANCE:
                return "point to point \u00B7 \u00B11\u20133 cm typical";
            case PATH: {
                float[] first = points.get(0);
                float[] last = points.get(points.size() - 1);
                return points.size() + " points \u00B7 "
                        + lengthText(distance(first, last), imperial) + " direct";
            }
            case AREA: {
                float[] a = points.get(0);
                float[] b = points.get(1);
                return lengthText(Math.abs(b[0] - a[0]), imperial) + " \u00D7 "
                        + lengthText(Math.abs(b[2] - a[2]), imperial);
            }
            case ANGLE:
                return lengthText(distance(points.get(0), points.get(1)), imperial) + " and "
                        + lengthText(distance(points.get(1), points.get(2)), imperial) + " arms";
            default:
                return "";
        }
    }

    /** Hint shown in the status pill. */
    public String hint() {
        int n = points.size();
        switch (mode) {
            case HEIGHT:
                if (n == 0) return "Aim at the floor between the feet, then tap \uFF0B";
                if (n == 1) return "Now aim at the top of the head, then tap \uFF0B";
                return "Hold still \u2014 tap Save to keep it";
            case DISTANCE:
                if (n == 0) return "Aim at the first point, then tap \uFF0B";
                if (n == 1) return "Aim at the second point, then tap \uFF0B";
                return "Hold still \u2014 tap Save to keep it";
            case PATH:
                if (n == 0) return "Aim at the start of the line, then tap \uFF0B";
                return "Keep tapping \uFF0B to add more; Save when done";
            case AREA:
                if (n == 0) return "Aim at one corner on the floor, then tap \uFF0B";
                if (n == 1) return "Now the opposite corner";
                return "Hold still \u2014 tap Save to keep it";
            case ANGLE:
                if (n == 0) return "Aim at the first end of the angle, then tap \uFF0B";
                if (n == 1) return "Now the corner (the vertex)";
                if (n == 2) return "Now the other end of the angle";
                return "Hold still \u2014 tap Save to keep it";
            default:
                return "";
        }
    }

    /** Label for the "add point" affordance, mode aware. */
    public String actionLabel() {
        return isFull() ? "Full" : "\uFF0B";
    }

    private static String fixed(float value, int decimals) {
        return String.format(Locale.US, "%." + decimals + "f", value);
    }
}
