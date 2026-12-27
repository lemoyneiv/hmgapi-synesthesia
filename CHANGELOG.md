# Changelog

## 1.0.1

- **Multi-band per-bin spectral-flux Auto-BPM (`synesthesiad`):** replaced coarse 3-band onset summation with 4-channel (`40–200`, `200–1200`, `1200–6500`, and `k^-0.35`-weighted full `40–6500 Hz`) slow-RMS-normalized per-bin log-spectral flux, periodicity-weighted multi-band autocorrelation, `4×` full-bar comb reinforcement, local-peak lag-prominence gating (blocking slow loudness-swell false locks on sparse/free-rhythm passages while keeping fast tracks crisp), octave hysteresis, and a 2-tick tempo-jump guard.
- **Predictive beat lead-time & tighter locked refractory (`synesthesiad`):** when Auto BPM is locked onto active music, beat triggers fire ~70 ms ahead of the predicted kick to offset Gen5W LIN bus and LED rise latency (phase-locking gently on confirmation and pausing immediately on breakdowns or track skips), while widening the locked beat refractory (`0.72×T`, up to `520 ms`) to filter off-beat 8th-note double-triggers and capping sub-beat `pulse_env_step` ripples so real beats pop cleanly over dark valleys.
- **Non-blocking PCM loop: off-thread cabin polling & coalescing lamp writer (`synesthesiad`):** moved 1 Hz `@hmgapi-vehicle` dormancy polling onto `energy_thread` and decoupled fire-and-forget RGB/brightness updates onto a coalescing `lamp_writer_thread`, so the real-time 10.67 ms PCM capture and beat loop never stalls on `helper_mu` during `LampHelper` HEV Binder queries or Dalvik GC pauses (automatically dropping stale intermediate steps under load and draining cleanly before synchronous restores).
- **10 Hz dual-window EV power estimation (`synesthesiad`, `presets/power.conf`):** upgraded motor-Wh power calculation to per-motor change-timestamped calm (600 ms) + quick (300 ms) windows with quiet pedal-liftoff decay toward 0 kW, backed by 10 Hz (`100 ms`) 2-flag `LampHelper` Binder batching while in **Power** or **Night Drive (Power)** mode (staying 4 Hz otherwise and off while parked).
- **Smooth dip-and-swap calm transitions (`synesthesiad`):** calm **Phase Drift** colour shifts (Fixed or Loudness brightness) now briefly dip brightness, swap RGB cleanly at the ~110 ms trough, and glide back up so distant LIN hue jumps stay smooth while beat-driven modes remain instant.

## 1.0.0

- **First standalone public release of Synesthesia (`dev.lemoyne.synesthesia`)** — compatible with both **HMG-API 1.1.x (`>= 1.1.0`)** and **2.0.x** with zero bytecode hooks.
- **Branding & attribution polish:** added `"by lemoyneiv"` subtitle to the top-left app header (matching FitcamX and Comfort & Startup), dynamic APK version display + *Light Vibes* fork attribution in the `⋮` overflow menu, and standalone README screenshots (`docs/screenshots/`).
- **Dynamic APK version tracking (`lights.sh` & `open.sh`):** read the installed version directly from `mod.json` using pure POSIX `sh` instead of hardcoding `0.9.0`, eliminating redundant `pm install -r` runs on upgrade and NEMESIS Manager launches.
- **Minimal permission footprint:** removed the temporary development screenshot helper (`ScreenshotHelper`, `screenshot.sh`, and external storage permissions).
- **EQ Engine & startup/standby audio hardening (`0.9.1`–`0.9.4`):**
  - Added warm-wake projection settle (`12 s`), parked loopback playback drain, and dormant startup deferral so parked Dark Standby wakes stay completely silent.
  - Added `/dev/eqengine/hold/pid` coordination and playback sample-rate stabilization so `synesthesiad` never contends with EQ Engine's 48 kHz audio switch.
  - Added base-color reread cooldown after `restore_base()` and clean NEMESIS unlist of legacy `light-vibes` on upgrade.

## 0.9.0

