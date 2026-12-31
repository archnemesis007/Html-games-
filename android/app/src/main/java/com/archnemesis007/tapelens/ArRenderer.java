package com.archnemesis007.tapelens;

import android.graphics.Bitmap;
import android.media.Image;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.DepthPoint;
import com.google.ar.core.Frame;
import com.google.ar.core.HitResult;
import com.google.ar.core.Plane;
import com.google.ar.core.Point;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.Trackable;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Arrays;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Draws ARCore's camera feed plus the measuring overlay, and owns the point state.
 *
 * All ARCore access happens on the GL thread. The UI thread only sends commands
 * (volatile flags) and receives {@link HudState} snapshots, so no list is touched
 * from two threads.
 */
final class ArRenderer implements GLSurfaceView.Renderer {

    interface Listener {
        void onHud(HudState state);

        void onToast(String message);

        void onSaved(String modeName, String valueText, long timestamp);

        /** A point really landed — the cue for a haptic tick. */
        void onPointAdded();

        /** A point was refused — the cue for a different, "no" buzz. */
        void onPointRejected();

        /** A small greyscale still of what the ring was on when a precise point started. */
        void onStillCaptured(Bitmap still);

        /** A camera frame was read back for the photo button. */
        void onCaptureReady(Bitmap bitmap);
    }

    static final class HudState {
        String modeName = "";
        String value = "";
        /** What the value would be if the point under the ring were placed now. */
        String preview = "";
        /** What the ring is looking at: surface kind and distance. */
        String surface = "";
        /** Measurements kept on screen after Save. */
        int ghostCount;
        /** How many points this mode takes before it is full. */
        int pointsAllowed;
        String subtitle = "";
        String hint = "";
        boolean complete;
        boolean imperial;
        /** A precise point is waiting for the second aim. */
        boolean parallaxArmed;
        boolean tracking;
        int hitState = ReticleView.STATE_OFF;
        int pointCount;
        int modeIndex;
    }

    private static final String VERTEX_BACKGROUND =
            "attribute vec2 a_Position;\n"
                    + "attribute vec2 a_TexCoord;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(a_Position, 0.0, 1.0);\n"
                    + "  v_TexCoord = a_TexCoord;\n"
                    + "}\n";

    private static final String FRAGMENT_BACKGROUND =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES u_Texture;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(u_Texture, v_TexCoord);\n"
                    + "}\n";

    private static final String VERTEX_LOUPE =
            "attribute vec2 a_Position;\n"
                    + "attribute vec2 a_TexCoord;\n"
                    + "attribute vec2 a_Local;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "varying vec2 v_Local;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(a_Position, 0.0, 1.0);\n"
                    + "  v_TexCoord = a_TexCoord;\n"
                    + "  v_Local = a_Local;\n"
                    + "}\n";

    /** A circular magnifier: the camera look at 3x, clipped to a disc. */
    private static final String FRAGMENT_LOUPE =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES u_Texture;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "varying vec2 v_Local;\n"
                    + "void main() {\n"
                    + "  if (distance(v_Local, vec2(0.5, 0.5)) > 0.5) discard;\n"
                    + "  gl_FragColor = texture2D(u_Texture, v_TexCoord);\n"
                    + "}\n";

    private static final String VERTEX_SOLID =
            "attribute vec3 a_Position;\n"
                    + "attribute vec4 a_Color;\n"
                    + "varying vec4 v_Color;\n"
                    + "void main() {\n"
                    + "  v_Color = a_Color;\n"
                    + "  gl_Position = vec4(a_Position, 1.0);\n"
                    + "}\n";

    private static final String FRAGMENT_SOLID =
            "precision mediump float;\n"
                    + "varying vec4 v_Color;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = v_Color;\n"
                    + "}\n";

    private static final String VERTEX_LABEL =
            "attribute vec3 a_Position;\n"
                    + "attribute vec2 a_TexCoord;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "void main() {\n"
                    + "  v_TexCoord = a_TexCoord;\n"
                    + "  gl_Position = vec4(a_Position, 1.0);\n"
                    + "}\n";

    private static final String FRAGMENT_LABEL =
            "precision mediump float;\n"
                    + "uniform sampler2D u_Texture;\n"
                    + "varying vec2 v_TexCoord;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(u_Texture, v_TexCoord);\n"
                    + "}\n";

    private static final int SOLID_FLOATS_PER_VERTEX = 7; // xyz + rgba
    private static final int LABEL_FLOATS_PER_VERTEX = 5; // xyz + uv
    // Six kept measurements plus a live one of 16 points still fits: each point is a marker
    // (12 vertices) and each segment a line (12). Dropping geometry here would silently eat
    // the *live* measurement, so the budget is generous.
    private static final int MAX_SOLID_VERTICES = 8192;

    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final MeasureEngine engine = new MeasureEngine();
    private final List<Anchor> anchors = new ArrayList<Anchor>();
    /** Measurements kept on screen after Save, drawn faint so the room can be measured in one go. */
    private final List<List<float[]>> ghosts = new ArrayList<List<float[]>>();
    private static final int MAX_GHOSTS = 6;
    private volatile boolean pendingClearGhosts;

    private volatile Session session;
    private volatile int displayRotation;
    private volatile boolean displayGeometryDirty = true;
    private int viewportWidth;
    private int viewportHeight;
    private boolean trackingNow;

    private volatile boolean pendingAdd;
    private volatile boolean pendingBeginGather;
    private volatile boolean pendingEndGather;
    private volatile boolean pendingCapture;
    private volatile float pendingScale = Float.NaN;
    private volatile int aimOffsetX;
    private volatile int aimOffsetY;
    /** A tap on the camera image: place a point at this pixel on the next frame. */
    private volatile float tapPixelX;
    private volatile float tapPixelY;
    private volatile boolean pendingTap;

    /** Samples gathered while the plus button is held, for the median position. */
    private final float[] gatherX = new float[64];
    private final float[] gatherY = new float[64];
    private final float[] gatherZ = new float[64];
    private int gatherCount;
    private final float[] gatherR = new float[4];
    private boolean gatherHorizontal;
    private volatile boolean pendingUndo;
    private volatile boolean pendingClear;
    private volatile boolean pendingSave;
    private volatile boolean pendingUnits;
    private volatile int pendingImperial = -1;
    private volatile int pendingMode = -1;

    /** Hit quality, best first: a tracked plane beats a depth estimate beats a bare point. */
    private static final int QUALITY_PLANE = 0;
    private static final int QUALITY_DEPTH = 1;
    private static final int QUALITY_POINT = 2;
    /** Closer than this is the lens or a depth artefact, not the object being measured. */
    private static final float MIN_HIT_DISTANCE = 0.12f;
    /** Past this ARCore's accuracy falls apart; the ring says so instead of pretending. */
    private static final float MAX_RELIABLE_DISTANCE = 5f;

    private int hitQuality = QUALITY_POINT;
    private float hitDistance;
    private static final float[] IDENTITY_ROTATION = {0f, 0f, 0f, 1f};
    private long frames;
    /** The winning hit of the last sample, so its own anchor can be used while it is valid. */
    private HitResult bestHitResult;
    private boolean warnedSoftPoint;
    private boolean notifiedProjection;
    private boolean warnedTooClose;
    /** The ring's point came from ray projection, not a surface: it is an estimate, said so. */
    private boolean hitProjected;

    /**
     * Precise points: aim, press, step sideways, press again. Two rays from two positions make a
     * triangle, and the baseline between the positions is known from the camera pose — so the
     * answer comes from parallax instead of a depth estimate, which is the most accurate thing an
     * ARCore app can do without a depth sensor.
     */
    /** Where a point came from, which decides how it is described and what is worth warning about. */
    private static final int SOURCE_HIT = 0;
    private static final int SOURCE_PROJECTED = 1;
    private static final int SOURCE_PARALLAX = 2;

    private static final float PARALLAX_MIN_BASELINE = 0.15f;
    private static final float PARALLAX_MIN_ANGLE = 0.02f;
    private static final float TAP_ANGULAR_ERROR = 0.0021f;

    private volatile boolean pendingParallax;
    private volatile boolean pendingCancelParallax;
    private boolean parallaxArmed;
    private boolean usedParallax;
    private float parallaxBaseline;
    private float parallaxAngle;
    private final float[] parallaxOrigin = new float[3];
    private final float[] parallaxDirection = new float[3];
    private final float[] secondRayOrigin = new float[3];
    private final float[] secondRayDirection = new float[3];
    private final float[] triangulatedPoint = new float[3];
    private final float[] liveTranslation = new float[3];
    /** True when this measurement contains a point that was placed by distance, not by a surface. */
    private boolean usedProjection;

    private final float[] inverseProjection = new float[16];
    private final float[] rayNear = new float[3];
    private final float[] rayFar = new float[3];
    private final float[] rayOrigin = new float[3];
    private final float[] rayDirection = new float[3];
    private final float[] planeNormal = new float[3];
    private final float[] cameraQuaternion = new float[4];
    private final float[] projectedPoint = new float[3];

    private final float[] hitTranslation = new float[3];
    private final float[] hitRotation = new float[4];
    private volatile boolean hitValid;
    private volatile boolean hitHorizontal;

    // scratch space for hit-test selection (fields, so nothing allocates per frame)
    private final float[] bestT = new float[3];
    private final float[] bestR = new float[4];
    private final float[] fallbackT = new float[3];
    private final float[] fallbackR = new float[4];

    private volatile int hitState = ReticleView.STATE_OFF;

    private int backgroundProgram;
    private int backgroundTextureId;
    private int bgPositionHandle;
    private int bgTexCoordHandle;
    private int bgTextureHandle;

    private int solidProgram;
    private int solidPositionHandle;
    private int solidColorHandle;

    private int loupeProgram;
    private int loupePositionHandle;
    private int loupeTexCoordHandle;
    private int loupeLocalHandle;
    private int loupeTextureHandle;

    private int labelProgram;
    private int labelPositionHandle;
    private int labelTexCoordHandle;
    private int labelTextureHandle;
    private int labelTextureId;

    private final FloatBuffer quadCoords =
            GlUtil.floatBuffer(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f});
    private final FloatBuffer quadTexCoords = GlUtil.emptyFloatBuffer(8);
    private final FloatBuffer solidVertices =
            GlUtil.emptyFloatBuffer(MAX_SOLID_VERTICES * SOLID_FLOATS_PER_VERTEX);
    private final FloatBuffer labelVertices = GlUtil.emptyFloatBuffer(6 * LABEL_FLOATS_PER_VERTEX);
    // 6 vertices, each: x, y, u, v, localX, localY
    private final FloatBuffer loupeVertices = GlUtil.emptyFloatBuffer(6 * 6);
    private final FloatBuffer loupeSource = GlUtil.emptyFloatBuffer(8);
    private final FloatBuffer loupeTexCoords = GlUtil.emptyFloatBuffer(8);

