/* ==========================================================================
   Watch5 Super Hub v2 - Client Engine
   Includes:
     1. Mini-OS 3-Button Wrist Launcher (press << then >> within 1s!)
     2. RPG 3 Nut | 3. Flashcard | 4. PC HUD & Slide | 5. Wrist Macro Deck
     6. AI & Live Feed Reader | 7. Scoreboard & Gym | 8. Pomodoro
     9. Gadgetbridge SQLite Health Analytics | 10. Watchface & Proximity Lock
   ========================================================================== */

const $ = (sel) => document.querySelector(sel);
const $$ = (sel) => Array.from(document.querySelectorAll(sel));

const WRIST_APPS = [
  { id: 'rpg', label: 'RPG Ham Nguc', desc: 'Danh quai & len tang' },
  { id: 'flashcard', label: 'Flashcard', desc: 'Hoc tu vung & on thi' },
  { id: 'pc', label: 'PC HUD & Slide', desc: 'CPU/RAM & Chuyen slide' },
  { id: 'macro', label: 'Macro Deck PC', desc: 'Khoa PC / Mute / Chup MH' },
  { id: 'ai', label: 'AI & Tin Nhanh', desc: 'Crypto / Thoi tiet / AI' },
  { id: 'score', label: 'Ty So & Gym', desc: 'Dem diem & Nghi hiep' },
  { id: 'pomodoro', label: 'Pomodoro', desc: 'Dem nguoc tap trung' },
];

const state = {
  bridgeActive: false,
  mode: 'rpg',
  wristMenuOpen: false,
  wristMenuIdx: 0,
  asciiSafe: true,
  comboMenuEnabled: true,
  fcPrevFlips: false,
  internalAudioOp: false,
  soundCue: true,
  wakeLock: null,
  lastActionAt: 0,
  lastBtn: null,
  lastBtnAt: 0,
  syncNonce: 0,
  artworkUrl: null,
  pcConnected: false,
  telemetry: null,
  customHud: null,
  remoteProfile: 'slides',
  lastPcActionText: '',
  proximity: { enabled: false, timeoutSec: 30, status: 'idle' },
  activeApproval: null, // { id, question, detail, left, center, right, showingDetail }
  watchers: [],
  notificationLog: [],
  ntfyTopic: '',
  diagCount: 0,
};

// --------------------------------------------------------------------------
// Utilities: ASCII Strip, Silent 30s WAV, Canvas Artwork, Diagnostics
// --------------------------------------------------------------------------
function toWatchText(str) {
  if (!str) return '';
  if (!state.asciiSafe) return str;
  return str.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D');
}

function createSilentWavBlobUrl(durationSec = 30, sampleRate = 8000) {
  const numSamples = durationSec * sampleRate;
  const dataSize = numSamples * 2;
  const buffer = new ArrayBuffer(44 + dataSize);
  const view = new DataView(buffer);
  const writeStr = (o, s) => { for (let i = 0; i < s.length; i++) view.setUint8(o + i, s.charCodeAt(i)); };
  writeStr(0, 'RIFF'); view.setUint32(4, 36 + dataSize, true); writeStr(8, 'WAVE');
  writeStr(12, 'fmt '); view.setUint32(16, 16, true); view.setUint16(20, 1, true);
  view.setUint16(22, 1, true); view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true); view.setUint16(32, 2, true); view.setUint16(34, 16, true);
  writeStr(36, 'data'); view.setUint32(40, dataSize, true);
  for (let i = 0; i < numSamples; i++) view.setInt16(44 + i * 2, i % 2 === 0 ? 1 : -1, true);
  return URL.createObjectURL(new Blob([buffer], { type: 'audio/wav' }));
}

function createArtworkDataUrl() {
  const c = document.createElement('canvas');
  c.width = 256; c.height = 256;
  const ctx = c.getContext('2d');
  ctx.fillStyle = '#090c10'; ctx.fillRect(0, 0, 256, 256);
  ctx.strokeStyle = '#22c55e'; ctx.lineWidth = 10;
  ctx.beginPath(); ctx.roundRect(24, 24, 208, 208, 44); ctx.stroke();
  ctx.fillStyle = '#eef3f9'; ctx.font = 'bold 54px system-ui, sans-serif'; ctx.textAlign = 'center';
  ctx.fillText('W5', 128, 122);
  ctx.fillStyle = '#22c55e'; ctx.font = 'bold 24px system-ui, sans-serif';
  ctx.fillText('SUPER HUB', 128, 170);
  return c.toDataURL('image/png');
}

function addDiag(msg, kind = 'info') {
  state.diagCount++;
  $('#diag-count').textContent = String(state.diagCount);
  const el = document.createElement('div');
  el.className = `log-line ${kind}`;
  el.textContent = `[${new Date().toLocaleTimeString('vi-VN')}] ${msg}`;
  const box = $('#diag-log');
  box.prepend(el);
  while (box.children.length > 80) box.lastChild.remove();
}

function playBeep(freq = 880, ms = 220) {
  if (!state.soundCue) return;
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    const ctx = new AudioCtx();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine'; osc.frequency.value = freq; gain.gain.value = 0.08;
    osc.connect(gain); gain.connect(ctx.destination);
    osc.start();
    setTimeout(() => { osc.stop(); ctx.close(); }, ms);
  } catch { /* ignore */ }
}

// --------------------------------------------------------------------------
// MediaSession Bridge & Mini-OS 3-Button Router
// --------------------------------------------------------------------------
const audioEl = $('#keepalive-audio');

async function startBridge() {
  try {
    if (!audioEl.src) audioEl.src = createSilentWavBlobUrl(30, 8000);
    if (!state.artworkUrl) state.artworkUrl = createArtworkDataUrl();
    await audioEl.play();
    state.bridgeActive = true;

    if ('mediaSession' in navigator) {
      navigator.mediaSession.playbackState = 'playing';
      navigator.mediaSession.setActionHandler('previoustrack', () => {
        addDiag('Raw event: mediaSession.previoustrack', 'info');
        handleWatchButton('prev', 'watch');
      });
      navigator.mediaSession.setActionHandler('nexttrack', () => {
        addDiag('Raw event: mediaSession.nexttrack', 'info');
        handleWatchButton('next', 'watch');
      });
      navigator.mediaSession.setActionHandler('pause', () => {
        addDiag('Raw event: mediaSession.pause', 'good');
        handleWatchButton('center', 'watch');
        cycleAudioForGadgetbridge();
      });
      navigator.mediaSession.setActionHandler('play', () => {
        addDiag('Raw event: mediaSession.play', 'good');
        handleWatchButton('center', 'watch');
        cycleAudioForGadgetbridge();
      });
      try {
        navigator.mediaSession.setActionHandler('stop', () => {
          addDiag('Raw event: mediaSession.stop', 'good');
          handleWatchButton('center', 'watch');
          cycleAudioForGadgetbridge();
        });
        navigator.mediaSession.setActionHandler('seekbackward', () => handleWatchButton('prev', 'watch'));
        navigator.mediaSession.setActionHandler('seekforward', () => handleWatchButton('next', 'watch'));
      } catch { /* unsupported */ }
      addDiag('MediaSession đã kích hoạt — Redmi Watch 5 Active sẵn sàng!', 'good');
    }
    updateBridgeUI();
    syncWatchDisplay(true);
  } catch (err) {
    addDiag(`Lỗi kích hoạt MediaSession: ${err.message}`, 'bad');
    alert('Không thể chạy âm thanh nền. Hãy bấm lại nút Kích hoạt.');
  }
}

// Perform a brief real pause -> play transition so Android MediaSession & Gadgetbridge
// reliably receive playbackState changes and re-arm the watch center button.
function cycleAudioForGadgetbridge() {
  if (!state.bridgeActive) return;
  state.internalAudioOp = true;
  try {
    audioEl.pause();
    if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'paused';
  } catch { /* ignore */ }

  setTimeout(() => {
    if (!state.bridgeActive) { state.internalAudioOp = false; return; }
    audioEl.play().catch(() => {}).finally(() => {
      if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'playing';
      setTimeout(() => { state.internalAudioOp = false; }, 120);
    });
  }, 240);
}

// Fallback trap: if Android/Gadgetbridge pauses/resumes <audio> directly via AudioManager
// bypassing navigator.mediaSession.setActionHandler
audioEl.addEventListener('pause', () => {
  if (!state.bridgeActive || state.internalAudioOp) return;
  addDiag('Raw event: audioEl.pause (AudioManager fallback)', 'good');
  handleWatchButton('center', 'watch');
  cycleAudioForGadgetbridge();
});

