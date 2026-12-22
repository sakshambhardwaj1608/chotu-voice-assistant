# Nova AI v4.0.0 (Background "Hello Nova" + Agentic Scheduler + Google LiteRT-LM)

Minimal, fast Android AI Voice Assistant + Wispr-Flow Voice Keyboard powered by **Google AI Edge LiteRT-LM (`0.16.1`)**, **Chotu-TTS v0.3** (`0.97 MB` ONNX), and **Vosk Offline STT**.

## Download APK Directly on Your Phone (Oppo A78 5G / Android 7.0+)
- **[nova-ai-arm64.apk (62 MB) — Recommended for Oppo A78 5G & Modern 64-bit Phones](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/nova-ai-arm64.apk)**
- **[nova-ai-armv7.apk (53 MB) — For 32-bit Android Phones](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/nova-ai-armv7.apk)**

## What's Fixed & Added in v4.0.0
- **Unique Wake Word (`"Hello Nova"` / `"Okay Nova"` / `"Nova"`)**: Verified inside Vosk `Gr.fst` vocabulary; triggers Google-Assistant-style translucent popup over any app.
- **Mic & Android 14 Crash Fixes**: Added `FOREGROUND_SERVICE_TYPE_MICROPHONE` on Foreground Services, global crash guard, and full `try/catch(Throwable)` around `SpeechRecognizer` + `Vosk`.
- **Background Model Downloader & Auto-Load (`ModelDownloadService`)**: Downloads `Qwen3-0.6B (.litertlm)` or `Hindi Vosk` in background with live notification progress, prevents duplicate downloads, and auto-loads into singleton `LiteRtAgentEngine`.
- **Minimal Single-Screen UI**: Clean voice-first screen with centered glowing Voice Orb, `Hello Nova` toggle, and tucked-away `⚙` Settings.
- **Agentic Mode + Task Scheduler (`AgentScheduler`)**: Schedule delayed/daily voice reminders, WhatsApp messages, or app launches, plus multi-step chained commands (*"Open flashlight and open WhatsApp"*).
