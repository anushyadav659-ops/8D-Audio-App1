# 7000D Audio — Android App (Kotlin)

Standalone Android port using **MediaProjection + AudioPlaybackCaptureConfiguration** (Android 10+ / API 29+) with the exact 5-mode zero-slider DSP engine:

- **7000D LAYERED** *(default flagship)*: Pure Mid/Side dual counter-rotation (`Mid` vocals: `6.5s` sine `±0.95`; `Side` background music: `4.8s` opposite cosine `±1.0`; NO Haas delay), `-3 dB` pre-gain pad, `+3.5 dB` low-shelf deep sub-bass at `68 Hz`, `-1.5 dB` de-harsh dip at `3.5 kHz`, `6.5%` wet short-tail damped reverb (`20 ms` pre-delay, LPF `5.5 kHz`), and `-1.0 dBFS` lookahead peak limiter.
- **8D HALL**: Stereo focus (`0.30`), `10s` sine orbit, `0–1.2 ms` Haas delay, rear high-shelf shadow, `30%` wet warm hall reverb, `+3.5 dB` bass at `70 Hz`, `-2.0 dB` dip at `3.5 kHz`, `-1.0 dBFS` limiter.
- **3D THEATER**: No spinning, Mid/Side widening (`1.65`), `22%` wet dark theater reverb (`3.2 kHz` LPF), `+4.0 dB` sub-bass at `68 Hz`, `+1.5 dB` vocal clarity at `2.5 kHz`, `-1.0 dBFS` limiter.
- **OLD SONG REMASTER**: No spinning, light Mid/Side widening (`1.25`), `12%` wet warm room reverb, `+4.5 dB` bass at `75 Hz`, `-1.5 dB` dip at `3.5 kHz`, `+2.0 dB` air high-shelf at `8 kHz`, `-1.0 dBFS` limiter.
- **OFF**: Stops playback capture cleanly and releases `AudioRecord`, `AudioTrack`, and `MediaProjection`.

## Build the Installable `.apk` Without Android Studio (GitHub Actions)

1. Create a new GitHub repository and push **all contents of this folder** (`8D_Audio_Project_APK`, including `.github/workflows/build-apk.yml`).
2. Open the **Actions** tab in GitHub — the **Build Android APK** workflow runs automatically (or click **Run workflow**).
3. Download the **7000D-Audio-APK** artifact, unzip it, and install `app-debug.apk` on your Android 10+ phone.

## Notes

- Uses `excludeUid(Process.myUid())` so the app never captures its own output or creates a feedback loop.
- Apps that explicitly opt out of Android's `AudioPlaybackCapture` (e.g., certain DRM streams) cannot be captured by third-party apps on unrooted Android.
- Strictly minimal dark mode UI with **5 buttons and zero sliders**.