function stopBridge() {
  state.internalAudioOp = true;
  state.bridgeActive = false;
  audioEl.pause();
  if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'paused';
  setTimeout(() => { state.internalAudioOp = false; }, 150);
  addDiag('Đã tạm dừng Watch Bridge', 'info');
  updateBridgeUI();
}

function updateBridgeUI() {
  const btn = $('#btn-toggle-bridge');
  const dot = $('#bridge-dot');
  const bt = $('#watch-bt-state');
  if (state.bridgeActive) {
    btn.textContent = '⏹ Dừng Watch Bridge';
    btn.classList.add('active-stop');
    dot.classList.add('live');
    bt.textContent = 'BT ● LIVE';
    bt.classList.add('on');
  } else {
    btn.textContent = '▶ Kích hoạt Watch Bridge';
    btn.classList.remove('active-stop');
    dot.classList.remove('live');
    bt.textContent = 'BT ○ OFF';
    bt.classList.remove('on');
  }
}

function pushToWatch(rawTitle, rawArtist, modeLabel, forceNonce = false, isMenu = false, isAsk = false) {
  const title = toWatchText(rawTitle).slice(0, 56);
  let artist = toWatchText(rawArtist).slice(0, 56);

  const tagEl = $('#watch-mode-tag');
  tagEl.textContent = toWatchText(modeLabel);
  tagEl.classList.toggle('menu-mode', isMenu);
  tagEl.classList.toggle('ask-mode', isAsk);
  $('#watch-title').textContent = title;
  $('#watch-artist').textContent = artist;

  if (!state.bridgeActive || !('mediaSession' in navigator)) return;
  if (forceNonce) {
    state.syncNonce = (state.syncNonce + 1) % 2;
    if (state.syncNonce === 1) artist = `${artist} `;
  }
  try {
    navigator.mediaSession.metadata = new MediaMetadata({
      title,
      artist,
      album: 'Watch5 Super Hub',
      artwork: state.artworkUrl ? [{ src: state.artworkUrl, sizes: '256x256', type: 'image/png' }] : [],
    });
    navigator.mediaSession.playbackState = 'playing';
  } catch (err) {
    addDiag(`Lỗi ghi MediaMetadata: ${err.message}`, 'bad');
  }
}

function openWristMenu() {
  const curIdx = WRIST_APPS.findIndex((a) => a.id === state.mode);
  state.wristMenuIdx = curIdx >= 0 ? curIdx : 0;
  state.wristMenuOpen = true;
  addDiag('Đã mở Mini-OS Menu ngay trên đồng hồ!', 'good');
  syncWatchDisplay(true);
}

function handleWatchButton(btn, source = 'sim') {
  const now = Date.now();
  if (source === 'watch' && now - state.lastActionAt < 230) return;
  state.lastActionAt = now;

  // Detect Wrist Mini-OS Combo: press << then >> within 950ms
  if (!state.wristMenuOpen && state.comboMenuEnabled && btn === 'next' && state.lastBtn === 'prev' && now - state.lastBtnAt < 950) {
    state.lastBtn = null;
    openWristMenu();
    return;
  }
  state.lastBtn = btn;
  state.lastBtnAt = now;

  addDiag(`Nút [${btn.toUpperCase()}] (${source === 'watch' ? 'Đồng hồ' : 'Sim'}) → ${state.activeApproval ? 'APPROVAL' : (state.wristMenuOpen ? 'MINI-OS' : state.mode)}`, 'info');

  // High-priority Wrist AI Approval Overlay intercepts watch buttons first!
  if (state.activeApproval) {
    const req = state.activeApproval;
    if (btn === 'prev') {
      answerApproval(req.id, 'left');
    } else if (btn === 'next') {
      answerApproval(req.id, 'right');
    } else if (btn === 'center') {
      if (req.detail && !req.showingDetail) {
        req.showingDetail = true;
        syncWatchDisplay(true);
      } else {
        answerApproval(req.id, 'center');
      }
    }
    return;
  }

  if (state.wristMenuOpen) {
    if (btn === 'prev') {
      state.wristMenuIdx = (state.wristMenuIdx - 1 + WRIST_APPS.length) % WRIST_APPS.length;
      syncWatchDisplay(true);
    } else if (btn === 'next') {
      state.wristMenuIdx = (state.wristMenuIdx + 1) % WRIST_APPS.length;
      syncWatchDisplay(true);
    } else if (btn === 'center') {
      const chosen = WRIST_APPS[state.wristMenuIdx];
      state.wristMenuOpen = false;
      setMode(chosen.id);
      addDiag(`Mini-OS mở app: ${chosen.label}`, 'good');
    }
    return;
  }

  if (state.mode === 'rpg') rpgHandleInput(btn);
  else if (state.mode === 'flashcard') fcHandleInput(btn);
  else if (state.mode === 'pc') pcHandleInput(btn);
  else if (state.mode === 'macro') macroHandleInput(btn);
  else if (state.mode === 'ai') aiHandleInput(btn);
  else if (state.mode === 'score') scoreHandleInput(btn);
  else if (state.mode === 'pomodoro') pomoHandleInput(btn);
}

function syncWatchDisplay(force = false) {
  if (state.activeApproval) {
    const req = state.activeApproval;
    if (req.showingDetail && req.detail) {
      pushToWatch(req.detail.slice(0, 54), `<<${req.left} ||${req.center} >>${req.right}`, 'AI CHI TIET', force, false, true);
    } else {
      pushToWatch(`DUYET: ${req.question}`, `<<${req.left} ||${req.center} >>${req.right}`, 'AI DUYET', force, false, true);
    }
    return;
  }
  if (state.wristMenuOpen) {
    const app = WRIST_APPS[state.wristMenuIdx];
    pushToWatch(
      `MENU [${state.wristMenuIdx + 1}/${WRIST_APPS.length}] ${app.label}`,
      `<<Truoc ||MoApp >>Sau`,
      'MINI-OS MENU',
      force,
      true
    );
    return;
  }
  if (state.mode === 'rpg') rpgSyncWatch(force);
  else if (state.mode === 'flashcard') fcSyncWatch(force);
  else if (state.mode === 'pc') pcSyncWatch(force);
  else if (state.mode === 'macro') macroSyncWatch(force);
  else if (state.mode === 'ai') aiSyncWatch(force);
  else if (state.mode === 'score') scoreSyncWatch(force);
  else if (state.mode === 'pomodoro') pomoSyncWatch(force);
}

// --------------------------------------------------------------------------
// 1. RPG 3 NUT
// --------------------------------------------------------------------------
const ENEMIES = [
  { name: 'Slime Da', hp: 32, atk: 7, gold: 12 },
  { name: 'Goblin Trom', hp: 44, atk: 10, gold: 18 },
  { name: 'Soi Bong Dem', hp: 56, atk: 12, gold: 24 },
  { name: 'Bo Xuong Kiem', hp: 70, atk: 15, gold: 32 },
  { name: 'BOSS Rong Den', hp: 115, atk: 20, gold: 80 },
];
let rpg = null;

function rpgInit() {
  try {
    const saved = localStorage.getItem('watch5_rpg_v1');
    if (saved) { rpg = JSON.parse(saved); rpgRender(); return; }
  } catch { /* ignore */ }
  rpgNewGame();
}

function rpgNewGame() {
  rpg = {
    floor: 1, hp: 100, maxHp: 100, atk: 14, potions: 3, gold: 0,
    phase: 'combat', enemy: spawnEnemy(1), logs: ['Bắt đầu tại Tầng 1!'],
  };
  rpgSave(); rpgRender();
  if (state.mode === 'rpg') rpgSyncWatch(true);
}

function spawnEnemy(floor) {
  const isBoss = floor % 5 === 0;
  const base = isBoss ? ENEMIES[4] : ENEMIES[(floor - 1) % 4];
  const scale = 1 + (floor - 1) * 0.16;
  const maxHp = Math.round(base.hp * scale);
  return { name: isBoss ? `BOSS T${floor}` : base.name, hp: maxHp, maxHp, atk: Math.round(base.atk * (1 + (floor - 1) * 0.12)), gold: Math.round(base.gold * scale) };
}

function rpgSave() { localStorage.setItem('watch5_rpg_v1', JSON.stringify(rpg)); }
function rpgLog(msg, kind = '') { rpg.logs.unshift({ msg, kind }); rpg.logs = rpg.logs.slice(0, 20); }

