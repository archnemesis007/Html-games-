# Plan — TapeLens: a native ARCore measuring app

Personal-use, offline, standalone. **No fork of Open Camera, no AR-ruler clone** — every line is written
here, so there is no GPL obligation and no public attention.

Status: **shipped as `tapelens-v2`** — a native APK, no browser involved. See §7.

> **The WebXR plan below is history.** It failed for a reason worth writing down: a WebView cannot run
> `immersive-ar` at all, so the app had to hand the camera to Chrome, and Chrome composites ARCore's feed
> as an upscaled page texture — which is why the picture looked bad. The fix was to drop the browser
> entirely and talk to ARCore from Java. Sections 1–2 keep the original reasoning; §0 is what replaced it.

## 0. What the pivot changed

| Question | WebXR plan (dead) | Native app (shipped) |
|---|---|---|
| Camera | Chrome page texture, upscaled | ARCore surface → GL, display resolution, auto-focus, HDR |
| Entry point | HTTPS host + Chrome | the app icon |
| Offline | service worker cache | nothing to cache — one APK |
| Network | needed once to load the page | **no INTERNET permission at all** |
| Modes | height + distance | height, distance, path, area, angle |
| Failure mode | "requires Chrome" card | `showArProblem()` names the exact ARCore exception |

Two ARCore API facts cost a day of compile failures; recorded here so they are never guessed again:

- `Session.update()` **returns** the `Frame` — there is no `Session.getFrame()`.
- hit results are `com.google.ar.core.HitResult` (`getHitPose`, `getTrackable`, `getDistance`) — there is
  no `HitTestResult` class, and `Frame.hitTest(float, float)` returns a *raw* `List`, so use `HitResult`
  explicitly rather than `var`.

## 1. Decisions locked in (original, web-era)

| Question | Answer |
|---|---|
| Base | Original single-file web app. **No Open Camera code, no AR-ruler repo clones.** |
| Delivery | **Installable APK** (own launcher icon, own app id, works with no network). The same screen also ships as a single file and as a PWA, but the APK is the product. |
| Offline | Zero CDN dependencies. All JS/CSS inlined. Service worker caches the shell. |
| Measurement | ARCore via **WebXR `immersive-ar`** — ray-cast into a tracked 3D world, Y = metres, gravity-aligned. |
| Scope now | **Measuring tool only** — no photo capture, no gallery, no ISO/shutter controls. Height + distance readout. Area, pose-detection and native APK are deferred. |

**The one honest constraint:** WebXR AR only runs in **Chrome on Android** with *Google Play Services for
AR* installed, and only over `https://` (or `localhost`). Nothing on-device can change that — it's a browser
capability, not a licence issue. On any other browser the app still opens, but the measuring screen shows a
clear "requires Chrome on Android" card instead of failing silently. Everything else (viewfinder HUD,
controls, history, saved measurements) is plain web and works everywhere.

**Why "offline" is still achievable:** the page is hosted once (GitHub Pages / any https host), installed to
the home screen, and after that the service worker serves it from cache. ARCore tracking itself is entirely
on-device — the measurement never touches the network. No first-run internet needed after install.

---

## 2. How the height measurement works (the part that must not be guessed)

A single photo has no scale. Scale comes from ARCore tracking the phone's pose and building a 3D map; we
intersect a screen-ray with that map and get real metres.

```
point     = hitTest(centre reticle)  →  Anchor   // anchor, not a raw Vector3 — ARCore refines the map
height(m) = |headAnchor.pose.y − floorAnchor.pose.y|
distance  = √(Δx² + Δy² + Δz²)
```

Rules baked in from day one (each one is a known failure mode):
- **Centre reticle + ＋ button**, never a tap where the finger is — finger occlusion wrecks the hit test.
- **Anchor every point** and re-read its pose each frame, otherwise numbers drift 2–3 cm.
- **First point must be a horizontal-plane hit** (floor between the feet). Second point is a DepthPoint /
  feature-point hit — no plane exists at the top of a head.
