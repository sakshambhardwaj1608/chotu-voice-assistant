# Chotu AI Agent v2.0 (Android)

Ultra-lightweight, fast offline-first Android AI Assistant + Hybrid Wispr-Flow Voice & QWERTY Keyboard powered by **KingNish/Chotu-TTS-v0.3** (`0.97 MB` INT8 ONNX).

## Download APK Directly on Your Phone
- **[chotu-ai-universal.apk (30 MB) — Recommended (Works on ALL Android 7.0+ phones)](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-universal.apk)**
- **[chotu-ai-arm64.apk (9.8 MB) — Ultra-Tiny 64-bit Only](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-arm64.apk)**
- **[chotu-ai-armv7.apk (9.3 MB) — 32-bit Phones](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-armv7.apk)**

## Features
- **Chotu-TTS v0.3 (`0.97 MB` ONNX)**: Real-time streaming English TTS (`24 kHz`, ~5ms TTFA) running on-device via `onnxruntime-android` + `89,363`-word offline Misaki IPA dictionary + Android Hindi (`hi-IN`) fallback.
- **Hybrid Wispr-Flow Voice + Full QWERTY Keyboard (`VoiceKeyboardService`)**:
  - Clean dictation with filler removal & spoken punctuation
  - 1-Tap switch between `🎙 Voice Flow` and `⌨ QWERTY Keys`
  - `✨ Fix Text` button, 1-tap Quick Replies, and inline `🤖 Agent Mode`
- **Bilingual Offline AI Agent (`ChotuAgentBrain`)**:
  - **WhatsApp Auto-Send** via `AccessibilityService` + Contact lookup
  - **YouTube Search/Play** (*"YouTube pe lo-fi music chalao"*)
  - **Google Maps Navigation** (*"Maps pe nearest petrol pump dikhao"*)
  - **Offline Voice Notes** (*"Note likho ..."*, *"Mere notes dikhao"*)
  - **Device Control**: Volume Up/Down/Mute, Media Play/Pause/Next, Camera/Selfie, Flashlight, Wi-Fi/Bluetooth Settings, Alarm/Timer, Battery %, SMS, Calls
  - **Screen Agent**: Back, Home, Screenshot, Read Visible Screen Text
  - **Quick Math & Percentage Calculator** (*"1200 ka 18 percent kitna hota hai"*)
- **Quick Settings Tile** (`Chotu AI` in notification shade) & **Floating Assistant Bubble**
- **1-Tap Offline Model Manager** (optional Whisper Tiny & FunctionGemma 270M downloads)
