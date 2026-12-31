package com.archnemesis007.tapelens;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.ar.core.ArCoreApk;
import com.google.ar.core.CameraConfig;
import com.google.ar.core.CameraConfigFilter;
import com.google.ar.core.Config;
import com.google.ar.core.Session;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * The measuring screen: an ARCore session rendered by {@link ArRenderer}, with the
 * controls in a plain-view HUD on top. Everything happens inside the app — no browser.
 */
public class MainActivity extends Activity {

    private static final int CAMERA_PERMISSION_REQUEST = 1001;
    private static final String PREFS = "tapelens";
    private static final String PREF_HISTORY = "history";
    private static final String PREF_SCALE = "scale";
    private static final String PREF_TIP = "tipShown";
    private static final String PREF_MODE = "mode";
    private static final String PREF_IMPERIAL = "imperial";
    /** How far the aim point may be dragged from the centre, in dp. */
    private static final float AIM_LIMIT_DP = 90f;

    private static final String BG = "#070b12";
    private static final String INK = "#eaf6ff";
    private static final String DIM = "#93a8bd";
    private static final String ACCENT = "#4ce0ff";

    private GLSurfaceView surfaceView;
    private ArRenderer renderer;
    private Session session;
    private boolean installRequested;
    private boolean arMessageShown;

    private ReticleView reticle;
    private TextView statusView;
    private TextView unitsChip;
    private TextView messageView;
    private TextView keptChip;
    private HorizontalScrollView modeScroller;
    private long lastPreviewAt;
    private float addButtonAlpha = 1f;
    private long lastDragAt;

    private TextView torchChip;
    private TextView gridChip;
    private boolean torchOn;
    private boolean gridOn;
    private TextView valueView;
    private TextView subtitleView;
    private LinearLayout resultCard;
    private LinearLayout cardRow;
    private Button addButton;
    private Button undoButton;
    private Button preciseButton;
    private ImageView stillView;
    private int stillRotation;
    private int lastPointCount;
    private int lastModeIndex = MeasureEngine.HEIGHT;
    private boolean imperial;
    private Button saveButton;
    private final List<TextView> modeChips = new ArrayList<TextView>();

    private Vibrator vibrator;
    private String torchCameraId;
    private String lastValue = "";
    private String lastMode = "";

    private float aimOffsetX;
    private float aimOffsetY;
    private float aimStartX;
    private float aimStartY;
    private float aimBaseX;
    private float aimBaseY;
    private long aimDownTime;
    private boolean aimDragging;

    private final ArRenderer.Listener rendererListener = new ArRenderer.Listener() {
        @Override
        public void onHud(ArRenderer.HudState state) {
            applyHud(state);
        }

        @Override
        public void onToast(String message) {
            showMessage(message);
        }

        @Override
        public void onSaved(String modeName, String valueText, long timestamp) {
            appendHistory(modeName, valueText, timestamp);
            buzz(30);
            showMessage("Saved \u2014 " + modeName + " " + valueText);
        }

        @Override
        public void onPointAdded() {
            buzzConfirm();
        }

        @Override
        public void onPointRejected() {
            buzzError();
        }

        @Override
        public void onStillCaptured(final Bitmap still) {
            if (stillView == null) {
                return;
            }
            stillView.setImageBitmap(still);
            stillView.setRotation(stillRotation * 90f);
            stillView.animate().cancel();
            stillView.setAlpha(0f);
            stillView.setVisibility(View.VISIBLE);
            stillView.animate().alpha(1f).setDuration(180).start();
        }

        @Override
        public void onCaptureReady(Bitmap bitmap) {
            saveScreenshot(bitmap);
        }
    };

