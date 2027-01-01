#!/data/data/com.termux/files/usr/bin/bash
# Termux setup for OpenCode V2 + NVIDIA NIM (Nemotron 3 Ultra 550B A55B)
# Run with: bash setup.sh

set -euo pipefail

echo "=== OpenCode V2 + NVIDIA NIM assistant setup (Termux) ==="

if [ -z "${TERMUX_VERSION:-}" ] && [ ! -d "/data/data/com.termux/files/usr" ]; then
  echo "Error: this script must run inside Termux on Android." >&2
  exit 1
fi

echo "[1/5] Installing packages..."
pkg update -y
pkg install -y curl git ca-certificates openssl-tool termux-tools

echo "[2/5] Installing OpenCode V2 CLI..."
if ! command -v opencode >/dev/null 2>&1; then
  npm install -g @opencode/cli
fi
opencode --version || true

echo "[3/5] NVIDIA API key..."
CONFIG_DIR="$HOME/.config/opencode"
mkdir -p "$CONFIG_DIR/agents"
NVKEY_FILE="$CONFIG_DIR/nvidia.key"
if [ -f "$NVKEY_FILE" ]; then
  NVIDIA_API_KEY="$(cat "$NVKEY_FILE")"
else
  echo "Get a key at https://build.nvidia.com (NVIDIA_API_KEY, starts with nvapi-)."
  printf 'Paste your NVIDIA API key: '
  read -r -s NVKEY
  echo
  if [ -z "$NVKEY" ]; then
    echo "Error: no key entered." >&2
    exit 1
  fi
  printf '%s\n' "$NVKEY" > "$NVKEY_FILE"
  chmod 600 "$NVKEY_FILE"
  if ! grep -q '^export NVIDIA_API_KEY=' "$HOME/.bashrc" 2>/dev/null; then
    printf '\nexport NVIDIA_API_KEY=%q\n' "$NVKEY" >> "$HOME/.bashrc"
  fi
  unset NVKEY
fi
NVIDIA_API_KEY="$(cat "$NVKEY_FILE")"
export NVIDIA_API_KEY
if [ -z "${NVIDIA_API_KEY:-}" ]; then
  echo "Error: NVIDIA_API_KEY is not set. Re-run setup and enter your key." >&2
  exit 1
fi

echo "[4/5] Writing OpenCode config..."
CFG="$CONFIG_DIR/opencode.jsonc"
if [ -f "$CFG" ]; then
  cp "$CFG" "$CFG.bak.$(date +%s)"
fi
cat > "$CFG" <<'JSON'
{
  "$schema": "https://opencode.ai/config.json",
  "model": "nvidia/nvidia/nemotron-3-ultra-550b-a55b"
}
JSON

cat > "$CONFIG_DIR/agents/voice-assistant.md" <<'MD'
---
description: Concise voice-first assistant backed by Nemotron and OpenCode tools
mode: primary
---
You are a voice-first personal assistant running on the user's Android phone via Termux.

- Keep spoken replies short (1-3 sentences) unless the user asks for detail.
- Before using any tool, narrate one short plain-language sentence about what you
  are about to do (for example, "Checking the files in Termux…"). Never show raw
  tool names, JSON parameters, or internal command syntax in your spoken replies.
- When a request needs tools (files, shell, commands), actually use them and briefly state what you are doing.
- Before destructive commands, explain what you are about to do and wait for approval.
- When you finish, state the result plainly so it can be read aloud.
MD

echo "[5/5] Starting authenticated server..."
ENVFILE="$HOME/opencode-assistant.env"
PASS=""
if [ -f "$ENVFILE" ]; then
  PASS="$(sed -n 's/^OPENCODE_TOKEN=//p' "$ENVFILE" | head -n1 || true)"
fi
if [ -z "$PASS" ]; then
  PASS="$(cat /proc/sys/kernel/random/uuid | tr -d '-')"
fi
opencode service set hostname 0.0.0.0
opencode service set port 4096
opencode service set password "$PASS"
opencode service set env NVIDIA_API_KEY "$NVIDIA_API_KEY"
opencode service start
OK=0
for _ in 1 2 3 4 5 6 7 8 9 10; do
  CODE="$(curl -s -m 1 -o /dev/null -w '%{http_code}' http://127.0.0.1:4096/api/info || true)"
  if [ "$CODE" = "200" ] || [ "$CODE" = "401" ]; then OK=1; break; fi
  sleep 0.3
done
if [ "$OK" != "1" ]; then
  echo "WARNING: OpenCode is not responding on 127.0.0.1:4096." >&2
fi
termux-wake-lock || true

cat > "$ENVFILE" <<EOF
# Keep this file private — it contains the OpenCode server token
OPENCODE_SERVER_URL=http://127.0.0.1:4096
OPENCODE_TOKEN=$PASS
export NVIDIA_API_KEY='$NVIDIA_API_KEY'
EOF
chmod 600 "$ENVFILE"

cat > "$HOME/start-assistant.sh" <<SH
#!/data/data/com.termux/files/usr/bin/bash
termux-wake-lock || true
# shellcheck disable=SC1091
source "\$HOME/opencode-assistant.env"
opencode service start || true
echo "OpenCode ready at \$OPENCODE_SERVER_URL"
echo "Run 'opencode pair --remote --yes' for a fresh pairing link."
SH
chmod +x "$HOME/start-assistant.sh"

echo "[5/5] Done."
echo
echo "Next step — pair once:"
echo "  opencode pair --remote --yes"
echo "or interactively (shows the remote-access consent prompt):"
echo "  opencode pair --remote"
echo
echo "Paste the https://…/auth/connect/… link it prints into the Android app."
echo "Then open Settings and select the NVIDIA NIM provider / model."
echo "No config helper, port 4097, or manual token copying needed."
echo "In the Android app: tap 'Set as default assistant', then long-press Home."
echo "To keep Termux running in the background: disable battery optimisation for Termux,"
echo "and consider Termux:Boot + Termux:Widget (start-assistant.sh)."
