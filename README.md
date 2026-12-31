# TapeLens — a native ARCore measuring app

A personal measuring tool for Android: tap two spots (or aim the ring and press ＋) and read the
length. **No browser, no hosting, no account, no internet permission.** Everything — camera,
ARCore tracking, maths, history — happens inside the app.

**Install:** <https://github.com/archnemesis007/Html-games-/releases/download/tapelens-v12/app-release.apk>
(`sha256 de4b35da…5402cde`). Open it on the phone, allow "install unknown apps", install.
Newer builds install straight over older ones — CI signs every build with the same key.

## Modes

| Mode | What it measures | Points | Extras |
|---|---|---|---|
| **Height** | vertical gap from the floor to the top | 2 (floor first) | — |
| **Distance** | straight line between two points in 3D | 2 | — |
| **Path** | open chain of segments | 2–16 | direct distance in the subtitle |
| **Perimeter** | closed outline of a room | 3–16 | **true floor area** (shoelace) — L-shapes work |
| **Area** | corners on the floor, tapped in any order | 3–6 | true polygon area; convex hull when the taps crossed |
| **Volume** | box through three corners | 3 | W × D × H, drawn as 12 edges |
| **Angle** | angle at a corner | 3 | arm lengths |
| **Level** | the phone itself as a sighting level | 0 | live degrees + % grade |
| **Diameter** | across a round object | 2 | circumference in the subtitle |

Metric ⇄ imperial from the top-left chip (cm / m / m² / m³ / ° or ft·in / ft² / ft³).

## Controls

| Control | What it does |
|---|---|
| **tap the image** | measure exactly there — tap one spot, tap another, read the length |
| **＋ (hold)** | place a point at the ring; holding gathers hits and takes their median |
| **drag anywhere** | fine-tune the ring (up to 90 dp off-centre); **long press** re-centres it |
| **loupe** | 3× magnifier above the ring: the patch of surface you are really on |
| **↶ / ✕** | undo last point / clear this measurement (long press ✕ also clears kept ones) |
| **result card** | muted value while you aim (live preview) · solid once placed · **tap it to copy** · **Save** stores it and leaves a faint ghost · **Photo** saves the view |
| **Torch** | drives the phone's LED through Android's camera service (see limits) |
| **Grid** | 3×3 alignment overlay |
| **⚙** | calibrate: measured vs real length → every reading is corrected by that ratio |
| **≡** | saved measurements: tap a row to delete it · **Share** · *Clear all* |

## Two ways to put a point down

| | Ring + ＋ | Tap on the image |
|---|---|---|
| Gesture | aim by moving the phone, press the big button | tap the spot with a finger |
| Precision | best — no finger over the target | ~1 cm worse: the fingertip covers the spot |
| Speed | slower (you aim, then press) | two taps and it is done |
| Use it for | room measurements, anything exact | quick readings, far corners, awkward angles |

Both paths end in the same place: hit test → anchor → the same maths, the same floor rules, the
same undo.

## What the ring is telling you

The status pill always has two lines: what to do, then **what the ring is actually on**.

| Line | Meaning |
|---|---|
| `flat surface · 2.3 m` | a tracked plane in good range — trust it |
| `flat surface · 6.1 m · far, expect several cm` | a plane, but past 5 m |
| `depth only · 4.1 m · rough` | no plane here, only a depth estimate |
| `camera estimate · rough` | a bare feature point |
| `no surface under the ring` | nothing to measure there |

Ring colour follows the same idea:

| Colour | Meaning |
|---|---|
| **green**, full ring | tracked plane, sane range |
| **pale blue**, thin ring | a hit exists, but it is rough (depth-only, or far away) |
| **amber** | a wall, where this mode needs the floor first |
| faint white | no surface at all |

Hit selection ranks a tracked plane above a depth estimate above a bare feature point, because
depth points are re-estimated every frame and are not part of ARCore's world map — that is exactly why a
marker placed on one slides off the object as the phone moves. Points are anchored with the hit's
own anchor, so they stay glued to what you measured.

## Live values where there is no surface