    /* ------------------------------ lifecycle ------------------------------ */

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        renderer = new ArRenderer(rendererListener);
        surfaceView = new GLSurfaceView(this);
        surfaceView.setEGLContextClientVersion(2);
        surfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        surfaceView.setPreserveEGLContextOnPause(true);
        surfaceView.setRenderer(renderer);
        surfaceView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);

        setContentView(buildUi());

        // Everything the app is supposed to remember: correction, mode, units.
        renderer.requestSetScale(prefs().getFloat(PREF_SCALE, 1f));
        int savedMode = prefs().getInt(PREF_MODE, MeasureEngine.HEIGHT);
        if (savedMode < 0 || savedMode >= MeasureEngine.MODE_NAMES.length) {
            savedMode = MeasureEngine.HEIGHT;
        }
        renderer.requestMode(savedMode);
        renderer.requestSetImperial(prefs().getBoolean(PREF_IMPERIAL, false));
        syncModeChips(savedMode);
        lastModeIndex = savedMode;

        if (!prefs().getBoolean(PREF_TIP, false)) {
            prefs().edit().putBoolean(PREF_TIP, true).apply();
            showHelp();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!hasCameraPermission()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST);
            return;
        }
        if (!ensureSession()) {
            return;
        }
        try {
            session.resume();
        } catch (Exception e) {
            showArProblem(e);
            return;
        }
        surfaceView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Order matters: pause the session first, then the surface. Android's own ARCore
        // sample notes this avoids a camera hang on some older devices.
        if (session != null) {
            session.pause();
        }
        surfaceView.onPause();
    }

    @Override
    protected void onDestroy() {
        if (session != null) {
            renderer.setSession(null, 0);
            session.close();
            session = null;
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == CAMERA_PERMISSION_REQUEST && !hasCameraPermission()) {
            new AlertDialog.Builder(this)
                    .setTitle("Camera permission is needed")
                    .setMessage("Measuring uses the camera to see the room. Nothing is recorded or uploaded.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    /** Creates and configures the ARCore session. Returns false if it could not be set up. */
    private boolean ensureSession() {
        if (session != null) {
            return true;
        }
        try {
            ArCoreApk.InstallStatus status = ArCoreApk.getInstance().requestInstall(this, !installRequested);
            if (status == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                installRequested = true;
                return false;
            }

            session = new Session(this);
            Config config = new Config(session);
            config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
            config.setLightEstimationMode(Config.LightEstimationMode.ENVIRONMENTAL_HDR);
            config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
            try {
                if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    config.setDepthMode(Config.DepthMode.AUTOMATIC);
                } else {
                    config.setDepthMode(Config.DepthMode.DISABLED);
                }
            } catch (RuntimeException e) {
                config.setDepthMode(Config.DepthMode.DISABLED);
            }
            // Auto focus keeps the feed sharp; the readout is smoothed so hunting is not visible.
            config.setFocusMode(Config.FocusMode.AUTO);

            if (!session.isSupported(config)) {
                // Stay usable on a device that cannot take the fancy settings.
                config.setDepthMode(Config.DepthMode.DISABLED);
                config.setFocusMode(Config.FocusMode.FIXED);
                config.setLightEstimationMode(Config.LightEstimationMode.AMBIENT_INTENSITY);
            }
            session.configure(config);
            selectCameraConfig(session);

            int rotation = getDisplayRotation();
            renderer.setSession(session, rotation);
            return true;
        } catch (Exception e) {
            showArProblem(e);
            return false;
        }
    }

    /**
     * Picks the sharpest camera stream the device offers at 30 fps, plus a second configuration
     * whose flash can be held on as a torch. Camera configuration is a nicety: any failure just
     * leaves ARCore's default in place.
     */
    private void selectCameraConfig(Session newSession) {
        try {
            CameraConfigFilter filter = new CameraConfigFilter(newSession);
            filter.setTargetFps(EnumSet.of(CameraConfig.TargetFps.TARGET_FPS_30));
            filter.setDepthSensorUsage(EnumSet.of(
                    CameraConfig.DepthSensorUsage.REQUIRE_AND_USE,
                    CameraConfig.DepthSensorUsage.DO_NOT_USE));
            List<CameraConfig> configs = newSession.getSupportedCameraConfigs(filter);
            if (configs == null || configs.isEmpty()) {
                return;
            }
            CameraConfig best = null;
            for (CameraConfig option : configs) {
                if (best == null || pixels(option) > pixels(best)) {
                    best = option;
                }
            }
            if (best != null) {
                newSession.setCameraConfig(best);
            }
        } catch (RuntimeException e) {
            // Default camera configuration stays; nothing else to do.
        }
    }

    private static long pixels(CameraConfig config) {
        return (long) config.getImageSize().getWidth() * config.getImageSize().getHeight();
    }

    @SuppressWarnings("deprecation")
    private int getDisplayRotation() {
        if (getWindowManager().getDefaultDisplay() != null) {
            return getWindowManager().getDefaultDisplay().getRotation();
        }
        return 0;
    }

    private void showArProblem(Exception error) {
        if (isFinishing() || arMessageShown) {
            return;
        }
        arMessageShown = true;
        String detail = error.getClass().getSimpleName();
        if (error.getMessage() != null) {
            detail = detail + ": " + error.getMessage();
        }
        new AlertDialog.Builder(this)
                .setTitle("AR did not start")
                .setMessage("ARCore could not open the camera.\n\n" + detail
                        + "\n\n\u2022 Install or update \u201CGoogle Play Services for AR\u201D from the Play Store.\n"
                        + "\u2022 Make sure no other app is using the camera.\n"
                        + "\u2022 Reopen TapeLens and try again.")
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        arMessageShown = false;
                    }
                })
                .show();
    }

    /* -------------------------------- HUD -------------------------------- */

    private int dp(float value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private GradientDrawable pill(int fillColor, int strokeColor, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fillColor);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) {
            drawable.setStroke(dp(1f), strokeColor);
        }
        return drawable;
    }

    /** Touch feedback: Android's own ripple over our flat pill, with a mask-free fallback. */
    private Drawable rippled(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x44EAF6FF), content, null);
    }

    private GradientDrawable circle(int fillColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(fillColor);
        return drawable;
    }

    private TextView chip(String text, boolean selected) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13f);
        view.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(8), dp(14), dp(8));
        styleChip(view, selected);
        return view;
    }

    /** Cyan fill = on/selected, outlined = off. One place, so every chip agrees. */
    private void styleChip(TextView view, boolean selected) {
        view.setTextColor(Color.parseColor(selected ? "#04121a" : "#a9bed2"));
        view.setBackground(rippled(selected
                ? pill(Color.parseColor("#4ce0ff"), 0, 20f)
                : pill(Color.parseColor("#123248"), Color.parseColor("#2a5b74"), 20f)));
    }

    private LinearLayout.LayoutParams chipParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(6);
        return params;
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor(BG));
        root.addView(surfaceView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        reticle = new ReticleView(this);
        FrameLayout.LayoutParams reticleParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(reticle, reticleParams);

        // Three gestures on the empty screen:
        //   tap            -> measure exactly there (tap one spot, tap another)
        //   drag           -> nudge the ring, for the plus button path
        //   long press     -> put the ring back in the middle
        reticle.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        aimStartX = event.getX();
                        aimStartY = event.getY();
                        aimBaseX = aimOffsetX;
                        aimBaseY = aimOffsetY;
                        aimDownTime = SystemClock.uptimeMillis();
                        aimDragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float travelled = Math.abs(event.getX() - aimStartX)
                                + Math.abs(event.getY() - aimStartY);
                        if (!aimDragging && travelled > dp(10f)) {
                            aimDragging = true;
                        }
                        if (aimDragging) {
                            lastDragAt = SystemClock.uptimeMillis();
                            float limit = dp(AIM_LIMIT_DP);
                            float dx = aimBaseX + (event.getX() - aimStartX);
                            float dy = aimBaseY + (event.getY() - aimStartY);
                            setAim(Math.max(-limit, Math.min(limit, dx)),
                                    Math.max(-limit, Math.min(limit, dy)));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        if (aimDragging) {
                            lastDragAt = SystemClock.uptimeMillis();
                            return true;
                        }
                        // A tap that follows a drag is usually the finger settling, not an
                        // intention to measure — ignore it briefly instead of dropping a point.
                        if (SystemClock.uptimeMillis() - lastDragAt < 260L) {
                            return true;
                        }
                        long held = SystemClock.uptimeMillis() - aimDownTime;
                        if (held >= 450L) {
                            setAim(0f, 0f);
                            showMessage("Aim re-centred.");
                        } else {
                            renderer.requestAddAt(aimStartX, aimStartY);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return true;
                }
            }
        });

        // ---- top stack: tools on one row, modes on the next (mode names are long)
        LinearLayout topStack = new LinearLayout(this);
        topStack.setOrientation(LinearLayout.VERTICAL);
        topStack.setPadding(dp(10), dp(10), dp(10), 0);

        HorizontalScrollView toolScroller = new HorizontalScrollView(this);
        toolScroller.setHorizontalScrollBarEnabled(false);
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        unitsChip = chip("cm", false);
        unitsChip.setContentDescription("Switch between metric and imperial");
        unitsChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                imperial = !imperial;
                prefs().edit().putBoolean(PREF_IMPERIAL, imperial).apply();
                renderer.requestToggleUnits();
            }
        });
        topBar.addView(unitsChip);

        torchChip = chip("Torch", false);
        torchChip.setContentDescription("Turn the camera light on or off");
        torchChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleTorch(!torchOn);
            }
        });
        topBar.addView(torchChip, chipParams());

        gridChip = chip("Grid", false);
        gridChip.setContentDescription("Show or hide the 3 by 3 grid");
        gridChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                gridOn = !gridOn;
                reticle.setGrid(gridOn);
                styleChip(gridChip, gridOn);
            }
        });
        topBar.addView(gridChip, chipParams());

        keptChip = chip("kept", false);
        keptChip.setContentDescription("Measurements kept on screen. Tap to clear them.");
        keptChip.setVisibility(View.GONE);
        keptChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderer.requestClearGhosts();
                showMessage("Kept measurements cleared.");
            }
        });
        topBar.addView(keptChip, chipParams());

        TextView historyChip = chip("\u2261", false);
        historyChip.setContentDescription("Saved measurements");
        historyChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHistory();
            }
        });
        topBar.addView(historyChip, chipParams());

        TextView calibrateChip = chip("\u2699", false);
        calibrateChip.setContentDescription("Calibrate the measurements");
        calibrateChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showOptions();
            }
        });
        topBar.addView(calibrateChip, chipParams());

        toolScroller.addView(topBar);
        topStack.addView(toolScroller, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        modeScroller = new HorizontalScrollView(this);
        modeScroller.setHorizontalScrollBarEnabled(false);
        HorizontalScrollView scroller = modeScroller;
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < MeasureEngine.MODE_NAMES.length; i++) {
            final int index = i;
            TextView view = chip(MeasureEngine.MODE_NAMES[i], i == MeasureEngine.HEIGHT);
            view.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (index != lastModeIndex && lastPointCount > 0) {
                        confirmModeChange(index);
                    } else {
                        switchMode(index);
                    }
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.leftMargin = dp(6);
            modeRow.addView(view, params);
            modeChips.add(view);
        }
        scroller.addView(modeRow);
        LinearLayout.LayoutParams scrollerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollerParams.topMargin = dp(8);
        topStack.addView(scroller, scrollerParams);

        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topParams.gravity = Gravity.TOP;
        root.addView(topStack, topParams);

        // ---- status pill
        statusView = new TextView(this);
        statusView.setTextSize(13f);
        statusView.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        statusView.setTextColor(Color.parseColor("#d6e7f4"));
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(16), dp(10), dp(16), dp(10));
        statusView.setBackground(pill(Color.argb(200, 8, 14, 22), Color.argb(90, 120, 170, 210), 24f));
        statusView.setText("Starting camera\u2026");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        statusParams.topMargin = dp(108);
        root.addView(statusView, statusParams);

        // ---- bottom stack: result card + buttons
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(16), 0, dp(16), dp(28));

        resultCard = new LinearLayout(this);
        resultCard.setOrientation(LinearLayout.VERTICAL);
        resultCard.setGravity(Gravity.CENTER_HORIZONTAL);
        resultCard.setPadding(dp(20), dp(14), dp(20), dp(14));
        resultCard.setBackground(pill(Color.argb(215, 8, 14, 22), Color.argb(150, 76, 224, 255), 22f));
        resultCard.setVisibility(View.GONE);

        valueView = new TextView(this);
        valueView.setTextSize(34f);
        valueView.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        valueView.setTextColor(Color.parseColor(INK));
        valueView.setGravity(Gravity.CENTER);
        resultCard.addView(valueView);

        subtitleView = new TextView(this);
        subtitleView.setTextSize(12f);
        subtitleView.setTextColor(Color.parseColor(DIM));
        subtitleView.setGravity(Gravity.CENTER);
        resultCard.addView(subtitleView);

        resultCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyResult();
            }
        });

        saveButton = new Button(this);
        saveButton.setText("Save");
        saveButton.setTextSize(14f);
        saveButton.setAllCaps(false);
        saveButton.setContentDescription("Save this measurement");
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderer.requestSave();
            }
        });

        Button photoButton = new Button(this);
        photoButton.setText("Photo");
        photoButton.setTextSize(14f);
        photoButton.setAllCaps(false);
        photoButton.setContentDescription("Save a photo of this view");
        photoButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderer.requestCapture();
            }
        });

        cardRow = new LinearLayout(this);
        cardRow.setOrientation(LinearLayout.HORIZONTAL);
        cardRow.setGravity(Gravity.CENTER);
        cardRow.addView(saveButton);
        LinearLayout.LayoutParams photoParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        photoParams.leftMargin = dp(8);
        cardRow.addView(photoButton, photoParams);

        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveParams.topMargin = dp(8);
        resultCard.addView(cardRow, saveParams);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(18);
        bottom.addView(resultCard, cardParams);

        messageView = new TextView(this);
        messageView.setTextSize(13f);
        messageView.setTextColor(Color.parseColor("#dceaf6"));
        messageView.setGravity(Gravity.CENTER);
        messageView.setPadding(dp(16), dp(9), dp(16), dp(9));
        messageView.setBackground(pill(Color.argb(225, 9, 18, 28), Color.argb(110, 140, 200, 240), 20f));
        messageView.setVisibility(View.GONE);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        messageParams.bottomMargin = dp(10);
        bottom.addView(messageView, messageParams);

        LinearLayout buttonRow = new LinearLayout(this);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonRow.setGravity(Gravity.CENTER_VERTICAL);
        buttonRow.setPadding(0, 0, 0, 0);

        undoButton = roundButton("\u21B6", Color.parseColor("#0a121b"));
        undoButton.setContentDescription("Undo last point");
        undoButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderer.requestUndo();
            }
        });
        buttonRow.addView(undoButton, new LinearLayout.LayoutParams(dp(58), dp(58)));

        addButton = new Button(this);
        addButton.setText("\uFF0B");
        addButton.setContentDescription("Place a point at the ring. Hold to settle.");
        addButton.setTextSize(30f);
        addButton.setTextColor(Color.parseColor("#04121a"));
        addButton.setBackground(rippled(circle(Color.parseColor("#4ce0ff"))));
        addButton.setPadding(0, 0, 0, dp(4));
        // Hold to settle: samples gathered while the finger is down are reduced to a median,
        // so hand tremor and ARCore jitter cancel instead of landing in the measurement.
        addButton.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.animate().alpha(0.7f).setDuration(80).start();
                        buzzTick();
                        renderer.beginGather();
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.animate().alpha(addButtonAlpha).setDuration(90).start();
                        renderer.endGather();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().alpha(addButtonAlpha).setDuration(90).start();
                        return true;
                    default:
                        return true;
                }
            }
        });
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(dp(84), dp(84));
        addParams.leftMargin = dp(24);
        addParams.rightMargin = dp(24);
        buttonRow.addView(addButton, addParams);

        preciseButton = roundButton("\u2316", Color.parseColor("#11202c"));
        preciseButton.setTextColor(Color.parseColor("#7fe3ff"));
        preciseButton.setContentDescription(
                "Precise point: aim, press, step sideways, press again. Long press cancels.");
        preciseButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                buzzTick();
                renderer.requestParallax();
            }
        });
        preciseButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                renderer.requestCancelParallax();
                return true;
            }
        });
        LinearLayout.LayoutParams preciseParams = new LinearLayout.LayoutParams(dp(58), dp(58));
        preciseParams.rightMargin = dp(14);
        buttonRow.addView(preciseButton, preciseParams);

        Button clearButton = roundButton("\u2715", Color.parseColor("#0a121b"));
        clearButton.setContentDescription("Clear this measurement. Long press also clears kept ones.");
        clearButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderer.requestClear();
            }
        });
        clearButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                renderer.requestClearGhosts();
                renderer.requestClear();
                showMessage("Cleared, including kept measurements.");
                return true;
            }
        });
        buttonRow.addView(clearButton, new LinearLayout.LayoutParams(dp(58), dp(58)));

        bottom.addView(buttonRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bottomParams.gravity = Gravity.BOTTOM;
        root.addView(bottom, bottomParams);

        stillView = new ImageView(this);
        GradientDrawable stillBackground = new GradientDrawable();
        stillBackground.setColor(Color.parseColor("#0a121b"));
        stillBackground.setCornerRadius(dp(10));
        stillBackground.setStroke(dp(1), Color.parseColor("#2b4256"));
        stillView.setBackground(stillBackground);
        stillView.setClipToOutline(true);
        stillView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        stillView.setVisibility(View.GONE);
        stillView.setAlpha(0f);
        stillView.setContentDescription("Frozen view of the spot under the ring");
        FrameLayout.LayoutParams stillParams =
                new FrameLayout.LayoutParams(dp(76), dp(76));
        stillParams.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        stillParams.leftMargin = dp(10);
        root.addView(stillView, stillParams);

        stillRotation = getWindowManager().getDefaultDisplay().getRotation();

        return root;
    }

    private Button roundButton(String label, int color) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(20f);
        button.setTextColor(Color.parseColor("#cfe3f2"));
        button.setBackground(rippled(circle(color)));
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void syncModeChips(int selected) {
        for (int i = 0; i < modeChips.size(); i++) {
            styleChip(modeChips.get(i), i == selected);
        }

    }

    /**
     * Two lines: what to do, and what the ring is actually looking at. That second line is the
     * answer to "why is this number wrong?" — it names the surface and the range.
     */
    private void setStatus(String hint, String surface) {
        if (surface == null || surface.length() == 0) {
            statusView.setText(hint);
            return;
        }
        String full = hint + "\n" + surface;
        SpannableString text = new SpannableString(full);
        int start = hint.length() + 1;
        text.setSpan(new RelativeSizeSpan(0.86f), start, full.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(Color.parseColor("#9fb6c9")), start, full.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        statusView.setText(text);
    }

    private void applyHud(ArRenderer.HudState state) {
        setStatus(state.tracking ? state.hint : "Move the phone slowly to find the floor",
                state.surface);
        reticle.setState(state.hitState);
        unitsChip.setText(state.imperial ? "ft/in" : "cm");

        lastPointCount = state.pointCount;
        lastModeIndex = state.modeIndex;
        imperial = state.imperial;

        if (state.ghostCount > 0) {
            keptChip.setText("kept " + state.ghostCount);
            keptChip.setVisibility(View.VISIBLE);
        } else {
            keptChip.setVisibility(View.GONE);
        }

        boolean complete = state.complete && state.value.length() > 0;
        boolean previewing = !complete && state.preview.length() > 0;
        long now = SystemClock.uptimeMillis();
        if (previewing) {
            lastPreviewAt = now;
        }
        // A single lost frame must not make the card blink: hold the last preview for a beat.
        if (!complete && !previewing && resultCard.getVisibility() == View.VISIBLE
                && now - lastPreviewAt < 320L) {
            previewing = true;
        }

        if (complete) {
            valueView.setText("\u2248 " + state.value);
            animateValueAlpha(1f);
            subtitleView.setText(state.subtitle);
            cardRow.setVisibility(View.VISIBLE);
            showCard(true);
            lastValue = state.value;
            lastMode = state.modeName;
        } else if (previewing) {
            if (state.preview.length() > 0) {
                valueView.setText("\u2248 " + state.preview);
                subtitleView.setText(state.modeName + " \u00B7 live, place the point to keep it");
            }
            animateValueAlpha(0.55f);
            cardRow.setVisibility(View.GONE);
            showCard(true);
            lastValue = "";
        } else {
            showCard(false);
            lastValue = "";
        }

        // Level mode needs no points, and a full mode cannot take another one: say it with the
        // button instead of letting the tap be refused after the fact.
        boolean level = state.modeIndex == MeasureEngine.LEVEL;
        boolean full = state.pointCount >= state.pointsAllowed;
        addButton.setVisibility(level ? View.INVISIBLE : View.VISIBLE);
        undoButton.setVisibility(level ? View.INVISIBLE : View.VISIBLE);
        addButtonAlpha = (!level && !full) ? 1f : 0.45f;
        if (Math.abs(addButton.getAlpha() - addButtonAlpha) > 0.02f) {
            addButton.animate().alpha(addButtonAlpha).setDuration(140).start();
        }

        // The precise-point button glows while it is waiting for the second aim, because that
        // button is the whole instruction at that moment.
        preciseButton.setVisibility(level || full ? View.INVISIBLE : View.VISIBLE);
        preciseButton.setTextColor(state.parallaxArmed
                ? Color.parseColor("#ffc46b")
                : Color.parseColor("#7fe3ff"));
        float preciseAlpha = state.parallaxArmed ? 1f : 0.85f;
        if (Math.abs(preciseButton.getAlpha() - preciseAlpha) > 0.02f) {
            preciseButton.animate().alpha(preciseAlpha).setDuration(140).start();
        }
        if (!state.parallaxArmed && stillView != null
                && stillView.getVisibility() == View.VISIBLE
                && stillView.getAlpha() > 0.05f) {
            stillView.animate().cancel();
            stillView.animate().alpha(0f).setDuration(220).start();
        }
    }

    /** Fade + slide the result card instead of snapping it in and out. */
    private void showCard(boolean visible) {
        if (visible) {
            if (resultCard.getVisibility() != View.VISIBLE) {
                resultCard.setVisibility(View.VISIBLE);
                resultCard.setAlpha(0f);
                resultCard.setTranslationY(dp(10));
                resultCard.animate().alpha(1f).translationY(0f).setDuration(150).start();
            }
        } else if (resultCard.getVisibility() == View.VISIBLE) {
            resultCard.animate().alpha(0f).translationY(dp(8)).setDuration(120)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            resultCard.setVisibility(View.GONE);
                        }
                    }).start();
        }
    }

    private void animateValueAlpha(float target) {
        if (Math.abs(valueView.getAlpha() - target) > 0.02f) {
            valueView.animate().alpha(target).setDuration(140).start();
        }
    }

    private void switchMode(int index) {
        // Re-tapping the mode you are already in should not wipe the points you placed.
        if (index == lastModeIndex) {
            return;
        }
        prefs().edit().putInt(PREF_MODE, index).apply();
        renderer.requestMode(index);
        syncModeChips(index);
        lastModeIndex = index;
        if (modeScroller != null && index < modeChips.size()) {
            View chipView = modeChips.get(index);
            modeScroller.smoothScrollTo(Math.max(0, chipView.getLeft() - dp(20)), 0);
        }
    }

    /** Switching mode throws the placed points away — never do that silently. */
    private void confirmModeChange(final int index) {
        new AlertDialog.Builder(this)
                .setTitle("Switch to " + MeasureEngine.MODE_NAMES[index] + "?")
                .setMessage("The points you have already placed will be discarded.")
                .setPositiveButton("Switch", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        switchMode(index);
                    }
                })
                .setNegativeButton("Keep measuring", null)
                .show();
    }

    /* ------------------------- aim, feel, calibration ------------------------- */

    private void setAim(float dx, float dy) {
        aimOffsetX = dx;
        aimOffsetY = dy;
        reticle.setOffset(dx, dy);
        renderer.setAimOffset(Math.round(dx), Math.round(dy));
    }

    /**
     * ARCore 1.41 exposes no flash control of its own, so the LED is driven through Android's
     * camera service instead. Plenty of phones refuse that while ARCore holds the camera open
     * (CAMERA_IN_USE) — in that case say so plainly rather than leaving a dead button.
     */
    private void toggleTorch(boolean on) {
        if (torchCameraId == null) {
            torchCameraId = findTorchCamera();
        }
        if (torchCameraId == null) {
            showMessage("This phone has no back flash to drive.");
            return;
        }
        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.setTorchMode(torchCameraId, on);
            torchOn = on;
            styleChip(torchChip, torchOn);
        } catch (Exception e) {
            torchOn = false;
            styleChip(torchChip, false);
            String reason = e.getClass().getSimpleName();
            showMessage(on ? "The LED stays off while ARCore holds the camera (" + reason + ")."
                            : "Could not switch the LED off (" + reason + ").");
        }
    }

    /** The back camera that actually has a flash unit. */
    private String findTorchCamera() {
        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return null;
        }
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
                Boolean flash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (flash != null && flash.booleanValue()
                        && facing != null && facing.intValue() == CameraCharacteristics.LENS_FACING_BACK) {
                    return id;
                }
            }
        } catch (Exception ignored) {
            // Any camera-service complaint just means "no torch here".
        }
        return null;
    }

    private void buzz(int millis) {
        vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** Barely-there tick: a control was pressed. */
    private void buzzTick() {
        vibrate(VibrationEffect.createOneShot(8, 60));
    }

    /** A point really landed. */
    private void buzzConfirm() {
        vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** Two quick pulses: that did not work. */
    private void buzzError() {
        vibrate(VibrationEffect.createWaveform(new long[]{0L, 24L, 62L, 24L}, -1));
    }

    private void vibrate(VibrationEffect effect) {
        if (vibrator == null) {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        }
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        try {
            vibrator.vibrate(effect);
        } catch (RuntimeException ignored) {
            // Vibration can be blocked by the system; it is only a nicety.
        }
    }

    /**
     * Messages live in the layout, above the buttons, and fade in and out. A Toast at the bottom
     * of the screen covers the very buttons the message is usually talking about.
     */
    private void showMessage(String text) {
        if (messageView == null || text == null || text.length() == 0) {
            return;
        }
        messageView.removeCallbacks(hideMessage);
        messageView.setText(text);
        if (messageView.getVisibility() != View.VISIBLE) {
            messageView.setVisibility(View.VISIBLE);
            messageView.setAlpha(0f);
            messageView.setTranslationY(dp(10));
        }
        messageView.animate().alpha(1f).translationY(0f).setDuration(150).start();
        messageView.postDelayed(hideMessage, 2600);
    }

    private final Runnable hideMessage = new Runnable() {
        @Override
        public void run() {
            if (messageView == null) {
                return;
            }
            messageView.animate().alpha(0f).translationY(dp(6)).setDuration(200)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            messageView.setVisibility(View.GONE);
                        }
                    }).start();
        }
    };

    /** The gear is a small hub rather than a direct jump into calibration. */
    private void showOptions() {
        new AlertDialog.Builder(this)
                .setTitle("TapeLens")
                .setItems(new String[]{"Calibrate", "How to use", "What the ring means"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    showCalibration();
                                } else if (which == 1) {
                                    showHelp();
                                } else {
                                    showLegend();
                                }
                            }
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("How to use")
                .setMessage("1 \u00B7 Tap the surface \u2014 a point lands exactly there. Tap a second spot and"
                        + " the length appears.\n\n"
                        + "2 \u00B7 A bottle top, a box lid, a door frame \u2014 there is nothing up there for"
                        + " the camera to hit, so that point is placed at the distance of the point before it."
                        + " Tap the base first, then the top, and the height comes out right.\n\n"
                        + "3 \u00B7 Or hold \uFF0B under the ring: the last second of hits is averaged, which"
                        + " beats a fingertip for accuracy.\n\n"
                        + "4 \u00B7 Drag the screen to fine-tune the ring, long press to re-centre it.\n\n"
                        + "5 \u00B7 Save keeps the reading and leaves a faint copy on screen, so the next thing"
                        + " can be measured without clearing.\n\n"
                        + "\u2316 is for the awkward ones \u2014 a bottle top, a bucket rim, anything with no"
                        + " surface to hit. Aim, press, step 30 cm to the side keeping the same spot under the"
                        + " ring, then press again. Two views from two places make a triangle, and the camera"
                        + " already knows how far you moved, so this is the most accurate point this app can"
                        + " place. A small frozen still sits on the left while you move, so you can find the"
                        + " spot again. Long press \u2316 to cancel.")
                .setPositiveButton("Got it", null)
                .show();
    }

    private void showLegend() {
        new AlertDialog.Builder(this)
                .setTitle("What the ring means")
                .setMessage("Green, full ring \u2014 a tracked flat surface in good range. Trust it.\n\n"
                        + "Pale blue, thin ring \u2014 the hit came from depth or the camera, or it is past"
                        + " 5 m. Expect a few centimetres.\n\n"
                        + "Amber \u2014 a wall, where this mode needs the floor first.\n\n"
                        + "Faint white \u2014 nothing to measure there.\n\n"
                        + "The small line under the hint names what the ring is on and how far away it is.")
                .setPositiveButton("Close", null)
                .show();
    }

    private void copyResult() {
        if (lastValue.length() == 0) {
            return;
        }
        String text = lastMode + " \u2248 " + lastValue;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("TapeLens", text));
        buzz(12);
        showMessage("Copied: " + text);
    }

    private void showCalibration() {
        final float current = prefs().getFloat(PREF_SCALE, 1f);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(2));

        TextView info = new TextView(this);
        info.setTextSize(14f);
        info.setText("Measure something whose length you already know, then type both numbers in cm."
                + " Every reading is corrected by that ratio.\n\nCurrent correction: "
                + String.format(Locale.US, "%.4f", current) + "\u00D7");
        box.addView(info);

        final EditText measured = numberField("Measured on screen (cm)");
        final EditText actual = numberField("Real length (cm)");
        box.addView(measured);
        box.addView(actual);

        new AlertDialog.Builder(this)
                .setTitle("Calibrate")
                .setView(box)
                .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        applyCalibration(measured.getText().toString(), actual.getText().toString());
                    }
                })
                .setNeutralButton("Reset", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        prefs().edit().putFloat(PREF_SCALE, 1f).apply();
                        renderer.requestSetScale(1f);
                        showMessage("Correction cleared.");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText numberField(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setTextSize(15f);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return field;
    }

    private void applyCalibration(String measuredText, String actualText) {
        float measured = parseNumber(measuredText);
        float actual = parseNumber(actualText);
        if (measured <= 0f || actual <= 0f) {
            showMessage("Both numbers are needed, in cm.");
            return;
        }
        float factor = actual / measured;
        if (factor < 0.9f || factor > 1.1f) {
            showMessage("That is over a 10% correction \u2014 check both numbers.");
            return;
        }
        prefs().edit().putFloat(PREF_SCALE, factor).apply();
        renderer.requestSetScale(factor);
        showMessage(String.format(Locale.US, "Correction %.4f\u00D7 applied.", factor));
    }

    private float parseNumber(String text) {
        if (text == null) {
            return 0f;
        }
        try {
            return Float.parseFloat(text.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return 0f;
        }
    }

    /* ------------------------------ photos ------------------------------ */

    private void saveScreenshot(Bitmap bitmap) {
        String name = "TapeLens_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TapeLens");
                Uri uri = getContentResolver().insert(
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                if (uri == null) {
                    throw new IllegalStateException("no media row");
                }
                OutputStream out = getContentResolver().openOutputStream(uri);
                if (out == null) {
                    throw new IllegalStateException("no stream");
                }
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                showMessage("Saved to Pictures/TapeLens");
            } else {
                // Android 8-9: no MediaStore volume access without a storage permission, so keep
                // the file in the app's own Pictures folder and say where it is.
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "TapeLens");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("no folder");
                }
                File file = new File(dir, name);
                FileOutputStream out = new FileOutputStream(file);
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                showMessage("Saved to " + file.getAbsolutePath());
            }
        } catch (Exception e) {
            showMessage("Could not save the photo (" + e.getClass().getSimpleName() + ").");
        } finally {
            bitmap.recycle();
        }
    }

    /* ------------------------------ history ------------------------------ */

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void appendHistory(String modeName, String valueText, long timestamp) {
        String stamp = new SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(new Date(timestamp));
        String line = modeName + "|" + valueText + "|" + stamp;
        String existing = prefs().getString(PREF_HISTORY, "");
        StringBuilder builder = new StringBuilder(line);
        if (existing != null && existing.length() > 0) {
            String[] rows = existing.split("\n");
            for (int i = 0; i < rows.length && i < 49; i++) {
                builder.append('\n').append(rows[i]);
            }
        }
        prefs().edit().putString(PREF_HISTORY, builder.toString()).apply();
    }

    /** Deleting one line rather than the whole list — the reason people stop using history. */
    private void confirmDeleteRow(final int index) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this measurement?")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        deleteRow(index);
                    }
                })
                .setNegativeButton("Keep", null)
                .show();
    }

    private void deleteRow(int index) {
        String existing = prefs().getString(PREF_HISTORY, "");
        if (existing == null || existing.length() == 0) {
            return;
        }
        String[] rows = existing.split("\n");
        StringBuilder rebuilt = new StringBuilder();
        for (int i = 0; i < rows.length; i++) {
            if (i == index) {
                continue;
            }
            if (rebuilt.length() > 0) {
                rebuilt.append('\n');
            }
            rebuilt.append(rows[i]);
        }
        prefs().edit().putString(PREF_HISTORY, rebuilt.toString()).apply();
        showMessage("Deleted.");
    }

    private void shareHistory(String[] rows) {
        StringBuilder text = new StringBuilder("TapeLens measurements\n");
        for (String row : rows) {
            String[] parts = row.split("\\|");
            if (parts.length >= 3) {
                text.append("\u2022 ").append(parts[0]).append("  ").append(parts[1])
                        .append("   (").append(parts[2]).append(")\n");
            } else if (row.length() > 0) {
                text.append("\u2022 ").append(row).append('\n');
            }
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "TapeLens measurements");
        send.putExtra(Intent.EXTRA_TEXT, text.toString());
        startActivity(Intent.createChooser(send, "Share measurements"));
    }

    private void showHistory() {
        String existing = prefs().getString(PREF_HISTORY, "");
        if (existing == null || existing.length() == 0) {
            showMessage("Nothing saved yet.");
            return;
        }
        final String[] rows = existing.split("\n");
        String[] display = new String[rows.length];
        for (int i = 0; i < rows.length; i++) {
            String[] parts = rows[i].split("\\|");
            display[i] = parts.length >= 3
                    ? parts[0] + "  \u2248 " + parts[1] + "   (" + parts[2] + ")"
                    : rows[i];
        }
        final String[] shareRows = rows;
        new AlertDialog.Builder(this)
                .setTitle("Saved on this phone")
                .setItems(display, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        confirmDeleteRow(which);
                    }
                })
                .setNeutralButton("Share", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        shareHistory(shareRows);
                    }
                })
                .setNegativeButton("Clear all", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        prefs().edit().remove(PREF_HISTORY).apply();
                        showMessage("History cleared.");
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }
}
