# TapeLens — design and plan

A measuring tool that happens to use a camera. Offline, no network permission, nine modes, one
signing key. This page is the whole design: what the screen is, why it is shaped that way, what has
been built, and what is still honestly broken.

---

## 1. The screen, as rebuilt in v12

```
┌──────────────────────────────────────────────┐
│ TapeLens                    [cm] [kept 2] [⚙]│   wordmark · units · kept · gear
│ ( Height )(Distance)( Path )( Area ) …        │   the nine modes, scrolled to the selected one
│                                              │
│                                              │
│                    ┌─┐                       │   the ring: tap measures exactly there,
│                    │ │                       │   drag nudges it, long press re-centres
│                    └─┘                       │
│                                              │
│                                              │
│        ┌──────────────────────────────┐      │
│        │        ≈ 24.8 cm             │      │   value — the biggest thing on screen
│        │   Height · floor → crown     │      │   subtitle: which mode, which two points
│        │ Tap the top of it — no …     │      │   hint (bold) …
│        │ flat surface · 1.2 m         │      │   … and what the ring is actually on
│        │ [           Save           ] │      │   appears only when there is something to save
│        │   ↶    ⌖    ( ＋ )    ✕      │      │   undo · precise · place · clear
│        └──────────────────────────────┘      │
└──────────────────────────────────────────────┘
```

**The five rules the layout follows**

1. **The measurement is the biggest thing on screen.** 40 sp, near-white, nothing competing.
2. **Nothing floats over a control.** Messages, hints and the surface readout live inside the panel,
   in fixed slots, in that order. (Until v12 the hint was a pill floating over the mode row and
   messages were system toasts that covered the buttons they talked about.)
3. **One panel, one hierarchy.** Message → value → subtitle → hint → surface → Save → actions.
   Every addition since v2 pushed against this rule; v12 rebuilt the panel instead of patching it.
4. **Anything that is not measuring is behind the gear**: torch, grid, photo, saved measurements,
   calibration, help, ring legend. 17 always-visible controls became 8.
5. **An estimate must look like an estimate.** A projected point turns the ring soft blue and says
   `no surface · by distance`; a parallax point says `precise points`; a depth guess says `rough`.
   If the app is not sure, the screen says so in place of the number's authority.

---

## 2. How a point gets placed — the whole accuracy model

| Route | When | Accuracy | Visible as |
|---|---|---|---|
| **Plane hit** | a real tracked plane under the ring | best for surfaces | `flat surface · 1.2 m` |
| **Projection** | no surface (bottle top, box lid) | scales with the base's distance error | ring soft blue, `no surface · by distance` |
| **Parallax** | ⌖ pressed twice from two positions | ≈ d² × aim ÷ step | `precise points`, ±mm in the message |
| **Depth / point** | nothing else available | several cm, worse past 5 m | `depth only · rough` |

Hit ranking is `plane > depth > point`, planes must pass an in-polygon test, hits under 12 cm are
discarded, points are anchored with `HitResult.createAnchor()` (or a world anchor, retried every 30
frames), and two taps within 2 cm of each other are refused as the classic depth artefact.

**The rule that took four releases to get right:** in Height mode the second point is *always*
placed on the vertical plane through the base, whatever is behind it. Before v12 the ray slipped a
centimetre below a bottle's top, hit the floor behind it — a plane! — and the app recorded two floor
points 3 cm apart. Hence `3.3 cm` for a 25 cm bottle in v9, v10 and v11.

---

## 3. Done

| Release | What it added |
|---|---|
| v2 | core: nine modes, calibration, metric/imperial, saved history |
| v3 | accuracy: hit ranking, refusal rules, distance flags |
| v4 | tap-to-measure as well as ring + ＋ |
| v5 | four more modes, torch via `CameraManager` |
| v5.1 | perimeter-calibration fix |
| v6 | live preview, ghost measurements, confirm-before-discard, remembered mode/units |
| v7 | points that stay on the object; honest surface readout; the hit-quality rule |
| v8 | in-app messages, ripples, animated card, haptic vocabulary, tap guard, kept chip |
| v9 | no-surface points by ray projection; floor must be a real plane |
| v10 | ⌖ parallax points: aim, step sideways, aim again — verified triangulation |
| v11 | area by corners (hull fallback); live value where no surface exists |
| v12 | the floor-behind-the-object fix; the screen rebuilt as one panel |

---

## 4. Open, honestly

- **The bottle still needs a human.** The geometry is now right on paper and in Python, but nobody
  has pointed v12 at a bottle yet. The two lines worth reporting are the **surface readout** and the
  **subtitle**.
- **Reference-object stills** (the F-Droid method): freeze a frame, tap a credit card's two ends, tap
  the object's two ends. The only technique that beats ARCore on flat and shiny things, because it
  needs no tracking. Not built.
- **Dragging a placed marker to correct it**: needs a per-marker hit-test path. Not built.
- **Pinch zoom**: ARCore exposes camera config, not zoom; a crop would fake it and lie about pixels.
- **Level** is a sighting level, not a spirit level.
- **±1–3 cm at 2–3 m**, unusable past ~5 m. Curved reflective metal has no surface to hit — the app
  says so instead of inventing a number.
- **Torch** is best-effort through `CameraManager`; ARCore 1.41 has no flash API and returns
  `CAMERA_IN_USE`.

---

## 5. Verification, per release

- Local gate: `javalang` parse of all six sources (no JDK in this sandbox — `jdk4py` is JRE-only).
- CI gate, every push: manifest, dex, resources, native libs, no assets, `apksigner verify`, version
  name and code, APK sha256 published as a run annotation.
- Geometry checked independently in Python before shipping: triangulation (exact on clean rays;
  2-pixel aim error at 2 m → 21 mm against 22 mm predicted), convex hull (in-order 0.96 m², shuffled
  0.96 m² where a plain shoelace gives 0.00, L-shape 3.00 m² exact).
