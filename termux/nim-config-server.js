#!/data/data/com.termux/files/usr/bin/node
// Local-only config helper for the Nemotron Android assistant.
// Validates the caller's Authorization header against the running OpenCode
// server, then writes the NVIDIA NIM key + model into Termux's OpenCode config
// and restarts the service. Binds to 127.0.0.1 only. Never logs the key.
const http = require("http");
const fs = require("fs");
const path = require("path");
const { spawn } = require("child_process");

const HOME = process.env.HOME || "/data/data/com.termux/files/home";
const CONFIG = path.join(HOME, ".config/opencode");
const CFG = path.join(CONFIG, "opencode.jsonc");
const KEYFILE = path.join(CONFIG, "nvidia.key");
const ENVFILE = path.join(HOME, "opencode-assistant.env");
const OPENCODE = "http://127.0.0.1:4096";
const PORT = 4097;
const DEFAULT_MODEL = "nvidia/nemotron-3-ultra-550b-a55b";

function send(res, code, obj) {
  res.writeHead(code, { "Content-Type": "application/json", "Cache-Control": "no-store" });
  res.end(JSON.stringify(obj));
}

function authorized(req) {
  return new Promise((resolve) => {
    const auth = req.headers["authorization"] || "";
    const check = http.get(OPENCODE + "/api/info", { headers: { Authorization: auth } }, (r) => {
      r.resume();
      resolve(r.statusCode === 200);
    });
    check.on("error", () => resolve(false));
    check.setTimeout(3000, () => { check.destroy(); resolve(false); });
  });
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let data = "";
    req.on("data", (c) => { data += c; if (data.length > 65536) req.destroy(); });
    req.on("end", () => resolve(data));
    req.on("error", reject);
  });
}

function currentState() {
  let model = DEFAULT_MODEL;
  try {
    const cfg = JSON.parse(fs.readFileSync(CFG, "utf8"));
    if (typeof cfg.model === "string") model = cfg.model;
  } catch (_) {}
  let keySet = false;
  try { keySet = fs.readFileSync(KEYFILE, "utf8").trim().length > 0; } catch (_) {}
  return { model, keySet };
}

function writeConfig(model) {
  fs.mkdirSync(CONFIG, { recursive: true });
  let cfg = { $schema: "https://opencode.ai/config.json", model };
  try {
    cfg = JSON.parse(fs.readFileSync(CFG, "utf8"));
    cfg.model = model;
  } catch (_) {}
  fs.writeFileSync(CFG, JSON.stringify(cfg, null, 2) + "\n", { mode: 0o600 });
}

function writeEnv(key) {
  let text = "";
  try { text = fs.readFileSync(ENVFILE, "utf8"); } catch (_) {}
  const lines = text.split("\n").filter(
    (l) => !l.startsWith("export NVIDIA_API_KEY=") && l.trim() !== ""
  );
  lines.push("export NVIDIA_API_KEY='" + key.replace(/'/g, "'\\''") + "'");
  fs.writeFileSync(ENVFILE, lines.join("\n") + "\n", { mode: 0o600 });
}

function restartService(key) {
  const stop = spawn("opencode", ["service", "stop"], { stdio: "ignore" });
  stop.on("close", () => {
    const child = spawn("opencode", ["service", "start"], {
      env: { ...process.env, NVIDIA_API_KEY: key },
      detached: true,
      stdio: "ignore"
    });
    child.unref();
  });
}

const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") { res.writeHead(204); return res.end(); }
  if (!(await authorized(req))) return send(res, 401, { error: "Authentication required" });
  if (req.method === "GET" && req.url === "/nim") return send(res, 200, currentState());
  if (req.method === "POST" && req.url === "/nim") {
    let body;
    try { body = JSON.parse(await readBody(req)); } catch (_) {
      return send(res, 400, { error: "Invalid JSON" });
    }
    const key = String(body.apiKey || "").trim();
    const model = String(body.model || DEFAULT_MODEL).trim();
    if (!key.startsWith("nvapi-") || key.length < 12) {
      return send(res, 400, { error: "Enter a valid NVIDIA API key (starts with nvapi-)" });
    }
    if (!/^[a-zA-Z0-9._/-]+$/.test(model)) {
      return send(res, 400, { error: "Invalid model name" });
    }
    try {
      fs.mkdirSync(CONFIG, { recursive: true });
      fs.writeFileSync(KEYFILE, key + "\n", { mode: 0o600 });
      writeConfig(model);
      writeEnv(key);
      restartService(key);
      return send(res, 200, { ok: true, model, keySet: true });
    } catch (e) {
      return send(res, 500, { error: "Failed to write config: " + e.message });
    }
  }
  send(res, 404, { error: "Not found" });
});

server.listen(PORT, "127.0.0.1", () => {
  console.log("NIM config helper listening on 127.0.0.1:" + PORT);
});