    private final float[] viewMatrix = new float[16];
    private final float[] projectionMatrix = new float[16];
    private final float[] modelViewProjection = new float[16];
    private final float[] translation = new float[3];
    private final float[] rotationQuaternion = new float[4];
    private final float[] ndcZ = new float[1];
    private final float[] screenTop = new float[2];
    private final float[] screenBottom = new float[2];

    private final float[] tiltQuaternion = new float[4];
    private long lastHudPost;

    private String labelText = "";
    private long lastLabelUpdate;
    private String lastHudKey = "";

    ArRenderer(Listener listener) {
        this.listener = listener;
    }

    /* --------------------------- commands (UI thread) --------------------------- */

    void setSession(Session newSession, int rotation) {
        this.session = newSession;
        this.displayRotation = rotation;
        this.displayGeometryDirty = true;
        this.hitValid = false;
        this.hitState = ReticleView.STATE_OFF;
    }

    void requestAdd() {
        pendingAdd = true;
    }

    void requestUndo() {
        pendingUndo = true;
    }

    void requestClear() {
        pendingClear = true;
    }

    void requestSave() {
        pendingSave = true;
    }

    /** First press starts a precise point, second press places it. */
    void requestParallax() {
        pendingParallax = true;
    }

    void requestCancelParallax() {
        pendingCancelParallax = true;
    }

    void requestToggleUnits() {
        pendingUnits = true;
    }

    /** Restores the saved unit preference without a round trip through toggle. */
    void requestSetImperial(boolean imperial) {
        pendingImperial = imperial ? 1 : 0;
    }

    void requestMode(int mode) {
        pendingMode = mode;
    }

    /** Hold-to-settle starts: forget earlier samples. */
    void beginGather() {
        pendingBeginGather = true;
    }

    /** Hold-to-settle ends: place the point from the median of what was gathered. */
    void endGather() {
        pendingEndGather = true;
    }

    void requestCapture() {
        pendingCapture = true;
    }

    void requestClearGhosts() {
        pendingClearGhosts = true;
    }

    /** Device calibration: lengths are multiplied by this before they are shown. */
    void requestSetScale(float scale) {
        pendingScale = scale;
    }

    /** Aim correction in pixels from the centre of the view. */
    void setAimOffset(int dx, int dy) {
        aimOffsetX = dx;
        aimOffsetY = dy;
    }

    /** Tap-to-measure: put a point where the finger touched the image. */
    void requestAddAt(float pixelX, float pixelY) {
        tapPixelX = pixelX;
        tapPixelY = pixelY;
        pendingTap = true;
    }

