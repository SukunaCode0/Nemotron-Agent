# Nemotron Assistant (Android + Termux + OpenCode V2)

Personal Android assistant that talks to OpenCode V2 running in Termux on the same phone, with NVIDIA NIM (Nemotron 3 Ultra 550B A55B) as the model.

## Build
GitHub Actions on this repo builds `app-debug.apk` on every push. Download it from the **Actions** tab → latest run → **Artifacts** → `nemotron-assistant-apk`.

To build locally: open `app/` in Android Studio (or `gradle assembleDebug` with JDK 17 + Android SDK 35).

## One-time setup on the phone
1. In Termux, run `bash termux/setup.sh` (sets `NVIDIA_API_KEY`, installs OpenCode V2, starts the server on port 4096).
   To change the NVIDIA key later, re-run `bash termux/setup.sh`. The key never goes to GitHub or into the chat.
2. Run `opencode pair --remote --yes` in Termux (or `opencode pair --remote` to see the consent prompt first) and copy the printed `https://…/auth/connect/…` link. This uses OpenCode's encrypted OpenTunnel to reach the server; no LAN setup needed.
3. Open the app: on the sign-in screen, paste that link and tap **Connect**. The app exchanges the one-time code for a token and uses local `http://127.0.0.1:4096` when Termux is on this phone (otherwise the tunnel URL). Manual URL + token entry remains under Advanced.
4. Open **Settings → Provider** and choose **NVIDIA NIM** / the Nemotron model. The app sets the model per session via OpenCode's API — no config file edits, helper, or service restarts.
5. Optional: run the updated `bash termux/setup.sh` once more to create `~/device-control.sh`. Then in the app open **Settings → Device control → Enable** and allow the Accessibility service if you want Nemotron to open apps, tap buttons, type text, and press Home/Back on your command. It only acts when you explicitly ask.
6. Tap the star icon to choose this app as the default assistant, then long-press Home — the app floats as a translucent overlay over whatever app was open (dimmed background; tap outside, Back, or the X to dismiss). Opening from the launcher icon still shows the full app. No `SYSTEM_ALERT_WINDOW` permission or Picture-in-Picture is needed.

## What the app does
- Modern dark UI with a pair-link sign-in screen, voice orb, chat bubbles, and live "Agent tasks" card.
- Voice input (Android SpeechRecognizer). No TTS — replies are displayed, never spoken aloud.
- Markdown replies: headings, **bold**, *italic*, ~~strike~~, `inline code`, fenced code blocks with Copy, bullet/numbered/task lists, blockquotes, tables, horizontal rules, and clickable links.
- Text input and editable prompt fallback.
- Live timeline of agent steps described in plain English ("Reading notes.md", "Running ...") from `/api/event` SSE, plus short plain-language narration from the agent itself.
- Approve / always allow / reject tool permission requests from the phone.
- Stop button (`/api/session/{id}/interrupt`) and new-session button.
- **Emergency stop**: the red STOP button in the header (and full-width red bar while working) immediately blocks any pending device actions and interrupts the agent.
- **Optional device control**: an opt-in Android AccessibilityService lets the agent run `~/device-control.sh` commands (`open <app>`, `home`, `back`, `recents`, `tap_text`, `type`, `tap`, `swipe`, `stop`) only when you ask it to.
- Connection fallback: keeps your remote pair link saved and automatically switches between local `127.0.0.1:4096` and that link if Termux's OpenCode service stops.
- Settings are stored only in this app's private SharedPreferences on the device.

## Network
Termux and the app run on the same phone, so `http://127.0.0.1:4096` works without any LAN access. Cleartext HTTP is enabled in the manifest for this reason; do not use the server on untrusted networks without the password/pairing token.

`opencode pair --remote` enables OpenTunnel remote access on the Termux service (traffic is end-to-end encrypted, and the one-time link grants a session token). The pair link is single-use and expires; the resulting token is stored only in this app's private SharedPreferences.
