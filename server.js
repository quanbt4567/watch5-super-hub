const http = require('http');
const fs = require('fs');
const path = require('path');
const os = require('os');
const crypto = require('crypto');
const { execFile } = require('child_process');

const PORT = Number(process.env.PORT) || 3456;
const PUBLIC_DIR = path.join(__dirname, 'public');
const TOOLS_DIR = path.join(__dirname, 'tools');
const DATA_DIR = path.join(__dirname, 'data');
const WATCHFACE_DIR = path.join(__dirname, 'watchface_pack');
const AUTO_CONFIG_PATH = path.join(DATA_DIR, 'automation_config.json');

fs.mkdirSync(DATA_DIR, { recursive: true });

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.bin': 'application/octet-stream',
  '.apk': 'application/vnd.android.package-archive',
  '.ico': 'image/x-icon',
};

const sseClients = new Set();

// --------------------------------------------------------------------------
// Persistent Automation Config (ntfy + URL Watchers)
// --------------------------------------------------------------------------
function loadAutoConfig() {
  const defaults = {
    ntfyServer: 'https://ntfy.sh',
    ntfyTopic: '',
    notifyOnAsk: true,
    watchers: [], // { id, name, url, keyword, intervalMin, enabled, lastHash, lastStatus, lastCheckedAt, lastChangedAt }
    reminders: [], // { id, time: "HH:MM", title, message, repeatDaily, enabled, lastFiredDate }
    briefings: [], // { id, source, title, content, createdAt, ntfySent }
  };
  try {
    if (fs.existsSync(AUTO_CONFIG_PATH)) {
      const parsed = JSON.parse(fs.readFileSync(AUTO_CONFIG_PATH, 'utf8'));
      return {
        ...defaults,
        ...parsed,
        watchers: Array.isArray(parsed.watchers) ? parsed.watchers : [],
        reminders: Array.isArray(parsed.reminders) ? parsed.reminders : [],
        briefings: Array.isArray(parsed.briefings) ? parsed.briefings : [],
      };
    }
  } catch { /* ignore */ }
  return defaults;
}

let autoConfig = loadAutoConfig();
function saveAutoConfig() {
  try {
    fs.writeFileSync(AUTO_CONFIG_PATH, JSON.stringify(autoConfig, null, 2), 'utf8');
  } catch { /* ignore */ }
}

// Active Human-in-the-Loop Wrist Approval Requests
// Map<id, { id, question, detail, left, center, right, createdAt, expiresAt, resolve, timer }>
const pendingApprovals = new Map();
let notificationLog = [];

// Telemetry & State
let prevCpuInfo = getCpuTotals();
let latestTelemetry = {
  cpu: 0,
  ramUsedGb: 0,
  ramTotalGb: Number((os.totalmem() / (1024 ** 3)).toFixed(1)),
  ramPercent: 0,
  batteryPercent: null,
  batteryCharging: false,
  hostname: os.hostname(),
  uptimeMin: Math.floor(os.uptime() / 60),
  updatedAt: Date.now(),
};

let customHudMessage = null;
let remoteProfile = 'slides';
let actionHistory = [];

const proximityState = {
  enabled: false,
  timeoutSec: 30,
  lastHeartbeatAt: null,
  status: 'idle',
  lastLockedAt: null,
};

function getCpuTotals() {
  const cpus = os.cpus();
  let idle = 0;
  let total = 0;
  for (const cpu of cpus) {
    for (const type of Object.keys(cpu.times)) total += cpu.times[type];
    idle += cpu.times.idle;
  }
  return { idle, total };
}

function sampleTelemetry() {
  const curr = getCpuTotals();
  const idleDiff = curr.idle - prevCpuInfo.idle;
  const totalDiff = curr.total - prevCpuInfo.total;
  prevCpuInfo = curr;

  const cpu = totalDiff > 0 ? Math.max(0, Math.min(100, Math.round((1 - idleDiff / totalDiff) * 100))) : 0;
  const totalMem = os.totalmem();
  const freeMem = os.freemem();
  const usedMem = totalMem - freeMem;
  const ramPercent = Math.round((usedMem / totalMem) * 100);

  latestTelemetry = {
    ...latestTelemetry,
    cpu,
    ramUsedGb: Number((usedMem / (1024 ** 3)).toFixed(1)),
    ramTotalGb: Number((totalMem / (1024 ** 3)).toFixed(1)),
    ramPercent,
    uptimeMin: Math.floor(os.uptime() / 60),
    updatedAt: Date.now(),
  };

  if (customHudMessage && Date.now() > customHudMessage.expiresAt) {
    customHudMessage = null;
  }

  if (proximityState.enabled && proximityState.status === 'armed' && proximityState.lastHeartbeatAt) {
    const elapsedSec = (Date.now() - proximityState.lastHeartbeatAt) / 1000;
    if (elapsedSec >= proximityState.timeoutSec) {
      proximityState.status = 'locked';
      proximityState.lastLockedAt = new Date().toLocaleTimeString('vi-VN');
      runWindowsMacro('lock').then(() => broadcastSSE('proximity', proximityState));
    }
  }

  broadcastSSE('telemetry', {
    telemetry: latestTelemetry,
    customHud: customHudMessage,
    remoteProfile,
    proximity: proximityState,
  });
}

function pollBattery() {
  if (process.platform !== 'win32') return;
  const psScript = `$b = Get-CimInstance -ClassName Win32_Battery -ErrorAction SilentlyContinue | Select-Object -First 1; if ($b) { Write-Output "$($b.EstimatedChargeRemaining)|$($b.BatteryStatus)" }`;
  execFile('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', psScript], { timeout: 4000 }, (err, stdout) => {
    if (err || !stdout) return;
    const raw = stdout.trim();
    if (!raw || !raw.includes('|')) return;
    const [pctStr, statusStr] = raw.split('|');
    const pct = Number(pctStr);
    const status = Number(statusStr);
    if (!Number.isNaN(pct)) {
      latestTelemetry.batteryPercent = pct;
      latestTelemetry.batteryCharging = [2, 6, 7, 8, 9].includes(status);
    }
  });
}

function runPowerShell(psScript, timeout = 6000) {
  return new Promise((resolve) => {
    execFile('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', psScript], { timeout }, (err, stdout, stderr) => {
      if (err) resolve({ ok: false, error: err.message, stdout: stdout || '', stderr: stderr || '' });
      else resolve({ ok: true, stdout: (stdout || '').trim(), stderr: (stderr || '').trim() });
    });
  });
}