Aim the ring at a bottle's top, a box lid or a bucket rim: the card reads the height *before* you
tap. The tap ray is known, so the point it would create at the previous point's distance is computed
every frame — tilt up the object and the number follows. The ring turns soft blue and the status line
says `no surface · by distance`, so an estimate is never dressed up as a measurement.

## Precise points: measure by stepping sideways

The ⌖ button places a point by **triangulation**. Aim the ring at the spot, press ⌖, step about
30 cm sideways while keeping the spot under the ring, and press ⌖ again. Two directions from two
positions meet at one place, and the camera already knows how far it moved — so the answer comes from
parallax instead of a depth estimate.

- Works on things with no surface at all: a bottle's top, a bucket rim, a door-frame corner.
- The error is `distance² × aim error ÷ step`: about ±7 mm at 1 m with a 0.4 m step, ±2 cm at 2 m.
  The status line shows the live estimate (`moved 22 cm · 8° · about ±4 mm`) before you commit.
- Refused when the step is under 15 cm, the rays are within about 1°, or they meet behind the camera.
- A small greyscale still of the spot freezes on the left while you move, so you can find it again.
- Long press ⌖ to cancel.

A precise point is just a point: it works in Height, Distance, Diameter and every other mode.

## Measuring things that have no surface on top

A bottle, a box lid, a door frame: there is nothing up there for the camera to hit. So when a tap
finds no tracked plane, the tap pixel is turned into a **ray** and intersected with a plane through
the point you already measured — vertical and facing the camera normally, horizontal for Area and
Perimeter. The point lands at the *first point's distance*, which is real geometry rather than a
depth guess.

How to use it:

1. Stand about 1 m away with the phone roughly facing the object.
2. **Tap the floor right at the object's base** — the ring must be green, which means a real tracked
   plane, not a depth estimate.
3. **Tap the top of the object.** No surface needed; the card says "one point placed by distance".

The base has to be a real plane, and it has to be *at* the object: the projected point inherits the
base's distance, so a base tapped 30 cm in front of the bottle pushes the top 30 cm closer too.

## The screen

One panel at the bottom holds everything that talks to you: message → value → subtitle → hint →
surface readout → **Save** → undo · precise · ＋ · clear. The top row is the wordmark, the units
switch, the *kept* chip and the gear. Torch, grid, photo, saved measurements, calibration, help and
the ring legend live behind the gear — 8 visible controls instead of 17.

- **Save** is a full-width button that only exists when there is something to save.
- **The surface readout** (`flat surface · 1.2 m`, `no surface · by distance`, `depth only · rough`)
  sits under the value, so "why is this number wrong" is answered where you are already looking.
- **An estimate always looks like one**: a projected point turns the ring soft blue, a parallax point
  adds `precise points`, a depth guess says `rough`.

## How it feels

- **Messages live in the layout**, above the buttons, and fade in and out — no system toast ever
  covers the control it is talking about.
- **Every control ripples**; the big ＋ presses in and back out with an animation.
- **The result card eases in**: muted while it is a live preview, solid once the point is placed,
  and a single lost camera frame does not make it blink.
- **Haptics carry meaning**: a tick when you press a control, a confirm when a point lands, a double
  pulse when a point is refused.
- **A tap right after a drag is ignored** — the finger settling is not a measurement.
- **The ＋ dims** when the current mode cannot take another point, and Level hides it entirely.
- **"kept n"** appears when measurements are pinned; tap it to clear them.
- **⚙ is a small hub**: Calibrate · How to use · What the ring means. The help card also appears on
  first launch.

## What it remembers, and what it warns you about

- **Remembered between launches:** mode, metric/imperial, calibration factor.
- **Kept on screen after Save:** up to six faint ghost measurements, so one walk round a room
  covers door, window and ceiling without clearing anything.
- **Asks before losing work:** switching mode with points placed shows a confirmation; re-tapping
  the mode you are already in does nothing rather than wiping the measurement.
- **Refuses nonsense:** two taps within 2 cm of each other are rejected, and a finished length under
  5 cm is flagged on the card ("points only 4.3 cm apart — aim at a flat surface and try again").