function rpgHandleInput(btn) {
  if (rpg.phase === 'dead') { if (btn === 'center' || btn === 'next') rpgNewGame(); return; }
  if (rpg.phase === 'shop') {
    if (btn === 'prev') {
      if (rpg.gold >= 25) { rpg.gold -= 25; rpg.atk += 4; rpgLog('Rèn kiếm +4 ATK! (-25G)', 'good'); }
      else rpgLog('Thiếu vàng (cần 25G)', 'bad');
    } else if (btn === 'next') {
      if (rpg.gold >= 20) { rpg.gold -= 20; rpg.potions += 1; rpgLog('Mua +1 Bình máu (-20G)', 'good'); }
      else rpgLog('Thiếu vàng (cần 20G)', 'bad');
    } else if (btn === 'center') {
      rpg.floor += 1; rpg.enemy = spawnEnemy(rpg.floor); rpg.phase = 'combat';
      rpgLog(`Lên Tầng ${rpg.floor}: gặp ${rpg.enemy.name}!`, 'info');
    }
    rpgSave(); rpgRender(); rpgSyncWatch(true); return;
  }

  let enemyDmg = Math.max(1, rpg.enemy.atk + Math.floor(Math.random() * 5) - 2);
  let txt = '';
  if (btn === 'prev') {
    const crit = Math.random() < 0.25;
    const dmg = Math.round((rpg.atk + Math.floor(Math.random() * 5) - 1) * (crit ? 1.6 : 1));
    rpg.enemy.hp = Math.max(0, rpg.enemy.hp - dmg);
    txt = crit ? `CHÍ MẠNG -${dmg}!` : `Đánh -${dmg}`;
  } else if (btn === 'center') {
    const counter = Math.max(4, Math.round(rpg.atk * 0.55));
    rpg.enemy.hp = Math.max(0, rpg.enemy.hp - counter);
    enemyDmg = Math.max(1, Math.round(enemyDmg * 0.35));
    txt = `Thủ phản -${counter}`;
  } else if (btn === 'next') {
    if (rpg.potions > 0) {
      rpg.potions -= 1;
      const heal = Math.round(rpg.maxHp * 0.45);
      rpg.hp = Math.min(rpg.maxHp, rpg.hp + heal);
      enemyDmg = Math.round(enemyDmg * 0.6);
      txt = `Hồi +${heal} HP`;
    } else txt = 'Hết bình máu!';
  }

  if (rpg.enemy.hp <= 0) {
    rpg.gold += rpg.enemy.gold;
    rpg.hp = Math.min(rpg.maxHp, rpg.hp + 12);
    rpg.phase = 'shop';
    rpgLog(`Hạ ${rpg.enemy.name}! +${rpg.enemy.gold}G`, 'good');
  } else {
    rpg.hp = Math.max(0, rpg.hp - enemyDmg);
    if (rpg.hp <= 0) { rpg.phase = 'dead'; rpgLog(`Gục ở Tầng ${rpg.floor}! Bấm || chơi lại`, 'bad'); }
    else rpgLog(`${txt} | Quái đánh -${enemyDmg}`);
  }
  rpgSave(); rpgRender(); rpgSyncWatch(true);
}

function rpgRender() {
  $('#rpg-floor').textContent = String(rpg.floor);
  $('#rpg-hp').textContent = `${rpg.hp}/${rpg.maxHp}`;
  $('#rpg-atk').textContent = String(rpg.atk);
  $('#rpg-potions').textContent = String(rpg.potions);
  $('#rpg-gold').textContent = `${rpg.gold}G`;
  if (rpg.phase === 'shop') {
    $('#rpg-enemy-name').textContent = `TRẠM NGHỈ T${rpg.floor} (${rpg.gold}G)`;
    $('#rpg-enemy-hp').textContent = '<< +4ATK(25G) | || Đi tiếp | >> +Bình(20G)';
  } else if (rpg.phase === 'dead') {
    $('#rpg-enemy-name').textContent = `THẤT BẠI Ở TẦNG ${rpg.floor}`;
    $('#rpg-enemy-hp').textContent = 'Bấm || để chơi lại';
  } else {
    $('#rpg-enemy-name').textContent = rpg.enemy.name;
    $('#rpg-enemy-hp').textContent = `HP: ${rpg.enemy.hp} / ${rpg.enemy.maxHp}`;
  }
  const box = $('#rpg-log'); box.innerHTML = '';
  for (const item of rpg.logs) {
    const d = document.createElement('div');
    d.className = `log-line ${item.kind || ''}`;
    d.textContent = typeof item === 'string' ? item : item.msg;
    box.appendChild(d);
  }
}

function rpgSyncWatch(force = false) {
  if (rpg.phase === 'shop') pushToWatch(`THANG T${rpg.floor}! ${rpg.gold}G | HP ${rpg.hp}`, `<<+ATK(25) ||Tiep >>+Mau(20)`, 'RPG - SHOP', force);
  else if (rpg.phase === 'dead') pushToWatch(`GAME OVER - Tang ${rpg.floor}`, `Bam || de choi lai`, 'RPG - OVER', force);
  else pushToWatch(`T${rpg.floor} ${rpg.enemy.name}:${rpg.enemy.hp} | HP:${rpg.hp}`, `<<Danh ||Thu >>Hoi(${rpg.potions})`, 'RPG 3 NUT', force);
}

// --------------------------------------------------------------------------
// 2. FLASHCARD
// --------------------------------------------------------------------------
const BUILTIN_DECKS = {
  ielts: [
    ['Ubiquitous', 'Co mat khap noi, pho bien'],
    ['Ephemeral', 'Ngan ngui, phu du'],
    ['Pragmatic', 'Thuc te, thuc dung'],
    ['Mitigate', 'Giam thieu, lam diu bot'],
    ['Resilient', 'Kien cuong, phuc hoi nhanh'],
    ['Ambiguous', 'Mo ho, nhieu nghia'],
    ['Idempotent', 'Goi nhieu lan ket qua nhu mot'],
    ['Latency', 'Do tre phan hoi he thong'],
    ['Bottleneck', 'Nut that co chai hieu nang'],
    ['Arbitrary', 'Tuy tien, ngau nhien'],
    ['Alleviate', 'Lam giam bot kho khan'],
    ['Consensus', 'Su dong thuan chung'],
  ],
  triet: [
    ['Vat chat (Lenin)', 'Thuc tai khach quan, ton tai doc lap y thuc'],
    ['Y thuc la gi?', 'Hinh anh chu quan cua the gioi khach quan'],
    ['2 nguyen ly PBCDV', 'Moi lien he pho bien & Su phat trien'],
    ['3 quy luat co ban', 'Luong-Chat | Mau thuan | Phu dinh cua phu dinh'],
    ['6 cap pham tru', 'Rieng-Chung | NN-KQ | Tat-Ngau | ND-HT | BC-HT | KN-HT'],
    ['Thuc tien la gi?', 'Hoat dong vat chat co muc dich, lich su-xa hoi'],
    ['3 hinh thuc thuc tien', 'SX vat chat | CT-XH | Thuc nghiem khoa hoc'],
    ['LLSX gom gi?', 'Nguoi lao dong + Tu lieu san xuat'],
    ['QHSX gom 3 mat', 'So huu TLSX | To chuc quan ly | Phan phoi SP'],
    ['CSHT & KTTT', 'CSHT quyet dinh KTTT; KTTT tac dong nguoc lai'],
  ],
};
let fc = { deckKey: 'ielts', queue: [], mastered: 0, total: 0, flipped: false };

