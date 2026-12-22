# Chotu AI Agent (Android)

Lightweight, fast offline-first Android AI Assistant + Wispr-Flow-style Voice Keyboard powered by **KingNish/Chotu-TTS-v0.3** (0.97 MB INT8 ONNX).

## Features
- **Chotu-TTS v0.3 (`0.97 MB` ONNX)**: Real-time streaming English TTS (`24 kHz`, ~5ms TTFA) running on-device via `onnxruntime-android` + `89,363`-word offline Misaki IPA dictionary (`en_ipa_dict.tsv`) + Android System TTS (`hi-IN`) fallback for Hindi.
- **Wispr-Flow Style Voice Keyboard (`VoiceKeyboardService`)**: Works in any Android app, removes filler words (`uh`, `umm`), handles spoken punctuation (`comma`, `full stop`, `new line`), auto-capitalizes, and supports inline **Agent Mode**.
- **Bilingual Offline AI Agent (`ChotuAgentBrain`)**: Understands English, Hinglish, and Hindi voice commands:
  - WhatsApp messaging with contact lookup & hands-free **AccessibilityService Auto-Send**
  - Launching installed apps (`Open YouTube`, `Instagram chalao`, etc.)
  - Web browsing & Google search
  - Phone calls, alarms, timers, flashlight, system settings, quick math & time
- **Floating Quick-Assist Bubble** & **Modular 1-Tap Model Manager** (optional Whisper Tiny ONNX & FunctionGemma 270M downloads).

## Quick Setup on Android
1. Download directly on your Android phone:
   - **[chotu-ai-arm64.apk (26 MB)](https://github.com/sakshambhardwaj1608/chotu-voice-assistant/raw/main/apk/chotu-ai-arm64.apk)** *(Recommended for modern Android phones)*
   - **[chotu-ai-armv7.apk (21 MB)](https://github.com/sakshambhardwaj1608/chotu-voice-assistant/raw/main/apk/chotu-ai-armv7.apk)** *(For older 32-bit Android phones)*
2. Open **Chotu AI** -> tap **1. Permissions** (Mic, Contacts, Phone).
3. Tap **2. Voice Keyboard** -> enable **Chotu Voice Keyboard (Wispr Flow)**.
4. Tap **3. WhatsApp Agent** -> enable **Chotu AI WhatsApp & Agent** under Accessibility Settings.
5. (Optional) Tap **4. Floating Bubble** for an always-available quick mic button.
