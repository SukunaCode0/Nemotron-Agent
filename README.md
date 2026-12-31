# Nemotron Assistant (Android + Termux + OpenCode V2)

Personal Android assistant that talks to OpenCode V2 running in Termux on the same phone, with NVIDIA NIM (Nemotron 3 Ultra 550B A55B) as the model.

## Build
GitHub Actions on this repo builds `app-debug.apk` on every push. Download it from the **Actions** tab → latest run → **Artifacts** → `nemotron-assistant-apk`.

To build locally: open `app/` in Android Studio (or `gradle assembleDebug` with JDK 17 + Android SDK 35).

## One-time setup on the phone
1. In Termux, run `bash termux/setup.sh` (sets `NVIDIA_API_KEY`, installs OpenCode V2, starts the server on port 4096).
2. Run `opencode pair` in Termux and copy the printed link (e.g. `http://127.0.0.1:49374/auth/connect/...`).
3. In the app, open **Settings**, paste that link into **Connect with pair link**, and tap **Connect with pair link**. The app derives the server URL and exchanges the one-time code for the token itself. (Manual URL + token entry is still available under Advanced.)
4. Tap **Set as assistant** and choose this app as the default assistant, then long-press Home.

## What the app does
- Modern dark UI with a pair-link sign-in screen, voice orb, chat bubbles, and live "Agent tasks" card.
- Voice input (Android SpeechRecognizer) and spoken replies (TextToSpeech, toggleable).
- Text input and editable prompt fallback.
- Live timeline of OpenCode steps and tools (`session.step.*`, `session.tool.*` via `/api/event` SSE).
- Approve / always allow / reject tool permission requests from the phone.
- Stop button (`/api/session/{id}/interrupt`) and new-session button.
- Settings are stored only in this app's private SharedPreferences on the device.

## Network
Termux and the app run on the same phone, so `http://127.0.0.1:4096` works without any LAN access. Cleartext HTTP is enabled in the manifest for this reason; do not use the server on untrusted networks without the password/pairing token.