- Show **≈** and one decimal in cm. Expect ±1–3 cm at 2–3 m; hair and shoes cost 1–2 cm by themselves.
- Coach instead of spinning: "more light", "move slower", "2–3 m away". Sweep before the first tap so a
  plane exists.

---

## 3. Phases

**Phase 0 — Device reality check (½ day, you)**
Install *Google Play Services for AR*, open `https://immersive-web.github.io/webxr-samples/` in Chrome, tap
"Start AR". If the camera feed + plane dots appear, the whole plan is green. If not, stop here and we plan
the native route instead.

**Phase 1 — AR viewfinder + HUD (no measuring yet)**
Session, camera passthrough, centre reticle with hit/no-hit feedback, mode switch, thumb-reach controls, dark
UI. No shutter, no gallery — it is a measuring tool, not a camera app. *(Merged into Phase 2 in the build.)*

**Phase 2 — Height mode (the core)**
`immersive-ar` session, reticle, ＋ to place floor anchor then head anchor, live vertical line + floating
`≈ 174.2 cm` label in 3D, Δheight + distance readouts, undo/clear, metric ↔ imperial toggle, haptics.
*Done when:* the same person measured twice, from two distances, agrees within 3 cm — and an A4 sheet
reads 29.7 cm ± 0.5.

**Phase 3 — Save, history, share**
Each measurement stores {photo of the scene, height, distance, date, note}. History list, delete, export the
annotated still. All local — nothing leaves the device.

**Phase 4 — Offline + installable**
Inline every asset, add the service worker + manifest, verify with the network switched **off**, add to home
screen, confirm full-screen launch and that AR still starts offline.

**Phase 5 — Polish (optional, only if you want it)**
Area/volume modes, reference-object fallback for non-AR browsers, multi-point chains, calibration check.

---

## 4. What I'll build in this repo

```
measure-camera/
├── index.html        the app: HUD, WebXR hit-test measuring, storage   (Phases 1–3)
├── sw.js             service worker, offline shell                     (Phase 4)
├── manifest.json     installable, standalone, own icon                 (Phase 4)
├── icons/            generated 192 / 512 / maskable-512 PNGs
├── vendor/           three.js r169 + licence, vendored: no CDN at runtime
└── NOTES.md          accuracy log: test measurements vs a tape measure
tools/make-icons.py   regenerates the icons (stdlib only)
```

## 5. Risks

| Risk | Mitigation |
|---|---|
| WebXR unavailable on your Chrome build | Phase 0 gate; fall back to native plan before writing AR code. |
| Head point snaps to the wall behind | Depth-API hit filter first, then feature points; show a "re-aim" hint. |
| Numbers jitter while holding still | Anchors + fixed focus + smoothing over ~10 frames. |
| Offline install blocked by a CDN reference | Lint for external URLs in Phase 4; zero third-party JS by policy. |
| Expecting tape-measure accuracy | UI says **≈**; ±1–3 cm is the honest ceiling for phone AR. |

## 6. Answered

1. ~~Photo capture?~~ **No** — the camera viewfinder exists only to measure.
2. Height of people, furniture, doorways — **Height** mode covers anything vertical; **Distance** mode covers
   the rest. Same two taps, no separate screens.
3. **Metric and imperial**, toggled from the HUD, remembered on the device.

## 7. Build status

