# TapeLens — a native ARCore measuring app

A personal measuring tool for Android: point the ring at a surface, tap ＋, and read the
length. **No browser, no hosting, no account, no internet permission.** Everything —
camera, ARCore tracking, maths, history — happens inside the app.

**Install:** <https://github.com/archnemesis007/Html-games-/releases/download/tapelens-v4/app-release.apk>
(`sha256 934187a2…2cfaeb7c`). Open it on the phone, allow "install unknown apps", install.
Newer builds install straight over older ones — the CI signs every build with the same key.

## Modes

| Mode | What it measures | Points |
|---|---|---|
| **Height** | `\|Δy\|` between the floor and the top of a head — or the top of anything | 2 (first must be floor) |
| **Distance** | straight line between two points, anywhere in 3D | 2 |
| **Path** | total length of a chain — a route, cable run, skirting board | 2–16 |
| **Area** | rectangle footprint from two opposite corners on the floor | 2 |
| **Angle** | angle at the corner between two arms | 3 |

Metric ⇄ imperial from the top-left chip (cm / m / m² / ° or ft·in / ft²).

## Why it is native (and why that fixed the camera)

The first version ran the measuring in Chrome via WebXR. Two problems with that, both real:

- **A WebView cannot run WebXR at all**, so the app had to hand the camera to Chrome.
- Chrome composites ARCore's camera feed as a *browser page texture*, which is upscaled and
  re-encoded — that is why the picture looked poor.

Talking to ARCore directly removes both: the camera frame goes straight into an OpenGL
surface at display resolution, with auto-focus, HDR light estimation, depth, and
latest-camera-image update mode. The UI is drawn on top of that surface.

## Two ways to put a point down

| | Ring + ＋ | Tap on the image |
|---|---|---|
| Gesture | aim by moving the phone, press the big button | tap the spot with a finger |
| Precision | best — no finger over the target | ~1 cm worse: the fingertip covers the spot |
| Speed | slower (you aim, then press) | two taps and it is done |
| Use it for | room measurements, anything exact | quick readings, far corners, awkward angles |

Both paths do exactly the same thing afterwards: hit test → anchor → the same maths,
the same floor/vertical rules, the same undo.

## Accuracy features

Three separate things add up to "±1–3 cm" being honest rather than lucky:

1. **Aim without a finger on the glass** — the ring is fixed in 2D and the ＋ button sits under
   your thumb, so the hit test is never judging a touch point.
2. **Median of a held tap** — `＋` samples the hit test every frame while held and places the
   point at the per-axis median, so a single bad frame cannot move the measurement.
3. **Per-device calibration** — ARCore has a small systematic scale error per device. Measure
   a known length once, enter both numbers, and every reading afterwards is multiplied by that
   ratio (clamped to ±10% so a typo cannot pass silently).

## How it measures

ARCore tracks the phone in space and builds a 3D map; the ring is a ray, and where the ray
hits the map is a real point in metres. Each point gets an `Anchor`, re-read every frame, so
numbers stay put as the map refines.

```
height   = |y_head − y_feet|                (ARCore's Y is gravity-aligned, metres)
distance = √(Δx² + Δy² + Δz²)
area     = |Δx| × |Δz|                      (footprint on the horizontal plane)
angle    = angle at the vertex between the two arms
```

Rules baked in, each one a known 2–3 cm error if skipped: **centre ring + ＋ button** (a finger
on the glass ruins the hit test), **anchors not raw coordinates**, **floor required first** in
Height mode (the ring turns amber and refuses a wall), and **≈ plus one decimal** in the readout.

## Repo map

```
android/                        the app
├── app/src/main/java/com/archnemesis007/tapelens/
│   ├── MainActivity.java       permission + ARCore session + HUD, all plain views
│   ├── ArRenderer.java         camera feed, lines/points/labels, anchors (GL thread)
│   ├── ReticleView.java        the centre ring (2D, so it can never miss)
│   ├── GlUtil.java             shader/texture helpers
│   ├── MeasureEngine.java      all the maths + formatting (no Android imports)
│   └── Projector.java          4x4 projection maths (no Android imports)
├── VERSION                     release tag the CI publishes to
└── app/build.gradle            one dependency: com.google.ar:core
.github/workflows/tapelens-apk.yml   builds, verifies and publishes the APK
measure-camera/ + dist/         the earlier web version, kept for reference only
tools/                          icon generator, web build, headless web tests
```

`MeasureEngine` and `Projector` have no Android imports on purpose — the maths is the part
worth testing, and it can be exercised on a plain JVM.