- **Never shows a fake result:** the live value is muted and has no Save/Photo until the point is
  actually placed. Level mode hides ＋ and ↶, which have nothing to do there.

## Accuracy features

1. **Aim without a finger on the glass** — the ring is fixed in 2D and ＋ sits under your thumb,
   so the hit test never has to judge a touch point.
2. **Median of a held tap** — ＋ samples the hit test every frame while held and places the point
   at the per-axis median, so one bad frame cannot move the measurement.
3. **Per-device calibration** — ARCore has a small systematic scale error per device. Measure a
   known length once, enter both numbers, and every reading is multiplied by that ratio (clamped
   to ±10% so a typo cannot pass silently).

## How it measures

ARCore tracks the phone in space and builds a 3D map; the ring (or your finger) is a ray, and where
the ray hits the map is a real point in metres. Each point gets an `Anchor` and is re-read every
frame, so numbers stay put as the map refines.

```
height    = |y_top − y_floor|                      Y is gravity-aligned, metres
distance  = √(Δx² + Δy² + Δz²)
path      = Σ segments
perimeter = Σ segments + closing segment
area      = shoelace when the outline is simple, else convex-hull shoelace
volume    = |Δx| × |Δy| × |Δz|         (box through the tapped corners)
angle     = angle at the vertex between the two arms
level     = asin of the camera's forward vector's Y, in degrees; % = tan(angle)
```

## Repo map

```
android/                        the app
├── app/src/main/java/com/archnemesis007/tapelens/
│   ├── MainActivity.java       permission, ARCore session + config, HUD, history, photos
│   ├── ArRenderer.java         camera feed, loupe, lines/labels, anchors, tap hit tests (GL thread)
│   ├── ReticleView.java        the ring, the optional grid, drag offset (2D canvas)
│   ├── GlUtil.java             shader/texture helpers
│   ├── MeasureEngine.java      all the maths + formatting (no Android imports)
│   └── Projector.java          4x4 projection maths (no Android imports)
├── VERSION                     release tag the CI publishes to
└── app/build.gradle            one dependency: com.google.ar:core
.github/workflows/tapelens-apk.yml   builds, verifies and publishes the APK
measure-camera/ + dist/         the earlier web version, kept for reference only
tools/                          icon generator, web build, headless web tests
```

`MeasureEngine` and `Projector` have no Android imports on purpose — the maths is the part worth
testing, and it can be exercised on a plain JVM.

## Building it yourself

CI builds the APK on every push that touches `android/**` or the workflow:

```bash
gh run list --branch arena/98329325-html-games --limit 1
```

The build verifies itself before publishing: manifest contents, `classes.dex`, `resources.arsc`,
native `lib/**/*.so` (including arm64-v8a), no `assets/` payload, and `apksigner verify`. Locally,
with an Android SDK: `cd android && ./gradlew :app:assembleRelease`. Bump `android/VERSION` to
publish a new tag.

## Limits, honestly

- **ARCore is required** — Play Services for AR plus a supported device. Without it the app names
  the exact exception instead of pretending to measure.
- ±1–3 cm at 2–3 m; unusable past ~5 m. Hair and shoes cost a centimetre or two on a person.
- No surfaces in the dark, and none on a blank white wall. That is the sensor, not the code.
- **Area/Perimeter assume the corners are on the floor plane**; they are footprints, not 3D tools.
- **Volume is an axis-aligned box** through the three tapped corners, not an arbitrary solid.
- **No pinch zoom**: ARCore owns the camera — it exposes camera *configuration* (which this app
  already picks for the sharpest stream), not a zoom factor.
- **Torch is best-effort**: ARCore 1.41 has no flash API at all, so the LED is driven with
  `CameraManager.setTorchMode`. Many phones answer `CAMERA_IN_USE` while ARCore streams, and the
  app says so instead of pretending.
- **Level** measures the camera's view direction against gravity — a sighting level, not a bubble
  level laid on a surface.
- The camera feed is ARCore's, so it is a tracking camera: good, not photographic.

## Licence

App code: yours. ARCore is Google's SDK, used under its own terms.
