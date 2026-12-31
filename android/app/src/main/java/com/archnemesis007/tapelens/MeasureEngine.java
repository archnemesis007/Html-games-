package com.archnemesis007.tapelens;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * All the measuring logic, deliberately free of Android imports so it can be exercised
 * on a plain JVM.
 *
 * Units: world metres for lengths (ARCore's unit), square metres for area, cubic metres for
 * volume, degrees for angle and level. Formatting to metric/imperial happens here too.
 */
public final class MeasureEngine {

    public static final int HEIGHT = 0;
    public static final int DISTANCE = 1;
    public static final int PATH = 2;
    public static final int AREA = 3;
    public static final int ANGLE = 4;
    public static final int PERIMETER = 5;
    public static final int VOLUME = 6;
    public static final int LEVEL = 7;
    public static final int DIAMETER = 8;

    public static final String[] MODE_NAMES = {
            "Height", "Distance", "Path", "Area", "Angle",
            "Perimeter", "Volume", "Level", "Diameter"};

    private static final float M_PER_INCH = 0.0254f;
    private static final float SQFT_PER_SQM = 10.7639104f;
    private static final float CUFT_PER_CUM = 35.3146667f;

    private final List<float[]> points = new ArrayList<float[]>();
    private final List<Boolean> horizontal = new ArrayList<Boolean>();
    private int mode = HEIGHT;
    private boolean imperial;

    /**
     * Device calibration: every length is multiplied by this before it is shown. 1.0 is
     * untouched; measuring 100 cm on a real 101 cm object wants 1.01. Areas scale squared,
     * volumes cubed, angles and levels are left alone.
     */
    private float scale = 1f;

    /** Level mode has no points: the number comes from how the phone is held. */
    private float tilt;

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

    /** Level mode: positive when the phone points up, negative when it points down. */
    public void setTilt(float degrees) {
        tilt = degrees;
    }

    public float tilt() {
        return tilt;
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
        points.add(new float[]{x, y, z});
        horizontal.add(isHorizontal);
        return true;
    }

    /** How many points this mode accepts before it is done. */
    public int pointsAllowed() {
        switch (mode) {
            case LEVEL:
                return 0;
            case HEIGHT:
            case DISTANCE:
            case DIAMETER:
                return 2;
            case AREA:
                // Corners in any order, up to six of them: a hull takes whatever it is given.
                return 6;
            case ANGLE:
            case VOLUME:
                return 3;
            case PERIMETER:
            case PATH:
            default:
                return 16;
        }
    }

    public int minimumPoints() {
        switch (mode) {
            case LEVEL:
                return 0;
            case ANGLE:
            case VOLUME:
                return 3;
            case PERIMETER:
            case AREA:
                return 3;
            default:
                return 2;
        }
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

    /** Open path length plus the closing segment — the perimeter of a walked polygon. */
    public static float closedPathLength(List<float[]> pts) {
        int n = pts.size();
        if (n < 2) {
            return 0f;
        }
        float total = pathLength(pts);
        if (n >= 3) {
            total += distance(pts.get(n - 1), pts.get(0));
        }
        return total;
    }

    /** Rectangle footprint of two opposite corners, measured on the horizontal plane. */
    public static float rectangleArea(float[] a, float[] b) {
        return Math.abs(b[0] - a[0]) * Math.abs(b[2] - a[2]);
    }

    /**
     * Area of the convex hull of the points, projected on the floor.
     *
     * The hull is the point: with a plain shoelace in tap order, tapping the corners of a table in
     * the order front-left, back-right, front-right, back-left draws a bow-tie and reports half the
     * real area. The hull does not care which order they arrived in.
     */
    public static float convexHullArea(List<float[]> pts) {
        List<Integer> order = hullOrder(pts);
        if (order.size() < 3) {
            return 0f;
        }
        float sum = 0f;
        for (int i = 0; i < order.size(); i++) {
            float[] a = pts.get(order.get(i));
            float[] b = pts.get(order.get((i + 1) % order.size()));
            sum += a[0] * b[2] - b[0] * a[2];
        }
        return Math.abs(sum) * 0.5f;
    }

    /**
     * The area of the corners a user tapped.
     *
     * If the outline they made does not cross itself, the exact polygon area is used — that keeps an
     * L-shaped room at its true area instead of filling in the notch. If the corners were tapped out
     * of order the outline is a bow-tie and its shoelace is meaningless, so the convex hull is used
     * instead: it is always a real, enclosed area, just the smallest one that contains the taps.
     */
    public static float areaOfCorners(List<float[]> pts) {
        if (pts.size() < 3) {
            return 0f;
        }
        if (isSimplePolygon(pts)) {
            float sum = 0f;
            for (int i = 0; i < pts.size(); i++) {
                float[] a = pts.get(i);
                float[] b = pts.get((i + 1) % pts.size());
                sum += a[0] * b[2] - b[0] * a[2];
            }
            return Math.abs(sum) * 0.5f;
        }
        return convexHullArea(pts);
    }

    /** True when the corners, joined in the order they were tapped, do not cross themselves. */
    public static boolean isSimplePolygon(List<float[]> pts) {
        int n = pts.size();
        if (n < 4) {
            return true;
        }
        for (int i = 0; i < n; i++) {
            float[] a1 = pts.get(i);
            float[] a2 = pts.get((i + 1) % n);
            for (int j = i + 1; j < n; j++) {
                // Neighbouring edges share an end point by design; only real crossings count.
                if (j == i || j == (i + 1) % n || (j + 1) % n == i) {
                    continue;
                }
                float[] b1 = pts.get(j);
                float[] b2 = pts.get((j + 1) % n);
                if (segmentsCross(a1, a2, b1, b2)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean segmentsCross(float[] p1, float[] p2, float[] p3, float[] p4) {
        float d1 = sideOf(p3, p4, p1);
        float d2 = sideOf(p3, p4, p2);
        float d3 = sideOf(p1, p2, p3);
        float d4 = sideOf(p1, p2, p4);
        return ((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f))
                && ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f));
    }

    private static float sideOf(float[] a, float[] b, float[] c) {
        return (b[0] - a[0]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[0] - a[0]);
    }

    /** The order to join the corners in when drawing: as tapped if that is a real outline, else the hull. */
    public List<Integer> outlineOrder() {
        List<Integer> order = new ArrayList<Integer>();
        if (!isSimplePolygon(points)) {
            return hullOrder(points);
        }
        for (int i = 0; i < points.size(); i++) {
            order.add(i);
        }
        return order;
    }

    /** Indices of the points around their convex hull (monotone chain). Used for drawing too. */
    public static List<Integer> hullOrder(List<float[]> pts) {
        int n = pts.size();
        List<Integer> hull = new ArrayList<Integer>();
        if (n < 3) {
            for (int i = 0; i < n; i++) {
                hull.add(i);
            }
            return hull;
        }
        Integer[] sorted = new Integer[n];
        for (int i = 0; i < n; i++) {
            sorted[i] = i;
        }
        final List<float[]> points = pts;
        Arrays.sort(sorted, new Comparator<Integer>() {
            @Override
            public int compare(Integer left, Integer right) {
                float lx = points.get(left)[0];
                float rx = points.get(right)[0];
                if (lx != rx) {
                    return lx < rx ? -1 : 1;
                }
                float lz = points.get(left)[2];
                float rz = points.get(right)[2];
                return lz == rz ? 0 : (lz < rz ? -1 : 1);
            }
        });
        for (int pass = 0; pass < 2; pass++) {
            int start = hull.size();
            for (int step = 0; step < n; step++) {
                int index = pass == 0 ? sorted[step] : sorted[n - 1 - step];
                while (hull.size() >= start + 2) {
                    float[] a = points.get(hull.get(hull.size() - 2));
                    float[] b = points.get(hull.get(hull.size() - 1));
                    float[] c = points.get(index);
                    float cross = (b[0] - a[0]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[0] - a[0]);
                    if (cross > 0f) {
                        break;
                    }
                    hull.remove(hull.size() - 1);
                }
                hull.add(index);
            }
            hull.remove(hull.size() - 1);
        }
        return hull;
    }

    /**
     * Floor area of any polygon (shoelace on the XZ plane). This is what makes an L-shaped
     * room measurable, which a rectangle simply cannot do.
     */
    public static float polygonArea(List<float[]> pts) {
        int n = pts.size();
        if (n < 3) {
            return 0f;
        }
        float sum = 0f;
        for (int i = 0; i < n; i++) {
            float[] a = pts.get(i);
            float[] b = pts.get((i + 1) % n);
            sum += a[0] * b[2] - b[0] * a[2];
        }
        return Math.abs(sum) * 0.5f;
    }

    /** Axis-aligned box through the given corners. Three corners describe a real box. */
    public static float boxVolume(List<float[]> pts) {
        float[] extents = boxExtents(pts);
        return extents[0] * extents[1] * extents[2];
    }

    /** {width, height, depth} of the box through the points, in metres. */
    public static float[] boxExtents(List<float[]> pts) {
        if (pts.isEmpty()) {
            return new float[]{0f, 0f, 0f};
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (float[] p : pts) {
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            minZ = Math.min(minZ, p[2]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
            maxZ = Math.max(maxZ, p[2]);
        }
        return new float[]{maxX - minX, maxY - minY, maxZ - minZ};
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
     * The number the big readout shows. Metres for lengths, square metres for area, cubic
     * metres for volume, degrees for angle and level — the same units {@link #format} expects.
     */
    public float value() {
        if (mode == LEVEL) {
            return tilt;
        }
        return applyScale(mode, valueOf(mode, points));
    }

    /** Area scales squared, volume cubed, lengths linearly, angles not at all. */
    private float applyScale(int whichMode, float raw) {
        switch (whichMode) {
            case ANGLE:
            case LEVEL:
                return raw;
            case AREA:
                return raw * scale * scale;
            case VOLUME:
                return raw * scale * scale * scale;
            default:
                return raw * scale;
        }
    }

    /**
     * The number the readout would show if the point under the ring were placed now. This is
     * what makes aiming feel live: the value moves while you move, before you commit.
     */
    public String previewFormatted(float x, float y, float z) {
        if (mode == LEVEL || points.isEmpty() || complete()) {
            return "";
        }
        List<float[]> candidate = new ArrayList<float[]>(points);
        candidate.add(new float[]{x, y, z});
        if (candidate.size() < minimumPoints()) {
            return "";
        }
        return format(mode, applyScale(mode, valueOf(mode, candidate)), imperial);
    }

    public static float valueOf(int mode, List<float[]> pts) {
        int n = pts.size();
        switch (mode) {
            case HEIGHT:
                return n >= 2 ? verticalGap(pts.get(0), pts.get(1)) : 0f;
            case DISTANCE:
            case DIAMETER:
                return n >= 2 ? distance(pts.get(0), pts.get(1)) : 0f;
            case PATH:
                return n >= 2 ? pathLength(pts) : 0f;
            case PERIMETER:
                return n >= 3 ? closedPathLength(pts) : 0f;
            case AREA:
                return n >= 3 ? areaOfCorners(pts) : 0f;
            case VOLUME:
                return n >= 3 ? boxVolume(pts) : 0f;
            case ANGLE:
                return n >= 3 ? angleDegrees(pts.get(0), pts.get(1), pts.get(2)) : 0f;
            default:
                return 0f;
        }
    }

    /** Area of the polygon a PERIMETER measurement walks (also used by the subtitle). */
    public float polygonAreaValue() {
        return polygonArea(points) * scale * scale;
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
        if (mode == VOLUME) {
            return imperial
                    ? fixed(value * CUFT_PER_CUM, 2) + " ft\u00B3"
                    : fixed(value, 2) + " m\u00B3";
        }
        if (mode == ANGLE || mode == LEVEL) {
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

    public static String areaText(float squareMetres, boolean imperial) {
        return imperial
                ? fixed(squareMetres * SQFT_PER_SQM, 2) + " ft\u00B2"
                : fixed(squareMetres, 2) + " m\u00B2";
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
            case DIAMETER: {
                float diameter = value();
                float circumference = (float) Math.PI * diameter;
                return "\u2300 \u00B7 circumference " + lengthText(circumference, imperial);
            }
            case PATH: {
                float[] first = points.get(0);
                float[] last = points.get(points.size() - 1);
                return points.size() + " points \u00B7 "
                        + lengthText(distance(first, last), imperial) + " direct";
            }
            case PERIMETER: {
                int corners = points.size();
                return corners + " corners \u00B7 floor area "
                        + areaText(polygonAreaValue(), imperial);
            }
            case AREA:
                if (points.size() >= 3 && !isSimplePolygon(points)) {
                    return points.size() + " corners \u00B7 tapped out of order, using the outline";
                }
                return points.size() + " corners \u00B7 outline area";
            case VOLUME: {
                float[] e = boxExtents(points);
                float k = scale;
                return lengthText(e[0] * k, imperial) + " \u00D7 "
                        + lengthText(e[2] * k, imperial) + " \u00D7 "
                        + lengthText(e[1] * k, imperial);
            }
            case LEVEL: {
                float percent = (float) (Math.tan(Math.toRadians(tilt)) * 100.0);
                String slope = fixed(Math.abs(percent), 1) + " % "
                        + (percent >= 0f ? "up" : "down");
                return slope + " \u00B7 aim at the far end of the slope";
            }
            case ANGLE:
                return lengthText(distance(points.get(0), points.get(1)), imperial) + " and "
                        + lengthText(distance(points.get(1), points.get(2)), imperial) + " arms";
            default:
                return "";
        }
    }

    /** Hint shown in the status pill. Every hint names both ways to place a point. */
    public String hint() {
        int n = points.size();
        if (mode == LEVEL) {
            return "Point the phone along the slope \u00B7 tap Save to keep it";
        }
        switch (mode) {
            case HEIGHT:
                if (n == 0) return "Tap the floor at the base of the object";
                if (n == 1) return "Now tap the top of it \u2014 no surface needed";
                return "Hold still \u2014 tap Save to keep it";
            case DISTANCE:
            case DIAMETER:
                if (n == 0) return mode == DIAMETER
                        ? "Tap one edge of the round thing"
                        : "Tap the first point";
                if (n == 1) return mode == DIAMETER
                        ? "Now the opposite edge \u2014 no surface needed"
                        : "Now the second point \u2014 no surface needed";
                return "Hold still \u2014 tap Save to keep it";
            case PATH:
                if (n == 0) return "Tap the start of the line";
                return "Keep tapping to add corners; Save when done";
            case PERIMETER:
                if (n == 0) return "Tap the first corner on the floor";
                if (n < 3) return "Tap the next corner (" + n + " so far)";
                return n + " corners \u00B7 tap more, or Save the perimeter";
            case AREA:
                if (n == 0) return "Tap a corner on the floor";
                if (n < 3) return "Tap the next corner \u2014 any order (" + n + " so far)";
                return n + " corners \u00B7 tap more, or Save the area";
            case VOLUME:
                if (n == 0) return "Tap the bottom corner of the box";
                if (n == 1) return "Tap the corner along one edge";
                if (n == 2) return "Now the top corner";
                return "Hold still \u2014 tap Save to keep it";
            case ANGLE:
                if (n == 0) return "Tap the first end of the angle";
                if (n == 1) return "Now the corner (the vertex)";
                if (n == 2) return "Now the other end of the angle";
                return "Hold still \u2014 tap Save to keep it";
            default:
                return "";
        }
    }

    /** If this mode needs the floor as its first point, say so plainly. */
    public String floorHint() {
        return mode == HEIGHT && points.isEmpty()
                ? "Point at the floor between their feet \u2014 a wall will not do"
                : "";
    }

    private static String fixed(float value, int decimals) {
        return String.format(Locale.US, "%." + decimals + "f", value);
    }
}