function sendWindowsKey(action, profile) {
  if (process.platform !== 'win32') return Promise.resolve({ ok: false, message: 'Chi ho tro tren Windows' });
  let psScript = '';
  let label = '';

  if (profile === 'slides') {
    if (action === 'next') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{RIGHT}')`; label = 'Next Slide (RIGHT)'; }
    else if (action === 'prev') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{LEFT}')`; label = 'Prev Slide (LEFT)'; }
    else if (action === 'center') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('b')`; label = 'Man hinh den (B)'; }
  } else if (profile === 'scroll') {
    if (action === 'next') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{PGDN}')`; label = 'Cuon xuong (PgDn)'; }
    else if (action === 'prev') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{PGUP}')`; label = 'Cuon len (PgUp)'; }
    else if (action === 'center') { psScript = `Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait(' ')`; label = 'Space'; }
  } else if (profile === 'media') {
    const vkMap = { prev: 0xAE, next: 0xAF, center: 0xB3 };
    const labelMap = { prev: 'Giam am luong', next: 'Tang am luong', center: 'PC Play/Pause' };
    const vk = vkMap[action];
    label = labelMap[action] || action;
    if (vk) psScript = `Add-Type -TypeDefinition 'using System.Runtime.InteropServices; public class K { [DllImport("user32.dll")] public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, int dwExtraInfo); }'; [K]::keybd_event(${vk}, 0, 0, 0); [K]::keybd_event(${vk}, 0, 2, 0)`;
  }

  if (!psScript) return Promise.resolve({ ok: false, message: `Unknown action: ${action}/${profile}` });
  return runPowerShell(psScript, 4000).then((r) => {
    if (!r.ok) return { ok: false, message: r.error, label };
    const entry = { action, profile, label, at: new Date().toLocaleTimeString('vi-VN') };
    actionHistory.unshift(entry);
    actionHistory = actionHistory.slice(0, 20);
    broadcastSSE('action_ack', entry);
    return { ok: true, label };
  });
}

async function runWindowsMacro(macroId) {
  if (process.platform !== 'win32') return { ok: false, label: macroId, detail: 'Chi ho tro tren Windows' };

  const vkScript = (vk) =>
    `Add-Type -TypeDefinition 'using System.Runtime.InteropServices; public class KM { [DllImport("user32.dll")] public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, int dwExtraInfo); }'; [KM]::keybd_event(${vk}, 0, 0, 0); [KM]::keybd_event(${vk}, 0, 2, 0)`;

  let res;
  let label = macroId;
  let detail = '';

  switch (macroId) {
    case 'lock':
      label = 'Khoa man hinh PC';
      res = await runPowerShell('rundll32.exe user32.dll,LockWorkStation');
      detail = res.ok ? 'Da khoa Windows!' : res.error;
      break;
    case 'mute':
      label = 'Tat/Bat tieng PC';
      res = await runPowerShell(vkScript(0xAD));
      detail = res.ok ? 'Da doi Mute he thong' : res.error;
      break;
    case 'mic_mute':
      label = 'Tat/Bat Mic (Ctrl+Shift+M)';
      res = await runPowerShell(`Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('^+m')`);
      detail = res.ok ? 'Da gui Ctrl+Shift+M' : res.error;
      break;
    case 'screenshot': {
      label = 'Chup man hinh PC';
      const outDir = path.join(os.homedir(), 'Pictures', 'Watch5_Screenshots');
      const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
      const outFile = path.join(outDir, `shot_${stamp}.png`);
      const ps = `
        New-Item -ItemType Directory -Force -Path '${outDir.replace(/'/g, "''")}' | Out-Null;
        Add-Type -AssemblyName System.Windows.Forms;
        Add-Type -AssemblyName System.Drawing;
        $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds;
        $bmp = New-Object System.Drawing.Bitmap($b.Width, $b.Height);
        $g = [System.Drawing.Graphics]::FromImage($bmp);
        $g.CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size);
        $bmp.Save('${outFile.replace(/'/g, "''")}', [System.Drawing.Imaging.ImageFormat]::Png);
        $g.Dispose(); $bmp.Dispose();
        Write-Output '${path.basename(outFile)}'
      `;
      res = await runPowerShell(ps, 8000);
      detail = res.ok ? `Da luu ${res.stdout}` : res.error;
      break;
    }
    case 'media_toggle':
      label = 'Play/Pause Nhac PC';
      res = await runPowerShell(vkScript(0xB3));
      detail = res.ok ? 'Da bam Play/Pause PC' : res.error;
      break;
    case 'alt_tab':
      label = 'Chuyen cua so (Alt+Tab)';
      res = await runPowerShell(`Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('%{TAB}')`);
      detail = res.ok ? 'Da Alt+Tab' : res.error;
      break;
    case 'sleep_30':
      label = 'Hen tat may 30 phut';
      res = await runPowerShell('shutdown /s /t 1800');
      detail = res.ok ? 'PC se tat sau 30p' : res.error;
      break;
    case 'cancel_shutdown':
      label = 'Huy hen gio tat may';
      res = await runPowerShell('shutdown /a');
      detail = res.ok ? 'Da huy hen tat may' : 'Khong co lich tat may';
      break;
    case 'vol_up':
      label = 'Tang am luong PC';
      res = await runPowerShell(`${vkScript(0xAF)}; ${vkScript(0xAF)}`);
      detail = res.ok ? 'Da tang am luong' : res.error;
      break;
    case 'vol_down':
      label = 'Giam am luong PC';
      res = await runPowerShell(`${vkScript(0xAE)}; ${vkScript(0xAE)}`);
      detail = res.ok ? 'Da giam am luong' : res.error;
      break;
    case 'screen_off':
      label = 'Tat man hinh PC (chay nen)';
      res = await runPowerShell(`Add-Type -TypeDefinition 'using System; using System.Runtime.InteropServices; public class M { [DllImport("user32.dll")] public static extern IntPtr SendMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam); }'; [M]::SendMessage([IntPtr]0xFFFF, 0x0112, [IntPtr]0xF170, [IntPtr]2) | Out-Null`);
      detail = res.ok ? 'Da tat man hinh' : res.error;
      break;
    case 'minimize_all':
      label = 'Thu gon ve Desktop';
      res = await runPowerShell(`(New-Object -ComObject Shell.Application).ToggleDesktop()`);
      detail = res.ok ? 'Da ve Desktop' : res.error;
      break;
    default:
      return { ok: false, label: macroId, detail: 'Macro khong ton tai' };
  }

  const entry = { action: macroId, profile: 'macro', label: `${label}: ${detail}`, at: new Date().toLocaleTimeString('vi-VN') };
  actionHistory.unshift(entry);
  actionHistory = actionHistory.slice(0, 20);
  broadcastSSE('action_ack', entry);
  return { ok: res.ok, label, detail };
}

