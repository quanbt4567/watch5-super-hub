// Vercel Serverless API — Watch5 Super Hub
// Adapted from server.js for Vercel's serverless runtime (Linux, stateless).
// Windows-only features (macros, local telemetry, SSE) return graceful errors.

const crypto = require('crypto');

// ---- Config from environment variables ----
const NTFY_SERVER = (process.env.NTFY_SERVER || 'https://ntfy.sh').trim().replace(/\/+$/, '');
let runtimeNtfyTopic = (process.env.NTFY_TOPIC || '').trim();
const GEMINI_API_KEY = (process.env.GEMINI_API_KEY || '').trim();
const GEMINI_MODEL = (process.env.GEMINI_MODEL || 'gemini-3.8-flash').trim();

// ---- In-memory state (resets on cold start) ----
// For persistent storage, add Vercel KV later.
let watchers = [];
let reminders = [];
let briefings = [];
let notificationLog = [];
let askCounter = 0;
const pendingAsks = new Map();

// ---- Helpers ----
function sendJson(res, status, data) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'Access-Control-Allow-Origin': '*',
  });
  res.end(JSON.stringify(data));
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > 2 * 1024 * 1024) { req.destroy(); reject(new Error('Body too large')); return; }
      chunks.push(chunk);
    });
    req.on('end', () => {
      const str = Buffer.concat(chunks).toString('utf8').trim();
      resolve(str ? JSON.parse(str) : {});
    });
    req.on('error', reject);
  });
}

function paginateForWatch(text, header = 'AI', lineMax = 40) {
  const clean = String(text || '').replace(/\r/g, '').replace(/[*#`_]/g, '').replace(/\s+/g, ' ').trim();
  if (!clean) return [{ title: header, artist: 'Khong co noi dung' }];
  const words = clean.split(' ');
  const lines = [];
  let curr = '';
  for (const w of words) {
    if ((curr + ' ' + w).trim().length <= lineMax) { curr = (curr + ' ' + w).trim(); }
    else { if (curr) lines.push(curr); curr = w.slice(0, lineMax); }
  }
  if (curr) lines.push(curr);
  const pages = [];
  for (let i = 0; i < lines.length; i += 2) {
    const pNum = Math.floor(i / 2) + 1;
    const total = Math.ceil(lines.length / 2);
    pages.push({ title: `[${pNum}/${total}] ${lines[i]}`, artist: lines[i + 1] || `(${header} - Het trang)` });
  }
  return pages;
}

async function sendWatchNotification({ title, message, priority = 'default', tags = 'bell', topic = '' }) {
  const targetTopic = String(topic || runtimeNtfyTopic || process.env.NTFY_TOPIC || '').trim();
  const cleanTitle = String(title || 'Watch5 Thông báo').slice(0, 90);
  const cleanMsg = String(message || '').slice(0, 500);
  const prioMap = { min: 1, low: 2, default: 3, high: 4, urgent: 5, max: 5 };
  const prioNum = typeof priority === 'number' ? priority : (prioMap[String(priority).toLowerCase()] || 3);
  const tagArr = Array.isArray(tags) ? tags : String(tags || 'bell').split(',').map((s) => s.trim()).filter(Boolean);

  let ntfyResult = { sent: false, reason: 'Chua cau hinh topic ntfy' };
  if (targetTopic) {
    try {
      const resp = await fetch(NTFY_SERVER, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json; charset=utf-8' },
        body: JSON.stringify({ topic: targetTopic, title: cleanTitle, message: cleanMsg || cleanTitle, priority: prioNum, tags: tagArr }),
        signal: AbortSignal.timeout(8000),
      });
      ntfyResult = { sent: resp.ok, status: resp.status, topic: targetTopic };
    } catch (err) {
      ntfyResult = { sent: false, error: err.message, topic: targetTopic };
    }
  }

  const record = {
    id: crypto.randomBytes(4).toString('hex'),
    title: cleanTitle, message: cleanMsg, priority, ntfy: ntfyResult,
    at: new Date().toLocaleTimeString('vi-VN'),
  };
  notificationLog.unshift(record);
  notificationLog = notificationLog.slice(0, 30);
  return { ok: true, record, ntfy: ntfyResult };
}

async function askGemini(prompt, apiKey, modelName, notifyNtfy = true, topic = '') {
  const key = apiKey || GEMINI_API_KEY;
  const primary = (modelName || GEMINI_MODEL).trim();
  if (!key) return { ok: false, pages: [{ title: 'Chua co GEMINI_API_KEY', artist: 'Dat env GEMINI_API_KEY tren Vercel' }] };
  const candidates = [...new Set([primary, 'gemini-3.8-flash', 'gemini-3.6-flash', 'gemini-3.5-flash-lite'])];
  let lastErr = 'Không nhận được phản hồi';
  for (const model of candidates) {
    try {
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
        const pushed = await sendWatchNotification({ title: `AI: ${String(prompt).slice(0, 46)}`, message: answer.slice(0, 460), priority: 'high', tags: 'sparkles', topic });
        ntfy = pushed.ntfy;
      }
      return { ok: true, model, raw: answer, ntfy, pages: paginateForWatch(answer, 'Gemini') };
    } catch (err) {
      lastErr = err.message;
      continue;
    }
  }
  return { ok: false, error: lastErr, pages: [{ title: 'Loi Gemini API', artist: lastErr.slice(0, 48) }] };
}

