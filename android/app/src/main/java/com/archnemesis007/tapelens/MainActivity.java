package com.archnemesis007.tapelens;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * TapeLens — launcher for a personal AR measuring tool.
 *
 * The measuring itself is a WebXR page bundled in assets/index.html (built by
 * tools/build-single.mjs). This activity serves it on loopback and opens it in Chrome,
 * because Chrome is the only Android browser that can start a WebXR AR session.
 */
public class MainActivity extends Activity {

    private static final String BG = "#070b12";
    private static final String INK = "#eaf6ff";
    private static final String ACCENT = "#4ce0ff";
    private static final String MINT = "#7cffb2";
    private static final String BODY = "#cfe0ee";
    private static final String DIM = "#93a8bd";

    private LocalServer server;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        startServer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (server == null || !server.isRunning()) {
            startServer();
        } else {
            refreshStatus();
        }
    }

    @Override
    protected void onDestroy() {
        if (server != null) {
            server.stop();
        }
        super.onDestroy();
    }

    private void startServer() {
        LocalServer local = new LocalServer(this);
        if (!local.start()) {
            status.setText("Could not open a local port.");
            toast("No free local port — close other apps and reopen TapeLens.");
            return;
        }
        server = local;
        refreshStatus();
    }

    private void refreshStatus() {
        boolean running = server != null && server.isRunning();
        status.setText(running
                ? "Ready · serving privately on this phone"
                : "Server not running");
    }

    private void openMeasuringScreen() {
        if (server == null || !server.isRunning()) {
            toast("Server not running — reopen TapeLens.");
            return;
        }
        Uri uri = Uri.parse(server.url());

        // Prefer Chrome: the only Android browser that can start a WebXR AR session.
        try {
            Intent chrome = new Intent(Intent.ACTION_VIEW, uri);
            chrome.setPackage("com.android.chrome");
            startActivity(chrome);
            return;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // fall through to any browser
        }

        try {
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_VIEW, uri), "Open measuring screen"));
        } catch (ActivityNotFoundException e) {
            toast("No browser found — install Chrome to measure.");
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private TextView text(String label, float size, String color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(Color.parseColor(color));
        if (bold) {
            view.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        }
        view.setLineSpacing(dp(3), 1f);
        return view;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor(BG));
        root.setPadding(dp(26), dp(56), dp(26), dp(40));

        root.addView(text("TapeLens", 32f, INK, true));

        TextView eyebrow = text("HEIGHT & DISTANCE", 12f, ACCENT, true);
        eyebrow.setPadding(0, dp(8), 0, dp(22));
        root.addView(eyebrow);

        root.addView(text(
                "Point the ring at the floor, then at the top of the head. That is the height, "
                        + "in centimetres, measured by ARCore on this phone.",
                15f, BODY, false));

        Button start = new Button(this);
        start.setText("Start measuring");
        start.setTextSize(17f);
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        startParams.topMargin = dp(26);
        start.setLayoutParams(startParams);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMeasuringScreen();
            }
        });
        root.addView(start);

        status = text("Starting…", 12f, MINT, false);
        status.setPadding(0, dp(16), 0, 0);
        root.addView(status);

        TextView steps = text(
                "HOW TO MEASURE\n\n"
                        + "1. Stand 2–3 m back with the whole person in frame and sweep the phone "
                        + "slowly for a second so the floor gets found.\n"
                        + "2. Put the ring on the floor between their feet and tap ＋.\n"
                        + "3. Aim at the top of the head and tap ＋ again.\n\n"
                        + "The ring turns green on a real surface and amber if you are aimed at a "
                        + "wall. Expect ±1–3 cm; hair and shoes cost a centimetre or two. An A4 "
                        + "sheet is 21.0 × 29.7 cm if you ever want to check it.",
                13.5f, DIM, false);
        steps.setPadding(0, dp(30), 0, 0);
        root.addView(steps);

        TextView footer = text(
                "Measuring runs in Chrome because it is the only Android browser that can start "
                        + "an AR session. The measuring screen is bundled inside the app and served "
                        + "on this phone only — no internet, no account, nothing uploaded. If Chrome "
                        + "says AR is unavailable, install or update \"Google Play Services for AR\".",
                12.5f, "#6f8499", false);
        footer.setPadding(0, dp(28), 0, 0);
        root.addView(footer);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor(BG));
        scroll.setFillViewport(true);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }
}