// --------------------------------------------------------------------------
// Automation: ntfy Vibration Bridge + Paginated Push + Web Watchers
// --------------------------------------------------------------------------
function toAsciiHeader(str) {
  return String(str || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/Đ/g, 'D')
    .replace(/[^\x20-\x7E]/g, '')
    .slice(0, 80);
}

async function sendWatchNotification({ title, message, priority = 'default', tags = 'bell', topic = '' }) {
  const targetTopic = (topic || autoConfig.ntfyTopic || '').trim();
  const serverBase = (autoConfig.ntfyServer || 'https://ntfy.sh').replace(/\/+$/, '');
  const cleanTitle = String(title || 'Watch5 Thông báo').slice(0, 90);
  const cleanMsg = String(message || '').slice(0, 500);
  const prioMap = { min: 1, low: 2, default: 3, high: 4, urgent: 5, max: 5 };
  const prioNum = typeof priority === 'number' ? priority : (prioMap[String(priority).toLowerCase()] || 3);
  const tagArr = Array.isArray(tags) ? tags : String(tags || 'bell').split(',').map((s) => s.trim()).filter(Boolean);

  let ntfyResult = { sent: false, reason: 'Chưa cấu hình topic ntfy' };

  if (targetTopic) {
    try {
      // JSON publish preserves 100% full Vietnamese diacritics in BOTH title and message
      const resp = await fetch(serverBase, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json; charset=utf-8' },
        body: JSON.stringify({
          topic: targetTopic,
          title: cleanTitle,
          message: cleanMsg || cleanTitle,
          priority: prioNum,
          tags: tagArr,
        }),
        signal: AbortSignal.timeout(8000),
      });
      ntfyResult = { sent: resp.ok, status: resp.status, topic: targetTopic };
    } catch (err) {
      ntfyResult = { sent: false, error: err.message, topic: targetTopic };
    }
  }

  const record = {
    id: crypto.randomBytes(4).toString('hex'),
    title: cleanTitle,
    message: cleanMsg,
    priority,
    ntfy: ntfyResult,
    at: new Date().toLocaleTimeString('vi-VN'),
  };
  notificationLog.unshift(record);
  notificationLog = notificationLog.slice(0, 30);

  // Also broadcast to connected phone/web hub (instant HUD toast + beep)
  broadcastSSE('notify', record);
  return { ok: true, record, ntfy: ntfyResult };
}

