# HTML Games

One arcade app, many short games. `index.html` is the lobby; every game is a self-contained HTML file beside it.

## Workflow
- Build each game as one self-contained file: `<game>.html`.
- Register it in `games.js`: `{ id, title, file, icon }` — `icon` optional (SVG markup, 32×32 viewBox).
- The lobby reads `games.js` and renders the card. No other wiring.
- Every game also opens standalone: double-click the file, or Quick Look on iOS.
- Find the next game: `node tools/find-game.js` prints a paste-ready brief for any AI; save its JSON answer and `node tools/find-game.js --check ideas.json` validates it against the rules before you build.

## Injecting a game
1. Build `<game>.html` under the standards below.
2. Add one entry to `games.js`.
3. Test twice: inside the lobby, and standalone.
4. Commit.

## Serving
- The lobby iframes sibling files, so it needs the folder: any static server, GitHub Pages, or a folder-capable phone viewer (e.g. HTML Lite).
- A single game file needs nothing: open it directly.
- Airplane Mode should change nothing. If it does, an external link slipped in.

## Android APK
The `android/` project wraps the lobby in a fullscreen WebView and ships the root `*.html` / `games.js` as assets. Gradle copies them in on every build, so injecting a game never touches the Android side.

- **Release**: Actions → `release-apk` → Run workflow → enter a tag (e.g. `v1.0`). CI builds, verifies, and publishes a signed APK on the Releases page — one stable download link. Leave the tag empty for a test build (artifact `games-apk` instead). Ordinary pushes build nothing.
- **Local**: open `android/` in Android Studio and Run, or `cd android && ./gradlew assembleDebug`. Output: `android/app/build/outputs/apk/debug/app-debug.apk`.
- **Signing**: builds sign with the `RELEASE_KEYSTORE_*` repo secrets when they are set, otherwise with a debug keystore kept in the Actions cache — same key every run, so each release installs as an upgrade. The run log prints the active key fingerprint; compare it between runs to confirm. Permanent key: `release-keystore/` (git-ignored) holds a PKCS#12 keystore + passwords — base64 it into the secrets and it takes over (one signature change, then permanent).
- Version: tag as version name (or `dev.<run>`), versionCode = run number — every release upgrades cleanly over the previous one.
- No `INTERNET` permission — offline by construction. Android back = lobby back (WebView history follows the `#hash` navigation).

## Standards

### Feel
- 60 fps target: `requestAnimationFrame` loop, fixed-timestep physics.
- Every event gets feedback: particles, screen shake, hit-stop, sound. Nothing happens silently.
- Full state flow: title → play → pause → game over → restart. No dead ends.
- Keyboard plus touch/mouse where the game allows. Inputs buffered so quick taps and key presses register.
- Games with directional control get a translucent corner joystick on touch devices; desktops never see it. Swipes keep working alongside it.
- Best score kept in `localStorage`.

### Audio
- Web Audio API throughout. Spatial mix: HRTF panners, reverb sends, bus compressor + limiter.
- Mix leaves headroom so system-level Dolby Atmos processing (Dolby Access, Atmos TV/soundbar, Windows Sonic) has room to work. Browsers cannot encode Atmos themselves — a spatial mix is how a web game feeds it.
- Playback starts on first user gesture (browser autoplay policy). Mute toggle, state persisted.
- SFX synthesized in code; every sound maps to a game event. Music never starts before interaction.

### Text
- Menus, HUD, overlays: plain labels, few words. No filler, no hype.

### Packaging
- Each game is one file: HTML, CSS, JS inline. No CDNs, no web fonts, no image or audio files. Graphics on canvas or inline SVG; sound synthesized with Web Audio.
- Phone-ready: pinch zoom and pull-to-refresh disabled, touch controls first, safe-area padding.