function getCustomDeck() {
  const raw = localStorage.getItem('watch5_fc_custom') || '';
  const cards = raw.split(/\r?\n/).map((l) => l.trim()).filter((l) => l.includes('|')).map((l) => {
    const i = l.indexOf('|'); return [l.slice(0, i).trim(), l.slice(i + 1).trim()];
  }).filter(([a, b]) => a && b);
  return cards.length ? cards : [['Chưa có thẻ', 'Nhập thẻ ở mục Chỉnh sửa bên dưới']];
}
function fcLoadDeck(k) {
  fc.deckKey = k;
  fc.queue = (k === 'custom' ? getCustomDeck() : BUILTIN_DECKS[k]).map((c) => [...c]);
  fc.mastered = 0; fc.total = fc.queue.length; fc.flipped = false;
  fcRender();
  if (state.mode === 'flashcard') fcSyncWatch(true);
}
function fcHandleInput(btn) {
  if (!fc.queue.length) { if (btn === 'center' || btn === 'next' || btn === 'prev') fcLoadDeck(fc.deckKey); return; }
  if (btn === 'center' || (btn === 'prev' && state.fcPrevFlips)) {
    fc.flipped = !fc.flipped;
  } else if (btn === 'next') {
    fc.queue.shift(); fc.mastered += 1; fc.flipped = false;
  } else if (btn === 'prev') {
    fc.queue.push(fc.queue.shift()); fc.flipped = false;
  }
  fcRender(); fcSyncWatch(true);
}
function fcRender() {
  if (!fc.queue.length) {
    $('#fc-progress').textContent = `Hoàn thành ${fc.total}/${fc.total} thẻ!`;
    $('#fc-side-badge').textContent = 'Xong';
    $('#fc-front-text').textContent = '🎉 Đã thuộc hết!';
    $('#fc-back-text').textContent = 'Bấm || để học lại';
    return;
  }
  const [front, back] = fc.queue[0];
  $('#fc-progress').textContent = `Còn ${fc.queue.length} thẻ • Đã thuộc ${fc.mastered}/${fc.total}`;
  $('#fc-side-badge').textContent = fc.flipped ? 'Đáp án' : 'Câu hỏi';
  $('#fc-front-text').textContent = front;
  $('#fc-back-text').textContent = fc.flipped ? back : 'Bấm nút giữa (||) để lật đáp án';
}
function fcSyncWatch(force = false) {
  if (!fc.queue.length) { pushToWatch(`XONG ${fc.total}/${fc.total} THE!`, 'Bam || de hoc lai', 'FLASHCARD', force); return; }
  const [front, back] = fc.queue[0];
  const idx = `[${fc.mastered + 1}/${fc.total}]`;
  if (!fc.flipped) pushToWatch(`${idx} ${front}`, `<<Chua ||Lat >>Thuoc`, 'FLASHCARD', force);
  else pushToWatch(`=> ${back}`, `${front} | >>Thuoc`, 'DAP AN', force);
}

// --------------------------------------------------------------------------
// 3. PC HUD & SLIDE REMOTE
// --------------------------------------------------------------------------
function connectPCStream() {
  const pill = $('#pc-status-pill');
  try {
    const es = new EventSource('/api/events');
    es.addEventListener('init', (e) => {
      const data = JSON.parse(e.data);
      state.pcConnected = true;
      state.telemetry = data.telemetry;
      state.customHud = data.customHud;
      state.remoteProfile = data.remoteProfile || 'slides';
      if (data.proximity) { state.proximity = data.proximity; proxRender(); }
      if (data.automation) {
        state.ntfyTopic = data.automation.ntfyTopic || '';
        state.watchers = data.automation.watchers || [];
        state.notificationLog = data.automation.notificationLog || [];
        if (data.automation.pendingApprovals && data.automation.pendingApprovals.length) {
          state.activeApproval = { ...data.automation.pendingApprovals[0], showingDetail: false };
        }
        autoRender();
      }
      pill.textContent = `PC: ${data.telemetry.hostname}`;
      pill.className = 'pill pill-accent';
      renderLanUrls(data.lanUrls || []);
      pcRender();
      if (state.mode === 'pc') pcSyncWatch(false);
    });
    es.addEventListener('telemetry', (e) => {
      const data = JSON.parse(e.data);
      state.pcConnected = true;
      state.telemetry = data.telemetry;
      state.customHud = data.customHud;
      if (data.remoteProfile) state.remoteProfile = data.remoteProfile;
      if (data.proximity) { state.proximity = data.proximity; proxRender(); }
      pcRender();
      if (state.mode === 'pc') pcSyncWatch(false);
    });
    es.addEventListener('hud', (e) => {
      const data = JSON.parse(e.data);
      state.customHud = data.customHud;
      if (state.mode === 'pc') pcSyncWatch(true);
    });
    es.addEventListener('proximity', (e) => {
      state.proximity = JSON.parse(e.data);
      proxRender();
    });
    es.addEventListener('action_ack', (e) => {
      const data = JSON.parse(e.data);
      state.lastPcActionText = `${data.label} (${data.at})`;
      addDiag(`PC: ${data.label}`, 'good');
      if (state.mode === 'pc') pcSyncWatch(true);
    });
    es.addEventListener('auto_config', (e) => {
      const data = JSON.parse(e.data);
      state.ntfyTopic = data.ntfyTopic || '';
      autoRender();
    });
    es.addEventListener('notify', (e) => {
      const rec = JSON.parse(e.data);
      state.notificationLog.unshift(rec);
      state.notificationLog = state.notificationLog.slice(0, 30);
      playBeep(980, 180);
      addDiag(`Thông báo: ${rec.title} — ${rec.message}`, 'good');
      autoRender();
    });
    es.addEventListener('push_pages', (e) => {
      const data = JSON.parse(e.data);
      aiState.sourceLabel = data.source || 'Muse Agent';
      aiState.pages = data.pages || [];
      aiState.pageIdx = 0;
      aiRender();
      addDiag(`Nhận báo cáo ${aiState.pages.length} trang từ ${aiState.sourceLabel}`, 'good');
      if (state.mode === 'ai' && !state.activeApproval) aiSyncWatch(true);
    });
    es.addEventListener('ask_watch', (e) => {
      const req = JSON.parse(e.data);
      state.activeApproval = { ...req, showingDetail: false };
      playBeep(1174, 260);
      addDiag(`AI yêu cầu duyệt trên đồng hồ: ${req.question}`, 'good');
      autoRender();
      syncWatchDisplay(true);
    });
    es.addEventListener('ask_resolved', (e) => {
      const res = JSON.parse(e.data);
      if (state.activeApproval && state.activeApproval.id === res.id) {
        state.activeApproval = null;
        autoRender();
        pushToWatch(`DA CHON: ${res.label}`, 'Da gui ket qua ve PC!', 'AI DUYET OK', true, false, false);
        setTimeout(() => syncWatchDisplay(true), 2200);
      }
    });
    es.addEventListener('watchers', (e) => {
      const data = JSON.parse(e.data);
      state.watchers = data.watchers || [];
      autoRender();
    });
    es.onerror = () => {
      state.pcConnected = false;
      pill.textContent = 'PC: Mất kết nối';
      pill.className = 'pill pill-warn';
    };
  } catch { pill.textContent = 'PC: Offline'; }
}

function renderLanUrls(urls) {
  const list = $('#lan-urls-list');
  if (!urls.length) { list.textContent = 'Không thấy IP LAN.'; return; }
  list.innerHTML = '';
  for (const u of urls) {
    const s = document.createElement('span');
    s.className = 'lan-chip';
    s.textContent = `${u.url} (${u.iface})`;
    list.appendChild(s);
  }
  $('#webhook-curl').textContent = `curl.exe -X POST ${urls[0].url}/api/hud -H "Content-Type: application/json" -d "{\\"title\\":\\"Build Xong!\\",\\"artist\\":\\"0 loi | 12s\\",\\"ttl\\":30}"`;
}

async function pcHandleInput(btn) {
  try {
    const res = await fetch('/api/remote', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ action: btn, profile: state.remoteProfile }),
    });
    const data = await res.json();
    if (data.ok) { state.lastPcActionText = data.label; pcSyncWatch(true); }
  } catch (err) { addDiag(`Lỗi PC remote: ${err.message}`, 'bad'); }
}

function pcRender() {
  const t = state.telemetry; if (!t) return;
  $('#pc-host-badge').textContent = `PC: ${t.hostname}`;
  $('#pc-cpu').textContent = `${t.cpu}%`;
  $('#pc-ram').textContent = `${t.ramUsedGb}/${t.ramTotalGb}GB (${t.ramPercent}%)`;
  $('#pc-bat').textContent = t.batteryPercent != null ? `${t.batteryPercent}%${t.batteryCharging ? ' ⚡' : ''}` : 'AC / Desktop';
  $$('#pc-profile-group .seg-btn').forEach((b) => b.classList.toggle('active', b.dataset.profile === state.remoteProfile));
}

