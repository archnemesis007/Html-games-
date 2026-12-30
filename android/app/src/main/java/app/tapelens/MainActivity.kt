package app.tapelens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * TapeLens — the launcher screen of a personal AR measuring tool.
 *
 * The measuring itself is a WebXR page bundled in assets/ (built by
 * tools/build-single.mjs). This activity serves it on loopback and opens it in
 * Chrome, because Chrome is the only Android browser with WebXR AR.
 */
class MainActivity : Activity() {

    private var server: LocalServer? = null
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        startServer()
    }

    override fun onResume() {
        super.onResume()
        if (server?.isRunning != true) startServer() else refreshStatus()
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }

    private fun startServer() {
        val local = LocalServer(applicationContext)
        val url = local.start()
        if (url == null) {
            status.text = "Could not open a local port."
            toast("No free local port — close other apps and reopen TapeLens.")
            return
        }
        server = local
        refreshStatus()
    }

    private fun refreshStatus() {
        val running = server?.isRunning == true
        status.text = if (running) {
            "Ready · serving privately on this phone"
        } else {
            "Server not running"
        }
    }

    private fun openMeasuringScreen() {
        val url = server?.url
        if (url == null) {
            toast("Server not running — reopen TapeLens.")
            return
        }

        // Prefer Chrome: it is the only Android browser that can start a WebXR AR session.
        val chrome = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.android.chrome")
        try {
            startActivity(chrome)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }

        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Open measuring screen"))
        } catch (_: ActivityNotFoundException) {
            toast("No browser found — install Chrome to measure.")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun text(label: String, size: Float, color: String, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = label
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
        }

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070b12"))
            setPadding(dp(26), dp(56), dp(26), dp(40))
        }

        root.addView(text("TapeLens", 32f, "#eaf6ff", bold = true))
        root.addView(
            text("HEIGHT & DISTANCE", 12f, "#4ce0ff").apply {
                setPadding(0, dp(8), 0, dp(22))
            },
        )

        root.addView(
            text(
                "Point the ring at the floor, then at the top of the head. That is the height, " +
                    "in centimetres, measured by ARCore on this phone.",
                15f,
                "#cfe0ee",
            ),
        )

        root.addView(
            Button(this).apply {
                text = "Start measuring"
                textSize = 17f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(60),
                ).apply { topMargin = dp(26) }
                setOnClickListener { openMeasuringScreen() }
            },
        )

        status = text("Starting…", 12f, "#7cffb2").apply {
            setPadding(0, dp(16), 0, 0)
        }
        root.addView(status)

        root.addView(
            text(
                "HOW TO MEASURE\n\n" +
                    "1. Stand 2–3 m back with the whole person in frame and sweep the phone " +
                    "slowly for a second so the floor gets found.\n" +
                    "2. Put the ring on the floor between their feet and tap ＋.\n" +
                    "3. Aim at the top of the head and tap ＋ again.\n\n" +
                    "The ring turns green on a real surface and amber if you are aimed at a wall. " +
                    "Expect ±1–3 cm; hair and shoes cost a centimetre or two. An A4 sheet is " +
                    "21.0 × 29.7 cm if you ever want to check it.",
                13.5f,
                "#93a8bd",
            ).apply { setPadding(0, dp(30), 0, 0) },
        )

        root.addView(
            text(
                "Measuring runs in Chrome because that is the only Android browser that can " +
                    "start an AR session. The screen is bundled in the app and served on this " +
                    "phone only — no internet, no account, nothing uploaded. If Chrome says AR " +
                    "is unavailable, install or update \"Google Play Services for AR\".",
                12.5f,
                "#6f8499",
            ).apply { setPadding(0, dp(28), 0, 0) },
        )

        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#070b12"))
            isFillViewport = true
            addView(root)
        }
    }
}
