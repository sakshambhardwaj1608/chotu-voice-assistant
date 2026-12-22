# Chotu AI Agent v2.2.0 (100% Standalone Offline)

Ultra-lightweight offline Android AI Assistant + Hybrid Wispr-Flow Voice & QWERTY Keyboard powered by **KingNish/Chotu-TTS-v0.3** (`0.97 MB` ONNX) and **Vosk Indian English Offline STT** (`37 MB`, zero Google dependency).

## Download APK Directly on Your Phone
- **[chotu-ai-arm64.apk (49 MB) — Recommended for Modern Realme/Oppo/OnePlus/Vivo/Samsung/Xiaomi](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-arm64.apk)**
- **[chotu-ai-universal.apk (79 MB) — All Android 6.0+ Devices (32-bit & 64-bit)](https://raw.githubusercontent.com/sakshambhardwaj1608/chotu-voice-assistant/main/apk/chotu-ai-universal.apk)**

## What's Fixed in v2.2.0
- **100% Offline Standalone Speech-to-Text (`VoskModelManager` + `OfflineSpeechManager`)**: Works directly via `AudioRecord` with bundled Indian English model (`vosk-model-small-en-in-0.4`) — works even in Airplane Mode and on Realme/Oppo/OnePlus/Vivo phones without needing Google Speech offline packs!
- **1-Tap Offline Hindi STT**: Download `vosk-model-small-hi-0.22` (`~44 MB`) directly inside **Models ⚙**.
- **Chotu-TTS v0.3 Audio Fix**: Uses `AudioAttributes.USAGE_MEDIA`, blocking PCM write, buffer drain, and instant System TTS fallback if needed, with live audio status in chat log.
- **Hybrid Wispr-Flow + QWERTY Keyboard**: Instant dictation cleanup (`✨ Fix Text`), Quick Replies, 1-tap `⌨ Keys` toggle, and inline `🤖 Agent` mode.