function paginateForWatch(text, header = 'AI', lineMax = 40) {
  const clean = String(text || '')
    .replace(/\r/g, '')
    .replace(/[*#`_]/g, '')
    .replace(/\s+/g, ' ')
    .trim();

  if (!clean) return [{ title: header, artist: 'Khong co noi dung' }];

  const words = clean.split(' ');
  const lines = [];
  let curr = '';
  for (const w of words) {
    if ((curr + ' ' + w).trim().length <= lineMax) {
      curr = (curr + ' ' + w).trim();
    } else {
      if (curr) lines.push(curr);
      curr = w.slice(0, lineMax);
    }
  }
  if (curr) lines.push(curr);

  const pages = [];
  for (let i = 0; i < lines.length; i += 2) {
    const pNum = Math.floor(i / 2) + 1;
    const total = Math.ceil(lines.length / 2);
    pages.push({
      title: `[${pNum}/${total}] ${lines[i]}`,
      artist: lines[i + 1] || `(${header} - Het trang)`,
    });
  }
  return pages;
}

async function checkWatcher(w, forceNotify = false) {
  try {
    const resp = await fetch(w.url, {
      headers: { 'User-Agent': 'Watch5Hub-Watcher/1.0' },
      signal: AbortSignal.timeout(10000),
    });
    const html = await resp.text();
    // Strip scripts/styles/tags for cleaner change detection
    const text = html
      .replace(/<script[\s\S]*?<\/script>/gi, ' ')
      .replace(/<style[\s\S]*?<\/style>/gi, ' ')
      .replace(/<[^>]+>/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();

    const kw = (w.keyword || '').trim();
    let hashTarget = text;
    let keywordMatched = true;
    if (kw) {
      const lower = text.toLowerCase();
      const idx = lower.indexOf(kw.toLowerCase());
      keywordMatched = idx !== -1;
      hashTarget = keywordMatched ? text.slice(Math.max(0, idx - 80), idx + 200) : '__NOT_FOUND__';
    }

    const hash = crypto.createHash('sha1').update(hashTarget).digest('hex').slice(0, 12);
    const prevHash = w.lastHash;
    w.lastHash = hash;
    w.lastCheckedAt = new Date().toLocaleTimeString('vi-VN');
    w.lastStatus = kw ? (keywordMatched ? `Co tu khoa "${kw}"` : `Chua thay "${kw}"`) : `HTTP ${resp.status} (${text.length} chars)`;

    const changed = Boolean(prevHash && prevHash !== hash);
    if (changed || forceNotify) {
      if (changed) w.lastChangedAt = w.lastCheckedAt;
      const msg = changed
        ? `[${w.name}] Trang vua thay doi! ${w.lastStatus}`
        : `[${w.name}] Kiem tra thu cong: ${w.lastStatus}`;
      await sendWatchNotification({
        title: `Web Watcher: ${w.name}`,
        message: msg,
        priority: changed ? 'high' : 'default',
        tags: changed ? 'rotating_light' : 'eyes',
      });
      if (changed) {
        const snippet = hashTarget === '__NOT_FOUND__' ? w.lastStatus : hashTarget.slice(0, 260);
        broadcastSSE('push_pages', {
          source: `Watcher: ${w.name}`,
          pages: paginateForWatch(snippet, w.name),
        });
      }
    }

    saveAutoConfig();
    broadcastSSE('watchers', { watchers: autoConfig.watchers });
    return { ok: true, changed, watcher: w };
  } catch (err) {
    w.lastCheckedAt = new Date().toLocaleTimeString('vi-VN');
    w.lastStatus = `Loi: ${err.message.slice(0, 48)}`;
    saveAutoConfig();
    broadcastSSE('watchers', { watchers: autoConfig.watchers });
    return { ok: false, error: err.message, watcher: w };
  }
}

// Periodic Web Watcher Scheduler (checks every 60s if any watcher is due)
const watcherLastRunMs = new Map();
setInterval(() => {
  const now = Date.now();
  for (const w of autoConfig.watchers) {
    if (!w.enabled) continue;
    const intervalMs = Math.max(1, Number(w.intervalMin) || 10) * 60 * 1000;
    const lastMs = watcherLastRunMs.get(w.id) || 0;
    if (now - lastMs >= intervalMs) {
      watcherLastRunMs.set(w.id, now);
      checkWatcher(w, false);
    }
  }
}, 30000);

// --------------------------------------------------------------------------
// Live Feeds & Gemini AI
// --------------------------------------------------------------------------
async function fetchLiveFeed(type, city = 'Ho Chi Minh') {
  if (type === 'pc') {
    const ps = `
      $procs = Get-Process | Sort-Object WorkingSet64 -Descending | Select-Object -First 3 | ForEach-Object { "$($_.ProcessName):$([math]::Round($_.WorkingSet64/1MB))MB" };
      $disk = Get-PSDrive C -ErrorAction SilentlyContinue;
      $freeGb = if ($disk) { [math]::Round($disk.Free/1GB, 1) } else { 0 };
      Write-Output ("C_FREE=" + $freeGb + "GB|TOP=" + ($procs -join ", "))
    `;
    const r = await runPowerShell(ps, 5000);
    const parts = (r.stdout || '').split('|');
    const t = latestTelemetry;
    return {
      ok: true,
      source: 'PC Summary',
      pages: [
        { title: `[1/2] CPU ${t.cpu}% | RAM ${t.ramUsedGb}/${t.ramTotalGb}GB`, artist: `${parts[0] || 'C:?'} | Up ${t.uptimeMin}p` },
        { title: `[2/2] Top RAM tren PC`, artist: (parts[1] || '').replace('TOP=', '').slice(0, 52) },
      ],
    };
  }

  if (type === 'crypto') {
    try {
      const url = 'https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22%5D';
      const resp = await fetch(url, { signal: AbortSignal.timeout(6000) });
      const arr = await resp.json();
      const pages = arr.map((item, idx) => {
        const sym = item.symbol.replace('USDT', '');
        const price = Number(item.lastPrice).toLocaleString('en-US', { maximumFractionDigits: 2 });
        const chg = Number(item.priceChangePercent).toFixed(2);
        return { title: `[${idx + 1}/${arr.length}] ${sym}: $${price}`, artist: `24h: ${Number(chg) >= 0 ? '+' : ''}${chg}% | << >> tiep` };
      });
      return { ok: true, source: 'Binance Live', pages };
    } catch (err) {
      return { ok: false, source: 'Crypto', pages: [{ title: 'Loi lay gia Crypto', artist: err.message.slice(0, 44) }] };
    }
  }

  if (type === 'weather') {
    try {
      const q = encodeURIComponent(city || 'Ho Chi Minh');
      const resp = await fetch(`https://wttr.in/${q}?format=j1`, { headers: { 'User-Agent': 'Watch5Hub/1.0' }, signal: AbortSignal.timeout(7000) });
      const data = await resp.json();
      const cur = data.current_condition?.[0];
      const today = data.weather?.[0];
      const desc = cur?.weatherDesc?.[0]?.value || 'Clear';
      return {
        ok: true,
        source: `Thoi tiet ${city}`,
        pages: [
          { title: `[1/2] ${city}: ${cur?.temp_C ?? '?'}C (Cam ${cur?.FeelsLikeC ?? '?'}C)`, artist: `${desc} | Am ${cur?.humidity ?? '?'}%` },
          { title: `[2/2] Hom nay: ${today?.mintempC ?? '?'}C - ${today?.maxtempC ?? '?'}C`, artist: `Gio ${cur?.windspeedKmph ?? '?'}km/h | UV ${cur?.uvIndex ?? '?'}` },
        ],
      };
    } catch (err) {
      return { ok: false, source: 'Weather', pages: [{ title: 'Loi lay thoi tiet', artist: err.message.slice(0, 44) }] };
    }
  }

  if (type === 'hn') {
    try {
      const idsResp = await fetch('https://hacker-news.firebaseio.com/v0/topstories.json', { signal: AbortSignal.timeout(6000) });
      const ids = (await idsResp.json()).slice(0, 5);
      const stories = await Promise.all(
        ids.map((id) => fetch(`https://hacker-news.firebaseio.com/v0/item/${id}.json`, { signal: AbortSignal.timeout(5000) }).then((r) => r.json()))
      );
      return {
        ok: true,
        source: 'Hacker News',
        pages: stories.map((s, idx) => ({ title: `[${idx + 1}/${stories.length}] ${(s.title || '').slice(0, 46)}`, artist: `${s.score || 0} pts | ${s.descendants || 0} cmt` })),
      };
    } catch (err) {
      return { ok: false, source: 'Hacker News', pages: [{ title: 'Loi tai tin HN', artist: err.message.slice(0, 44) }] };
    }
  }

  return { ok: false, source: type, pages: [{ title: 'Nguon tin khong hop le', artist: type }] };
}

async function askGeminiForWatch(prompt, apiKey, modelName, notifyNtfy = true) {
  const key = apiKey || process.env.GEMINI_API_KEY || '';
  const primary = (modelName || process.env.GEMINI_MODEL || 'gemini-helium').trim();
  if (!key) return { ok: false, pages: [{ title: 'Chua co GEMINI_API_KEY', artist: 'Nhap key o tab AI hoac dung Feed' }] };
  const candidates = [...new Set([primary, 'gemini-3.8-flash'])];
  let lastErr = 'Không nhận được phản hồi';
  try {
    for (const model of candidates) {
      const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(key)}`;
      const resp = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        signal: AbortSignal.timeout(25000),
        body: JSON.stringify({
          contents: [{ parts: [{ text: `Trả lời ngắn gọn, rõ ràng bằng tiếng Việt có dấu (khoảng 50-90 từ, không markdown thừa) để đọc trực tiếp trên thông báo đồng hồ thông minh. Câu hỏi: ${prompt}` }] }],
        }),
      });
      const data = await resp.json();
      if (!resp.ok) {
        lastErr = `[${model}] ${data?.error?.message || `HTTP ${resp.status}`}`;
        if ([404, 429, 503].includes(resp.status) || /not found|supported|high demand|overloaded/i.test(lastErr)) continue;
        return { ok: false, error: lastErr, pages: [{ title: 'Loi Gemini API', artist: lastErr.slice(0, 48) }] };
      }
      const answer = (data?.candidates?.[0]?.content?.parts?.[0]?.text || 'Không có phản hồi').replace(/[*#`_]/g, '').trim();
      let ntfy = null;
      if (notifyNtfy) {
        const pushed = await sendWatchNotification({
          title: `AI: ${String(prompt).slice(0, 46)}`,
          message: answer.slice(0, 460),
          priority: 'high',
          tags: 'sparkles',
        });
        ntfy = pushed.ntfy;
      }
      return { ok: true, model, raw: answer, ntfy, pages: paginateForWatch(answer, 'Gemini') };
    }
    return { ok: false, error: lastErr, pages: [{ title: 'Loi Gemini API', artist: lastErr.slice(0, 48) }] };
  } catch (err) {
    return { ok: false, error: err.message, pages: [{ title: 'Loi ket noi Gemini', artist: err.message.slice(0, 48) }] };
  }
}

