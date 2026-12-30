# TapeLens — an AR measuring tool

An original, offline-capable measuring tool: point the centre ring at the floor, then at the top of
someone's head, and it shows the height in real centimetres. No fork of anything, no accounts, no uploads —
every measurement is computed on the phone and saved on the phone.

**Install it:** an installable APK lives on the [releases page](https://github.com/archnemesis007/Html-games-/releases/tag/tapelens-v1)
— see _Install the app_ below. It runs on **Chrome on Android** with *Google Play Services for AR* installed;
that is the only browser that exposes WebXR AR.

| Doc | What it is |
|---|---|
| [`PLAN.md`](PLAN.md) | The workflow plan: decisions, phases, risks, build status. |
| [`measure-camera/NOTES.md`](measure-camera/NOTES.md) | Accuracy log — real measurements vs a tape measure. |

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
