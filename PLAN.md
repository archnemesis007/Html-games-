# Plan — "MeasureCam": an Open-Camera-style camera app with a height measurer

Personal-use, offline, standalone. **No fork of Open Camera** — nothing is copied from it, so there is no
GPL obligation and no public attention. We build our own camera UI that *feels* like Open Camera and add
the one thing it can't do: measure real height in metres.

Status: **built** — see §7. Companion doc: the build guide in `README (1) (1).md` §1–§6 (how measurement
actually works, accuracy cheat-sheet); project front page in `README.md`.

---

## 1. Decisions locked in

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
| 0 Device check | **Yours to run** — the one thing I can't verify from here (no camera in this sandbox). |
| 1 AR viewfinder + HUD | Done — reticle with hit/no-hit/wall feedback, modes, thumb-reach controls, safe-area layout. |
| 2 Height + distance | Done — anchors per point, floor hit required first, live smoothed readout, undo/clear/new, metric ⇄ imperial, haptics, tracking coach. |
| 3 Save + history | Done — on-device list (localStorage), per-item delete, clear all, timestamps. |
| 4 Offline + installable | Done — **signed APK published on the releases page**; manifest + service worker for the hosted variant; vendored three.js (zero third-party requests); icon set at all densities. |
| 5 Extras | Not started — area/volume, non-AR fallback, pose detection. |

Also built beyond the plan: a **no-camera preview** button on the home screen (shown only when a real AR
session can't start) so the overlay and readout can be inspected on a desktop browser.

Why the APK wraps Chrome instead of using a WebView: WebView cannot run WebXR at all. The app serves its
bundled screen on `127.0.0.1` (a secure context) and hands it to Chrome, which is the only Android browser
that can start an ARCore-backed `immersive-ar` session. Native ARCore (README path C) remains the option if
the Chrome dependency ever becomes a problem.

Verification done here: `node tools/test-measure.mjs` — 35 headless assertions driving the real app module
(hit picking, ΔY maths, scene geometry, labels, units, undo, saving, teardown) — plus JS/HTML/JSON syntax,
vendor import resolution, offline asset list, and zero external URLs in the shell. **Not** verifiable in this
sandbox: the actual camera/ARCore session — that needs the phone.