function pcSyncWatch(force = false) {
  if (state.customHud) { pushToWatch(state.customHud.title, state.customHud.artist, 'PC ALERT', force); return; }
  const t = state.telemetry;
  if (!t) { pushToWatch('Dang noi PC...', 'Kiem tra server.js', 'PC HUD', force); return; }
  const bat = t.batteryPercent != null ? ` | Pin ${t.batteryPercent}%` : '';
  const hint = { slides: '<<LuiSlide ||Den >>Next', scroll: '<<PgUp ||Space >>PgDn', media: '<<Vol- ||Play >>Vol+' }[state.remoteProfile];
  pushToWatch(`CPU ${t.cpu}% | RAM ${t.ramPercent}%${bat}`, state.lastPcActionText || hint, 'PC HUD', force);
}

// --------------------------------------------------------------------------
// 4. WRIST MACRO DECK
// --------------------------------------------------------------------------
const MACROS = [
  { id: 'lock', icon: '🔒', title: 'Khoa man hinh PC', desc: 'LockWorkStation ngay lap tuc' },
  { id: 'screen_off', icon: '🖥️', title: 'Tat man hinh (chay nen)', desc: 'Tat man nhung PC van tai/render' },
  { id: 'minimize_all', icon: '🗂️', title: 'Ve Desktop (Boss Key)', desc: 'Thu gon toan bo cua so' },
  { id: 'mute', icon: '🔇', title: 'Tat / Bat tieng PC', desc: 'Mute/Unmute loa Windows' },
  { id: 'vol_up', icon: '🔊', title: 'Tang am luong PC', desc: 'Tang loa Windows +4%' },
  { id: 'vol_down', icon: '🔉', title: 'Giam am luong PC', desc: 'Giam loa Windows -4%' },
  { id: 'mic_mute', icon: '🎙️', title: 'Tat / Bat Mic', desc: 'Gui Ctrl+Shift+M (Teams/Meet)' },
  { id: 'screenshot', icon: '📸', title: 'Chup man hinh PC', desc: 'Luu PNG vao Pictures\\Watch5' },
  { id: 'media_toggle', icon: '⏯️', title: 'Play / Pause PC', desc: 'Dung/Phat video tren Windows' },
  { id: 'alt_tab', icon: '🪟', title: 'Chuyen cua so', desc: 'Alt + Tab tren PC' },
  { id: 'sleep_30', icon: '🌙', title: 'Hen tat PC 30p', desc: 'shutdown /s /t 1800' },
  { id: 'cancel_shutdown', icon: '🛑', title: 'Huy hen tat PC', desc: 'shutdown /a' },
];
const macroState = { idx: 0, lastResult: '' };

function macroRender() {
  const grid = $('#macro-grid');
  grid.innerHTML = '';
  MACROS.forEach((m, i) => {
    const btn = document.createElement('button');
    btn.className = `macro-card ${i === macroState.idx ? 'selected' : ''}`;
    btn.innerHTML = `<strong>${m.icon} ${m.title}</strong><span>${m.desc}</span>`;
    btn.addEventListener('click', () => {
      macroState.idx = i;
      macroRender();
      macroExecute(m);
    });
    grid.appendChild(btn);
  });
}

async function macroExecute(m) {
  $('#macro-last-status').textContent = `Đang chạy: ${m.title}...`;
  try {
    const res = await fetch('/api/macro', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ macro: m.id }),
    });
    const data = await res.json();
    macroState.lastResult = data.detail || (data.ok ? 'OK' : 'Loi');
    $('#macro-last-status').textContent = `${m.title}: ${macroState.lastResult}`;
    addDiag(`Macro [${m.id}] → ${macroState.lastResult}`, data.ok ? 'good' : 'bad');
  } catch (err) {
    macroState.lastResult = 'Mat ket noi PC';
    $('#macro-last-status').textContent = macroState.lastResult;
  }
  if (state.mode === 'macro') macroSyncWatch(true);
}

function macroHandleInput(btn) {
  if (btn === 'prev') {
    macroState.idx = (macroState.idx - 1 + MACROS.length) % MACROS.length;
    macroState.lastResult = '';
    macroRender(); macroSyncWatch(true);
  } else if (btn === 'next') {
    macroState.idx = (macroState.idx + 1) % MACROS.length;
    macroState.lastResult = '';
    macroRender(); macroSyncWatch(true);
  } else if (btn === 'center') {
    macroExecute(MACROS[macroState.idx]);
  }
}

function macroSyncWatch(force = false) {
  const m = MACROS[macroState.idx];
  const line1 = `[${macroState.idx + 1}/${MACROS.length}] ${m.title}`;
  const line2 = macroState.lastResult ? `OK: ${macroState.lastResult}` : `<<Chon  ||CHAY  >>Chon`;
  pushToWatch(line1, line2, 'MACRO PC', force);
}

// --------------------------------------------------------------------------
// 5. AI COPILOT & LIVE FEED READER
// --------------------------------------------------------------------------
const aiState = {
  feedType: 'pc',
  sourceLabel: 'Tóm tắt PC',
  pages: [{ title: 'Bam || de tai PC Summary', artist: 'Hoac chon Crypto/Thoi tiet/HN' }],
  pageIdx: 0,
};

async function loadLiveFeed(type) {
  aiState.feedType = type;
  $$('.feed-btn').forEach((b) => b.classList.toggle('active', b.dataset.feed === type));
  const city = $('#feed-city-input').value.trim() || 'Ho Chi Minh';
  aiState.pages = [{ title: 'Dang tai du lieu...', artist: `Nguon: ${type}` }];
  aiState.pageIdx = 0;
  aiRender();
  if (state.mode === 'ai') aiSyncWatch(true);

  try {
    const res = await fetch(`/api/feed?type=${encodeURIComponent(type)}&city=${encodeURIComponent(city)}`);
    const data = await res.json();
    aiState.sourceLabel = data.source || type;
    aiState.pages = data.pages && data.pages.length ? data.pages : [{ title: 'Khong co du lieu', artist: type }];
    aiState.pageIdx = 0;
  } catch (err) {
    aiState.pages = [{ title: 'Loi tai Feed', artist: err.message.slice(0, 44) }];
  }
  aiRender();
  if (state.mode === 'ai') aiSyncWatch(true);
}

async function askGemini() {
  const prompt = $('#ai-prompt-input').value.trim();
  const apiKey = $('#gemini-key-input').value.trim();
  if (!prompt) return;
  aiState.sourceLabel = 'Gemini AI';
  aiState.pages = [{ title: 'Dang hoi Gemini AI...', artist: prompt.slice(0, 44) }];
  aiState.pageIdx = 0;
  aiRender();
  if (state.mode === 'ai') aiSyncWatch(true);

  try {
    const res = await fetch('/api/ai', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt, apiKey }),
    });
    const data = await res.json();
    aiState.pages = data.pages || [{ title: 'Khong co ket qua', artist: '' }];
    aiState.pageIdx = 0;
  } catch (err) {
    aiState.pages = [{ title: 'Loi goi AI', artist: err.message.slice(0, 44) }];
  }
  aiRender();
  if (state.mode === 'ai') aiSyncWatch(true);
}

function aiHandleInput(btn) {
  if (btn === 'prev') {
    aiState.pageIdx = (aiState.pageIdx - 1 + aiState.pages.length) % aiState.pages.length;
    aiRender(); aiSyncWatch(true);
  } else if (btn === 'next') {
    aiState.pageIdx = (aiState.pageIdx + 1) % aiState.pages.length;
    aiRender(); aiSyncWatch(true);
  } else if (btn === 'center') {
    // Cycle to next live feed on center tap!
    const order = ['pc', 'crypto', 'weather', 'hn'];
    const nextIdx = (order.indexOf(aiState.feedType) + 1) % order.length;
    loadLiveFeed(order[nextIdx]);
  }
}

function aiRender() {
  const p = aiState.pages[aiState.pageIdx] || { title: '', artist: '' };
  $('#ai-source-label').textContent = `Nguồn: ${aiState.sourceLabel}`;
  $('#ai-page-progress').textContent = `${aiState.pageIdx + 1} / ${aiState.pages.length}`;
  $('#ai-page-badge').textContent = `Trang ${aiState.pageIdx + 1}/${aiState.pages.length}`;
  $('#ai-line1').textContent = p.title;
  $('#ai-line2').textContent = p.artist;
}

function aiSyncWatch(force = false) {
  const p = aiState.pages[aiState.pageIdx] || { title: 'AI & Feed', artist: 'Bam || de tai' };
  pushToWatch(p.title, p.artist, 'AI / FEED', force);
}

