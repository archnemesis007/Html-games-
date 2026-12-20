# HTML Games

One game per branch. Static files only, no build step. Serve the folder over any static server and play — or just open the file.

## Packaging
- One self-contained `index.html` per game: HTML, CSS, and JS inline.
- Zero external requests: no CDNs, no web fonts, no image or audio files. Graphics on canvas or inline SVG; sound synthesized with Web Audio.
- Phone-ready: pinch zoom and pull-to-refresh disabled, touch controls first, safe-area padding.

## Offline
- Copy `index.html` to your phone and open it. Android: Chrome or any local-file viewer. iOS: Files app, then the file (Quick Look renders it).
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