## Building it yourself

The APK is built by CI on every push that touches `android/**`:

```bash
gh run list --branch arena/98329325-html-games --limit 1
```

Or locally with an Android SDK: `cd android && ./gradlew :app:assembleRelease`. Bump
`android/VERSION` to publish a new release tag.

## Limits, honestly

- **ARCore is required** — Play Services for AR plus a supported device. Without it the app
  says so instead of pretending to measure.
- ±1–3 cm at 2–3 m; unusable past ~5 m. Hair and shoes cost a centimetre or two on a person.
- No surfaces in the dark, and none on a blank white wall. That is the sensor, not the code.
- Area assumes the two corners are axis-aligned on the floor; it is a footprint, not a
  polygon tool.
- The camera feed is ARCore's, so it is a tracking camera: good, not photographic.

## Licence

App code: yours. ARCore is Google's SDK, used under its own terms.

---

# Appendix — the earlier web version (not installed on the phone)

## Two ways to put a point down

| | Ring + ＋ | Tap on the image |
|---|---|---|
| Gesture | aim by moving the phone, press the big button | tap the spot with a finger |
| Precision | best — no finger over the target | ~1 cm worse: the fingertip covers the spot |
| Speed | slower (you aim, then press) | two taps and it is done |
| Use it for | room measurements, anything exact | quick readings, far corners, awkward angles |

Both paths do exactly the same thing afterwards: hit test → anchor → the same maths,
the same floor/vertical rules, the same undo.

## Accuracy features

Three separate things add up to "±1–3 cm" being honest rather than lucky:

1. **Aim without a finger on the glass** — the ring is fixed in 2D and the ＋ button sits under
   your thumb, so the hit test is never judging a touch point.
2. **Median of a held tap** — `＋` samples the hit test every frame while held and places the
   point at the per-axis median, so a single bad frame cannot move the measurement.
3. **Per-device calibration** — ARCore has a small systematic scale error per device. Measure
   a known length once, enter both numbers, and every reading afterwards is multiplied by that
   ratio (clamped to ±10% so a typo cannot pass silently).

## How it measures (30 seconds)

A photo has no scale. ARCore tracks the phone in space and builds a 3D map; the ring in the middle of the
screen is a ray, and where that ray hits the map is a real point in metres. Anchors are created for those
points and re-read every frame, so the numbers stay put as the map refines.

```
height(cm) = |headPoint.y − floorPoint.y| × 100      # ARCore's Y is gravity-aligned and in metres
distance   = √(Δx² + Δy² + Δz²)
```

Design rules baked into the UI, each one a known 2–3 cm error if ignored:

- **Centre ring + ＋ button**, never a tap under the finger (finger occlusion ruins the hit test).
- **Anchor every point** and re-read its pose per frame, never store a raw position.
- **Floor first**: the first tap must be a horizontal surface, and the app refuses a wall hit.
- **≈ and one decimal** in the readout. Honest accuracy is ±1–3 cm at 2–3 m.
- Coach instead of spinning: "more light / move closer" when the ring finds nothing.

## Files

```
measure-camera/
├── index.html               the whole app: UI, WebXR measuring, storage
├── sw.js                    service worker — offline shell
├── manifest.json            installable, standalone, own icon
├── icons/                   192, 512, maskable 512 (generated)
├── vendor/three.module.min.js   two three.js modules, vendored (MIT) — no CDN at runtime
├── vendor/three.LICENSE.txt
└── NOTES.md                 accuracy log
tools/make-icons.py          regenerates the icons (stdlib only)
tools/test-measure.mjs       headless tests for the measuring logic
tools/build-single.mjs       builds dist/tapelens.html (single self-contained file)
dist/tapelens.html           the phone-ready build — copy this one to the phone
```

## Install the app (APK)

**Download:** <https://github.com/archnemesis007/Html-games-/releases/tag/tapelens-v1> → `app-release.apk`

On the phone: open that link, download, tap the file, allow "install unknown apps" for the browser/Files app,
then install. It appears in the launcher as **TapeLens** with its own icon.

`sha256` of the current build: `6f99d60391640354e43f1bf4344fb3f36a7937dcd463964179b1c4cd4d3dbebb`

What the APK is: the whole measuring screen is bundled inside it (711 KB of the 195 KB APK is compressed
HTML). On launch it binds a server on **127.0.0.1** and opens that page in Chrome — loopback counts as a
secure context, which is what WebXR requires, so measuring works with no internet, no hosting and no account.
All five launcher icon densities are packaged; the screen is served from memory.

