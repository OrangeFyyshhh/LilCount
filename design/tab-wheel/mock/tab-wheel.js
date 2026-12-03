/* ────────────────────────────────────────────────────────────────
   spec 稿的演示脚本。只用于 mock，**不可直接搬进 app.js**。
   真实实现的接缝（mountTabWheel / wheelSetIndex / switchTab）见
   spec §8；这里只负责把 spec §5 的几何跑出来给人看。
   ──────────────────────────────────────────────────────────────── */
(function () {
  'use strict';

  var TABS = [
    { id: 'ledger', name: '账本' },
    { id: 'stats',  name: '统计' },
    { id: 'fund',   name: '查询' },
    { id: 'me',     name: '我的' }
  ];

  /* 与 app/assets/index.html 现存 4 个 tab 的内联 SVG 逐字一致
     （spec §4-6 判定：保留 HTML 内联 SVG，不走 I[] 注入） */
  var ICONS = {
    ledger: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v13.5L17 18l-2.5 1.5L12 18l-2.5 1.5L7 18l-2.5 1.5V6A1.5 1.5 0 0 1 5 4.5z"/><path d="M8.5 9h7M8.5 12.5h4"/></svg>',
    stats:  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 19V11M12 19V5M19 19v-6"/></svg>',
    fund:   '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/></svg>',
    me:     '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8.5" r="3.5"/><path d="M4.5 20c1.2-3.6 4-5.5 7.5-5.5s6.3 1.9 7.5 5.5"/></svg>'
  };
  var SOUND_ICON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 9.5h3L11.5 6v12L7 14.5H4z"/><path d="M15 9.5a3.5 3.5 0 0 1 0 5M17.5 7a7 7 0 0 1 0 10"/></svg>';

  var ROWS = [
    ['08:12', '早餐 · 豆浆油条', '餐饮', '¥8.00'],
    ['09:40', '地铁 · 2 号线', '交通', '¥3.00'],
    ['12:05', '午饭 · 番茄牛腩', '餐饮', '¥26.00'],
    ['15:20', '咖啡', '餐饮', '¥18.00'],
    ['18:55', '超市 · 日用', '日用', '¥43.40'],
    ['19:30', '房租 · 12 月', '房租', '¥2,400.00'],
    ['20:10', '电影票', '好玩', '¥45.00'],
    ['21:00', '打车回家', '交通', '¥22.00'],
    ['21:30', '书店', '好玩', '¥58.00'],
    ['22:00', '夜宵', '餐饮', '¥12.00']
  ];

  function ledgerBody() {
    return '<div class="big"><span class="cur">¥</span>128<span class="dec">.40</span></div>' +
      '<div class="sub">今日支出 · 6 笔</div>' +
      '<div class="trio"><div><b>收入</b><i>¥0.00</i></div><div><b>存钱</b><i>¥0.00</i></div>' +
      '<div><b>结余</b><i>¥1,204.60</i></div></div>' +
      '<div class="rows">' + ROWS.map(function (r) {
        return '<div class="r"><span>' + r[0] + '</span><div class="w">' + r[1] +
          '<small>' + r[2] + '</small></div><span class="v">' + r[3] + '</span></div>';
      }).join('') + '</div>';
  }

  function stubBody(title) {
    return '<div class="big" style="font-size:30px;margin-top:22px">' + title + '</div>' +
      '<div class="sub">页面内容与轮盘无关；这一页只用来验证底栏不遮挡正文</div>' +
      '<div class="rows"><div class="empty">还没有记录</div></div>';
  }

  function phoneHtml(opts) {
    var btns = TABS.map(function (t) {
      return '<button class="tab" data-tab="' + t.id + '" type="button" aria-label="' + t.name + '">' +
        '<span class="tab-ico">' + ICONS[t.id] + '</span>' +
        '<span class="tab-txt">' + t.name + '</span>' +
        '<span class="tab-mark" aria-hidden="true"></span></button>';
    }).join('');
    return '<figure>' +
      '<figcaption><span>' + opts.caption + '</span>' +
      '<button type="button" data-act="theme">切' + (opts.scheme === 'light' ? '深色' : '浅色') + '</button>' +
      '</figcaption>' +
      '<div class="phone" data-scheme="' + opts.scheme + '" data-start="' + opts.start + '" ' +
        'data-freeze="' + (opts.freeze || '') + '" style="width:' + opts.w + 'px;height:' + opts.h + 'px">' +
        '<div class="status"><span>9:41</span><span>LilCount</span></div>' +
        '<header class="nav"><span class="wordmark">LilCount</span><span class="snd">' + SOUND_ICON + '</span></header>' +
        '<div class="main">' +
          '<section class="page" data-page="ledger">' + ledgerBody() + '</section>' +
          '<section class="page" data-page="stats">' + stubBody('三十天') + '</section>' +
          '<section class="page" data-page="fund">' + stubBody('查询') + '</section>' +
          '<section class="page" data-page="me">' + stubBody('我的') + '</section>' +
        '</div>' +
        '<nav class="tabbar" aria-label="主导航"><div class="wheel">' + btns + '</div></nav>' +
      '</div>' +
      '<div class="readout">pos --</div>' +
      '</figure>';
  }

  document.getElementById('grid').innerHTML =
    phoneHtml({ scheme: 'light', w: 390, h: 844, start: 0,
      caption: '01 · 390×844 · 浅色 · 吸附在「账本」（第 1 项）' }) +
    phoneHtml({ scheme: 'dark',  w: 390, h: 844, start: 1,
      caption: '02 · 390×844 · 深色 · 吸附在「统计」（中间态）' }) +
    phoneHtml({ scheme: 'light', w: 390, h: 844, start: 1, freeze: 1.42,
      caption: '03 · 390×844 · 浅色 · 拖动中冻结 pos=1.42（无模糊、跟手 1:1）' }) +
    phoneHtml({ scheme: 'light', w: 360, h: 800, start: 3,
      caption: '04 · 360×800 · 浅色 · 吸附在末项「我的」（右端不裁切）' });

  /* ── 几何（spec §5.2）：横向位置来自圆弧，标量按 ad 查表 ──────── */
  var R_RATIO = 1.85;   /* 弧半径 = 1.85 × W */
  var S_RATIO = 0.14;   /* 相邻项弧长 = 0.14 × W */
  var SAG = 0.55;       /* 纵向下沉 = R(1−cosθ) × 0.55 */
  var SAG_MAX = 12;     /* 下沉上限：保证 49px 的项在 70px 轨道内不裁 */
  var TAU = 60;         /* 指数逼近时间常数 ms */
  var TICK_GAP = 90;    /* 反馈限流 ms */
  var FLING_V = 0.45;   /* 松手甩动阈值 px/ms */
  var DEAD_ZONE = 6;    /* 点击 / 拖动判定 px */

  var SCALE   = [1, 0.88, 0.84, 0.81];
  var OPACITY = [1, 0.80, 0.58, 0.42];
  var TILT    = [0, 8, 13, 18];   /* 度，向外扇开 */

  function lerpTable(arr, ad) {
    if (ad >= 3) return arr[3];
    var i = Math.floor(ad), f = ad - i;
    return arr[i] + (arr[i + 1] - arr[i]) * f;
  }

  var wheels = [];

  function mount(phone) {
    var wheel = phone.querySelector('.wheel');
    var btns = Array.prototype.slice.call(wheel.querySelectorAll('.tab'));
    var pages = Array.prototype.slice.call(phone.querySelectorAll('.page'));
    var out = phone.parentNode.querySelector('.readout');
    var N = btns.length;
    var st = { pos: 0, target: 0, committed: 0, raf: 0, last: 0,
               frozen: false, ticks: 0, tickAt: 0, dragging: false };

    function geom() {
      var W = wheel.clientWidth || 390;
      return { W: W, s: W * S_RATIO, R: W * R_RATIO };
    }

    function place() {
      var g = geom(), near = Math.round(st.pos);
      for (var i = 0; i < N; i++) {
        var d = i - st.pos, ad = Math.abs(d), sg = d < 0 ? -1 : 1;
        var th = Math.asin(Math.max(-1, Math.min(1, d * g.s / g.R)));
        var x = g.R * Math.sin(th);
        var y = Math.min(SAG_MAX, g.R * (1 - Math.cos(th)) * SAG);
        var rot = sg * lerpTable(TILT, ad);
        var el = btns[i];
        el.style.transform = 'translate(-50%,-50%) translate(' + x.toFixed(2) + 'px,' +
          y.toFixed(2) + 'px) rotate(' + rot.toFixed(2) + 'deg) scale(' +
          lerpTable(SCALE, ad).toFixed(3) + ')';
        el.style.opacity = lerpTable(OPACITY, ad).toFixed(3);
        el.style.zIndex = String(30 - Math.round(ad * 4));
        el.style.setProperty('--mk', Math.max(0, 1 - ad * 2.2).toFixed(3));
        var far = String(Math.min(3, Math.round(ad)));
        if (el.getAttribute('data-far') !== far) el.setAttribute('data-far', far);
        el.classList.toggle('hot', i === near);
      }
      out.textContent = 'pos ' + st.pos.toFixed(2) + ' · target ' + st.target +
        ' · cur ' + st.committed + ' · s ' + g.s.toFixed(2) + ' · R ' + g.R.toFixed(1) +
        ' · ticks ' + st.ticks + (st.dragging ? ' · dragging' : '') +
        (st.frozen ? ' · frozen' : '') + ' · bar 71px';
    }

    function commit(i) {
      if (i === st.committed) return;
      st.committed = i;
      for (var k = 0; k < N; k++) {
        btns[k].classList.toggle('on', k === i);
        btns[k].setAttribute('aria-current', k === i ? 'true' : 'false');
      }
      for (var p = 0; p < pages.length; p++) {
        pages[p].classList.toggle('on', pages[p].getAttribute('data-page') === TABS[i].id);
      }
    }

    function tick() {
      var now = performance.now();
      if (now - st.tickAt < TICK_GAP) return;
      st.tickAt = now;
      st.ticks++;
    }

    function glide(t) {
      var dt = Math.min(48, t - (st.last || t - 16));
      st.last = t;
      st.pos += (st.target - st.pos) * (1 - Math.exp(-dt / TAU));
      if (Math.abs(st.target - st.pos) < 0.004) {
        st.pos = st.target;
        st.raf = 0;
        st.dragging = false;
        wheel.classList.remove('dragging');
        place();
        tick();
        commit(st.target);
        return;
      }
      place();
      st.raf = requestAnimationFrame(glide);
    }

    function animate() {
      if (st.raf) cancelAnimationFrame(st.raf);
      st.last = 0;
      st.raf = requestAnimationFrame(glide);
    }

    var drag = null;

    wheel.addEventListener('pointerdown', function (e) {
      if (st.frozen) return;
      if (e.pointerType === 'mouse' && e.button !== 0) return;
      if (st.raf) { cancelAnimationFrame(st.raf); st.raf = 0; }
      try { wheel.setPointerCapture(e.pointerId); } catch (err) {}
      drag = { id: e.pointerId, x: e.clientX, y: e.clientY, start: st.pos,
               mode: 'pending', lx: e.clientX, lt: performance.now(), v: 0 };
    });

    wheel.addEventListener('pointermove', function (e) {
      if (!drag || e.pointerId !== drag.id) return;
      var dx = e.clientX - drag.x, dy = e.clientY - drag.y;
      if (drag.mode === 'pending') {
        if (Math.abs(dx) > DEAD_ZONE && Math.abs(dx) > Math.abs(dy) * 1.15) {
          drag.mode = 'drag';
          st.dragging = true;
          wheel.classList.add('dragging');
        } else if (Math.abs(dy) > 8 && Math.abs(dy) > Math.abs(dx)) {
          drag.mode = 'scroll';
        }
        if (drag.mode === 'pending') return;
      }
      if (drag.mode !== 'drag') return;
      var g = geom(), now = performance.now();
      var v = (e.clientX - drag.lx) / Math.max(1, now - drag.lt);
      drag.v = drag.v * 0.7 + v * 0.3;
      drag.lx = e.clientX;
      drag.lt = now;
      st.pos = Math.max(0, Math.min(N - 1, drag.start - dx / g.s));
      tick();
      place();
    });

    function end(e, cancelled) {
      if (!drag || e.pointerId !== drag.id) return;
      var d = drag;
      drag = null;
      if (st.frozen) return;
      if (d.mode === 'pending') {
        var el = e.target && e.target.closest ? e.target.closest('.tab') : null;
        var i = el ? btns.indexOf(el) : -1;
        if (i >= 0 && i !== st.committed) { st.target = i; animate(); }
        return;
      }
      if (d.mode !== 'drag') return;
      var tgt = Math.round(st.pos);
      if (!cancelled && Math.abs(d.v) > FLING_V) {
        tgt = Math.max(0, Math.min(N - 1, tgt + (d.v < 0 ? 1 : -1)));
      }
      st.target = tgt;
      animate();
    }

    wheel.addEventListener('pointerup', function (e) { end(e, false); });
    wheel.addEventListener('pointercancel', function (e) { end(e, true); });
    wheel.addEventListener('dragstart', function (e) { e.preventDefault(); });

    wheel.addEventListener('keydown', function (e) {
      if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
      if (st.frozen) return;
      e.preventDefault();
      var i = Math.max(0, Math.min(N - 1, Math.round(st.pos) + (e.key === 'ArrowLeft' ? -1 : 1)));
      if (i === st.committed) return;
      st.target = i;
      animate();
    });

    var start = Math.max(0, Math.min(N - 1, parseInt(phone.getAttribute('data-start'), 10) || 0));
    st.pos = st.target = start;
    st.committed = -1;
    commit(start);
    place();

    var fr = parseFloat(phone.getAttribute('data-freeze'));
    if (isFinite(fr)) {
      st.frozen = true;
      st.dragging = true;
      wheel.classList.add('frozen');
      wheel.classList.add('dragging');
      st.pos = st.target = fr;
      commit(Math.round(fr));
      place();
    }

    wheels.push({
      reflow: function () { place(); },
      reset: function () {
        if (st.raf) { cancelAnimationFrame(st.raf); st.raf = 0; }
        st.frozen = false;
        st.dragging = false;
        wheel.classList.remove('frozen');
        wheel.classList.remove('dragging');
        st.pos = st.target = start;
        commit(start);
        place();
      }
    });
  }

  Array.prototype.forEach.call(document.querySelectorAll('.phone'), mount);

  /* 旋转 / 改宽后重排弧线（生产实现同理：resize 里重算位置） */
  window.addEventListener('resize', function () {
    wheels.forEach(function (w) { w.reflow(); });
  });

  document.getElementById('btnReset').addEventListener('click', function () {
    wheels.forEach(function (w) { w.reset(); });
  });

  var heatBtn = document.getElementById('btnHeat');
  heatBtn.addEventListener('click', function () {
    var on = !heatBtn.classList.contains('on');
    heatBtn.classList.toggle('on', on);
    document.querySelectorAll('.phone').forEach(function (p) { p.classList.toggle('heat', on); });
  });

  var guideBtn = document.getElementById('btnGuide');
  guideBtn.addEventListener('click', function () {
    var on = !guideBtn.classList.contains('on');
    guideBtn.classList.toggle('on', on);
    document.querySelectorAll('.phone').forEach(function (p) { p.classList.toggle('guide', on); });
  });

  document.querySelectorAll('button[data-act="theme"]').forEach(function (b) {
    b.addEventListener('click', function () {
      var ph = b.closest('figure').querySelector('.phone');
      var next = ph.getAttribute('data-scheme') === 'light' ? 'dark' : 'light';
      ph.setAttribute('data-scheme', next);
      b.textContent = '切' + (next === 'light' ? '深色' : '浅色');
    });
  });
})();
