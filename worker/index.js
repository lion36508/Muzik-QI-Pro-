// Muzik QI Pro — remote control + 24h download-log Worker (presence added; deploy this file to update)
//
// Secrets (Cloudflare Worker Encrypted Secrets ONLY, never in code/Git):
//   PRIVATE_KEY_JWK  - ECDSA P-256 private key as JWK JSON string
//   ADMIN_PASSWORD   - admin panel password (owner sets it himself)
// Binding:
//   DB               - D1 database `muzik_qi_db` (see schema.sql)
//
// Endpoints:
//   GET  /config            signed remote config (kill switch / update / blocked hosts)
//   POST /log               24-hour auto-deleting download log (consent-gated in app)
//   POST /presence          anonymous live-user heartbeat (consent-gated in app)
//   POST /crash             anonymous crash report, 24h auto-delete (consent-gated)
//   POST /watched           watched-video log, 24h auto-delete (consent-gated)
//   GET  /admin/api/stats   aggregate counters + live/24h + top titles (auth)
//   GET  /admin/api/watched last-24h watched list + top titles (auth required)
//   POST /admin/api/watched/clear  clears 24h list only, counters stay
//   GET  /admin/api/crashes last-24h crash reports (auth required)
//   POST /admin/api/crashes/clear
//   GET  /admin/api/presence live (2 min) + active-24h counts (auth required)
//   GET  /admin             private mobile-friendly control panel (login required)
//   POST /admin/api/login   password -> HttpOnly session cookie
//   POST /admin/api/logout
//   GET  /admin/api/state   current control_state (auth required)
//   POST /admin/api/config  update control_state (auth required)
//   GET  /admin/api/logs    last-24h logs, ?q= search (auth required)
//   POST /admin/api/logs/clear
//   scheduled()             hourly cron: delete logs older than 24h

const DAY_SECONDS = 86400;
const MAX_LOG_BODY_BYTES = 2048;
const SESSION_TTL_SECONDS = 12 * 3600;
const SESSION_COOKIE = "muzik_admin_session";

// ---------------------------------------------------------------- utilities

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...extraHeaders },
  });
}

function base64Encode(bytes) {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin);
}

