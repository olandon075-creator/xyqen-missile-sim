# XYQEN Missile Sim v1.0

Original educational flight-dynamics simulation game for Android.
Package `com.xyqen.missilesim`, minSdk 26, targetSdk 34.
APK: `~/workspace/your_files/xyqen-missilesim.apk` (~5.2 MB, signed v2+v3).

## Inspiration & license

Inspired by https://github.com/JohannesAutenrieb/MissileSimulation — a
MATLAB/Simulink coursework project (Cranfield University, Autonomous
Vehicle Dynamics and Control) modelling a transonic missile's flight
dynamics: model conceptualization, flight-dynamic equations, Simulink
model, verification, trim states, linearization, stability analysis,
and autopilot design.

**License found: none.** The repository root contains no LICENSE file,
so default copyright applies. Therefore this app is a clean-room
original reimplementation of the *concepts* (trim / linearization /
stability / autopilot analysis + trajectory simulation) with original
code, art, audio, and text. No code or assets were copied.

## Scope

Educational physics simulation game. All vehicles are generic and
fictional, physics is stylized point-mass modelling, and there is no
real vehicle, weapon-design, or targeting data.

## What's in it

Repo concepts, made interactive:
- **Trim solver** — angle of attack for level flight (lift = weight)
  across speed/altitude.
- **Linearization** — 2-state short-period-style A matrix with generic
  fictional derivatives; eigenvalues, natural frequency, damping ratio.
- **Stability analysis** — static-margin slider; watch eigenvalues cross
  into instability.
- **Autopilot design** — PID pitch step-response chart with live
  Kp/Ki/Kd gain tuning.
- **Verification** — vacuum projectile baselines checked against the
  RK4 integrator in unit tests.

Plus, beyond the repo:
- Real-time trajectory simulation (RK4, quadratic drag, density lapse,
  thrust burn phase, wind + storm gusts, terrain).
- Defense interceptor with proportional-navigation guidance and a
  proximity-fuze probability model.
- 4 fictional vehicle types, salvo launches (1–8), weather presets.
- Globe inset with great-circle progress arc, flight chart
  (altitude/speed), live readouts (T+, altitude, Mach, apogee, range).
- Pause, slow-mo, replay; synthesized sound + ambient loop; haptics.
- 6 campaign missions, scenario editor (save/load/delete), stats,
  achievements.
- True-black premium UI, 60 fps frame loop, original procedural art.
- analytics analytics, counts/metadata only, toggleable in Stats.
  No simulation parameters or user text are sent.

## Build

`bash build.sh` — direct toolchain (aapt2 → javac → d8 → zipalign →
apksigner), no Gradle. Toolchain vendored via `../xyqen-android/tools`.
Release keystore generated on first build; password in
`keystore-password.txt` (0600, never printed).

Assets: `python3 generate_assets.py` regenerates original art/audio.

## Tests

`tests/PhysicsTest.java` — 20 checks: vacuum range/apogee/time,
RK4-vs-vacuum, drag, density lapse, proportional-navigation intercept,
intercept-probability decay, trim behaviour, eigenvalues/stability,
great-circle distance. All passing at v1.0.

## Install

Download the APK, tap it, allow installs from that app if Android asks,
open XYQEN Missile Sim, set parameters, press LAUNCH.

## Limits

- Not tested on a real phone yet; first install is the device test.
- 2-D side-profile physics (globe is a progress inset, not 3-D flight).
- Stylized educational model — not an engineering tool.

<!-- Built by Landon · XYQEN · Columbia, SC. If you found this, you read READMEs all the way down. Respect. -->