| Phase | State |
|---|---|
| 0 Device check | **Passed on the motorola edge 60 fusion** — Play Services for AR installed, WebXR sample ran. |
| 1 AR viewfinder + HUD | Done, twice — first in web, then natively. Native: GLSurfaceView camera feed + plain-view HUD (units chip, mode chips, history, status pill, result card, ↶／＋／✕). |
| 2 All the measuring | Done — height, distance, path (≤16 pts), rectangle area, 3-point angle; anchors per point; floor hit required first in Height; undo/clear/new; metric ⇄ imperial; tracking coach. |
| 3 Save + history | Done — 50 rows in `SharedPreferences` (`tapelens`/`history`, `mode|value|stamp`), per-row delete, clear all. |
| 4 Offline + installable | Done — signed APK `tapelens-v2` published from CI: 854,510 bytes, 8 native libs, `apksigner` clean, **no INTERNET permission**. |
| 5 Chrome hand-off | **Removed.** It was the v1 workaround; v2 is native. |
| 6 Accuracy & feel (v3) | Done — hold-to-settle median, draggable aim + 3× loupe, haptic tick, device calibration, copy, share, photo capture. |
| 6b Tap-to-measure (v4) | Done — tap two spots on the image; `sampleHit(frame, x, y, wantsFloor)` is shared with the ring path via `placePoint()`. |
| 7 More modes (v5) | Done — Perimeter (with shoelace area), Volume, Level, Diameter. Nine modes total. |
| 8 Camera pack (v5) | Done — sharpest camera config, torch via CameraManager, 3×3 grid. No zoom: ARCore exposes none. |
| 9 Audit (v5.1) | Done — seven bugs found by reading the code end to end; listed in §7a. |
| 15 Borrowed ideas (v11) | Done — area by corners with hull fallback; live projected value where no surface exists. |
| 14 Parallax points (v10) | Done — ⌖ two-ray triangulation with live error bar, frozen still, honest refusals; verified on clean rays. |
| 13 No-surface points (v9) | Done — ray projection onto the first point's distance; floor must be a real plane; close-range hint. |
| 12 Smoothness (v8) | Done — in-app messages, ripples, animated card with preview debounce, haptic vocabulary, tap guard, kept chip, settings hub, first-run help. |
| 11 Hit quality (v7) | Done — plane > depth > point ranking, hit anchors, artefact rejection, surface readout. Fixes the two reported faults. |
| 10 UX pass (v6) | Done — live preview value, ghost measurements kept after Save, confirmation before discarding points, Level hides dead buttons, remembered mode/units, TalkBack labels. |

Also built beyond the plan: the maths lives in `MeasureEngine` / `Projector` with no Android imports, so it
can be tested on a plain JVM; CI verifies the APK contents (manifest, dex, `resources.arsc`, `lib/**/*.so`
incl. arm64-v8a, **no `assets/` payload**) before it publishes.

Verification done here: `javalang` parses all 6 sources in CI-equivalent syntax, the APK builds on the
runner, `apksigner verify` passes, and the ARCore API surface was checked by parsing the AAR's own class
files rather than from memory. **Not** verifiable in this sandbox: the actual camera/ARCore session and
the numbers it produces — that needs the phone.

## 7a. The audit — what reading the whole thing end to end turned up

1. **Session paused after the surface, not before.** ARCore's own sample warns this can hang the
   camera on older devices. `onPause()` now pauses the session first.
2. **The GL thread could touch a closed session.** `onDestroy()` closed the session while a frame
   was still queued; `update()` now also catches `RuntimeException`, and the renderer is detached
   from the session before it closes.
3. **`onSaved` ran on the GL thread**, touching `SharedPreferences` and `Toast`. Posted to the main
   thread.
4. **`PERIMETER` ignored the calibration factor** — raw length while every other length was scaled.
5. **Depth and focus could lock out a device.** `DepthMode.AUTOMATIC` and `FocusMode.AUTO` are not
   universal; they now fall back, and `session.isSupported(config)` is checked before `configure()`.
6. **The HUD posted a Runnable every frame** — Level mode made that permanent. Throttled to 12/s.
7. **History could only be cleared wholesale**, and `syncModeChips` carried dead code. Rows delete
   individually now.

Confirmed against the AAR rather than memory: ARCore 1.41 has **no** flash API in `Config` or
`CameraConfig`, which is why the torch goes through `CameraManager`.
