# HTML Games

One arcade app, many short games. `index.html` is the lobby; every game is a self-contained HTML file beside it.

## Workflow
- Build each game as one self-contained file: `<game>.html`.
- Register it in `games.js`: `{ id, title, file, icon }` — `icon` optional (SVG markup, 32×32 viewBox).
- The lobby reads `games.js` and renders the card. No other wiring.
- Every game also opens standalone: double-click the file, or Quick Look on iOS.

## Injecting a game
1. Build `<game>.html` under the standards below.
2. Add one entry to `games.js`.
3. Test twice: inside the lobby, and standalone.
4. Commit.

## Serving
- The lobby iframes sibling files, so it needs the folder: any static server, GitHub Pages, or a folder-capable phone viewer (e.g. HTML Lite).
- A single game file needs nothing: open it directly.
- Airplane Mode should change nothing. If it does, an external link slipped in.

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