async function checkWatcher(w, forceNotify = false) {
  try {
    const resp = await fetch(w.url, { headers: { 'User-Agent': 'Watch5Hub-Watcher/1.0' }, signal: AbortSignal.timeout(10000) });
    const html = await resp.text();
    const text = html.replace(/<script[\s\S]*?<\/script>/gi, ' ').replace(/<style[\s\S]*?<\/style>/gi, ' ').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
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
      const msg = changed ? `[${w.name}] Trang vua thay doi! ${w.lastStatus}` : `[${w.name}] Kiem tra thu cong: ${w.lastStatus}`;
      await sendWatchNotification({ title: `Web Watcher: ${w.name}`, message: msg, priority: changed ? 'high' : 'default', tags: changed ? 'rotating_light' : 'eyes' });
    }
    return { ok: true, changed, watcher: w };
  } catch (err) {
    w.lastCheckedAt = new Date().toLocaleTimeString('vi-VN');
    w.lastStatus = `Loi: ${err.message.slice(0, 48)}`;
    return { ok: false, error: err.message, watcher: w };
  }
}

async function checkDueReminders() {
  if (!reminders.length) return;
  const now = new Date();
  const hhmm = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;
  const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
  for (const r of reminders) {
    if (!r.enabled) continue;
    if (r.time === hhmm && r.lastFiredDate !== today) {
      r.lastFiredDate = today;
      if (!r.repeatDaily) r.enabled = false;
      await sendWatchNotification({ title: `[${r.time}] ${r.title}`, message: r.message || r.title, priority: 'high', tags: 'alarm_clock' });
    }
  }
}

