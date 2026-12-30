// Shows the video of a page by itself, where it is: nothing is taken out of the page, no media address is read,
// nothing is requested, and nothing on the page is pressed. Runs only in pages of the websites you allowed.
(function () {
  'use strict';
  if (window.__oaWeb) return;
  const cfg = __OA_CONFIG__, sites = new Set(cfg.sites), root = window === top;
  if (!sites.has(location.origin)) return;
  const PHASES = ['waiting', 'buffering', 'playing', 'blocked', 'error', 'layout', 'paused'];
  const AD = /chat|banner|advert|promo|doubleclick|tracking|pixel|(^|[. /_-])ads?([. /_-]|$)/i;
  let quiet = true, bare = false, shown = false;      // muted; the page as it is; its player was opened
  let leaf = null, path = [], prev = -1, moved = 0, started = false, tried = 0, phase = 'waiting', seq = 0;
  let child = null, childAt = 0, childState = null, ticked = 0, info = {};
  const now = () => Date.now(), num = (n, m) => Number.isFinite(n) && n >= 0 && n < (m || 1e8) ? n : 0;
  const bareSite = s => typeof s === 'string' && s.length < 270 && /^https:\/\/[a-z0-9.-]+$/.test(s) ? s : '';

  // ---- the frames of the page
  const frames = () => Array.from(document.querySelectorAll('iframe'));
  function address(f) {
    try {
      if (!f.hasAttribute('src') || f.hasAttribute('srcdoc')) return null;
      const u = new URL(f.src, document.baseURI);
      return u.protocol === 'https:' && !u.username && !u.password ? u : null;
    } catch (_) { return null; }
  }
  const trim = p => p.length > 1 ? p.replace(/\/$/, '') : p;
  const advert = (f, u) => AD.test([f.id, f.name, f.title, u.hostname, u.pathname].join(' '));
  const able = f => f.hasAttribute('allowfullscreen') || /fullscreen|autoplay/i.test(f.allow || '');
  function visible(f) { const s = getComputedStyle(f); return s.visibility === 'visible' && s.display !== 'none' && +s.opacity > 0; }
  function central(f) {
    const r = f.getBoundingClientRect();
    return r.width >= innerWidth * .75 && r.height >= Math.min(innerHeight, innerWidth * 9 / 16) * .75 &&
      r.top <= innerHeight / 2 && r.bottom >= innerHeight / 2 && r.left <= innerWidth / 2 && r.right >= innerWidth / 2;
  }
  // The player's frame on an allowed website: the one the list names, or the only one that can be a player.
  function playerFrame() {
    const l = frames().map(f => [f, address(f)]).filter(x => x[1] && sites.has(x[1].origin) && !advert(x[0], x[1]));
    if (cfg.frame) { const own = l.filter(x => trim(x[1].pathname) === cfg.frame); if (own.length) return own.length === 1 ? own[0][0] : null; }
    const m = l.filter(x => x[0].clientWidth >= 150 && x[0].clientHeight >= 85 && able(x[0]));
    return m.length === 1 ? m[0][0] : null;
  }
  // The only frame that can be a player on a website that isn't allowed (yet).
  function stranger() {
    const l = frames().map(f => [f, address(f)]).filter(x => x[1] && !sites.has(x[1].origin) && x[0].clientWidth >= 150 && x[0].clientHeight >= 85 && !advert(x[0], x[1]) && visible(x[0]));
    let m = l.filter(x => able(x[0])); if (!m.length) m = l.filter(x => central(x[0]));
    return m.length === 1 ? m[0] : null;
  }

  // ---- the picture alone, without moving anything in the page (a frame that is moved starts again)
  const CSS = '[data-oa-top]{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;object-fit:contain!important;object-position:center!important;z-index:2147483647!important}' +
    'video[data-oa-top]{pointer-events:none!important}' +
    '[data-oa-up]{position:static!important;width:100%!important;height:100%!important;overflow:hidden!important;isolation:auto!important;contain:none!important}' +
    '[data-oa-top],[data-oa-up]{display:block!important;visibility:visible!important;opacity:1!important;transform:none!important;filter:none!important;perspective:none!important;will-change:auto!important;clip:auto!important;clip-path:none!important;border:none!important;border-radius:0!important;box-shadow:none!important;margin:0!important;padding:0!important;background:#000!important;transition:none!important;animation:none!important}' +
    '[data-oa-up]>:not([data-oa-up]):not([data-oa-top]){visibility:hidden!important;opacity:0!important;pointer-events:none!important}' +
    '[data-oa-up]::before,[data-oa-up]::after{content:none!important}';
  function style(where, mark) { if (where.querySelector('style[' + mark + ']')) return; const s = document.createElement('style'); s.setAttribute(mark, ''); s.textContent = CSS; where.appendChild(s); }
  function release() { if (leaf) leaf.removeAttribute('data-oa-top'); for (const n of path) n.removeAttribute('data-oa-up'); path = []; }
  function fit(el) {
    if (!el || !document.documentElement) return;
    style(document.documentElement, 'data-oa-style');
    const up = [];
    for (let n = el; n;) {
      let p = n.parentElement;
      if (!p && n.parentNode && n.parentNode.host) { style(n.parentNode, 'data-oa-shadow'); p = n.parentNode.host; }
      if (p) up.push(p); n = p;
    }
    if (leaf !== el || up.length !== path.length || up.some((n, i) => n !== path[i])) { release(); leaf = el; path = up; }
    if (!el.hasAttribute('data-oa-top')) el.setAttribute('data-oa-top', '');
    for (const n of path) if (!n.hasAttribute('data-oa-up')) n.setAttribute('data-oa-up', '');
  }
  function fills(el) {
    if (!el || !el.isConnected) return false;
    const r = el.getBoundingClientRect(), s = getComputedStyle(el);
    return Math.abs(r.left) < 3 && Math.abs(r.top) < 3 && Math.abs(r.width - innerWidth) < 4 && Math.abs(r.height - innerHeight) < 4 && s.position === 'fixed' && s.visibility === 'visible';
  }
  function frame(f) { if (f.loading === 'lazy') f.loading = 'eager'; fit(f); return fills(f); }

  // ---- sound and play, also for the player inside
  function tell(what) { const f = child && child.isConnected ? child : playerFrame(), u = f && address(f); if (u && sites.has(u.origin) && f.contentWindow) try { f.contentWindow.postMessage({oaDo: what}, u.origin); } catch (_) {} }
  function go(v) { tried = now(); try { const p = v.play(); if (p) p.catch(e => { if (e.name === 'NotAllowedError' && v === leaf) phase = 'blocked'; }); } catch (_) { phase = 'blocked'; } }
  function apply(what) {
    if (what === 'mute') quiet = true; if (what === 'sound') quiet = false;
    if (what === 'present') shown = true;
    if (what === 'bare') { bare = true; release(); } if (what === 'clean') bare = false;
    if (leaf && leaf.tagName === 'VIDEO') {
      if (what === 'mute' || what === 'sound') { if (!quiet) { leaf.defaultMuted = false; if (!leaf.volume) leaf.volume = 1; } leaf.muted = quiet; }
      if (what === 'play' || what === 'sound' && !leaf.paused) { phase = 'waiting'; go(leaf); }
      if (what === 'pause') leaf.pause();
    } else tell(what);
  }
  Object.defineProperty(window, '__oaWeb', {value: function (what) {
    if (!root) return null;
    if (what === 'open') { const f = playerFrame(); if (!f || !frame(f)) return false; shown = true; tell('present'); return true; }
    if (typeof what === 'string') { apply(what); update(); }
    return info;
  }});

  window.addEventListener('message', ev => {
    const m = ev.data; if (!m || typeof m !== 'object' || !sites.has(ev.origin)) return;
    if (!root && ev.source === parent && ['mute', 'sound', 'play', 'pause', 'present', 'bare', 'clean'].includes(m.oaDo)) { apply(m.oaDo); update(); return; }
    if (m.oaTick !== 1 || !PHASES.includes(m.phase)) return;
    const f = playerFrame(); if (!f || f.contentWindow !== ev.source) return;
    const fresh = child !== f || now() - childAt > 4000;
    child = f; childAt = now();
    childState = {phase: m.phase, w: num(m.w, 1e5), h: num(m.h, 1e5), seq: num(m.seq), muted: !!m.muted, depth: Math.min(9, 1 + num(m.depth)), video: !!m.video, needs: bareSite(m.needs)};
    // A player that has just come (or came again) hears how things stand.
    if (fresh) { tell(quiet ? 'mute' : 'sound'); if (shown) tell('present'); if (bare) tell('bare'); }
    update();
  });

  // ---- which video, and whether it moves
  function videos() {
    let l = Array.from(document.querySelectorAll('video'));
    if (!l.length) for (const n of Array.from(document.querySelectorAll('*')).slice(0, 400)) if (n.shadowRoot) l.push(...n.shadowRoot.querySelectorAll('video'));
    return l;
  }
  function score(v) {
    const r = v.getBoundingClientRect(), area = v === leaf ? innerWidth * innerHeight : Math.max(1, r.width * r.height);
    return area * (v.paused ? 1 : 4) * (v === leaf ? 2 : 1) * (v.duration === Infinity ? 4 : 1);
  }
  function update() {
    const t = now(), main = playerFrame(), odd = main ? null : stranger();
    if (child && (child !== main || !child.isConnected || t - childAt > 4800)) { child = null; childState = null; }
    let s = {phase: 'waiting', w: 0, h: 0, seq: 0, muted: quiet, depth: 0, video: false, needs: ''};
    let open = false;
    if (main) {
      if (!bare) open = frame(main);
      if (childState) s = Object.assign(s, childState);
    } else {
      const all = videos(), good = all.filter(v => v.videoWidth >= 160 && v.videoHeight >= 90 && !v.error && !v.ended).sort((a, b) => score(b) - score(a)), v = good[0], wait = all[0];
      if (v) {
        if (leaf !== v) { release(); leaf = v; prev = -1; moved = t; started = false; tried = 0; phase = 'waiting'; v.setAttribute('playsinline', ''); v.muted = quiet; if (!quiet && !v.volume) v.volume = 1; }
        // (A site's own start button stays in sight until its video plays.)
        if (!bare && (started || !v.paused)) fit(v);
        if (!started && v.paused && (!tried || t - tried > 5000)) go(v);
        if (!v.paused && v.readyState >= 2 && prev >= 0 && Math.abs(v.currentTime - prev) > 1e-4) { moved = t; started = true; seq = (seq + 1) % 1e6; phase = 'playing'; }
        prev = v.currentTime;
        if (v.paused && started) phase = 'paused'; else if (phase !== 'blocked' && (!started || t - moved > 2800)) phase = 'buffering';
        s = Object.assign(s, {phase: phase, w: v.videoWidth, h: v.videoHeight, seq: seq, muted: v.muted || !v.volume, video: true});
        if (phase === 'playing' && !bare && !fills(v)) s.phase = 'layout';
      } else {
        if (leaf && leaf.tagName === 'VIDEO') { release(); leaf = null; started = false; }
        s.video = !!wait; if (wait) { if (wait.error) s.phase = 'error'; else if (!tried || t - tried > 6000) { wait.muted = quiet; go(wait); } }
        if (odd) {
          s.needs = bareSite(odd[1].origin);
          // Inside the player's own page: the one frame in it fills the picture. (Its website isn't touched.)
          if (!root && shown && !bare) { const f = odd[0]; if (f.loading === 'lazy') f.loading = 'eager'; fit(f); }
        }
      }
    }
    s.open = open || !!main && bare;
    info = s;
    if (!root && t - ticked >= 300) {
      ticked = t; const up = location.ancestorOrigins && location.ancestorOrigins[0];
      for (const o of up ? (sites.has(up) ? [up] : []) : sites) try { parent.postMessage(Object.assign({oaTick: 1}, s), o); } catch (_) {}
    }
  }
  setInterval(update, 400); update();
})();
