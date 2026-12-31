# Telegram TinyASR (Built In & Ready Offline)

**WhisperKey** ships with Telegram's official **TinyASR** (`github.com/dkaraush/tinyasr`, Apache 2.0) **already bundled inside the APK**—zero setup, zero GitHub Actions, zero internet permission required:

- `app/src/main/assets/tinyasr/tinyasr.wasm` (866 KB) — official WebAssembly SIMD128 INT4 runtime.
- `app/src/main/assets/tinyasr/silero_vad.onnx.gz` (1.9 MB) — bundled Silero Voice Activity Detection.
- `app/src/main/assets/tinyasr/en-ru-uk.tzf.gz` (31.8 MB) — bundled English, Russian & Ukrainian INT4 Zipformer pack.
- `app/src/main/assets/tinyasr/LICENSE` — Apache 2.0 license notice.

## How It Runs 100% Offline

1. `TinyAsrEngine` runs the bundled `tinyasr.wasm` inside a zero-network headless Android `WebView` (`blockNetworkLoads = true`) serving local files strictly via `shouldInterceptRequest`.
2. Microphone audio (`16 kHz` mono PCM-16) is captured directly by Android `AudioRecord`—reliable inside both the **Flow** playground and the system-wide **WhisperKey Voice** keyboard (`InputMethodService`).
3. One shared model instance stays warm in RAM across the entire process via `AppContainer`.

## Adding More Languages (Optional)

Download any extra `.tzf.gz` pack (~30–38 MiB) from `huggingface.co/TelegramMessenger/TinyASR`, put it on your phone, and tap **WhisperKey → Settings → Telegram TinyASR (INT4) → Add Language Pack**.

## Optional Native ARM64 JNI Build

For native C-API/NEON compilation instead of WASM SIMD128, see `scripts/build_tinyasr_android.sh`, `native/tinyasr_android/`, and `.github/workflows/build-tinyasr-apk.yml`.