// --------------------------------------------------------------------------
// 6. SCOREBOARD & GYM COUNTER
// --------------------------------------------------------------------------
const scoreState = {
  sub: 'match', // 'match' | 'gym'
  teamA: 'DOI A',
  teamB: 'DOI B',
  scoreA: 0,
  scoreB: 0,
  history: [],
  gymSet: 0,
  gymTarget: 4,
  gymRestDefault: 60,
  gymRestRemaining: 60,
  gymResting: false,
};

function scoreHandleInput(btn) {
  if (scoreState.sub === 'match') {
    if (btn === 'prev') { scoreState.scoreA += 1; scoreState.history.push('A'); }
    else if (btn === 'next') { scoreState.scoreB += 1; scoreState.history.push('B'); }
    else if (btn === 'center') {
      const last = scoreState.history.pop();
      if (last === 'A' && scoreState.scoreA > 0) scoreState.scoreA -= 1;
      if (last === 'B' && scoreState.scoreB > 0) scoreState.scoreB -= 1;
    }
  } else {
    if (btn === 'prev') {
      scoreState.gymSet = Math.max(0, scoreState.gymSet - 1);
      scoreState.gymResting = false;
    } else if (btn === 'next') {
      scoreState.gymSet += 1;
      scoreState.gymRestRemaining = scoreState.gymRestDefault;
      scoreState.gymResting = true;
    } else if (btn === 'center') {
      scoreState.gymResting = !scoreState.gymResting;
      if (scoreState.gymResting && scoreState.gymRestRemaining <= 0) {
        scoreState.gymRestRemaining = scoreState.gymRestDefault;
      }
    }
  }
  scoreRender();
  scoreSyncWatch(true);
}

function scoreRender() {
  const isMatch = scoreState.sub === 'match';
  $('#score-match-box').style.display = isMatch ? 'block' : 'none';
  $('#score-gym-box').style.display = isMatch ? 'none' : 'block';
  $('#score-hint').innerHTML = isMatch
    ? '<code>&lt;&lt;</code> +1 Đội A • <code>||</code> Hoàn tác • <code>&gt;&gt;</code> +1 Đội B'
    : '<code>&lt;&lt;</code> -1 Hiệp • <code>||</code> Bật/Dừng nghỉ • <code>&gt;&gt;</code> +1 Hiệp & tự đếm nghỉ';
  $$('#score-submode-group .seg-btn').forEach((b) => b.classList.toggle('active', b.dataset.sub === scoreState.sub));
  $('#team-a-score').textContent = String(scoreState.scoreA);
  $('#team-b-score').textContent = String(scoreState.scoreB);
  $('#gym-set').textContent = `${scoreState.gymSet} / ${scoreState.gymTarget}`;
  $('#gym-rest-clock').textContent = formatMMSS(scoreState.gymRestRemaining);
  $('#gym-status').textContent = scoreState.gymResting ? 'Đang nghỉ...' : 'Sẵn sàng tập';
}

function scoreSyncWatch(force = false) {
  if (scoreState.sub === 'match') {
    pushToWatch(
      `${scoreState.teamA}  ${scoreState.scoreA} - ${scoreState.scoreB}  ${scoreState.teamB}`,
      `<<+1 ${scoreState.teamA} ||Undo >>+1 ${scoreState.teamB}`,
      'TY SO',
      force
    );
  } else {
    const restTxt = scoreState.gymResting ? `NGHI ${formatMMSS(scoreState.gymRestRemaining)}` : 'SAN SANG';
    pushToWatch(
      `Hiep ${scoreState.gymSet}/${scoreState.gymTarget} | ${restTxt}`,
      `<<-1Hiep ||Nghi >>+1Hiep`,
      'GYM TRACK',
      force
    );
  }
}

// --------------------------------------------------------------------------
// 7. POMODORO
// --------------------------------------------------------------------------
const pomo = { focusMin: 25, breakMin: 5, isFocus: true, running: false, remainingSec: 25 * 60, session: 1 };
function formatMMSS(sec) {
  const s = Math.max(0, sec);
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}
function pomoHandleInput(btn) {
  if (btn === 'center') pomo.running = !pomo.running;
  else if (btn === 'prev') { pomo.running = false; pomo.remainingSec = (pomo.isFocus ? pomo.focusMin : pomo.breakMin) * 60; }
  else if (btn === 'next') pomoSwitchPhase(false);
  pomoRender(); pomoSyncWatch(true);
}
function pomoSwitchPhase(beep = true) {
  if (beep) playBeep(880, 260);
  if (pomo.isFocus) { pomo.isFocus = false; pomo.remainingSec = pomo.breakMin * 60; }
  else { pomo.isFocus = true; pomo.session += 1; pomo.remainingSec = pomo.focusMin * 60; }
}
function pomoRender() {
  $('#pomo-timer').textContent = formatMMSS(pomo.remainingSec);
  $('#pomo-phase-badge').textContent = pomo.isFocus ? 'Tập trung' : 'Nghỉ ngơi';
  $('#pomo-meta').textContent = `Phiên ${pomo.session} • ${pomo.running ? 'Đang chạy' : 'Đang tạm dừng'}`;
}
function pomoSyncWatch(force = false) {
  pushToWatch(
    `${pomo.isFocus ? 'TAP TRUNG' : 'NGHI NGOI'} ${formatMMSS(pomo.remainingSec)} [#${pomo.session}]`,
    `<<Reset ${pomo.running ? '||' : '>'}Chay/Dung >>Doi`,
    'POMODORO',
    force
  );
}

// --------------------------------------------------------------------------
// 8. HEALTH ANALYTICS DASHBOARD (Gadgetbridge SQLite)
// --------------------------------------------------------------------------
function renderHealthDashboard(data) {
  if (!data || !data.ok) {
    $('#health-source-bar').textContent = `❌ Lỗi: ${data?.error || 'Không đọc được dữ liệu'}`;
    return;
  }
  const s = data.summary;
  $('#health-source-bar').innerHTML = `✅ Nguồn: <strong>${data.source}</strong> (${data.daysCount} ngày gần nhất)`;
  $('#hl-avg-steps').textContent = s.avgSteps.toLocaleString('vi-VN');
  $('#hl-avg-sleep').textContent = s.avgSleepHours ? `${s.avgSleepHours}h (Sâu ${s.avgDeepHours}h)` : '--';
  $('#hl-avg-rhr').textContent = s.avgRestingHr ? `${s.avgRestingHr} bpm` : '--';
  $('#hl-streak').textContent = `${s.bestStreak6k} ngày`;

  // SVG Bar Chart for Steps
  const daily = data.daily || [];
  const maxSteps = Math.max(10000, ...daily.map((d) => d.steps));
  const w = Math.max(540, daily.length * 20);
  const h = 150;
  let bars = '';
  daily.forEach((d, i) => {
    const bh = Math.max(4, Math.round((d.steps / maxSteps) * (h - 28)));
    const x = i * 20 + 4;
    const y = h - 18 - bh;
    const color = d.steps >= 10000 ? '#22c55e' : d.steps >= 6000 ? '#38bdf8' : '#64748b';
    bars += `<rect x="${x}" y="${y}" width="13" height="${bh}" rx="3" fill="${color}"><title>${d.date}: ${d.steps.toLocaleString()} bước | Ngủ ${d.sleepHours}h | RHR ${d.minHr}</title></rect>`;
    if (i % 5 === 0) {
      bars += `<text x="${x}" y="${h - 4}" fill="#8fa0b5" font-size="9">${d.date.slice(5)}</text>`;
    }
  });
  $('#chart-steps').innerHTML = `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${bars}</svg>`;

  // Heatmap
  const hm = $('#chart-heatmap');
  hm.innerHTML = '';
  daily.forEach((d) => {
    const cell = document.createElement('div');
    cell.className = 'hm-cell';
    const ratio = Math.min(1, d.steps / 10000);
    const alpha = (0.12 + ratio * 0.72).toFixed(2);
    cell.style.background = `rgba(34, 197, 94, ${alpha})`;
    cell.innerHTML = `<div>${d.date.slice(8)}/${d.date.slice(5, 7)}</div><strong>${(d.steps / 1000).toFixed(1)}k</strong>`;
    cell.title = `${d.date}: ${d.steps} bước • Ngủ ${d.sleepHours}h • Nhịp tim nghỉ ${d.minHr} bpm`;
    hm.appendChild(cell);
  });

  // Insights
  const ul = $('#health-insights');
  ul.innerHTML = '';
  (data.insights || []).forEach((line) => {
    const li = document.createElement('li');
    li.textContent = line;
    ul.appendChild(li);
  });
}