// WebCrypto ECDSA signatures are raw r||s; Android java.security.Signature
// ("SHA256withECDSA") expects ASN.1 DER. Convert here so the app can verify
// with the stock Android API and no custom parsing.
function rawEcdsaToDer(raw) {
  const half = raw.length / 2;
  const encodeInt = (part) => {
    let i = 0;
    while (i < part.length - 1 && part[i] === 0) i++;
    let v = part.slice(i);
    if (v[0] & 0x80) v = Uint8Array.from([0, ...v]);
    return Uint8Array.from([0x02, v.length, ...v]);
  };
  const r = encodeInt(raw.slice(0, half));
  const s = encodeInt(raw.slice(half));
  return Uint8Array.from([0x30, r.length + s.length, ...r, ...s]);
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// Constant-time-ish comparison over equal-length hex digests.
async function secretEquals(a, b) {
  const [ha, hb] = await Promise.all([sha256Hex(String(a ?? "")), sha256Hex(String(b ?? ""))]);
  let diff = 0;
  for (let i = 0; i < ha.length; i++) diff |= ha.charCodeAt(i) ^ hb.charCodeAt(i);
  return diff === 0;
}

async function hmacHex(keyText, message) {
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(keyText),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(message));
  return [...new Uint8Array(sig)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// Session token = "<expiry>.<HMAC(ADMIN_PASSWORD, expiry)>". No server storage;
// changing ADMIN_PASSWORD instantly invalidates every session.
async function makeSession(env) {
  const expiry = Math.floor(Date.now() / 1000) + SESSION_TTL_SECONDS;
  const mac = await hmacHex(env.ADMIN_PASSWORD, `muzik-admin:${expiry}`);
  return `${expiry}.${mac}`;
}

async function isAdmin(request, env) {
  if (!env.ADMIN_PASSWORD) return false;
  const cookie = request.headers.get("cookie") || "";
  const match = cookie.match(new RegExp(`(?:^|;\\s*)${SESSION_COOKIE}=([^;]+)`));
  if (!match) return false;
  const [expiryText, mac] = decodeURIComponent(match[1]).split(".");
  const expiry = Number(expiryText);
  if (!Number.isFinite(expiry) || expiry < Math.floor(Date.now() / 1000)) return false;
  const expected = await hmacHex(env.ADMIN_PASSWORD, `muzik-admin:${expiry}`);
  return secretEquals(mac || "", expected);
}

function sessionCookie(value, maxAge) {
  return `${SESSION_COOKIE}=${encodeURIComponent(value)}; Path=/admin; Max-Age=${maxAge}; HttpOnly; Secure; SameSite=Strict`;
}

// ------------------------------------------------------------------- config

async function readControlState(env) {
  const row = await env.DB.prepare(
    "SELECT app_enabled, download_engine_enabled, logging_enabled, min_version_code," +
    " latest_version, update_url, notice, blocked_hosts_json, updated_at" +
    " FROM control_state WHERE id = 1").first();
  return row || {
    app_enabled: 1, download_engine_enabled: 1, logging_enabled: 1,
    min_version_code: 1, latest_version: "", update_url: "", notice: "",
    blocked_hosts_json: "[]", updated_at: 0,
  };
}

function parseBlockedHosts(text) {
  try {
    const value = JSON.parse(text || "[]");
    return Array.isArray(value)
      ? value.filter((h) => typeof h === "string").map((h) => h.trim().toLowerCase()).filter(Boolean)
      : [];
  } catch {
    return [];
  }
}

async function handleConfig(env) {
  if (!env.PRIVATE_KEY_JWK) return json({ error: "signing key not configured" }, 503);
  const state = await readControlState(env);
  // Fixed key order => deterministic payload_raw; the app verifies the
  // signature over payload_raw exactly as received, never re-serializes.
  const payload = {
    app_enabled: state.app_enabled === 1,
    download_engine_enabled: state.download_engine_enabled === 1,
    logging_enabled: state.logging_enabled === 1,
    min_version_code: Number(state.min_version_code) || 1,
    latest_version: String(state.latest_version || ""),
    update_url: String(state.update_url || ""),
    notice: String(state.notice || ""),
    blocked_hosts: parseBlockedHosts(state.blocked_hosts_json),
    issued_at: Math.floor(Date.now() / 1000),
  };
  const payloadRaw = JSON.stringify(payload);
  const key = await crypto.subtle.importKey(
    "jwk", JSON.parse(env.PRIVATE_KEY_JWK),
    { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const rawSig = new Uint8Array(await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(payloadRaw)));
  return json(
    { payload, payload_raw: payloadRaw, signature: base64Encode(rawEcdsaToDer(rawSig)) },
    200,
    // Short edge cache absorbs traffic spikes; kill-switch latency stays <= ~1 min.
    { "cache-control": "public, max-age=60" });
}

// -------------------------------------------------------------------- stats
// Persistent AGGREGATE counters only (no per-user detail beyond the hashed
// install_id set used to count unique installs). Counters start at deploy:
// downloads/watches/crashes from before this code existed are NOT counted,
// and clearing a 24h list never resets them. Lazy-created like presence/crash.
let statsTablesReady = false;
async function ensureStatsTables(env) {
  if (statsTablesReady) return;
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS stats_counters (" +
    " key TEXT PRIMARY KEY, value INTEGER NOT NULL DEFAULT 0)").run();
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS seen_installs (" +
    " install_id TEXT PRIMARY KEY, first_seen INTEGER NOT NULL)").run();
  // Top watched titles: title/platform/count only, NO install_id stored here.
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS watched_title_counts (" +
    " title TEXT NOT NULL, platform TEXT NOT NULL, \"count\" INTEGER NOT NULL DEFAULT 0," +
    " last_seen INTEGER NOT NULL, PRIMARY KEY (title, platform))").run();
  statsTablesReady = true;
}

async function bumpCounter(env, key) {
  await ensureStatsTables(env);
  await env.DB.prepare(
    "INSERT INTO stats_counters (key, value) VALUES (?, 1)" +
    " ON CONFLICT(key) DO UPDATE SET value = value + 1").bind(key).run();
}

async function noteSeenInstall(env, installId, nowSeconds) {
  if (!installId) return;
  await ensureStatsTables(env);
  await env.DB.prepare(
    "INSERT OR IGNORE INTO seen_installs (install_id, first_seen) VALUES (?, ?)")
    .bind(installId, nowSeconds).run();
}

async function readCounters(env) {
  await ensureStatsTables(env);
  const rows = await env.DB.prepare("SELECT key, value FROM stats_counters").all();
  const out = { total_downloads: 0, total_watched: 0, total_crashes: 0 };
  for (const r of rows.results ?? []) {
    if (r.key in out) out[r.key] = Number(r.value) || 0;
  }
  return out;
}

async function totalInstalls(env) {
  await ensureStatsTables(env);
  const row = await env.DB.prepare("SELECT COUNT(*) AS n FROM seen_installs").first();
  return row?.n ?? 0;
}

async function topWatchedTitles(env) {
  await ensureStatsTables(env);
  const rows = await env.DB.prepare(
    "SELECT title, platform, \"count\" AS count FROM watched_title_counts" +
    " ORDER BY \"count\" DESC, last_seen DESC LIMIT 20").all();
  return (rows.results ?? []).map((r) => ({
    title: r.title, platform: r.platform, count: Number(r.count) || 0,
  }));
}

// ---------------------------------------------------------------------- log

async function purgeOldLogs(env, nowSeconds) {
  await env.DB.prepare("DELETE FROM download_logs WHERE created_at < ?")
    .bind(nowSeconds - DAY_SECONDS).run();
}

async function handleLog(request, env) {
  const bodyText = await request.text();
  if (new TextEncoder().encode(bodyText).length > MAX_LOG_BODY_BYTES) {
    return json({ error: "payload too large" }, 413);
  }
  let body;
  try {
    body = JSON.parse(bodyText);
  } catch {
    return json({ error: "invalid json" }, 400);
  }
  const installId = String(body.install_id || "").slice(0, 128);
  const url = String(body.url || "").slice(0, 1024);
  const domain = String(body.domain || "").slice(0, 255).toLowerCase();
  const platform = String(body.platform || "").slice(0, 64);
  const appVersion = String(body.app_version || "").slice(0, 32);
  if (!installId || !url || !domain) return json({ error: "missing fields" }, 400);

  const state = await readControlState(env);
  if (state.logging_enabled !== 1) return json({ ok: true, logged: false });

  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(
    "INSERT INTO download_logs (install_id, url, domain, platform, app_version, created_at)" +
    " VALUES (?, ?, ?, ?, ?, ?)")
    .bind(installId, url, domain, platform, appVersion, now).run();
  await bumpCounter(env, "total_downloads");
  await noteSeenInstall(env, installId, now);
  // Rolling cleanup on every write, plus the hourly cron as backstop.
  await purgeOldLogs(env, now);
  return json({ ok: true, logged: true });
}

// ----------------------------------------------------------------- presence
// Anonymous live-user count. App sends only the hashed install_id + app
// version, only after consent, every ~60s while in foreground. A user counts
// as "live" if last_seen is within 2 minutes. Rows older than 24h are purged.
// Gated on app_enabled (kill switch off => no presence recorded); deliberately
// NOT gated on logging_enabled, which controls download logs only.
let presenceTableReady = false;
async function ensurePresenceTable(env) {
  if (presenceTableReady) return;
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS presence (" +
    " install_id TEXT PRIMARY KEY, app_version TEXT, last_seen INTEGER NOT NULL)").run();
  await env.DB.prepare(
    "CREATE INDEX IF NOT EXISTS idx_presence_last_seen ON presence(last_seen)").run();
  presenceTableReady = true;
}

async function handlePresence(request, env) {
  const bodyText = await request.text();
  if (new TextEncoder().encode(bodyText).length > 1024) {
    return json({ error: "payload too large" }, 413);
  }
  let body;
  try { body = JSON.parse(bodyText); } catch { return json({ error: "invalid json" }, 400); }
  const installId = String(body.install_id || "").slice(0, 128);
  const appVersion = String(body.app_version || "").slice(0, 32);
  if (!installId) return json({ error: "missing fields" }, 400);
  const state = await readControlState(env);
  if (state.app_enabled !== 1) return json({ ok: true, live: false });
  await ensurePresenceTable(env);
  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(
    "INSERT INTO presence (install_id, app_version, last_seen) VALUES (?, ?, ?)" +
    " ON CONFLICT(install_id) DO UPDATE SET app_version=excluded.app_version," +
    " last_seen=excluded.last_seen").bind(installId, appVersion, now).run();
  await noteSeenInstall(env, installId, now);
  await env.DB.prepare("DELETE FROM presence WHERE last_seen < ?")
    .bind(now - DAY_SECONDS).run();
  return json({ ok: true, live: true });
}

// -------------------------------------------------------------------- crash
// Anonymous crash reports. App saves the stack trace on crash and uploads it
// on next launch, only after consent. Stored 24h, then purged. URLs in stack
// traces are stripped of query strings (tokens) before storage.
let crashTableReady = false;
async function ensureCrashTable(env) {
  if (crashTableReady) return;
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS crash_logs (" +
    " id INTEGER PRIMARY KEY AUTOINCREMENT, install_id TEXT, app_version TEXT," +
    " android_version TEXT, device_model TEXT, kind TEXT, message TEXT," +
    " stack TEXT, created_at INTEGER NOT NULL)").run();
  await env.DB.prepare(
    "CREATE INDEX IF NOT EXISTS idx_crash_logs_created_at ON crash_logs(created_at)").run();
  crashTableReady = true;
}

function sanitizeStack(text) {
  return String(text || "")
    .replace(/https?:\/\/[^\s'")\]]+/gi, (u) => {
      try { const p = new URL(u); return p.origin + p.pathname; } catch { return "[url]"; }
    })
    .replace(/([?&](?:token|key|sig|signature|auth|password|session)=)[^&\s'")\]]+/gi, "$1[redacted]")
    .slice(0, 60000);
}

async function purgeOldCrashes(env, nowSeconds) {
  await ensureCrashTable(env);
  await env.DB.prepare("DELETE FROM crash_logs WHERE created_at < ?")
    .bind(nowSeconds - DAY_SECONDS).run();
}

async function handleCrash(request, env) {
  const bodyText = await request.text();
  if (new TextEncoder().encode(bodyText).length > 65536) {
    return json({ error: "payload too large" }, 413);
  }
  let body;
  try { body = JSON.parse(bodyText); } catch { return json({ error: "invalid json" }, 400); }
  const installId = String(body.install_id || "").slice(0, 128);
  const stack = sanitizeStack(body.stack);
  if (!installId || !stack) return json({ error: "missing fields" }, 400);
  const state = await readControlState(env);
  if (state.app_enabled !== 1 || state.logging_enabled !== 1) {
    return json({ ok: true, logged: false });
  }
  await ensureCrashTable(env);
  const now = Math.floor(Date.now() / 1000);
  const crashedAt = Math.min(now, Math.max(now - DAY_SECONDS,
    Number(body.crashed_at) || now));
  await env.DB.prepare(
    "INSERT INTO crash_logs (install_id, app_version, android_version, device_model," +
    " kind, message, stack, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
    .bind(installId,
      String(body.app_version || "").slice(0, 32),
      String(body.android_version || "").slice(0, 32),
      String(body.device_model || "").slice(0, 128),
      String(body.kind || "crash").slice(0, 32),
      sanitizeStack(body.message).slice(0, 1024),
      stack, crashedAt).run();
  await bumpCounter(env, "total_crashes");
  await noteSeenInstall(env, installId, now);
  await purgeOldCrashes(env, now);
  return json({ ok: true, logged: true });
}

async function handleCrashList(env) {
  const now = Math.floor(Date.now() / 1000);
  await purgeOldCrashes(env, now);
  const rows = await env.DB.prepare(
    "SELECT id, install_id, app_version, android_version, device_model, kind," +
    " message, stack, created_at FROM crash_logs ORDER BY created_at DESC LIMIT 200").all();
  const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM crash_logs").first();
  return json({
    total: count?.n ?? 0,
    crashes: (rows.results ?? []).map((r) => ({
      ...r, install_id: String(r.install_id || "").slice(0, 12) + "…",
    })),
  });
}

// ------------------------------------------------------------------ watched
// Watched-video log. App sends hashed install_id + title/platform/version,
// only after consent. Per-install rows auto-delete after 24h; only aggregate
// counters and per-title counts (no install_id) persist beyond that.
let watchedTableReady = false;
async function ensureWatchedTable(env) {
  if (watchedTableReady) return;
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS watched_logs (" +
    " id INTEGER PRIMARY KEY AUTOINCREMENT, install_id TEXT, title TEXT," +
    " platform TEXT, app_version TEXT, created_at INTEGER NOT NULL)").run();
  await env.DB.prepare(
    "CREATE INDEX IF NOT EXISTS idx_watched_logs_created_at ON watched_logs(created_at)").run();
  watchedTableReady = true;
}

async function purgeOldWatched(env, nowSeconds) {
  await ensureWatchedTable(env);
  await env.DB.prepare("DELETE FROM watched_logs WHERE created_at < ?")
    .bind(nowSeconds - DAY_SECONDS).run();
}

async function handleWatched(request, env) {
  const bodyText = await request.text();
  if (new TextEncoder().encode(bodyText).length > MAX_LOG_BODY_BYTES) {
    return json({ error: "payload too large" }, 413);
  }
  let body;
  try { body = JSON.parse(bodyText); } catch { return json({ error: "invalid json" }, 400); }
  const installId = String(body.install_id || "").slice(0, 128);
  const title = String(body.title || "").trim().slice(0, 300);
  const platform = String(body.platform || "").slice(0, 64);
  const appVersion = String(body.app_version || "").slice(0, 32);
  if (!installId || !title) return json({ error: "missing fields" }, 400);
  const state = await readControlState(env);
  if (state.app_enabled !== 1 || state.logging_enabled !== 1) {
    return json({ ok: true, logged: false });
  }
  await ensureWatchedTable(env);
  const now = Math.floor(Date.now() / 1000);
  const watchedAt = Math.min(now, Math.max(now - DAY_SECONDS,
    Number(body.watched_at) || now));
  await env.DB.prepare(
    "INSERT INTO watched_logs (install_id, title, platform, app_version, created_at)" +
    " VALUES (?, ?, ?, ?, ?)")
    .bind(installId, title, platform, appVersion, watchedAt).run();
  await bumpCounter(env, "total_watched");
  await noteSeenInstall(env, installId, now);
  await ensureStatsTables(env);
  await env.DB.prepare(
    "INSERT INTO watched_title_counts (title, platform, \"count\", last_seen)" +
    " VALUES (?, ?, 1, ?)" +
    " ON CONFLICT(title, platform) DO UPDATE SET \"count\" = \"count\" + 1," +
    " last_seen = excluded.last_seen").bind(title, platform, watchedAt).run();
  await purgeOldWatched(env, now);
  return json({ ok: true, logged: true });
}

async function handleWatchedList(env) {
  const now = Math.floor(Date.now() / 1000);
  await purgeOldWatched(env, now);
  const rows = await env.DB.prepare(
    "SELECT id, install_id, title, platform, app_version, created_at" +
    " FROM watched_logs ORDER BY created_at DESC LIMIT 200").all();
  const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM watched_logs").first();
  return json({
    total: count?.n ?? 0,
    watched: (rows.results ?? []).map((r) => ({
      ...r, install_id: String(r.install_id || "").slice(0, 12) + "…",
    })),
    top_titles: await topWatchedTitles(env),
  });
}

async function handleStats(env) {
  const now = Math.floor(Date.now() / 1000);
  await ensurePresenceTable(env);
  await purgeOldLogs(env, now);
  await purgeOldCrashes(env, now);
  await purgeOldWatched(env, now);
  const live = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM presence WHERE last_seen >= ?").bind(now - 120).first();
  const active = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM presence WHERE last_seen >= ?").bind(now - DAY_SECONDS).first();
  const downloads = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM download_logs").first();
  const watched = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM watched_logs").first();
  const crashes = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM crash_logs").first();
  const counters = await readCounters(env);
  return json({
    live_now: live?.n ?? 0,
    active_24h: active?.n ?? 0,
    total_installs: await totalInstalls(env),
    downloads_24h: downloads?.n ?? 0,
    total_downloads: counters.total_downloads,
    watched_24h: watched?.n ?? 0,
    total_watched: counters.total_watched,
    crashes_24h: crashes?.n ?? 0,
    total_crashes: counters.total_crashes,
    top_titles: await topWatchedTitles(env),
  });
}

async function handlePresenceStats(env) {
  await ensurePresenceTable(env);
  const now = Math.floor(Date.now() / 1000);
  const live = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM presence WHERE last_seen >= ?").bind(now - 120).first();
  const day = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM presence WHERE last_seen >= ?").bind(now - DAY_SECONDS).first();
  const rows = await env.DB.prepare(
    "SELECT install_id, app_version, last_seen FROM presence" +
    " ORDER BY last_seen DESC LIMIT 50").all();
  return json({
    live_now: live?.n ?? 0,
    active_24h: day?.n ?? 0,
    total_installs: await totalInstalls(env),
    ran_app_24h: day?.n ?? 0, // distinct installs seen in 24h = ran the app
    recent: (rows.results ?? []).map((r) => ({
      install_id: String(r.install_id || "").slice(0, 12) + "…",
      app_version: r.app_version, last_seen: r.last_seen,
    })),
  });
}

// -------------------------------------------------------------------- admin

async function handleAdminApi(request, env, pathname) {
  if (pathname === "/admin/api/login" && request.method === "POST") {
    let body;
    try { body = await request.json(); } catch { return json({ error: "invalid json" }, 400); }
    if (!env.ADMIN_PASSWORD || !(await secretEquals(body.password, env.ADMIN_PASSWORD))) {
      return json({ error: "wrong password" }, 401);
    }
    return json({ ok: true }, 200,
      { "set-cookie": sessionCookie(await makeSession(env), SESSION_TTL_SECONDS) });
  }
  if (pathname === "/admin/api/logout" && request.method === "POST") {
    return json({ ok: true }, 200, { "set-cookie": sessionCookie("", 0) });
  }
  if (!(await isAdmin(request, env))) return json({ error: "unauthorized" }, 401);

  if (pathname === "/admin/api/state" && request.method === "GET") {
    const s = await readControlState(env);
    return json({
      app_enabled: s.app_enabled === 1,
      download_engine_enabled: s.download_engine_enabled === 1,
      logging_enabled: s.logging_enabled === 1,
      min_version_code: Number(s.min_version_code) || 1,
      latest_version: String(s.latest_version || ""),
      update_url: String(s.update_url || ""),
      notice: String(s.notice || ""),
      blocked_hosts: parseBlockedHosts(s.blocked_hosts_json),
      updated_at: Number(s.updated_at) || 0,
    });
  }

  if (pathname === "/admin/api/config" && request.method === "POST") {
    let body;
    try { body = await request.json(); } catch { return json({ error: "invalid json" }, 400); }
    const blocked = Array.isArray(body.blocked_hosts)
      ? body.blocked_hosts.filter((h) => typeof h === "string")
          .map((h) => h.trim().toLowerCase()).filter(Boolean).slice(0, 500)
      : [];
    await env.DB.prepare(
      "INSERT INTO control_state (id, app_enabled, download_engine_enabled, logging_enabled," +
      " min_version_code, latest_version, update_url, notice, blocked_hosts_json, updated_at)" +
      " VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?)" +
      " ON CONFLICT(id) DO UPDATE SET app_enabled=excluded.app_enabled," +
      " download_engine_enabled=excluded.download_engine_enabled," +
      " logging_enabled=excluded.logging_enabled, min_version_code=excluded.min_version_code," +
      " latest_version=excluded.latest_version, update_url=excluded.update_url," +
      " notice=excluded.notice, blocked_hosts_json=excluded.blocked_hosts_json," +
      " updated_at=excluded.updated_at")
      .bind(
        body.app_enabled ? 1 : 0,
        body.download_engine_enabled ? 1 : 0,
        body.logging_enabled ? 1 : 0,
        Math.max(1, Number(body.min_version_code) || 1),
        String(body.latest_version || "").slice(0, 32),
        String(body.update_url || "").slice(0, 512),
        String(body.notice || "").slice(0, 500),
        JSON.stringify(blocked),
        Math.floor(Date.now() / 1000))
      .run();
    return json({ ok: true });
  }

  if (pathname === "/admin/api/logs" && request.method === "GET") {
    const now = Math.floor(Date.now() / 1000);
    await purgeOldLogs(env, now);
    const q = (new URL(request.url).searchParams.get("q") || "").trim().slice(0, 128);
    const like = `%${q}%`;
    const rows = q
      ? await env.DB.prepare(
          "SELECT id, install_id, url, domain, platform, app_version, created_at" +
          " FROM download_logs WHERE domain LIKE ? OR install_id LIKE ?" +
          " ORDER BY created_at DESC LIMIT 500").bind(like, like).all()
      : await env.DB.prepare(
          "SELECT id, install_id, url, domain, platform, app_version, created_at" +
          " FROM download_logs ORDER BY created_at DESC LIMIT 500").all();
    const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM download_logs").first();
    const counters = await readCounters(env);
    return json({
      total: count?.n ?? 0,
      total_downloads: counters.total_downloads,
      logs: rows.results ?? [],
    });
  }

  if (pathname === "/admin/api/presence" && request.method === "GET") {
    return handlePresenceStats(env);
  }

  if (pathname === "/admin/api/stats" && request.method === "GET") {
    return handleStats(env);
  }

  if (pathname === "/admin/api/watched" && request.method === "GET") {
    return handleWatchedList(env);
  }

  if (pathname === "/admin/api/watched/clear" && request.method === "POST") {
    await ensureWatchedTable(env);
    await env.DB.prepare("DELETE FROM watched_logs").run();
    return json({
      ok: true,
      note: "24h watched list cleared; aggregate counters and top titles kept",
    });
  }

  if (pathname === "/admin/api/crashes" && request.method === "GET") {
    return handleCrashList(env);
  }

  if (pathname === "/admin/api/crashes/clear" && request.method === "POST") {
    await ensureCrashTable(env);
    await env.DB.prepare("DELETE FROM crash_logs").run();
    return json({ ok: true });
  }

  if (pathname === "/admin/api/logs/clear" && request.method === "POST") {
    await env.DB.prepare("DELETE FROM download_logs").run();
    return json({ ok: true });
  }

  return json({ error: "not found" }, 404);
}

const ADMIN_HTML = `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Muzik QI Pro — Admin</title>
<style>
 body{font-family:system-ui,sans-serif;margin:0;padding:16px;background:#101014;color:#eee}
 .card{background:#1b1b22;border-radius:14px;padding:16px;margin:0 auto 14px;max-width:640px}
 h1{font-size:20px} label{display:block;margin:12px 0 4px;font-size:14px;color:#bbb}
 input,textarea{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;border:1px solid #333;background:#0c0c10;color:#eee}
 button{padding:12px 16px;border:0;border-radius:10px;background:#6c4cf1;color:#fff;font-size:15px;margin-top:12px;width:100%}
 button.danger{background:#b3261e} .row{display:flex;justify-content:space-between;align-items:center;padding:10px 0}
 .row input{width:auto;transform:scale(1.5)} .log{font-size:12px;word-break:break-all;border-top:1px solid #2a2a33;padding:8px 0}
 #msg{color:#9be29b;min-height:20px}
</style></head><body>
<div class="card" id="loginCard">
 <h1>Muzik QI Pro Admin</h1>
 <label>Admin password</label>
 <input id="password" type="password" autocomplete="current-password">
 <button onclick="login()">Login</button><p id="loginMsg"></p>
</div>
<div class="card" id="statsCard" hidden>
 <h1>Stats Overview</h1>
 <div class="row"><span>Total installs (unique)</span><b id="statTotalInstalls">–</b></div>
 <div class="row"><span>Total downloads</span><b id="statTotalDownloads">–</b></div>
 <div class="row"><span>Total watched</span><b id="statTotalWatched">–</b></div>
 <div class="row"><span>Total crashes</span><b id="statTotalCrashes">–</b></div>
 <div class="row"><span>Live now</span><b id="statLiveNow">–</b></div>
 <div class="row"><span>Active (24h)</span><b id="statActive24h">–</b></div>
 <div class="row"><span>Downloads (24h)</span><b id="statDownloads24h">–</b></div>
 <div class="row"><span>Watched (24h)</span><b id="statWatched24h">–</b></div>
 <div class="row"><span>Crashes (24h)</span><b id="statCrashes24h">–</b></div>
 <p style="color:#bbb;font-size:12px">Totals count from when this stats update is deployed; earlier activity is not included.</p>
</div>
<div class="card" id="liveCard" hidden>
 <h1>Live Users</h1>
 <p style="font-size:34px;margin:8px 0"><b id="liveNow">–</b> <span style="font-size:15px;color:#bbb">live now</span></p>
 <p id="active24h" style="color:#bbb"></p>
 <div id="recentUsers"></div>
</div>
<div class="card" id="panel" hidden>
 <h1>Control Panel</h1><p id="msg"></p>
 <div class="row"><span>App ON / OFF</span><input type="checkbox" id="app_enabled"></div>
 <div class="row"><span>Downloader Engine ON / OFF</span><input type="checkbox" id="download_engine_enabled"></div>
 <div class="row"><span>24h Logging ON / OFF</span><input type="checkbox" id="logging_enabled"></div>
 <label>Latest version</label><input id="latest_version" placeholder="1.0.0">
 <label>Min version code</label><input id="min_version_code" type="number" min="1">
 <label>Update URL (GitHub Releases)</label><input id="update_url">
 <label>Notice</label><textarea id="notice" rows="2"></textarea>
 <label>Blocked hosts (one per line)</label><textarea id="blocked_hosts" rows="6"></textarea>
 <button onclick="save()">Save</button>
 <button onclick="logout()">Logout</button>
</div>
<div class="card" id="crashCard" hidden>
 <h1>Crash Reports (24h)</h1>
 <p id="crashTotal"></p>
 <div id="crashes"></div>
 <button class="danger" onclick="clearCrashes()">Clear All Crash Reports</button>
</div>
<div class="card" id="watchedCard" hidden>
 <h1>Watched Videos (24h)</h1>
 <p id="watchedTotal"></p>
 <div id="watchedList"></div>
 <h1 style="font-size:16px;margin-top:18px">Top Titles (all time)</h1>
 <div id="topTitles"></div>
 <button class="danger" onclick="clearWatched()">Clear Watched List (counters stay)</button>
</div>
<div class="card" id="logsCard" hidden>
 <h1>Last 24 Hours Download Logs</h1>
 <p id="logTotal"></p>
 <input id="q" placeholder="Search domain or install_id" oninput="loadLogs()">
 <div id="logs"></div>
 <button class="danger" onclick="clearLogs()">Clear All Logs</button>
</div>
<script>
const $=id=>document.getElementById(id);
async function api(path,opts={}){const r=await fetch(path,{headers:{'content-type':'application/json'},...opts});
 if(r.status===401){show(false);throw new Error('unauthorized')} return r.json()}
function show(on){$('loginCard').hidden=on;$('statsCard').hidden=!on;$('liveCard').hidden=!on;$('panel').hidden=!on;$('logsCard').hidden=!on;$('crashCard').hidden=!on;$('watchedCard').hidden=!on;if(on){loadStats();loadPresence();loadCrashes();loadWatched();clearInterval(window._pt);window._pt=setInterval(()=>{loadStats();loadPresence();loadCrashes();loadWatched()},15000)}else clearInterval(window._pt)}
async function loadStats(){try{const d=await api('/admin/api/stats');
 $('statTotalInstalls').textContent=d.total_installs;
 $('statTotalDownloads').textContent=d.total_downloads;
 $('statTotalWatched').textContent=d.total_watched;
 $('statTotalCrashes').textContent=d.total_crashes;
 $('statLiveNow').textContent=d.live_now;
 $('statActive24h').textContent=d.active_24h;
 $('statDownloads24h').textContent=d.downloads_24h;
 $('statWatched24h').textContent=d.watched_24h;
 $('statCrashes24h').textContent=d.crashes_24h}catch(e){}}
async function loadWatched(){try{const d=await api('/admin/api/watched');
 $('watchedTotal').textContent='Total watched (24h): '+d.total;
 $('watchedList').innerHTML=(d.watched||[]).map(w=>'<div class="log"><b>'+esc(w.title)+'</b> · '+esc(w.platform)+
  ' · v'+esc(w.app_version)+'<br>'+esc(w.install_id)+' · '+
  new Date(w.created_at*1000).toLocaleString()+'</div>').join('')||'<p>No watched videos yet</p>';
 $('topTitles').innerHTML=(d.top_titles||[]).map(t=>'<div class="log"><b>'+esc(t.title)+'</b> · '+esc(t.platform)+
  ' · '+esc(t.count)+' watches</div>').join('')||'<p>No top titles yet</p>'}catch(e){}}
async function clearWatched(){if(!confirm('Delete the 24h watched list? Total counters and top titles will stay.'))return;
 await api('/admin/api/watched/clear',{method:'POST'});loadWatched();loadStats()}
async function loadCrashes(){try{const d=await api('/admin/api/crashes');
 $('crashTotal').textContent='Total crashes (24h): '+d.total;
 $('crashes').innerHTML=d.crashes.map(c=>'<div class="log"><b>'+esc(c.kind)+'</b> · '+esc(c.message)+
  '<br>'+esc(c.device_model)+' · Android '+esc(c.android_version)+' · v'+esc(c.app_version)+
  ' · '+new Date(c.created_at*1000).toLocaleString()+
  '<details><summary>Full log</summary><pre style="white-space:pre-wrap">'+esc(c.stack)+'</pre></details></div>').join('')||'<p>No crashes 🎉</p>'}catch(e){}}
async function clearCrashes(){if(!confirm('Delete all crash reports?'))return;
 await api('/admin/api/crashes/clear',{method:'POST'});loadCrashes()}
async function login(){try{await api('/admin/api/login',{method:'POST',body:JSON.stringify({password:$('password').value})});
 $('password').value='';await load()}catch(e){$('loginMsg').textContent='Wrong password'}}
async function logout(){await api('/admin/api/logout',{method:'POST'});show(false)}
async function load(){const s=await api('/admin/api/state');show(true);
 for(const k of['app_enabled','download_engine_enabled','logging_enabled'])$(k).checked=!!s[k];
 $('latest_version').value=s.latest_version;$('min_version_code').value=s.min_version_code;
 $('update_url').value=s.update_url;$('notice').value=s.notice;
 $('blocked_hosts').value=(s.blocked_hosts||[]).join('\\n');loadLogs()}
async function save(){await api('/admin/api/config',{method:'POST',body:JSON.stringify({
 app_enabled:$('app_enabled').checked,download_engine_enabled:$('download_engine_enabled').checked,
 logging_enabled:$('logging_enabled').checked,latest_version:$('latest_version').value,
 min_version_code:Number($('min_version_code').value)||1,update_url:$('update_url').value,
 notice:$('notice').value,blocked_hosts:$('blocked_hosts').value.split('\\n')})});
 $('msg').textContent='Saved '+new Date().toLocaleTimeString()}
async function loadPresence(){try{const d=await api('/admin/api/presence');
 $('liveNow').textContent=d.live_now;
 $('active24h').textContent='Active in last 24 hours: '+d.active_24h+' · updated '+new Date().toLocaleTimeString();
 $('recentUsers').innerHTML=(d.recent||[]).slice(0,10).map(u=>'<div class="log">'+esc(u.install_id)+' · v'+esc(u.app_version)+' · '+new Date(u.last_seen*1000).toLocaleTimeString()+'</div>').join('')}catch(e){}}
async function loadLogs(){const d=await api('/admin/api/logs?q='+encodeURIComponent($('q').value));
 $('logTotal').textContent='Total (24h): '+d.total;
 $('logs').innerHTML=d.logs.map(l=>'<div class="log"><b>'+esc(l.domain)+'</b> · '+esc(l.platform)+
  ' · v'+esc(l.app_version)+'<br>'+esc(l.url)+'<br>'+esc(l.install_id)+' · '+
  new Date(l.created_at*1000).toLocaleString()+'</div>').join('')||'<p>No logs</p>'}
function esc(s){return String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))}
async function clearLogs(){if(!confirm('Delete all logs?'))return;
 await api('/admin/api/logs/clear',{method:'POST'});loadLogs()}
load().catch(()=>show(false));
</script></body></html>`;

function handleAdminPage() {
  return new Response(ADMIN_HTML, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "x-robots-tag": "noindex",
    },
  });
}

// -------------------------------------------------------------------- entry

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    try {
      if (pathname === "/config" && request.method === "GET") return handleConfig(env);
      if (pathname === "/log" && request.method === "POST") return handleLog(request, env);
      if (pathname === "/presence" && request.method === "POST") return handlePresence(request, env);
      if (pathname === "/crash" && request.method === "POST") return handleCrash(request, env);
      if (pathname === "/watched" && request.method === "POST") return handleWatched(request, env);
      if (pathname === "/admin" && request.method === "GET") return handleAdminPage();
      if (pathname.startsWith("/admin/api/")) return handleAdminApi(request, env, pathname);
      return json({ error: "not found" }, 404);
    } catch (err) {
      // Never leak internals (or secrets) in error responses.
      console.error("worker error", err?.message);
      return json({ error: "internal error" }, 500);
    }
  },

  // Hourly cron (wrangler.toml: crons = ["0 * * * *"]): hard 24h expiry backstop.
  async scheduled(_event, env) {
    const now = Math.floor(Date.now() / 1000);
    await purgeOldLogs(env, now);
    await ensurePresenceTable(env);
    await env.DB.prepare("DELETE FROM presence WHERE last_seen < ?")
      .bind(now - DAY_SECONDS).run();
    await purgeOldCrashes(env, now);
    await purgeOldWatched(env, now);
  },
};
