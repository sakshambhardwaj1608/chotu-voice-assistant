# Chotu AI Agent v3.0.0 (Hey Chotu Wake Word + Google AI Edge Gallery)

Modern Android AI Assistant + Background **"Hey Chotu"** Wake Word + **Google AI Edge LiteRT-LM (`0.16.1`)** + **Chotu-TTS v0.3** (`0.97 MB` ONNX) + **Wispr-Flow Voice & QWERTY Keyboard**.

## Download APK Directly on Your Phone
- **[chotu-ai-arm64.apk (62 MB) — Recommended for Modern Realme/Oppo/OnePlus/Vivo/Samsung/Xiaomi](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-arm64.apk)**
- **[chotu-ai-armv7.apk (53 MB) — For 32-bit Android Devices](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-armv7.apk)**

## What's New in v3.0.0
- **Always-On Background `"Hey Chotu"` Wake Service (`ChotuWakeService`) + Google-Assistant Popup (`WakeAssistantActivity`)**: Toggle `"Hey Chotu"` ON in the top header. Runs in background with <3% CPU via Vosk keyword spotting and pops up over any app when you say *"Hey Chotu"*.
- **Smart Auto Voice Recognition + Phonetic Normalizer**: Uses high-accuracy System/Google Speech with seamless **Offline Vosk** fallback, plus fixes Indian-English speech quirks (*"open flash light"*, *"open what's up"*, *"hey chotu ..."*).
- **Google AI Edge Gallery System (`LiteRtAgentEngine`)**: Integrated `com.google.ai.edge.litertlm:litertlm-android:0.16.1` with `@Tool` Mobile Actions (`openApp`, `toggleFlashlight`, `sendWhatsAppMessage`, `webSearch`, `saveNote`, `getBatteryLevel`), 1-tap **Qwen3-0.6B** download, **Prompt Lab**, and **Audio Scribe**.
- **Modern Material 3 Dark Glassmorphic UI**: 4 clean tabs (`Assistant` | `Gallery` | `Scribe` | `Setup`) with pulsing voice orb and chat bubbles.