- **Rebranded standalone release as Synesthesia (`synesthesia` / `dev.lemoyne.synesthesia`):** moved to its own standalone HMG-API mod ID, daemon (`synesthesiad`), Android package (`dev.lemoyne.synesthesia`), and repository (`lemoyneiv/hmgapi-synesthesia`), eliminating author-key and NEMESIS Package Store collisions with upstream *Light Vibes* while preserving full AGPL-3.0 fork attribution to Kyle ([dibble9012](https://github.com/dibble9012)).
- **Renamed default pitch-to-color preset & mode to Prism:** the built-in spectral-centroid wheel mode and default preset are now displayed as **Prism** in the app (while remaining 100% backward-compatible with `mode=synesthesia` and `mode=prism` in saved presets and overrides).
- **Automatic migration from Light Vibes:** installing Synesthesia over an existing *Light Vibes* installation (via NEMESIS USB, HMG-API Updates, or Wireless ADB) automatically imports saved custom presets, built-in overrides, hidden markers, active preset/settings, and pre-mod factory ambient lamp state (`original_light`) into `/data/hmgapi/persist/synesthesia`, and cleanly retires the legacy `light-vibes` mod, daemon, and APK.

## 0.8.1

- **Fixed Android 4.4 UI crash on rapid preset/tab clicks (`MainActivity`):** kept a single persistent meter socket reader while the app is resumed and made `LocalSocket` strictly thread-local (using an epoch signal for `HistoryView` replay instead of cross-thread `LocalSocket.close()`, eliminating Android 4.4's `jniGetFDFromFileDescriptor` native `SIGSEGV`).
- **Eliminated cold-boot audio contention (`lightvibesd` & `lights.sh`):** added a 35-second cold-boot uptime settle window before spawning `LampHelper`, reading `logcat`, polling HEV telemetry, or opening ALSA `pcmC0D2c` loopback; cached a `.apk-0.8.1` verification stamp so normal boots skip `dumpsys package`; halved worst-case `read_lamp()` `logcat` spawns; and replaced permanent `helper_failed` latching on startup timeout with a 6 s timeout + 15 s retry cooldown.

## 0.8.0

### Zero-fork Binder telemetry & parked standby
- **Zero-fork EV telemetry (`LampHelper`):** moved 4 Hz motor power, regen, odometer, climate draw and efficiency queries off `/system/bin/service` subprocesses and into `LampHelper`'s cached `com.hkmc.micom.hev` Binder connection as a single batched IPC call—eliminating ~72,000 process forks per hour while driving.
- **Parked & Dark Standby awareness (`@hmgapi-vehicle`):** `lightvibesd` now tracks `power` and `parked` from HMG-API's vehicle service. Music modes keep reacting in accessory/delay power (`adm` / `logic_on`) until the driver opens the door, then automatically restore the base lamp colour, switch off ALSA loopback, flush drive history, and shut down `LampHelper` (~38 MB RAM freed) during parked/Home Wi-Fi Dark Standby.
- **HMG-API ambient-light lock integration:** honours HMG-API's **Allow mods to control ambient lighting** toggle (`block_ambient_light`), releasing the lamp and standing by cleanly whenever blocked.

### Faster response & lower CPU
- **14× faster lamp readback:** adaptive early polling (`25 ms` initial check instead of a fixed `400 ms` wait) cuts music takeover, LED test steps and live stock colour captures from ~400 ms to ~25–30 ms.
- **Precomputed DSP & zero-audio fast path:** precomputed static 2048-point FFT bit-reversal/twiddle tables, Synesthesia pink-noise/log-octave tables, and a digital-silence fast path bypass the 2048-point FFT while audio is paused, while checking mixer readback (`get_loopback()`) before touching the ALSA loopback switch.

### Standalone upgrade & UI polish
- **Persistent preset & settings vault (`/data/hmgapi/persist/light-vibes`):** automatically backs up and restores custom presets, built-in overrides, hidden markers, and active settings across APK reinstalls and author-key migrations, with atomic `.writing` lock coordination between the app and daemon.
- **Universal Gen5W NEMESIS packaging:** removed legacy `/system/onebin` region lockouts so standalone NEMESIS USB sticks install cleanly on all Gen5W models (including US Hyundai Ioniq 5), and added PKCS#12 (`.p12`) signing support alongside DER author keys.
- **Live meter polish:** enabled live speed/power `Now:` badge updates on the **Night Drive** Color tab and eliminated 2-second meter socket reconnect churn while music is paused.

## 0.7.0

### Authors
- Co-authored by **Kyle ([dibble9012](https://github.com/dibble9012))** and **[lemoyneiv](https://github.com/lemoyneiv)**.

### Material Design 3 interface & presets
- Full **Material Design 3** split-pane interface tailored for wide 1280×480 Gen5W screens in both Day and Night themes, replacing the tall mode button grid with a compact single-row header, categorized **Mode** sheet, segmented tabs, and M3 Expressive sliders.
- **Synesthesia** is now the default preset, alongside **Phase Pulse**, **Phase Drift**, **Duet**, **Ember**, **Night Drive**, **Lively**, **Bold Flash**, **Epic**, **Glow**, **Speed**, **Power** and **Efficiency**.
- Integrated the live **Current Drive** telemetry graph directly into the Material 3 **Tuning** tab for **Speed**, **Power**, **Efficiency** and **Night Drive**.

### New music & hybrid modes
- **Synesthesia:** maps continuous log-frequency spectral centroid (55 Hz–8 kHz) directly around the vivid colour ring, with a live **Color wheel rotation** slider.
- **Phase Drift & Phase Pulse:** steps cleanly through curated mood palettes (**Forest & Aurora**, **Cyberpunk**, **Sunset**, **Ocean Deep**) or the **Full Wheel** every **Beats per color** (`2–16` beats), with optional beat-pulse brightness.
- **Duet:** smooth midrange/vocal **Melody Bed** punctuated by crisp **Beat Accent** flashes in the 180° complementary colour (or any picked colour), with an optional beat-synced **Pair walk** (`Off`, `every beat`, or `2–16 beats`).
- **Ember:** thermal beat flares with snare/clap transient sparks (250 Hz–8 kHz) re-igniting cooling embers across **Fire**, **Plasma** or **Aurora** gradients.
- **Night Drive:** fuses EV telemetry (**Motor Power & Regen** or **Vehicle Speed**) for colour with music beat-pulsing brightness, cruising calmly at your telemetry colour when playback pauses.

### Hyundai `0x01xx` stock mood palette & audio DSP
- Added all 10 official Hyundai `0x01xx` mood-theme stock colours—including Healing Forest emerald green, Mindful Teal, Ocean Blue, Marigold Gold, Vivid Orchid and Dream Purple—tested live on the Hyundai Ioniq 5, plus hue-aware vivid swatch filtering on both Kia and Hyundai.
- Zero-lag time-domain bandpass beat onset detection, 115 ms minimum Spectrum dwell (preventing LIN lamp mid-fade mud), full `0–10` brightness floor (where `0` blacks out between hits), **Beat pulse** brightness envelope, and 3-band **Auto BPM** tempo tracking with CarPlay track-skip silence reset.
- RAM-buffered 20-second USB audio/CSV tuning captures (`Light Vibes tuning/`) for zero light jitter during recording.

### USB LED testing & stock color capture
- Redesigned **LED testing & color capture** (`⋮ > LED testing & color capture`) as a two-card local USB tool (`Light Vibes reports/`):
  - **15-second LED & brightness test** with live step tracking, on-screen diagnosis, and direct **Save to USB**.
  - **Capture current** and 1 Hz **Auto-capture** for logging live 16-bit RGB + hex values (`captured-colors.txt`) while tapping swatches in the car's Ambient Light settings or cycling Drive Modes.

## 0.6.3

- **Kia Niro EV (2023)** is now listed as compatible in the NEMESIS Package Store, and uses the Kia colours.
- **Current Drive graph** on the Speed, Power and Efficiency **Tuning** tabs: the drive so far, drawn in the
  colour the ambient light had, or would have had, at each moment with your current colours and range. It
  updates live, every second, while the page is open, and recolours as you move the range. Light Vibes records
  speed, power and efficiency while the car is on, whatever mode you use.

## 0.6.0

### New cars
- **Hyundai Ioniq 5 and Ioniq 6** (US Gen5W), alongside the Kia EV6. Light Vibes detects the car and
  uses its own 64 factory ambient colours, which differ between Kia and Hyundai. Thanks to
  [lemoyneiv](https://github.com/lemoyneiv).
- **Launch from NEMESIS Manager:** tapping **Launch** on Light Vibes opens the app directly, also on cars
  without the home screen tile, such as the Ioniq 6.

### New modes
- **Power:** the light follows the total power the motors are using, with separate colours for regen,
  zero and full power.
- **Efficiency:** the light follows mi/kWh (or km/kWh), based on the **Current Trip** or the **Car
  Average** the cluster shows.
- **Speed** gets the same new look, and follows the head unit's miles or kilometres setting.

### Pulse
- A **Pulse** card shows the colour in use, and the picker ends with **Drive Mode**: the car's own
  drive-mode colours, which change live with Eco, Normal and Sport while the music plays.
- Picking Drive Mode turns on the car's **Link to Drive Mode** setting, and any other colour turns it
  off, so the colour shows. Colour changes apply instantly.
- **Set as ambient light color** makes the picked colour your car's own ambient colour.

### Your settings stay yours
- When Light Vibes is turned on, it keeps a copy of your ambient light settings (colour, brightness,
  Dimmed in Dark, Link to Drive Mode). They come back when it's turned off, uninstalled or updated.

### Faster, tighter response
- Lights react to the music sooner: twice as many analysis steps a second, an instant response to
  beats, and lamp commands sent through a helper that stays connected instead of starting a new
  command each time.
- **Fastest light change** now goes down to 50 ms, and the built-in presets are quicker.

### Easier to use
- Every mode has **Color**, **Brightness** and **Tuning** tabs.
- New brightness choices: **Follow the music** (with **Average loudness** or **Flash on beat**) or a
  **Fixed level**, and the car's **Dimmed in Dark** on every mode.
- One slider with two handles for each range (speed, power, efficiency, brightness).
- The app follows the head unit's light and dark themes.
- Switching presets with unsaved changes asks whether to save, save as new, or discard. Presets can
  have any name.

### Help and feedback
- **Report a problem** runs a lamp test while you watch, lists each command live, and gives a code
  you scan to open a filled-in GitHub issue. **Test again** runs it once more.
- **Feedback** gives a code for suggesting an idea on GitHub.

## 0.5.0

- First release: Spectrum, Beat and Pulse music modes, Speed mode, presets, and a live meter.