// --------------------------------------------------------------------------
// 9. PROXIMITY AUTO-LOCK HEARTBEAT
// --------------------------------------------------------------------------
function proxRender() {
  const p = state.proximity;
  $('#opt-prox-enable').checked = !!p.enabled;
  $('#prox-timeout-sec').value = p.timeoutSec || 30;
  const pill = $('#prox-status-pill');
  if (!p.enabled) { pill.textContent = 'Đang tắt'; pill.className = 'pill pill-muted'; }
  else if (p.status === 'locked') { pill.textContent = `Đã khóa lúc ${p.lastLockedAt || ''}`; pill.className = 'pill pill-warn'; }
  else { pill.textContent = `Đang bảo vệ (${p.timeoutSec}s)`; pill.className = 'pill pill-accent'; }
}

setInterval(() => {
  if (state.proximity.enabled && state.pcConnected) {
    fetch('/api/proximity/heartbeat', { method: 'POST' }).catch(() => {});
  }
}, 5000);

// --------------------------------------------------------------------------
// 10. AUTOMATION, NTFY, WRIST APPROVAL & WEB WATCHERS
// --------------------------------------------------------------------------
async function answerApproval(id, choice) {
  try {
    await fetch('/api/ask-watch/answer', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ id, choice }),
    });
  } catch (err) {
    addDiag(`Lỗi trả lời duyệt: ${err.message}`, 'bad');
  }
}

function autoRender() {
  const pill = $('#auto-ntfy-pill');
  if (state.ntfyTopic) {
    pill.textContent = `ntfy: ${state.ntfyTopic}`;
    pill.className = 'pill pill-accent';
  } else {
    pill.textContent = 'ntfy: Chưa cài';
    pill.className = 'pill pill-muted';
  }
  const topicInput = $('#auto-ntfy-topic');
  if (document.activeElement !== topicInput) topicInput.value = state.ntfyTopic;

  // Active approval card
  const activeBox = $('#auto-approval-active');
  if (state.activeApproval) {
    activeBox.style.display = 'block';
    $('#auto-approval-q').textContent = state.activeApproval.question;
    $('#auto-approval-detail').textContent = state.activeApproval.detail || 'Bấm 1 trong 3 nút trên đồng hồ hoặc ở dưới để phản hồi cho AI Agent.';
    $('#btn-ask-left').textContent = `⏮ ${state.activeApproval.left}`;
    $('#btn-ask-center').textContent = `⏯ ${state.activeApproval.center}`;
    $('#btn-ask-right').textContent = `⏭ ${state.activeApproval.right}`;
  } else {
    activeBox.style.display = 'none';
  }

  // Watchers list
  const wl = $('#watcher-list');
  if (!state.watchers.length) {
    wl.innerHTML = '<div class="hint">Chưa có trang web nào được theo dõi. Thêm 1 URL ở trên để tự động kiểm tra định kỳ.</div>';
  } else {
    wl.innerHTML = '';
    for (const w of state.watchers) {
      const row = document.createElement('div');
      row.className = 'watcher-item';
      row.innerHTML = `
        <div class="watcher-info">
          <strong>${w.name} (${w.intervalMin}p/lần)</strong>
          <span>${w.url}${w.keyword ? ` • Từ khóa: "${w.keyword}"` : ''}</span>
          <span>Trạng thái: ${w.lastStatus || 'Chưa check'}${w.lastCheckedAt ? ` (${w.lastCheckedAt})` : ''}</span>
        </div>
        <div class="inline-actions">
          <button class="btn btn-ghost btn-sm" data-wt-check="${w.id}">🔄 Check ngay</button>
          <button class="btn btn-ghost btn-sm" data-wt-del="${w.id}">🗑️</button>
        </div>
      `;
      wl.appendChild(row);
    }
    wl.querySelectorAll('[data-wt-check]').forEach((b) => {
      b.addEventListener('click', () => {
        fetch('/api/watchers/check', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ id: b.dataset.wtCheck, forceNotify: true }),
        });
      });
    });
    wl.querySelectorAll('[data-wt-del]').forEach((b) => {
      b.addEventListener('click', () => {
        fetch(`/api/watchers/${encodeURIComponent(b.dataset.wtDel)}`, { method: 'DELETE' });
      });
    });
  }

  // Notification log
  const nlog = $('#auto-notify-log');
  nlog.innerHTML = '';
  if (!state.notificationLog.length) {
    nlog.innerHTML = '<div class="log-line">Chưa có thông báo nào.</div>';
  } else {
    for (const n of state.notificationLog) {
      const d = document.createElement('div');
      d.className = `log-line ${n.ntfy?.sent ? 'good' : 'info'}`;
      const ntfyTag = n.ntfy?.sent ? 'ntfy OK' : 'SSE only';
      d.textContent = `[${n.at}] (${ntfyTag}) ${n.title}: ${n.message}`;
      nlog.appendChild(d);
    }
  }
}

// --------------------------------------------------------------------------
// Main 1-Second Clock Tick (Watch clock + Pomodoro + Gym Rest)
// --------------------------------------------------------------------------
setInterval(() => {
  const now = new Date();
  $('#watch-clock').textContent = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;

  if (pomo.running) {
    pomo.remainingSec -= 1;
    if (pomo.remainingSec <= 0) {
      pomoSwitchPhase(true);
      addDiag(`Pomodoro chuyển sang: ${pomo.isFocus ? 'Tập trung' : 'Nghỉ ngơi'}`, 'good');
    }
    pomoRender();
    if (state.mode === 'pomodoro' && !state.wristMenuOpen) pomoSyncWatch(false);
  }

  if (scoreState.gymResting) {
    scoreState.gymRestRemaining -= 1;
    if (scoreState.gymRestRemaining <= 0) {
      scoreState.gymResting = false;
      scoreState.gymRestRemaining = 0;
      playBeep(1046, 300);
      addDiag('Hết giờ nghỉ Gym! Vào hiệp tiếp theo!', 'good');
    }
    scoreRender();
    if (state.mode === 'score' && scoreState.sub === 'gym' && !state.wristMenuOpen) scoreSyncWatch(false);
  }
}, 1000);

// --------------------------------------------------------------------------
// Wake Lock & UI Bindings
// --------------------------------------------------------------------------
async function toggleWakeLock(enabled) {
  if (!('wakeLock' in navigator)) return;
  try {
    if (enabled) state.wakeLock = await navigator.wakeLock.request('screen');
    else if (state.wakeLock) { await state.wakeLock.release(); state.wakeLock = null; }
  } catch { /* ignore */ }
}

function setMode(mode) {
  state.mode = mode;
  state.wristMenuOpen = false;
  $$('.mode-tab').forEach((t) => t.classList.toggle('active', t.dataset.mode === mode));
  $$('.panel').forEach((p) => p.classList.toggle('active', p.id === `panel-${mode}`));
  state.lastPcActionText = '';
  if (mode === 'ai' && aiState.pages.length === 1 && aiState.pages[0].title.includes('Bam ||')) {
    loadLiveFeed('pc');
  } else {
    syncWatchDisplay(true);
  }
}