function runHealthParser(args) {
  return new Promise((resolve) => {
    const script = path.join(TOOLS_DIR, 'parse_gadgetbridge_db.py');
    execFile('python', [script, ...args], { timeout: 15000, maxBuffer: 5 * 1024 * 1024 }, (err, stdout, stderr) => {
      if (err) return resolve({ ok: false, error: stderr || err.message });
      try { resolve(JSON.parse(stdout)); } catch (e) { resolve({ ok: false, error: `Parse JSON error: ${e.message}` }); }
    });
  });
}

// --------------------------------------------------------------------------
// Helpers
// --------------------------------------------------------------------------
function broadcastSSE(event, data) {
  const payload = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
  for (const res of sseClients) {
    try { res.write(payload); } catch { sseClients.delete(res); }
  }
}

function getPendingApprovalList() {
  return Array.from(pendingApprovals.values()).map(({ id, question, detail, left, center, right, createdAt, expiresAt }) => ({
    id, question, detail, left, center, right, createdAt, expiresAt,
  }));
}

function getLanUrls() {
  const nets = os.networkInterfaces();
  const urls = [];
  for (const name of Object.keys(nets)) {
    const lower = name.toLowerCase();
    for (const net of nets[name] || []) {
      if (net.family === 'IPv4' && !net.internal) {
        const isVirtual = lower.includes('vethernet') || lower.includes('wsl') || lower.includes('virtual') || lower.includes('vmware') || lower.includes('vbox') || lower.includes('docker');
        urls.push({ iface: name, ip: net.address, url: `http://${net.address}:${PORT}`, preferred: !isVirtual });
      }
    }
  }
  urls.sort((a, b) => Number(b.preferred) - Number(a.preferred));
  return urls;
}

function readRawBody(req, maxBytes = 60 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) { req.destroy(); reject(new Error('Body too large')); return; }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

async function readJsonBody(req) {
  const buf = await readRawBody(req, 2 * 1024 * 1024);
  const str = buf.toString('utf8').trim();
  return str ? JSON.parse(str) : {};
}

function sendJson(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', 'Access-Control-Allow-Origin': '*' });
  res.end(JSON.stringify(data));
}

function serveFile(res, baseDir, relPath) {
  const filePath = path.normalize(path.join(baseDir, relPath));
  if (!filePath.startsWith(baseDir)) { res.writeHead(403); res.end('Forbidden'); return; }
  fs.readFile(filePath, (err, content) => {
    if (err) { res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); res.end('Not found'); return; }
    const ext = path.extname(filePath).toLowerCase();
    res.writeHead(200, { 'Content-Type': MIME_TYPES[ext] || 'application/octet-stream', 'Cache-Control': 'no-cache' });
    res.end(content);
  });
}

