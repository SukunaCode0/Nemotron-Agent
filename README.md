# Nemotron Assistant (Android + Termux + OpenCode V2)

Personal Android assistant that talks to OpenCode V2 running in Termux on the same phone, with NVIDIA NIM (Nemotron 3 Ultra 550B A55B) as the model.

## Build
GitHub Actions on this repo builds `app-debug.apk` on every push. Download it from the **Actions** tab → latest run → **Artifacts** → `nemotron-assistant-apk`.

To build locally: open `app/` in Android Studio (or `gradle assembleDebug` with JDK 17 + Android SDK 35).

## One-time setup on the phone
1. In Termux, run `bash termux/setup.sh` (sets `NVIDIA_API_KEY`, installs OpenCode V2, starts the server on port 4096).
   You can also enter or change your NVIDIA NIM key and model later from **Settings → NVIDIA NIM** in the app; the app sends it to a local-only Termux config helper (`termux/nim-config-server.js`, 127.0.0.1:4097) which updates `~/.config/opencode/nvidia.key` and `opencode.jsonc` and restarts the OpenCode service. The key never goes to GitHub or into the chat.
2. Run `opencode pair` in Termux and copy the printed link (e.g. `http://127.0.0.1:49374/auth/connect/...`).
3. Open the app: on the sign-in screen, paste that link and tap **Connect**. The app derives the server URL and exchanges the one-time code for the token itself. (Manual URL + token entry is available under Advanced or Settings.)
4. Tap the star icon to choose this app as the default assistant, then long-press Home — the full app opens directly (no Picture-in-Picture).

## What the app does
- Modern dark UI with a pair-link sign-in screen, voice orb, chat bubbles, and live "Agent tasks" card.
- Voice input (Android SpeechRecognizer) and spoken replies (TextToSpeech, toggleable).
- Text input and editable prompt fallback.
- Live timeline of agent steps described in plain English ("Reading notes.md", "Running ...") from `/api/event` SSE, plus short plain-language narration from the agent itself.
- Approve / always allow / reject tool permission requests from the phone.
- Stop button (`/api/session/{id}/interrupt`) and new-session button.
- Settings are stored only in this app's private SharedPreferences on the device.

## Network
Termux and the app run on the same phone, so `http://127.0.0.1:4096` works without any LAN access. Cleartext HTTP is enabled in the manifest for this reason; do not use the server on untrusted networks without the password/pairing token.