function bindEvents() {
  $('#btn-toggle-bridge').addEventListener('click', () => (state.bridgeActive ? stopBridge() : startBridge()));
  $('#btn-wrist-menu').addEventListener('click', () => (state.wristMenuOpen ? (state.wristMenuOpen = false, syncWatchDisplay(true)) : openWristMenu()));

  $$('[data-watch-btn]').forEach((b) => b.addEventListener('click', () => handleWatchButton(b.dataset.watchBtn, 'sim')));
  $$('.mode-tab').forEach((t) => t.addEventListener('click', () => setMode(t.dataset.mode)));

  $('#opt-ascii').addEventListener('change', (e) => { state.asciiSafe = e.target.checked; syncWatchDisplay(true); });
  $('#opt-combo-menu').addEventListener('change', (e) => { state.comboMenuEnabled = e.target.checked; });
  $('#opt-wakelock').addEventListener('change', (e) => toggleWakeLock(e.target.checked));
  $('#opt-sound-cue').addEventListener('change', (e) => { state.soundCue = e.target.checked; });

  // RPG
  $('#btn-rpg-reset').addEventListener('click', rpgNewGame);

  // Flashcard
  $('#fc-deck-select').addEventListener('change', (e) => fcLoadDeck(e.target.value));
  $('#btn-fc-reset').addEventListener('click', () => fcLoadDeck(fc.deckKey));
  $('#fc-card-display').addEventListener('click', () => handleWatchButton('center', 'sim'));
  $('#opt-fc-prev-flip').addEventListener('change', (e) => { state.fcPrevFlips = e.target.checked; fcSyncWatch(true); });
  $('#fc-custom-input').value = localStorage.getItem('watch5_fc_custom') || 'Ephemeral | Ngan ngui, phu du\nIdempotent | Goi nhieu lan ket qua nhu mot';
  $('#btn-fc-save-custom').addEventListener('click', () => {
    localStorage.setItem('watch5_fc_custom', $('#fc-custom-input').value);
    $('#fc-deck-select').value = 'custom';
    fcLoadDeck('custom');
  });

  // PC HUD
  $$('#pc-profile-group .seg-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      state.remoteProfile = btn.dataset.profile;
      state.lastPcActionText = '';
      pcRender();
      if (state.mode === 'pc') pcSyncWatch(true);
      fetch('/api/remote-profile', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ profile: state.remoteProfile }) }).catch(() => {});
    });
  });
  $('#btn-send-hud').addEventListener('click', () => {
    fetch('/api/hud', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ title: $('#hud-input-title').value.trim() || 'Thong bao PC', artist: $('#hud-input-artist').value.trim() || 'Watch5 Hub', ttl: 45 }),
    });
  });
  $('#btn-clear-hud').addEventListener('click', () => fetch('/api/hud', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ clear: true }) }));

  // AI & Feeds
  $$('.feed-btn').forEach((b) => b.addEventListener('click', () => loadLiveFeed(b.dataset.feed)));
  $('#btn-ask-ai').addEventListener('click', askGemini);

  // Scoreboard & Gym
  $$('#score-submode-group .seg-btn').forEach((b) => {
    b.addEventListener('click', () => { scoreState.sub = b.dataset.sub; scoreRender(); if (state.mode === 'score') scoreSyncWatch(true); });
  });
  $('#team-a-name').addEventListener('input', (e) => { scoreState.teamA = e.target.value.trim() || 'DOI A'; if (state.mode === 'score') scoreSyncWatch(false); });
  $('#team-b-name').addEventListener('input', (e) => { scoreState.teamB = e.target.value.trim() || 'DOI B'; if (state.mode === 'score') scoreSyncWatch(false); });
  $('#btn-team-a-plus').addEventListener('click', () => handleWatchButton('prev', 'sim'));
  $('#btn-team-b-plus').addEventListener('click', () => handleWatchButton('next', 'sim'));
  $('#btn-score-undo').addEventListener('click', () => handleWatchButton('center', 'sim'));
  $('#btn-score-reset').addEventListener('click', () => { scoreState.scoreA = 0; scoreState.scoreB = 0; scoreState.history = []; scoreRender(); if (state.mode === 'score') scoreSyncWatch(true); });
  $('#gym-target-sets').addEventListener('change', (e) => { scoreState.gymTarget = Math.max(1, Number(e.target.value) || 4); scoreRender(); });
  $('#gym-rest-sec').addEventListener('change', (e) => { scoreState.gymRestDefault = Math.max(10, Number(e.target.value) || 60); if (!scoreState.gymResting) scoreState.gymRestRemaining = scoreState.gymRestDefault; scoreRender(); });
  $('#btn-gym-reset').addEventListener('click', () => { scoreState.gymSet = 0; scoreState.gymResting = false; scoreState.gymRestRemaining = scoreState.gymRestDefault; scoreRender(); if (state.mode === 'score') scoreSyncWatch(true); });

  // Pomodoro
  $('#btn-pomo-apply').addEventListener('click', () => {
    pomo.focusMin = Math.max(1, Math.min(120, Number($('#pomo-focus-min').value) || 25));
    pomo.breakMin = Math.max(1, Math.min(60, Number($('#pomo-break-min').value) || 5));
    pomo.running = false; pomo.isFocus = true; pomo.remainingSec = pomo.focusMin * 60;
    pomoRender(); if (state.mode === 'pomodoro') pomoSyncWatch(true);
  });

  // Health Dashboard
  $('#btn-health-demo').addEventListener('click', async () => {
    $('#health-source-bar').textContent = 'Đang tạo dữ liệu mẫu 30 ngày...';
    const res = await fetch('/api/health/demo');
    renderHealthDashboard(await res.json());
  });
  $('#health-file-input').addEventListener('change', async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    $('#health-source-bar').textContent = `Đang phân tích ${file.name}...`;
    const res = await fetch('/api/health/upload', { method: 'POST', body: file });
    renderHealthDashboard(await res.json());
  });

  // Proximity Auto-Lock
  const updateProx = async () => {
    const enabled = $('#opt-prox-enable').checked;
    const timeoutSec = Math.max(10, Number($('#prox-timeout-sec').value) || 30);
    const res = await fetch('/api/proximity/config', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled, timeoutSec }),
    });
    const data = await res.json();
    if (data.proximity) { state.proximity = data.proximity; proxRender(); }
  };
  $('#opt-prox-enable').addEventListener('change', updateProx);
  $('#prox-timeout-sec').addEventListener('change', updateProx);
  $('#btn-prox-lock-now').addEventListener('click', () => fetch('/api/proximity/disconnect', { method: 'POST' }));

  // Automation Tab
  $('#btn-gen-topic').addEventListener('click', () => {
    const rand = Math.random().toString(36).slice(2, 10);
    $('#auto-ntfy-topic').value = `mq-watch5-${rand}`;
  });
  $('#btn-save-and-test-ntfy').addEventListener('click', async () => {
    const topic = $('#auto-ntfy-topic').value.trim();
    const msg = $('#auto-notify-test-msg').value.trim() || 'Test rung dong ho thanh cong!';
    localStorage.setItem('muse_ntfy_topic', topic);
    await fetch('/api/automation/config', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ntfyTopic: topic }),
    });
    const res = await fetch('/api/notify', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ title: 'Watch5 Hub Test', message: msg, priority: 'high', tags: 'bell', topic }),
    });
    const data = await res.json();
    addDiag(data.ntfy?.sent ? `Đã gửi test rung qua ntfy (${topic})!` : 'Đã gửi qua SSE (cài topic ntfy để rung qua Gadgetbridge)', 'good');
  });
  $('#btn-test-ask').addEventListener('click', async () => {
    addDiag('Đang gửi yêu cầu duyệt mẫu (Muse Demo)... hãy bấm << hoặc >> trên đồng hồ!', 'info');
    const res = await fetch('/api/ask-watch', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        question: 'Muse: Gui email cho Thay?',
        detail: 'Tieu de: Bao cao do an tuan 12 (dinh kem PDF)',
        left: 'Huy',
        center: 'Xem',
        right: 'DUYET',
        timeout: 60,
      }),
    });
    const ans = await res.json();
    addDiag(`Kết quả duyệt Muse Demo: ${ans.ok ? ans.label : 'Hết giờ'}`, ans.ok ? 'good' : 'bad');
  });
  $$('[data-ask-choice]').forEach((b) => {
    b.addEventListener('click', () => {
      if (state.activeApproval) answerApproval(state.activeApproval.id, b.dataset.askChoice);
    });
  });
  $('#btn-add-watcher').addEventListener('click', async () => {
    const name = $('#wt-name').value.trim();
    const url = $('#wt-url').value.trim();
    const keyword = $('#wt-keyword').value.trim();
    const intervalMin = Number($('#wt-interval').value) || 10;
    if (!url) return alert('Nhập URL cần theo dõi (bắt đầu bằng https://)');
    const res = await fetch('/api/watchers', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, url, keyword, intervalMin }),
    });
    const data = await res.json();
    if (!data.ok) alert(data.error);
    else { $('#wt-name').value = ''; $('#wt-url').value = ''; $('#wt-keyword').value = ''; }
  });

  // Diagnostics
  $('#btn-force-sync').addEventListener('click', () => { syncWatchDisplay(true); addDiag('Ép đồng bộ lại Metadata', 'info'); });
  $('#btn-clear-diag').addEventListener('click', () => { $('#diag-log').innerHTML = ''; state.diagCount = 0; $('#diag-count').textContent = '0'; });
}

// Init
bindEvents();
rpgInit();
fcLoadDeck('ielts');
macroRender();
aiRender();
scoreRender();
pomoRender();
connectPCStream();
syncWatchDisplay(false);
