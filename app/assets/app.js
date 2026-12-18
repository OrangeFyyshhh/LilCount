(function () {
  "use strict";

  /* ---------------- 图标（线性，24 网格，可整体替换成生图素材） ---------------- */
  var I = {
    plus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><path d="M12 5v14M5 12h14"/></svg>',
    left: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M14.5 6l-6 6 6 6"/></svg>',
    right: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.5 6l6 6-6 6"/></svg>',
    chev: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.5 6l6 6-6 6"/></svg>',
    food: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 11h16a8 8 0 0 1-8 8 8 8 0 0 1-8-8z"/><path d="M9 7.5c0-1.3 1.1-1.7 1.1-3M13.4 7.5c0-1.3 1.1-1.7 1.1-3"/></svg>',
    ride: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4.5 15.5l1.4-4.3A2.2 2.2 0 0 1 8 9.7h8a2.2 2.2 0 0 1 2.1 1.5l1.4 4.3"/><path d="M4 15.5h16v2.6a.9.9 0 0 1-.9.9h-1.4a.9.9 0 0 1-.9-.9v-.9H7.2v.9a.9.9 0 0 1-.9.9H4.9a.9.9 0 0 1-.9-.9z"/><path d="M7 13h.01M17 13h.01"/></svg>',
    fun: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M7.5 7.5h9a4 4 0 0 1 3.9 3.1l.6 3.1a2.6 2.6 0 0 1-4.6 2.2l-.9-1.1H8.6l-.9 1.1a2.6 2.6 0 0 1-4.6-2.2l.6-3.1a4 4 0 0 1 3.9-3.1z"/><path d="M8 12h2M9 11v2M15 12h.01M17 12h.01"/></svg>',
    daily: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M6.5 8.5h11l-1 11a1.5 1.5 0 0 1-1.5 1.4H9a1.5 1.5 0 0 1-1.5-1.4z"/><path d="M9 8.5V7a3 3 0 0 1 6 0v1.5"/></svg>',
    home: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 10.5L12 4l8 6.5"/><path d="M6.5 9.5V20h11V9.5"/><path d="M10.5 20v-5h3v5"/></svg>',
    other: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8"/><path d="M8.5 12h.01M12 12h.01M15.5 12h.01"/></svg>',
    sound: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 9.5h3L11.5 6v12L7 14.5H4z"/><path d="M15 9.5a3.5 3.5 0 0 1 0 5M17.5 7a7 7 0 0 1 0 10"/></svg>',
    soundOff: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 9.5h3L11.5 6v12L7 14.5H4z"/><path d="M15 10l4 4m0-4l-4 4"/></svg>',
    haptic: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="7.5" y="4" width="9" height="16" rx="2"/><path d="M4.5 9v6M19.5 9v6"/></svg>',
    export: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 15V4.5M8.5 8L12 4.5 15.5 8"/><path d="M4.5 15v3.5A1.5 1.5 0 0 0 6 20h12a1.5 1.5 0 0 0 1.5-1.5V15"/></svg>',
    import: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4.5V15M8.5 11.5L12 15l3.5-3.5"/><path d="M4.5 15v3.5A1.5 1.5 0 0 0 6 20h12a1.5 1.5 0 0 0 1.5-1.5V15"/></svg>',
    trash: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M5 7h14M9.5 7V5h5v2M7 7l.8 12.1A1.5 1.5 0 0 0 9.3 20.5h5.4a1.5 1.5 0 0 0 1.5-1.4L17 7"/></svg>',
    shield: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3.5l7 2.7v5.6c0 4.2-2.9 7-7 8.7-4.1-1.7-7-4.5-7-8.7V6.2z"/><path d="M9 12l2 2 4-4.5"/></svg>',
    chart: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 17l5-6 4 3 6-7"/><path d="M4 20h16"/></svg>',
    search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/></svg>',
    wallet: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="3.5" y="6.5" width="17" height="12" rx="2.5"/><path d="M3.5 10h17"/><path d="M16.5 14.2h.01"/></svg>',
    receipt: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v13.5L17 18l-2.5 1.5L12 18l-2.5 1.5L7 18l-2.5 1.5V6A1.5 1.5 0 0 1 5 4.5z"/><path d="M8.5 9h7M8.5 12.5h4"/></svg>',
    update: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4v10"/><path d="M8 10.5l4 4 4-4"/><path d="M5 19h14"/></svg>',
    book: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h5v15H5z"/><path d="M10.5 4.5h3v15h-3z"/><path d="M15.5 5.4l3.4.9-3.6 13.4-3.2-.9z"/></svg>',
    toc: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"><path d="M5 7h14M5 12h14M5 17h9"/></svg>',
    type: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M5 6.5V5h9v1.5M9.5 5v14M7.5 19h4"/><path d="M15 12h4M17 12v7"/></svg>'
  };

  var CATS = [
    { id: "food",  name: "餐饮", color: "#FF9F0A", icon: "food" },
    { id: "ride",  name: "交通", color: "#64D2FF", icon: "ride" },
    { id: "fun",   name: "好玩", color: "#BF5AF2", icon: "fun" },
    { id: "daily", name: "日用", color: "#30D158", icon: "daily" },
    { id: "home",  name: "房租", color: "#FF375F", icon: "home" },
    { id: "other", name: "其他", color: "#8E8E93", icon: "other" }
  ];
  var SAVE_CATS = [
    { id: "emergency", name: "应急金", color: "#30D158", icon: "shield" },
    { id: "invest",    name: "定投",   color: "#0A84FF", icon: "chart" },
    { id: "othersave", name: "其他存钱", color: "#BF5AF2", icon: "wallet" }
  ];
  var INCOME_CATS = [
    { id: "salary",  name: "工资",   color: "#30D158", icon: "wallet" },
    { id: "parttime",name: "兼职",   color: "#64D2FF", icon: "chart" },
    { id: "gift",    name: "红包",   color: "#FF9F0A", icon: "receipt" },
    { id: "otherin", name: "其他收入", color: "#BF5AF2", icon: "other" }
  ];
  function catsOf(kind) {
    if (kind === "save") return SAVE_CATS;
    if (kind === "income") return INCOME_CATS;
    return CATS;
  }
  function catOf(id) {
    var all = CATS.concat(SAVE_CATS, INCOME_CATS);
    for (var i = 0; i < all.length; i++) if (all[i].id === id) return all[i];
    return CATS[CATS.length - 1];
  }
  /* 分类色唯一映射处（三处渲染都走这里）：只返回 token，不写死色值。
     五色对应 spec「新增 token」：餐饮 c1 / 日用 c2 / 交通 c3 / 房租 c4 / 其他 c5；
     「好玩」不在 spec 五色表内，回退三级墨 --label3，避免两行同色。 */
  function catColor(name) {
    if (name === "餐饮") return "var(--c1)";
    if (name === "日用") return "var(--c2)";
    if (name === "交通") return "var(--c3)";
    if (name === "房租") return "var(--c4)";
    if (name === "其他") return "var(--c5)";
    return "var(--label3)";
  }
  function isSave(r) { return r.kind === "save"; }
  function isIncome(r) { return r.kind === "income"; }

  /* ---------------- 状态 ---------------- */
  var KEY = "lilcount.v1";
  var S = { ledger: [], portfolio: [], prefs: { sound: true, haptic: true } };
  /* 旧名 strangeluv 时期写下的本地数据：新键还没有时整段搬过来，避免升级丢账 */
  function migrateKey(newKey, oldKey) {
    try {
      if (localStorage.getItem(newKey) != null) return;
      var v = localStorage.getItem(oldKey);
      if (v != null) localStorage.setItem(newKey, v);
    } catch (e) {}
  }
  migrateKey(KEY, "strangeluv.v1");
  migrateKey("lilcount.fundLog", "strangeluv.fundLog");
  migrateKey("lilcount.fundRecent", "strangeluv.fundRecent");
  try {
    var raw = localStorage.getItem(KEY);
    if (raw) {
      var p = JSON.parse(raw);
      S.ledger = Array.isArray(p.ledger) ? p.ledger : [];
      S.portfolio = Array.isArray(p.portfolio) ? p.portfolio.filter(function (x) { return x && x.code; }) : [];
      S.ledger.forEach(function (r) { if (!r.kind) r.kind = "expense"; });
      /* 旧备份里的 foods / picks / lastPick 读进来直接丢掉，不再写回 */
      S.prefs = Object.assign(S.prefs, p.prefs || {});
    }
  } catch (e) {}
  /* S1 数据层（spec-s1-data §3.3）：save(op) 先把写操作交原生（SQLite），再照旧写 lilcount.v1 镜像；
     镜像失败不影响内存与 SQLite。op 缺省 = 0.40 原行为（只写镜像）。 */
  var dataDirty = false;   /* __dataReady 前有本地新写入：不用快照覆盖内存 S（写入本身已入队） */
  function save(op) {
    if (op) {
      dataDirty = true;
      try { nativeCall("dataApply", JSON.stringify(op)); } catch (e) {}
    }
    try { localStorage.setItem(KEY, JSON.stringify(S)); } catch (e) {}
  }

  /* 启动尾部调：复制 lilcount.v1 原文入队，原生单线程 worker 迁移/开库，完成后 __dataReady 回推（§3.3） */
  function dataBootstrap() {
    var raw = "";
    try { raw = localStorage.getItem(KEY) || ""; } catch (e) {}
    dataDirty = false;
    nativeCall("dataBootstrap", raw);
  }
  window.__dataReady = function (json) {
    var o = null;
    try { o = JSON.parse(json); } catch (e) { return; }
    if (!o || o.state !== "ready" || !o.snapshot) return;
    if (dataDirty) return;
    var snap = o.snapshot;
    S.ledger = Array.isArray(snap.ledger) ? snap.ledger : [];
    S.portfolio = Array.isArray(snap.portfolio) ? snap.portfolio : [];
    S.prefs = Object.assign({ sound: true, haptic: true }, snap.prefs || {});
    renderLedger(); renderStats(); paintSwitches();
  };

  /* S1 导入规范化（spec §3.5，与原生 Migration.normalize 同口径）：
     缺 kind → expense，未知 kind 归 expense；缺 cat → other；缺 note → ""；
     缺 id → legacy-<i>-<ts>；非对象、ts 非有限正整数、金额非有限/为负/分非安全整数 → 该条不可规范化（整包拒绝）。 */
  function normRec(r, i) {
    if (!r || typeof r !== "object" || Array.isArray(r)) return null;
    if (typeof r.ts !== "number" || !isFinite(r.ts) || r.ts <= 0 || Math.floor(r.ts) !== r.ts || r.ts > 9007199254740991) return null;
    if (typeof r.amount !== "number" || !isFinite(r.amount) || r.amount < 0) return null;
    var cents = Math.round(r.amount * 100);
    if (!isFinite(cents) || cents < 0 || cents > 9007199254740991) return null;
    var kind = (r.kind === "income" || r.kind === "save") ? r.kind : "expense";
    var cat = "other";
    if (typeof r.cat === "string") cat = r.cat;
    else if (typeof r.cat === "number" && isFinite(r.cat)) cat = String(r.cat);
    var note = typeof r.note === "string" ? r.note : (typeof r.note === "number" && isFinite(r.note) ? String(r.note) : "");
    var id = typeof r.id === "string" ? r.id : (typeof r.id === "number" && isFinite(r.id) ? String(r.id) : "");
    if (!id) id = "legacy-" + i + "-" + r.ts;
    return { id: id, ts: r.ts, amount: cents / 100, kind: kind, cat: cat, note: note };
  }
  function importValid(obj) {
    for (var i = 0; i < obj.ledger.length; i++) { if (!normRec(obj.ledger[i], i)) return false; }
    return true;
  }
  /* 内存 S.ledger 与库保持一致：重复 id 后者胜（保留首次出现位置），与 INSERT OR REPLACE 一致 */
  function importNormalize(list) {
    var out = [], seen = Object.create(null);
    for (var i = 0; i < list.length; i++) {
      var r = normRec(list[i], i);
      if (!r) continue;
      if (seen[r.id]) {
        for (var j = 0; j < out.length; j++) { if (out[j].id === r.id) { out[j] = r; break; } }
      } else { seen[r.id] = true; out.push(r); }
    }
    return out;
  }

  /* ---------------- 声音：纯合成，没有音频文件 ---------------- */
  /* 手势期间绝不构造 AudioContext（spec-gooey-c §3.1）：构造 23–30ms 且 state=suspended，
     在 down→up 里做既卡帧又不出声。手指按下就记下 pointerId，抬起/取消清掉；
     抢页时 cancelDrag() 清 drag 但不清这里，所以「手指还按着」的判断天然成立。
     系统吞掉 up 时 drag 会残留，下一次 pointerdown 按 id 判定后重建会话，heldPtr 由同 id 的 up 清；
     第二根手指的 up 不清它（M1R-4 / M1R-5）。 */
  var heldPtr = null;

  function warmAudio() {
    if (audio.ready() || !S.prefs.sound) return;
    if (heldPtr !== null) return;          /* 手指还按着：不建，等抬手时补 */
    try { audio.warm(); } catch (e) {}
  }

  /* 预热永远延后一帧：构造是 23–30ms 长任务，不能压住落位帧（spec-gooey-c §3.1）。
     只有落位函数 land() 调它（启动/快捷方式的 setIndex(0,false) 直接摆位、不经过 land()，不该预热）。 */
  function warmNext() {
    setTimeout(function () { requestAnimationFrame(warmAudio); }, 0);
  }

  var audio = (function () {
    var ctx = null;
    function ac() {
      if (!ctx) {
        var C = window.AudioContext || window.webkitAudioContext;
        if (!C) return null;
        ctx = new C();
      }
      if (ctx.state === "suspended") { try { ctx.resume(); } catch (e) {} }
      return ctx;
    }
    function tone(freq, dur, type, gain, slideTo) {
      if (!S.prefs.sound) return;
      var c = ctx;
      if (!c) {
        /* 已建 context 照常发声；未建时：手势窗口内直接不出声（不 new），其余场景照旧隐式建 */
        if (heldPtr !== null) return;
        c = ac();
        if (!c) return;
      }
      if (c.state === "suspended") { try { c.resume(); } catch (e) {} }
      try {
        var o = c.createOscillator(), g = c.createGain();
        o.type = type || "sine";
        o.frequency.setValueAtTime(freq, c.currentTime);
        if (slideTo) o.frequency.exponentialRampToValueAtTime(slideTo, c.currentTime + dur);
        g.gain.setValueAtTime(0.0001, c.currentTime);
        g.gain.exponentialRampToValueAtTime(gain || 0.04, c.currentTime + 0.008);
        g.gain.exponentialRampToValueAtTime(0.0001, c.currentTime + dur);
        o.connect(g); g.connect(c.destination);
        o.start(); o.stop(c.currentTime + dur + 0.02);
      } catch (e) {}
    }
    var VOICE = {
      food:  [660, "sine"], ride: [520, "square"], fun: [780, "triangle"],
      daily: [460, "sine"], home: [330, "sine"], other: [400, "triangle"],
      emergency: [590, "sine"], invest: [700, "triangle"], othersave: [480, "sine"]
    };
    return {
      /* 预热：首次 new AudioContext() 是 43–130ms 长任务。只在落位帧画完后的空闲帧里调，
         绝不在任何手势的 down→up 窗口内构造（spec-gooey-c §3.1）。只建 context，不发声。 */
      warm: function () { ac(); },
      ready: function () { return !!ctx; },   /* context 是否已建：首次落位靠它跳过一次落位音 */
      tick: function () { tone(1500, 0.035, "square", 0.016); },
      key:  function () { tone(880, 0.05, "sine", 0.028); },
      whoosh: function () { tone(320, 0.22, "sine", 0.028, 110); },
      coin: function (cat) {
        var v = VOICE[cat] || [1200, "sine"];
        tone(v[0], 0.11, v[1], 0.05, v[0] * 1.5);
        setTimeout(function () { tone(v[0] * 1.5, 0.15, v[1], 0.032); }, 70);
      },
      chime: function () {
        [523.25, 659.25, 783.99, 1046.5].forEach(function (f, i) {
          setTimeout(function () { tone(f, 0.32, "triangle", 0.038); }, i * 75);
        });
      },
      thud: function () { tone(150, 0.14, "sine", 0.05, 70); }
    };
  })();

  function haptic(ms) {
    if (S.prefs.haptic && navigator.vibrate) { try { navigator.vibrate(ms || 8); } catch (e) {} }
  }

  /* ---------------- 小工具 ---------------- */
  function $(id) { return document.getElementById(id); }
  function money(n) {
    var v = Number(n) || 0;
    var s = Math.abs(v).toFixed(2).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
    return (v < 0 ? "-" : "") + "¥" + s;
  }
  /* 金额拆成 货币符 / 整数 / 小数：整数大字，小数 .63em，¥ 小一号（spec §2 .hero-amount） */
  function heroAmountHtml(n) {
    var s = money(n), neg = s.charAt(0) === "-";
    if (neg) s = s.slice(1);
    var cur = s.charAt(0) === "¥" ? "¥" : "";
    s = s.slice(cur.length);
    var dot = s.indexOf(".");
    var intPart = dot < 0 ? s : s.slice(0, dot);
    var decPart = dot < 0 ? "" : s.slice(dot);
    return (neg ? "-" : "") + '<span class="cur">' + cur + '</span>' + intPart +
      (decPart ? '<span class="dec">' + decPart + '</span>' : "");
  }
  function pad(n) { return n < 10 ? "0" + n : "" + n; }
  function ymd(d) { return d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate()); }
  function dayKey(ts) { var d = new Date(ts); return d.getFullYear() + "-" + (d.getMonth() + 1) + "-" + d.getDate(); }
  function timeLabel(ts) {
    var d = new Date(ts);
    return pad(d.getHours()) + ":" + pad(d.getMinutes());
  }
  function dayLabel(ts) {
    var d = new Date(ts), now = new Date();
    var t0 = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
    var t = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
    var diff = Math.round((t0 - t) / 86400000);
    if (diff === 0) return "今天";
    if (diff === 1) return "昨天";
    return (d.getMonth() + 1) + "月" + d.getDate() + "日";
  }
  /* 柱状图稳健上限：一天特别高时把其余天压缩得看不出差别，这里给刻度设个软上限。
     没有明显离群值（最高 ≤ 第二高 × 2.5）时照常按最大值线性；
     有离群时上限取“第二高 × 1.5”与“中位数 × 3”中较大的那个，并向上取整齐刻度。
     超过上限的柱子画到顶并加尖角，旁边注明真实最高值。 */
  function niceCeil(v) {
    if (!(v > 0)) return 0;
    var mag = Math.pow(10, Math.floor(Math.log(v) / Math.LN10));
    var n = v / mag;
    var steps = [1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10];
    for (var i = 0; i < steps.length; i++) if (n <= steps[i] + 1e-9) return Math.round(steps[i] * mag);
    return 10 * mag;
  }
  function robustCap(vals) {
    var xs = vals.filter(function (v) { return v > 0; }).sort(function (a, b) { return a - b; });
    var n = xs.length;
    if (!n) return 0;
    var max = xs[n - 1];
    if (n < 3) return max;
    var second = xs[n - 2];
    if (max <= second * 2.5) return max;
    var med = xs[Math.floor(n / 2)];
    var cap = Math.max(second * 1.5, med * 3);
    if (cap >= max) return max;
    return niceCeil(cap);
  }

  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }
  var toastTimer;
  function toast(msg) {
    var el = $("toast");
    el.textContent = msg;
    el.classList.add("on");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove("on"); }, 1600);
  }
  /* ---------------- 弹层 + 返回键 ---------------- */
  var sheetOpen = false;
  function openSheet(id) {
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    if (!sheetOpen) { try { history.pushState({ sheet: 1 }, ""); } catch (e) {} sheetOpen = true; }
    $("backdrop").classList.add("on");
    $(id).classList.add("on");
  }
  function closeSheets() {
    $("backdrop").classList.remove("on");
    var ss = document.querySelectorAll(".sheet");
    for (var i = 0; i < ss.length; i++) ss[i].classList.remove("on");
    /* 分享卡折叠中断：定时器与动画全部作废，下次打开仍是完整卡片（spec §6） */
    shareAbort();
  }
  function dismiss() {
    if (sheetOpen) { try { history.back(); } catch (e) { closeSheets(); sheetOpen = false; } }
    else closeSheets();
  }
  window.addEventListener("popstate", function () {
    closeSheets();
    var wasCard = AG.cardShown;
    sheetOpen = false;
    AG.cardShown = false;
    /* 返回键关掉一张卡 = 取消它（spec §10「卡不自动消失」但返回键要能退出） */
    if (wasCard && AG.card) { agResolve(AG.card.cardId, "cancel"); return; }
    agNextCard();   /* 排队的确认卡：别的弹层关掉后接着弹 */
  });
  $("backdrop").addEventListener("click", dismiss);

  /* ---------------- 标签栏：Gooey Nav 经典胶囊（design/tab-wheel/spec-gooey-c） ----------------
     交互契约完全继承原轮盘（拖动阈值 6px / 纵向交还 / 90ms 限流 / per-call silent /
     pointercancel 不提交 / 返回键抢拖动）；形态换成「四等分格子 + 一枚墨胶囊」。
     胶囊由 place() 只写 width + translate3d；四项位置固定在 CSS，不再写 transform。 */
  var TAB_ORDER = ["ledger", "stats", "fund", "me", "shelf", "agent"];
  var pages = { ledger: $("p-ledger"), stats: $("p-stats"), fund: $("p-fund"), me: $("p-me"), shelf: $("p-shelf"), agent: $("p-agent") };
  var currentTab = "ledger";
  var wheel = null;   /* mountTabWheel() 返回的控制器；结构缺失时为 null */

  function paintTabState(name) {
    var list = document.querySelectorAll(".tab");
    for (var i = 0; i < list.length; i++) {
      var on = list[i].dataset.tab === name;
      list[i].classList.toggle("on", on);
      list[i].setAttribute("aria-selected", on ? "true" : "false");
      list[i].setAttribute("aria-current", on ? "true" : "false");
    }
    Object.keys(pages).forEach(function (k) { pages[k].classList.toggle("active", k === name); });
    var wm = $("tabWheel");
    if (wm) wm.setAttribute("data-active", name);
  }

  /* 纯渲染：currentTab / .on / aria / 页面 .active / 各页重绘 */
  function applyTab(name) {
    if (name === currentTab) return false;
    if (currentTab === "stats" && name !== "stats") resetTrendScrub();   /* 离开统计页：清掉选中 */
    if (currentTab === "agent") agLeave();   /* 离开对话页：收输入栏，不留悬空层 */
    currentTab = name;
    paintTabState(name);
    haptic(6);
    if (name === "ledger") renderLedger();
    if (name === "stats") renderStats();
    if (name === "fund") renderFundPage();
    if (name === "shelf") renderShelf();
    if (name === "agent") agEnter();
    return true;
  }
  /* 外部入口（返回键 / 快捷方式 / 代码）：先收掉进行中的拖动，再渲染 + 同步胶囊位置 */
  function switchTab(name) {
    wheelCancelDrag();
    if (R.open) rdClose();   /* 阅读页开着时切 tab：先收全屏层，不留悬空层（reader-view §1） */
    if (!applyTab(name)) return;
    wheelSetIndex(TAB_ORDER.indexOf(name), true);
  }

  /* 外部（switchTab / resetView / __back）同步胶囊位置的唯一入口 */
  function wheelSetIndex(i, animate) {
    if (wheel) wheel.setIndex(i, animate);
  }
  /* 抢页前取消拖动：避免「返回键切了页、随后松手又提交回原页」 */
  function wheelCancelDrag() {
    if (wheel) wheel.cancelDrag();
  }

  function mountTabWheel() {
    var host = $("tabWheel");
    if (!host) return null;
    var items = [];
    var found = host.querySelectorAll(".tab");
    for (var i = 0; i < found.length; i++) items.push(found[i]);
    if (!items.length) return null;
    var blob = host.querySelector(".wheel-blob");   /* 缺失时退化为纯换色，不抛错（spec §7） */

    var pos = 0, target = 0, committed = 0, raf = 0;
    var drag = null;
    var keyAt = 0, lastCell = 0, lastW = 0;
    var clickGuard = 0;      /* 手势结束后 60ms 内吞掉浏览器补发的 click（spec §5.4） */
    var blobW = null;        /* settle 时间线给的临时宽度；null → 0.62·cell */
    var blobSy = 1, blobSk = 0;
    var dragWinUp = null, dragWinCancel = null;   /* 鼠标在 host 外松手时的一次性兵底 */

    function now() {
      return (window.performance && performance.now) ? performance.now() : Date.now();
    }
    function clamp(v, a, b) { return v < a ? a : v > b ? b : v; }
    function easeOut(p) { return 1 - Math.pow(1 - p, 3); }
    function tabName(i) { return items[i] ? items[i].dataset.tab : TAB_ORDER[0]; }
    function tabIndex(name) {
      for (var k = 0; k < items.length; k++) if (items[k].dataset.tab === name) return k;
      return 0;
    }
    function cellOf() { return (host.clientWidth || lastW || 360) / items.length; }
    function reducedMotion() {
      try {
        return !!(window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches);
      } catch (e) { return false; }
    }
    function resetDeform() { blobW = null; blobSy = 1; blobSk = 0; }

    /* 鼠标没有隐式指针捕获：在 host 外松手时 host 收不到 pointerup，
       drag 会一直非空、下一次点击被吞。所以按下时在 window 上挂兜底。
       兜底故意不加 { once:true }：多指时第二根手指抬起会把第一根的兜底提前摘掉（n4），
       改由 endDrag() / cancelDrag() 显式 offDragWindow() 摘除，两个回调都先按 pointerId 匹配。
       因此它不是「只触发一次」的：host 内的抬起与 window 冒泡阶段的兜底理论上都可能进 endDrag
       （多指、捕获丢失等情况下各触发一次），后到的那次因 drag 已空在开头直接 return，无副作用。 */
    function armDragWindow() {
      offDragWindow();
      dragWinUp = function (ev) { if (!drag || ev.pointerId !== drag.id) return; endDrag(ev, true); };
      dragWinCancel = function (ev) { if (!drag || ev.pointerId !== drag.id) return; endDrag(ev, true); };
      try {
        window.addEventListener("pointerup", dragWinUp);
        window.addEventListener("pointercancel", dragWinCancel);
      } catch (e) {}
    }
    function offDragWindow() {
      if (dragWinUp) { try { window.removeEventListener("pointerup", dragWinUp); } catch (e) {} dragWinUp = null; }
      if (dragWinCancel) { try { window.removeEventListener("pointercancel", dragWinCancel); } catch (e) {} dragWinCancel = null; }
    }

    /* 拖动跨格 / 落位共用同一条反馈：90ms 内不重复（spec §3.5 / §7.10）。
       noHaptic=true 用于落位：applyTab() 自己已经震过了，避免重复震动。 */
    function feedback(noHaptic) {
      var t = now();
      if (t - keyAt < 90) return false;
      keyAt = t;
      audio.key();
      if (!noHaptic) haptic(6);
      return true;
    }

    /* 只写胶囊：width + translate3d（不写 left，避免布局抖动，spec §7） */
    function place() {
      var W = host.clientWidth || lastW || 360;
      lastW = W;
      var cell = W / items.length;
      var w = blobW == null ? cell * 0.62 : blobW;
      if (!blob) return;
      var cx = cell * (pos + 0.5);
      var tr = "translate3d(" + (cx - w / 2).toFixed(2) + "px,0,0)";
      if (blobSy !== 1) tr += " scaleY(" + blobSy.toFixed(3) + ")";
      if (blobSk) tr += " skewX(" + blobSk.toFixed(2) + "deg)";
      blob.style.width = w.toFixed(2) + "px";
      blob.style.transform = tr;
    }

    function stopSettle() {
      if (!raf) return;
      if (window.cancelAnimationFrame) { try { cancelAnimationFrame(raf); } catch (e) {} }
      else clearTimeout(raf);
      raf = 0;
    }

    function releaseMoveClasses() {
      host.classList.remove("dragging");
      host.classList.remove("settling");
    }

    /* 落位：切换页面 + 反馈音；noCommit=false 时才 applyTab（pointercancel 只回位）。
       silent 只在本次落位有效（键盘入口），被打断就随调用一起丢掉，不会泄漏到下一次。
       首次（AudioContext 未建）跳过一次落位音，并在落位帧画完后才建 context（spec-gooey-c §3.1）；
       预热点撞上手势就由 warmAudio() 跳过，不在手势里建。 */
    function commit(silent) {
      committed = target;
      var changed = applyTab(tabName(committed));
      if (changed && !silent && audio.ready()) feedback(true);
    }

    /* 吸附：两段式「拉长成墨桥 → 收缩落位」（spec-gooey-c §3 定稿）。
       第一段 90ms（width → |cx-px|+w、scaleY .84、skewX ∓4°），72ms 起第二段 168ms 收缩落位，
       合计 240ms（落位即切页，远低于 320ms 硬上限）。
       prefers-reduced-motion: reduce 或无胶囊时跳过拉长，160ms 直线到位。
       .settling / commit(o.silent) / noCommit 语义与上一版完全一致，只是曲线换了。 */
    function settleTo(t, opts) {
      var o = opts || {};
      target = clamp(Math.round(t), 0, items.length - 1);
      stopSettle();
      host.classList.add("settling");
      var cell = cellOf();
      var fromPos = clamp(pos, 0, items.length - 1);
      var toPos = target;
      var w0 = cell * 0.62;
      var fromCx = cell * (fromPos + 0.5);
      var toCx = cell * (toPos + 0.5);
      var dist = toCx - fromCx;
      var bridgeW = Math.abs(dist) + w0;
      var midCx = (fromCx + toCx) / 2;
      var dir = dist >= 0 ? 1 : -1;
      var reduce = reducedMotion();

      function land() {
        pos = target;
        resetDeform();
        place();
        raf = 0;
        releaseMoveClasses();               /* 落位静止后才恢复静止态 */
        if (!o.noCommit) commit(o.silent);
        warmNext();                         /* 落位之后才预热：点击 / 甩动 / cancel / 抢页 全部汇到这里 */
      }
      if (Math.abs(toPos - fromPos) < 0.004) { land(); return; }

      var t0 = now();
      if (reduce || !blob) {
        /* 缩减动效 / 无胶囊：160ms 直线到位，保证 320ms 内落位（spec §8.8） */
        (function linear() {
          var p = Math.min(1, (now() - t0) / 160);
          pos = fromPos + (toPos - fromPos) * p;
          if (p >= 1) { land(); return; }
          place();
          raf = (window.requestAnimationFrame || function (fn) { return setTimeout(fn, 16); })(linear);
        })();
        return;
      }

      var PH1 = 90, P2 = 72, PH2 = 168, END = P2 + PH2;   /* END = 240ms，落位即切页 */
      (function gooey() {
        var el = now() - t0;
        if (el >= END) { land(); return; }
        var cx, w, sy, sk;
        if (el < P2) {
          var e1 = easeOut(Math.min(1, el / PH1));
          cx = fromCx + (midCx - fromCx) * e1;
          w = w0 + (bridgeW - w0) * e1;
          sy = 1 + (0.84 - 1) * e1;
          sk = dir * -4 * e1;
        } else {
          var e2 = easeOut(clamp((el - P2) / PH2, 0, 1));
          cx = midCx + (toCx - midCx) * e2;
          w = bridgeW + (w0 - bridgeW) * e2;
          sy = 0.84 + (1 - 0.84) * e2;
          sk = dir * -4 * (1 - e2);
        }
        pos = clamp(cx / cell - 0.5, 0, items.length - 1);
        blobW = w;
        blobSy = sy;
        blobSk = sk;
        place();
        raf = (window.requestAnimationFrame || function (fn) { return setTimeout(fn, 16); })(gooey);
      })();
    }

    function setIndex(i, animate) {
      var t = clamp(i | 0, 0, items.length - 1);
      stopSettle();
      committed = t;
      if (!animate) { pos = target = t; resetDeform(); place(); releaseMoveClasses(); return; }
      settleTo(t);
    }

    function tabAtPointer(e) {
      var el = e.target;
      while (el && el !== host) {
        if (el.classList && el.classList.contains("tab")) return items.indexOf(el);
        el = el.parentNode;
      }
      return -1;
    }

    host.addEventListener("pointerdown", function (e) {
      if (drag && drag.id === e.pointerId) return;   /* 同 id 重复 down 忽略；不同 id 重建（旧会话的 up 被吞，M1R-4） */
      if (e.isPrimary === false) return;
      if (e.pointerType === "mouse" && e.button !== 0) return;
      if (heldPtr === null) heldPtr = e.pointerId;   /* 整个 down→up 窗口内禁止构造 AudioContext（spec §3.1） */
      stopSettle();                     /* 按下即接管，吸附可被打断 */
      resetDeform();
      place();
      drag = {
        id: e.pointerId, x0: e.clientX, y0: e.clientY, start: pos,
        active: false, abandon: false, captured: false, tab: tabAtPointer(e),
        xLast: e.clientX, tLast: now(), vx: 0
      };
      lastCell = Math.round(pos);
      armDragWindow();                  /* 鼠标在 host 外松手的兵底（m1） */
      /* 这里绝不能 setPointerCapture：一旦在 pointerdown 捕获，按钮就收不到 click，
         整个底部导航点不动（本轮修掉的真 bug，spec-gooey-c §5.3）。捕获留到确认拖动之后。 */
    });

    host.addEventListener("pointermove", function (e) {
      if (!drag || drag.id !== e.pointerId) return;
      var dx = e.clientX - drag.x0, dy = e.clientY - drag.y0;
      if (!drag.active && !drag.abandon) {
        if (Math.abs(dx) > 6 && Math.abs(dx) > 1.15 * Math.abs(dy)) {
          drag.active = true;
          host.classList.add("dragging");
          /* 确认成拖动后才捕获，保证移出容器仍能收到 move/up。
             captured 先置 true：setPointerCapture() 会在旧目标上同步触发 lostpointercapture
             并冒泡到 host，那一事件必须靠 captured + e.target 两个条件排除掉（B1）。 */
          drag.captured = true;
          try { host.setPointerCapture(drag.id); } catch (err) {}
        } else if (Math.abs(dy) > 8 && Math.abs(dy) > Math.abs(dx)) {
          drag.abandon = true;          /* 纵向手势交还浏览器滚动，不 preventDefault */
          return;
        } else return;
      }
      if (drag.abandon) return;
      var t = now();
      var cell = cellOf();
      drag.vx = (e.clientX - drag.xLast) / Math.max(8, t - drag.tLast);   /* dt 至少 8ms，避免瞬移算出无穷速度 */
      drag.xLast = e.clientX;
      drag.tLast = t;
      pos = clamp(drag.start - dx / cell, 0, items.length - 1);
      var cellIdx = Math.round(pos);
      if (cellIdx !== lastCell) { lastCell = cellIdx; feedback(); }
      place();
    });

    function endDrag(e, cancelled) {
      if (!drag || drag.id !== e.pointerId) return;   /* 不是当前指针：保留兜底给真正的那根手指（n4） */
      offDragWindow();
      var d = drag;
      drag = null;
      heldPtr = null;                                 /* 物理抬手（含鼠标带外兜底走这条）：之后才允许建 context */
      try { if (d.captured && host.releasePointerCapture) host.releasePointerCapture(e.pointerId); } catch (err) {}
      /* 手势结束后 60ms 内吞掉浏览器补发的 click，否则「拖到 C」会被 click 拽回（spec §5.4） */
      clickGuard = now() + 60;
      if (cancelled || d.abandon) {
        /* pointercancel / 纵向滚动：回 committed（当前页），不切换、不发声（spec §5.5） */
        settleTo(committed, { noCommit: true, silent: true });
        return;
      }
      if (!d.active) {
        /* 点击：两侧项滑过去（有过程感），当前项无动作也不发声 */
        if (d.tab >= 0 && d.tab !== committed) { settleTo(d.tab); return; }
        if (Math.abs(pos - committed) > 0.004) { settleTo(committed, { noCommit: true, silent: true }); return; }
        resetDeform();
        releaseMoveClasses();
        place();
        return;
      }
      var t = Math.round(pos);
      /* 甩动多走一格：取最后一次移动的速度，但只在手指抬起前 100ms 内仍算「在动」 */
      if (Math.abs(d.vx) > 0.45 && now() - d.tLast < 100) t += d.vx < 0 ? 1 : -1;
      settleTo(t);
    }
    /* 物理抬手：清标记；只有在「拖动已被抢页取消」（drag 已空）时才补预热 ——
       正常路径的预热归 commit()（落位那一刻），在这里补会抢在 240ms 吸附动画前面（实测早 240ms）。 */
    host.addEventListener("pointerup", function (e) {
      var own = heldPtr !== null && e.pointerId === heldPtr;   /* 只有主指自己的 up 能清 heldPtr（M1R-5） */
      var orphaned = !drag && own;
      if (own) heldPtr = null;
      if (orphaned) warmNext();
      endDrag(e, false);
    });
    host.addEventListener("pointercancel", function (e) {
      var own = heldPtr !== null && e.pointerId === heldPtr;
      var orphaned = !drag && own;
      if (own) heldPtr = null;
      if (orphaned) warmNext();
      endDrag(e, true);
    });
    host.addEventListener("lostpointercapture", function (e) {
      if (!drag || drag.id !== e.pointerId) return;
      /* 触摸按下时隐式捕获在旧目标（svg/span/button）上；setPointerCapture 转给 host 时，
         旧目标会先发一个 lostpointercapture 并冒泡上来。那不是「host 丢捕获」，不能当取消（B1）。 */
      if (!drag.captured || e.target !== host) return;
      endDrag(e, true);
    });
    host.addEventListener("dragstart", function (e) { e.preventDefault(); });
    host.addEventListener("keydown", function (e) {
      if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
      var base = Math.round(pos);
      var t = clamp(base + (e.key === "ArrowRight" ? 1 : -1), 0, items.length - 1);
      if (t === base) return;
      e.preventDefault();
      settleTo(t, { silent: true });    /* 键盘只提交页面，不发声（spec §3.7） */
    });
    function relayout() { place(); }
    window.addEventListener("resize", relayout);
    window.addEventListener("orientationchange", relayout);

    pos = target = committed = tabIndex(currentTab);
    resetDeform();
    place();
    host.classList.add("ready");
    /* 键盘 Enter / Space 会合成 click（detail=0）：兜底切页，指针点击仍走 pointer 判定；
       老浏览器缺 PointerEvent 时退回任意 click 都处理（spec §3.7）。 */
    for (var j = 0; j < items.length; j++) {
      (function (el, idx) {
        el.addEventListener("click", function (e) {
          if (now() < clickGuard) return;                     /* 手势补发的 click：吞掉 */
          if (window.PointerEvent && e.detail !== 0) return;   /* 指针点击走 pointer 路径 */
          if (idx === committed || (raf && target === idx)) return;
          /* Enter / Space 与 ←/→ 一致：只提交页面，不发声（spec §3.7） */
          settleTo(idx, { silent: true });
        });
      })(items[j], j);
    }
    /* 外部抢页（__back / switchTab / 快捷方式冷启动）：取消进行中的拖动，回 committed，不切页不发声 */
    function cancelDrag() {
      offDragWindow();
      if (!drag) return;                              /* 没有拖动可取消（含启动时 resetView）：不预热、不建 context */
      warmNext();                                     /* 手指还按着时 warmAudio 自己返回，抬手时由 pointerup 补（M1R-3） */
      var id = drag.id;
      var wasCaptured = drag.captured;
      drag = null;
      try { if (wasCaptured && host.releasePointerCapture) host.releasePointerCapture(id); } catch (err) {}
      settleTo(committed, { noCommit: true, silent: true });
    }

    return { setIndex: setIndex, place: place, indexOf: tabIndex, cancelDrag: cancelDrag };
  }

  wheel = mountTabWheel();

  /* ---------------- 账本 ---------------- */
  var view = new Date();
  view.setDate(1);
  var ledgerMode = "day";
  var editingId = null;

  function inMonth(ts, d) {
    var t = new Date(ts);
    return t.getFullYear() === d.getFullYear() && t.getMonth() === d.getMonth();
  }
  function monthTotal(d) {
    return S.ledger.reduce(function (s, r) { return inMonth(r.ts, d) ? s + r.amount : s; }, 0);
  }
  function monthRecords(d) {
    return S.ledger.filter(function (r) { return inMonth(r.ts, d); })
      .sort(function (a, b) { return b.ts - a.ts; });
  }

  /* 结余 = 截至 endTs（不含）的全部历史：收入 − 支出 − 存钱 */
  function balanceUntil(endTs) {
    return S.ledger.reduce(function (s, r) {
      if (r.ts >= endTs) return s;
      return s + (isIncome(r) ? r.amount : -r.amount);
    }, 0);
  }

  /* ---------------- 首页柱形轮播（选中日居中，滑动同步账本） ---------------- */
  var weekWrap = $("weekWrap"), weekTrack = $("weekChart");
  var selDay = new Date();
  selDay.setHours(0, 0, 0, 0);

  function sameDay(a, b) { return dayKey(a.getTime()) === dayKey(b.getTime()); }

  function defaultDayForView() {
    var now = new Date();
    if (view.getFullYear() === now.getFullYear() && view.getMonth() === now.getMonth()) {
      return new Date(now.getFullYear(), now.getMonth(), now.getDate());
    }
    return new Date(view.getFullYear(), view.getMonth() + 1, 0);
  }

  /* 是否自动跟随「今天」：用户手动挑过某天/翻过月就不再强行跳回 */
  var followToday = true;
  function todayDate() {
    var n = new Date();
    return new Date(n.getFullYear(), n.getMonth(), n.getDate());
  }

  /* ---------------- 5 天窗口（不使用横向滚动） ----------------
     自由滑动在 WebView 里和程序定位互相打架，反复修不好，直接去掉：
     一屏固定 5 天，选中日恒在正中间（第 3 格 = children[2]），用左右箭头按 5 天翻。
     窗口允许跨月、跨年，不再裁到 view 当月。 */

  /* 本地零点的 d+n 天 */
  function addDays(d, n) {
    return new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
  }

  /* 窗口 = 选中日 −2 … 选中日 +2，刚好 5 格，选中日必为第 3 格 */
  function weekWindow() {
    return { start: addDays(selDay, -2), end: addDays(selDay, 2) };
  }

  function isFutureDay(d) { return d.getTime() > todayDate().getTime(); }

  function paintCenter(idx) {
    if (!weekTrack) return;
    for (var j = 0; j < weekTrack.children.length; j++) {
      weekTrack.children[j].classList.toggle("center", j === idx);
      weekTrack.children[j].classList.toggle("dim", j !== idx);
    }
  }

  function markCenterBySelDay() {
    if (!weekTrack) return -1;
    for (var i = 0; i < weekTrack.children.length; i++) {
      var ts = parseInt(weekTrack.children[i].getAttribute("data-ts"), 10);
      if (!isNaN(ts) && sameDay(new Date(ts), selDay)) { paintCenter(i); return i; }
    }
    paintCenter(-1);
    return -1;
  }

  /* 唯一选中入口：不接受未来日；窗口随即以它为第 3 格重算 */
  function selectDay(d) {
    if (!d) return;
    var target = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    if (isFutureDay(target)) return;
    var changed = !sameDay(target, selDay);
    var wasMonth = ledgerMode !== "day";
    selDay = target;
    if (target.getFullYear() !== view.getFullYear() || target.getMonth() !== view.getMonth()) {
      view = new Date(target.getFullYear(), target.getMonth(), 1);
    }
    /* 只有选中今天才继续自动跟随明天；挑了过去日期就停住 */
    followToday = sameDay(selDay, new Date());
    if (ledgerMode !== "day") ledgerMode = "day";
    paintLedgerMode();
    if (changed || wasMonth) renderLedgerBody();
    renderWeek();
    paintWindowNav();
  }

  /* 唯一按钮态入口：#wkRange 文案 + #wkNext 是否禁用 */
  function paintWindowNav() {
    var w = weekWindow();
    var crossYear = w.start.getFullYear() !== w.end.getFullYear();
    function fmt(d) {
      return (crossYear ? d.getFullYear() + "/" : "") + (d.getMonth() + 1) + "/" + d.getDate();
    }
    $("wkRange").textContent = fmt(w.start) + " — " + fmt(w.end);
    $("wkPrev").disabled = false;
    $("wkNext").disabled = sameDay(selDay, todayDate());
  }

  if (weekTrack) {
    weekTrack.addEventListener("click", function (e) {
      var el = e.target && e.target.closest ? e.target.closest(".day") : null;
      if (!el) return;
      var ts = parseInt(el.getAttribute("data-ts"), 10);
      if (isNaN(ts)) return;
      haptic(5);
      selectDay(new Date(ts));
    });
  }

  if ($("wkPrev")) {
    $("wkPrev").addEventListener("click", function () {
      if (this.disabled) return;
      haptic(5); audio.key();
      selectDay(addDays(selDay, -5));
    });
    $("wkNext").addEventListener("click", function () {
      if (this.disabled) return;
      var today = todayDate(), target = addDays(selDay, 5);
      if (isFutureDay(target)) target = today;   /* 不产生未来选中日 */
      if (sameDay(target, selDay)) return;
      haptic(5); audio.key();
      selectDay(target);
    });
  }

  function paintLedgerMode() {
    var btns = document.querySelectorAll("#segLedger button");
    for (var i = 0; i < btns.length; i++) btns[i].classList.toggle("on", btns[i].dataset.mode === ledgerMode);
    $("monthNav").style.display = ledgerMode === "month" ? "flex" : "none";
    $("heroDate").style.display = ledgerMode === "day" ? "" : "none";
    var toToday = ledgerMode === "day" && !sameDay(selDay, new Date());
    var bt = $("backToday");
    if (bt) bt.style.display = toToday ? "" : "none";
  }

  function renderWeek() {
    var w = weekWindow();
    var days = [], max = 0;
    for (var i = 0; i < 5; i++) {
      var dt = addDays(w.start, i);
      var k = dayKey(dt.getTime());
      var acc = { d: dt, exp: 0, inc: 0, sav: 0 };
      S.ledger.forEach(function (r) {
        if (dayKey(r.ts) !== k) return;
        if (isSave(r)) acc.sav += r.amount;
        else if (isIncome(r)) acc.inc += r.amount;
        else acc.exp += r.amount;
      });
      days.push(acc);
      max = Math.max(max, acc.exp, acc.inc, acc.sav);
    }
    /* 上限用稳健值：一天特别高时其余天仍然拉开差距，超出部分画到顶并加尖角 */
    var allVals = [];
    days.forEach(function (acc) { allVals.push(acc.exp, acc.inc, acc.sav); });
    var cap = robustCap(allVals);
    var over = allVals.some(function (v) { return v > cap; });
    var wd = ["日", "一", "二", "三", "四", "五", "六"];
    var today = new Date(), html = "";
    days.forEach(function (acc) {
      function h(v) {
        if (cap <= 0 || v <= 0) return 2;
        return Math.max(2, Math.round(Math.min(1, v / cap) * 54));
      }
      /* 选中日只标一个数：优先支出（与今天绿柱一致），没有支出才标收入/存钱 */
      var parts = [], expPart = null;
      if (acc.exp > 0) {
        expPart = { v: acc.exp, t: "-" + money(acc.exp), c: "var(--label2)" };
        parts.push(expPart);
      }
      if (acc.inc > 0) parts.push({ v: acc.inc, t: "+" + money(acc.inc), c: "var(--green)" });
      if (acc.sav > 0) parts.push({ v: acc.sav, t: "+" + money(acc.sav), c: "var(--teal)" });
      parts.sort(function (a, b) { return b.v - a.v; });
      var amt = expPart
        ? '<b style="color:' + expPart.c + '">' + expPart.t + '</b>'
        : parts.length ? '<b style="color:' + parts[0].c + '">' + parts[0].t + '</b>' : "—";
      function bar(cls, v) {
        var clipped = v > cap && cap > 0;
        return '<i class="bar ' + cls + (v > 0 ? "" : " zero") + (clipped ? " clipped" : "") +
          '" style="height:' + h(v) + 'px"></i>';
      }
      var isSel = sameDay(acc.d, selDay), isToday = sameDay(acc.d, today), future = isFutureDay(acc.d);
      /* 未来日：灰显、无柱、不写 data-ts（spec §6），但照常占位以保持 5 格等宽 */
      html += '<div class="day' + (isSel ? " center" : " dim") + (isToday ? " today" : "") + '"' +
        (future ? "" : ' data-ts="' + acc.d.getTime() + '"') + '>' +
        '<div class="amt">' + amt + '</div>' +
        '<div class="bars">' + (future ? "" : bar("exp", acc.exp) + bar("inc", acc.inc) + bar("sav", acc.sav)) + '</div>' +
        '<div class="x">' + (isToday ? "今天" : wd[acc.d.getDay()]) + '</div>' +
        '<div class="n">' + (acc.d.getMonth() + 1) + "/" + acc.d.getDate() + '</div>' +
        '</div>';
    });
    weekTrack.innerHTML = html;
    $("weekNote").textContent = over
      ? "刻度上限 " + money(cap) + "，尖角柱实际更高（最高 " + money(max) + "）" : "";
    paintWindowNav();
    markCenterBySelDay();
  }

  function renderLedgerBody() {
    var now = new Date();
    var isCurrent = view.getFullYear() === now.getFullYear() && view.getMonth() === now.getMonth();
    var dayMode = ledgerMode === "day";
    var isToday = sameDay(selDay, now);
    var shown = dayMode
      ? S.ledger.filter(function (r) { return sameDay(new Date(r.ts), selDay); })
          .sort(function (a, b) { return b.ts - a.ts; })
      : monthRecords(view);

    var recs = shown.filter(function (r) { return !isSave(r) && !isIncome(r); });
    /* 收入 / 存钱按「当月」累计（day 模式 = 当月 1 日 00:00 ≤ ts < 选中日次日 00:00，
       month 模式 = 整月）；结余仍是历史累计。spec §3.1 的缺陷修正就在这里。 */
    var monthStart = dayMode
      ? new Date(selDay.getFullYear(), selDay.getMonth(), 1).getTime()
      : new Date(view.getFullYear(), view.getMonth(), 1).getTime();
    var monthEnd = dayMode
      ? new Date(selDay.getFullYear(), selDay.getMonth(), selDay.getDate() + 1).getTime()
      : new Date(view.getFullYear(), view.getMonth() + 1, 1).getTime();
    var monthShown = S.ledger.filter(function (r) { return r.ts >= monthStart && r.ts < monthEnd; });
    var saves = monthShown.filter(isSave);
    var incomes = monthShown.filter(isIncome);
    var total = recs.reduce(function (a, r) { return a + r.amount; }, 0);
    var saveTotal = saves.reduce(function (a, r) { return a + r.amount; }, 0);
    var incomeTotal = incomes.reduce(function (a, r) { return a + r.amount; }, 0);
    var netEnd = dayMode
      ? new Date(selDay.getFullYear(), selDay.getMonth(), selDay.getDate() + 1).getTime()
      : new Date(view.getFullYear(), view.getMonth() + 1, 1).getTime();
    var net = balanceUntil(netEnd);

    $("mPick").textContent = (view.getFullYear() !== now.getFullYear() ? view.getFullYear() + "年" : "") +
      (view.getMonth() + 1) + "月";
    $("mNext").disabled = isCurrent;
    $("heroDate").textContent = (selDay.getMonth() + 1) + "月" + selDay.getDate() + "日 · 周" +
      "日一二三四五六".charAt(selDay.getDay());
    $("heroLabel").textContent = dayMode
      ? (isToday ? "今日支出" : (selDay.getMonth() + 1) + "月" + selDay.getDate() + "日支出")
      : "本月支出";
    $("monthTotal").innerHTML = heroAmountHtml(total);
    $("monthTotal").classList.toggle("long", Math.abs(total) >= 1000000);
    $("incomeVal").textContent = money(incomeTotal);
    $("saveVal").textContent = money(saveTotal);
    /* 三栏值过长（≥百万）时降一档，不换行不裁切（spec §6） */
    $("incomeVal").classList.toggle("long", money(incomeTotal).length > 10);
    $("saveVal").classList.toggle("long", money(saveTotal).length > 10);
    $("netK").textContent = "结余";
    $("netVal").textContent = money(net);
    $("netVal").classList.toggle("long", money(net).length > 10);
    $("netVal").style.color = net < 0 ? "var(--pink)" : "var(--label)";
    $("netHint").textContent = !dayMode
      ? (isCurrent ? "收入、存钱为当月累计；结余为历史累计"
        : "收入、存钱为当月累计；结余算到 " + (view.getMonth() + 1) + " 月底为止")
      : (isToday ? "收入、存钱为当月累计；结余为历史累计"
        : "收入、存钱为当月累计；结余算到 " + (selDay.getMonth() + 1) + "月" + selDay.getDate() + "日为止");

    var delta = $("deltaLine");
    if (dayMode) {
      delta.textContent = (isToday
        ? "今日支出"
        : (selDay.getMonth() + 1) + "月" + selDay.getDate() + "日支出") + " · " + recs.length + " 笔";
    } else if (shown.length === 0) {
      delta.textContent = isCurrent ? "还没有记录，从第一笔开始" : "这个月没有记录";
    } else {
      var prevDate = new Date(view.getFullYear(), view.getMonth() - 1, 1);
      var prevTotal = monthRecords(prevDate).filter(function (r) { return !isSave(r); })
        .reduce(function (a, r) { return a + r.amount; }, 0);
      if (prevTotal > 0) {
        var pct = Math.round((total - prevTotal) / prevTotal * 100);
        var word = pct === 0 ? "和上月持平" : (pct > 0 ? "比上月多 " : "比上月少 ") + Math.abs(pct) + "%";
        delta.innerHTML = recs.length + " 笔 · <b>" + word + "</b>";
      } else {
        delta.textContent = recs.length + " 笔";
      }
    }

    $("catTitle").textContent = dayMode
      ? (isToday ? "今日分类" : (selDay.getMonth() + 1) + "/" + selDay.getDate() + " 分类")
      : "本月分类";
    /* 当期没有支出时整块隐藏分类区（标题 + 内容），只留「最近」+ 一行提示（spec §6 / M4） */
    var noCat = recs.length === 0;
    $("catTitle").style.display = noCat ? "none" : "";
    $("catBars").style.display = noCat ? "none" : "";
    renderCatBars(recs, total);

    var box = $("recentBox");
    box.innerHTML = "";
    if ($("recentCount")) {
      $("recentCount").textContent = (dayMode ? "今日 " : "本月 ") + shown.length + " 笔";
    }
    if (shown.length === 0) {
      box.innerHTML = '<ul class="list"><li class="row-empty">还没有记录</li></ul>';
    } else {
      var lastDay = null, ul = null;
      shown.slice(0, 40).forEach(function (r) {
        var dk = dayKey(r.ts);
        if (dk !== lastDay) {
          lastDay = dk;
          var h = document.createElement("div");
          h.className = "section-title";
          h.style.margin = "16px 6px 8px";
          h.textContent = dayLabel(r.ts);
          box.appendChild(h);
          ul = document.createElement("ul");
          ul.className = "list";
          box.appendChild(ul);
        }
        var c = catOf(r.cat);
        var sv = isSave(r), inc = isIncome(r);
        var dot = sv ? "var(--teal)" : inc ? "var(--green)" : catColor(c.name);
        var kindTag = sv ? " · 存入" : inc ? " · 收入" : "";
        var li = document.createElement("li");
        li.className = "row";
        li.innerHTML =
          '<time>' + timeLabel(r.ts) + '</time>' +
          '<div class="what">' +
            (r.note
              ? esc(r.note) + '<small><i class="cat-dot" style="background:' + dot + '"></i>' +
                esc(c.name) + kindTag + '</small>'
              : '<i class="cat-dot" style="background:' + dot + '"></i>' + esc(c.name) + kindTag) +
          '</div>' +
          '<span class="val" style="' + (sv ? "color:var(--teal)" : inc ? "color:var(--green)" : "") + '">' +
          (sv || inc ? "+" : "") + money(r.amount) + '</span>';
        (function (rec) { li.addEventListener("click", function () { openRecord(rec); }); })(r);
        ul.appendChild(li);
      });
    }
    $("ledgerHint").textContent = S.ledger.length ? "" : "数据只在本机，不会上传。";
  }

  function catchUpToToday() {
    if (!followToday || ledgerMode !== "day") return false;
    var t = todayDate();
    if (sameDay(selDay, t)) return false;
    view = new Date(t.getFullYear(), t.getMonth(), 1);
    selDay = t;
    return true;
  }

  function renderLedger() {
    catchUpToToday();
    if (view.getFullYear() !== selDay.getFullYear() || view.getMonth() !== selDay.getMonth()) {
      selDay = defaultDayForView();
    }
    paintLedgerMode();
    renderWeek();
    renderLedgerBody();
    pushWidget();
  }

  function renderCatBars(recs, total, boxId) {
    var box = $(boxId || "catBars");
    box.innerHTML = "";
    var sums = {};
    recs.forEach(function (r) { sums[r.cat] = (sums[r.cat] || 0) + r.amount; });
    var arr = CATS.map(function (c) { return { c: c, v: sums[c.id] || 0, col: catColor(c.name) }; })
      .filter(function (x) { return x.v > 0; })
      .sort(function (a, b) { return b.v - a.v; });
    if (arr.length === 0) {
      box.innerHTML = '<div class="empty">还没有记录</div>';
      return;
    }
    var maxV = arr[0].v;
    var sum = arr.reduce(function (a, x) { return a + x.v; }, 0);
    /* 构成条：宽度按占比，颜色与下面每行同源（同一 catColor） */
    var mix = document.createElement("div");
    mix.className = "mix";
    mix.innerHTML = arr.map(function (x, i) {
      return '<i class="m' + (i + 1) + '" style="width:' +
        (sum > 0 ? (x.v / sum * 100) : 0).toFixed(2) + '%;background:' + x.col + '"></i>';
    }).join("");
    box.appendChild(mix);
    arr.forEach(function (x) {
      var pct = total > 0 ? Math.round(x.v / total * 100) : Math.round(x.v / sum * 100);
      var row = document.createElement("div");
      row.className = "cat";
      row.innerHTML =
        '<span class="nm"><i class="cat-dot" style="background:' + x.col + '"></i>' + esc(x.c.name) + '</span>' +
        '<span class="track"><i style="width:' + Math.max(2, (x.v / maxV) * 100).toFixed(1) +
          '%;background:' + x.col + '"></i></span>' +
        '<span class="amt">' + money(x.v) + '</span>' +
        '<span class="pc">' + pct + '%</span>';
      box.appendChild(row);
    });
  }

  $("mPrev").innerHTML = I.left;
  $("mNext").innerHTML = I.right;
  $("wkPrev").innerHTML = I.left;
  $("wkNext").innerHTML = I.right;
  $("addIcon").innerHTML = I.plus;
  $("icoSound").innerHTML = I.sound;
  $("icoHaptic").innerHTML = I.haptic;
  $("icoExport").innerHTML = I.export;
  $("icoImport").innerHTML = I.import;
  $("icoTrash").innerHTML = I.trash;
  $("icoYear").innerHTML = I.chart;
  $("icoShare").innerHTML = I.export;
  $("icoShortcut").innerHTML = I.plus;
  $("icoUpdate").innerHTML = I.update;

  $("mPrev").addEventListener("click", function () {
    ledgerMode = "month";
    followToday = false;
    view = new Date(view.getFullYear(), view.getMonth() - 1, 1);
    selDay = defaultDayForView();
    haptic(6); audio.key(); renderLedger();
  });
  $("mNext").addEventListener("click", function () {
    followToday = false;
    var now = new Date();
    if (view.getFullYear() === now.getFullYear() && view.getMonth() === now.getMonth()) return;
    view = new Date(view.getFullYear(), view.getMonth() + 1, 1);
    selDay = defaultDayForView();
    haptic(6); audio.key(); renderLedger();
  });

  /* 今日 / 本月切换 */
  var ledgerModeBtns = document.querySelectorAll("#segLedger button");
  for (var lmi = 0; lmi < ledgerModeBtns.length; lmi++) {
    (function (b) {
      b.addEventListener("click", function () {
        var backToToday = b.dataset.mode === "day" && !sameDay(selDay, new Date());
        if (ledgerMode === b.dataset.mode && !backToToday) return;
        ledgerMode = b.dataset.mode;
        if (ledgerMode === "day") {
          var n = new Date();
          view = new Date(n.getFullYear(), n.getMonth(), 1);
          selDay = new Date(n.getFullYear(), n.getMonth(), n.getDate());
          followToday = true;
        }
        haptic(6); audio.key(); renderLedger();
      });
    })(ledgerModeBtns[lmi]);
  }

  $("backToday").addEventListener("click", function () {
    var n = new Date();
    view = new Date(n.getFullYear(), n.getMonth(), 1);
    selDay = new Date(n.getFullYear(), n.getMonth(), n.getDate());
    followToday = true;
    ledgerMode = "day";
    haptic(8); audio.key();
    renderLedger();
  });

  /* 月份选择 */
  var pickerYear = new Date().getFullYear();
  function renderMonthPicker() {
    var now = new Date();
    $("mpYear").textContent = pickerYear + " 年";
    $("mpNext").disabled = pickerYear >= now.getFullYear();
    var grid = $("mpGrid");
    grid.innerHTML = "";
    for (var m = 0; m < 12; m++) {
      (function (mm) {
        var b = document.createElement("button");
        b.textContent = (mm + 1) + "月";
        var future = pickerYear > now.getFullYear() || (pickerYear === now.getFullYear() && mm > now.getMonth());
        b.disabled = future;
        if (view.getFullYear() === pickerYear && view.getMonth() === mm && ledgerMode === "month") b.className = "on";
        b.addEventListener("click", function () {
          if (b.disabled) return;
          view = new Date(pickerYear, mm, 1);
          selDay = defaultDayForView();
          ledgerMode = "month";
          followToday = false;
          haptic(6); audio.key();
          renderLedger();
          dismiss();
        });
        grid.appendChild(b);
      })(m);
    }
  }
  $("mPick").addEventListener("click", function () {
    pickerYear = view.getFullYear();
    haptic(6); audio.key();
    renderMonthPicker();
    openSheet("sheetMonth");
  });
  $("mpPrev").innerHTML = I.left;
  $("mpNext").innerHTML = I.right;
  $("mpPrev").addEventListener("click", function () {
    pickerYear = Math.max(2015, pickerYear - 1);
    haptic(6); audio.key(); renderMonthPicker();
  });
  $("mpNext").addEventListener("click", function () {
    pickerYear = Math.min(new Date().getFullYear(), pickerYear + 1);
    haptic(6); audio.key(); renderMonthPicker();
  });
  $("mpClose").addEventListener("click", dismiss);

  /* ---------------- 记一笔 / 编辑 ---------------- */
  var draft = { amount: "0", cat: "food", kind: "expense", date: "", editId: null };
  var kindBtns = document.querySelectorAll("#segKind button");

  function applyKind(kind, cat) {
    draft.kind = kind;
    var list = catsOf(kind);
    var ok = false;
    for (var i = 0; i < list.length; i++) if (list[i].id === cat) ok = true;
    draft.cat = ok ? cat : list[0].id;
    for (var j = 0; j < kindBtns.length; j++) {
      kindBtns[j].classList.toggle("on", kindBtns[j].dataset.kind === kind);
    }
    $("saveBtn").textContent = kind === "save" ? "存入" : kind === "income" ? "记收入" : "保存支出";
    renderCats();
  }

  function renderCats() {
    var box = $("cats");
    box.innerHTML = "";
    catsOf(draft.kind).forEach(function (c) {
      var b = document.createElement("button");
      b.className = "chip" + (c.id === draft.cat ? " on" : "");
      b.innerHTML = I[c.icon] + "<span>" + c.name + "</span>";
      b.addEventListener("click", function () {
        draft.cat = c.id; haptic(6); audio.key(); renderCats();
      });
      box.appendChild(b);
    });
  }

  function renderAmount() {
    var el = $("amtInput");
    var v = draft.amount;
    if (el.value !== (v === "0" ? "" : v)) el.value = (v === "0" ? "" : v);
    $("saveBtn").disabled = !(parseFloat(v) > 0);
  }

  function bindAmountInput() {
    var el = $("amtInput");
    el.addEventListener("input", function () {
      var raw = this.value.replace(/[^\d.]/g, "");
      if (raw.indexOf(".") > -1) {
        var seg = raw.split(".");
        raw = seg.shift() + "." + seg.join("");
      }
      if (raw.indexOf(".") > -1) {
        var p = raw.split(".");
        raw = p[0] + "." + p[1].slice(0, 2);
      }
      if (raw.replace(".", "").length > 8) raw = raw.slice(0, 9);
      if (this.value !== raw) this.value = raw;
      draft.amount = raw || "0";
      $("saveBtn").disabled = !(parseFloat(draft.amount) > 0);
    });
    el.addEventListener("focus", function () { setTimeout(function () { try { el.select(); } catch (e) {} }, 30); });
  }

  function openLedger(rec) {
    editingId = rec ? rec.id : null;
    if (rec) {
      draft = {
        amount: String(rec.amount),
        cat: rec.cat,
        kind: rec.kind || "expense",
        date: ymd(new Date(rec.ts)),
        editId: rec.id
      };
      $("ledgerTitle").textContent = "编辑账单";
      $("ledgerSub").textContent = "改完直接保存";
      $("noteInput").value = rec.note || "";
    } else {
      draft = { amount: "0", cat: "food", kind: "expense",
        date: ymd(ledgerMode === "day" ? selDay : new Date()), editId: null };
      $("ledgerTitle").textContent = "记一笔";
      $("ledgerSub").textContent = "支出还是存钱，选一个";
      $("noteInput").value = "";
    }
    $("dateInput").value = draft.date;
    applyKind(draft.kind, draft.cat);
    renderAmount();
    haptic(8);
    openSheet("sheetLedger");
    setTimeout(function () {
      var el = $("amtInput");
      try { el.focus(); el.select(); } catch (e) {}
    }, 380);
  }

  for (var kb = 0; kb < kindBtns.length; kb++) {
    (function (b) {
      b.addEventListener("click", function () {
        haptic(6); audio.key();
        applyKind(b.dataset.kind, draft.cat);
      });
    })(kindBtns[kb]);
  }

  $("addBtn").addEventListener("click", function () { openLedger(null); });

  $("dateInput").addEventListener("change", function () {
    draft.date = this.value || ymd(new Date());
  });

  $("saveBtn").addEventListener("click", function () {
    var amt = parseFloat(draft.amount);
    if (!(amt > 0)) return;
    var dstr = $("dateInput").value || ymd(new Date());
    var ts = new Date(dstr + "T12:00:00").getTime();
    var recOp = null;
    if (draft.editId) {
      S.ledger.forEach(function (r) {
        if (r.id === draft.editId) {
          var keep = new Date(r.ts);
          var nd = new Date(dstr + "T" + pad(keep.getHours()) + ":" + pad(keep.getMinutes()) + ":00");
          r.amount = Math.round(amt * 100) / 100;
          r.cat = draft.cat;
          r.kind = draft.kind;
          r.note = $("noteInput").value.trim();
          r.ts = isNaN(nd.getTime()) ? ts : nd.getTime();
          recOp = r;
        }
      });
    } else {
      recOp = {
        id: Date.now() + "-" + Math.random().toString(36).slice(2, 7),
        ts: ts,
        amount: Math.round(amt * 100) / 100,
        cat: draft.cat,
        kind: draft.kind,
        note: $("noteInput").value.trim()
      };
      S.ledger.push(recOp);
    }
    var wasSave = draft.kind === "save";
    var editIdNow = draft.editId;
    save(recOp ? { op: "ledger.upsert",
      record: { id: recOp.id, ts: recOp.ts, amount: recOp.amount, kind: recOp.kind, cat: recOp.cat, note: recOp.note } } : null);
    audio.coin(draft.cat); haptic(12);
    dismiss();
    renderLedger(); renderStats();
    toast((editIdNow ? "已改好 " : wasSave ? "已存入 " : "已记 ") + money(amt));
  });

  /* ---------------- 记录详情 ---------------- */
  var currentRec = null;
  function openRecord(r) {
    currentRec = r;
    var c = catOf(r.cat);
    $("recTitle").textContent = money(r.amount);
    $("recSub").textContent = (isSave(r) ? "存入 · " : isIncome(r) ? "收入 · " : "") + c.name + (r.note ? " · " + r.note : "") + " · " + dayLabel(r.ts);
    haptic(6);
    openSheet("sheetRecord");
  }
  $("recClose").addEventListener("click", dismiss);
  $("recEdit").addEventListener("click", function () {
    var r = currentRec;
    closeSheets();
    /* 关掉一个再开一个，历史里就多压了一层，这里退回去再压新的一层 */
    if (sheetOpen) { sheetOpen = false; }
    setTimeout(function () { openLedger(r); }, 220);
  });
  $("recDelete").addEventListener("click", function () {
    if (!currentRec) return;
    /* spec-s2 §10：删除类无例外都要确认卡（split §8 S2-2「只加确认、不改视觉」） */
    var r = currentRec;
    var line = (isIncome(r) || isSave(r) ? "+ " : "− ") + dayKey(r.ts) + " · " +
      catOf(r.cat).name + " · " + money(r.amount);
    agConfirmLocal("删掉这笔？", line + "\n删了就找不回来", "删除", function () {
      S.ledger = S.ledger.filter(function (x) { return x.id !== r.id; });
      save({ op: "ledger.delete", id: r.id });
      audio.thud(); haptic(14);
      renderLedger(); toast("已删除");
    });
  });

  /* ---------------- 外观 ---------------- */
  var schemeBtns = document.querySelectorAll("#segScheme button");

  function resolveScheme() {
    var t = S.prefs.scheme || "auto";
    if (t === "auto") {
      try {
        return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
      } catch (e) { return "dark"; }
    }
    return t;
  }

  function applyTheme() {
    var scheme = resolveScheme();
    var root = document.documentElement;
    root.setAttribute("data-scheme", scheme);
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute("content", scheme === "light" ? "#F7F4EE" : "#15140F");
    nativeCall("setScheme", scheme);
    /* 分享卡是 canvas：深浅切换后重绘卡面与纸纹，当前折纸状态保留（spec §6） */
    if (shareMounted) {
      try {
        shareCard = renderShareSheet();
        sharePaper = sharePaperTexture(scheme === "dark");
        shareSetupCanvas();
        shareRender();
      } catch (e) {}
    }
  }

  function paintThemeUI() {
    for (var i = 0; i < schemeBtns.length; i++) {
      schemeBtns[i].classList.toggle("on", schemeBtns[i].dataset.scheme === (S.prefs.scheme || "auto"));
    }
  }

  for (var si = 0; si < schemeBtns.length; si++) {
    (function (b) {
      b.addEventListener("click", function () {
        S.prefs.scheme = b.dataset.scheme;
        save({ op: "prefs.set", prefs: { scheme: S.prefs.scheme } });
        applyTheme(); paintThemeUI(); haptic(6); audio.key();
      });
    })(schemeBtns[si]);
  }

  try {
    window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", function () {
      if ((S.prefs.scheme || "auto") === "auto") applyTheme();
    });
  } catch (e) {}

  /* ---------------- 设置 ---------------- */
  function paintSwitches() {
    $("swSound").classList.toggle("on", !!S.prefs.sound);
    $("swHaptic").classList.toggle("on", !!S.prefs.haptic);
    $("soundBtn").innerHTML = S.prefs.sound ? I.sound : I.soundOff;
  }
  $("rowSound").addEventListener("click", function () {
    S.prefs.sound = !S.prefs.sound; save({ op: "prefs.set", prefs: { sound: S.prefs.sound } }); paintSwitches(); haptic(6);
    if (S.prefs.sound) audio.key();
  });
  $("rowHaptic").addEventListener("click", function () {
    S.prefs.haptic = !S.prefs.haptic; save({ op: "prefs.set", prefs: { haptic: S.prefs.haptic } }); paintSwitches(); haptic(10);
  });
  $("soundBtn").addEventListener("click", function () {
    S.prefs.sound = !S.prefs.sound; save({ op: "prefs.set", prefs: { sound: S.prefs.sound } }); paintSwitches(); haptic(6);
    if (S.prefs.sound) audio.key();
    toast(S.prefs.sound ? "声音已开" : "已静音");
  });

  $("rowExport").addEventListener("click", function () {
    $("dataTitle").textContent = "导出备份";
    $("dataSub").textContent = "复制下面的文字存好，换手机时粘回来。";
    /* S1 §3.5：{ledger,portfolio,prefs}；ledger 按 ts ASC, id ASC，amount 为元。
       S1 遗留 2（经桥读快照）：镜像可能落后于库，优先用 dataSnapshot() 的真值。 */
    var snap = null;
    var raw = nativeCall("dataSnapshot");
    if (raw) { try { snap = JSON.parse(String(raw)); } catch (e) { snap = null; } }
    var exLedger = (snap && Array.isArray(snap.ledger) ? snap.ledger : S.ledger).slice().sort(function (a, b) {
      return (a.ts - b.ts) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
    }).map(function (r) {
      return { id: r.id, ts: r.ts, amount: r.amount, kind: r.kind, cat: r.cat, note: r.note };
    });
    $("dataArea").value = JSON.stringify({
      ledger: exLedger,
      portfolio: (snap && Array.isArray(snap.portfolio)) ? snap.portfolio : S.portfolio,
      prefs: (snap && snap.prefs) ? snap.prefs : S.prefs
    }, null, 1);
    $("dataArea").readOnly = true;
    $("dataAction").textContent = "复制";
    $("dataAction").dataset.mode = "export";
    openSheet("sheetData");
  });
  $("rowImport").addEventListener("click", function () {
    $("dataTitle").textContent = "导入备份";
    $("dataSub").textContent = "把之前导出的文字整段粘进来，会覆盖当前数据。";
    $("dataArea").value = "";
    $("dataArea").readOnly = false;
    $("dataAction").textContent = "导入";
    $("dataAction").dataset.mode = "import";
    openSheet("sheetData");
  });
  $("dataAction").addEventListener("click", function () {
    var mode = $("dataAction").dataset.mode;
    if (mode === "export") {
      var ta = $("dataArea");
      ta.select(); ta.setSelectionRange(0, 999999);
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(ta.value);
        else document.execCommand("copy");
        toast("已复制");
      } catch (e) { toast("请长按选中复制"); }
      audio.key();
    } else {
      try {
        var obj = JSON.parse($("dataArea").value);
        if (!obj || !Array.isArray(obj.ledger)) throw new Error("bad");
        /* S1：任意一条账目不可规范化则整包拒绝（spec §3.5），提示沿用 0.40 */
        if (!importValid(obj)) throw new Error("bad");
        S.ledger = importNormalize(obj.ledger);
        var importData = { ledger: obj.ledger };
        if (obj.prefs && typeof obj.prefs === "object" && !Array.isArray(obj.prefs)) {
          S.prefs = Object.assign(S.prefs, obj.prefs);
          importData.prefs = obj.prefs;
        }
        if (Array.isArray(obj.portfolio)) {
          S.portfolio = obj.portfolio.filter(function (x) { return x && x.code; });
          importData.portfolio = obj.portfolio;
        }
        save({ op: "import.apply", data: importData });
        dismiss();
        renderLedger(); paintSwitches();
        toast("导入成功"); audio.chime();
      } catch (e) { toast("这串数据看不懂"); audio.thud(); }
    }
  });
  $("dataClose").addEventListener("click", dismiss);

  $("rowClear").addEventListener("click", function () {
    if (!confirm("清空所有账目？这个操作没法撤销。")) return;
    S.ledger = [];
    save({ op: "ledger.clear" });
    /* 忽略版本单独存在 lilcount.updateIgnored，清空数据时一并删掉（与 lilcount.quotes 同处理） */
    try { localStorage.removeItem("lilcount.updateIgnored"); } catch (e) {}
    renderLedger();
    audio.thud(); haptic(18); toast("已清空");
  });

  /* ---------------- 统计 ---------------- */
  var statsRange = 30;

  /* ── 折线时间轴拖拽（design/stats-scrub）：拖动 = 预览，点击 = 钉住。
     只读 renderStats() 算好的 statsDays / statsPts / statsN，不重算 S.ledger，
     也不写任何汇总节点。 ── */
  var statsDays = [], statsPts = [], statsN = 30;
  var trendSel = null;      /* 已钉住的索引；null = 未选中 */
  var trendPress = null;    /* { id, x0, y0, scrubbing } */
  var trendScrollLock = -1;  /* 当前气泡索引，避免每帧重写文字 */
  var TREND_SLOP = 6;

  /* 日期格式提升到模块级，气泡复用同一套（不新增第二套日期格式） */
  function dayName(d) { return (d.getMonth() + 1) + "月" + d.getDate() + "日"; }

  function trendRect() {
    var svg = $("trend");
    if (!svg) return null;
    try { return svg.getBoundingClientRect(); } catch (e) { return null; }
  }

  /* 最近邻命中：i = round((x_view - 4) / step)，不做插值（spec §3.4） */
  function trendHitTest(clientX) {
    var r = trendRect();
    if (!r || !r.width || !statsN) return 0;
    var xView = (clientX - r.left) / r.width * 320;
    var step = (320 - 8) / Math.max(1, statsN - 1);
    var i = Math.round((xView - 4) / step);
    return Math.max(0, Math.min(statsN - 1, i));
  }

  function trendText(i) {
    var d = statsDays[i];
    if (!d) return;
    var elD = $("trendBubbleDate"), elV = $("trendBubbleVal");
    if (elD) elD.textContent = dayName(d.d);
    if (elV) {
      var v = d.v || 0;
      elV.textContent = v > 0 ? money(v) : "无记录";
      elV.classList.toggle("void", !(v > 0));
    }
  }

  /* 气泡定位：横向在舞台内夹紧，纵向优先放点上方，放不下翻到下方（spec §3.3）。
     尺寸以 getBoundingClientRect() 实测为准（取整的 offsetWidth 会让 360 右缘溢出 0.2px）。 */
  function placeTrendBubble(i, pointerX) {
    var bub = $("trendBubble");
    var r = trendRect(), p = statsPts[i];
    if (!bub || !r || !r.width || !p) return;
    var sx = r.width / 320, sy = r.height / 132;
    var box = null;
    try { box = bub.getBoundingClientRect(); } catch (e) { box = null; }
    var bw = (box && box.width) || bub.offsetWidth || 120;
    var bh = (box && box.height) || bub.offsetHeight || 28;
    var px = pointerX === undefined || pointerX === null ? p[0] * sx : pointerX;
    px = Math.max(0, Math.min(r.width, px));
    var py = p[1] * sy;
    var left = Math.max(0, Math.min(r.width - bw, px - bw / 2));
    var top = py - 6 - bh;
    var up = false;
    if (top < 0) { top = py + 6; up = true; }
    top = Math.max(0, Math.min(r.height - bh, top));
    bub.style.transform = "translate3d(" + left.toFixed(1) + "px," + top.toFixed(1) + "px,0)";
    bub.classList.toggle("tail-up", up);
    bub.classList.toggle("tail-down", !up);
    var tail = $("trendBubbleTail");
    if (tail) tail.style.left = Math.max(1, Math.min(bw - 2, px - left)).toFixed(1) + "px";
  }

  /* prevSel：这次之前已钉住的索引。只有「已钉住换到另一天」才加 .snap（transform 240ms），
     首次点击钉住只做 160ms opacity，transform 直接写终值（spec §5 动效表）。 */
  function showTrendBubble(i, mode, pointerX, prevSel) {
    if (!statsDays.length) return;
    var bub = $("trendBubble"), sel = $("trendSel"), p = statsPts[i];
    if (!bub || !sel || !p) return;
    var pinned = mode === "pinned";
    var before = prevSel === undefined ? trendSel : prevSel;
    var snap = pinned && before !== null && before !== i;
    if (i !== trendScrollLock) { trendText(i); trendScrollLock = i; }
    bub.classList.add("on");
    bub.classList.toggle("pinned", pinned);
    bub.classList.toggle("snap", snap);
    placeTrendBubble(i, pointerX);
    sel.classList.add("on");
    var g = $("trendGuide"), dot = $("trendDot");
    if (g) {
      g.setAttribute("x1", p[0].toFixed(1));
      g.setAttribute("x2", p[0].toFixed(1));
      g.classList.toggle("pinned", pinned);
    }
    if (dot) {
      dot.setAttribute("cx", p[0].toFixed(1));
      dot.setAttribute("cy", p[1].toFixed(1));
      dot.classList.toggle("pinned", pinned);
    }
  }

  function hideTrendBubble() {
    var bub = $("trendBubble"), sel = $("trendSel");
    if (bub) { bub.classList.remove("on"); bub.classList.remove("snap"); bub.classList.remove("pinned"); }
    if (sel) sel.classList.remove("on");
    trendScrollLock = -1;
  }

  function selectTrendDay(i) {
    if (!statsDays.length) return;
    var prev = trendSel;
    trendSel = Math.max(0, Math.min(statsDays.length - 1, i));
    showTrendBubble(trendSel, "pinned", undefined, prev);
    haptic(4);
  }

  function clearTrendSelection() {
    trendSel = null;
    hideTrendBubble();
  }

  /* 按真实 pointerId 释放捕获（spec §3.7：pointerup / cancel / lost / blur 都幂等释放） */
  function releaseTrendCapture(id) {
    if (id === undefined || id === null) return;
    var svg = $("trend");
    if (!svg || !svg.releasePointerCapture) return;
    try {
      if (svg.hasPointerCapture && !svg.hasPointerCapture(id)) return;
      svg.releasePointerCapture(id);
    } catch (e) {}
  }

  function resetTrendScrub() {
    var id = trendPress ? trendPress.id : null;
    trendPress = null;
    releaseTrendCapture(id);
    clearTrendSelection();
    var bub = $("trendBubble");
    if (bub) { bub.classList.remove("pinned"); bub.classList.remove("snap"); }
  }

  function trendDown(e) {
    if (!statsDays.length || !statsPts.length) return;
    if (e.isPrimary === false) return;
    if (e.pointerType === "mouse" && e.button !== 0) return;
    trendPress = { id: e.pointerId, x0: e.clientX, y0: e.clientY, scrubbing: false };
    var svg = $("trend");
    try { if (svg && svg.setPointerCapture) svg.setPointerCapture(e.pointerId); } catch (err) {}
  }

  function trendMove(e) {
    if (!trendPress || trendPress.id !== e.pointerId) return;
    var dx = e.clientX - trendPress.x0, dy = e.clientY - trendPress.y0;
    if (!trendPress.scrubbing) {
      if (Math.abs(dx) >= TREND_SLOP && Math.abs(dx) >= Math.abs(dy)) {
        trendPress.scrubbing = true;
        /* 进入拖动的那一帧放弃旧选中，否则会留下孤儿竖线（spec §3.2） */
        trendSel = null;
        var sel = $("trendSel");
        if (sel) sel.classList.remove("on");
        trendScrollLock = -1;
      } else return;
    }
    var r = trendRect();
    showTrendBubble(trendHitTest(e.clientX), "preview", r ? e.clientX - r.left : undefined);
  }

  function trendUp(e) {
    if (!trendPress || trendPress.id !== e.pointerId) return;
    var press = trendPress;
    trendPress = null;
    releaseTrendCapture(press.id);
    if (press.scrubbing) { hideTrendBubble(); return; }   /* 松手不留下选中态 */
    var dx = e.clientX - press.x0, dy = e.clientY - press.y0;
    if (Math.max(Math.abs(dx), Math.abs(dy)) <= TREND_SLOP) { selectTrendDay(trendHitTest(e.clientX)); return; }
    /* 纵向滚动 / 斜向手势：不选中，也不清旧选中 */
  }

  function trendCancel(e) {
    if (!trendPress) return;
    if (e && e.pointerId !== undefined && trendPress.id !== e.pointerId) return;
    var id = trendPress.id, wasScrub = trendPress.scrubbing;
    trendPress = null;
    releaseTrendCapture(id);
    if (wasScrub) hideTrendBubble();
    if (trendSel !== null) showTrendBubble(trendSel, "pinned");   /* 未开始的选中保留 */
  }

  /* 只绑一次：监听挂在静态的 #trend 上，renderStats() 只换 innerHTML */
  function bindTrendScrub() {
    var svg = $("trend");
    if (!svg) return;
    svg.addEventListener("pointerdown", trendDown);
    svg.addEventListener("pointermove", trendMove);
    svg.addEventListener("pointerup", trendUp);
    svg.addEventListener("pointercancel", trendCancel);
    svg.addEventListener("lostpointercapture", trendCancel);
    document.addEventListener("click", function (e) {
      if (trendSel === null) return;
      var box = $("trendBox");
      if (box && !box.contains(e.target)) clearTrendSelection();
    }, true);
    window.addEventListener("resize", function () {
      if (trendSel === null || !statsPts[trendSel]) { resetTrendScrub(); return; }
      var r = trendRect();
      placeTrendBubble(trendSel, r ? statsPts[trendSel][0] * r.width / 320 : undefined);
    });
    window.addEventListener("blur", function () {
      if (!trendPress) return;
      var id = trendPress.id, wasScrub = trendPress.scrubbing;
      trendPress = null;
      releaseTrendCapture(id);          /* blur 也释放捕获，不留下悬空的指针 */
      if (wasScrub) hideTrendBubble();
      if (trendSel !== null) showTrendBubble(trendSel, "pinned");
    });
  }

  function streakDays() {
    var set = {};
    S.ledger.forEach(function (r) { set[dayKey(r.ts)] = 1; });
    var cur = new Date(), count = 0;
    if (!set[dayKey(cur.getTime())]) cur = new Date(cur.getFullYear(), cur.getMonth(), cur.getDate() - 1);
    while (set[dayKey(cur.getTime())]) {
      count++;
      cur = new Date(cur.getFullYear(), cur.getMonth(), cur.getDate() - 1);
    }
    return count;
  }

  function renderStats() {
    resetTrendScrub();   /* 切档 / 保存 / 编辑 / 删除都走这里，清掉旧索引 */
    var n = statsRange, now = new Date();
    var days = [];
    for (var i = n - 1; i >= 0; i--) {
      var d0 = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i);
      var k = dayKey(d0.getTime());
      /* 折线与日均只算支出：收入/存钱不计入（标题就是「日均支出」「· 支出」） */
      var v = S.ledger.reduce(function (a, r) {
        return a + (dayKey(r.ts) === k && !isSave(r) && !isIncome(r) ? r.amount : 0);
      }, 0);
      days.push({ d: d0, v: v });
    }
    var startTs = days[0].d.getTime();
    var recs = S.ledger.filter(function (r) { return r.ts >= startTs && !isSave(r) && !isIncome(r); });
    var total = days.reduce(function (a, x) { return a + x.v; }, 0);
    var activeDays = days.filter(function (x) { return x.v > 0; }).length;

    var stTitle = document.querySelector("#p-stats .large-title");
    if (stTitle) stTitle.textContent = n === 7 ? "七天" : "三十天";
    $("avgSub").textContent = dayName(days[0].d) + " — " + dayName(days[n - 1].d) + " · 支出";
    $("avgVal").textContent = money(total / (activeDays || 1));
    $("avgCap").textContent = "日均支出 · 共 " + money(total);

    var W = 320, H = 132, padX = 4, top = 14, bottom = 16;
    var max = days.reduce(function (a, x) { return Math.max(a, x.v); }, 0);
    var pts = days.map(function (x, i) {
      var px = padX + i * (W - padX * 2) / Math.max(1, n - 1);
      var py = H - bottom - (max > 0 ? (x.v / max) * (H - top - bottom) : 0);
      return [px, py];
    });
    var line = pts.map(function (p, i) {
      return (i ? "L" : "M") + p[0].toFixed(1) + " " + p[1].toFixed(1);
    }).join(" ");
    var area = line + " L" + pts[pts.length - 1][0].toFixed(1) + " " + (H - bottom) +
      " L" + pts[0][0].toFixed(1) + " " + (H - bottom) + " Z";
    var dots = "";
    if (n <= 7) {
      pts.forEach(function (p) {
        dots += '<circle cx="' + p[0].toFixed(1) + '" cy="' + p[1].toFixed(1) +
          '" r="2.6" style="fill:var(--green)"/>';
      });
    }
    /* 只有一条支出折线（spec §5）：不再画收入虚线——收入与支出不同量纲，
       共用支出口径的 max 会把 y 算成负数画到卡片外（S3 评审 B1）。 */
    var gStep = (H - top - bottom) / 3, grid = "";
    for (var gi = 1; gi <= 3; gi++) {
      grid += '<path class="grid" d="M0 ' + (top + gStep * gi).toFixed(1) + 'H' + W +
        '" style="fill:none;stroke:var(--sep);stroke-width:1;stroke-dasharray:2 4"/>';
    }
    $("trend").innerHTML = '<rect class="hit" x="0" y="0" width="' + W + '" height="' + H + '"/>' +
      grid +
      '<path class="area" d="' + area + '" style="fill:var(--green);opacity:.07"/>' +
      '<path class="line" d="' + line + '" style="fill:none;stroke:var(--green);stroke-width:1.6;' +
        'stroke-linecap:round;stroke-linejoin:round"/>' +
      dots +
      '<g id="trendSel">' +
        '<line id="trendGuide" x1="4" x2="4" y1="14" y2="116"/>' +
        '<circle id="trendDot" cx="4" cy="116" r="3.2"/>' +
      '</g>';

    var fmt = function (d) { return (d.getMonth() + 1) + "/" + d.getDate(); };
    $("trendX").innerHTML = "<span>" + fmt(days[0].d) + "</span><span>" +
      fmt(days[Math.floor((n - 1) / 2)].d) + "</span><span>" + fmt(days[n - 1].d) + "</span>";

    $("stCount").textContent = recs.length;
    var maxOne = recs.reduce(function (a, r) { return Math.max(a, r.amount); }, 0);
    $("stMax").textContent = money(maxOne);
    $("stStreak").textContent = streakDays() + " 天";
    renderCatBars(recs, total, "stCats");

    /* 交互层只读这三个缓存：不重算数据、不改汇总数字 */
    statsDays = days; statsPts = pts; statsN = n;
  }

  var rangeBtns = document.querySelectorAll("#segRange button");
  for (var ri = 0; ri < rangeBtns.length; ri++) {
    (function (b) {
      b.addEventListener("click", function () {
        statsRange = parseInt(b.dataset.range, 10) || 30;
        for (var k = 0; k < rangeBtns.length; k++) rangeBtns[k].classList.toggle("on", rangeBtns[k] === b);
        haptic(6); audio.key();
        renderStats();
      });
    })(rangeBtns[ri]);
  }

  /* ---------------- 年度总结 ---------------- */
  var yearView = new Date().getFullYear();

  function sumOf(arr) { return arr.reduce(function (a, r) { return a + r.amount; }, 0); }

  function renderYear() {
    var y = yearView, now = new Date();
    $("yLabel").textContent = y + " 年";
    $("yNext").disabled = y >= now.getFullYear();

    var months = [];
    for (var m = 0; m < 12; m++) months.push({ spend: 0, save: 0, income: 0 });
    var inYear = S.ledger.filter(function (r) { return new Date(r.ts).getFullYear() === y; });
    var spend = 0, saveSum = 0, incomeSum = 0, maxOne = 0, daySet = {};
    inYear.forEach(function (r) {
      var mi = new Date(r.ts).getMonth();
      daySet[dayKey(r.ts)] = 1;
      if (isSave(r)) { months[mi].save += r.amount; saveSum += r.amount; }
      else if (isIncome(r)) { months[mi].income += r.amount; incomeSum += r.amount; }
      else {
        months[mi].spend += r.amount; spend += r.amount;
        if (r.amount > maxOne) maxOne = r.amount;
      }
    });

    $("ySpend").textContent = money(spend);
    $("ySave").textContent = "存下 " + money(saveSum) + " · 收入 " + money(incomeSum);
    var activeDays = Object.keys(daySet).length;
    $("yDays").textContent = activeDays;
    $("yMax").textContent = money(maxOne);
    $("yAvg").textContent = money(activeDays ? spend / activeDays : 0);

    /* 12 柱同色（--label3），当月用 --green 标出；高度仍用稳健上限 */
    var mv = months.map(function (x) { return x.spend; });
    var capMonth = robustCap(mv);
    var maxMonth = mv.reduce(function (a, v) { return Math.max(a, v); }, 0);
    var overMonth = mv.some(function (v) { return v > capMonth; });
    var isThisYear = y === now.getFullYear();
    var html = "";
    months.forEach(function (x, i) {
      var v = x.spend;
      var h = capMonth <= 0 || v <= 0 ? 2 : Math.max(2, Math.round(Math.min(1, v / capMonth) * 72));
      var cls = (isThisYear && i === now.getMonth() ? "now" : "") +
        (v > 0 ? "" : " zero") + (v > capMonth && capMonth > 0 ? " clipped" : "");
      html += '<div class="m"><div class="bars"><i class="' + cls + '" style="height:' + h + 'px"></i></div>' +
        '<span>' + (i + 1) + '</span></div>';
    });
    $("yMonths").innerHTML = html;
    $("yNote").textContent = overMonth
      ? "刻度上限 " + money(capMonth) + "，尖角柱实际更高（最高 " + money(maxMonth) + "）" : "";

    var exp = inYear.filter(function (r) { return !isSave(r); });
    renderCatBars(exp, spend, "yCats");
  }

  $("rowYear").addEventListener("click", function () {
    haptic(8); audio.key();
    yearView = new Date().getFullYear();
    renderYear();
    openSheet("sheetYear");
  });
  $("yPrev").innerHTML = I.left;
  $("yNext").innerHTML = I.right;
  $("yPrev").addEventListener("click", function () {
    yearView--; haptic(6); audio.key(); renderYear();
  });
  $("yNext").addEventListener("click", function () {
    if (yearView >= new Date().getFullYear()) return;
    yearView++; haptic(6); audio.key(); renderYear();
  });
  $("yearClose").addEventListener("click", dismiss);

  /* ---------------- 分享卡：卡面 + 折纸（design/paper-plane） ----------------
     卡面与折纸全部走 canvas 2D——WebView 里 3D transform 在 overflow:hidden 容器内会撕裂。
     颜色一律读 :root 的既有 token（canvas 拿不到 CSS 变量，只能 getComputedStyle），
     本文件不新增十六进制色值，也不新增 token。 */
  var SHARE_W = 1080, SHARE_H = 1350;
  var shareState = "card";
  var shareCard = null;      /* 1080×1350 卡面：存相册传的就是它 */
  var sharePaper = null;     /* 纯纸纹：飞机机翼贴图 */
  var shareCv = null, shareCtx = null;
  var shareMounted = false;
  var shareRaf = 0, shareTimers = [], shareDrag = null;
  var shareGeo = { w: 350, h: 437, cardW: 300, cardH: 375, cardX: 25, cardY: 31 };
  var ST = { crease: 0, foldH: 0, foldV: 0, unfold: 0, plane: 0, fly: 0, flyX: 0, rot: 0 };

  function tok(name, fallback) {
    var v = "";
    try {
      v = String(getComputedStyle(document.documentElement).getPropertyValue(name) || "").trim();
    } catch (e) {}
    return v || fallback || "black";
  }
  /* token → rgba()：token 本身是既有值，只在这里换算透明度，不产生新色值 */
  function rgbaOf(css, a) {
    var s = String(css || "").trim(), r = 0, g = 0, b = 0, m;
    if (s.charAt(0) === "#") {
      var h = s.slice(1);
      if (h.length === 3) h = h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
      r = parseInt(h.slice(0, 2), 16); g = parseInt(h.slice(2, 4), 16); b = parseInt(h.slice(4, 6), 16);
    } else if ((m = /rgba?\(([^)]+)\)/.exec(s))) {
      var p = m[1].split(",");
      r = parseFloat(p[0]); g = parseFloat(p[1]); b = parseFloat(p[2]);
    }
    if (!isFinite(r)) r = 0;
    if (!isFinite(g)) g = 0;
    if (!isFinite(b)) b = 0;
    return "rgba(" + Math.round(r) + "," + Math.round(g) + "," + Math.round(b) + "," + a + ")";
  }
  function shareRgb(css) {
    var m = /rgba?\(([^)]+)\)/.exec(rgbaOf(css, 1));
    var p = m ? m[1].split(",") : [0, 0, 0];
    return [parseInt(p[0], 10) || 0, parseInt(p[1], 10) || 0, parseInt(p[2], 10) || 0];
  }
  /* 压暗/投影：素纸用墨的透明度，墨夜直接压黑（spec §5.1） */
  function shareShade(a, dark) {
    return dark ? "rgba(0,0,0," + a + ")" : rgbaOf(tok("--label"), a);
  }
  /* 分类色走既有 catColor()（唯一映射处），把 var(--cN) 换成 canvas 能吃的实色 */
  function catToken(name) {
    var v = catColor(name);
    var m = /var\(\s*(--[\w-]+)\s*\)/.exec(String(v));
    return m ? tok(m[1], tok("--label3")) : v;
  }
  function shareRng(seed) {
    return function () {
      seed |= 0; seed = (seed + 0x6D2B79F5) | 0;
      var t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }
  function shareSpaced(g, text, x, y, sp) {
    var cx = x;
    for (var i = 0; i < text.length; i++) {
      g.fillText(text.charAt(i), cx, y);
      cx += g.measureText(text.charAt(i)).width + sp;
    }
  }
  var SHARE_SERIF = '"Songti SC","Noto Serif CJK SC","Noto Serif SC","Source Han Serif SC","Songti TC","SimSun",serif';
  var SHARE_SANS = '-apple-system,BlinkMacSystemFont,"PingFang SC","Helvetica Neue",system-ui,"Noto Sans SC",sans-serif';

  /* 纯纸面：纸底 + 帘纹 + 纤维颗粒 + 洒金 + 四角压暗（spec §5.1） */
  function sharePaperTexture(dark) {
    var cv = document.createElement("canvas");
    cv.width = SHARE_W; cv.height = SHARE_H;
    var g = cv.getContext("2d");
    if (!g) return cv;
    var ink = tok("--label"), gold = tok("--orange");

    g.fillStyle = tok("--bg");
    g.fillRect(0, 0, SHARE_W, SHARE_H);
    var grad = g.createLinearGradient(0, 0, SHARE_W * 0.6, SHARE_H);
    grad.addColorStop(0, rgbaOf(ink, 0));
    grad.addColorStop(0.55, rgbaOf(ink, 0));
    grad.addColorStop(1, rgbaOf(ink, 0.05));
    g.fillStyle = grad;
    g.fillRect(0, 0, SHARE_W, SHARE_H);

    g.strokeStyle = rgbaOf(ink, dark ? 0.030 : 0.026);
    g.lineWidth = 1;
    for (var y = 0; y < SHARE_H; y += 34) {
      g.beginPath(); g.moveTo(0, y + 0.5); g.lineTo(SHARE_W, y + 0.5); g.stroke();
    }

    var tile = document.createElement("canvas");
    tile.width = tile.height = 180;
    var tg = tile.getContext("2d");
    if (tg && tg.createImageData) {
      var img = tg.createImageData(180, 180), rr = shareRng(20261204), rgb = shareRgb(ink);
      for (var i = 0; i < img.data.length; i += 4) {
        var v = rr(), a = v > 0.82 ? 16 : v > 0.55 ? 7 : 2;
        img.data[i] = rgb[0]; img.data[i + 1] = rgb[1]; img.data[i + 2] = rgb[2]; img.data[i + 3] = a;
      }
      tg.putImageData(img, 0, 0);
      g.fillStyle = g.createPattern(tile, "repeat");
      g.fillRect(0, 0, SHARE_W, SHARE_H);
    }

    var r2 = shareRng(77123);
    for (var k = 0; k < 86; k++) {
      var fx = r2() * SHARE_W, fy = r2() * SHARE_H, s = 1.6 + Math.pow(r2(), 2.6) * 7.2;
      g.save();
      g.translate(fx, fy); g.rotate(r2() * 6.283);
      g.globalAlpha = 0.12 + r2() * 0.34;
      g.fillStyle = gold;
      g.fillRect(-s * 0.5, -s * 0.16, s, s * 0.32);
      g.restore();
    }

    var vg = g.createRadialGradient(SHARE_W / 2, SHARE_H / 2, SHARE_H * 0.34,
      SHARE_W / 2, SHARE_H / 2, SHARE_H * 0.86);
    vg.addColorStop(0, rgbaOf(ink, 0));
    vg.addColorStop(1, shareShade(dark ? 0.34 : 0.05, dark));
    g.fillStyle = vg;
    g.fillRect(0, 0, SHARE_W, SHARE_H);
    return cv;
  }

  /* 卡面（1080×1350，导出即所见）：纸纹 + 月份 + 金额 + 分类条 + 印章 */
  function renderShareSheet() {
    var cv = document.createElement("canvas");
    cv.width = SHARE_W; cv.height = SHARE_H;
    var g = cv.getContext("2d");
    if (!g) return cv;
    var dark = resolveScheme() === "dark";
    var ink = tok("--label"), ink2 = tok("--label2"), ink3 = tok("--label3");
    var gold = tok("--orange"), green = tok("--green"), pink = tok("--pink"), paperBg = tok("--bg");

    var now = new Date();
    var monthAll = monthRecords(now);
    /* 口径按 0.38.1 既有行为：主金额与分类条 = 支出 + 收入（存钱不计入），「存入」单列存钱合计。
       注意：统计页仍只算支出，两边口径不同是设计意图（spec §6 已澄清）。 */
    var recs = monthAll.filter(function (r) { return !isSave(r); });
    var total = sumOf(recs);
    var saveSum = sumOf(monthAll.filter(isSave));

    var pv = sharePaperTexture(dark);
    try { g.drawImage(pv, 0, 0); } catch (e) { g.fillStyle = paperBg; g.fillRect(0, 0, SHARE_W, SHARE_H); }

    /* 印刷边线 + 分隔线（内缩 48.75 / 1.5px） */
    g.strokeStyle = rgbaOf(ink, 0.10);
    g.lineWidth = 1.5;
    g.strokeRect(48.75, 48.75, SHARE_W - 97.5, SHARE_H - 97.5);
    g.strokeStyle = rgbaOf(ink, 0.13);
    g.lineWidth = 1;
    [200.5, 590.5, 1150.5].forEach(function (yy) {
      g.beginPath(); g.moveTo(96, yy); g.lineTo(SHARE_W - 96, yy); g.stroke();
    });

    g.textAlign = "left";
    g.textBaseline = "alphabetic";
    g.fillStyle = ink2;
    g.font = "500 30px " + SHARE_SANS;
    shareSpaced(g, "LILCOUNT", 96, 152, 9);

    g.fillStyle = gold;
    g.font = "400 30px " + SHARE_SERIF;
    g.textAlign = "right";
    g.fillText(now.getFullYear() + " · " + pad(now.getMonth() + 1), SHARE_W - 96, 152);
    g.textAlign = "left";

    g.fillStyle = ink3;
    g.font = "400 30px " + SHARE_SANS;
    shareSpaced(g, "本月收支", 96, 300, 10);

    /* 主金额：130px 起，超长（¥1,234,567.89）降到 96px，绝不越出 984 基线 */
    var amtText = money(total), size = 130;
    g.font = "400 " + size + "px " + SHARE_SERIF;
    while (size > 72 && g.measureText(amtText).width > (SHARE_W - 96 - 92)) {
      size -= 6;
      g.font = "400 " + size + "px " + SHARE_SERIF;
    }
    g.fillStyle = ink;
    g.fillText(amtText, 92, 440);

    g.fillStyle = green;
    g.font = "400 36px " + SHARE_SERIF;
    g.fillText("存入 " + money(saveSum), 96, 512);

    g.fillStyle = ink3;
    g.font = "400 28px " + SHARE_SANS;
    shareSpaced(g, "花在哪", 96, 660, 8);
    g.textAlign = "right";
    g.font = "400 24px " + SHARE_SANS;
    g.fillText("占比", SHARE_W - 96, 660);
    g.textAlign = "left";

    var sums = {};
    recs.forEach(function (r) { sums[r.cat] = (sums[r.cat] || 0) + r.amount; });
    var arr = Object.keys(sums).map(function (k) {
      return { cat: catOf(k), v: sums[k] };
    }).sort(function (a, b) { return b.v - a.v; }).slice(0, 4);
    var maxOne = arr.length ? arr[0].v : 1;

    arr.forEach(function (x, i) {
      var yy = 750 + i * 110;
      g.fillStyle = ink;
      g.font = "400 40px " + SHARE_SANS;
      g.fillText(x.cat.name, 96, yy);
      g.textAlign = "right";
      g.font = "400 38px " + SHARE_SERIF;
      g.fillText(money(x.v), SHARE_W - 96, yy);
      g.textAlign = "left";
      g.fillStyle = rgbaOf(ink, 0.10);
      g.fillRect(96, yy + 20, SHARE_W - 192, 5);
      g.fillStyle = catToken(x.cat.name);
      g.globalAlpha = dark ? 0.85 : 0.92;
      g.fillRect(96, yy + 20, Math.max(5, (SHARE_W - 192) * (x.v / (maxOne || 1))), 5);
      g.globalAlpha = 1;
    });

    if (!arr.length) {
      g.fillStyle = rgbaOf(ink, 0.35);
      g.font = "400 36px " + SHARE_SANS;
      g.fillText("这个月还没花钱", 96, 780);
    }

    g.fillStyle = ink3;
    g.font = "400 26px " + SHARE_SANS;
    g.fillText("共 " + recs.length + " 笔 · 数据只在这台手机上", 96, 1200);
    g.fillStyle = gold;
    g.font = "500 20px " + SHARE_SANS;
    shareSpaced(g, "LILCOUNT · " + now.getFullYear(), 96, 1244, 6);

    /* 印章：84×84，--pink，-1.6 度 */
    g.save();
    g.translate(SHARE_W - 96 - 42, 1168 + 42);
    g.rotate(-0.028);
    g.fillStyle = pink;
    g.fillRect(-42, -42, 84, 84);
    g.fillStyle = paperBg;
    g.font = "400 44px " + SHARE_SERIF;
    g.textAlign = "center";
    g.textBaseline = "middle";
    g.fillText("记", 0, 3);
    g.restore();
    g.textAlign = "left";
    g.textBaseline = "alphabetic";

    return cv;
  }

  /* ---------------- 舞台与逐帧绘制 ---------------- */
  function shareRafAdd(fn) {
    if (window.requestAnimationFrame) return requestAnimationFrame(fn);
    return setTimeout(function () {
      fn((window.performance && performance.now) ? performance.now() : Date.now());
    }, 16);
  }
  function shareRafKill(id) {
    if (!id) return;
    if (window.cancelAnimationFrame) { try { cancelAnimationFrame(id); } catch (e) {} }
    else clearTimeout(id);
  }
  function shareCancelAnim() { shareRafKill(shareRaf); shareRaf = 0; }
  function shareAnim(ms, step, done) {
    shareCancelAnim();
    var t0 = (window.performance && performance.now) ? performance.now() : Date.now();
    function tick(now) {
      var p = Math.min(1, Math.max(0, (now - t0) / ms));
      step(p);
      shareRender();
      if (p < 1) shareRaf = shareRafAdd(tick);
      else { shareRaf = 0; if (done) done(); }
    }
    shareRaf = shareRafAdd(tick);
  }
  function shareAfter(fn, ms) { shareTimers.push(setTimeout(fn, ms)); }
  function shareClearTimers() { shareTimers.forEach(clearTimeout); shareTimers = []; }
  function shareEase(p) {
    return p < 0.5 ? 4 * p * p * p : 1 - Math.pow(-2 * p + 2, 3) / 2;
  }

  function shareSetupCanvas() {
    if (!shareCv) return;
    var r = null;
    try { r = shareCv.getBoundingClientRect(); } catch (e) {}
    var w = (r && r.width) || shareCv.clientWidth || 350;
    var h = (r && r.height) || Math.round(w * 1.25);
    var dpr = Math.min(window.devicePixelRatio || 1, 2);
    var bw = Math.max(1, Math.round(w * dpr)), bh = Math.max(1, Math.round(h * dpr));
    if (shareCv.width !== bw || shareCv.height !== bh) { shareCv.width = bw; shareCv.height = bh; }
    shareGeo.w = w;
    shareGeo.h = h;
    shareGeo.cardW = Math.min(300, w - 16);
    shareGeo.cardH = shareGeo.cardW * 375 / 300;
    shareGeo.cardX = (w - shareGeo.cardW) / 2;
    shareGeo.cardY = Math.max(10, (h - shareGeo.cardH) / 2);
    if (shareCtx && shareCtx.setTransform) shareCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function shareDrawCard(g) {
    if (!shareCard) return;
    g.save();
    g.shadowColor = shareShade(0.22, resolveScheme() === "dark");
    g.shadowBlur = 22;
    g.shadowOffsetY = 8;
    g.drawImage(shareCard, shareGeo.cardX, shareGeo.cardY, shareGeo.cardW, shareGeo.cardH);
    g.restore();
  }

  function shareSheetCanvas(w, h) {
    var c = document.createElement("canvas");
    c.width = Math.max(1, Math.round(w * 2));
    c.height = Math.max(1, Math.round(h * 2));
    return c;
  }

  /* 折纸：第一步下半张绕中线翻上去，第二步右半张绕竖线折到左边，
     最后剩左上四分之一；每一步都按 cos 投影 + 过 90° 后显示纸背（spec §3.2）。 */
  function shareDrawFold(g) {
    if (!shareCard) return;
    var dark = resolveScheme() === "dark";
    var ink = tok("--label");
    var creaseInk = rgbaOf(ink, 0.26);
    var backFill = tok("--bg-elev2");
    var shadow = function (a) { return shareShade(a, dark); };

    if (ST.foldH <= 0.001 && ST.foldV <= 0.001) {
      shareDrawCard(g);
      if (ST.crease > 0) {
        var cw = shareGeo.cardW * Math.min(1, ST.crease);
        var mx = shareGeo.cardX + shareGeo.cardW / 2;
        var my = shareGeo.cardY + shareGeo.cardH / 2;
        g.fillStyle = creaseInk;
        g.fillRect(mx - cw / 2, my - 0.8, cw, 1.6);
      }
      return;
    }

    var curW = shareGeo.cardW, curH = shareGeo.cardH;
    var sheet = shareSheetCanvas(curW, curH);
    var sg = sheet.getContext("2d");
    if (!sg) return;
    sg.drawImage(shareCard, 0, 0, sheet.width, sheet.height);

    /* 第一折：水平中线，下半张翻上去 */
    if (ST.foldH > 0.001) {
      var a = ST.foldH * Math.PI, cA = Math.cos(a), sA = Math.abs(cA);
      var half = sheet.height / 2;
      var next = shareSheetCanvas(curW, curH / 2);
      var ng = next.getContext("2d");
      if (ng) {
        ng.drawImage(sheet, 0, 0, sheet.width, half, 0, 0, next.width, next.height);
        if (sA > 0.004) {
          var flapH = next.height * sA;
          var fy = cA > 0 ? next.height : next.height - flapH;
          ng.save();
          ng.beginPath(); ng.rect(0, fy, next.width, flapH); ng.clip();
          ng.save();
          ng.translate(0, next.height);
          ng.scale(1, cA);
          ng.drawImage(sheet, 0, half, sheet.width, half, 0, 0, next.width, next.height);
          ng.restore();
          var back = Math.min(1, Math.max(0, (Math.abs(a) - Math.PI / 2) / (Math.PI / 4)));
          if (back > 0.01) {
            ng.globalAlpha = back * 0.90;
            ng.fillStyle = backFill;
            ng.fillRect(0, fy, next.width, flapH);
            ng.globalAlpha = back * 0.13;
            ng.save();
            ng.translate(0, next.height);
            ng.scale(1, cA);
            ng.drawImage(sheet, 0, half, sheet.width, half, 0, 0, next.width, next.height);
            ng.restore();
            ng.globalAlpha = 1;
          }
          var shA = Math.sin(Math.min(1, Math.max(0, ST.foldH)) * Math.PI);
          if (shA > 0.02) {
            var ga = ng.createLinearGradient(0, fy, 0, fy + flapH);
            if (cA > 0) { ga.addColorStop(0, shadow(0)); ga.addColorStop(1, shadow(0.30 * shA)); }
            else { ga.addColorStop(0, shadow(0.30 * shA)); ga.addColorStop(1, shadow(0)); }
            ng.fillStyle = ga;
            ng.fillRect(0, fy, next.width, flapH);
          }
          ng.restore();
        }
        ng.fillStyle = creaseInk;
        ng.fillRect(0, next.height - 1, next.width, 2);
      }
      sheet = next;
      curH = curH / 2;
    }

    /* 第二折：竖中线，右半张折到左边 */
    if (ST.foldV > 0.001) {
      var b = ST.foldV * Math.PI, cB = Math.cos(b), sB = Math.abs(cB);
      var halfW = sheet.width / 2;
      var nextV = shareSheetCanvas(curW / 2, curH);
      var nv = nextV.getContext("2d");
      if (nv) {
        nv.drawImage(sheet, 0, 0, halfW, sheet.height, 0, 0, nextV.width, nextV.height);
        if (sB > 0.004) {
          var flapW = nextV.width * sB;
          var fx = cB > 0 ? nextV.width : nextV.width - flapW;
          nv.save();
          nv.beginPath(); nv.rect(fx, 0, flapW, nextV.height); nv.clip();
          nv.save();
          nv.translate(nextV.width, 0);
          nv.scale(cB, 1);
          nv.drawImage(sheet, halfW, 0, halfW, sheet.height, 0, 0, nextV.width, nextV.height);
          nv.restore();
          var backV = Math.min(1, Math.max(0, (Math.abs(b) - Math.PI / 2) / (Math.PI / 4)));
          if (backV > 0.01) {
            nv.globalAlpha = backV * 0.90;
            nv.fillStyle = backFill;
            nv.fillRect(fx, 0, flapW, nextV.height);
            nv.globalAlpha = backV * 0.13;
            nv.save();
            nv.translate(nextV.width, 0);
            nv.scale(cB, 1);
            nv.drawImage(sheet, halfW, 0, halfW, sheet.height, 0, 0, nextV.width, nextV.height);
            nv.restore();
            nv.globalAlpha = 1;
          }
          var shB = Math.sin(Math.min(1, Math.max(0, ST.foldV)) * Math.PI);
          if (shB > 0.02) {
            var gb = nv.createLinearGradient(fx, 0, fx + flapW, 0);
            if (cB > 0) { gb.addColorStop(0, shadow(0)); gb.addColorStop(1, shadow(0.30 * shB)); }
            else { gb.addColorStop(0, shadow(0.30 * shB)); gb.addColorStop(1, shadow(0)); }
            nv.fillStyle = gb;
            nv.fillRect(fx, 0, flapW, nextV.height);
          }
          nv.restore();
        }
        nv.fillStyle = creaseInk;
        nv.fillRect(nextV.width - 1, 0, 2, nextV.height);
      }
      sheet = nextV;
      curW = curW / 2;
    }

    var dx = shareGeo.cardX + (shareGeo.cardW - curW) / 2;
    var dy = shareGeo.cardY + (shareGeo.cardH - curH) / 2;
    g.save();
    g.shadowColor = shadow(Math.max(0.10, 0.20 - 0.10 * (ST.foldH + ST.foldV) / 2));
    g.shadowBlur = 18;
    g.shadowOffsetY = 6;
    g.drawImage(sheet, 0, 0, sheet.width, sheet.height, dx, dy, curW, curH);
    g.restore();
  }

  /* 纸飞机：250×170 逻辑路径，绘制缩放 k=0.8（spec §5.3） */
  var PLANE_PATH = {
    wing: [[18, 118], [206, 20], [232, 40], [146, 132]],
    body: [[146, 132], [232, 40], [190, 140], [158, 143]]
  };
  var PLANE_CX = 125, PLANE_CY = 85;

  function sharePoly(g, pts, k) {
    g.beginPath();
    for (var i = 0; i < pts.length; i++) {
      var x = pts[i][0] * k, y = pts[i][1] * k;
      if (i) g.lineTo(x, y); else g.moveTo(x, y);
    }
    g.closePath();
  }

  function shareDrawPlane(g, cx, cy, scale, rot, alpha, withShadow) {
    if (alpha <= 0.01) return;
    var dark = resolveScheme() === "dark";
    var ink = tok("--label");
    var k = 0.80 * scale;
    var line = function (a) { return rgbaOf(ink, a); };
    g.save();
    g.globalAlpha = alpha;
    g.translate(cx, cy);
    g.rotate(rot);

    if (withShadow) {
      g.save();
      g.globalAlpha = alpha * 0.16;
      g.fillStyle = shareShade(1, dark);
      try { g.filter = "blur(7px)"; } catch (e) {}
      g.beginPath();
      g.ellipse(6, 60 * k, 76 * k, 12 * k, 0, 0, Math.PI * 2);
      g.fill();
      g.restore();
    }

    g.translate(-PLANE_CX * k, -PLANE_CY * k);

    var wing = g.createLinearGradient(20 * k, 120 * k, 220 * k, 30 * k);
    wing.addColorStop(0, tok(dark ? "--bg-elev3" : "--bg"));
    wing.addColorStop(0.55, tok("--bg-elev2"));
    wing.addColorStop(1, tok(dark ? "--bg-elev2" : "--bg-elev3"));
    sharePoly(g, PLANE_PATH.wing, k);
    g.fillStyle = wing;
    g.fill();

    if (sharePaper) {
      g.save();
      sharePoly(g, PLANE_PATH.wing, k);
      g.clip();
      g.globalAlpha = alpha * (dark ? 0.30 : 0.26);
      g.drawImage(sharePaper, 0, 0, SHARE_W, SHARE_H, 0, 0, 250 * k, 170 * k);
      g.restore();
      g.globalAlpha = alpha;
    }

    var body = g.createLinearGradient(150 * k, 135 * k, 220 * k, 50 * k);
    body.addColorStop(0, tok(dark ? "--bg-elev2" : "--bg-elev3"));
    body.addColorStop(1, tok(dark ? "--bg-elev3" : "--bg"));
    sharePoly(g, PLANE_PATH.body, k);
    g.fillStyle = body;
    g.fill();

    g.strokeStyle = line(0.34);
    g.lineWidth = Math.max(0.7, 0.9 * k);
    g.beginPath(); g.moveTo(18 * k, 118 * k); g.lineTo(146 * k, 132 * k); g.stroke();

    g.strokeStyle = line(0.20);
    g.setLineDash([3 * k, 4 * k]);
    g.beginPath();
    g.moveTo(18 * k, 118 * k); g.lineTo(110 * k, 96 * k); g.lineTo(146 * k, 132 * k);
    g.stroke();
    g.beginPath(); g.moveTo(206 * k, 20 * k); g.lineTo(120 * k, 92 * k); g.stroke();
    g.setLineDash([]);

    g.strokeStyle = line(0.42);
    g.lineWidth = Math.max(0.9, 1.2 * k);
    sharePoly(g, PLANE_PATH.wing, k); g.stroke();
    sharePoly(g, PLANE_PATH.body, k); g.stroke();

    g.restore();
  }

  function shareRender() {
    var g = shareCtx;
    if (!g) return;
    g.clearRect(0, 0, shareGeo.w, shareGeo.h);
    if (shareState === "card") shareDrawCard(g);
    else if (shareState === "folding") {
      /* 第四段（展开）：纸叠 alpha 1→0，同时飞机 alpha 0→1、scale 0.86→1。
         两者共存在同一帧里，才有「纸叠展开成飞机」的中间帧（spec §3.2 / §7.3）。 */
      var u = Math.max(0, Math.min(1, ST.unfold));
      if (u < 1) {
        g.save();
        g.globalAlpha = 1 - u;
        shareDrawFold(g);
        g.restore();
      }
      if (u > 0) {
        shareDrawPlane(g, shareGeo.w / 2, shareGeo.h / 2 - 20, 0.86 + 0.14 * u, 0, u, false);
      }
    } else {
      /* plane / flying / done：飞机完全不透明（展开段已经把 alpha 拉到 1） */
      shareDrawPlane(g, shareGeo.w / 2 + ST.flyX, shareGeo.h / 2 - 20 + ST.fly,
        1 + ST.plane * 0.02, ST.rot, 1, ST.fly === 0);
    }
  }

  /* ---------------- 状态机 ---------------- */
  function shareSetTip(s) { var el = $("shareTip"); if (el) el.textContent = s; }
  function shareSetMain(s, off) {
    var b = $("shareSave");
    if (!b) return;
    b.textContent = s;
    if (off) b.setAttribute("disabled", "disabled");
    else b.removeAttribute("disabled");
  }

  function mountShareStage() {
    if (shareMounted) return;
    var cv = $("shareCanvas");
    if (!cv) return;
    shareCv = cv;
    try { shareCtx = cv.getContext("2d"); } catch (e) { shareCtx = null; }
    cv.addEventListener("pointerdown", shareDown);
    cv.addEventListener("pointermove", shareMove);
    cv.addEventListener("pointerup", shareUp);
    cv.addEventListener("pointercancel", shareUp);
    window.addEventListener("resize", function () {
      if (!shareMounted) return;
      shareSetupCanvas();
      shareRender();
    });
    shareMounted = true;
  }

  function shareHitTest(x, y) {
    var d = shareGeo;
    if (shareState === "card") {
      return x >= d.cardX && x <= d.cardX + d.cardW && y >= d.cardY && y <= d.cardY + d.cardH;
    }
    var halfW = 125 * 0.80, halfH = 85 * 0.80;
    var cx = d.w / 2, cy = d.h / 2 - 20;
    return x >= cx - halfW && x <= cx + halfW && y >= cy - halfH && y <= cy + halfH;
  }

  function foldCard() {
    if (shareState !== "card") return;
    shareState = "folding";
    shareClearTimers();
    shareCancelAnim();
    ST.crease = 0; ST.foldH = 0; ST.foldV = 0; ST.unfold = 0; ST.plane = 0; ST.fly = 0; ST.flyX = 0; ST.rot = 0;
    shareSetTip("沿中线压一道折痕");
    shareSetMain("折成纸飞机", true);
    /* 四段各落在 160–320ms：折痕 180 / 第一折 260 / 第二折 240 / 展开 300，总约 1.26s */
    shareAnim(180, function (p) { ST.crease = p; }, function () {
      shareSetTip("下半张翻上去");
      shareAnim(260, function (p) { ST.foldH = shareEase(p); }, function () {
        shareAfter(function () {
          shareSetTip("再对折一次");
          shareAnim(240, function (p) { ST.foldV = shareEase(p); }, function () {
            shareAfter(function () {
              /* 第四段：纸叠淡出 + 飞机从中心展开（300ms）；动画结束才进 plane */
              shareAnim(300, function (p) { ST.unfold = shareEase(p); }, function () {
                shareState = "plane";
                shareSetTip("折好了 · 上滑放飞");
                shareSetMain("上滑放飞");
                shareAnim(300, function (p) { ST.plane = shareEase(p); });
              });
            }, 160);
          });
        }, 120);
      });
    });
  }

  function shareSaveImage() {
    var data = "";
    try { data = shareCard ? shareCard.toDataURL("image/png") : ""; } catch (e) { data = ""; }
    if (!data) { toast("存不进去，长按图片保存吧"); return; }
    var r = nativeCall("saveImage", data);
    if (r === "ok") { toast("已存到相册"); audio.chime(); }
    else { toast("存不进去，长按图片保存吧"); }
  }

  function flyPlane() {
    if (shareState !== "plane") return;
    shareState = "flying";
    shareSetTip("飞走了");
    shareClearTimers();
    ST.plane = 1;
    ST.fly = 0; ST.flyX = 0; ST.rot = 0;
    shareAnim(620, function (p) {
      var e = p * p;
      ST.fly = -shareGeo.h * 1.2 * e;
      ST.flyX = 54 * p;
      ST.rot = 0.02 * p;
    }, function () {
      shareState = "done";
      shareSetTip("已存进相册");
      shareSetMain("再来一次");
      shareRender();
      shareSaveImage();
    });
  }

  /* 关闭弹层/切 tab：清定时器与动画，静默回到 card（不碰 toast、不重复存） */
  function shareAbort() {
    if (!shareMounted) return;
    shareClearTimers();
    shareCancelAnim();
    shareDrag = null;
    shareState = "card";
    ST.crease = 0; ST.foldH = 0; ST.foldV = 0; ST.unfold = 0; ST.plane = 0; ST.fly = 0; ST.flyX = 0; ST.rot = 0;
    shareSetTip("点一下，折成纸飞机");
    shareSetMain("折成纸飞机");
  }

  function resetShare() {
    shareAbort();
    shareSetMain("折成纸飞机");
    shareSetupCanvas();
    shareRender();
  }

  function sharePt(e) {
    var r = { left: 0, top: 0, width: shareGeo.w || 1, height: shareGeo.h || 1 };
    try { r = shareCv.getBoundingClientRect() || r; } catch (err) {}
    var w = r.width || shareGeo.w || 1, h = r.height || shareGeo.h || 1;
    return {
      x: ((e.clientX || 0) - (r.left || 0)) / w * shareGeo.w,
      y: ((e.clientY || 0) - (r.top || 0)) / h * shareGeo.h
    };
  }

  function shareDown(e) {
    if (!shareMounted) return;
    var p0 = sharePt(e);
    if (shareState === "card") {
      /* 只在卡片热区内开始点击，拖动/滑屏不误触折叠 */
      if (!shareHitTest(p0.x, p0.y)) return;
      shareDrag = { id: e.pointerId, y0: p0.y, dy: 0 };
      return;
    }
    if (shareState === "plane") {
      var p = sharePt(e);
      if (!shareHitTest(p.x, p.y)) return;
      try { shareCv.setPointerCapture(e.pointerId); } catch (err) {}
      shareDrag = { id: e.pointerId, y0: p.y, dy: 0, plane: true };
    }
  }

  function shareMove(e) {
    if (!shareDrag || shareDrag.id !== e.pointerId) return;
    if (shareState !== "plane") return;
    var dy = Math.min(0, sharePt(e).y - shareDrag.y0);
    shareDrag.dy = dy;
    ST.fly = Math.max(-40, dy * 0.45);
    ST.rot = dy * 0.0012;
    shareRender();
  }

  function shareUp(e) {
    if (!shareDrag || shareDrag.id !== e.pointerId) return;
    var drag = shareDrag;
    shareDrag = null;
    try { if (shareCv && shareCv.releasePointerCapture) shareCv.releasePointerCapture(e.pointerId); } catch (err) {}
    if (shareState === "card") { foldCard(); return; }
    if (shareState === "plane") {
      ST.fly = 0;
      ST.rot = 0;
      if ((drag.dy || 0) < -46) flyPlane();
      else shareRender();
    }
  }

  $("rowShare").addEventListener("click", function () {
    haptic(8); audio.key();
    try {
      mountShareStage();
      shareCard = renderShareSheet();
      sharePaper = sharePaperTexture(resolveScheme() === "dark");
      var now = new Date();
      $("shareSub").textContent = now.getFullYear() + " 年 " + (now.getMonth() + 1) +
        " 月账单 · 点一下折成纸飞机";
      openSheet("sheetShare");
      resetShare();
    } catch (e) {
      toast("生成失败：" + e.message);
    }
  });
  $("shareSave").addEventListener("click", function () {
    haptic(6);
    if (shareState === "card") { foldCard(); return; }
    if (shareState === "plane") { flyPlane(); return; }
    if (shareState === "done") { resetShare(); return; }
  });
  $("shareClose").addEventListener("click", dismiss);
  $("rowShortcut").addEventListener("click", function () {
    toast("长按桌面图标，选「记一笔」");
    haptic(6);
  });

  /* ---------------- agent 对话页（spec-s2 §1 / §2 / §10 / §11 / §13 / §14 / §15）
     S2 阶段跑在 WebView 里，S3 整页换原生 View：这里只求正确、不求好看。
     桥面（MainActivity.Bridge）：agentSend / agentCancel / agentConfirmResult / agentSettings /
     agentSettingsSave / agentTabOpen / agentConsent / agentBookDeleteCard；原生回推四个
     __agentDelta / __agentDone / __agentConfirm / __agentDegraded。
     确认卡接受后返回的 mirror 必须写回 localStorage["lilcount.v1"]（W2 接缝提醒）。 */
  var AG = {
    runId: null, busy: false, card: null, cardShown: false, cards: [], providers: [], active: "chat",
    configured: false, keyInvalid: false, timeoutMs: 60, ctxWindow: 128000,
    vector: false, lan: false, proactive: true, model: "", entered: false, sawText: false
  };

  function agSet(html) { $("agFeed").innerHTML = html; }
  function agFeedPush(html) {
    var box = $("agFeed");
    var empty = box.querySelector(".empty");
    if (empty) box.innerHTML = "";   /* 第一条消息到了：撤空态 */
    var el = document.createElement("div");
    el.innerHTML = html;
    while (el.firstChild) box.appendChild(el.firstChild);
    agScroll();
    return box.lastElementChild;
  }
  function agScroll() {
    try { window.scrollTo(0, document.body.scrollHeight); } catch (e) {}
  }
  function agEmpty() {
    agSet('<div class="empty"><div class="glyph">' + I.search + '</div>' +
      '<div class="empty-t">还没有对话</div><div>问账本、问书里怎么说都行</div></div>');
  }
  function agMsgHtml(role, text) {
    var me = role === "user";
    return '<div class="ag-msg' + (me ? ' me' : '') + '"><div class="ag-role">' +
      (me ? "你" : "它") + '</div><div class="ag-text">' + esc(text) + '</div></div>';
  }

  /* 仪表细条（spec §5.3）：模型与用户看同一份数字，不显示金额 / 成本 */
  function agGauge(u) {
    if (!u) return;
    /* 与 spec §5.3 例子一致：12.4k / 128k（整千不带小数） */
    function k(n) {
      if (n < 1000) return String(n);
      var v = n / 1000;
      return (v === Math.round(v) ? String(Math.round(v)) : v.toFixed(1)) + "k";
    }
    var left = "ctx " + k(u.ctx || 0) + "/" + k(AG.ctxWindow);
    var right = "in " + k(u.in || 0) + " out " + k(u.out || 0);
    if (u.ms) right += " · " + (u.ms / 1000).toFixed(1) + "s";
    if (u.tools && u.tools.length) right += " · tools " + u.tools.length;
    $("agGaugeL").textContent = left;
    $("agGaugeR").textContent = right;
  }

  /* 输入区状态（spec §15「未配 key：输入框禁用，一行引导」） */
  function agPaint() {
    var input = $("agInput"), send = $("agSend"), stop = $("agStop");
    if (!input) return;
    var ok = AG.configured && !AG.busy;
    input.disabled = !AG.configured;
    send.disabled = !ok;
    stop.hidden = !AG.busy;
    send.hidden = AG.busy;
    var hint = $("agHint");
    if (!AG.configured) hint.textContent = "先在设置里填模型 key";
    else if (AG.busy) hint.textContent = "正在回答";
    else hint.textContent = AG.keyInvalid ? "key 失效了" : "";
    var note = $("agNote");
    if (AG.keyInvalid) { note.textContent = "模型 key 失效，去设置里换一个"; note.className = "ag-note warn"; }
    else { note.textContent = ""; note.className = "ag-note"; }
  }

  /* 进入 tab：跑一次记忆衰减、补推内存里的卡、首次弹外发告知（spec §8.3 / §10 / §14.3） */
  function agEnter() {
    $("agBar").hidden = false;
    nativeCall("agentTabOpen");
    agLoadSettings();
    if (!AG.entered) {
      AG.entered = true;
      agRestore();   /* 重载后从 agent_msg 恢复对话（spec §15） */
      var raw = nativeCall("agentSettings");
      var consent = false;
      try { consent = !!(raw && JSON.parse(String(raw)).consent); } catch (e) {}
      if (!consent) openSheet("sheetConsent");
    }
    agPaint();
  }

  /* 网页重载后从会话表回填消息（只读，不重发请求） */
  function agRestore() {
    var raw = nativeCall("agentHistory", "40");
    var list = null;
    try { list = JSON.parse(String(raw)).messages; } catch (e) { list = null; }
    if (!Array.isArray(list) || !list.length) { agEmpty(); return; }
    var h = "";
    list.forEach(function (m) {
      if (!m || !m.content) return;
      if (m.role !== "user" && m.role !== "assistant") return;
      h += agMsgHtml(m.role, m.content);
    });
    if (!h) { agEmpty(); return; }
    agSet(h);
  }

  function agLeave() { $("agBar").hidden = true; }

  function agLoadSettings() {
    var raw = nativeCall("agentSettings");
    if (raw == null || String(raw).indexOf("ERROR") === 0) return;
    var o = null;
    try { o = JSON.parse(String(raw)); } catch (e) { return; }
    if (!o) return;
    AG.providers = Array.isArray(o.providers) ? o.providers : [];
    AG.active = o.active || "chat";
    AG.configured = !!o.configured;
    AG.keyInvalid = !!o.keyInvalid;
    AG.timeoutMs = o.timeoutMs || 60;
    AG.ctxWindow = o.ctxWindow || 128000;
    AG.vector = !!o.vector;
    AG.lan = !!o.allowLan;
    AG.proactive = o.proactive !== false;
    AG.model = o.model || "";
    agPaintSettings();
    agPaint();   /* 设置改完立即刷输入区状态（否则要先离开再进 tab 才生效） */
  }

  /* 设置弹层：key 只显示后 4 位，不回填明文（spec §14.1） */
  function agPaintSettings() {
    var box = $("agWhoList");
    if (!box) return;
    var h = "";
    AG.providers.forEach(function (p) {
      var on = p.id === AG.active;
      h += '<div class="ag-who"><div class="txt"><div class="t1">' + esc(agProtoName(p.id)) + '</div>' +
        '<div class="t2">' + esc(p.baseUrl || "") + (p.hasKey ? " · sk-****" + esc(p.tail) : " · 未填 key") + '</div></div>' +
        '<button type="button" class="pick" data-proto="' + esc(p.id) + '">' + (on ? "当前" : "用这个") + '</button></div>';
    });
    box.innerHTML = h;
    $("agModel").value = AG.model;
    $("agKey").value = "";
    $("agKey").placeholder = AG.providers.length ? "留空 = 不改" : "sk-…";
    $("agTimeout").value = String(Math.round(AG.timeoutMs / 1000));
    $("agWindow").value = String(AG.ctxWindow);
    $("agSwVector").classList.toggle("on", AG.vector);
    $("agSwLan").classList.toggle("on", AG.lan);
    $("agSwProactive").classList.toggle("on", AG.proactive);
    $("agKeyState").textContent = AG.keyInvalid ? "上次发送被判 key 失效" : "";
    $("agKeyState").className = AG.keyInvalid ? "ag-note warn" : "ag-note";
  }
  function agProtoName(id) {
    if (id === "responses") return "OpenAI Responses";
    if (id === "anthropic") return "Anthropic Messages";
    return "OpenAI Chat Completions";
  }

  function agSettingsSave() {
    var secs = parseInt($("agTimeout").value, 10);
    if (!isFinite(secs) || secs <= 0) secs = 60;
    secs = Math.min(300, Math.max(10, secs));
    var win = parseInt($("agWindow").value, 10);
    if (!isFinite(win) || win <= 0) win = 128000;
    var payload = {
      provider: AG.active, model: $("agModel").value || "",
      timeoutMs: secs * 1000, ctxWindow: win,
      vector: AG.vector, allowLan: AG.lan, proactive: AG.proactive
    };
    var k = $("agKey").value || "";
    if (k) payload.key = k;
    var raw = nativeCall("agentSettingsSave", JSON.stringify(payload));
    if (raw == null || String(raw).indexOf("ERROR") === 0) { toast("设置没保存上"); return; }
    try {
      var o = JSON.parse(String(raw));
      /* 设置也动了 pref 表：镜像按返回的原文对齐（与账本卡同一口径） */
      if (o && o.mirror) agMirror(o.mirror);
    } catch (e) {}
    AG.keyInvalid = false;
    agLoadSettings();
    haptic(6); toast("已保存");
  }

  /* 镜像写回（S1 §3.3 / W2 接缝）：数据库是真值，lilcount.v1 只是镜像 */
  function agMirror(mirror) {
    if (typeof mirror !== "string" || !mirror) return;
    try {
      localStorage.setItem(KEY, mirror);
      var p = JSON.parse(mirror);
      S.ledger = Array.isArray(p.ledger) ? p.ledger : S.ledger;
      S.portfolio = Array.isArray(p.portfolio) ? p.portfolio : S.portfolio;
      S.prefs = Object.assign({ sound: true, haptic: true }, p.prefs || {});
      dataDirty = false;
    } catch (e) {}
  }
  window.__agentMirror = function (m) { agMirror(m); renderLedger(); renderStats(); paintSwitches(); };

  /* 确认卡（spec §10）：一次一卡；无超时；进程死亡即丢 */
  function agShowCard(card) {
    if (!card || !card.cardId) return;
    AG.cards.push(card);
    agNextCard();
  }
  /* 一次一卡（spec §10）：别的弹层开着就先收掉它，再在同一层历史记录上弹卡 */
  function agNextCard() {
    if (AG.cardShown) return;
    if (!AG.card) {
      AG.card = AG.cards.shift();
      if (!AG.card) return;
      agRenderCard(AG.card);
    }
    if (sheetOpen && !$("sheetCard").classList.contains("on")) {
      closeSheets();
      sheetOpen = false;
    }
    openSheet("sheetCard");
    AG.cardShown = true;
  }
  function agRenderCard(c) {
    $("cardTitle").textContent = c.title || "确认一下";
    var sub = [];
    if (c.reason) sub.push(c.reason);
    if (c.source) sub.push(c.source);
    $("cardSub").textContent = sub.join(" · ");
    $("cardDiff").textContent = c.diff || "";
    var box = $("cardBtns");
    box.innerHTML = "";
    (c.buttons || []).forEach(function (b) {
      var el = document.createElement("button");
      el.type = "button";
      el.className = "btn " + (b.style === "primary" ? "btn-primary" : "btn-secondary");
      el.textContent = b.label || b.id;
      el.addEventListener("click", function () { agResolve(c.cardId, b.id); });
      box.appendChild(el);
    });
  }
  function agResolve(cardId, button) {
    var card = AG.card;
    AG.card = null;
    AG.cardShown = false;
    /* 本地卡（人工删除等）：不走原生，只在本页结算 */
    if (card && card.local) {
      dismiss();
      if (button === "accept" && typeof card.local === "function") card.local();
      setTimeout(agNextCard, 260);
      return;
    }
    var raw = null;
    try {
      var host = window.Native;
      if (host && typeof host.agentConfirmResult === "function") {
        raw = host.agentConfirmResult(cardId, button);
      }
    } catch (e) { raw = null; }
    dismiss();
    if (raw == null) { toast("处理失败，再试一次"); setTimeout(agNextCard, 260); return; }
    var s = String(raw);
    if (s.indexOf("ERROR") === 0) { toast("处理失败，再试一次"); setTimeout(agNextCard, 260); return; }
    var o = null;
    try { o = JSON.parse(s); } catch (e) { o = null; }
    if (o && o.mirror) agMirror(o.mirror);
    if (button === "cancel") toast("已取消");
    else if (o && o.kind === "ledger") { toast("已记下"); renderLedger(); renderStats(); pushWidget(); }
    else if (o && o.kind === "memory") toast(button === "keep" ? "先放着" : "记住了");
    else if (o && o.kind === "proposal") toast("方案已更新");
    else if (o && o.kind === "book_delete") agBookDeleteDone(o);
    setTimeout(agNextCard, 260);
  }
  function agBookDeleteDone(o) {
    if (!o || !o.book) return;
    if (nativeCall("deleteBook", o.book) === "ok") { toast("已删除"); renderShelf(); }
    else toast("删不掉，再试一次");
  }

  /* 人工删除也要一张卡（spec §10「删除类无例外」/ split §8 S2-2「只加确认、不改视觉」） */
  function agConfirmLocal(title, diff, acceptLabel, onAccept) {
    agShowCard({
      cardId: "local-" + Date.now(), kind: "local", title: title, diff: diff,
      buttons: [{ id: "cancel", label: "取消", style: "secondary" },
        { id: "accept", label: acceptLabel, style: "primary" }], local: onAccept
    });
  }

  /* ---------------- 原生 → JS 的四个回推 ---------------- */
  window.__agentDelta = function (json) {
    var o = null;
    try { o = JSON.parse(String(json)); } catch (e) { return; }
    if (!o || (AG.runId && o.runId && o.runId !== AG.runId)) return;
    if (o.kind === "text") {
      if (!o.text) return;
      var last = $("agFeed").lastElementChild;
      if (!last || !last.classList.contains("ag-live")) {
        last = agFeedPush('<div class="ag-msg ag-live"><div class="ag-role">它</div><div class="ag-text"></div></div>');
        AG.sawText = true;
      }
      if (!last) return;
      var t = last.querySelector(".ag-text");
      if (t) t.textContent += o.text;
      agScroll();
    } else if (o.kind === "tool") {
      agFeedPush('<div class="ag-msg"><div class="ag-role">工具</div><div class="ag-tool">' +
        esc((o.tool || "run") + " · " + (o.text || "")) + '</div></div>');
    } else if (o.kind === "usage" && o.note) {
      agFeedPush('<p class="ag-note">' + esc(o.note) + '</p>');
    }
  };

  window.__agentDone = function (json) {
    var o = null;
    try { o = JSON.parse(String(json)); } catch (e) { return; }
    if (!o) return;
    AG.busy = false;
    if (AG.runId && o.runId && o.runId !== AG.runId) { agPaint(); return; }
    AG.runId = null;
    var live = $("agFeed").querySelector(".ag-live");
    if (live) live.classList.remove("ag-live");
    /* 降级 / 超时不是模型轮，没有真实用量：不刷仪表（spec §5.3 只针对每一轮回答） */
    if (o.stop !== "degraded" && o.stop !== "timeout") agGauge(o.usage);
    if (o.error && o.stop !== "degraded" && o.stop !== "timeout") {
      agFeedPush('<p class="ag-note' + (o.stop === "error" ? ' warn' : '') + '">' + esc(o.error) + '</p>');
    }
    if (o.stop === "timeout") agFeedPush('<p class="ag-note">这次没等到回答</p>');
    if (o.stop === "cancelled") agFeedPush('<p class="ag-note">已停止</p>');
    if (o.stop === "truncated") agFeedPush('<p class="ag-note">回答被截断了</p>');
    if (o.stop === "limit") agFeedPush('<p class="ag-note">这一轮工具调用太多了，停在这里</p>');
    if (o.pending > 0) agFeedPush('<p class="ag-note">有 ' + o.pending + ' 张确认卡等你点</p>');
    agPaint();
  };

  /* 降级（spec §11）：只出检索片段，不生成任何新句子 */
  window.__agentDegraded = function (json) {
    var o = null;
    try { o = JSON.parse(String(json)); } catch (e) { return; }
    if (!o) return;
    var list = Array.isArray(o.snippets) ? o.snippets : [];
    var h = '<div class="ag-msg"><div class="ag-role">离线片段</div>';
    if (!list.length) h += '<div class="ag-text">没有找到相关的本地记录</div>';
    list.forEach(function (s) {
      h += '<div class="ag-snip"><div class="ag-src">' + esc(s.src || "") + '</div><p>' +
        esc(s.text || "") + '</p></div>';
    });
    h += '</div>';
    agFeedPush(h);
    if (o.reason === "timeout") agFeedPush('<p class="ag-note">这次没等到回答，只列本地已有的</p>');
    else agFeedPush('<p class="ag-note">连不上模型，只列本地已有的</p>');
  };

  window.__agentConfirm = function (json) {
    var o = null;
    try { o = JSON.parse(String(json)); } catch (e) { return; }
    agShowCard(o);
  };

  /* ---------------- agent 交互绑定 ---------------- */
  function agSendText() {
    var input = $("agInput");
    var text = (input.value || "").trim();
    if (!text || AG.busy) return;
    if (text.length > 8000) text = text.substring(0, 8000);
    var raw = nativeCall("agentSend", text);
    if (raw == null) { toast("发不出去，重启 App 再试"); return; }
    var s = String(raw);
    if (s.indexOf("ERROR") === 0) {
      if (s.indexOf("E_BUSY") >= 0) toast("上一轮还没结束");
      else toast("先在设置里配好模型");
      return;
    }
    var o = null;
    try { o = JSON.parse(s); } catch (e) { o = null; }
    if (!o || !o.runId) { toast("发不出去，再试一次"); return; }
    AG.runId = o.runId;
    AG.busy = true;
    AG.sawText = false;
    var live = $("agFeed").querySelector(".ag-live");
    if (live) live.classList.remove("ag-live");
    agFeedPush(agMsgHtml("user", text));
    input.value = "";
    agPaint();
  }

  function bindAgent() {
    var send = $("agSend");
    if (!send) return;
    send.addEventListener("click", function () { haptic(6); agSendText(); });
    $("agInput").addEventListener("keydown", function (e) {
      if (e.key === "Enter") { e.preventDefault(); agSendText(); }
    });
    $("agStop").addEventListener("click", function () {
      if (AG.runId) nativeCall("agentCancel", AG.runId);
      haptic(6);
    });
    $("agSettingsBtn").addEventListener("click", function () {
      haptic(6); agLoadSettings(); openSheet("sheetAgent");
    });
    $("agClearBtn").addEventListener("click", function () {
      agEmpty(); $("agGaugeL").textContent = "还没有这一轮的用量"; $("agGaugeR").textContent = "";
    });
    $("agWhoList").addEventListener("click", function (e) {
      var b = e.target && e.target.closest ? e.target.closest("[data-proto]") : null;
      if (!b) return;
      AG.active = b.dataset.proto;
      agPaintSettings();
      haptic(6);
    });
    $("agRowVector").addEventListener("click", function () {
      AG.vector = !AG.vector; agPaintSettings(); haptic(6);
    });
    $("agRowLan").addEventListener("click", function () {
      AG.lan = !AG.lan; agPaintSettings(); haptic(6);
    });
    $("agRowProactive").addEventListener("click", function () {
      AG.proactive = !AG.proactive; agPaintSettings(); haptic(6);
    });
    $("agSetSave").addEventListener("click", agSettingsSave);
    $("agSetClose").addEventListener("click", dismiss);
    $("agConsentOk").addEventListener("click", function () {
      nativeCall("agentConsent");
      dismiss();
      haptic(6);
    });
    $("agConsentSet").addEventListener("click", function () {
      nativeCall("agentConsent");
      closeSheets();
      setTimeout(function () { agLoadSettings(); openSheet("sheetAgent"); }, 220);
    });
  }

  /* ---------------- 与原生壳通信 ---------------- */
  /* 原生调用失败不静默：每条记 {method, message}，最多留最近 20 条，控制台也打一行（spec §2.1 / §3.2.5） */
  window.__nativeErrors = [];

  /* 按实参个数分派。WebView 的 @JavascriptInterface 反射是按实参个数精确匹配的：
     零参方法（appVersion / appVersionCode / downloadState / cancelDownload /
     installApk / openInstallPermission / finishApp）多传一个 undefined 就会抛
     Method not found，被 catch 吞掉后统统返回 null。
     约定：零参方法只写 nativeCall("x")，带参方法写 nativeCall("x", arg)。
     判定依据是 arguments.length >= 2，不是 arg === undefined。 */
  function nativeCall(method, arg) {
    try {
      var host = window.Native;
      var fn = host && host[method];
      if (typeof fn !== "function") return null;
      if (arguments.length >= 2) return fn.apply(host, [arg]);
      return fn.apply(host, []);
    } catch (e) {
      var msg = String((e && e.message) || e);
      if (window.__nativeErrors.length >= 20) window.__nativeErrors.shift();
      window.__nativeErrors.push({ method: method, message: msg });
      try { console.error("[nativeCall] " + method + " 失败：" + msg); } catch (e2) {}
      return null;   /* 返回 null 保留 UI 降级（无桥/失败时界面照常可用） */
    }
  }
  function pushWidget() {
    var now = new Date();
    var today = 0, month = 0;
    var tk = dayKey(now.getTime());
    S.ledger.forEach(function (r) {
      if (isSave(r)) return;
      if (dayKey(r.ts) === tk) today += r.amount;
      if (inMonth(r.ts, now)) month += r.amount;
    });
    nativeCall("updateWidget", JSON.stringify({ today: money(today), month: money(month), save: money(0) }));
  }
  /* 跨天自检：回到前台或停留在页面上时，若已跨天就自动跳到今天 */
  var lastDayCheck = dayKey(Date.now());
  function checkDayRollover() {
    var k = dayKey(Date.now());
    if (k === lastDayCheck) return;
    lastDayCheck = k;
    if (!followToday) return;
    if (catchUpToToday()) {
      paintLedgerMode();
      renderWeek();
      renderLedgerBody();
      pushWidget();
    }
  }
  document.addEventListener("visibilitychange", function () {
    if (!document.hidden) checkDayRollover();
  });
  window.addEventListener("focus", checkDayRollover);
  window.__resume = function () {
    checkDayRollover();
    /* 从系统设置/安装器回来：只同步下载状态，不查更新（spec §3.1） */
    syncUpdateState();
  };
  setInterval(checkDayRollover, 60000);

  function resetView() {
    if (R.open) rdClose();
    currentTab = "ledger";
    wheelCancelDrag();
    paintTabState("ledger");
    resetTrendScrub();
    agLeave();   /* 快捷方式冷启动：对话输入栏不应留在屏幕上 */
    wheelSetIndex(0, false);   /* 快捷方式冷启动：无跳变动画 */
    try { window.scrollTo(0, 0); } catch (e) {}
  }
  window.__openLedger = function () {
    try {
      resetView();
      setTimeout(function () { openLedger(null); applyKind("expense", "food"); }, 120);
    } catch (e) {}
  };
  window.__back = function () {
    try {
      if (sheetOpen) { dismiss(); return; }
      if (R.open) { rdClose(); return; }   /* 先关阅读页，再谈「非账本回账本」（reader-view §1） */
      if (currentTab !== "ledger") { switchTab("ledger"); return; }
      /* finishApp 是零参原生方法：壳在的时候由壳退出 App（返回 undefined）。
         返回 null 只表示没有壳或调用失败，这时才退回浏览器 history.back()。 */
      if (nativeCall("finishApp") === null) { try { history.back(); } catch (e) {} }
    } catch (e) {}
  };
  window.__nativeReady = true;

  /* ---------------- 阅读器：书架 + 全屏阅读页（design/reader-view/spec.md，C 块） ----------------
     桥面按 split/20261214-reader.md §2.1 冻结：listBooks / pickBook 零参走 nativeCall；
     readChapter 4 参直调 window.Native.readChapter（nativeCall 只转发一个实参，PROJECT.md §10）。
     正文 text 是原生已净化的 HTML，整块 innerHTML，不再 esc()；只有书名/作者/章名/字数过 esc()。 */
  var RD_KEY = "lilcount.reader";      /* 新键：进度只写这里，不动 lilcount.v1 */
  var RD_SEG = 12000;                  /* 源字符/块，远低于 B 的 limit 上限 200,000 */
  var RD_TYPES = [16, 18, 20, 22];     /* 字号档位，默认 18 */
  var R = { book: null, ch: 0, off: 0, chars: 0, blocks: [], busy: false, open: false, fs: 1, pad: null };
  var rdBooks = [];                    /* 上次 renderShelf 的结果：行点击按 id 取 BookDoc */
  var rdRaf = 0, rdSaveTimer = 0;

  /* 进度读写：{v:1, type:字号档, pos:{"<书 id>":{ch,off,at}}}。
     每次「读一次 JSON → 改一个字段 → 写回」，不做整棵对象重建；读失败按 {} 处理（spec §3.8）。 */
  function rdStore(mut) {
    var v = { v: 1, type: 1, pos: {} }, raw = null;
    try { raw = localStorage.getItem(RD_KEY); } catch (e) {}
    if (raw) {
      try {
        var p = JSON.parse(raw);
        if (p && typeof p === "object") {
          /* 缺 type / 非数字 → 1（18px）；是数字 → 按 rdTypeIndex 夹取（S3 #14） */
          v = { v: 1, type: typeof p.type === "number" ? rdTypeIndex(p.type) : 1, pos: p.pos || {} };
        }
      } catch (e) {}
    }
    if (!mut) return v;          /* 只读：不落盘（切到书架不写无意义的空结构） */
    mut(v);
    try { localStorage.setItem(RD_KEY, JSON.stringify(v)); } catch (e) {}
    return v;
  }
  function rdTypeIndex(n) { n = n | 0; return n >= 0 && n < RD_TYPES.length ? n : 1; }
  function rdThousands(n) {
    return String(Number(n) || 0).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  }
  /* 页脚进度唯一公式：(ch + min(1, off/chars)) / chapters.length（spec §3.3） */
  function rdPctOf() {
    var n = R.book ? R.book.chapters.length : 0;
    if (!n) return 0;
    var f = R.chars > 0 ? Math.min(1, Math.max(0, R.off / R.chars)) : 0;
    return Math.max(0, Math.min(100, Math.round(((R.ch + f) / n) * 100)));
  }
  function rdPaint() {
    var n = R.book ? R.book.chapters.length : 0, pct = rdPctOf();
    $("rdPct").style.width = pct + "%";
    $("rdPos").textContent = "第 " + (R.ch + 1) + " / " + n + " 章 · " + pct + "%";
  }
  function rdPctZero() {
    $("rdPct").style.width = "0%";
    $("rdPos").textContent = "第 " + (R.ch + 1) + " / " + (R.book ? R.book.chapters.length : 0) + " 章 · 0%";
  }

  /* ---------------- 书架 ---------------- */
  function renderShelf() {
    var box = $("shelfList"), cnt = $("shelfCount"), hint = $("shelfHint");
    var raw = nativeCall("listBooks"), list = null;
    if (raw) { try { list = JSON.parse(raw); } catch (e) { list = null; } }
    rdBooks = [];
    if (!Array.isArray(list)) {
      /* 桥没起来 / 返回空串 / 解析失败：一行提示，不弹 toast（spec §3.1 / §6） */
      box.innerHTML = '<ul class="list"><li class="row-empty">书架读不出来，退出重进试试</li></ul>';
      cnt.textContent = "";
      hint.hidden = true;
      return;
    }
    var pos = rdStore().pos || {}, rows = [];
    list.forEach(function (b, i) {
      if (!b || !b.id || !b.title || !b.chapters || !b.chapters.length) return;
      var p = pos[b.id] || null;
      rows.push({ b: b, p: p, at: p && p.at ? p.at : -1, i: i });
    });
    /* 最近阅读倒序；没有进度的保持原生顺序排在后面（spec §3.1 / §7.3） */
    rows.sort(function (x, y) { return x.at === y.at ? x.i - y.i : y.at - x.at; });
    rows.forEach(function (it) { rdBooks.push(it.b); });
    cnt.textContent = rows.length ? rows.length + " 本" : "";
    hint.hidden = rows.length === 0;
    if (!rows.length) {
      box.innerHTML = '<div class="empty"><div class="glyph">' + I.book + '</div>' +
        '<div class="empty-t">书架还是空的</div>' +
        '<div>选一个 TXT 或 EPUB，只留在这台手机上</div></div>';
      return;
    }
    var h = '<ul class="list">';
    rows.forEach(function (it) {
      var b = it.b, p = it.p, n = b.chapters.length, ch = 0, pct = 0;
      if (p) {
        ch = Math.min(Math.max(0, p.ch | 0), n - 1);
        var cc = b.chapters[ch].chars || 0;
        pct = Math.round(((ch + (cc > 0 ? Math.min(1, Math.max(0, (p.off | 0) / cc)) : 0)) / n) * 100);
        pct = Math.max(0, Math.min(100, pct));
      }
      var ch0 = String(b.title).charAt(0);
      h += '<li class="row shelf-row" data-id="' + esc(b.id) + '" role="button" tabindex="0">' +
        '<div class="shelf-cover" data-ch="' + esc(ch0) + '">' +
        (b.cover ? '<img src="https://appassets.local/book/' + esc(b.id) + '/cover?w=240" alt="">' : esc(ch0)) +
        '</div><div class="txt"><div class="t1">' + esc(b.title) + '</div>' +
        '<div class="t2">' + esc(b.author || "未知作者") + " · " + (p ? pct + "%" : "未读") + '</div></div>' +
        '<span class="shelf-when">' + (p && p.at ? esc(dayLabel(p.at)) : "") + '</span></li>';
    });
    box.innerHTML = h + '</ul>';
  }

  /* 选文件：只有 pickBook 回 "__ASYNC__" 才进进行中态（spec §3.2） */
  function rdAddText(s) {
    var b = $("shelfAdd");
    if (!b) return;
    for (var i = 0; i < b.childNodes.length; i++) {
      var n = b.childNodes[i];
      if (n.nodeType === 3 && /\S/.test(n.nodeValue)) { n.nodeValue = s; return; }
    }
  }
  function rdImportDone() {
    var b = $("shelfAdd");
    if (b) b.disabled = false;
    rdAddText("选文件");
  }
  /* 导入回推：成功/失败/取消同一入口，成功才进书架，因此不存在「半本书」（spec §3.2） */
  window.__bookImported = function (json) {
    var res = null;
    try { res = JSON.parse(String(json)); } catch (e) { res = null; }
    rdImportDone();
    if (!res) return;
    if (res.ok && res.doc) { toast("已加入书架"); renderShelf(); return; }
    if (res.error === "cancelled") return;          /* 取消：静默 */
    if (res.message) toast(res.message);         /* 文案由原生给，C 不映射 error */
  };
  function rdBookById(id) {
    for (var i = 0; i < rdBooks.length; i++) if (rdBooks[i].id === id) return rdBooks[i];
    return null;
  }
  function rdRowOf(el) {
    while (el && el !== document) {
      if (el.classList && el.classList.contains("shelf-row")) return el;
      el = el.parentNode;
    }
    return null;
  }
  function rdOpenRow(row) {
    if (!row) return;
    var b = rdBookById(row.dataset.id);
    if (!b) return;
    haptic(6);
    rdOpen(b);
  }

  /* ---------------- 阅读页 ---------------- */
  function rdRead(ch, at) {
    var b = R.book, c = b && b.chapters[ch];
    if (!c) return null;
    try {
      var host = window.Native;
      if (!host || typeof host.readChapter !== "function") return null;
      var raw = host.readChapter(b.id, c.href, at, RD_SEG);
      if (raw == null || raw === "") return null;
      var res = JSON.parse(raw);
      if (!res || typeof res.text !== "string" || typeof res.chars !== "number") return null;
      return res;
    } catch (e) { return null; }
  }
  function rdSeg(res, at) {
    var el = document.createElement("div");
    el.className = "rd-seg";
    el.dataset.start = String(typeof res.start === "number" ? res.start : at);
    el.dataset.chars = String(res.chars);
    el.innerHTML = res.text;    /* 原生已净化：整块插入，二次转义会把 <p> 变文本（spec §8.3） */
    return el;
  }
  function rdNote() {
    $("rdBody").innerHTML = '<div class="rd-note">这一章是空的</div>';
    rdPctZero();
  }
  function rdFail() {
    $("rdBody").innerHTML = '<button class="rd-retry" type="button">这一章读不出来，点这里重试</button>';
    rdPctZero();
  }
  function rdTitle() {
    var c = R.book && R.book.chapters[R.ch];
    var t = c && c.title ? String(c.title) : "";
    $("rdTitle").textContent = t || ("第 " + (R.ch + 1) + " 章");
  }
  /* 空章判定：无文本、无 HTML、无图片才算空。纯图片章节 chars 恒为 0，不能当空章（S3 #4） */
  function rdEmpty(res) {
    return !res || (!(res.chars > 0) && !res.text && !(res.images && res.images.length));
  }
  /* `offsetTop` 相对 `#rdBody` 的 padding 边，`scrollTop` 相对内容顶：采样端（rdOff 的 y）与落位端（rdSeek）
     必须用同一个 pad，否则几像素漂移。只读一次并缓存在 R.pad 上，不每帧读样式。 */
  function rdPad() {
    if (R.pad == null) {
      try { R.pad = parseFloat(window.getComputedStyle($("rdBody")).paddingTop) || 0; }
      catch (e) { R.pad = 0; }
    }
    return R.pad;
  }
  /* 落位：块顶 + 块内比例。#8：.rd-body 已 position:relative，offsetTop 与 scrollTop 同源；
     再减掉容器上内边距，让「本章起点」落在 scrollTop=0（C §7.16）而不是 16px 内边距处。 */
  function rdSeek() {
    var b = R.blocks[0];
    if (!b) return;
    var body = $("rdBody");
    var k = b.chars > 0 ? Math.min(1, Math.max(0, (R.off - b.start) / b.chars)) : 0;
    body.scrollTop = Math.max(0, Math.round(b.el.offsetTop - rdPad() + (b.el.offsetHeight || 0) * k));
  }
  /* 打开 / 切章：只取一块，不循环回溯（spec §3.4 / §7.7） */
  function rdLoad(off) {
    var body = $("rdBody");
    R.off = Math.max(0, off | 0);
    R.blocks = [];
    body.innerHTML = "";
    body.scrollTop = 0;
    rdTitle();
    var at = R.chars > 0 ? Math.floor(R.off / RD_SEG) * RD_SEG : 0;
    R.busy = true;
    var res = rdRead(R.ch, at);
    R.busy = false;
    if (!res) { rdFail(); return; }
    /* 空响应只有「本章起点」算空章；补块遇到空只停，不把正文换成空态（spec §3.4） */
    if (rdEmpty(res)) { rdNote(); return; }
    var el = rdSeg(res, at);
    body.appendChild(el);
    R.blocks.push({ start: Number(el.dataset.start), chars: res.chars, el: el });
    rdSeek();
    rdPaint();
  }
  function rdEnd() {
    var b = R.blocks[R.blocks.length - 1];
    return b ? b.start + b.chars : 0;
  }
  /* 按源字符数截断 HTML，口径与 B 的 walk() / step() 一致（split §2.1）：
     `<...>` 不计数，`&…;`（; 在 10 字符内、中间只有 # 与字母数字）算 1，代理对算 1，其余算 1。
     返回 {at, chars}；at 永远在标签外（不切在标签中间）。 */
  function rdCutAt(html, keep) {
    var i = 0, n = 0, len = html.length;
    while (i < len && n < keep) {
      var c = html.charAt(i);
      if (c === "<") {
        var gt = html.indexOf(">", i);
        if (gt < 0) break;
        i = gt + 1;
        continue;                           /* 标签不计数 */
      }
      if (c === "&") {
        var semi = html.indexOf(";", i + 1);
        if (semi > i + 1 && semi - i <= 10 && /^[#0-9A-Za-z]+$/.test(html.slice(i + 1, semi))) i = semi + 1;
        else i += 1;
      } else {
        var hi = html.charCodeAt(i), lo = i + 1 < len ? html.charCodeAt(i + 1) : 0;
        i += (hi >= 0xD800 && hi <= 0xDBFF && lo >= 0xDC00 && lo <= 0xDFFF) ? 2 : 1;
      }
      n += 1;
    }
    return { at: i, chars: n };
  }
  /* 双向补块：块与块紧邻；前插后按高度差补偿 scrollTop（spec §3.4 / §8b） */
  function rdMore(down) {
    var body = $("rdBody");
    if (!R.blocks.length) return;
    var keep = body.scrollTop, before = body.scrollHeight;
    var at = down ? rdEnd() : Math.max(0, R.blocks[0].start - RD_SEG);
    if (down && at >= R.chars) return;
    R.busy = true;
    var res = rdRead(R.ch, at);
    R.busy = false;
    if (!res || rdEmpty(res)) return;
    var src = typeof res.start === "number" ? res.start : at, chars = res.chars, text = res.text;
    if (down) {
      /* B 的 srcAt() 取「最后一个 src <= offset」的边界；真回退了（src < at）就与上一块尾部重叠，
         追加下去就是重复文字，直接停（与向上补同一类接缝问题，S3 #2） */
      if (src < at) return;
      if (!(chars > 0)) return;        /* 没前进的块（纯图页）：补下去会同段重复追加，直接停 */
    } else {
      /* B 只保证 start <= at（切点必须落在块级边界上），所以这块尾部可能与首块重叠：
         按源字符裁到首块起点再插，块与块才能紧邻（S3 #2）。 */
      var room = R.blocks[0].start - src;
      if (room <= 0) return;                       /* 整块落在首块区间内：丢弃 */
      if (src + chars > R.blocks[0].start) {
        var cut = rdCutAt(text, room);
        chars = cut.chars;
        text = text.slice(0, cut.at);
        if (!(chars > 0) || !text) return;         /* 裁完什么也不剩：丢弃 */
      }
    }
    var el = rdSeg({ start: src, chars: chars, text: text }, at);
    var item = { start: src, chars: chars, el: el };
    if (down) {
      body.appendChild(el);
      R.blocks.push(item);
      body.scrollTop = keep;
    } else {
      body.insertBefore(el, body.firstChild);
      R.blocks.unshift(item);
      body.scrollTop = keep + (body.scrollHeight - before);
    }
    rdTrim();
  }
  /* 内存上限：块数 > 6 丢离视口最远的一块；丢顶块时按高度差补偿 scrollTop（spec §3.4 / §8c） */
  function rdTrim() {
    var body = $("rdBody");
    while (R.blocks.length > 6) {
      var f = R.blocks[0], l = R.blocks[R.blocks.length - 1];
      var topDist = body.scrollTop - (f.el.offsetTop + (f.el.offsetHeight || 0));
      var botDist = l.el.offsetTop - (body.scrollTop + body.clientHeight);
      if (topDist > botDist) {
        var before = body.scrollHeight;
        body.removeChild(f.el);
        R.blocks.shift();
        body.scrollTop = Math.max(0, body.scrollTop - (before - body.scrollHeight));
      } else {
        body.removeChild(l.el);
        R.blocks.pop();
      }
    }
  }
  /* 采样：不查 DOM，在 R.blocks 里二分找包含 scrollTop+pad 的块（spec §3.8） */
  function rdOff() {
    var body = $("rdBody"), bs = R.blocks;
    if (!bs.length) return R.off;
    var y = body.scrollTop + rdPad(), lo = 0, hi = bs.length - 1;
    while (lo < hi) {
      var mid = (lo + hi + 1) >> 1;
      if (bs[mid].el.offsetTop <= y) lo = mid; else hi = mid - 1;
    }
    var b = bs[lo], h = b.el.offsetHeight || 0;
    var k = h > 0 ? Math.min(1, Math.max(0, (y - b.el.offsetTop) / h)) : 0;
    return Math.min(b.start + b.chars, b.start + Math.round(k * b.chars));
  }
  function rdSave() {
    if (!R.book) return;
    var id = R.book.id, ch = R.ch, off = R.off;
    rdStore(function (v) { v.pos[id] = { ch: ch, off: off, at: Date.now() }; });
  }
  function rdSample() {
    clearTimeout(rdSaveTimer);
    if (!R.open || !R.book) return;
    if (R.blocks.length) { R.off = rdOff(); rdPaint(); }
    rdSave();
  }
  /* scroll 回调只做常数判断；测量与写 DOM 全收在一次 rAF 里（spec §3.4 / §3.9） */
  function rdTick() {
    rdRaf = 0;
    if (!R.open) return;
    var body = $("rdBody");
    if (!R.busy) {
      if (body.scrollTop < 600 && R.blocks.length && R.blocks[0].start > 0) rdMore(false);
      else if (rdEnd() < R.chars && body.scrollHeight - body.scrollTop - body.clientHeight < 1200) rdMore(true);
    }
    R.off = rdOff();
    $("rdPct").style.width = rdPctOf() + "%";    /* 滚动中每帧只改宽度，不重排文字 */
    clearTimeout(rdSaveTimer);
    rdSaveTimer = setTimeout(rdSample, 600);      /* 停 600ms 才写文字 + 存进度 */
  }
  function rdScroll() {
    if (!R.open || rdRaf) return;
    rdRaf = (window.requestAnimationFrame || function (f) { return setTimeout(f, 16); })(rdTick);
  }
  function rdApplyType(quiet) {
    var px = RD_TYPES[rdTypeIndex(R.fs)];
    $("reader").style.setProperty("--rd-fs", px + "px");
    if (!quiet) toast("字号 " + px);
    rdStore(function (v) { v.type = rdTypeIndex(R.fs); });
  }
  function rdOpen(book) {
    var st = rdStore(), p = st.pos[book.id] || null, n = book.chapters.length;
    var ch = 0, off = 0;
    if (p) { ch = Math.min(Math.max(0, p.ch | 0), n - 1); off = Math.max(0, p.off | 0); }
    R.book = book;
    R.ch = ch;
    R.chars = book.chapters[ch].chars || 0;
    R.blocks = [];
    R.busy = false;
    R.open = true;
    R.fs = rdTypeIndex(st.type);
    R.off = Math.min(off, R.chars);
    $("rdBody").innerHTML = "";
    $("rdBody").scrollTop = 0;
    $("reader").classList.add("on");
    $("reader").setAttribute("aria-hidden", "false");
    rdApplyType(true);
    rdLoad(R.off);
  }
  function rdClose() {
    if (!R.open) return;
    var toc = $("sheetToc");
    if (sheetOpen && toc && toc.classList.contains("on")) dismiss();   /* S3 #12：先收目录弹层，不留 backdrop */
    rdSample();                                   /* 退出前落一次进度（spec §3.8） */
    R.open = false;
    R.book = null;
    R.blocks = [];
    R.chars = 0;
    R.off = 0;
    R.busy = false;
    clearTimeout(rdSaveTimer);
    $("reader").classList.remove("on");
    $("reader").setAttribute("aria-hidden", "true");
    $("rdBody").innerHTML = "";                   /* 释放当前章：正文不进常驻内存（§3.9 / §7.22） */
  }
  function rdGoto(ch) {
    if (!R.book) return;
    var n = R.book.chapters.length;
    ch = Math.max(0, Math.min(n - 1, ch | 0));
    if (R.blocks.length) { R.off = rdOff(); rdSave(); }   /* 先存当前位置 */
    R.ch = ch;
    R.chars = R.book.chapters[ch].chars || 0;
    R.blocks = [];
    dismiss();
    rdLoad(0);
    rdSave();
  }
  function rdRenderToc() {
    if (!R.book) return;
    var h = '<ul class="list">';
    R.book.chapters.forEach(function (c, i) {
      h += '<li class="row toc-item' + (i === R.ch ? " on" : "") + '" data-ch="' + i + '">' +
        '<div class="txt"><div class="t1">' + esc(c.title || ("第 " + (i + 1) + " 章")) + '</div>' +
        '<div class="t2">' + rdThousands(c.chars) + ' 字' + (i === R.ch ? " · 当前" : "") + '</div></div></li>';
    });
    $("tocList").innerHTML = h + '</ul>';      /* 一次拼完，不逐条 createElement（spec §2.4 / §3.7） */
    $("tocSub").textContent = "共 " + R.book.chapters.length + " 章";
  }
  function rdBodyErr(e) {
    var t = e.target;
    if (!t || t.tagName !== "IMG") return;
    t.setAttribute("alt", "图片加载失败");
    t.style.minHeight = "44px";
    t.style.border = "1px solid var(--sep)";    /* 图框保留，无新增 class / 色值（spec §6） */
  }

  /* 绑定 */
  $("shelfAddIcon").innerHTML = I.book;
  $("rdBack").innerHTML = I.left;
  $("rdToc").innerHTML = I.toc;
  $("rdType").innerHTML = I.type;
  if ($("shelfEmptyIcon")) $("shelfEmptyIcon").innerHTML = I.book;
  $("shelfAdd").addEventListener("click", function () {
    if (this.disabled) return;
    haptic(6);
    if (nativeCall("pickBook") !== "__ASYNC__") { toast("选文件没打开，再试一次"); return; }
    this.disabled = true;
    rdAddText("正在导入…");
  });
  $("shelfList").addEventListener("click", function (e) { rdOpenRow(rdRowOf(e.target)); });
  $("shelfList").addEventListener("keydown", function (e) {
    if (e.key !== "Enter" && e.key !== " ") return;
    var row = rdRowOf(e.target);
    if (!row) return;
    e.preventDefault();
    rdOpenRow(row);
  });
  /* 封面加载失败：捕获型 error，替换整个 .shelf-cover 内容为首字（spec §2.1） */
  $("shelfList").addEventListener("error", function (e) {
    var t = e.target;
    if (!t || t.tagName !== "IMG") return;
    var cover = t.parentNode;
    if (!cover || !cover.classList || !cover.classList.contains("shelf-cover")) return;
    cover.textContent = cover.dataset.ch || "";
  }, true);
  $("rdBack").addEventListener("click", rdClose);
  $("rdToc").addEventListener("click", function () { haptic(6); rdRenderToc(); openSheet("sheetToc"); });
  $("rdType").addEventListener("click", function () { haptic(6); R.fs = (rdTypeIndex(R.fs) + 1) % RD_TYPES.length; rdApplyType(); });
  $("rdBody").addEventListener("scroll", rdScroll);
  $("rdBody").addEventListener("error", rdBodyErr, true);
  $("rdBody").addEventListener("click", function (e) {
    var t = e.target;
    if (!t || !t.closest || !t.closest(".rd-retry")) return;
    rdLoad(R.off);                              /* 重试当前段：同一参数再发一次（spec §6） */
  });
  $("tocList").addEventListener("click", function (e) {
    var li = e.target && e.target.closest ? e.target.closest(".toc-item") : null;
    if (!li) return;
    haptic(6);
    rdGoto(Number(li.dataset.ch));
  });
  $("tocClose").addEventListener("click", dismiss);
  document.addEventListener("visibilitychange", function () { if (document.hidden) rdSample(); });
  window.addEventListener("pagehide", function () { if (R.open) rdSample(); });

  /* ---------------- 基金估值查询 ---------------- */
  var fundCur = null;      /* 当前展示的基金 */
  var fundLog = [];        /* 查询记录：{code, name, at}，最近的在最前 */
  var fundBusy = false;

  function yi(v) {
    var n = parseFloat(v);
    if (!isFinite(n) || n <= 0) return "--";
    return (n / 1e8).toFixed(2) + " 亿";
  }
  function pctS(v, digits) {
    var n = parseFloat(v);
    if (!isFinite(n)) return "--";
    return (n * 100).toFixed(digits === undefined ? 2 : digits) + "%";
  }
  function tsDate(ms) {
    var d = new Date(Number(ms) || 0);
    if (!d.getTime()) return "--";
    return (d.getMonth() + 1) + "月" + d.getDate() + "日";
  }

  /* 东财基金详情：名称、类型、跟踪指数、规模（最近一期季报） */
  function fetchFundDetail(code) {
    var url = "https://fundmobapi.eastmoney.com/FundMNewApi/FundMNDetailInformation?FCODE=" +
      encodeURIComponent(code) + "&deviceid=Wap&plat=Wap&product=EFund&version=2.0.0";
    var raw = nativeCall("httpGet", url);
    if (!raw || String(raw).indexOf("__ERR__") === 0) return null;
    try {
      var d = JSON.parse(raw);
      var x = d && d.Datas;
      if (!x || !x.FCODE) return null;
      return x;
    } catch (e) { return null; }
  }

  /* 指数代码 -> 估值接口要的市场前缀；国证 980xxx 在蛋卷查不到，会返回空 */
  function indexCandidates(idx) {
    var c = String(idx || "").trim();
    if (!/^\d{6}$/.test(c)) return [];
    var list = [];
    if (c.indexOf("399") === 0) list.push("SZ" + c);
    else if (c.indexOf("000") === 0) list.push("SH" + c);
    else if (c.indexOf("98") === 0) list.push("SZ" + c, "SH" + c, "CN" + c);
    else if (/^(93|95|92)/.test(c)) list.push("SH" + c);
    list.push(c);
    return list;
  }

  /* 指数估值：PE、PB、盈利收益率、PE 分位 */
  function fetchIndexEva(idx) {
    var cands = indexCandidates(idx), hit = null, netErr = false;
    for (var i = 0; i < cands.length; i++) {
      var raw = nativeCall("httpGet", "https://danjuanfunds.com/djapi/index_eva/detail/" + cands[i]);
      if (!raw || String(raw).indexOf("__ERR__") === 0) { netErr = true; continue; }
      try {
        var j = JSON.parse(raw);
        if (j && j.data && j.data.pe) { hit = j.data; break; }
      } catch (e) { netErr = true; }
    }
    return { data: hit, netErr: netErr && !hit };
  }

  function evaWord(t) {
    if (t === "low") return { text: "低估", color: "var(--green)" };
    if (t === "high") return { text: "高估", color: "var(--pink)" };
    return { text: "适中", color: "var(--label2)" };
  }

  /* ---- 跟踪误差：用基金累计净值与指数收盘自算（近 60 个交易日，年化） ---- */
  function fetchNavHistory(code, pages) {
    var rows = [];
    for (var p = 1; p <= pages; p++) {
      var url = "https://api.fund.eastmoney.com/f10/lsjz?fundCode=" + encodeURIComponent(code) +
        "&pageIndex=" + p + "&pageSize=20";
      var raw = nativeCall("httpGet", url);
      if (!raw || String(raw).indexOf("__ERR__") === 0) break;
      try {
        var d = JSON.parse(raw);
        var list = (d && d.Data && d.Data.LSJZList) || [];
        if (!list.length) break;
        list.forEach(function (x) {
          /* 用官方日增长率（JZZZL），累计净值遇分红/拆分会有口径偏差 */
          var g = parseFloat(x.JZZZL) / 100;
          if (x.FSRQ && isFinite(g)) rows.push({ d: x.FSRQ, v: g });
        });
      } catch (e) { break; }
    }
    rows.sort(function (a, b) { return a.d < b.d ? -1 : a.d > b.d ? 1 : 0; });
    return rows;
  }

  function klineSecids(idx) {
    var c = String(idx || "").trim();
    if (!/^\d{6}$/.test(c)) return [];
    if (c.indexOf("399") === 0 || c.indexOf("98") === 0) return ["0." + c, "1." + c];
    if (c.indexOf("000") === 0) return ["1." + c, "0." + c];
    return ["1." + c, "0." + c];
  }

  function fetchIndexCloses(idx) {
    var secids = klineSecids(idx);
    for (var i = 0; i < secids.length; i++) {
      var url = "https://push2his.eastmoney.com/api/qt/stock/kline/get?secid=" + secids[i] +
        "&fields1=f1,f2&fields2=f51,f53&klt=101&fqt=0&beg=0&end=20500101&lmt=140";
      var raw = nativeCall("httpGet", url);
      if (!raw || String(raw).indexOf("__ERR__") === 0) continue;
      try {
        var j = JSON.parse(raw);
        var kl = (j && j.data && j.data.klines) || [];
        if (!kl.length) continue;
        var map = {};
        kl.forEach(function (line) {
          var p = line.split(",");
          var c = parseFloat(p[1]);
          if (p[0] && isFinite(c) && c > 0) map[p[0]] = c;
        });
        return map;
      } catch (e) {}
    }
    return null;
  }

  /* 返回 { te: 年化跟踪误差(小数), dev: 日均绝对偏离(小数), days: 样本天数 } */
  function calcTrackingError(code, idx) {
    var navs = fetchNavHistory(code, 4);
    if (navs.length < 8) return null;
    var closes = fetchIndexCloses(idx);
    if (!closes) return null;
    var diffs = [];
    var keys = Object.keys(closes).sort();
    for (var i = 0; i < navs.length; i++) {
      var row = navs[i];
      var pos = keys.indexOf(row.d);
      if (pos <= 0) continue;
      diffs.push(row.v - (closes[keys[pos]] / closes[keys[pos - 1]] - 1));
    }
    if (diffs.length < 5) return null;
    diffs = diffs.slice(-60);
    var mean = 0;
    diffs.forEach(function (x) { mean += x; });
    mean /= diffs.length;
    var vsum = 0;
    diffs.forEach(function (x) { vsum += (x - mean) * (x - mean); });
    var sd = Math.sqrt(vsum / diffs.length);
    var absMean = 0;
    diffs.forEach(function (x) { absMean += Math.abs(x); });
    absMean /= diffs.length;
    return { te: sd * Math.sqrt(252), dev: absMean, days: diffs.length };
  }

  function logTime(ts) {
    var d = new Date(ts), now = new Date();
    var hm = pad(d.getHours()) + ":" + pad(d.getMinutes());
    if (sameDay(d, now)) return "今天 " + hm;
    var y = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
    if (sameDay(d, y)) return "昨天 " + hm;
    return (d.getMonth() + 1) + "月" + d.getDate() + "日 " + hm;
  }

  /* 查询记录：查过哪只基金、什么时候查的，点一下重新查 */
  function paintLog() {
    var wrap = $("fundLogWrap"), list = $("fundLog");
    if (!wrap || !list) return;
    if (fundLog.length === 0) { wrap.style.display = "none"; return; }
    wrap.style.display = "block";
    list.innerHTML = "";
    fundLog.forEach(function (it) {
      var li = document.createElement("li");
      li.className = "row";
      li.innerHTML = '<div class="txt"><div class="t1">' + esc(it.name || it.code) + '</div>' +
        '<div class="t2">' + esc(it.code) + ' · ' + logTime(it.at) + '</div></div>' +
        '<span class="chev">›</span>';
      li.addEventListener("click", function () {
        $("fundInput").value = it.code;
        doFundSearch();
      });
      list.appendChild(li);
    });
  }

  function pushLog(code, name) {
    var at = Date.now();
    fundLog = [{ code: code, name: name || code, at: at }]
      .concat(fundLog.filter(function (x) { return x.code !== code; }))
      .slice(0, 20);
    saveFundLog();
    paintLog();
  }

  function saveFundLog() {
    try { localStorage.setItem("lilcount.fundLog", JSON.stringify(fundLog)); } catch (e) {}
  }

  function loadFundLog() {
    try {
      var raw = localStorage.getItem("lilcount.fundLog") || localStorage.getItem("strangeluv.fundLog");
      if (raw) {
        var arr = JSON.parse(raw);
        if (Array.isArray(arr)) {
          fundLog = arr.filter(function (x) { return x && x.code; }).map(function (x) {
            return { code: String(x.code), name: x.name || String(x.code), at: Number(x.at) || 0 };
          });
          return;
        }
      }
      /* 兼容旧版只存代码的小标签 */
      var oldRaw = localStorage.getItem("lilcount.fundRecent") || localStorage.getItem("strangeluv.fundRecent");
      if (oldRaw) {
        var codes = JSON.parse(oldRaw);
        if (Array.isArray(codes)) {
          fundLog = codes.map(function (c, i) { return { code: String(c), name: String(c), at: Date.now() - i * 1000 }; });
        }
      }
    } catch (e) { fundLog = []; }
  }

  function renderFundResult() {
    var f = fundCur;
    if (!f || !f.detail) { $("fundResult").innerHTML = ""; return; }
    var d = f.detail, eva = f.eva;
    var idx = d.INDEXCODE && d.INDEXCODE !== "--" ? d.INDEXCODE : "";
    var e = eva && eva.data ? eva.data : null;
    var vt = e ? evaWord(e.eva_type) : null;
    var yieldRate = e ? (parseFloat(e.yeild) || (e.pe ? 1 / e.pe : 0)) : 0;

    var rows = "";
    rows += '<li class="row"><div class="txt"><div class="t1">当前规模</div>' +
      '<div class="t2" style="color:var(--label3);font-size:12px">' +
      (d.FEGMRQ ? '截至 ' + esc(d.FEGMRQ) + ' · ' : '') + '按季披露，不是实时</div></div>' +
      '<div class="amt num">' + yi(d.ENDNAV) + '</div></li>';
    rows += '<li class="row"><div class="txt"><div class="t1">基金类型</div>' +
      '<div class="t2" style="color:var(--label3);font-size:12px">' + esc(d.FTYPE || "--") + '</div></div>' +
      (d.RISKLEVEL ? '<div class="amt">R' + esc(d.RISKLEVEL) + '</div>' : '') + '</li>';
    if (d.INDEXNAME && d.INDEXNAME !== "--") {
      rows += '<li class="row"><div class="txt"><div class="t1">跟踪指数</div>' +
        '<div class="t2" style="color:var(--label3);font-size:12px">' + (idx ? esc(idx) : '') + '</div></div>' +
        '<div class="amt" style="font-size:14px;max-width:56%;text-align:right;line-height:1.3">' +
        esc(d.INDEXNAME) + '</div></li>';
    }
    if (fundCur.te) {
      var te = fundCur.te;
      rows += '<li class="row"><div class="txt"><div class="t1">跟踪误差</div>' +
        '<div class="t2" style="color:var(--label3);font-size:12px">近 ' + te.days +
        ' 个交易日 · 日均偏离 ' + (te.dev * 100).toFixed(3) + '%</div></div>' +
        '<div class="amt num" style="color:' + (te.te <= 0.02 ? "var(--green)" : "var(--pink)") + '">' +
        (te.te * 100).toFixed(2) + '%</div></li>';
    } else if (idx) {
      rows += '<li class="row"><div class="txt"><div class="t1">跟踪误差</div>' +
        '<div class="t2">取不到净值与指数历史，暂时算不出</div></div></li>';
    }
    if (e) {
      rows += '<li class="row"><div class="txt"><div class="t1">PE 分位</div>' +
        '<div class="t2" style="color:var(--label3);font-size:12px">历史上 ' +
        pctS(e.pe_percentile, 0) + ' 的时间比现在便宜</div></div>' +
        '<div class="amt num">' + pctS(e.pe_percentile, 1) + '</div></li>';
      rows += '<li class="row"><div class="txt"><div class="t1">ROE</div>' +
        '<div class="t2" style="color:var(--label3);font-size:12px">指数成分股净资产收益率</div></div>' +
        '<div class="amt num">' + pctS(e.roe) + '</div></li>';
    }

    var head = '<div class="card hero">' +
      '<div class="k">' + esc(d.FTYPE || "基金") + ' · ' + esc(d.FCODE) + '</div>' +
      '<div class="big" style="font-size:25px;line-height:1.25;letter-spacing:-.02em">' +
        esc(d.SHORTNAME || d.FCODE) + '</div>' +
      '<div class="delta">' + esc(d.JJGS || "") + (d.ESTABDATE ? " · 成立 " + esc(d.ESTABDATE) : "") + '</div>' +
      '<div class="hero-strip">' +
        '<div class="hs"><span class="hs-k">PE</span><span class="hs-v num">' +
          (e ? (parseFloat(e.pe) || 0).toFixed(2) : "--") + '</span></div>' +
        '<div class="hs"><span class="hs-k">PB</span><span class="hs-v num">' +
          (e ? (parseFloat(e.pb) || 0).toFixed(2) : "--") + '</span></div>' +
        '<div class="hs"><span class="hs-k">盈利收益率</span><span class="hs-v num">' +
          (e ? pctS(yieldRate) : "--") + '</span></div>' +
      '</div>' +
      '<div class="net-hint">' + (idx
        ? (e ? "跟踪指数的估值 · " + evaWord(e.eva_type).text + " · 数据 " + tsDate(e.ts)
             : "跟踪 " + esc(d.INDEXNAME || idx) + " · 该指数暂无估值数据")
        : "主动型基金没有跟踪指数，PE / PB / 盈利收益率不适用") + '</div>' +
      '</div>' +
      '<div class="card"><ul class="list">' + rows +
      '<li class="row"><div class="txt"><div class="t1">查询时间</div>' +
        '<div class="t2" style="color:var(--label3);font-size:12px">每次搜索都会重新拉取</div></div>' +
        '<div class="amt num">' + timeLabel(f.at) + '</div></li></ul></div>';

    $("fundResult").innerHTML = head;
  }

  function renderFundPage() {
    paintLog();
    if (fundCur) renderFundResult();
    else $("fundResult").innerHTML =
      '<ul class="list"><li class="empty"><div class="glyph">' + I.search +
      '</div>输入 6 位基金代码，查它的 PE、PB、规模和盈利收益率</li></ul>';
  }

  function doFundSearch() {
    var code = ($("fundInput").value || "").replace(/\D/g, "").slice(0, 6);
    if (!code) { toast("输入 6 位基金代码"); audio.thud(); return; }
    if (fundBusy) return;
    fundBusy = true;
    $("fundResult").innerHTML = '<ul class="list"><li class="empty">正在查询 ' + esc(code) + '…</li></ul>';
    haptic(8); audio.key();

    setTimeout(function () {
      var detail = fetchFundDetail(code);
      if (!detail) {
        fundBusy = false;
        $("fundResult").innerHTML = '<ul class="list"><li class="empty"><div class="glyph">' + I.search +
          '</div>没查到 ' + esc(code) + '，检查一下代码，或网络是否可用</li></ul>';
        audio.thud();
        return;
      }
      var idx = detail.INDEXCODE && detail.INDEXCODE !== "--" ? detail.INDEXCODE : "";
      var eva = idx ? fetchIndexEva(idx) : null;
      var te = idx ? calcTrackingError(code, idx) : null;
      fundCur = { detail: detail, eva: eva, te: te, at: Date.now() };
      fundBusy = false;
      pushLog(code, detail.SHORTNAME || code);
      renderFundResult();
      audio.coin();
      haptic(10);
    }, 30);
  }

  $("fundGo").addEventListener("click", doFundSearch);
  $("fundInput").addEventListener("keydown", function (e) {
    if (e.key === "Enter") { this.blur(); doFundSearch(); }
  });
  $("fundInput").addEventListener("input", function () {
    this.value = this.value.replace(/\D/g, "").slice(0, 6);
  });
  loadFundLog();

  /* ---------------- 更新 ----------------
     只在冷启动查一次（进程活着期间不查：不加 setInterval、不在 onResume/__resume 里查）；
     下载、SHA-256 校验、安装全在原生，网页只发指令、画进度（spec §3）。 */
  /* 发布侧：update.json 放 Gitee 仓库根（spec §8.4）；换源时只改这一处 */
  var UPDATE_JSON_URL = "https://gitee.com/checkGitee/lil-count/raw/master/update.json";
  var UPDATE_IGNORE_KEY = "lilcount.updateIgnored";

  var upd = {
    state: "idle",   /* idle | available | downloading | verifying | ready | need_permission | failed */
    info: null,      /* 解析后的 update.json */
    ignored: null,   /* lilcount.updateIgnored 的内容 */
    manual: false,   /* 本次是手动检查（手动检查即使命中忽略也要弹） */
    done: 0,
    total: 0,
    err: "",
    installTried: false,
    pendingCode: 0,  /* 待安装包自身版本（spec §3.4.1）：来自原生持久化记录 */
    pendingName: "",
    installError: "",/* installApk __ERR__ 的提示（评审第 5 条），不静默 */
    checked: false,  /* 进程内已查过一次：冷启动只查一次（spec §3.1） */
    checking: false  /* 异步检查进行中（防重入，也是「只查一次」的一部分） */
  };

  var HEX64_RE = /^[0-9a-f]{64}$/;

  function updateIgnoredRecord() {
    try {
      var raw = localStorage.getItem(UPDATE_IGNORE_KEY);
      var o = raw ? JSON.parse(raw) : null;
      return o && typeof o.code === "number" ? o : null;
    } catch (e) { return null; }
  }
  window.__updateIgnored = function (raw) { try { if (raw) localStorage.setItem(UPDATE_IGNORE_KEY, String(raw)); else localStorage.removeItem(UPDATE_IGNORE_KEY); upd.ignored = updateIgnoredRecord(); } catch (e) {} };

  function fmtSize(n) {
    var v = Number(n) || 0;
    if (v >= 1048576) return (v / 1048576).toFixed(1) + " MB";
    return Math.round(v / 1024) + " KB";
  }

  /* update.json → 内部结构；任何字段不对就当失败（spec §3.2） */
  function parseUpdateJson(raw) {
    if (raw == null || String(raw).indexOf("__ERR__") === 0) return null;
    var o;
    try { o = JSON.parse(String(raw)); } catch (e) { return null; }
    if (!o || typeof o !== "object") return null;
    var code = o.versionCode;
    if (typeof code !== "number" || !isFinite(code) || code <= 0 || Math.floor(code) !== code) return null;
    if (typeof o.versionName !== "string" || !o.versionName) return null;
    var ossUrl = o.oss && typeof o.oss.url === "string" ? o.oss.url : "";
    var githubUrl = o.github && typeof o.github.url === "string" ? o.github.url : "";
    if (!ossUrl && !githubUrl) return null;
    /* sha256 必须是 64 位十六进制，缺失一律按失败处理（spec §3.5 / 评审第 2 条） */
    if (typeof o.sha256 !== "string" || !HEX64_RE.test(o.sha256.toLowerCase())) return null;
    var notes = [];
    if (Array.isArray(o.notes)) {
      o.notes.forEach(function (x) { if (typeof x === "string" && x) notes.push(x); });
    }
    return {
      versionCode: code,
      versionName: o.versionName,
      date: typeof o.date === "string" ? o.date : "",
      size: Number(o.size) > 0 ? Number(o.size) : 0,
      notes: notes,
      sha256: o.sha256.toLowerCase(),
      ossUrl: ossUrl,
      githubUrl: githubUrl
    };
  }

  function localVersionName() {
    var v = nativeCall("appVersion");
    return v == null ? "" : String(v);
  }

  function localVersionCode() {
    var c = parseInt(nativeCall("appVersionCode"), 10);
    return isFinite(c) && c > 0 ? c : 0;
  }

  /* 「我的」底部版本行 + 「检查更新」行副标题。
     有已下载待安装包时以包自身版本为准（spec §3.4.1，不拿远端冒充）。 */
  function paintVersionHints() {
    var v = localVersionName();
    var vh = $("versionHint");
    if (vh) vh.textContent = "LilCount" + (v ? " " + v : "") + " · 记账";
    var uh = $("updateHint");
    if (!uh) return;
    if (upd.pendingCode > 0 && upd.pendingName) uh.textContent = "待安装 " + upd.pendingName;
    else uh.textContent = "当前" + (v ? " " + v : "");
  }

  /* 次按钮文案。pending-only（无远端信息）时次按钮已隐藏，这里只在有 info 时被调用 */
  function updSecondaryLabel() {
    if (!upd.info) return "";
    if (upd.manual && upd.ignored && upd.info && upd.ignored.code === upd.info.versionCode) return "恢复提醒";
    return "本版本不再提醒";
  }

  function updErrText() {
    if (upd.state === "need_permission") return "需要允许安装应用";
    if (upd.state !== "failed") {
      /* installApk 返回 __ERR__ 时的提示（评审第 5 条）：贴在错误行，不静默 */
      return upd.installError ? "无法打开安装器（" + upd.installError + "）" : "";
    }
    if (upd.err === "sha") return "安装包校验失败，请重试";
    if (upd.err === "nospace") return "手机空间不足，清理后再试";
    if (upd.err === "nohash") return "安装包校验失败，请重试";
    return "下载失败，请换一个来源重试";
  }

  function updSourceUrl(preferGithub) {
    if (!upd.info) return "";
    if (preferGithub) return upd.info.githubUrl || upd.info.ossUrl;
    return upd.info.ossUrl || upd.info.githubUrl;
  }

  /* 来源按 URL 认，不写死厂商名；换了源只需要改 update.json 与 UPDATE_JSON_URL */
  function updSourceLabel(url) {
    if (/gitee\.com/i.test(url)) return "从 Gitee 下载（国内直连）";
    if (/github/i.test(url)) return "从 GitHub 下载（可能无法连接）";
    if (/oss|aliyuncs/i.test(url)) return "从阿里云 OSS 下载（国内直连）";
    return "换个来源重试";
  }

  /* 依据 upd.state 刷新弹层（结构固定，只换文案 / 显隐）。
     有待安装包时标题 / 主按钮以包版本为准（spec §7.21）；无 info 时也渲染 pending。 */
  function renderUpdate() {
    if (!$("sheetUpdate")) return;
    var info = upd.info;
    /* 待安装包与远端版本不同（或无远端信息）时才走 pending 渲染；
       同版（正常下载→ready）保持 §3.6 的「发现新版本 + 安装」 */
    var hasPending = upd.state === "ready" && upd.pendingCode > 0 && upd.pendingName &&
      (!info || info.versionCode !== upd.pendingCode);
    var hasUpdate = !!info;
    if (!hasUpdate && !hasPending) return;

    if (hasPending) {
      var remoteName = hasUpdate ? info.versionName : "";
      $("updTitle").textContent = remoteName && remoteName !== upd.pendingName
        ? "已下载 " + upd.pendingName + " · 可更新到 " + remoteName
        : "已下载 " + upd.pendingName + " · 可安装";
      var pendSize = upd.total > 0 ? upd.total : (info ? info.size : 0);
      $("updSub").textContent = fmtSize(pendSize) + (info && info.date ? " · " + info.date : "");
      var pn = $("updNotes");
      pn.innerHTML = "";
      pn.hidden = true;
    } else {
      $("updTitle").textContent = "发现新版本 " + info.versionName;
      $("updSub").textContent = fmtSize(info.size) + (info.date ? " · " + info.date : "");
      /* 更新说明：逐行文本，禁止 innerHTML 直插（spec §3.7） */
      var notes = $("updNotes");
      notes.innerHTML = "";
      info.notes.forEach(function (line) {
        var div = document.createElement("div");
        div.textContent = line;
        notes.appendChild(div);
      });
      notes.hidden = info.notes.length === 0;
    }

    var showProgress = upd.state === "downloading" || upd.state === "verifying" || upd.state === "ready";
    var pct = upd.total > 0 ? Math.round(upd.done / upd.total * 100) : 0;
    if (pct < 0) pct = 0;
    if (pct > 100) pct = 100;
    if (upd.state === "ready") pct = 100;
    $("updProgressWrap").hidden = !showProgress;
    $("updBar").style.width = pct + "%";
    $("updPct").textContent = pct + "%";
    $("updSize").textContent = fmtSize(upd.done) + " / " + fmtSize(upd.total);

    var errText = updErrText();
    $("updError").textContent = errText;
    $("updError").hidden = !errText;

    var primary = $("updPrimary"), secondary = $("updSecondary"), close = $("updClose");
    primary.disabled = false;
    close.textContent = "稍后";
    /* pending-only（无远端信息）：次按钮隐藏，不留点击无响应的死按钮（minor） */
    secondary.hidden = !upd.info;
    if (upd.state === "downloading") {
      primary.textContent = "正在下载 " + pct + "%";
      primary.disabled = true;
      secondary.textContent = "取消下载";
    } else if (upd.state === "verifying") {
      primary.textContent = "正在校验…";
      primary.disabled = true;
      secondary.textContent = updSecondaryLabel();
    } else if (upd.state === "ready") {
      /* 待安装包版本与远端不同：主按钮写明先装哪个，避免误装（spec §7.21） */
      if (hasPending) {
        primary.textContent = "安装已下载的 " + upd.pendingName;
      } else {
        primary.textContent = "安装";
      }
      secondary.textContent = updSecondaryLabel();
    } else if (upd.state === "need_permission") {
      primary.textContent = "去开启";
      secondary.textContent = updSecondaryLabel();
    } else if (upd.state === "failed") {
      var firstUrl = updSourceUrl(false), secondUrl = updSourceUrl(true);
      primary.textContent = updSourceLabel(firstUrl);
      secondary.textContent = updSourceLabel(secondUrl);
      /* 兜底源与主源同一个地址时不显示重复按钮 */
      secondary.hidden = !secondUrl || secondUrl === firstUrl;
      close.textContent = "关闭";
    } else {
      primary.textContent = "下载并安装";
      secondary.textContent = updSecondaryLabel();
    }
  }

  /* 冷启动 / 手动检查共用。manual=true 时失败与「已是最新」才 toast（spec §3.1）；
     quiet=true 时只记录结果不弹层（快捷方式「记一笔」启动）。
     异步：Native.checkUpdate 立即返回 __ASYNC__，结果经 __updateCheck 回推
     （评审第 3 条：JS 主线程不得被 HTTP 阻塞）。 */
  function checkUpdate(manual, quiet) {
    if (upd.checking) return false;
    upd.checking = true;
    upd.pendingManual = !!manual;
    upd.pendingQuiet = !!quiet;
    var r = nativeCall("checkUpdate", UPDATE_JSON_URL);
    if (r != null && String(r).indexOf("__ASYNC__") === 0) return true;   /* 结果稍后回推 */
    upd.checking = false;
    return settleCheck(r, manual, quiet);
  }

  /* 原生线程 HTTP 完成后回推（MainActivity → window.__updateCheck） */
  window.__updateCheck = function (raw) {
    upd.checking = false;
    var manual = !!upd.pendingManual, quiet = !!upd.pendingQuiet;
    upd.pendingManual = false;
    upd.pendingQuiet = false;
    settleCheck(raw, manual, quiet);
  };

  /* 检查结果落地；手动检查失败且有待安装包时，让包仍可从界面打开（评审第 4 条） */
  function settleCheck(raw, manual, quiet) {
    var opened = applyUpdateJson(raw, manual, quiet);
    if (!opened && manual && upd.state === "ready" && upd.pendingCode > 0 && !upd.info) {
      renderUpdate();
      openSheet("sheetUpdate");
      return true;
    }
    return opened;
  }

  /* update.json 原文 → 比对版本 → 弹层。真值 = 弹了层。 */
  function applyUpdateJson(raw, manual, quiet) {
    upd.checked = true;
    var info = parseUpdateJson(raw);
    if (!info) {
      if (manual) toast("检查失败，稍后再试");
      paintVersionHints();
      return false;
    }
    if (!(info.versionCode > localVersionCode())) {
      if (manual) toast("已是最新版本");
      paintVersionHints();
      return false;
    }
    upd.info = info;
    upd.manual = !!manual;
    upd.ignored = updateIgnoredRecord();
    upd.state = "available";
    upd.done = 0;
    upd.total = 0;
    upd.err = "";
    upd.installTried = false;
    /* 自动检查命中忽略版本：静默，下次更高版本自然恢复（spec §3.3） */
    var hiding = !manual && upd.ignored && upd.ignored.code === info.versionCode;
    if (hiding || quiet) {
      paintVersionHints();
      return false;
    }
    renderUpdate();
    openSheet("sheetUpdate");
    syncUpdateState();   /* 上次已下好没装的包，直接进 ready */
    paintVersionHints();
    return true;
  }

  function beginDownload(url, sha256, size) {
    if (!upd.info || !url) return;
    /* sha256 不合法直接拒绝，不发下载指令（spec §3.5 / §7.23） */
    if (!HEX64_RE.test(String(sha256 || "").toLowerCase())) {
      upd.state = "failed";
      upd.err = "nohash";
      renderUpdate();
      paintVersionHints();
      return;
    }
    upd.state = "downloading";
    upd.done = 0;
    upd.total = Number(size) > 0 ? Number(size) : 0;
    upd.err = "";
    upd.installTried = false;
    upd.installError = "";
    renderUpdate();
    var r = nativeCall("startDownload", JSON.stringify({
      url: url,
      sha256: String(sha256).toLowerCase(),
      size: upd.total,
      name: upd.info.versionName,
      versionCode: upd.info.versionCode,
      versionName: upd.info.versionName
    }));
    var s = r == null ? "" : String(r);
    if (!s || s.indexOf("__ERR__") === 0) {
      upd.state = "failed";
      upd.err = s.replace("__ERR__", "") || "network";
    }
    renderUpdate();
    paintVersionHints();
  }

  function cancelUpdate() {
    nativeCall("cancelDownload");
    upd.state = "available";
    upd.done = 0;
    upd.err = "";
    upd.installTried = false;
    upd.installError = "";
    renderUpdate();
    paintVersionHints();
  }

  /* 安装：need_permission 引导去设置，回来由 __resume → syncUpdateState 恢复「安装」。
     __ERR__* 不再静默：写 #updError 一次（评审第 5 条）。 */
  function doInstall() {
    var r = nativeCall("installApk");
    var s = r == null ? "" : String(r);
    if (s === "need_permission") {
      upd.state = "need_permission";
    } else if (s.indexOf("__ERR__") === 0) {
      upd.state = "ready";
      upd.installError = s.replace("__ERR__", "") || "install";
      try { toast("无法打开安装器"); } catch (e) {}
    } else {
      /* ok：安装器已拉起，装完由 onActivityResult 清记录；取消则保留（spec §3.4.1） */
      upd.state = "ready";
      upd.installError = "";
    }
    renderUpdate();
    paintVersionHints();
  }

  function ignoreVersion() {
    if (!upd.info) return;
    try {
      localStorage.setItem(UPDATE_IGNORE_KEY, JSON.stringify({
        code: upd.info.versionCode,
        name: upd.info.versionName,
        at: Date.now()
      }));
    } catch (e) {}
    upd.ignored = updateIgnoredRecord();
    renderUpdate();
    dismiss();
  }

  function restoreNotice() {
    try { localStorage.removeItem(UPDATE_IGNORE_KEY); } catch (e) {}
    upd.ignored = null;
    renderUpdate();
    toast("已恢复提醒");
  }

  /* 原生状态 → 界面。state 只能是 idle|downloading|verifying|ready|failed。
     versionCode / versionName 来自待安装记录（spec §3.4.1），ready 时必须有值 */
  function applyNativeState(st) {
    var name = String(st.state || "");
    /* idle：待安装记录已被原生清掉（装完或取消），界面同步回可检查态（spec §7.22） */
    if (name === "idle") {
      upd.state = "idle";
      upd.done = 0;
      upd.total = 0;
      upd.err = "";
      upd.installError = "";
      upd.installTried = false;
      upd.pendingCode = 0;
      upd.pendingName = "";
      renderUpdate();
      paintVersionHints();
      return;
    }
    if (name !== "downloading" && name !== "verifying" && name !== "ready" && name !== "failed") return;
    if (Number(st.total) > 0) upd.total = Number(st.total);
    var done = Number(st.done) || 0;
    upd.state = name;
    upd.done = name === "downloading" ? Math.max(upd.done, done) : done;
    if (name === "ready") upd.done = upd.total || upd.done;
    upd.err = name === "failed" ? String(st.err || "network") : "";
    /* 包自身版本：只有原生给的正记录才采信，绝不拿远端冒充 */
    var sc = Number(st.versionCode) || 0;
    var sn = String(st.versionName || "");
    if (sc > 0 && sn) {
      upd.pendingCode = sc;
      upd.pendingName = sn;
    } else if (name === "ready") {
      upd.pendingCode = 0;
      upd.pendingName = "";
    }
    renderUpdate();
    paintVersionHints();
  }

  /* 只同步下载/安装状态，不查更新；重新打开弹层与 __resume 各调一次，不用定时器。
     待安装包存在时即使 upd.info 为空也要让弹层可达（评审第 4 条）。 */
  function syncUpdateState() {
    var raw = nativeCall("downloadState");
    if (raw == null || String(raw).indexOf("__ERR__") === 0) return;
    var st;
    try { st = JSON.parse(String(raw)); } catch (e) { return; }
    if (!st || !st.state) return;
    applyNativeState(st);
  }

  window.__updateProgress = function (payload) {
    try {
      var st = typeof payload === "string" ? JSON.parse(payload) : payload;
      if (!st || !st.state) return;
      applyNativeState(st);
      /* 校验通过自动拉起系统安装器（用户已明确点过「下载并安装」） */
      if (upd.state === "ready" && !upd.installTried && upd.pendingCode > 0) {
        upd.installTried = true;
        doInstall();
      }
    } catch (e) {}
  };

  function bindUpdate() {
    $("rowUpdate").addEventListener("click", function () {
      haptic(6); audio.key();
      /* 先同步一次待安装状态：手动检查失败时也要能从行里到达已下好的包 */
      syncUpdateState();
      var pend = upd.state === "ready" && upd.pendingCode > 0 && !upd.info;
      var opened = checkUpdate(true);
      if (!opened && pend) {
        renderUpdate();
        openSheet("sheetUpdate");
      }
    });
    $("updPrimary").addEventListener("click", function () {
      /* ready 态安装的是已下好的包，不依赖远端 update.json（评审第 4 条） */
      if (!upd.info && !(upd.state === "ready" && upd.pendingCode > 0)) return;
      haptic(6); audio.key();
      if (upd.state === "ready") { doInstall(); return; }
      if (upd.state === "need_permission") { nativeCall("openInstallPermission"); return; }
      if (upd.state === "downloading" || upd.state === "verifying") return;
      beginDownload(updSourceUrl(false), upd.info.sha256, upd.info.size);
    });
    $("updSecondary").addEventListener("click", function () {
      if (!upd.info) return;
      haptic(6);
      if (upd.state === "downloading") { cancelUpdate(); return; }
      if (upd.state === "failed") { beginDownload(updSourceUrl(true), upd.info.sha256, upd.info.size); return; }
      if (upd.manual && upd.ignored && upd.ignored.code === upd.info.versionCode) { restoreNotice(); return; }
      ignoreVersion();
    });
    /* 关闭弹层不中断下载，下载在原生线程继续（spec §3.4） */
    $("updClose").addEventListener("click", dismiss);
  }

  /* 冷启动只查一次；快捷方式「记一笔」启动（open=ledger）不自动弹，结果只记录。
     让出一帧再发请求，首屏绘制前不碰网络；检查本身异步（spec §3.1 / 评审第 3 条）。 */
  function coldStartUpdateCheck() {
    if (upd.checked || upd.checking) return;   /* 整个进程只查一次 */
    setTimeout(function () {
      if (upd.checked || upd.checking) return;
      var quiet = false;
      try {
        quiet = /[?&]open=ledger/.test(String(window.location.search || ""));
      } catch (e) {}
      checkUpdate(false, quiet);
    }, 0);
  }

  /* ---------------- 回滚/恢复隐藏手势（spec-s1-data §3.4） ---------------- */
  /* 「我的」页版本提示 1.2s 隐藏长按 → 原生确认框：sqlite 模式切旧存储、local 模式重建启用。
     默认视觉一个像素不变；回滚不碰任何 localStorage 键，镜像仍在 lilcount.v1。 */
  function bindRollbackGesture() {
    var vh = $("versionHint");
    if (!vh) return;
    /* 长按 1.2s 前系统文本选择菜单会抢走手势并触发 pointercancel：禁选与 contextmenu（不改视觉） */
    try { vh.style.userSelect = "none"; vh.style.webkitUserSelect = "none"; vh.style.webkitTouchCallout = "none"; } catch (e) {}
    vh.addEventListener("contextmenu", function (e) { e.preventDefault(); });
    var timer = null, fired = false;
    function stopPress() { if (timer) { clearTimeout(timer); timer = null; } }
    vh.addEventListener("pointerdown", function () {
      fired = false;
      stopPress();
      timer = setTimeout(function () {
        timer = null;
        fired = true;
        var mode = nativeCall("dataMode");
        if (mode === "sqlite") {
          var r1 = nativeCall("dataConfirm", JSON.stringify({ action: "rollback" }));
          if (r1 === "ok") dataDirty = false;   /* 回滚不改 localStorage；下次 enable 从镜像重建 */
        } else if (mode === "local") {
          var raw = "";
          try { raw = localStorage.getItem(KEY) || ""; } catch (e) {}
          var r2 = nativeCall("dataConfirm", JSON.stringify({ action: "enable", raw: raw }));
          if (r2 === "ok") dataDirty = false;   /* 重建输入就是当前镜像，快照与内存一致 */
        }
      }, 1200);
    });
    var stopEvents = ["pointerup", "pointercancel", "pointerleave"];
    for (var k = 0; k < stopEvents.length; k++) vh.addEventListener(stopEvents[k], stopPress);
    /* 长按已触发过手势：吞掉随后的 click，避免误触其它逻辑 */
    vh.addEventListener("click", function (e) {
      if (fired) { e.preventDefault(); e.stopPropagation(); fired = false; }
    });
  }

  /* ---------------- 启动 ---------------- */
  bindAmountInput();
  renderCats();
  renderAmount();
  paintSwitches();
  applyTheme();
  paintThemeUI();
  bindTrendScrub();   /* 折线时间轴拖拽：只绑一次（spec §3.7） */
  renderLedger();
  renderStats();
  renderFundPage();
  resetView();
  bindUpdate();
  syncUpdateState();   /* 已下好待装的包：离线 / 无新版时也能从界面到达（评审第 4 条） */
  paintVersionHints();
  coldStartUpdateCheck();
  bindAgent();   /* agent 对话页的交互只绑一次（S2） */
  /* S1（§3.3）：首屏已按 0.40 读完 S 并渲染，再把原文交原生单线程 worker 迁移；完成时 __dataReady 回填 */
  dataBootstrap();
  bindRollbackGesture();
})();