// --------------------------------------------------------------------------
// HTTP Router
// --------------------------------------------------------------------------
const server = http.createServer(async (req, res) => {
  const parsed = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  const pathname = parsed.pathname;

  if (req.method === 'OPTIONS') {
    res.writeHead(204, { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type' });
    res.end();
    return;
  }

  if (req.method === 'GET' && pathname === '/api/info') {
    return sendJson(res, 200, {
      ok: true,
      version: '3.0',
      port: PORT,
      hostname: os.hostname(),
      lanUrls: getLanUrls(),
      telemetry: latestTelemetry,
      remoteProfile,
      customHud: customHudMessage,
      proximity: proximityState,
      automation: {
        ntfyServer: autoConfig.ntfyServer,
        ntfyTopic: autoConfig.ntfyTopic,
        notifyOnAsk: autoConfig.notifyOnAsk,
        watchers: autoConfig.watchers,
        pendingApprovals: getPendingApprovalList(),
        notificationLog,
      },
      actionHistory,
      watchfaceReady: fs.existsSync(path.join(WATCHFACE_DIR, 'preview_all_stages.png')),
    });
  }

  if (req.method === 'GET' && pathname === '/api/events') {
    res.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache, no-transform', 'Connection': 'keep-alive', 'Access-Control-Allow-Origin': '*' });
    res.write(`event: init\ndata: ${JSON.stringify({
      telemetry: latestTelemetry,
      customHud: customHudMessage,
      remoteProfile,
      proximity: proximityState,
      lanUrls: getLanUrls(),
      automation: {
        ntfyServer: autoConfig.ntfyServer,
        ntfyTopic: autoConfig.ntfyTopic,
        notifyOnAsk: autoConfig.notifyOnAsk,
        watchers: autoConfig.watchers,
        pendingApprovals: getPendingApprovalList(),
        notificationLog,
      },
    })}\n\n`);
    sseClients.add(res);
    req.on('close', () => sseClients.delete(res));
    return;
  }

  // ---- Remote & Macros & HUD ----
  if (req.method === 'POST' && pathname === '/api/remote') {
    try {
      const body = await readJsonBody(req);
      remoteProfile = ['slides', 'media', 'scroll'].includes(body.profile) ? body.profile : remoteProfile;
      return sendJson(res, 200, await sendWindowsKey(String(body.action || ''), remoteProfile));
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/remote-profile') {
    try {
      const body = await readJsonBody(req);
      if (['slides', 'media', 'scroll'].includes(body.profile)) {
        remoteProfile = body.profile;
        broadcastSSE('telemetry', { telemetry: latestTelemetry, customHud: customHudMessage, remoteProfile, proximity: proximityState });
        return sendJson(res, 200, { ok: true, remoteProfile });
      }
      return sendJson(res, 400, { ok: false, error: 'Invalid profile' });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/macro') {
    try {
      const body = await readJsonBody(req);
      return sendJson(res, 200, await runWindowsMacro(String(body.macro || '')));
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/hud') {
    try {
      const body = await readJsonBody(req);
      if (body.clear) customHudMessage = null;
      else {
        const ttlSec = Math.max(5, Math.min(3600, Number(body.ttl) || 60));
        customHudMessage = { title: String(body.title || 'PC Alert').slice(0, 64), artist: String(body.artist || 'Watch5 Hub').slice(0, 64), expiresAt: Date.now() + ttlSec * 1000 };
      }
      broadcastSSE('hud', { customHud: customHudMessage });
      return sendJson(res, 200, { ok: true, customHud: customHudMessage });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // ---- Automation v3 APIs (for Muse / AI Agents / Scripts) ----
  if (req.method === 'POST' && pathname === '/api/automation/config') {
    try {
      const body = await readJsonBody(req);
      if (typeof body.ntfyTopic === 'string') autoConfig.ntfyTopic = body.ntfyTopic.trim();
      if (typeof body.ntfyServer === 'string' && body.ntfyServer.trim()) autoConfig.ntfyServer = body.ntfyServer.trim();
      if (typeof body.notifyOnAsk === 'boolean') autoConfig.notifyOnAsk = body.notifyOnAsk;
      saveAutoConfig();
      broadcastSSE('auto_config', { ntfyServer: autoConfig.ntfyServer, ntfyTopic: autoConfig.ntfyTopic, notifyOnAsk: autoConfig.notifyOnAsk });
      return sendJson(res, 200, { ok: true, ntfyServer: autoConfig.ntfyServer, ntfyTopic: autoConfig.ntfyTopic, notifyOnAsk: autoConfig.notifyOnAsk });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // Real Watch Vibration Notification (ntfy + SSE)
  if (req.method === 'POST' && pathname === '/api/notify') {
    try {
      const body = await readJsonBody(req);
      const result = await sendWatchNotification(body);
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // Push Multi-page Report / AI Summary to Watch Reader
  if (req.method === 'POST' && pathname === '/api/push-pages') {
    try {
      const body = await readJsonBody(req);
      const source = String(body.source || 'Muse Agent').slice(0, 32);
      const pages = Array.isArray(body.pages) && body.pages.length
        ? body.pages.map((p) => ({ title: String(p.title || '').slice(0, 56), artist: String(p.artist || '').slice(0, 56) }))
        : paginateForWatch(String(body.text || ''), source);
      broadcastSSE('push_pages', { source, pages });
      if (body.notify) {
        await sendWatchNotification({
          title: `${source} (${pages.length} trang)`,
          message: pages[0]?.title || 'Co bao cao moi tren Watch5 Hub',
          priority: body.priority || 'default',
          tags: 'page_facing_up',
        });
      }
      return sendJson(res, 200, { ok: true, source, pageCount: pages.length, pages });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // 2-Way Human-in-the-Loop Wrist Approval (Long-Polling!)
  if (req.method === 'POST' && pathname === '/api/ask-watch') {
    try {
      const body = await readJsonBody(req);
      const id = crypto.randomBytes(4).toString('hex');
      const timeoutSec = Math.max(5, Math.min(300, Number(body.timeout) || 90));
      const reqObj = {
        id,
        question: String(body.question || 'Xac nhan hanh dong?').slice(0, 56),
        detail: String(body.detail || '').slice(0, 200),
        left: String(body.left || 'Huy').slice(0, 14),
        center: String(body.center || 'Xem').slice(0, 14),
        right: String(body.right || 'DUYET').slice(0, 14),
        createdAt: new Date().toLocaleTimeString('vi-VN'),
        expiresAt: Date.now() + timeoutSec * 1000,
      };

      const shouldNotify = body.notify !== undefined ? Boolean(body.notify) : autoConfig.notifyOnAsk;
      if (shouldNotify) {
        sendWatchNotification({
          title: `Can duyet tren dong ho!`,
          message: `${reqObj.question} (<< ${reqObj.left} | >> ${reqObj.right})`,
          priority: 'high',
          tags: 'warning',
        });
      }

      const answer = await new Promise((resolve) => {
        const timer = setTimeout(() => {
          pendingApprovals.delete(id);
          broadcastSSE('ask_resolved', { id, choice: 'timeout', label: 'Het gio' });
          resolve({ ok: false, timeout: true, id, choice: 'timeout', label: 'Het gio' });
        }, timeoutSec * 1000);

        pendingApprovals.set(id, { ...reqObj, resolve, timer });
        broadcastSSE('ask_watch', reqObj);
      });

      return sendJson(res, 200, answer);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/ask-watch/answer') {
    try {
      const body = await readJsonBody(req);
      const item = pendingApprovals.get(String(body.id || ''));
      if (!item) return sendJson(res, 404, { ok: false, error: 'Yeu cau da het han hoac da tra loi' });
      const choice = ['left', 'center', 'right'].includes(body.choice) ? body.choice : 'center';
      const label = item[choice] || choice;
      clearTimeout(item.timer);
      pendingApprovals.delete(item.id);
      const result = { ok: true, id: item.id, choice, label, answeredAt: new Date().toLocaleTimeString('vi-VN') };
      item.resolve(result);
      broadcastSSE('ask_resolved', result);
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // Web Watchers CRUD
  if (req.method === 'GET' && pathname === '/api/watchers') {
    return sendJson(res, 200, { ok: true, watchers: autoConfig.watchers });
  }

  if (req.method === 'POST' && pathname === '/api/watchers') {
    try {
      const body = await readJsonBody(req);
      const urlStr = String(body.url || '').trim();
      if (!/^https?:\/\//i.test(urlStr)) return sendJson(res, 400, { ok: false, error: 'URL phai bat dau bang http:// hoac https://' });
      const w = {
        id: crypto.randomBytes(4).toString('hex'),
        name: String(body.name || new URL(urlStr).hostname).slice(0, 32),
        url: urlStr,
        keyword: String(body.keyword || '').trim().slice(0, 60),
        intervalMin: Math.max(1, Math.min(1440, Number(body.intervalMin) || 10)),
        enabled: true,
        lastHash: '',
        lastStatus: 'Chua kiem tra',
        lastCheckedAt: null,
        lastChangedAt: null,
      };
      autoConfig.watchers.push(w);
      saveAutoConfig();
      watcherLastRunMs.set(w.id, Date.now());
      const checkRes = await checkWatcher(w, false);
      return sendJson(res, 200, { ok: true, watcher: w, initialCheck: checkRes });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/watchers/check') {
    try {
      const body = await readJsonBody(req);
      const w = autoConfig.watchers.find((x) => x.id === body.id);
      if (!w) return sendJson(res, 404, { ok: false, error: 'Khong tim thay watcher' });
      watcherLastRunMs.set(w.id, Date.now());
      const result = await checkWatcher(w, Boolean(body.forceNotify));
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'DELETE' && pathname.startsWith('/api/watchers/')) {
    const id = pathname.replace('/api/watchers/', '').trim();
    autoConfig.watchers = autoConfig.watchers.filter((x) => x.id !== id);
    saveAutoConfig();
    broadcastSSE('watchers', { watchers: autoConfig.watchers });
    return sendJson(res, 200, { ok: true, watchers: autoConfig.watchers });
  }

  // ---- Scheduled Reminders (auto-fire via ntfy -> Phone -> Mi Fitness -> Watch) ----
  if (req.method === 'GET' && pathname === '/api/reminders') {
    return sendJson(res, 200, { ok: true, reminders: autoConfig.reminders });
  }

  if (req.method === 'POST' && pathname === '/api/reminders') {
    try {
      const body = await readJsonBody(req);
      const timeRaw = String(body.time || '').trim();
      if (!/^\d{1,2}:\d{2}$/.test(timeRaw)) {
        return sendJson(res, 400, { ok: false, error: 'Gio nhac phai theo dinh dang HH:MM (VD: 08:30)' });
      }
      const [hh, mm] = timeRaw.split(':').map((n) => Number(n));
      if (hh < 0 || hh > 23 || mm < 0 || mm > 59) {
        return sendJson(res, 400, { ok: false, error: 'Gio hoac phut khong hop le' });
      }
      const normTime = `${String(hh).padStart(2, '0')}:${String(mm).padStart(2, '0')}`;
      const rem = {
        id: crypto.randomBytes(4).toString('hex'),
        time: normTime,
        title: String(body.title || 'Nhac nho Watch5').trim().slice(0, 60),
        message: String(body.message || '').trim().slice(0, 240),
        repeatDaily: body.repeatDaily !== false,
        enabled: true,
        lastFiredDate: '',
      };
      autoConfig.reminders.push(rem);
      autoConfig.reminders.sort((a, b) => a.time.localeCompare(b.time));
      saveAutoConfig();
      broadcastSSE('reminders', { reminders: autoConfig.reminders });
      return sendJson(res, 200, { ok: true, reminder: rem, reminders: autoConfig.reminders });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/reminders/toggle') {
    try {
      const body = await readJsonBody(req);
      const r = autoConfig.reminders.find((x) => x.id === String(body.id || ''));
      if (!r) return sendJson(res, 404, { ok: false, error: 'Khong tim thay lich nhac' });
      r.enabled = typeof body.enabled === 'boolean' ? body.enabled : !r.enabled;
      saveAutoConfig();
      broadcastSSE('reminders', { reminders: autoConfig.reminders });
      return sendJson(res, 200, { ok: true, reminder: r, reminders: autoConfig.reminders });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/reminders/test') {
    try {
      const body = await readJsonBody(req);
      const r = autoConfig.reminders.find((x) => x.id === String(body.id || ''));
      if (!r) return sendJson(res, 404, { ok: false, error: 'Khong tim thay lich nhac' });
      const resNotif = await sendWatchNotification({
        title: `[${r.time}] ${r.title}`,
        message: r.message || r.title,
        priority: 'high',
        tags: 'alarm_clock',
      });
      return sendJson(res, 200, resNotif);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'DELETE' && pathname.startsWith('/api/reminders/')) {
    const id = pathname.replace('/api/reminders/', '').trim();
    autoConfig.reminders = autoConfig.reminders.filter((x) => x.id !== id);
    saveAutoConfig();
    broadcastSSE('reminders', { reminders: autoConfig.reminders });
    return sendJson(res, 200, { ok: true, reminders: autoConfig.reminders });
  }

  // ---- Muse Information Briefings (Web + Watch Pages + optional ntfy) ----
  if (req.method === 'GET' && pathname === '/api/briefings') {
    return sendJson(res, 200, { ok: true, briefings: autoConfig.briefings });
  }

  if (req.method === 'POST' && pathname === '/api/briefings') {
    try {
      const body = await readJsonBody(req);
      const source = String(body.source || 'Muse AI').trim().slice(0, 32);
      const title = String(body.title || 'Thong tin moi').trim().slice(0, 80);
      const content = String(body.content || body.text || '').trim().slice(0, 2000);
      if (!content) return sendJson(res, 400, { ok: false, error: 'Noi dung thong tin dang rong' });

      const pushToWatch = body.pushToWatch !== false;
      const notifyNtfy = Boolean(body.notifyNtfy);
      const pages = paginateForWatch(`${title}: ${content}`, source);

      if (pushToWatch) {
        broadcastSSE('push_pages', { source, pages, at: new Date().toLocaleTimeString('vi-VN') });
      }
      let ntfyResult = null;
      if (notifyNtfy) {
        const sent = await sendWatchNotification({
          title: `[${source}] ${title}`,
          message: content.slice(0, 320),
          priority: String(body.priority || 'default'),
          tags: String(body.tags || 'information_source'),
        });
        ntfyResult = sent.ntfy;
      }

      const item = {
        id: crypto.randomBytes(4).toString('hex'),
        source,
        title,
        content,
        pageCount: pages.length,
        ntfySent: Boolean(ntfyResult && ntfyResult.sent),
        createdAt: new Date().toLocaleString('vi-VN'),
      };
      autoConfig.briefings.unshift(item);
      autoConfig.briefings = autoConfig.briefings.slice(0, 25);
      saveAutoConfig();
      broadcastSSE('briefings', { briefings: autoConfig.briefings });
      return sendJson(res, 200, { ok: true, briefing: item, pages, ntfy: ntfyResult });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'DELETE' && pathname.startsWith('/api/briefings/')) {
    const id = pathname.replace('/api/briefings/', '').trim();
    autoConfig.briefings = autoConfig.briefings.filter((x) => x.id !== id);
    saveAutoConfig();
    broadcastSSE('briefings', { briefings: autoConfig.briefings });
    return sendJson(res, 200, { ok: true, briefings: autoConfig.briefings });
  }

  // ---- Feeds, AI, Nav Route Proxy, Proximity, Health ----
  if (req.method === 'GET' && pathname === '/api/nav-route') {
    try {
      const from = (parsed.searchParams.get('from') || '').split(',');
      const to = (parsed.searchParams.get('to') || '').split(',');
      if (from.length !== 2 || to.length !== 2) return sendJson(res, 400, { ok: false, error: 'Missing from/to' });
      const [lat1, lon1] = from;
      const [lat2, lon2] = to;
      for (const base of [
        'https://router.project-osrm.org/route/v1/driving',
        'https://routing.openstreetmap.de/routed-car/route/v1/driving',
      ]) {
        try {
          const r = await fetch(`${base}/${lon1},${lat1};${lon2},${lat2}?steps=true&overview=false`, {
            headers: { 'User-Agent': 'Watch5SuperHub/2.4' },
            signal: AbortSignal.timeout(10000),
          });
          if (r.ok) return sendJson(res, 200, await r.json());
        } catch { /* try next */ }
      }
      return sendJson(res, 502, { ok: false, error: 'Route servers unreachable' });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'GET' && pathname === '/api/feed') {
    return sendJson(res, 200, await fetchLiveFeed(parsed.searchParams.get('type') || 'pc', parsed.searchParams.get('city') || 'Ho Chi Minh'));
  }

  if (req.method === 'POST' && pathname === '/api/ai') {
    try {
      const body = await readJsonBody(req);
      return sendJson(res, 200, await askGeminiForWatch(String(body.prompt || ''), String(body.apiKey || ''), String(body.model || ''), body.notifyNtfy !== false));
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/proximity/config') {
    try {
      const body = await readJsonBody(req);
      if (typeof body.enabled === 'boolean') proximityState.enabled = body.enabled;
      if (body.timeoutSec) proximityState.timeoutSec = Math.max(10, Math.min(300, Number(body.timeoutSec)));
      proximityState.status = proximityState.enabled ? 'armed' : 'idle';
      if (proximityState.enabled) proximityState.lastHeartbeatAt = Date.now();
      broadcastSSE('proximity', proximityState);
      return sendJson(res, 200, { ok: true, proximity: proximityState });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'POST' && pathname === '/api/proximity/heartbeat') {
    proximityState.lastHeartbeatAt = Date.now();
    if (proximityState.enabled && proximityState.status !== 'armed') proximityState.status = 'armed';
    return sendJson(res, 200, { ok: true, proximity: proximityState });
  }

  if (req.method === 'POST' && pathname === '/api/proximity/disconnect') {
    proximityState.status = 'locked';
    proximityState.lastLockedAt = new Date().toLocaleTimeString('vi-VN');
    const r = await runWindowsMacro('lock');
    broadcastSSE('proximity', proximityState);
    return sendJson(res, 200, { ok: r.ok, proximity: proximityState });
  }

  if (req.method === 'GET' && pathname === '/api/health/demo') {
    return sendJson(res, 200, await runHealthParser(['--demo']));
  }

  if (req.method === 'POST' && pathname === '/api/health/upload') {
    try {
      const buf = await readRawBody(req, 60 * 1024 * 1024);
      if (!buf.length) return sendJson(res, 400, { ok: false, error: 'File rong' });
      const dbPath = path.join(DATA_DIR, 'uploaded_gadgetbridge.db');
      fs.writeFileSync(dbPath, buf);
      return sendJson(res, 200, await runHealthParser(['--db', dbPath]));
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (req.method === 'GET' && pathname.startsWith('/watchface/')) {
    return serveFile(res, WATCHFACE_DIR, pathname.replace('/watchface/', ''));
  }

  if (req.method === 'GET' && (pathname === '/muse' || pathname === '/muse/')) {
    return serveFile(res, PUBLIC_DIR, 'muse.html');
  }

  if (req.method === 'GET') {
    const rel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
    return serveFile(res, PUBLIC_DIR, rel);
  }

  res.writeHead(404);
  res.end('Not found');
});

async function checkScheduledReminders() {
  if (!autoConfig.reminders || !autoConfig.reminders.length) return;
  const now = new Date();
  const hhmm = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;
  const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
  let changed = false;

  for (const r of autoConfig.reminders) {
    if (!r.enabled) continue;
    if (r.time === hhmm && r.lastFiredDate !== today) {
      r.lastFiredDate = today;
      if (!r.repeatDaily) r.enabled = false;
      changed = true;
      await sendWatchNotification({
        title: `[${r.time}] ${r.title}`,
        message: r.message || r.title,
        priority: 'high',
        tags: 'alarm_clock',
      });
    }
  }
  if (changed) {
    saveAutoConfig();
    broadcastSSE('reminders', { reminders: autoConfig.reminders });
  }
}

pollBattery();
setInterval(sampleTelemetry, 2500);
setInterval(pollBattery, 30000);
setInterval(checkScheduledReminders, 15000);

server.listen(PORT, '0.0.0.0', () => {
  const urls = getLanUrls();
  console.log('\n======================================================');
  console.log('  Watch5 Super Hub v3 - Automation & Muse Command Center');
  console.log('======================================================');
  console.log(`  PC Hub   : http://localhost:${PORT}`);
  console.log(`  Muse Web : http://localhost:${PORT}/muse`);
  for (const u of urls) {
    console.log(`  LAN (${u.iface}): ${u.url}${u.preferred ? '  <-- Mo tren Chrome DT' : ''}`);
  }
  console.log('======================================================\n');
});