    /* --------------------------- GL lifecycle --------------------------- */

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 1f);

        backgroundProgram = GlUtil.createProgram(VERTEX_BACKGROUND, FRAGMENT_BACKGROUND);
        bgPositionHandle = GLES20.glGetAttribLocation(backgroundProgram, "a_Position");
        bgTexCoordHandle = GLES20.glGetAttribLocation(backgroundProgram, "a_TexCoord");
        bgTextureHandle = GLES20.glGetUniformLocation(backgroundProgram, "u_Texture");
        backgroundTextureId = GlUtil.createExternalTexture();

        solidProgram = GlUtil.createProgram(VERTEX_SOLID, FRAGMENT_SOLID);
        solidPositionHandle = GLES20.glGetAttribLocation(solidProgram, "a_Position");
        solidColorHandle = GLES20.glGetAttribLocation(solidProgram, "a_Color");

        labelProgram = GlUtil.createProgram(VERTEX_LABEL, FRAGMENT_LABEL);
        labelPositionHandle = GLES20.glGetAttribLocation(labelProgram, "a_Position");
        labelTexCoordHandle = GLES20.glGetAttribLocation(labelProgram, "a_TexCoord");
        labelTextureHandle = GLES20.glGetUniformLocation(labelProgram, "u_Texture");
        labelTextureId = GlUtil.createImageTexture();
        labelText = "";

        loupeProgram = GlUtil.createProgram(VERTEX_LOUPE, FRAGMENT_LOUPE);
        loupePositionHandle = GLES20.glGetAttribLocation(loupeProgram, "a_Position");
        loupeTexCoordHandle = GLES20.glGetAttribLocation(loupeProgram, "a_TexCoord");
        loupeLocalHandle = GLES20.glGetAttribLocation(loupeProgram, "a_Local");
        loupeTextureHandle = GLES20.glGetUniformLocation(loupeProgram, "u_Texture");
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        viewportWidth = width;
        viewportHeight = height;
        GLES20.glViewport(0, 0, width, height);
        displayGeometryDirty = true;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        applyPendingCommands();

        Session activeSession = session;
        if (activeSession == null || viewportWidth == 0 || viewportHeight == 0) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            return;
        }
        if (displayGeometryDirty) {
            activeSession.setDisplayGeometry(displayRotation, viewportWidth, viewportHeight);
            displayGeometryDirty = false;
        }

        activeSession.setCameraTextureName(backgroundTextureId);

        // ARCore 1.41: update() returns the frame (there is no Session.getFrame()).
        Frame frame;
        try {
            frame = activeSession.update();
        } catch (CameraNotAvailableException e) {
            return;
        } catch (RuntimeException e) {
            // The activity may have paused or closed the session while this frame was queued.
            return;
        }
        if (frame == null) {
            return;
        }
        Camera camera = frame.getCamera();
        updateTilt(camera);
        Pose livePose = camera.getPose();
        if (livePose != null) {
            livePose.getTranslation(liveTranslation, 0);
            livePose.getRotationQuaternion(cameraQuaternion, 0);
        }

        GLES20.glViewport(0, 0, viewportWidth, viewportHeight);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        drawBackground(frame);

        camera.getProjectionMatrix(projectionMatrix, 0, 0.1f, 100f);
        camera.getViewMatrix(viewMatrix, 0);
        Projector.multiply(modelViewProjection, projectionMatrix, viewMatrix);

        trackingNow = camera.getTrackingState() == TrackingState.TRACKING;
        if (trackingNow) {
            updateHitTest(frame);
            updateAnchorPositions();
        } else {
            hitValid = false;
            hitState = ReticleView.STATE_OFF;
        }

        if (pendingTap) {
            if (trackingNow) {
                handleTap(frame);
            } else {
                pendingTap = false;
                toast("Hold still until the surface is found, then tap again.");
            }
        }

        if (pendingCancelParallax) {
            pendingCancelParallax = false;
            if (parallaxArmed) {
                parallaxArmed = false;
                toast("Precise point cancelled.");
                publishHud(true);
            }
        }
        if (pendingParallax) {
            pendingParallax = false;
            if (trackingNow) {
                handleParallax(frame);
            } else {
                toast("Hold still until tracking settles, then press \u2316.");
            }
        }
        if (parallaxArmed && trackingNow) {
            updateParallaxLive(frame);
        }

        frames++;
        drawOverlay();
        publishHud(false);
        // The photo is taken before the magnifier is drawn: it is an aiming aid, not content.
        maybeCapture();
        drawLoupe(frame);
    }

    /* --------------------------- command handling (GL thread) --------------------------- */

    private void applyPendingCommands() {
        if (!Float.isNaN(pendingScale)) {
            engine.setScale(pendingScale);
            pendingScale = Float.NaN;
            publishHud(true);
        }
        if (pendingBeginGather) {
            pendingBeginGather = false;
            gatherCount = 0;
        }
        if (pendingEndGather) {
            pendingEndGather = false;
            pendingAdd = true;
        }
        int mode = pendingMode;
        if (mode >= 0) {
            pendingMode = -1;
            engine.setMode(mode);
            detachAnchors();
            warnedSoftPoint = false;
            notifiedProjection = false;
            usedProjection = false;
            usedParallax = false;
            warnedTooClose = false;
            parallaxArmed = false;
            publishHud(true);
        }
        if (pendingUnits) {
            pendingUnits = false;
            engine.toggleImperial();
            publishHud(true);
        }
        int imperialRequest = pendingImperial;
        if (imperialRequest >= 0) {
            pendingImperial = -1;
            if (engine.imperial() != (imperialRequest == 1)) {
                engine.toggleImperial();
                publishHud(true);
            }
        }
        if (pendingAdd) {
            pendingAdd = false;
            handleAdd();
        }
        if (pendingUndo) {
            pendingUndo = false;
            engine.undo();
            if (!anchors.isEmpty()) {
                Anchor anchor = anchors.remove(anchors.size() - 1);
                if (anchor != null) {
                    anchor.detach();
                }
            }
            publishHud(true);
        }
        if (pendingClearGhosts) {
            pendingClearGhosts = false;
            ghosts.clear();
            publishHud(true);
        }
        if (pendingClear) {
            pendingClear = false;
            engine.clear();
            detachAnchors();
            warnedSoftPoint = false;
            notifiedProjection = false;
            usedProjection = false;
            usedParallax = false;
            warnedTooClose = false;
            parallaxArmed = false;
            publishHud(true);
        }
        if (pendingSave) {
            pendingSave = false;
            handleSave();
        }
    }

    /**
     * Level mode: the camera's own view direction against the horizon. ARCore's world Y is
     * up, so the forward vector's Y component *is* the sine of the pitch.
     */
    private void updateTilt(Camera camera) {
        Pose pose = camera.getPose();
        if (pose == null) {
            return;
        }
        pose.getRotationQuaternion(tiltQuaternion, 0);
        float qx = tiltQuaternion[0];
        float qy = tiltQuaternion[1];
        float qz = tiltQuaternion[2];
        float qw = tiltQuaternion[3];
        // forward = rotate((0,0,-1)) — its Y component is 2*qw*qx - 2*qz*qy
        float forwardY = 2f * (qw * qx - qz * qy);
        forwardY = Math.max(-1f, Math.min(1f, forwardY));
        engine.setTilt((float) Math.toDegrees(Math.asin(forwardY)));
    }

    private void handleAdd() {
        if (!hitValid) {
            toast("No surface under the ring \u2014 move a little and aim again.");
            return;
        }
        float px = hitTranslation[0];
        float py = hitTranslation[1];
        float pz = hitTranslation[2];
        boolean horizontal = hitHorizontal;
        float[] rotation = hitRotation;

        // Hold-to-settle: with a handful of samples from the last second, the median of
        // each axis beats whatever the final frame happened to say.
        if (gatherCount >= 3) {
            px = median(gatherX, gatherCount);
            py = median(gatherY, gatherCount);
            pz = median(gatherZ, gatherCount);
            horizontal = gatherHorizontal;
            rotation = gatherR;
        }

        // A gathered median is our own position, so it cannot borrow the hit's anchor.
        placePoint(px, py, pz, horizontal, rotation, gatherCount < 3, SOURCE_HIT);
    }

    /** Adds the point, anchors it in the world, and tells the HUD + haptics. */
    private void placePoint(float px, float py, float pz, boolean horizontal, float[] rotation,
                            boolean useHitAnchor, int source) {
        if (engine.mode() == MeasureEngine.LEVEL) {
            toast("Level mode needs no points \u2014 aim, read, then Save.");
            return;
        }
        // Two taps on practically the same spot is the classic depth artefact: it would save a
        // 3 cm "length" for an object that is metres away.
        if (engine.count() > 0) {
            float[] last = engine.point(engine.count() - 1);
            float[] candidate = {px, py, pz};
            if (MeasureEngine.distance(last, candidate) < 0.02f) {
                toast("That is the same spot as the last point \u2014 aim at the other end.");
                notifyPointRejected();
                return;
            }
        }
        if (!engine.addPoint(px, py, pz, horizontal)) {
            if (engine.wantsFloorNow()) {
                toast("That looks like a wall \u2014 measure from the floor, not the wall.");
            } else {
                toast("That is enough points \u2014 tap Save.");
            }
            notifyPointRejected();
            return;
        }

        Anchor anchor = null;
        Session activeSession = session;
        if (activeSession != null) {
            try {
                // Anchoring the hit itself inherits its trackable, which is what keeps a point
                // glued to the object instead of drifting as the world map refines.
                if (useHitAnchor && bestHitResult != null) {
                    anchor = bestHitResult.createAnchor();
                }
                if (anchor == null) {
                    float[] position = {px, py, pz};
                    float[] quaternion = {rotation[0], rotation[1], rotation[2], rotation[3]};
                    anchor = activeSession.createAnchor(new Pose(position, quaternion));
                }
            } catch (RuntimeException ignored) {
                // The point still stands even if the anchor could not be created.
            }
        }
        anchors.add(anchor);
        notifyPointAdded();
        if (source == SOURCE_HIT && engine.count() == 1 && hitDistance > 0f && hitDistance < 0.3f
                && !warnedTooClose) {
            warnedTooClose = true;
            toast("Very close to the surface \u2014 step back a little, ARCore is steadier past 40 cm.");
        }
        if (source == SOURCE_PROJECTED) {
            usedProjection = true;
            if (!notifiedProjection) {
                notifiedProjection = true;
                toast("No surface there \u2014 placed at the distance of the point before it.");
            }
        } else if (source == SOURCE_PARALLAX) {
            usedParallax = true;
        } else if (hitQuality != QUALITY_PLANE && !warnedSoftPoint) {
            warnedSoftPoint = true;
            toast(hitDistance > MAX_RELIABLE_DISTANCE
                    ? "Far away and depth-only \u2014 expect several cm of error at this range."
                    : "Rough surface: this point came from depth, not a flat plane. Expect a few cm.");
        }
        publishHud(true);
    }

    private void notifyPointRejected() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onPointRejected();
            }
        });
    }

    private void notifyPointAdded() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onPointAdded();
            }
        });
    }

    private void handleSave() {
        if (!engine.complete()) {
            toast("Not enough points yet.");
            return;
        }
        pinCurrent();
        final String modeName = engine.modeName();
        final String valueText = engine.formatted();
        final long stamp = System.currentTimeMillis();
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onSaved(modeName, valueText, stamp);
            }
        });
        engine.clear();
        detachAnchors();
        publishHud(true);
    }

    /** Keeps a faint copy of the measurement on screen so the next one can be measured against it. */
    private void pinCurrent() {
        int count = engine.count();
        if (count < 2) {
            return;
        }
        List<float[]> copy = new ArrayList<float[]>(count);
        for (int i = 0; i < count; i++) {
            float[] p = engine.point(i);
            copy.add(new float[]{p[0], p[1], p[2]});
        }
        ghosts.add(copy);
        while (ghosts.size() > MAX_GHOSTS) {
            ghosts.remove(0);
        }
    }

    private void detachAnchors() {
        for (Anchor anchor : anchors) {
            if (anchor != null) {
                anchor.detach();
            }
        }
        anchors.clear();
    }

    private void toast(final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onToast(message);
            }
        });
    }

    /* --------------------------- ARCore work --------------------------- */

    private void updateHitTest(Frame frame) {
        float aimX = clamp(viewportWidth / 2f + aimOffsetX, 1f, viewportWidth - 1f);
        float aimY = clamp(viewportHeight / 2f + aimOffsetY, 1f, viewportHeight - 1f);
        if (sampleHit(frame, aimX, aimY, engine.wantsFloorNow())
                && hitState == ReticleView.STATE_READY) {
            recordGatherSample();
        }

        hitProjected = false;
        // Aiming at something with no surface — a bottle top, a box lid, the far rim of a bucket:
        // there is nothing to hit there, but the point a tap would create is already known (the tap
        // ray at the distance of the point before it). Showing it while you aim means a height can
        // be read by tilting the phone, without a second hit or a second guess.
        boolean unresolved = !hitValid || hitQuality != QUALITY_PLANE
                || (engine.mode() == MeasureEngine.HEIGHT && engine.count() == 1);
        if (unresolved && engine.count() > 0 && engine.count() < engine.pointsAllowed()
                && engine.mode() != MeasureEngine.LEVEL) {
            boolean floorMode = engine.mode() == MeasureEngine.AREA
                    || engine.mode() == MeasureEngine.PERIMETER;
            float[] previous = engine.point(engine.count() - 1);
            if (projectTapOntoPlane(frame, aimX, aimY, previous, floorMode, projectedPoint)) {
                hitTranslation[0] = projectedPoint[0];
                hitTranslation[1] = projectedPoint[1];
                hitTranslation[2] = projectedPoint[2];
                hitValid = true;
                hitProjected = true;
                hitState = ReticleView.STATE_SOFT;
                hitDistance = Projector.distance3(liveTranslation, projectedPoint);
            }
        }
    }

    /**
     * One hit test at a screen pixel. Fills hitTranslation / hitRotation / hitHorizontal /
     * hitState, and returns whether anything usable was hit at all.
     */
    private boolean sampleHit(Frame frame, float x, float y, boolean wantsFloor) {
        boolean haveBest = false;
        boolean bestHorizontal = false;
        int bestQuality = QUALITY_POINT;
        float bestDistance = 0f;
        HitResult bestHit = null;
        boolean haveFallback = false;

        try {
            // hitTest returns a raw List in 1.41; the element type is HitResult.
            @SuppressWarnings("unchecked")
            java.util.List<HitResult> hits = (java.util.List<HitResult>) frame.hitTest(x, y);
            for (HitResult hit : hits) {
                Trackable trackable = hit.getTrackable();
                int quality;
                if (trackable instanceof Plane) {
                    if (!((Plane) trackable).isPoseInPolygon(hit.getHitPose())) {
                        continue;
                    }
                    quality = QUALITY_PLANE;
                } else if (trackable instanceof DepthPoint) {
                    quality = QUALITY_DEPTH;
                } else if (trackable instanceof Point) {
                    if (((Point) trackable).getOrientationMode()
                            != Point.OrientationMode.ESTIMATED_SURFACE_NORMAL) {
                        continue;
                    }
                    quality = QUALITY_POINT;
                } else {
                    continue;
                }

                float distance = hit.getDistance();
                // Anything closer than a hand's width is the lens or the depth sensor talking,
                // not the object being measured.
                if (distance < MIN_HIT_DISTANCE) {
                    continue;
                }

                Pose pose = hit.getHitPose();
                pose.getRotationQuaternion(rotationQuaternion, 0);
                boolean horizontal = Math.abs(Projector.upAxisY(
                        rotationQuaternion[0], rotationQuaternion[1],
                        rotationQuaternion[2], rotationQuaternion[3])) > 0.75f;

                // A floor has to be an actual tracked plane. A depth estimate has no real
                // orientation, and if it is wrong it poisons everything measured from it.
                boolean usable = !wantsFloor || (horizontal && quality == QUALITY_PLANE);
                if (!usable) {
                    // Keep one wall hit so the ring can turn amber and explain itself.
                    if (!haveFallback) {
                        pose.getTranslation(bestT, 0);
                        System.arraycopy(rotationQuaternion, 0, bestR, 0, 4);
                        haveFallback = true;
                        bestHorizontal = horizontal;
                        bestQuality = quality;
                        bestDistance = distance;
                        bestHit = hit;
                    }
                    continue;
                }

                // A tracked plane beats a depth estimate beats a bare feature point: depth and
                // point hits are re-estimated every frame, which is exactly why a marker placed
                // on one appears to slide off the object as the phone moves.
                if (!haveBest || quality < bestQuality) {
                    pose.getTranslation(bestT, 0);
                    System.arraycopy(rotationQuaternion, 0, bestR, 0, 4);
                    haveBest = true;
                    bestHorizontal = horizontal;
                    bestQuality = quality;
                    bestDistance = distance;
                    bestHit = hit;
                    if (quality == QUALITY_PLANE) {
                        break; // nothing can beat a plane
                    }
                }
            }
        } catch (RuntimeException e) {
            hitValid = false;
            hitState = ReticleView.STATE_OFF;
            return false;
        }

        if (!haveBest && !haveFallback) {
            hitValid = false;
            hitState = ReticleView.STATE_OFF;
            hitQuality = QUALITY_POINT;
            hitDistance = 0f;
            bestHitResult = null;
            return false;
        }

        System.arraycopy(bestT, 0, hitTranslation, 0, 3);
        System.arraycopy(bestR, 0, hitRotation, 0, 4);
        hitHorizontal = bestHorizontal;
        hitQuality = bestQuality;
        hitDistance = bestDistance;
        bestHitResult = bestHit;
        hitValid = true;

        if (wantsFloor && !bestHorizontal) {
            hitState = ReticleView.STATE_WARN;          // a wall where a floor is needed
        } else if (bestQuality == QUALITY_PLANE && bestDistance <= MAX_RELIABLE_DISTANCE) {
            hitState = ReticleView.STATE_READY;         // tracked plane, sane range
        } else {
            hitState = ReticleView.STATE_SOFT;          // depth/point estimate, or very far
        }
        return true;
    }

    /**
     * Turns a tap pixel into a world point without needing a surface there: the tap ray is
     * intersected with a plane through {@code through}, oriented vertically (facing the camera)
     * or horizontally for floor modes.
     *
     * This is what makes a bottle's height measurable at all. There is nothing for ARCore to hit
     * on top of a bottle, so without this the second tap had to fall back on a depth guess and
     * the answer was nonsense.
     */
    private boolean rayFromPixel(Frame frame, float pixelX, float pixelY,
                                 float[] outOrigin, float[] outDirection) {
        Pose cameraPose = frame.getCamera().getPose();
        if (cameraPose == null) {
            return false;
        }
        if (!Projector.invert(inverseProjection, projectionMatrix)) {
            return false;
        }

        float ndcX = pixelX / viewportWidth * 2f - 1f;
        float ndcY = 1f - pixelY / viewportHeight * 2f;
        if (!Projector.unproject(inverseProjection, ndcX, ndcY, -1f, rayNear)
                || !Projector.unproject(inverseProjection, ndcX, ndcY, 1f, rayFar)) {
            return false;
        }

        cameraPose.getRotationQuaternion(cameraQuaternion, 0);
        float dx = rayFar[0] - rayNear[0];
        float dy = rayFar[1] - rayNear[1];
        float dz = rayFar[2] - rayNear[2];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1e-6f) {
            return false;
        }
        Projector.rotate(cameraQuaternion, dx / length, dy / length, dz / length, outDirection);
        cameraPose.getTranslation(outOrigin, 0);
        return true;
    }

    private boolean projectTapOntoPlane(Frame frame, float pixelX, float pixelY,
                                        float[] through, boolean horizontalPlane, float[] out) {
        if (!rayFromPixel(frame, pixelX, pixelY, rayOrigin, rayDirection)) {
            return false;
        }

        if (horizontalPlane) {
            planeNormal[0] = 0f;
            planeNormal[1] = 1f;
            planeNormal[2] = 0f;
        } else {
            // A vertical plane square to the camera's line of sight.
            float[] forward = new float[3];
            Projector.rotate(cameraQuaternion, 0f, 0f, -1f, forward);
            float horizontal = (float) Math.sqrt(forward[0] * forward[0] + forward[2] * forward[2]);
            if (horizontal < 1e-3f) {
                return false;
            }
            planeNormal[0] = forward[0] / horizontal;
            planeNormal[1] = 0f;
            planeNormal[2] = forward[2] / horizontal;
        }

        float denom = planeNormal[0] * rayDirection[0]
                + planeNormal[1] * rayDirection[1]
                + planeNormal[2] * rayDirection[2];
        if (Math.abs(denom) < 1e-4f) {
            return false;
        }
        float numer = planeNormal[0] * (through[0] - rayOrigin[0])
                + planeNormal[1] * (through[1] - rayOrigin[1])
                + planeNormal[2] * (through[2] - rayOrigin[2]);
        float t = numer / denom;
        if (t <= 0.05f || t > 20f) {
            return false;
        }
        out[0] = rayOrigin[0] + t * rayDirection[0];
        out[1] = rayOrigin[1] + t * rayDirection[1];
        out[2] = rayOrigin[2] + t * rayDirection[2];
        return true;
    }

    /**
     * First press: freeze the aim onto the spot under the ring and ask for a step sideways.
     * Second press: intersect the two rays and place the point where they meet.
     */
    private void handleParallax(Frame frame) {
        if (engine.mode() == MeasureEngine.LEVEL) {
            toast("Level mode needs no points \u2014 aim, read, then Save.");
            return;
        }
        float centreX = viewportWidth * 0.5f;
        float centreY = viewportHeight * 0.5f;

        if (!parallaxArmed) {
            if (engine.count() >= engine.pointsAllowed()) {
                toast("That is enough points \u2014 tap Save.");
                notifyPointRejected();
                return;
            }
            if (!rayFromPixel(frame, centreX, centreY, parallaxOrigin, parallaxDirection)) {
                toast("Cannot read the camera aim yet \u2014 give it a second.");
                return;
            }
            parallaxArmed = true;
            parallaxBaseline = 0f;
            parallaxAngle = 0f;
            captureStill(frame);
            toast("Step 30 cm to the side, keep that same spot under the ring, then press \u2316 again.");
            publishHud(true);
            return;
        }

        if (!rayFromPixel(frame, centreX, centreY, secondRayOrigin, secondRayDirection)) {
            toast("Cannot read the camera aim yet \u2014 hold still a moment.");
            return;
        }
        float baseline = Projector.distance3(parallaxOrigin, secondRayOrigin);
        float angle = Projector.intersectRays(parallaxOrigin, parallaxDirection,
                secondRayOrigin, secondRayDirection, triangulatedPoint);
        parallaxArmed = false;

        if (angle < 0f || baseline < PARALLAX_MIN_BASELINE || angle < PARALLAX_MIN_ANGLE) {
            toast(baseline < PARALLAX_MIN_BASELINE
                    ? "You barely moved \u2014 take a step sideways, then press \u2316 twice."
                    : "The aim hardly turned \u2014 move further round the object and try again.");
            notifyPointRejected();
            publishHud(true);
            return;
        }

        float depth = Projector.distance3(liveTranslation, triangulatedPoint);
        if (depth < 0.05f) {
            toast("That came out behind the camera \u2014 aim at the object, not past it.");
            notifyPointRejected();
            publishHud(true);
            return;
        }
        // The error scales with distance squared over the baseline: this is the whole reason a
        // wider step makes a better point.
        float error = (depth * depth * TAP_ANGULAR_ERROR) / baseline + 0.0015f;
        String message = String.format(Locale.US,
                "Point placed \u00B7 \u00B1%.0f mm (moved %.0f cm, %.0f\u00B0)",
                error * 1000f, baseline * 100f, Math.toDegrees(angle));
        float[] rotation = {cameraQuaternion[0], cameraQuaternion[1],
                cameraQuaternion[2], cameraQuaternion[3]};
        placePoint(triangulatedPoint[0], triangulatedPoint[1], triangulatedPoint[2],
                false, rotation, false, SOURCE_PARALLAX);
        toast(message);
        publishHud(true);
    }

    /** Live guidance while the first aim is held: how far you have moved, and the angle. */
    private void updateParallaxLive(Frame frame) {
        parallaxBaseline = Projector.distance3(parallaxOrigin, liveTranslation);
        if (!rayFromPixel(frame, viewportWidth * 0.5f, viewportHeight * 0.5f,
                secondRayOrigin, secondRayDirection)) {
            parallaxAngle = 0f;
            return;
        }
        float angle = Projector.intersectRays(parallaxOrigin, parallaxDirection,
                secondRayOrigin, secondRayDirection, triangulatedPoint);
        parallaxAngle = angle < 0f ? 0f : angle;
    }

    /** A small still of what the ring was on, so the spot can be found again after moving. */
    private void captureStill(Frame frame) {
        final Bitmap still = grabStill(frame);
        if (still == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onStillCaptured(still);
            }
        });
    }

    /** Luma-only thumbnail: greyscale is enough to recognise a spot, and it costs no colour maths. */
    private Bitmap grabStill(Frame frame) {
        Image image = null;
        try {
            image = frame.acquireCameraImage();
            if (image == null) {
                return null;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer luma = plane.getBuffer();
            int rowStride = plane.getRowStride();
            int step = Math.max(1, Math.min(width, height) / 96);
            int outWidth = Math.max(1, width / step);
            int outHeight = Math.max(1, height / step);
            int[] pixels = new int[outWidth * outHeight];
            for (int y = 0; y < outHeight; y++) {
                int rowStart = y * step * rowStride;
                for (int x = 0; x < outWidth; x++) {
                    int index = rowStart + x * step;
                    int value = index < luma.limit() ? (luma.get(index) & 0xFF) : 0;
                    pixels[y * outWidth + x] = 0xFF000000 | (value << 16) | (value << 8) | value;
                }
            }
            return Bitmap.createBitmap(pixels, outWidth, outHeight, Bitmap.Config.ARGB_8888);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (image != null) {
                image.close();
            }
        }
    }

    /**
     * A tap on the image. Unlike the ring it aims with a finger, which is the gesture people
     * reach for first — two taps and the length is there.
     */
    private void handleTap(Frame frame) {
        pendingTap = false;
        if (engine.mode() == MeasureEngine.LEVEL) {
            toast("Level mode needs no points \u2014 aim, read, then Save.");
            return;
        }
        float x = clamp(tapPixelX, 1f, viewportWidth - 1f);
        float y = clamp(tapPixelY, 1f, viewportHeight - 1f);
        boolean wantsFloor = engine.wantsFloorNow();

        boolean foundSurface = sampleHit(frame, x, y, wantsFloor);
        boolean onPlane = foundSurface && hitQuality == QUALITY_PLANE;

        // Height mode, second point: this is the TOP of the object, and a plane hit here is almost
        // always the floor *behind* it. Aim a centimetre below the top and the ray sails past the
        // object onto the ground again — that is how a 25 cm bottle read 3 cm, twice. So the top is
        // always placed on the vertical plane through the base, whatever happens to be behind it.
        boolean heightTop = engine.mode() == MeasureEngine.HEIGHT && engine.count() == 1;

        if ((!onPlane || heightTop) && engine.count() > 0) {
            // Nothing solid where the finger is (the top of a bottle, the rim of a box). Place the
            // point at the distance of the point already measured instead of guessing.
            boolean floorMode = engine.mode() == MeasureEngine.AREA
                    || engine.mode() == MeasureEngine.PERIMETER;
            float[] previous = engine.point(engine.count() - 1);
            if (projectTapOntoPlane(frame, x, y, previous, floorMode, projectedPoint)) {
                placePoint(projectedPoint[0], projectedPoint[1], projectedPoint[2],
                        floorMode, cameraQuaternion, false, SOURCE_PROJECTED);
                if (heightTop && engine.complete() && engine.value() < 0.02f) {
                    toast("That point is level with the base \u2014 aim at the top of the object,"
                            + " not at the floor behind it.");
                }
                updateHitTest(frame);
                return;
            }
        }

        if (!foundSurface) {
            toast("No surface there \u2014 tap on the floor, a table or a wall.");
            updateHitTest(frame);
            return;
        }
        if (wantsFloor && !hitHorizontal) {
            toast("That is a wall. Tap the floor at the base of the object first.");
            updateHitTest(frame);
            return;
        }

        placePoint(hitTranslation[0], hitTranslation[1], hitTranslation[2], hitHorizontal,
                hitRotation, true, SOURCE_HIT);
        updateHitTest(frame); // give the ring its own feedback back for this frame
    }

    /** Keeps the last second of accepted hits so a held tap can take their median. */
    private void recordGatherSample() {
        if (gatherCount < gatherX.length) {
            gatherX[gatherCount] = hitTranslation[0];
            gatherY[gatherCount] = hitTranslation[1];
            gatherZ[gatherCount] = hitTranslation[2];
            gatherCount++;
        }
        System.arraycopy(hitRotation, 0, gatherR, 0, 4);
        gatherHorizontal = hitHorizontal;
    }

    private static float clamp(float value, float low, float high) {
        return value < low ? low : (value > high ? high : value);
    }

    /** Per-axis median: the point a held tap settles on. */
    private static float median(float[] values, int count) {
        float[] copy = new float[count];
        System.arraycopy(values, 0, copy, 0, count);
        Arrays.sort(copy);
        return copy[count / 2];
    }

    private void updateAnchorPositions() {
        int count = Math.min(anchors.size(), engine.count());
        Session activeSession = session;
        boolean retryNow = (frames % 30) == 0;
        for (int i = 0; i < count; i++) {
            Anchor anchor = anchors.get(i);
            if (anchor == null) {
                // An anchor that failed to create leaves a raw world position, which drifts as
                // ARCore refines its map. Try again now and then rather than giving up.
                if (retryNow && activeSession != null) {
                    try {
                        float[] p = engine.point(i);
                        anchors.set(i, activeSession.createAnchor(new Pose(p, IDENTITY_ROTATION)));
                    } catch (RuntimeException ignored) {
                        // Still no anchor; the point keeps its last known position.
                    }
                }
                continue;
            }
            if (anchor.getTrackingState() != TrackingState.TRACKING) {
                continue;
            }
            anchor.getPose().getTranslation(translation, 0);
            engine.applyAnchorPosition(i, translation[0], translation[1], translation[2]);
        }
    }

    /* --------------------------- drawing --------------------------- */

    private void drawBackground(Frame frame) {
        try {
            frame.transformCoordinates2d(
                    Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                    quadCoords,
                    Coordinates2d.TEXTURE_NORMALIZED,
                    quadTexCoords);
        } catch (RuntimeException e) {
            return;
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(backgroundProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, backgroundTextureId);
        GLES20.glUniform1i(bgTextureHandle, 0);

        quadCoords.position(0);
        GLES20.glVertexAttribPointer(bgPositionHandle, 2, GLES20.GL_FLOAT, false, 0, quadCoords);
        GLES20.glEnableVertexAttribArray(bgPositionHandle);
        quadTexCoords.position(0);
        GLES20.glVertexAttribPointer(bgTexCoordHandle, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords);
        GLES20.glEnableVertexAttribArray(bgTexCoordHandle);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(bgPositionHandle);
        GLES20.glDisableVertexAttribArray(bgTexCoordHandle);
        GLES20.glDepthMask(true);
    }

    private void drawOverlay() {
        int count = engine.count();
        solidVertices.clear();
        drawGhosts();
        if (count == 0) {
            drawSolidVertices();
            return;
        }

        float width = viewportWidth;
        float height = viewportHeight;
        float[][] screen = new float[count][2];
        float[] depth = new float[count];
        boolean[] visible = new boolean[count];

        for (int i = 0; i < count; i++) {
            float[] p = engine.point(i);
            visible[i] = Projector.project(modelViewProjection, p[0], p[1], p[2],
                    viewportWidth, viewportHeight, screen[i], ndcZ);
            depth[i] = ndcZ[0];
        }

        for (int i = 0; i < count; i++) {
            if (visible[i]) {
                addMarker(screen[i][0], screen[i][1], depth[i], width, height, i == 0);
            }
        }

        int labelFrom = -1;
        int labelTo = -1;
        int mode = engine.mode();

        if (count >= 2) {
            if (mode == MeasureEngine.PERIMETER && count >= 3) {
                for (int i = 1; i < count; i++) {
                    if (visible[i - 1] && visible[i]) {
                        addLine(screen[i - 1], depth[i - 1], screen[i], depth[i],
                                width, height, 4f, 0.30f, 0.88f, 1f, 0.95f);
                    }
                }
                // The closing segment is what turns a path into a room.
                if (visible[count - 1] && visible[0]) {
                    addLine(screen[count - 1], depth[count - 1], screen[0], depth[0],
                            width, height, 4f, 1f, 0.75f, 0.35f, 0.95f);
                }
                labelFrom = count - 1;
                labelTo = 0;
            } else if (mode == MeasureEngine.VOLUME && count >= 3) {
                drawBoxVolume();
                labelFrom = 0;
                labelTo = 2;
            } else if (mode == MeasureEngine.AREA && count >= 3) {
                List<Integer> outline = engine.outlineOrder();
                for (int k = 0; k < outline.size(); k++) {
                    int from = outline.get(k);
                    int to = outline.get((k + 1) % outline.size());
                    if (visible[from] && visible[to]) {
                        addLine(screen[from], depth[from], screen[to], depth[to],
                                width, height, 4f, 0.30f, 0.88f, 1f, 0.95f);
                    }
                }
                labelFrom = outline.get(0);
                labelTo = outline.get(1 % outline.size());
            } else if (mode == MeasureEngine.PATH) {
                for (int i = 1; i < count; i++) {
                    if (visible[i - 1] && visible[i]) {
                        addLine(screen[i - 1], depth[i - 1], screen[i], depth[i],
                                width, height, 5f, 0.30f, 0.88f, 1f, 1f);
                    }
                }
                labelFrom = count - 2;
                labelTo = count - 1;
            } else if (mode == MeasureEngine.ANGLE && count >= 3) {
                if (visible[0] && visible[1]) {
                    addLine(screen[0], depth[0], screen[1], depth[1],
                            width, height, 5f, 0.30f, 0.88f, 1f, 1f);
                }
                if (visible[1] && visible[2]) {
                    addLine(screen[1], depth[1], screen[2], depth[2],
                            width, height, 5f, 0.30f, 0.88f, 1f, 0.55f);
                }
                labelFrom = 1;
                labelTo = 2;
            } else if (mode == MeasureEngine.HEIGHT) {
                if (visible[0] && visible[1]) {
                    // faint line between the taps, then the vertical line that *is* the height
                    addLine(screen[0], depth[0], screen[1], depth[1],
                            width, height, 3f, 1f, 1f, 1f, 0.32f);
                    addHeightGuideline();
                }
                labelFrom = 0;
                labelTo = 1;
            } else if (visible[0] && visible[1]) {
                addLine(screen[0], depth[0], screen[1], depth[1],
                        width, height, 5f, 0.30f, 0.88f, 1f, 1f);
                labelFrom = 0;
                labelTo = 1;
            }
        }

        drawSolidVertices();

        if (engine.complete() && labelFrom >= 0 && labelTo >= 0
                && visible[labelFrom] && visible[labelTo]) {
            float labelX = (screen[labelFrom][0] + screen[labelTo][0]) / 2f;
            float labelY = (screen[labelFrom][1] + screen[labelTo][1]) / 2f - 64f;
            float labelZ = (depth[labelFrom] + depth[labelTo]) / 2f;
            drawLabel(labelX, labelY, labelZ, "\u2248 " + engine.formatted());
        }
    }

    /** Faint lines + dots for each measurement kept with Save. No labels: they would pile up. */
    private void drawGhosts() {
        if (ghosts.isEmpty()) {
            return;
        }
        for (int g = 0; g < ghosts.size(); g++) {
            List<float[]> pts = ghosts.get(g);
            int n = pts.size();
            if (n < 2) {
                continue;
            }
            float[][] screen = new float[n][2];
            float[] depth = new float[n];
            boolean[] visible = new boolean[n];
            for (int i = 0; i < n; i++) {
                float[] p = pts.get(i);
                visible[i] = Projector.project(modelViewProjection, p[0], p[1], p[2],
                        viewportWidth, viewportHeight, screen[i], ndcZ);
                depth[i] = ndcZ[0];
            }
            for (int i = 1; i < n; i++) {
                if (visible[i - 1] && visible[i]) {
                    addLine(screen[i - 1], depth[i - 1], screen[i], depth[i],
                            viewportWidth, viewportHeight, 3f, 0.72f, 0.86f, 1f, 0.30f);
                }
            }
            for (int i = 0; i < n; i++) {
                if (visible[i]) {
                    addMarker(screen[i][0], screen[i][1], depth[i],
                            viewportWidth, viewportHeight, i == 0, 0.42f);
                }
            }
        }
    }

    /** Draws the twelve edges of the box through the tapped corners. */
    private void drawBoxVolume() {
        int count = engine.count();
        if (count < 2) {
            return;
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            float[] p = engine.point(i);
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            minZ = Math.min(minZ, p[2]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
            maxZ = Math.max(maxZ, p[2]);
        }

        float[][] screen = new float[8][2];
        float[] depth = new float[8];
        boolean[] visible = new boolean[8];
        for (int i = 0; i < 8; i++) {
            float x = ((i & 1) != 0) ? maxX : minX;
            float y = ((i & 2) != 0) ? maxY : minY;
            float z = ((i & 4) != 0) ? maxZ : minZ;
            visible[i] = Projector.project(modelViewProjection, x, y, z,
                    viewportWidth, viewportHeight, screen[i], ndcZ);
            depth[i] = ndcZ[0];
        }

        int[][] edges = {
                {0, 1}, {2, 3}, {4, 5}, {6, 7},
                {0, 2}, {1, 3}, {4, 6}, {5, 7},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] edge : edges) {
            if (visible[edge[0]] && visible[edge[1]]) {
                addLine(screen[edge[0]], depth[edge[0]], screen[edge[1]], depth[edge[1]],
                        viewportWidth, viewportHeight, 4f, 0.30f, 0.88f, 1f, 0.9f);
            }
        }
    }

    private void addHeightGuideline() {
        float[] a = engine.point(0);
        float[] b = engine.point(1);
        float baseY = Math.min(a[1], b[1]);
        float topY = Math.max(a[1], b[1]);
        float midX = (a[0] + b[0]) / 2f;
        float midZ = (a[2] + b[2]) / 2f;

        if (!Projector.project(modelViewProjection, midX, baseY, midZ,
                viewportWidth, viewportHeight, screenBottom, ndcZ)) {
            return;
        }
        float bottomZ = ndcZ[0];
        if (!Projector.project(modelViewProjection, midX, topY, midZ,
                viewportWidth, viewportHeight, screenTop, ndcZ)) {
            return;
        }
        addLine(screenBottom, bottomZ, screenTop, ndcZ[0],
                viewportWidth, viewportHeight, 6f, 0.30f, 0.88f, 1f, 1f);
    }

    private void addMarker(float x, float y, float z, float width, float height, boolean first) {
        addMarker(x, y, z, width, height, first, 1f);
    }

    private void addMarker(float x, float y, float z, float width, float height, boolean first,
                           float alpha) {
        float size = 7f;
        float red = first ? 0.30f : 1f;
        float green = first ? 0.88f : 1f;
        float blue = first ? 1f : 1f;

        addQuad(x - size - 2f, y - size - 2f, z, x + size + 2f, y - size - 2f, z,
                x + size + 2f, y + size + 2f, z, x - size - 2f, y + size + 2f, z,
                width, height, 0f, 0f, 0f, 0.55f);
        addQuad(x - size, y - size, z, x + size, y - size, z,
                x + size, y + size, z, x - size, y + size, z,
                width, height, red, green, blue, alpha);
    }

    private void addLine(float[] a, float aZ, float[] b, float bZ, float width, float height,
                         float thickness, float r, float g, float blue, float alpha) {
        float dx = b[0] - a[0];
        float dy = b[1] - a[1];
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.001f) {
            return;
        }
        float nx = -dy / length * (thickness / 2f);
        float ny = dx / length * (thickness / 2f);

        addQuad(a[0] + nx, a[1] + ny, aZ, b[0] + nx, b[1] + ny, bZ,
                b[0] - nx, b[1] - ny, bZ, a[0] - nx, a[1] - ny, aZ,
                width, height, 0f, 0f, 0f, 0.40f);
        addQuad(a[0] + nx, a[1] + ny, aZ, b[0] + nx, b[1] + ny, bZ,
                b[0] - nx, b[1] - ny, bZ, a[0] - nx, a[1] - ny, aZ,
                width, height, r, g, blue, alpha);
    }

    private void addQuad(float x0, float y0, float z0, float x1, float y1, float z1,
                         float x2, float y2, float z2, float x3, float y3, float z3,
                         float width, float height, float r, float g, float b, float a) {
        putSolid(x0, y0, z0, width, height, r, g, b, a);
        putSolid(x1, y1, z1, width, height, r, g, b, a);
        putSolid(x2, y2, z2, width, height, r, g, b, a);
        putSolid(x0, y0, z0, width, height, r, g, b, a);
        putSolid(x2, y2, z2, width, height, r, g, b, a);
        putSolid(x3, y3, z3, width, height, r, g, b, a);
    }

    private void putSolid(float x, float y, float z, float width, float height,
                          float r, float g, float b, float a) {
        if (solidVertices.position() + SOLID_FLOATS_PER_VERTEX > MAX_SOLID_VERTICES * SOLID_FLOATS_PER_VERTEX) {
            return;
        }
        solidVertices.put(2f * x / width - 1f);
        solidVertices.put(1f - 2f * y / height);
        solidVertices.put(z);
        solidVertices.put(r);
        solidVertices.put(g);
        solidVertices.put(b);
        solidVertices.put(a);
    }

    private void drawSolidVertices() {
        int vertices = solidVertices.position() / SOLID_FLOATS_PER_VERTEX;
        if (vertices == 0) {
            return;
        }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glUseProgram(solidProgram);

        solidVertices.position(0);
        GLES20.glVertexAttribPointer(solidPositionHandle, 3, GLES20.GL_FLOAT, false,
                SOLID_FLOATS_PER_VERTEX * 4, solidVertices);
        GLES20.glEnableVertexAttribArray(solidPositionHandle);
        solidVertices.position(3);
        GLES20.glVertexAttribPointer(solidColorHandle, 4, GLES20.GL_FLOAT, false,
                SOLID_FLOATS_PER_VERTEX * 4, solidVertices);
        GLES20.glEnableVertexAttribArray(solidColorHandle);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertices);

        GLES20.glDisableVertexAttribArray(solidPositionHandle);
        GLES20.glDisableVertexAttribArray(solidColorHandle);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
    }

    private void drawLabel(float centerX, float centerY, float z, String text) {
        long now = System.currentTimeMillis();
        boolean refresh = !text.equals(labelText) && (now - lastLabelUpdate) > 90;
        if (refresh) {
            labelText = text;
            lastLabelUpdate = now;
            Bitmap bitmap = makeLabelBitmap(text);
            GlUtil.uploadBitmap(labelTextureId, bitmap);
            bitmap.recycle();
        }

        float width = Math.min(viewportWidth * 0.62f, 420f);
        float height = width / 4f;
        float left = centerX - width / 2f;
        float right = centerX + width / 2f;
        float top = centerY - height / 2f;
        float bottom = centerY + height / 2f;

        labelVertices.clear();
        putLabel(left, top, z, 0f, 0f);
        putLabel(right, top, z, 1f, 0f);
        putLabel(right, bottom, z, 1f, 1f);
        putLabel(left, top, z, 0f, 0f);
        putLabel(right, bottom, z, 1f, 1f);
        putLabel(left, bottom, z, 0f, 1f);

        GLES20.glUseProgram(labelProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labelTextureId);
        GLES20.glUniform1i(labelTextureHandle, 0);

        labelVertices.position(0);
        GLES20.glVertexAttribPointer(labelPositionHandle, 3, GLES20.GL_FLOAT, false,
                LABEL_FLOATS_PER_VERTEX * 4, labelVertices);
        GLES20.glEnableVertexAttribArray(labelPositionHandle);
        labelVertices.position(3);
        GLES20.glVertexAttribPointer(labelTexCoordHandle, 2, GLES20.GL_FLOAT, false,
                LABEL_FLOATS_PER_VERTEX * 4, labelVertices);
        GLES20.glEnableVertexAttribArray(labelTexCoordHandle);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);

        GLES20.glDisableVertexAttribArray(labelPositionHandle);
        GLES20.glDisableVertexAttribArray(labelTexCoordHandle);
    }

    private void putLabel(float x, float y, float z, float u, float v) {
        labelVertices.put(2f * x / viewportWidth - 1f);
        labelVertices.put(1f - 2f * y / viewportHeight);
        labelVertices.put(z);
        labelVertices.put(u);
        labelVertices.put(v);
    }

    private Bitmap makeLabelBitmap(String text) {
        int width = 512;
        int height = 128;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF box = new RectF(6f, 22f, width - 6f, height - 22f);
        paint.setColor(Color.argb(222, 6, 12, 19));
        canvas.drawRoundRect(box, 42f, 42f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setColor(Color.argb(170, 76, 224, 255));
        canvas.drawRoundRect(box, 42f, 42f, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(234, 246, 255));
        paint.setTextSize(60f);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float baseline = height / 2f - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(text, width / 2f, baseline, paint);
        return bitmap;
    }

    /* --------------------------- HUD publishing --------------------------- */

    /* --------------------------- magnifier + photo --------------------------- */

    /**
     * The magnifier: a disc of the camera at 3x, drawn above the ring, showing the patch of
     * surface the ring is actually on. It cannot change the measurement by itself — it makes
     * a 2 mm miss visible, which is what "aim carefully" means in practice.
     */
    private void drawLoupe(Frame frame) {
        if (viewportWidth <= 0 || viewportHeight <= 0 || loupeProgram == 0) {
            return;
        }
        float aimX = clamp(viewportWidth / 2f + aimOffsetX, 1f, viewportWidth - 1f);
        float aimY = clamp(viewportHeight / 2f + aimOffsetY, 1f, viewportHeight - 1f);

        float half = Math.min(viewportWidth, viewportHeight) * 0.105f;
        if (half < 40f) {
            return;
        }
        // Above the ring normally, below it when the ring is near the top of the screen.
        float centerY = aimY - half * 2.4f;
        if (centerY - half < half * 0.15f) {
            centerY = aimY + half * 2.4f;
        }

        float left = aimX - half;
        float right = aimX + half;
        float top = centerY - half;
        float bottom = centerY + half;

        // Source patch is a third of the drawn disc, so the loupe magnifies 3x.
        float srcHalf = half / 3f;
        float srcLeft = clamp(aimX - srcHalf, 0f, viewportWidth);
        float srcRight = clamp(aimX + srcHalf, 0f, viewportWidth);
        float srcTop = clamp(aimY - srcHalf, 0f, viewportHeight);
        float srcBottom = clamp(aimY + srcHalf, 0f, viewportHeight);

        loupeSource.position(0);
        loupeSource.put(toNdcX(srcLeft)).put(toNdcY(srcTop));
        loupeSource.put(toNdcX(srcRight)).put(toNdcY(srcTop));
        loupeSource.put(toNdcX(srcLeft)).put(toNdcY(srcBottom));
        loupeSource.put(toNdcX(srcRight)).put(toNdcY(srcBottom));
        loupeSource.position(0);
        loupeTexCoords.position(0);
        try {
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                    loupeSource, Coordinates2d.TEXTURE_NORMALIZED, loupeTexCoords);
        } catch (RuntimeException e) {
            return;
        }
        float[] uv = new float[8];
        loupeTexCoords.position(0);
        loupeTexCoords.get(uv);

        float x0 = toNdcX(left);
        float x1 = toNdcX(right);
        float y0 = toNdcY(top);
        float y1 = toNdcY(bottom);

        loupeVertices.clear();
        putLoupe(x0, y0, uv[0], uv[1], 0f, 0f);
        putLoupe(x1, y0, uv[2], uv[3], 1f, 0f);
        putLoupe(x0, y1, uv[4], uv[5], 0f, 1f);
        putLoupe(x1, y0, uv[2], uv[3], 1f, 0f);
        putLoupe(x1, y1, uv[6], uv[7], 1f, 1f);
        putLoupe(x0, y1, uv[4], uv[5], 0f, 1f);
        loupeVertices.position(0);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(loupeProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, backgroundTextureId);
        GLES20.glUniform1i(loupeTextureHandle, 0);

        int stride = 6 * 4;
        loupeVertices.position(0);
        GLES20.glVertexAttribPointer(loupePositionHandle, 2, GLES20.GL_FLOAT, false, stride, loupeVertices);
        GLES20.glEnableVertexAttribArray(loupePositionHandle);
        loupeVertices.position(2);
        GLES20.glVertexAttribPointer(loupeTexCoordHandle, 2, GLES20.GL_FLOAT, false, stride, loupeVertices);
        GLES20.glEnableVertexAttribArray(loupeTexCoordHandle);
        loupeVertices.position(4);
        GLES20.glVertexAttribPointer(loupeLocalHandle, 2, GLES20.GL_FLOAT, false, stride, loupeVertices);
        GLES20.glEnableVertexAttribArray(loupeLocalHandle);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);

        GLES20.glDisableVertexAttribArray(loupePositionHandle);
        GLES20.glDisableVertexAttribArray(loupeTexCoordHandle);
        GLES20.glDisableVertexAttribArray(loupeLocalHandle);
        GLES20.glDepthMask(true);
    }

    private void putLoupe(float x, float y, float u, float v, float localX, float localY) {
        loupeVertices.put(x).put(y).put(u).put(v).put(localX).put(localY);
    }

    private float toNdcX(float x) {
        return x / viewportWidth * 2f - 1f;
    }

    private float toNdcY(float y) {
        return 1f - y / viewportHeight * 2f;
    }

    /** Reads the framebuffer back for the photo button: camera + lines + labels, no HUD. */
    private void maybeCapture() {
        if (!pendingCapture) {
            return;
        }
        pendingCapture = false;
        int w = viewportWidth;
        int h = viewportHeight;
        if (w <= 0 || h <= 0) {
            return;
        }
        try {
            ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
            pixels.order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
            pixels.position(0);
            Bitmap raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            raw.copyPixelsFromBuffer(pixels);
            Matrix flip = new Matrix();
            flip.preScale(1f, -1f);
            Bitmap upright = Bitmap.createBitmap(raw, 0, 0, w, h, flip, false);
            raw.recycle();
            deliverCapture(upright);
        } catch (RuntimeException e) {
            toast("Could not capture the photo.");
        } catch (OutOfMemoryError e) {
            toast("Not enough memory to capture that photo.");
        }
    }

    private void deliverCapture(final Bitmap bitmap) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onCaptureReady(bitmap);
            }
        });
    }

    /**
     * A length of a few centimetres between two taps is nearly always a depth artefact on a
     * shiny, curved or distant object — say so on the card instead of showing a confident number.
     */
    private String subtitleWithSuspicion() {
        String subtitle = engine.subtitle();
        if (!engine.complete() || !isLengthMode(engine.mode())) {
            return subtitle;
        }
        float value = engine.value();
        if (value > 0.05f) {
            return subtitle;
        }
        return "\u26A0 points only "
                + MeasureEngine.lengthText(value, engine.imperial())
                + " apart \u2014 aim at a flat surface and try again";
    }

    private static boolean isLengthMode(int mode) {
        return mode == MeasureEngine.HEIGHT || mode == MeasureEngine.DISTANCE
                || mode == MeasureEngine.PATH || mode == MeasureEngine.PERIMETER
                || mode == MeasureEngine.DIAMETER;
    }

    /** One line telling the user what the ring is on: the fix for "why is this number wrong?". */
    private String surfaceText() {
        if (!trackingNow) {
            return "tracking lost \u2014 move the phone slowly";
        }
        if (!hitValid) {
            return "no surface under the ring";
        }
        if (hitProjected) {
            return "no surface \u00B7 by distance \u00B7 "
                    + MeasureEngine.lengthText(hitDistance, engine.imperial());
        }
        String range = MeasureEngine.lengthText(hitDistance, engine.imperial());
        if (hitQuality == QUALITY_PLANE) {
            return hitDistance > MAX_RELIABLE_DISTANCE
                    ? "flat surface \u00B7 " + range + " \u00B7 far, expect several cm"
                    : "flat surface \u00B7 " + range;
        }
        String kind = hitQuality == QUALITY_DEPTH ? "depth only" : "camera estimate";
        return hitDistance > MAX_RELIABLE_DISTANCE
                ? kind + " \u00B7 " + range + " \u00B7 far and rough"
                : kind + " \u00B7 " + range + " \u00B7 rough";
    }

    private void publishHud(boolean force) {
        String value = engine.complete() ? engine.formatted() : "";
        String preview = "";
        if (!engine.complete() && hitValid && engine.count() > 0) {
            preview = engine.previewFormatted(
                    hitTranslation[0], hitTranslation[1], hitTranslation[2]);
        }
        String key = engine.mode() + "|" + value + "|" + engine.count() + "|"
                + engine.complete() + "|" + hitState + "|" + engine.imperial() + "|" + trackingNow
                + "|" + preview + "|" + parallaxArmed + "|"
                + (parallaxArmed ? (int) (parallaxBaseline * 10f) + ":" + (int) (parallaxAngle * 100f) : "");
        if (!force && key.equals(lastHudKey)) {
            return;
        }
        // LEVEL changes every frame; 12 updates a second is plenty and keeps the main
        // thread free for the camera surface.
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastHudPost < 80L) {
            return;
        }
        lastHudPost = now;
        lastHudKey = key;

        final HudState state = new HudState();
        state.modeName = engine.modeName();
        state.value = value;
        state.preview = preview;
        state.surface = surfaceText();
        state.ghostCount = ghosts.size();
        state.pointsAllowed = engine.pointsAllowed();
        String subtitle = subtitleWithSuspicion();
        if (usedProjection && engine.complete() && subtitle.indexOf('\u26A0') < 0) {
            subtitle = subtitle + " \u00B7 one point placed by distance";
        }
        state.subtitle = subtitle.length() == 0
                ? engine.modeName()
                : engine.modeName() + " \u00B7 " + subtitle;
        state.parallaxArmed = parallaxArmed;
        if (parallaxArmed) {
            float movedCm = parallaxBaseline * 100f;
            float degrees = (float) Math.toDegrees(parallaxAngle);
            if (parallaxBaseline < PARALLAX_MIN_BASELINE) {
                state.surface = String.format(Locale.US,
                        "moved %.0f cm \u00B7 %.0f\u00B0 \u00B7 step sideways", movedCm, degrees);
            } else {
                float depth = Projector.distance3(liveTranslation, triangulatedPoint);
                float error = (depth * depth * TAP_ANGULAR_ERROR) / Math.max(parallaxBaseline, 0.01f);
                state.surface = String.format(Locale.US,
                        "moved %.0f cm \u00B7 %.0f\u00B0 \u00B7 about \u00B1%.0f mm",
                        movedCm, degrees, error * 1000f + 1.5f);
            }
            state.hint = "Aim at the same spot, then press \u2316";
        }
        state.hint = state.hint == null || state.hint.length() == 0
                ? engine.hint()
                : state.hint;
        if (usedParallax && engine.complete() && state.subtitle.indexOf('\u26A0') < 0) {
            state.subtitle = state.subtitle + " \u00B7 precise points";
        }
        state.complete = engine.complete();
        state.imperial = engine.imperial();
        state.tracking = trackingNow;
        state.hitState = hitState;
        state.pointCount = engine.count();
        state.modeIndex = engine.mode();

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onHud(state);
            }
        });
    }
}
