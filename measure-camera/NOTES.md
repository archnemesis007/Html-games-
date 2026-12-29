# Accuracy log — TapeLens

Fill this in on the phone. It is the only way to know whether the numbers can be trusted; two columns of
real data beat any amount of "should work".

## How to log a measurement

1. Measure the subject with a tape measure first. Write it down. Don't look at the phone.
2. Measure with TapeLens at the distance listed. Save it.
3. Record both numbers here, and the error in cm.

## Height vs tape measure

| Date | Subject | Distance | Tape (cm) | TapeLens (cm) | Error | Notes (light / surface / shoes) |
|---|---|---|---|---|---|---|
|  |  | 2.0 m |  |  |  |  |
|  |  | 2.5 m |  |  |  |  |
|  |  | 3.0 m |  |  |  |  |

## Calibration check (A4 sheet, 29.70 cm long edge)

Measure the long edge in **Distance** mode. Anything within 29.2–30.2 cm is in tolerance. Outside that is a
scale bug, not physics.

| Date | Measured (cm) | Error (cm) | Distance | Notes |
|---|---|---|---|---|
|  |  |  | 1.0 m |  |

## Known behaviours (not bugs)

- **Reads 1–2 cm low on a person**: the top point lands on the hair surface, and shoes are below the floor
  point you tapped between the feet.
- **Numbers creep for the first second** after the second point: the anchor is still being refined by
  ARCore. The readout smooths over ~10 frames; wait a beat before tapping Save.
- **Second point won't land on a plain white ceiling** — no features, no depth edge. Aim at the crown from a
  slightly lower angle so the head silhouette is against a textured background.
- **Ring stays amber on a rug** — soft, featureless surfaces. Aim at a hard floor edge nearby.

## Things to try if accuracy is poor

- Turn the lights on. Seriously.
- Step closer: 2 m beats 4 m, always.
- Re-tap the floor point after moving; don't reuse a stale pair.
- Wipe the lens. Unsharp images degrade feature tracking more than people expect.