// ---- Main Handler ----
module.exports = async function handler(req, res) {
  // CORS
  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS',
      'Access-Control-Allow-Headers': 'Content-Type',
    });
    res.end();
    return;
  }

  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  const pathname = url.pathname;
  const searchParams = url.searchParams;

  // Parse body for POST/DELETE
  let body = {};
  if (req.method === 'POST' || req.method === 'DELETE') {
    try { body = await readBody(req); } catch { body = {}; }
  }

  // ---- Cron tick (reminders + watchers) ----
  if (pathname === '/api/cron/tick') {
    // Verify Vercel Cron secret
    const auth = req.headers.authorization || '';
    if (process.env.CRON_SECRET && auth !== `Bearer ${process.env.CRON_SECRET}`) {
      return sendJson(res, 401, { ok: false, error: 'Unauthorized' });
    }
    await checkDueReminders();
    for (const w of watchers) {
      if (!w.enabled) continue;
      const intervalMs = Math.max(1, Number(w.intervalMin) || 10) * 60 * 1000;
      const lastMs = w._lastRunMs || 0;
      if (Date.now() - lastMs >= intervalMs) {
        w._lastRunMs = Date.now();
        await checkWatcher(w, false);
      }
    }
    return sendJson(res, 200, { ok: true, at: new Date().toISOString() });
  }

  // ---- Info ----
  if (pathname === '/api/info') {
    return sendJson(res, 200, {
      ok: true,
      version: '3.0-vercel',
      platform: 'vercel',
      hostname: process.env.VERCEL_URL || 'vercel',
      ntfyServer: NTFY_SERVER,
      ntfyConfigured: Boolean(runtimeNtfyTopic),
      automation: { ntfyTopic: runtimeNtfyTopic, notificationLog },
      geminiConfigured: Boolean(GEMINI_API_KEY),
      watchers, reminders, briefings, notificationLog,
      note: 'Windows macros & SSE khong hoat dong tren Vercel. Dung Muse Web hoac Android app.',
    });
  }

  // ---- ntfy Notification ----
  if (pathname === '/api/notify') {
    try {
      const result = await sendWatchNotification(body);
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // ---- Gemini AI ----
  if (pathname === '/api/ai') {
    try {
      const result = await askGemini(String(body.prompt || ''), String(body.apiKey || ''), String(body.model || ''), body.notifyNtfy !== false, String(body.topic || ''));
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // ---- Push pages to watch ----
  if (pathname === '/api/push-pages') {
    try {
      const source = String(body.source || 'Muse Agent').slice(0, 32);
      const pages = Array.isArray(body.pages) && body.pages.length
        ? body.pages.map((p) => ({ title: String(p.title || '').slice(0, 56), artist: String(p.artist || '').slice(0, 56) }))
        : paginateForWatch(String(body.text || ''), source);
      if (body.notify) {
        await sendWatchNotification({ title: `${source} (${pages.length} trang)`, message: pages[0]?.title || 'Co bao cao moi', priority: body.priority || 'default', tags: 'page_facing_up' });
      }
      return sendJson(res, 200, { ok: true, source, pageCount: pages.length, pages });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // ---- Ask watch (simplified: notify + timeout, no long-poll on Vercel) ----
  if (pathname === '/api/ask-watch') {
    try {
      const question = String(body.question || 'Xac nhan hanh dong?').slice(0, 56);
      const detail = String(body.detail || '').slice(0, 200);
      const left = String(body.left || 'Huy').slice(0, 14);
      const right = String(body.right || 'DUYET').slice(0, 14);
      const id = crypto.randomBytes(4).toString('hex');
      await sendWatchNotification({
        title: 'Can duyet tren dong ho!',
        message: `${question} (<< ${left} | >> ${right})`,
        priority: 'high', tags: 'warning',
      });
      // On Vercel, long-polling is not reliable — return immediately
      return sendJson(res, 200, { ok: true, id, question, detail, left, right, note: 'Tra loi qua POST /api/ask-watch/answer' });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  if (pathname === '/api/ask-watch/answer') {
    try {
      const choice = ['left', 'center', 'right'].includes(body.choice) ? body.choice : 'center';
      const item = pendingAsks.get(String(body.id || ''));
      if (item) { pendingAsks.delete(item.id); item.resolve({ ok: true, choice }); }
      return sendJson(res, 200, { ok: true, choice, answeredAt: new Date().toLocaleTimeString('vi-VN') });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }

  // ---- Watchers CRUD ----
  if (pathname === '/api/watchers' && req.method === 'GET') {
    return sendJson(res, 200, { ok: true, watchers });
  }
  if (pathname === '/api/watchers' && req.method === 'POST') {
    try {
      const urlStr = String(body.url || '').trim();
      if (!/^https?:\/\//i.test(urlStr)) return sendJson(res, 400, { ok: false, error: 'URL phai bat dau bang http:// hoac https://' });
      const w = {
        id: crypto.randomBytes(4).toString('hex'),
        name: String(body.name || new URL(urlStr).hostname).slice(0, 32),
        url: urlStr, keyword: String(body.keyword || '').trim().slice(0, 60),
        intervalMin: Math.max(1, Math.min(1440, Number(body.intervalMin) || 10)),
        enabled: true, lastHash: '', lastStatus: 'Chua kiem tra', lastCheckedAt: null, lastChangedAt: null, _lastRunMs: Date.now(),
      };
      watchers.push(w);
      const checkRes = await checkWatcher(w, false);
      return sendJson(res, 200, { ok: true, watcher: w, initialCheck: checkRes });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname === '/api/watchers/check' && req.method === 'POST') {
    try {
      const w = watchers.find((x) => x.id === body.id);
      if (!w) return sendJson(res, 404, { ok: false, error: 'Khong tim thay watcher' });
      w._lastRunMs = Date.now();
      const result = await checkWatcher(w, Boolean(body.forceNotify));
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname.startsWith('/api/watchers/') && req.method === 'DELETE') {
    const id = pathname.replace('/api/watchers/', '').trim();
    watchers = watchers.filter((x) => x.id !== id);
    return sendJson(res, 200, { ok: true, watchers });
  }

  // ---- Reminders CRUD ----
  if (pathname === '/api/reminders' && req.method === 'GET') {
    return sendJson(res, 200, { ok: true, reminders });
  }
  if (pathname === '/api/reminders' && req.method === 'POST') {
    try {
      const timeRaw = String(body.time || '').trim();
      if (!/^\d{1,2}:\d{2}$/.test(timeRaw)) return sendJson(res, 400, { ok: false, error: 'Gio nhac phai theo dinh dang HH:MM' });
      const [hh, mm] = timeRaw.split(':').map((n) => Number(n));
      if (hh < 0 || hh > 23 || mm < 0 || mm > 59) return sendJson(res, 400, { ok: false, error: 'Gio hoac phut khong hop le' });
      const rem = {
        id: crypto.randomBytes(4).toString('hex'),
        time: `${String(hh).padStart(2, '0')}:${String(mm).padStart(2, '0')}`,
        title: String(body.title || 'Nhac nho Watch5').trim().slice(0, 60),
        message: String(body.message || '').trim().slice(0, 240),
        repeatDaily: body.repeatDaily !== false, enabled: true, lastFiredDate: '',
      };
      reminders.push(rem);
      reminders.sort((a, b) => a.time.localeCompare(b.time));
      return sendJson(res, 200, { ok: true, reminder: rem, reminders });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname === '/api/reminders/toggle' && req.method === 'POST') {
    try {
      const r = reminders.find((x) => x.id === String(body.id || ''));
      if (!r) return sendJson(res, 404, { ok: false, error: 'Khong tim thay lich nhac' });
      r.enabled = typeof body.enabled === 'boolean' ? body.enabled : !r.enabled;
      return sendJson(res, 200, { ok: true, reminder: r, reminders });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname === '/api/reminders/test' && req.method === 'POST') {
    try {
      const r = reminders.find((x) => x.id === String(body.id || ''));
      if (!r) return sendJson(res, 404, { ok: false, error: 'Khong tim thay lich nhac' });
      const result = await sendWatchNotification({ title: `[${r.time}] ${r.title}`, message: r.message || r.title, priority: 'high', tags: 'alarm_clock' });
      return sendJson(res, 200, result);
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname.startsWith('/api/reminders/') && req.method === 'DELETE') {
    const id = pathname.replace('/api/reminders/', '').trim();
    reminders = reminders.filter((x) => x.id !== id);
    return sendJson(res, 200, { ok: true, reminders });
  }

  // ---- Briefings ----
  if (pathname === '/api/briefings' && req.method === 'GET') {
    return sendJson(res, 200, { ok: true, briefings });
  }
  if (pathname === '/api/briefings' && req.method === 'POST') {
    try {
      const source = String(body.source || 'Muse AI').trim().slice(0, 32);
      const title = String(body.title || 'Thong tin moi').trim().slice(0, 80);
      const content = String(body.content || body.text || '').trim().slice(0, 2000);
      if (!content) return sendJson(res, 400, { ok: false, error: 'Noi dung thong tin dang rong' });
      const pages = paginateForWatch(`${title}: ${content}`, source);
      let ntfyResult = null;
      if (body.notifyNtfy) {
        const sent = await sendWatchNotification({ title: `[${source}] ${title}`, message: content.slice(0, 320), priority: String(body.priority || 'default'), tags: String(body.tags || 'information_source'), topic: String(body.topic || '') });
        ntfyResult = sent.ntfy;
      }
      const item = { id: crypto.randomBytes(4).toString('hex'), source, title, content, pageCount: pages.length, ntfySent: Boolean(ntfyResult && ntfyResult.sent), createdAt: new Date().toLocaleString('vi-VN') };
      briefings.unshift(item);
      briefings = briefings.slice(0, 25);
      return sendJson(res, 200, { ok: true, briefing: item, pages, ntfy: ntfyResult });
    } catch (err) { return sendJson(res, 400, { ok: false, error: err.message }); }
  }
  if (pathname.startsWith('/api/briefings/') && req.method === 'DELETE') {
    const id = pathname.replace('/api/briefings/', '').trim();
    briefings = briefings.filter((x) => x.id !== id);
    return sendJson(res, 200, { ok: true, briefings });
  }

  // ---- Automation config ----
  if (pathname === '/api/automation/config' && req.method === 'POST') {
    if (typeof body.ntfyTopic === 'string') {
      runtimeNtfyTopic = body.ntfyTopic.trim();
    }
    return sendJson(res, 200, { ok: true, ntfyServer: NTFY_SERVER, ntfyTopic: runtimeNtfyTopic });
  }

  // ---- Feeds ----
  if (pathname === '/api/feed') {
    const type = searchParams.get('type') || 'pc';
    const city = searchParams.get('city') || 'Ho Chi Minh';
    if (type === 'crypto') {
      try {
        const resp = await fetch('https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22%5D', { signal: AbortSignal.timeout(6000) });
        const arr = await resp.json();
        const pages = arr.map((item, idx) => {
          const sym = item.symbol.replace('USDT', '');
          const price = Number(item.lastPrice).toLocaleString('en-US', { maximumFractionDigits: 2 });
          const chg = Number(item.priceChangePercent).toFixed(2);
          return { title: `[${idx + 1}/${arr.length}] ${sym}: $${price}`, artist: `24h: ${Number(chg) >= 0 ? '+' : ''}${chg}%` };
        });
        return sendJson(res, 200, { ok: true, source: 'Binance Live', pages });
      } catch (err) { return sendJson(res, 200, { ok: false, source: 'Crypto', pages: [{ title: 'Loi lay gia Crypto', artist: err.message.slice(0, 44) }] }); }
    }
    if (type === 'weather') {
      try {
        const q = encodeURIComponent(city);
        const resp = await fetch(`https://wttr.in/${q}?format=j1`, { headers: { 'User-Agent': 'Watch5Hub/1.0' }, signal: AbortSignal.timeout(7000) });
        const data = await resp.json();
        const cur = data.current_condition?.[0];
        const today = data.weather?.[0];
        const desc = cur?.weatherDesc?.[0]?.value || 'Clear';
        return sendJson(res, 200, {
          ok: true, source: `Thoi tiet ${city}`,
          pages: [
            { title: `[1/2] ${city}: ${cur?.temp_C ?? '?'}C (Cam ${cur?.FeelsLikeC ?? '?'}C)`, artist: `${desc} | Am ${cur?.humidity ?? '?'}%` },
            { title: `[2/2] Hom nay: ${today?.mintempC ?? '?'}C - ${today?.maxtempC ?? '?'}C`, artist: `Gio ${cur?.windspeedKmph ?? '?'}km/h | UV ${cur?.uvIndex ?? '?'}` },
          ],
        });
      } catch (err) { return sendJson(res, 200, { ok: false, source: 'Weather', pages: [{ title: 'Loi lay thoi tiet', artist: err.message.slice(0, 44) }] }); }
    }
    if (type === 'hn') {
      try {
        const idsResp = await fetch('https://hacker-news.firebaseio.com/v0/topstories.json', { signal: AbortSignal.timeout(6000) });
        const ids = (await idsResp.json()).slice(0, 5);
        const stories = await Promise.all(ids.map((id) => fetch(`https://hacker-news.firebaseio.com/v0/item/${id}.json`, { signal: AbortSignal.timeout(5000) }).then((r) => r.json())));
        return sendJson(res, 200, {
          ok: true, source: 'Hacker News',
          pages: stories.map((s, idx) => ({ title: `[${idx + 1}/${stories.length}] ${(s.title || '').slice(0, 46)}`, artist: `${s.score || 0} pts | ${s.descendants || 0} cmt` })),
        });
      } catch (err) { return sendJson(res, 200, { ok: false, source: 'Hacker News', pages: [{ title: 'Loi tai tin HN', artist: err.message.slice(0, 44) }] }); }
    }
    return sendJson(res, 200, { ok: false, source: type, pages: [{ title: 'Nguon tin khong hop le', artist: type }] });
  }

  // ---- Windows-only endpoints (graceful error on Vercel) ----
  if (pathname === '/api/remote' || pathname === '/api/macro' || pathname === '/api/proximity/config' || pathname === '/api/proximity/heartbeat' || pathname === '/api/proximity/disconnect') {
    return sendJson(res, 501, { ok: false, error: 'Tinh nay chi hoat dong tren PC (server.js local). Vercel khong ho tro dieu khien Windows.' });
  }

  // ---- 404 ----
  return sendJson(res, 404, { ok: false, error: 'Not found', path: pathname });
};