**How updates work:** bump `android/VERSION`, push, and CI rebuilds and replaces the APK on the same release.
Every build is signed with the same cached key, so a newer APK installs straight over the old one — no
uninstall, no "App not installed".

| Piece | What it does |
|---|---|
| `android/app/.../MainActivity.java` | Launcher screen: title, how-to, "Start measuring" (Chrome first, any browser as fallback) |
| `android/app/.../LocalServer.java` | 127.0.0.1-only HTTP server, ports 8731–8791, one cached read of `assets/index.html` |
| `android/app/build.gradle` | `bundleScreen` copies `dist/tapelens.html` → `assets/index.html`; fails the build if it's missing |
| `.github/workflows/tapelens-apk.yml` | Builds on a GitHub runner, verifies the signature, asserts the APK really carries the WebXR screen, publishes the release |

## Getting it onto the phone without an APK (no hosting needed)

```bash
node tools/build-single.mjs      # → dist/tapelens.html  (one file, 712 KB, zero external requests)
```

`dist/tapelens.html` is committed, so you can also just download it straight from the repo. It inlines the
CSS, the app and three.js — no imports, no service worker, no network.

1. Copy that one file to the phone (USB cable, Google Drive, Telegram-to-self, email-to-self — anything).
2. Open it with **Chrome**: Files app → tap `tapelens.html` → *Open with Chrome*, or paste
   `file:///sdcard/Download/tapelens.html` into Chrome's address bar.
3. Tap **Start measuring**.

If Chrome refuses the AR session for a `file://` page (some builds do), put the same file on any https host
— that's the only thing WebXR is strict about. A GitHub Pages branch, Netlify Drop, Cloudflare Pages, or any
static host all work; you only need the https address, not a build step.

## Running it

**Locally** (desktop Chrome will show the home screen and a no-camera overlay preview):

```bash
cd measure-camera && python3 -m http.server 8080
# open http://localhost:8080  (localhost counts as a secure context)
```

**On the phone** — WebXR needs `https://`, so put the folder on any static host:

```bash
# GitHub Pages: push the repo, then Settings → Pages → branch: main / root
# and open  https://<you>.github.io/<repo>/measure-camera/   in Chrome on the phone
```

Any file drop host (Netlify Drop, Cloudflare Pages, a friend's server) works the same way. Open the https
URL in **Chrome on Android**, tap **Start measuring**, allow the camera.

**Make it a real "app":** once open in Chrome → ⋮ → *Add to Home screen*. After that first load the service
worker serves everything from cache, so it launches full-screen and measures with **no network at all**
(ARCore tracking is entirely on-device).

## Using it

1. Stand 2–3 m back, whole body in frame, and sweep the phone slowly for a second — let the floor get found.
2. Put the ring on the floor between the feet. The ring turns **green** when it has an honest horizontal
   surface; it turns **amber** if you're aimed at a wall. Tap **＋**.
3. Aim at the top of the head, tap **＋**. The height appears with a vertical line.
4. **Save** keeps it in the list, **New** starts over, **↶** undoes the last point.
5. **Distance** mode is the same two taps, measuring point-to-point instead of Δheight.

Metric ⇄ imperial with the top-left chip (`cm` / `ft/in`). A4 sanity check: the short edge is 21.0 cm, the
long edge 29.7 cm.

## Testing

The camera itself can't run in CI, but everything that decides *what a number means* is tested headlessly —
hit picking (floor vs wall), the ΔY maths, scene geometry, labels, units, undo and saving — by loading the
real app module with a stubbed DOM and renderer while three.js runs for real:

```bash
node tools/test-measure.mjs                     # 35 assertions against the source app
node tools/test-measure.mjs dist/tapelens.html  # the same 35 against the single-file build
```

What it can't cover: the ARCore session itself. That needs the phone.

## Limits, honestly

- **Chrome on Android only.** No WebXR AR in Safari, Firefox, or on iPhone — the app shows why instead of
  failing silently.
- ±1–3 cm at 2–3 m. Past ~5 m it degrades. Small objects (keys, coins) are below ARCore's resolution.
- White walls in dim light = no tracking. That's the sensor, not the code.
- Planted feet on a slope, thick hair or chunky shoes each cost 1–2 cm. The readout says `≈` for a reason.

## Licence

App code: yours, do what you like. Bundled three.js is MIT (`measure-camera/vendor/three.LICENSE.txt`).
Nothing here is derived from Open Camera.
