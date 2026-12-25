package com.archnemesis007.htmlgames;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.io.File;

/**
 * Single-activity shell: fullscreen WebView loading the lobby from assets.
 * Android back follows WebView history, which tracks the lobby's #hash
 * navigation — back from a game returns to the lobby, back again exits.
 *
 * Storage hygiene: everything the app needs is bundled in assets, so the
 * WebView's on-disk caches (GPU/shader cache, JS code cache, resource
 * cache) are pure waste — they grow with every canvas-heavy session and
 * show up as "User data" in Settings. We wipe them on launch and keep the
 * resource cache disabled, so user data stays at a few KB (localStorage
 * scores/mutes only).
 */
public class MainActivity extends Activity {

    private static final String START_URL = "file:///android_asset/index.html";

    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        clearWebViewCaches(); // before the first WebView exists in this process

        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0F14); // no white flash before load
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);                 // localStorage for scores/mutes
        s.setAllowFileAccess(true);                   // assets + sibling-file iframes
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false); // games gate audio on their own
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);    // assets are local; never cache them

        web.setWebViewClient(new WebViewClient());

        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(getWindow(), web);
        bars.hide(WindowInsetsCompat.Type.systemBars());
        bars.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(START_URL);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.clearCache(true); // drop resource cache when backgrounded
    }

    /**
     * Deletes the WebView's pure-cache directories (GPU/shader cache, JS
     * code cache, resource cache, blob storage) under app_webview/Default.
     * localStorage (best scores, mute flags) lives in a sibling directory
     * and is deliberately kept. Must run before the first WebView is
     * created in this process so the WebView recreates the dirs cleanly.
     */
    private void clearWebViewCaches() {
        File webViewDir = getDir("webview", MODE_PRIVATE); // .../app_webview
        if (webViewDir == null) return;
        File def = new File(webViewDir, "Default");
        deleteRecursively(new File(def, "GPUCache"));
        deleteRecursively(new File(def, "Code Cache"));
        deleteRecursively(new File(def, "Cache"));
        deleteRecursively(new File(def, "blob_storage"));
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursively(k);
        }
        f.delete(); // best effort — a locked file just survives one more launch
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
